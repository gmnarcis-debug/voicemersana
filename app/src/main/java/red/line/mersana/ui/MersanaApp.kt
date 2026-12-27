package red.line.mersana.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import red.line.mersana.ui.screens.SplashScreen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.outlined.Info
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import red.line.mersana.ui.navigation.MersanaRoutes
import red.line.mersana.ui.screens.AboutScreen
import red.line.mersana.ui.screens.HistoryScreen
import red.line.mersana.ui.screens.HomeScreen
import red.line.mersana.ui.screens.PermissionsScreen
import red.line.mersana.ui.screens.SettingsScreen
import red.line.mersana.ui.screens.SpeechLabScreen
import red.line.mersana.ui.theme.MersanaTheme
import red.line.mersana.ui.theme.mersanaStringsFor

private data class NavDestinationItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

@Composable
fun MersanaApp(viewModel: MersanaViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val voiceStatus by viewModel.voiceStatus.collectAsStateWithLifecycle()
    val serviceState by viewModel.serviceState.collectAsStateWithLifecycle()
    val latestCommand by viewModel.latestCommand.collectAsStateWithLifecycle()
    val history by viewModel.commandHistory.collectAsStateWithLifecycle()
    val feedback by viewModel.feedback.collectAsStateWithLifecycle()
    val speechRecognitionState by viewModel.speechRecognitionState.collectAsStateWithLifecycle()
    val speechLanguage by viewModel.speechLanguage.collectAsStateWithLifecycle()
    val modelStatuses by viewModel.modelStatuses.collectAsStateWithLifecycle()
    val speechDiagnostics by viewModel.speechDiagnostics.collectAsStateWithLifecycle()
    val downloadStates by viewModel.downloadStates.collectAsStateWithLifecycle()
    val lastSpeechResult by viewModel.lastSpeechResult.collectAsStateWithLifecycle()
    val parsedSpeechCommand by viewModel.parsedSpeechCommand.collectAsStateWithLifecycle()
    val modelImportMessage by viewModel.modelImportMessage.collectAsStateWithLifecycle()
    val isImportingModel by viewModel.isImportingModel.collectAsStateWithLifecycle()

    val strings = mersanaStringsFor(settings.language)
    val layoutDirection = if (strings.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr

    LaunchedEffect(Unit) {
        viewModel.refreshPermissions()
    }

    var showSplash by rememberSaveable { mutableStateOf(true) }
    LaunchedEffect(Unit) {
        if (showSplash) {
            kotlinx.coroutines.delay(3_000)
            showSplash = false
        }
    }

    val prefs = androidx.compose.ui.platform.LocalContext.current
        .getSharedPreferences("onboarding", android.content.Context.MODE_PRIVATE)
    var showWizard by rememberSaveable { mutableStateOf(!prefs.getBoolean("done", false)) }

    MersanaTheme(themeMode = settings.themeMode) {
        if (showSplash) {
            SplashScreen()
            return@MersanaTheme
        }
        if (showWizard) {
            CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
                red.line.mersana.ui.screens.PermissionWizard(rtl = strings.isRtl, onDone = {
                    prefs.edit().putBoolean("done", true).apply()
                    showWizard = false
                    viewModel.refreshPermissions()
                })
            }
            return@MersanaTheme
        }
        CompositionLocalProvider(LocalLayoutDirection provides layoutDirection) {
            val navController = rememberNavController()
            val backStackEntry by navController.currentBackStackEntryAsState()
            val currentRoute = backStackEntry?.destination?.route ?: MersanaRoutes.ROUTE_HOME

            val speechLabel = if (strings.isRtl) "گفتار" else "Speech"
            val navItems = listOf(
                NavDestinationItem(MersanaRoutes.ROUTE_HOME, strings.navHome, Icons.Rounded.Home, Icons.Outlined.Home, "nav_home"),
                NavDestinationItem(MersanaRoutes.ROUTE_SPEECH_LAB, speechLabel, Icons.Rounded.GraphicEq, Icons.Outlined.GraphicEq, "nav_speech_lab"),
                NavDestinationItem(MersanaRoutes.ROUTE_PERMISSIONS, strings.navPermissions, Icons.Rounded.Shield, Icons.Outlined.Shield, "nav_permissions"),
                NavDestinationItem(MersanaRoutes.ROUTE_ABOUT, strings.navAbout, Icons.Rounded.Info, Icons.Outlined.Info, "nav_about"),
                NavDestinationItem(MersanaRoutes.ROUTE_SETTINGS, strings.navSettings, Icons.Rounded.Settings, Icons.Outlined.Settings, "nav_settings")
            )

            fun navigateTo(route: String) {
                navController.navigate(route) {
                    popUpTo(navController.graph.findStartDestination().id) {
                        saveState = true
                    }
                    launchSingleTop = true
                    restoreState = true
                }
            }

            Scaffold(
                modifier = Modifier.fillMaxSize(),
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    // One shared header gives the inner screens a consistent look.
                    val title = navItems.firstOrNull { it.route == currentRoute }?.label
                    if (title != null && currentRoute != MersanaRoutes.ROUTE_HOME && currentRoute != MersanaRoutes.ROUTE_ABOUT) {
                        androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.primary,
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)) {
                            Text(title, Modifier.fillMaxWidth().statusBarsPadding().padding(20.dp),
                                style = MaterialTheme.typography.headlineSmall)
                        }
                    }
                },
                bottomBar = {
                    Column {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp
                        ) {
                        navItems.forEach { item ->
                            val selected = currentRoute == item.route
                            NavigationBarItem(
                                selected = selected,
                                onClick = { navigateTo(item.route) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = item.label
                                    )
                                },
                                label = {
                                    Text(
                                        text = item.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.TopCenter
                ) {
                    NavHost(
                        navController = navController,
                        startDestination = MersanaRoutes.ROUTE_HOME,
                        modifier = Modifier.widthIn(max = 640.dp)
                    ) {
                        composable(MersanaRoutes.ROUTE_HOME) {
                            HomeScreen(
                                strings = strings,
                                settings = settings,
                                permissions = permissions,
                                voiceStatus = voiceStatus,
                                serviceState = serviceState,
                                latestCommand = latestCommand,
                                feedback = feedback,
                                onStartService = viewModel::startService,
                                onEmergencyStop = { viewModel.stopService(emergency = true) },
                                onValidateCommand = viewModel::validateSampleCommand,
                                onDismissFeedback = viewModel::dismissFeedback,
                                onNavigatePermissions = { navigateTo(MersanaRoutes.ROUTE_PERMISSIONS) },
                                onNavigateHistory = { navigateTo(MersanaRoutes.ROUTE_HISTORY) },
                                onNavigateSettings = { navigateTo(MersanaRoutes.ROUTE_SETTINGS) },
                                onNavigateAbout = { navigateTo(MersanaRoutes.ROUTE_ABOUT) },
                                onSelectTheme = viewModel::setThemeMode,
                                recognitionState = speechRecognitionState,
                                onStartRecording = viewModel::startSpeechTest,
                                onStopRecording = viewModel::stopSpeechTest,
                                onRefreshPermissions = viewModel::refreshPermissions,
                                onOpenSpeech = { navigateTo(MersanaRoutes.ROUTE_SPEECH_LAB) },
                                onOpenGuide = { navigateTo(MersanaRoutes.ROUTE_GUIDE) },
                                onOpenRoutines = { navigateTo(MersanaRoutes.ROUTE_ROUTINES) }
                            )
                        }
                        composable(MersanaRoutes.ROUTE_SPEECH_LAB) {
                            SpeechLabScreen(
                                strings = strings,
                                permissions = permissions,
                                activeLanguage = speechLanguage,
                                modelStatuses = modelStatuses,
                                downloadStates = downloadStates,
                                diagnostics = speechDiagnostics,
                                recognitionState = speechRecognitionState,
                                lastSpeechResult = lastSpeechResult,
                                parsedCommand = parsedSpeechCommand,
                                modelMessage = modelImportMessage,
                                isImportingModel = isImportingModel,
                                onSelectLanguage = viewModel::selectSpeechLanguage,
                                onSelectFaModel = viewModel::selectFaModel,
                                onStartRecording = viewModel::startSpeechTest,
                                onStopRecording = viewModel::stopSpeechTest,
                                onClearResult = viewModel::clearSpeechResult,
                                onDownloadModel = viewModel::downloadModel,
                                onCancelDownload = viewModel::cancelModelDownload,
                                onRefreshDownloads = viewModel::refreshDownloads,
                                onImportModel = viewModel::importSpeechModel,
                                onDeleteModel = viewModel::deleteSpeechModel,
                                onDismissModelMessage = viewModel::dismissModelMessage,
                                onRefreshPermissions = viewModel::refreshPermissions
                            )
                        }
                        composable(MersanaRoutes.ROUTE_PERMISSIONS) {
                            PermissionsScreen(
                                strings = strings,
                                permissions = permissions,
                                onRefresh = viewModel::refreshPermissions,
                                onStartService = viewModel::startService,
                                onStopService = { viewModel.stopService(emergency = false) },
                                accessibilityIntentProvider = viewModel::createAccessibilityIntent,
                                notificationIntentProvider = viewModel::createNotificationIntent,
                                appDetailsIntentProvider = viewModel::createAppDetailsIntent
                            )
                        }
                        composable(MersanaRoutes.ROUTE_HISTORY) {
                            HistoryScreen(
                                strings = strings,
                                history = history,
                                onClearAll = viewModel::clearHistory
                            )
                        }
                        composable(MersanaRoutes.ROUTE_SETTINGS) {
                            SettingsScreen(
                                strings = strings,
                                settings = settings,
                                onSelectLanguage = viewModel::setLanguage,
                                onSelectTheme = viewModel::setThemeMode,
                                onToggleNotifications = viewModel::setNotificationsEnabled,
                                onToggleSaveHistory = viewModel::setSaveHistory,
                                onToggleOfflineBadge = viewModel::setShowOfflineBadge,
                                onToggleRequireConfirmation = viewModel::setRequireConfirmation,
                                onTogglePersistentNotification = viewModel::setPersistentNotification,
                                onNavigateAbout = { navigateTo(MersanaRoutes.ROUTE_ABOUT) }
                            )
                        }
                        composable(MersanaRoutes.ROUTE_GUIDE) {
                            red.line.mersana.ui.screens.GuideScreen(strings.isRtl, onPermissions = { showWizard = true })
                        }
                        composable(MersanaRoutes.ROUTE_ROUTINES) {
                            red.line.mersana.ui.screens.RoutinesScreen(strings.isRtl)
                        }
                        composable(MersanaRoutes.ROUTE_ABOUT) {
                            AboutScreen(strings = strings)
                        }
                    }
                }
            }
        }
    }
}
