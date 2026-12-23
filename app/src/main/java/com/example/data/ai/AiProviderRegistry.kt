package com.example.data.ai

enum class ProviderConnectionStatus(val label: String) {
    ACTIVE("Active"),
    UNCONFIGURED("Not Configured"),
    REQUIRES_OAUTH("Requires OAuth")
}

data class AiProviderInfo(
    val id: String,
    val name: String,
    val models: List<String>,
    val status: ProviderConnectionStatus,
    val detail: String,
    val setupRequirement: String
)

enum class CapabilityTier(val label: String) {
    AVAILABLE("Available"),
    PERMISSION_REQUIRED("Permission Required"),
    OS_RESTRICTED("Android 15 Restricted"),
    CONFIG_REQUIRED("API/OAuth Required")
}

data class CapabilityStatusRow(
    val category: String,
    val feature: String,
    val tier: CapabilityTier,
    val note: String
)

/**
 * Single truthful source of truth for configured AI providers, thinking modes,
 * and non-rooted Android 15 / HyperOS capability status.
 *
 * Strictly excludes Windows / PC / Desktop remote control modules.
 * Zero hardcoded API keys and zero fake "Connected" toggles.
 */
object AiProviderRegistry {

    data class ThinkingModeOption(
        val id: String,
        val label: String,
        val modelLevel: String,
        val description: String
    )

    val thinkingModes: List<ThinkingModeOption> = listOf(
        ThinkingModeOption(
            id = "fast",
            label = "Quick",
            modelLevel = "ThinkingLevel.MINIMAL",
            description = "Fastest responses for everyday voice and short app actions."
        ),
        ThinkingModeOption(
            id = "balanced",
            label = "Balanced",
            modelLevel = "ThinkingLevel.LOW",
            description = "Default blend of speed, clarity, and multi-step planning."
        ),
        ThinkingModeOption(
            id = "deep",
            label = "Deep Thinking",
            modelLevel = "ThinkingLevel.MEDIUM",
            description = "More thorough reasoning for coding, debugging, planning, and analysis."
        )
    )

    val providers: List<AiProviderInfo> = listOf(
        AiProviderInfo(
            id = "firebase_gemini",
            name = "Google Gemini (Firebase AI Logic)",
            models = listOf("gemini-4-hydrogen", "gemini-3.5-flash-lite"),
            status = ProviderConnectionStatus.ACTIVE,
            detail = "Authenticated via Firebase AI Logic & App Check with no embedded API key. Supports streaming chat, planning, vision, and multimodal analysis.",
            setupRequirement = "Pre-configured through Firebase AI Logic."
        ),
        AiProviderInfo(
            id = "openai",
            name = "OpenAI",
            models = listOf("External REST adapter not enabled"),
            status = ProviderConnectionStatus.UNCONFIGURED,
            detail = "No API key or backend proxy configured in this build.",
            setupRequirement = "Requires a user-supplied secret proxy or BuildConfig key — not hardcoded."
        ),
        AiProviderInfo(
            id = "anthropic",
            name = "Anthropic Claude",
            models = listOf("External REST adapter not enabled"),
            status = ProviderConnectionStatus.UNCONFIGURED,
            detail = "No API key or backend proxy configured in this build.",
            setupRequirement = "Requires a user-supplied secret proxy or BuildConfig key — not hardcoded."
        ),
        AiProviderInfo(
            id = "groq",
            name = "Groq",
            models = listOf("External REST adapter not enabled"),
            status = ProviderConnectionStatus.UNCONFIGURED,
            detail = "No API key or backend proxy configured in this build.",
            setupRequirement = "Requires a user-supplied secret proxy or BuildConfig key — not hardcoded."
        ),
        AiProviderInfo(
            id = "google_workspace",
            name = "Google Workspace (Gmail / Drive / Calendar)",
            models = listOf("OAuth 2.0"),
            status = ProviderConnectionStatus.REQUIRES_OAUTH,
            detail = "Direct cloud access to Gmail, Calendar, Drive, and Docs is not linked.",
            setupRequirement = "Requires explicit Google OAuth consent and scopes."
        ),
        AiProviderInfo(
            id = "maps_places",
            name = "Maps & Places SDK",
            models = listOf("External SDK"),
            status = ProviderConnectionStatus.UNCONFIGURED,
            detail = "Location-aware intents launch the installed Maps app via Android intents instead of querying a billed Places API.",
            setupRequirement = "Optional Maps API key via Secrets panel if embedded maps are later requested."
        )
    )

    fun buildCapabilityMatrix(
        micGranted: Boolean,
        cameraGranted: Boolean,
        notificationsGranted: Boolean,
        accessibilityEnabled: Boolean,
        overlayGranted: Boolean,
        screenCaptureActive: Boolean,
        notificationListenerEnabled: Boolean,
        safGranted: Boolean
    ): List<CapabilityStatusRow> = listOf(
        CapabilityStatusRow(
            category = "AI & Reasoning",
            feature = "Gemini Chat, Multimodal Vision & Deep Thinking",
            tier = CapabilityTier.AVAILABLE,
            note = "Firebase AI Logic (gemini-4-hydrogen / gemini-3.5-flash-lite failover) with MINIMAL / LOW / MEDIUM thinking."
        ),
        CapabilityStatusRow(
            category = "Voice & Avatar",
            feature = "English / Urdu / Roman Urdu Voice & Female TTS",
            tier = if (micGranted) CapabilityTier.AVAILABLE else CapabilityTier.PERMISSION_REQUIRED,
            note = "STT + TTS + 22 expression states driven by PCM16 RMS+ZCR heuristic & 2D Canvas overlay."
        ),
        CapabilityStatusRow(
            category = "Personal Memory",
            feature = "Room Notes, To-Do Tasks & Smart Reminders",
            tier = if (notificationsGranted) CapabilityTier.AVAILABLE else CapabilityTier.PERMISSION_REQUIRED,
            note = "Local Room v3 database with AlarmManager.setAndAllowWhileIdle, recurrence, and Complete/Snooze actions."
        ),
        CapabilityStatusRow(
            category = "Visual Lens & Memory",
            feature = "CameraX Live Lens & Explicitly Saved Visual Memories",
            tier = if (cameraGranted) CapabilityTier.AVAILABLE else CapabilityTier.PERMISSION_REQUIRED,
            note = "On-demand frame capture & AI analysis; explicit save only. No hidden capture or facial recognition."
        ),
        CapabilityStatusRow(
            category = "App Discovery & Control",
            feature = "Dynamic App Catalog, Intents & Autonomous UI Steps",
            tier = if (accessibilityEnabled) CapabilityTier.AVAILABLE else CapabilityTier.PERMISSION_REQUIRED,
            note = "Discovers installed apps dynamically; taps, typing, scrolling, and Back/Home require Accessibility."
        ),
        CapabilityStatusRow(
            category = "Media Control",
            feature = "Playback Buttons, Volume & Track Metadata",
            tier = if (notificationListenerEnabled) CapabilityTier.AVAILABLE else CapabilityTier.PERMISSION_REQUIRED,
            note = "AudioManager buttons work without listener; track title/state verification needs Notification Listener."
        ),
        CapabilityStatusRow(
            category = "Screen Observation",
            feature = "MediaProjection Visual Screen Q&A",
            tier = if (screenCaptureActive) CapabilityTier.AVAILABLE else CapabilityTier.PERMISSION_REQUIRED,
            note = "Requires explicit Android consent each session; pauses automatically on sensitive screens."
        ),
        CapabilityStatusRow(
            category = "Floating Bubble",
            feature = "Compact Assistant Overlay",
            tier = if (overlayGranted) CapabilityTier.AVAILABLE else CapabilityTier.PERMISSION_REQUIRED,
            note = "Uses Display Over Other Apps permission with Pause/Stop notification controls."
        ),
        CapabilityStatusRow(
            category = "Files & Scoped Storage",
            feature = "SAF Folder Browsing & Downloads",
            tier = if (safGranted) CapabilityTier.AVAILABLE else CapabilityTier.PERMISSION_REQUIRED,
            note = "Respects Android 15 scoped storage; Android/data and Android/obb remain OS-restricted."
        ),
        CapabilityStatusRow(
            category = "System Boundaries",
            feature = "Force-Stopping Other Apps & Third-Party App Lock",
            tier = CapabilityTier.OS_RESTRICTED,
            note = "Non-rooted Android 15 / HyperOS restricts force-stop & locking other apps. App Lock protects ARMAN JARVIS itself."
        ),
        CapabilityStatusRow(
            category = "External Providers",
            feature = "OpenAI / Claude / Groq / Google Workspace",
            tier = CapabilityTier.CONFIG_REQUIRED,
            note = "Shown honestly as unconfigured until user supplies OAuth scopes or external proxy keys."
        )
    )
}
