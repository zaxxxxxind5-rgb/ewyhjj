package com.example.core.cloud

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

data class GoogleAccountSnapshot(
    val uid: String,
    val email: String,
    val displayName: String,
    val photoUrl: String = ""
)

sealed interface AuthResultState {
    data object SignedOut : AuthResultState
    data object SigningIn : AuthResultState
    data class SignedIn(val account: GoogleAccountSnapshot) : AuthResultState
    data class Error(val message: String) : AuthResultState
}

/**
 * Manages real Google Sign-In via Jetpack Credential Manager + Firebase Auth.
 * Strictly avoids anonymous auth and email/password fallbacks.
 */
class GoogleAuthManager(private val appContext: Context) {

    private val auth: FirebaseAuth by lazy { Firebase.auth }
    private val credentialManager: CredentialManager by lazy { CredentialManager.create(appContext) }

    private val _authState = MutableStateFlow<AuthResultState>(AuthResultState.SignedOut)
    val authState: StateFlow<AuthResultState> = _authState.asStateFlow()

    private val _currentAccount = MutableStateFlow<GoogleAccountSnapshot?>(null)
    val currentAccount: StateFlow<GoogleAccountSnapshot?> = _currentAccount.asStateFlow()

    private val authListener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        val user = firebaseAuth.currentUser
        if (user != null) {
            val snap = user.toSnapshot()
            _currentAccount.value = snap
            _authState.value = AuthResultState.SignedIn(snap)
        } else {
            _currentAccount.value = null
            if (_authState.value !is AuthResultState.Error && _authState.value !is AuthResultState.SigningIn) {
                _authState.value = AuthResultState.SignedOut
            }
        }
    }

    init {
        runCatching {
            auth.addAuthStateListener(authListener)
            auth.currentUser?.let { user ->
                val snap = user.toSnapshot()
                _currentAccount.value = snap
                _authState.value = AuthResultState.SignedIn(snap)
            }
        }.onFailure { err ->
            Log.w(TAG, "FirebaseAuth listener init skipped in this environment: ${err.message}")
        }
    }

    fun getCurrentUserSnapshot(): GoogleAccountSnapshot? {
        return runCatching { auth.currentUser?.toSnapshot() }.getOrNull()
    }

    fun isWebClientConfigured(): Boolean {
        val id = runCatching { appContext.getString(R.string.default_web_client_id) }.getOrNull().orEmpty()
        return id.isNotBlank() && !id.contains("placeholder", ignoreCase = true)
    }

    suspend fun attemptSilentSignIn(activityContext: Context): Result<GoogleAccountSnapshot?> {
        val existing = getCurrentUserSnapshot()
        if (existing != null) {
            _currentAccount.value = existing
            _authState.value = AuthResultState.SignedIn(existing)
            return Result.success(existing)
        }
        val activity = activityContext.findActivity() ?: return Result.success(null)
        val webClientId = runCatching { appContext.getString(R.string.default_web_client_id) }.getOrNull().orEmpty()
        if (webClientId.isBlank()) return Result.success(null)

        return try {
            val option = GetGoogleIdOption.Builder()
                .setServerClientId(webClientId)
                .setFilterByAuthorizedAccounts(true)
                .setAutoSelectEnabled(true)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(option)
                .build()
            val response = credentialManager.getCredential(activity, request)
            val snap = signInWithCredential(response.credential)
            Result.success(snap)
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: NoCredentialException) {
            Result.success(null)
        } catch (_: GetCredentialCancellationException) {
            Result.success(null)
        } catch (e: Exception) {
            Log.i(TAG, "Silent Google sign-in skipped: ${e.message}")
            Result.success(null)
        }
    }

    suspend fun signInInteractive(activityContext: Context): Result<GoogleAccountSnapshot> {
        val activity = activityContext.findActivity()
            ?: return Result.failure(IllegalStateException("A foreground Activity is required to sign in with Google."))

        val webClientId = runCatching { appContext.getString(R.string.default_web_client_id) }.getOrNull().orEmpty()
        if (webClientId.isBlank()) {
            val msg = "Google Sign-In OAuth client is missing from google-services.json."
            _authState.value = AuthResultState.Error(msg)
            return Result.failure(IllegalStateException(msg))
        }

        _authState.value = AuthResultState.SigningIn
        return try {
            val googleOption = GetSignInWithGoogleOption.Builder(webClientId).build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleOption)
                .build()
            val response = credentialManager.getCredential(activity, request)
            val account = signInWithCredential(response.credential)
            _currentAccount.value = account
            _authState.value = AuthResultState.SignedIn(account)
            Result.success(account)
        } catch (ce: CancellationException) {
            _authState.value = currentAccount.value?.let { AuthResultState.SignedIn(it) } ?: AuthResultState.SignedOut
            throw ce
        } catch (_: GetCredentialCancellationException) {
            val fallback = currentAccount.value
            _authState.value = fallback?.let { AuthResultState.SignedIn(it) } ?: AuthResultState.SignedOut
            Result.failure(IllegalStateException("Google sign-in was cancelled."))
        } catch (e: NoCredentialException) {
            val msg = "No Google account available on this device. Add one in Android Settings and try again."
            _authState.value = AuthResultState.Error(msg)
            Result.failure(IllegalStateException(msg, e))
        } catch (e: GoogleIdTokenParsingException) {
            val msg = "Could not verify Google ID token: ${e.message}"
            _authState.value = AuthResultState.Error(msg)
            Result.failure(IllegalStateException(msg, e))
        } catch (e: GetCredentialException) {
            val msg = "Google sign-in unavailable: ${e.errorMessage ?: e.type}"
            _authState.value = AuthResultState.Error(msg)
            Result.failure(IllegalStateException(msg, e))
        } catch (e: Exception) {
            val msg = "Google sign-in failed: ${e.message ?: "Unexpected error"}"
            _authState.value = AuthResultState.Error(msg)
            Result.failure(e)
        }
    }

    suspend fun switchAccount(activityContext: Context): Result<GoogleAccountSnapshot> {
        signOut()
        return signInInteractive(activityContext)
    }

    suspend fun signOut(): Result<Unit> = withContext(NonCancellable) {
        try {
            runCatching { credentialManager.clearCredentialState(ClearCredentialStateRequest()) }
            runCatching { auth.signOut() }
            _currentAccount.value = null
            _authState.value = AuthResultState.SignedOut
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun deleteFirebaseAccount(): Result<Unit> {
        val user = runCatching { auth.currentUser }.getOrNull()
            ?: return Result.failure(IllegalStateException("No signed-in Google account to delete."))
        return try {
            user.delete().await()
            withContext(NonCancellable) {
                runCatching { credentialManager.clearCredentialState(ClearCredentialStateRequest()) }
            }
            _currentAccount.value = null
            _authState.value = AuthResultState.SignedOut
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Result.failure(
                IllegalStateException(
                    "Could not delete account (${e.message ?: "re-authentication may be required"}). Sign out and sign back in, then try again.",
                    e
                )
            )
        }
    }

    private suspend fun signInWithCredential(credential: androidx.credentials.Credential): GoogleAccountSnapshot {
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val googleCred = GoogleIdTokenCredential.createFrom(credential.data)
            val firebaseCred = GoogleAuthProvider.getCredential(googleCred.idToken, null)
            val authResult = auth.signInWithCredential(firebaseCred).await()
            val user = authResult.user
                ?: throw IllegalStateException("Firebase Auth returned no user after Google Sign-In.")
            return user.toSnapshot()
        }
        throw IllegalStateException("Unsupported credential type returned by Credential Manager.")
    }

    private fun FirebaseUser.toSnapshot(): GoogleAccountSnapshot = GoogleAccountSnapshot(
        uid = uid,
        email = email.orEmpty(),
        displayName = displayName?.ifBlank { email?.substringBefore('@') } ?: "User",
        photoUrl = photoUrl?.toString().orEmpty()
    )

    companion object {
        private const val TAG = "GoogleAuthManager"
    }
}

tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
