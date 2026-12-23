package com.example.android.capabilities

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.android.launcher.AppCatalogManager

data class ContactLookupMatch(
    val displayName: String,
    val phoneNumber: String? = null,
    val emailAddress: String? = null
)

data class CommunicationDraftResult(
    val success: Boolean,
    val channel: String,
    val recipientResolved: String,
    val exactMessagePreserved: String,
    val requiresConfirmation: Boolean = true,
    val ambiguousMatches: List<ContactLookupMatch> = emptyList(),
    val limitationNote: String? = null,
    val message: String
)

/**
 * Universal communication preparation manager.
 * - Preserves exact user message text without altering or truncating it.
 * - Looks up contacts via ContactsContract only when READ_CONTACTS is granted.
 * - Refuses to guess when a recipient is missing, blank, or matches multiple contacts.
 * - Uses standard ACTION_SENDTO (smsto:/mailto:) and ACTION_SEND intents dynamically so any
 *   compatible messaging or email app works cleanly.
 * - Always requires explicit user confirmation before any message is actually sent.
 */
class CommunicationWorkflowManager(
    private val context: Context,
    private val appCatalog: AppCatalogManager
) {
    companion object {
        private const val TAG = "CommunicationWorkflow"
    }

    fun hasContactsPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun lookupContacts(query: String, limit: Int = 5): List<ContactLookupMatch> {
        val clean = query.trim()
        if (clean.isEmpty() || !hasContactsPermission()) return emptyList()
        val results = mutableListOf<ContactLookupMatch>()
        try {
            val phoneCursor = context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
                arrayOf("%$clean%"),
                null
            )
            phoneCursor?.use { c ->
                val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val numIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (c.moveToNext() && results.size < limit) {
                    val name = if (nameIdx >= 0) c.getString(nameIdx).orEmpty() else continue
                    val number = if (numIdx >= 0) c.getString(numIdx) else null
                    if (results.none { it.displayName.equals(name, ignoreCase = true) && it.phoneNumber == number }) {
                        results.add(ContactLookupMatch(displayName = name, phoneNumber = number))
                    }
                }
            }

            if (results.size < limit) {
                val emailCursor = context.contentResolver.query(
                    ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                    arrayOf(
                        ContactsContract.CommonDataKinds.Email.DISPLAY_NAME,
                        ContactsContract.CommonDataKinds.Email.ADDRESS
                    ),
                    "${ContactsContract.CommonDataKinds.Email.DISPLAY_NAME} LIKE ? OR ${ContactsContract.CommonDataKinds.Email.ADDRESS} LIKE ?",
                    arrayOf("%$clean%", "%$clean%"),
                    null
                )
                emailCursor?.use { c ->
                    val nameIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Email.DISPLAY_NAME)
                    val emailIdx = c.getColumnIndex(ContactsContract.CommonDataKinds.Email.ADDRESS)
                    while (c.moveToNext() && results.size < limit) {
                        val name = if (nameIdx >= 0) c.getString(nameIdx).orEmpty() else continue
                        val email = if (emailIdx >= 0) c.getString(emailIdx) else null
                        if (results.none { it.displayName.equals(name, ignoreCase = true) && it.emailAddress == email }) {
                            results.add(ContactLookupMatch(displayName = name, emailAddress = email))
                        }
                    }
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Contact lookup failed (${e.javaClass.simpleName})")
        }
        return results
    }

    suspend fun prepareDraft(
        channel: String,
        recipient: String,
        messageText: String,
        subject: String? = null,
        appQuery: String? = null
    ): CommunicationDraftResult {
        val cleanRecipient = recipient.trim()
        val exactMessage = messageText
        val normChannel = channel.trim().lowercase()

        if (cleanRecipient.isEmpty() || cleanRecipient.lowercase() in setOf("him", "her", "them", "someone", "that person", "this person", "usko", "unhein")) {
            return CommunicationDraftResult(
                success = false,
                channel = normChannel,
                recipientResolved = "",
                exactMessagePreserved = exactMessage,
                requiresConfirmation = true,
                message = "Please specify the exact recipient name, phone number, or email address before I prepare this message."
            )
        }

        val isRawPhone = cleanRecipient.replace(Regex("[\\s+()-]"), "").all { it.isDigit() } &&
            cleanRecipient.count { it.isDigit() } >= 5
        val isRawEmail = cleanRecipient.contains("@") && cleanRecipient.contains(".")

        var resolvedPhone: String? = if (isRawPhone) cleanRecipient else null
        var resolvedEmail: String? = if (isRawEmail) cleanRecipient else null
        var resolvedName = cleanRecipient

        if (!isRawPhone && !isRawEmail) {
            if (hasContactsPermission()) {
                val matches = lookupContacts(cleanRecipient)
                val exactMatches = matches.filter { it.displayName.equals(cleanRecipient, ignoreCase = true) }
                val effective = if (exactMatches.isNotEmpty()) exactMatches else matches
                if (effective.size > 1) {
                    val labels = effective.joinToString(", ") { m ->
                        val target = m.phoneNumber ?: m.emailAddress ?: ""
                        if (target.isNotBlank()) "${m.displayName} ($target)" else m.displayName
                    }
                    return CommunicationDraftResult(
                        success = false,
                        channel = normChannel,
                        recipientResolved = "",
                        exactMessagePreserved = exactMessage,
                        requiresConfirmation = true,
                        ambiguousMatches = effective,
                        message = "Multiple contacts match \"$cleanRecipient\": $labels. Which one should I use?"
                    )
                } else if (effective.size == 1) {
                    resolvedName = effective.first().displayName
                    resolvedPhone = effective.first().phoneNumber
                    resolvedEmail = effective.first().emailAddress
                }
            }
        }

        return when {
            normChannel in setOf("sms", "text", "mms") -> {
                if (resolvedPhone.isNullOrBlank()) {
                    CommunicationDraftResult(
                        success = false,
                        channel = "sms",
                        recipientResolved = resolvedName,
                        exactMessagePreserved = exactMessage,
                        limitationNote = if (!hasContactsPermission()) "Contacts permission is not granted; provide a phone number or grant READ_CONTACTS." else null,
                        message = "I could not resolve a phone number for \"$cleanRecipient\"."
                    )
                } else {
                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(resolvedPhone)}")).apply {
                        putExtra("sms_body", exactMessage)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    val ok = launchIntentIfResolved(intent)
                    CommunicationDraftResult(
                        success = ok,
                        channel = "sms",
                        recipientResolved = "$resolvedName ($resolvedPhone)",
                        exactMessagePreserved = exactMessage,
                        requiresConfirmation = true,
                        message = if (ok) {
                            "Opened SMS draft to $resolvedName with your exact message. Please review and confirm before sending."
                        } else {
                            "No SMS app was available to compose the draft."
                        }
                    )
                }
            }

            normChannel in setOf("email", "mail") -> {
                if (resolvedEmail.isNullOrBlank()) {
                    CommunicationDraftResult(
                        success = false,
                        channel = "email",
                        recipientResolved = resolvedName,
                        exactMessagePreserved = exactMessage,
                        limitationNote = if (!hasContactsPermission()) "Contacts permission is not granted; provide an email address or grant READ_CONTACTS." else null,
                        message = "I could not resolve an email address for \"$cleanRecipient\"."
                    )
                } else {
                    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:${Uri.encode(resolvedEmail)}")).apply {
                        putExtra(Intent.EXTRA_EMAIL, arrayOf(resolvedEmail))
                        if (!subject.isNullOrBlank()) putExtra(Intent.EXTRA_SUBJECT, subject)
                        putExtra(Intent.EXTRA_TEXT, exactMessage)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    val ok = launchIntentIfResolved(intent)
                    CommunicationDraftResult(
                        success = ok,
                        channel = "email",
                        recipientResolved = "$resolvedName ($resolvedEmail)",
                        exactMessagePreserved = exactMessage,
                        requiresConfirmation = true,
                        message = if (ok) {
                            "Opened email draft to $resolvedName ($resolvedEmail) with your exact message. Please review and confirm before sending."
                        } else {
                            "No email app was available to compose the draft."
                        }
                    )
                }
            }

            else -> {
                val targetApp = if (!appQuery.isNullOrBlank()) {
                    appCatalog.findBestAppMatches(appQuery).firstOrNull()
                } else null
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, exactMessage)
                    if (targetApp != null) setPackage(targetApp.packageName)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                val launchTarget = if (targetApp == null) {
                    Intent.createChooser(intent, "Send message to $resolvedName").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                } else {
                    intent
                }
                val ok = launchIntentIfResolved(launchTarget)
                CommunicationDraftResult(
                    success = ok,
                    channel = normChannel.ifBlank { "share" },
                    recipientResolved = resolvedName,
                    exactMessagePreserved = exactMessage,
                    requiresConfirmation = true,
                    limitationNote = "Draft was handed off with your exact text; NYVORA never sends messages silently without confirmation.",
                    message = if (ok) {
                        "Prepared message draft in ${targetApp?.appName ?: "share sheet"} for $resolvedName. Please review and confirm before sending."
                    } else {
                        "Could not open ${targetApp?.appName ?: "a messaging app"} to draft the message."
                    }
                )
            }
        }
    }

    private fun launchIntentIfResolved(intent: Intent): Boolean {
        return try {
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed launching communication intent", e)
            false
        }
    }
}
