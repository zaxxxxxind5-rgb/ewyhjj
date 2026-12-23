package com.example.android.launcher

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Dynamically monitors ACTION_PACKAGE_ADDED, ACTION_PACKAGE_REMOVED, ACTION_PACKAGE_REPLACED,
 * and ACTION_PACKAGE_CHANGED across Android 11–15 so newly installed or removed applications
 * appear immediately in AppCatalogManager without restarting NYVORA.
 */
class PackageChangeReceiver(
    private val appCatalog: AppCatalogManager
) : BroadcastReceiver() {
    companion object {
        private const val TAG = "PackageChangeReceiver"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context?, intent: Intent?) {
        val action = intent?.action ?: return
        val packageName = intent.data?.schemeSpecificPart
        Log.i(TAG, "Package event received: action=$action package=$packageName")
        scope.launch {
            appCatalog.onPackageLifecycleEvent(action, packageName)
        }
    }
}

class PackageChangeMonitor(
    private val context: Context,
    private val appCatalog: AppCatalogManager
) {
    private val receiver = PackageChangeReceiver(appCatalog)
    @Volatile
    private var registered = false

    fun register() {
        if (registered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        runCatching {
            ContextCompat.registerReceiver(
                context.applicationContext,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            registered = true
        }
    }

    fun unregister() {
        if (!registered) return
        runCatching {
            context.applicationContext.unregisterReceiver(receiver)
        }
        registered = false
    }
}
