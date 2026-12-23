package io.pixdroid

import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.pixdroid.core.data.remote.WebSocketClient
import io.pixdroid.core.ui.theme.PixDroidTheme
import io.pixdroid.feature.chat.screen.ChatScreen
import io.pixdroid.feature.chat.screen.VoiceSettingsScreen
import io.pixdroid.navigation.NavRoutes
import io.pixdroid.prefs.MemoryScreen
import io.pixdroid.prefs.PreferencesScreen
import io.pixdroid.settings.AppSettingsScreen
import io.pixdroid.setup.SetupWizardScreen
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

class MainActivity : ComponentActivity() {
    companion object {
        /** A screen a widget asked for; the NavHost opens it as soon as it can. */
        val pendingRoute = androidx.compose.runtime.mutableStateOf<String?>(null)
    }


    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* User choice recorded; no further action needed. */ }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openReviewIfAsked(intent)
    }

    /** The daily brief widget opens the report's own chat. */
    private fun openReviewIfAsked(intent: android.content.Intent?) {
        if (intent?.getBooleanExtra(io.pixdroid.widget.PixDailyWidget.EXTRA_OPEN_BRIEF, false) == true) {
            intent.removeExtra(io.pixdroid.widget.PixDailyWidget.EXTRA_OPEN_BRIEF)
            pendingRoute.value = NavRoutes.BRIEF
        }
        if (intent?.getBooleanExtra(io.pixdroid.widget.PixDailyWidget.EXTRA_OPEN_REVIEW, false) != true) return
        intent.removeExtra(io.pixdroid.widget.PixDailyWidget.EXTRA_OPEN_REVIEW)
        lifecycleScope.launch {
            runCatching {
                org.koin.core.context.GlobalContext.get().get<io.pixdroid.core.domain.repository.ChatRepository>()
                    .selectConversation(io.pixdroid.core.domain.model.Conversation.DAILY_REVIEW_ID)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()
        openReviewIfAsked(intent)
        enableEdgeToEdge()
        setContent {
            val themeChoice by io.pixdroid.core.ui.theme.ThemeSettings.choice.collectAsState()
            val darkTheme = when (themeChoice.mode) {
                io.pixdroid.core.ui.theme.ThemeMode.SYSTEM -> androidx.compose.foundation.isSystemInDarkTheme()
                io.pixdroid.core.ui.theme.ThemeMode.LIGHT -> false
                io.pixdroid.core.ui.theme.ThemeMode.DARK -> true
            }
            // Keep status and navigation bar icons readable on both light and dark backgrounds.
            androidx.compose.runtime.DisposableEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (darkTheme) {
                        androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (darkTheme) {
                        androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    }
                )
                onDispose { }
            }
            PixDroidTheme {
                val navController = rememberNavController()
                val wsClient: WebSocketClient = koinInject()

                // Observe setup_required state from server
                LaunchedEffect(Unit) {
                    wsClient.setupRequired.collect { required ->
                        if (required) {
                            val current = navController.currentDestination?.route
                            if (current != NavRoutes.SETUP) {
                                navController.navigate(NavRoutes.SETUP) {
                                    launchSingleTop = true
                                }
                            }
                        }
                    }
                }

                val pending by pendingRoute
                LaunchedEffect(pending) {
                    pending?.let { route ->
                        pendingRoute.value = null
                        runCatching { navController.navigate(route) }
                    }
                }
                val ctx = androidx.compose.ui.platform.LocalContext.current
                val firstRun = remember { !io.pixdroid.prefs.PixPrefs.from(ctx).permissionsShown }
                val needsSetup = remember { !io.pixdroid.prefs.PixPrefs.from(ctx).setupShown }
                NavHost(
                    navController = navController,
                    startDestination = when {
                        needsSetup -> NavRoutes.WELCOME
                        firstRun -> NavRoutes.PERMISSIONS
                        else -> NavRoutes.CHAT
                    },
                ) {
                    composable(NavRoutes.WELCOME) {
                        io.pixdroid.prefs.SetupWizardScreen(onDone = {
                            val next = if (firstRun) NavRoutes.PERMISSIONS else NavRoutes.CHAT
                            navController.navigate(next) { popUpTo(NavRoutes.WELCOME) { inclusive = true } }
                        })
                    }
                    composable(NavRoutes.PERMISSIONS) {
                        io.pixdroid.prefs.PermissionsScreen(onDone = {
                            io.pixdroid.prefs.PixPrefs.from(ctx).permissionsShown = true
                            if (navController.previousBackStackEntry == null) {
                                navController.navigate(NavRoutes.CHAT) { popUpTo(NavRoutes.PERMISSIONS) { inclusive = true } }
                            } else {
                                navController.popBackStack()
                            }
                        })
                    }
                    composable(NavRoutes.CHAT) {
                        val debugApi: io.pixdroid.backend.config.ConfigApiClient = org.koin.compose.koinInject()
                        ChatScreen(
                            onNavigateToSettings = { navController.navigate(NavRoutes.PREFERENCES) },
                            debugOn = { io.pixdroid.prefs.DebugReport.isOn(debugApi) },
                            debugText = { io.pixdroid.prefs.DebugReport.text(debugApi) },
                        )
                    }
                    composable(NavRoutes.VOICE_SETTINGS) {
                        VoiceSettingsScreen(onNavigateBack = { navController.popBackStack() })
                    }
                    composable(NavRoutes.PREFERENCES) {
                        PreferencesScreen(
                            onBack = { navController.popBackStack() },
                            onOpenSection = { navController.navigate("preferences/$it") },
                            onOpenBrief = { navController.navigate(NavRoutes.BRIEF) },
                            onOpenMemory = { navController.navigate(NavRoutes.MEMORY) },
                            onOpenRatings = { navController.navigate(NavRoutes.RATINGS) },
                            onOpenTranslate = { navController.navigate(NavRoutes.TRANSLATE) },
                            onOpenPermissions = { navController.navigate(NavRoutes.PERMISSIONS) },
                            onOpenRoutines = { navController.navigate(NavRoutes.ROUTINES) },
                            onOpenModels = { navController.navigate(NavRoutes.MODELS) },
                            onOpenVisionModels = { navController.navigate(NavRoutes.VISION_MODELS) },
                            onOpenVoice = { navController.navigate(NavRoutes.VOICE_SETTINGS) },
                            onOpenModes = { navController.navigate(NavRoutes.ASSISTANT_MODES) },
                            onOpenAppSettings = { navController.navigate(NavRoutes.appSettings()) },
                            onOpenTools = { navController.navigate(NavRoutes.TOOLS) },
                            onOpenDebug = { navController.navigate(NavRoutes.DEBUG) },
                            onShowReview = {
                                navController.popBackStack(NavRoutes.CHAT, false)
                            },
                        )
                    }
                    composable(NavRoutes.ASSISTANT_MODES) {
                        io.pixdroid.modes.ModesScreen(onBack = { navController.popBackStack() })
                    }
                    composable(NavRoutes.BRIEF) {
                        io.pixdroid.brief.BriefScreen(
                            onBack = { navController.popBackStack() },
                            onOpenSettings = { navController.navigate("preferences/features") },
                        )
                    }
                    composable(NavRoutes.TRANSLATE) {
                        io.pixdroid.prefs.TranslateScreen(onBack = { navController.popBackStack() })
                    }
                    composable(NavRoutes.ROUTINES) {
                        io.pixdroid.prefs.RoutinesScreen(onBack = { navController.popBackStack() })
                    }
                    composable(NavRoutes.MODELS) {
                        io.pixdroid.prefs.ModelsScreen(onBack = { navController.popBackStack() })
                    }
                    composable(NavRoutes.VISION_MODELS) {
                        io.pixdroid.prefs.ModelsScreen(onBack = { navController.popBackStack() }, vision = true)
                    }
                    composable(NavRoutes.TOOLS) {
                        io.pixdroid.prefs.ToolsScreen(onBack = { navController.popBackStack() })
                    }
                    composable(NavRoutes.PREFERENCES_SECTION) { entry ->
                        PreferencesScreen(
                            onBack = { navController.popBackStack() },
                            section = entry.arguments?.getString("section"),
                            onOpenMemory = { navController.navigate(NavRoutes.MEMORY) },
                            onOpenRatings = { navController.navigate(NavRoutes.RATINGS) },
                            onOpenTranslate = { navController.navigate(NavRoutes.TRANSLATE) },
                            onOpenPermissions = { navController.navigate(NavRoutes.PERMISSIONS) },
                            onOpenRoutines = { navController.navigate(NavRoutes.ROUTINES) },
                            onOpenModels = { navController.navigate(NavRoutes.MODELS) },
                            onOpenVisionModels = { navController.navigate(NavRoutes.VISION_MODELS) },
                            onOpenVoice = { navController.navigate(NavRoutes.VOICE_SETTINGS) },
                            onOpenModes = { navController.navigate(NavRoutes.ASSISTANT_MODES) },
                            onOpenAppSettings = { navController.navigate(NavRoutes.appSettings()) },
                            onOpenTools = { navController.navigate(NavRoutes.TOOLS) },
                            onOpenDebug = { navController.navigate(NavRoutes.DEBUG) },
                            onShowReview = {
                                navController.popBackStack(NavRoutes.CHAT, false)
                            },
                        )
                    }
                    composable(NavRoutes.TRANSLATE) {
                        io.pixdroid.prefs.TranslateScreen(onBack = { navController.popBackStack() })
                    }
                    composable(NavRoutes.ROUTINES) {
                        io.pixdroid.prefs.RoutinesScreen(onBack = { navController.popBackStack() })
                    }
                    composable(NavRoutes.TOOLS) {
                        io.pixdroid.prefs.ToolsScreen(onBack = { navController.popBackStack() })
                    }
                    composable(NavRoutes.DEBUG) {
                        io.pixdroid.prefs.DebugScreen(onBack = { navController.popBackStack() })
                    }
                    composable(NavRoutes.RATINGS) {
                        io.pixdroid.prefs.RatingsScreen(onBack = { navController.popBackStack() })
                    }
                    composable(NavRoutes.MEMORY) {
                        MemoryScreen(onBack = { navController.popBackStack() })
                    }
                    composable(
                        NavRoutes.APP_SETTINGS,
                        arguments = listOf(
                            navArgument("localOnly") {
                                type = NavType.BoolType
                                defaultValue = false
                            },
                        ),
                    ) {
                        AppSettingsScreen(
                            onNavigateBack = { navController.popBackStack() },
                        )
                    }
                    composable(NavRoutes.SETUP) {
                        SetupWizardScreen(
                            onSetupComplete = {
                                navController.navigate(NavRoutes.CHAT) {
                                    popUpTo(NavRoutes.CHAT) { inclusive = true }
                                }
                            },
                        )
                    }
                }
            }
        }
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
