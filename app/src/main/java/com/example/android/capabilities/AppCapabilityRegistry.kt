package com.example.android.capabilities

import com.example.domain.models.InstalledAppCapability

/**
 * Modular adapter contract enabling NYVORA to discover, describe, and interact with ANY
 * installed Android app via generic intent/OS/UI capabilities instead of hardcoded app lists.
 */
interface AppCapabilityAdapter {
    val adapterId: String
    val displayName: String
    fun supports(app: InstalledAppCapability): Boolean
    fun describeCapabilities(app: InstalledAppCapability): List<String>
}

class MediaCapabilityAdapter : AppCapabilityAdapter {
    override val adapterId: String = "media_adapter"
    override val displayName: String = "Media Playback & Search"

    override fun supports(app: InstalledAppCapability): Boolean {
        val cat = app.categoryHint.lowercase()
        return app.supportsMediaPlaySearch ||
            app.supportsMediaContentView ||
            "video" in cat ||
            "music" in cat ||
            "media_play_search" in app.capabilities ||
            "media_view" in app.capabilities
    }

    override fun describeCapabilities(app: InstalledAppCapability): List<String> = buildList {
        if (app.supportsMediaPlaySearch) add("play_from_search_intent")
        if (app.supportsMediaContentView) add("play_audio_video_uri")
        if (app.supportsSearchIntent) add("in_app_search_intent")
        add("media_key_dispatch")
        add("accessibility_playback_ui")
    }
}

class CommunicationCapabilityAdapter : AppCapabilityAdapter {
    override val adapterId: String = "communication_adapter"
    override val displayName: String = "Messaging & Email"

    override fun supports(app: InstalledAppCapability): Boolean {
        val cat = app.categoryHint.lowercase()
        return app.supportsSmsTo ||
            app.supportsMailTo ||
            ("messaging" in cat && app.supportsSendIntent) ||
            "sms_compose" in app.capabilities ||
            "email_compose" in app.capabilities
    }

    override fun describeCapabilities(app: InstalledAppCapability): List<String> = buildList {
        if (app.supportsSmsTo) add("compose_sms_intent")
        if (app.supportsMailTo) add("compose_email_intent")
        if (app.supportsSendIntent) add("share_text_or_media")
        add("accessibility_chat_workflow")
    }
}

class BrowserCapabilityAdapter : AppCapabilityAdapter {
    override val adapterId: String = "browser_adapter"
    override val displayName: String = "Web & Browser Navigation"

    override fun supports(app: InstalledAppCapability): Boolean {
        return app.supportsBrowsableView ||
            "https" in app.supportedSchemes ||
            "browser" in app.categoryHint.lowercase()
    }

    override fun describeCapabilities(app: InstalledAppCapability): List<String> = buildList {
        add("open_https_url")
        if (app.supportsSearchIntent) add("web_search_intent")
        add("accessibility_page_navigation")
    }
}

class FileCapabilityAdapter : AppCapabilityAdapter {
    override val adapterId: String = "file_adapter"
    override val displayName: String = "Files & Documents"

    override fun supports(app: InstalledAppCapability): Boolean {
        return app.supportsDocumentOpen ||
            "file" in app.categoryHint.lowercase() ||
            "document_open" in app.capabilities
    }

    override fun describeCapabilities(app: InstalledAppCapability): List<String> = buildList {
        if (app.supportsDocumentOpen) add("open_document_provider")
        if (app.supportsViewIntent) add("view_content_uri")
        if (app.supportsSendIntent) add("receive_shared_file")
    }
}

class GenericAppAdapter : AppCapabilityAdapter {
    override val adapterId: String = "generic_ui_adapter"
    override val displayName: String = "Launcher & Accessibility UI"

    override fun supports(app: InstalledAppCapability): Boolean = true

    override fun describeCapabilities(app: InstalledAppCapability): List<String> = buildList {
        if (app.isLaunchable && app.isEnabled) add("launch")
        if (app.supportsSearchIntent) add("search_intent")
        if (app.supportsViewIntent) add("view_intent")
        if (app.supportsSendIntent) add("share_intent")
        add("accessibility_tap_scroll_input")
    }
}

/**
 * Dynamic registry resolving which capability adapters apply to any discovered Android app.
 * Third-party or future app-specific adapters can be registered without modifying the agent core.
 */
class AppCapabilityRegistry {
    private val adapters = mutableListOf<AppCapabilityAdapter>(
        MediaCapabilityAdapter(),
        CommunicationCapabilityAdapter(),
        BrowserCapabilityAdapter(),
        FileCapabilityAdapter(),
        GenericAppAdapter()
    )

    fun registerAdapter(adapter: AppCapabilityAdapter) {
        synchronized(adapters) {
            adapters.removeAll { it.adapterId == adapter.adapterId }
            // Keep custom/specialized adapters ahead of GenericAppAdapter
            val genericIdx = adapters.indexOfFirst { it.adapterId == "generic_ui_adapter" }
            if (genericIdx >= 0) {
                adapters.add(genericIdx, adapter)
            } else {
                adapters.add(adapter)
            }
        }
    }

    fun getRegisteredAdapters(): List<AppCapabilityAdapter> = synchronized(adapters) {
        adapters.toList()
    }

    fun resolveAdaptersFor(app: InstalledAppCapability): List<AppCapabilityAdapter> {
        return synchronized(adapters) {
            adapters.filter { it.supports(app) }
        }
    }

    fun resolveAdapterIds(app: InstalledAppCapability): List<String> {
        return resolveAdaptersFor(app).map { it.adapterId }
    }

    fun findAppsForAdapter(
        adapterId: String,
        installedApps: List<InstalledAppCapability>
    ): List<InstalledAppCapability> {
        val adapter = synchronized(adapters) { adapters.firstOrNull { it.adapterId == adapterId } }
            ?: return emptyList()
        return installedApps.filter { it.isEnabled && adapter.supports(it) }
    }

    fun buildPromptCapabilitySummary(
        installedApps: List<InstalledAppCapability>,
        maxApps: Int = 55
    ): String {
        val prioritized = installedApps
            .sortedWith(
                compareByDescending<InstalledAppCapability> { it.isLaunchable && it.isEnabled }
                    .thenByDescending { it.discoveredAdapters.size }
                    .thenBy { it.appName.lowercase() }
            )
            .take(maxApps)

        return prioritized.joinToString("\n") { app ->
            val adapterList = if (app.discoveredAdapters.isNotEmpty()) {
                app.discoveredAdapters
            } else {
                resolveAdapterIds(app)
            }
            val schemes = if (app.supportedSchemes.isNotEmpty()) " schemes=${app.supportedSchemes.joinToString("/")}" else ""
            "- ${app.appName} (${app.packageName}) adapters=[${adapterList.joinToString(",")}] caps=[${app.capabilities.joinToString(",")}]$schemes"
        }
    }
}
