package io.pixdroid.navigation

object NavRoutes {
    const val CHAT = "chat"
    const val VOICE_SETTINGS = "voice_settings"
    const val APP_SETTINGS = "app_settings?localOnly={localOnly}"
    const val SETUP = "setup"
    const val PREFERENCES = "preferences"
    const val PREFERENCES_SECTION = "preferences/{section}"
    const val MEMORY = "memory"
    const val RATINGS = "ratings"
    const val DEBUG = "debug"
    const val TOOLS = "tools"
    const val PERMISSIONS = "permissions"
    const val ROUTINES = "routines"
    const val MODELS = "models"
    const val VISION_MODELS = "vision_models"
    const val WELCOME = "welcome"
    const val TRANSLATE = "translate"
    const val BRIEF = "brief"
    const val ASSISTANT_MODES = "assistant_modes"

    fun appSettings(localOnly: Boolean = false): String =
        "app_settings?localOnly=$localOnly"
}
