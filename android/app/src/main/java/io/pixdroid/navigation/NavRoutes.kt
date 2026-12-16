package io.pixdroid.navigation

object NavRoutes {
    const val CHAT = "chat"
    const val SETTINGS = "settings"
    const val BACKEND_SETTINGS = "backend_settings"
    const val BACKEND_SETTINGS_LIST = "backend_settings_list"
    const val BACKEND_SETTINGS_SECTION = "backend_settings/{sectionKey}"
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
    const val WELCOME = "welcome"
    const val TRANSLATE = "translate"

    fun appSettings(localOnly: Boolean = false): String =
        "app_settings?localOnly=$localOnly"
}
