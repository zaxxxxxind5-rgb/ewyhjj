package com.example.ui.navigation

object NyvoraRoutes {
    const val SPLASH = "splash"
    const val WELCOME = "welcome"
    const val HOME = "home"
    const val LIVE_VOICE = "live_voice"
    const val CHAT = "chat"
    const val AVATAR = "avatar"
    const val TASK_PROGRESS = "task_progress"
    const val APPS = "apps"
    const val SCREEN_OBSERVATION = "screen_observation"
    const val BUBBLE_SETTINGS = "bubble_settings"
    const val DEVICE_CONTROL = "device_control"
    const val TUTORIAL_CONFIG = "tutorial_config"
    const val FILES = "files"
    const val MEMORY = "memory"
    const val VOICE_SETTINGS = "voice_settings"
    const val CUSTOM_VOICE = "custom_voice"
    const val PERSONALITY_SETTINGS = "personality_settings"
    const val LANGUAGE_SETTINGS = "language_settings"
    const val PERMISSIONS = "permissions"
    const val API_USAGE = "api_usage"
    const val PRIVACY_SECURITY = "privacy_security"
    const val ADVANCED_SETTINGS = "advanced_settings"
    const val ABOUT = "about"
    const val SETTINGS_HUB = "settings_hub"
    const val VISUAL_LENS = "visual_lens"
    const val NOTES_REMINDERS = "notes_reminders"
    const val VISUAL_MEMORIES = "visual_memories"
    const val AI_PROVIDERS = "ai_providers"
    const val DIAGNOSTICS = "diagnostics"
    const val AGENTS = "agents"
    const val MODES = "modes"
    const val AGENT_CENTER = "agent_center"
    const val AGENT_WORKSPACE = "agent_workspace"
    const val MEDIA_STUDIO = "media_studio"
    const val CODING_WORKSPACE = "coding_workspace"
    const val GOOGLE_SYNC = "google_sync"

    val bottomNavRoutes = linkedSetOf(
        HOME,
        LIVE_VOICE,
        AGENTS,
        MODES,
        CHAT,
        TASK_PROGRESS,
        SETTINGS_HUB
    )
}
