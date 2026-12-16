package io.pixdroid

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
import androidx.navigation.compose.navigation
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.pixdroid.backend.config.ConfigSectionDetailScreen
import io.pixdroid.backend.config.ConfigSectionListScreen
import io.pixdroid.backend.config.ConfigViewModel
import io.pixdroid.core.data.remote.WebSocketClient
import io.pixdroid.core.ui.theme.PixDroidTheme
import io.pixdroid.feature.chat.screen.ChatScreen
import io.pixdroid.feature.chat.screen.SettingsScreen
import io.pixdroid.navigation.NavRoutes
import io.pixdroid.prefs.MemoryScreen
import io.pixdroid.prefs.PreferencesScreen
import io.pixdroid.settings.AppSettingsScreen
import io.pixdroid.setup.SetupWizardScreen
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

class MainActivity : ComponentActivity() {

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* User choice recorded; no further action needed. */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestNotificationPermissionIfNeeded()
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
                        ChatScreen(
                            onNavigateToSettings = { navController.navigate(NavRoutes.SETTINGS) }
                        )
                    }
                    composable(NavRoutes.SETTINGS) {
                        SettingsScreen(
                            onNavigateBack = { navController.popBackStack() },
                            onNavigateToBackendSettings = { navController.navigate(NavRoutes.BACKEND_SETTINGS) },
                            onNavigateToAppSettings = { navController.navigate(NavRoutes.appSettings()) },
                            onNavigateToPreferences = { navController.navigate(NavRoutes.PREFERENCES) },
                            onNavigateToMemory = { navController.navigate(NavRoutes.MEMORY) },
                        )
                    }
                    composable(NavRoutes.PREFERENCES) {
                        PreferencesScreen(
                            onBack = { navController.popBackStack() },
                            onOpenSection = { navController.navigate("preferences/$it") },
                            onOpenMemory = { navController.navigate(NavRoutes.MEMORY) },
                            onOpenRatings = { navController.navigate(NavRoutes.RATINGS) },
                            onOpenTranslate = { navController.navigate(NavRoutes.TRANSLATE) },
                            onOpenPermissions = { navController.navigate(NavRoutes.PERMISSIONS) },
                            onOpenRoutines = { navController.navigate(NavRoutes.ROUTINES) },
                            onOpenModels = { navController.navigate(NavRoutes.MODELS) },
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
                    composable(NavRoutes.MODELS) {
                        io.pixdroid.prefs.ModelsScreen(onBack = { navController.popBackStack() })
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
                    navigation(
                        route = NavRoutes.BACKEND_SETTINGS,
                        startDestination = NavRoutes.BACKEND_SETTINGS_LIST,
                    ) {
                        composable(NavRoutes.BACKEND_SETTINGS_LIST) { entry ->
                            val parentEntry = remember(entry) {
                                navController.getBackStackEntry(NavRoutes.BACKEND_SETTINGS)
                            }
                            val viewModel: ConfigViewModel = koinViewModel(viewModelStoreOwner = parentEntry)
                            ConfigSectionListScreen(
                                onNavigateBack = { navController.popBackStack() },
                                onSectionSelected = { sectionKey ->
                                    navController.navigate("backend_settings/$sectionKey")
                                },
                                onNavigateToAppSettings = {
                                    navController.navigate(NavRoutes.appSettings(localOnly = true))
                                },
                                viewModel = viewModel,
                            )
                        }
                        composable(
                            NavRoutes.BACKEND_SETTINGS_SECTION,
                            arguments = listOf(navArgument("sectionKey") { type = NavType.StringType }),
                        ) { entry ->
                            val parentEntry = remember(entry) {
                                navController.getBackStackEntry(NavRoutes.BACKEND_SETTINGS)
                            }
                            val viewModel: ConfigViewModel = koinViewModel(viewModelStoreOwner = parentEntry)
                            ConfigSectionDetailScreen(
                                sectionKey = entry.arguments?.getString("sectionKey") ?: "",
                                onNavigateBack = { navController.popBackStack() },
                                viewModel = viewModel,
                            )
                        }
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
