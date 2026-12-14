package moe.https.syncthing

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import moe.https.syncthing.core.CORE_STATUS_POLL_INTERVAL_MILLIS
import moe.https.syncthing.core.CoreState
import moe.https.syncthing.core.GuiTlsFile
import moe.https.syncthing.core.SyncthingDevice
import moe.https.syncthing.core.SyncthingFolder
import moe.https.syncthing.core.SyncthingPendingDevice
import moe.https.syncthing.core.SyncthingPendingFolder
import moe.https.syncthing.generated.resources.Res
import moe.https.syncthing.generated.resources.about_page_about
import moe.https.syncthing.generated.resources.about_page_licenses
import moe.https.syncthing.generated.resources.common_action_back
import moe.https.syncthing.generated.resources.common_action_refresh
import moe.https.syncthing.generated.resources.common_advanced
import moe.https.syncthing.generated.resources.common_label_device
import moe.https.syncthing.generated.resources.common_label_folder
import moe.https.syncthing.generated.resources.common_save_failed
import moe.https.syncthing.generated.resources.core_page_home
import moe.https.syncthing.generated.resources.device_action_add_device
import moe.https.syncthing.generated.resources.device_action_pause_all
import moe.https.syncthing.generated.resources.device_action_resume_all
import moe.https.syncthing.generated.resources.device_page_connections
import moe.https.syncthing.generated.resources.folder_action_add_folder
import moe.https.syncthing.generated.resources.folder_action_pause_all
import moe.https.syncthing.generated.resources.folder_action_rescan_all
import moe.https.syncthing.generated.resources.folder_action_resume_all
import moe.https.syncthing.generated.resources.folder_page_folders
import moe.https.syncthing.generated.resources.recent_page_recent_changes
import moe.https.syncthing.generated.resources.setting_action_restart_core
import moe.https.syncthing.generated.resources.setting_https_certificate
import moe.https.syncthing.generated.resources.setting_https_private_key
import moe.https.syncthing.generated.resources.setting_page_appearance
import moe.https.syncthing.generated.resources.setting_page_automation
import moe.https.syncthing.generated.resources.setting_page_background_running
import moe.https.syncthing.generated.resources.setting_page_backup
import moe.https.syncthing.generated.resources.setting_page_battery_conditions
import moe.https.syncthing.generated.resources.setting_page_common
import moe.https.syncthing.generated.resources.setting_page_connection
import moe.https.syncthing.generated.resources.setting_page_core_management
import moe.https.syncthing.generated.resources.setting_page_debug
import moe.https.syncthing.generated.resources.setting_page_developer_settings
import moe.https.syncthing.generated.resources.setting_page_discovery_servers
import moe.https.syncthing.generated.resources.setting_page_ignored
import moe.https.syncthing.generated.resources.setting_page_language_region
import moe.https.syncthing.generated.resources.setting_page_listen_addresses
import moe.https.syncthing.generated.resources.setting_page_local_network_permission
import moe.https.syncthing.generated.resources.setting_page_location_permission
import moe.https.syncthing.generated.resources.setting_page_network_conditions
import moe.https.syncthing.generated.resources.setting_page_permissions
import moe.https.syncthing.generated.resources.setting_page_settings
import moe.https.syncthing.generated.resources.setting_page_storage
import moe.https.syncthing.generated.resources.setting_page_storage_permission
import moe.https.syncthing.generated.resources.setting_page_time_ranges
import moe.https.syncthing.generated.resources.setting_page_webui
import moe.https.syncthing.generated.resources.setting_saved_restart_required
import moe.https.syncthing.generated.resources.setting_tls_file_selected
import moe.https.syncthing.generated.resources.webui_page_webui
import moe.https.syncthing.ui.component.AdaptiveTopAppBar
import moe.https.syncthing.ui.component.AppNavigationBar
import moe.https.syncthing.ui.component.BlurredSmallTopAppBar
import moe.https.syncthing.ui.component.SnackbarMessages
import moe.https.syncthing.ui.component.barBackdropSource
import moe.https.syncthing.ui.component.rememberBarBackdrop
import moe.https.syncthing.ui.model.AppLanguage
import moe.https.syncthing.ui.model.AppPage
import moe.https.syncthing.ui.model.AppThemeMode
import moe.https.syncthing.ui.model.MainUiState
import moe.https.syncthing.ui.screen.AboutScreen
import moe.https.syncthing.ui.screen.CoreScreen
import moe.https.syncthing.ui.screen.DevSettingPage
import moe.https.syncthing.ui.screen.DevicesScreen
import moe.https.syncthing.ui.screen.EditDeviceScreen
import moe.https.syncthing.ui.screen.EditFolderScreen
import moe.https.syncthing.ui.screen.FoldersScreen
import moe.https.syncthing.ui.screen.LicenceScreen
import moe.https.syncthing.ui.screen.LogScreen
import moe.https.syncthing.ui.screen.RecentChangesScreen
import moe.https.syncthing.ui.screen.SettingAutomationScreen
import moe.https.syncthing.ui.screen.SettingBackgroundRunningAdvancedPage
import moe.https.syncthing.ui.screen.SettingBackgroundRunningBatteryPage
import moe.https.syncthing.ui.screen.SettingBackgroundRunningDurationPage
import moe.https.syncthing.ui.screen.SettingBackgroundRunningNetworkPage
import moe.https.syncthing.ui.screen.SettingBackgroundRunningPage
import moe.https.syncthing.ui.screen.SettingBackupPage
import moe.https.syncthing.ui.screen.SettingCommonScreen
import moe.https.syncthing.ui.screen.SettingConnectionScreen
import moe.https.syncthing.ui.screen.SettingCoreSelectScreen
import moe.https.syncthing.ui.screen.SettingEditDiscoveryScreen
import moe.https.syncthing.ui.screen.SettingEditIgnoredItemPage
import moe.https.syncthing.ui.screen.SettingEditListenScreen
import moe.https.syncthing.ui.screen.SettingLanguageRegionPage
import moe.https.syncthing.ui.screen.SettingLocalNetworkPermissionPage
import moe.https.syncthing.ui.screen.SettingPermissionPage
import moe.https.syncthing.ui.screen.SettingPositionPermissionPage
import moe.https.syncthing.ui.screen.SettingScreen
import moe.https.syncthing.ui.screen.SettingStoragePermissionPage
import moe.https.syncthing.ui.screen.SettingStorageScreen
import moe.https.syncthing.ui.screen.SettingThemePage
import moe.https.syncthing.ui.screen.SettingWebuiScreen
import moe.https.syncthing.ui.screen.WebviewScreen
import moe.https.syncthing.ui.theme.Add
import moe.https.syncthing.ui.theme.AppTheme
import moe.https.syncthing.ui.theme.AppThemeController
import moe.https.syncthing.ui.theme.ArrowLeft
import moe.https.syncthing.ui.theme.ColorSchemeMode
import moe.https.syncthing.ui.theme.Device
import moe.https.syncthing.ui.theme.Earth4Filled
import moe.https.syncthing.ui.theme.FileDownload
import moe.https.syncthing.ui.theme.Folder
import moe.https.syncthing.ui.theme.Home4
import moe.https.syncthing.ui.theme.MingCuteIcons
import moe.https.syncthing.ui.theme.Pause
import moe.https.syncthing.ui.theme.Play
import moe.https.syncthing.ui.theme.Refresh
import moe.https.syncthing.ui.theme.Settings
import moe.https.syncthing.ui.util.localizedTitle
import moe.https.syncthing.ui.util.withPageContentSpacing
import moe.https.syncthing.viewmodel.BackupViewModel
import moe.https.syncthing.viewmodel.CoreViewModel
import moe.https.syncthing.viewmodel.DevicesViewModel
import moe.https.syncthing.viewmodel.FoldersViewModel
import moe.https.syncthing.viewmodel.LogViewModel
import moe.https.syncthing.viewmodel.MainViewModel
import moe.https.syncthing.viewmodel.RecentChangesViewModel
import moe.https.syncthing.viewmodel.SettingViewModel
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SnackbarDuration
import top.yukonga.miuix.kmp.basic.SnackbarHost
import top.yukonga.miuix.kmp.basic.SnackbarHostState
import top.yukonga.miuix.kmp.basic.SnackbarResult
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.rememberNavController
import top.yukonga.miuix.kmp.nav.gesture.PredictiveBackHandler
import top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection
import top.yukonga.miuix.kmp.theme.AccessibilityOptions
import kotlin.time.Duration.Companion.milliseconds

@Composable
fun App(
    coreViewModel: CoreViewModel,
    logViewModel: LogViewModel,
    devicesViewModel: DevicesViewModel,
    foldersViewModel: FoldersViewModel,
    recentChangesViewModel: RecentChangesViewModel,
    settingViewModel: SettingViewModel,
    mainViewModel: MainViewModel,
    backupViewModel: BackupViewModel,
    versionName: String,
    applyAppLanguage: (AppLanguage) -> Unit,
    scanDeviceQrCode: () -> Unit,
    publicStorageAccessGranted: Boolean,
    requestPublicStorageAccess: () -> Unit,
    localNetworkPermissionRequired: Boolean,
    localNetworkAccessGranted: Boolean,
    requestLocalNetworkAccess: () -> Unit,
    currentWifiName: String?,
    wifiNameAccessGranted: Boolean,
    locationServiceEnabled: Boolean,
    requestWifiNameAccess: () -> Unit,
    openLocationSettings: () -> Unit,
    batteryOptimizationExempt: Boolean,
    requestBatteryOptimizationExemption: () -> Unit,
    openAppDetailsSettings: () -> Unit,
    scannedDeviceId: String,
    provideWebUiEndpoint: () -> String?,
    renderCoreWebUi: @Composable (
        webUiEndpoint: String,
        reloadToken: Int,
        topInset: Dp,
        bottomInset: Dp,
        initialScrollY: Dp,
        onScrollYChanged: (Int) -> Unit,
        modifier: Modifier,
    ) -> Unit,
) {
    val coreUiState by coreViewModel.uiState.collectAsState()
    val logUiState by logViewModel.uiState.collectAsState()
    val devicesUiState by devicesViewModel.uiState.collectAsState()
    val foldersUiState by foldersViewModel.uiState.collectAsState()
    val recentChangesUiState by recentChangesViewModel.uiState.collectAsState()
    val settingUiState by settingViewModel.uiState.collectAsState()
    val mainUiState by mainViewModel.uiState.collectAsState()
    val backupUiState by backupViewModel.uiState.collectAsState()
    val folderActionMessages by foldersViewModel.actionMessages.collectAsState()
    val deviceActionMessages by devicesViewModel.actionMessages.collectAsState()
    val coreOperationMessages by coreViewModel.coreOperationMessages.collectAsState()
    val ignoredItemMessages by settingViewModel.ignoredItemMessages.collectAsState()
    val tlsNotices by settingViewModel.tlsNotices.collectAsState()
    val backupMessages by backupViewModel.backupMessages.collectAsState()
    val windowWidthDp = with(LocalDensity.current) {
        LocalWindowInfo.current.containerSize.width.toDp().value.toInt()
    }
    val bottomBarCapacity = if (windowWidthDp > 0) {
        MainUiState.calculateBottomBarCapacity(windowWidthDp, mainUiState.showBottomBarLabels)
    } else {
        AppPage.entries.size
    }
    val visibleBottomBarPages = MainUiState.visibleBottomBarPages(
        selectedPages = mainUiState.bottomBarPages,
        capacity = bottomBarCapacity,
    )
    val visibleDefaultPage = mainUiState.visibleDefaultPage(visibleBottomBarPages)
    val initialMainPage = remember { visibleDefaultPage }
    var currentPageMain by remember { mutableStateOf(initialMainPage) }
    var initialMainPageRefreshRequested by remember { mutableStateOf(false) }
    var existingDevice by remember { mutableStateOf<SyncthingDevice?>(null) }
    var pendingDevice by remember { mutableStateOf<SyncthingPendingDevice?>(null) }
    var existingFolder by remember { mutableStateOf<SyncthingFolder?>(null) }
    var pendingFolder by remember { mutableStateOf<SyncthingPendingFolder?>(null) }
    var selectedFolderPath by remember { mutableStateOf<String?>(null) }
    var folderPathChooserFolderId by remember { mutableStateOf<String?>(null) }
    var webUiReloadToken by remember { mutableIntStateOf(0) }
    var previousGuiTheme by remember { mutableStateOf(settingUiState.settingRaw?.guiTheme) }
    val snackbarHostState = remember { SnackbarHostState() }
    val plainPageSnackbarHostState = remember { SnackbarHostState() }
    val folderEditSnackbarHostState = remember { SnackbarHostState() }
    val deviceEditSnackbarHostState = remember { SnackbarHostState() }
    val settingSnackbarHostState = remember { SnackbarHostState() }
    val restartSnackbarHostState = remember { SnackbarHostState() }
    val navController = rememberNavController<AppRoute>(AppRoute.Main)
    val lifecycleOwner = LocalLifecycleOwner.current
    val autoRefreshPage = when (val route = navController.backStack.last()) {
        AppRoute.Main -> currentPageMain
        is AppRoute.Plain -> when (route.page) {
            AppSubPage.MAIN_NONEXIST_NAVIGATOR_CONNECTION -> AppPage.DEVICES
            AppSubPage.MAIN_NONEXIST_NAVIGATOR_FOLDER -> AppPage.FOLDERS
            AppSubPage.MAIN_NONEXIST_NAVIGATOR_RECENT_CHANGE -> AppPage.RECENT_CHANGES
            else -> null
        }
        else -> null
    }
    val mainScrollBehaviors = AppPage.entries.associateWith { MiuixScrollBehavior() }
    val mainPageStates = rememberSaveableStateHolder()

    LaunchedEffect(
        lifecycleOwner,
        autoRefreshPage,
        coreUiState.state,
        devicesViewModel,
        foldersViewModel,
        recentChangesViewModel,
    ) {
        if (coreUiState.state != CoreState.RUNNING ||
            autoRefreshPage !in setOf(AppPage.DEVICES, AppPage.FOLDERS, AppPage.RECENT_CHANGES)
        ) return@LaunchedEffect

        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (isActive) {
                delay(CORE_STATUS_POLL_INTERVAL_MILLIS.milliseconds)
                when (autoRefreshPage) {
                    AppPage.DEVICES -> devicesViewModel.refreshInBackground()
                    AppPage.FOLDERS -> foldersViewModel.refreshInBackground()
                    AppPage.RECENT_CHANGES -> recentChangesViewModel.refreshInBackground()
                    else -> Unit
                }
            }
        }
    }

    LaunchedEffect(mainUiState.themeMode, coreUiState.state) {
        if (coreUiState.state == CoreState.RUNNING) {
            settingViewModel.syncGuiTheme(mainUiState.themeMode)
        }
    }

    LaunchedEffect(settingUiState.settingRaw?.guiTheme) {
        val currentGuiTheme = settingUiState.settingRaw?.guiTheme ?: return@LaunchedEffect
        if (previousGuiTheme != null && previousGuiTheme != currentGuiTheme) {
            webUiReloadToken += 1
        }
        previousGuiTheme = currentGuiTheme
    }

    val accessibility = AccessibilityOptions(
        showBorders = mainUiState.showBorders,
        enhanceContrast = mainUiState.enhanceContrast,
        showStateIndicators = mainUiState.showStateIndicators,
    )

    val controller = remember(mainUiState.monetEnabled, mainUiState.themeMode, accessibility) {
        AppThemeController(
            colorSchemeMode = when (mainUiState.themeMode) {
                AppThemeMode.SYSTEM -> if (mainUiState.monetEnabled) {
                    ColorSchemeMode.MonetSystem
                } else {
                    ColorSchemeMode.System
                }

                AppThemeMode.LIGHT -> if (mainUiState.monetEnabled) {
                    ColorSchemeMode.MonetLight
                } else {
                    ColorSchemeMode.Light
                }

                AppThemeMode.DARK -> if (mainUiState.monetEnabled) {
                    ColorSchemeMode.MonetDark
                } else {
                    ColorSchemeMode.Dark
                }
            },
            accessibility = accessibility,
        )
    }

    fun navigateToAppSubPage(page: AppSubPage) {
        if ((navController.backStack.lastOrNull() as? AppRoute.Plain)?.page == page) return
        navController.push(AppRoute.Plain(page))
    }

    DisposableEffect(currentPageMain) {
        logViewModel.onCoreLogPageVisibilityChanged(false)
        onDispose { }
    }

    LaunchedEffect(initialMainPage, currentPageMain, coreUiState.state) {
        if (initialMainPageRefreshRequested) return@LaunchedEffect
        if (currentPageMain != initialMainPage) {
            initialMainPageRefreshRequested = true
            return@LaunchedEffect
        }

        val canRefresh = when (initialMainPage) {
            AppPage.DEVICES,
            AppPage.FOLDERS,
            AppPage.RECENT_CHANGES -> coreUiState.state == CoreState.RUNNING
            else -> true
        }
        if (!canRefresh) return@LaunchedEffect

        initialMainPageRefreshRequested = true
        when (initialMainPage) {
            AppPage.DEVICES -> devicesViewModel.refreshDevices()
            AppPage.FOLDERS -> foldersViewModel.refreshFolders()
            AppPage.RECENT_CHANGES -> recentChangesViewModel.refreshRecentChanges()
            AppPage.SETTINGS -> settingViewModel.refreshSettings()
            else -> Unit
        }
    }

    LaunchedEffect(coreUiState.state) {
        if (coreUiState.state != CoreState.RUNNING) {
            settingViewModel.onCoreUnavailable()
        }
    }

    LaunchedEffect(settingViewModel) {
        settingViewModel.loadErrors.collect { message ->
            settingSnackbarHostState.showSnackbar(message)
        }
    }

    LaunchedEffect(settingViewModel) {
        settingViewModel.saveErrors.collect { message ->
            settingSnackbarHostState.showSnackbar(
                getString(Res.string.common_save_failed, message),
            )
        }
    }

    val restartMessage = stringResource(Res.string.setting_saved_restart_required)
    val restartActionLabel = stringResource(Res.string.setting_action_restart_core)
    LaunchedEffect(settingUiState.showRestartPrompt, coreUiState.state) {
        if (!settingUiState.showRestartPrompt || coreUiState.state != CoreState.RUNNING) {
            return@LaunchedEffect
        }
        val result = coroutineScope {
            val pendingResult = async(start = CoroutineStart.UNDISPATCHED) {
                restartSnackbarHostState.showSnackbar(
                    message = restartMessage,
                    actionLabel = restartActionLabel,
                    withDismissAction = true,
                    duration = SnackbarDuration.Indefinite,
                )
            }
            val snackbar = restartSnackbarHostState.newestSnackbarData()
            try {
                pendingResult.await()
            } finally {
                // The host retains canceled requests; dismiss this action when its effect ends.
                withContext(NonCancellable) { snackbar?.dismiss() }
            }
        }
        settingViewModel.onRestartPromptDismissed()
        if (result == SnackbarResult.ActionPerformed) settingViewModel.restartCore()
    }

    val currentRoute = navController.backStack.last()
    val currentSubPage = (currentRoute as? AppRoute.Plain)?.page
    val folderListHost = if (autoRefreshPage == AppPage.FOLDERS && coreUiState.state == CoreState.RUNNING) {
        if (currentRoute == AppRoute.Main) snackbarHostState else plainPageSnackbarHostState
    } else null
    val folderActionHost = if (currentSubPage == AppSubPage.FOLDER_ADD) {
        folderEditSnackbarHostState
    } else folderListHost
    if (folderActionHost != null) {
        SnackbarMessages(
            messages = folderActionMessages,
            onConsume = foldersViewModel::consumeActionMessages,
            hostState = folderActionHost,
            text = { it },
        )
    }
    val deviceActionHost = when {
        currentSubPage == AppSubPage.DEVICE_ADD -> deviceEditSnackbarHostState
        autoRefreshPage == AppPage.DEVICES && coreUiState.state == CoreState.RUNNING ->
            if (currentRoute == AppRoute.Main) snackbarHostState else plainPageSnackbarHostState
        else -> null
    }
    if (deviceActionHost != null) {
        SnackbarMessages(
            messages = deviceActionMessages,
            onConsume = devicesViewModel::consumeActionMessages,
            hostState = deviceActionHost,
            text = { it },
        )
    }
    if (currentSubPage == AppSubPage.SETTINGS_CORE_MANAGE) {
        SnackbarMessages(
            messages = coreOperationMessages,
            onConsume = coreViewModel::consumeCoreOperationMessage,
            hostState = plainPageSnackbarHostState,
            text = { it },
        )
    }
    if (currentSubPage == AppSubPage.SETTINGS_IGNORED) {
        SnackbarMessages(
            messages = ignoredItemMessages,
            onConsume = settingViewModel::consumeIgnoredItemMessages,
            hostState = plainPageSnackbarHostState,
            withDismissAction = true,
            text = { it },
        )
    }
    if (currentSubPage == AppSubPage.SETTINGS_BACKUP) {
        SnackbarMessages(
            messages = backupMessages,
            onConsume = backupViewModel::consumeBackupMessages,
            hostState = plainPageSnackbarHostState,
            withDismissAction = true,
            text = { it },
        )
    }
    val certificateSelectedMessage = stringResource(
        Res.string.setting_tls_file_selected,
        stringResource(Res.string.setting_https_certificate),
    )
    val privateKeySelectedMessage = stringResource(
        Res.string.setting_tls_file_selected,
        stringResource(Res.string.setting_https_private_key),
    )
    SnackbarMessages(
        messages = tlsNotices,
        onConsume = settingViewModel::consumeTlsNotices,
        hostState = settingSnackbarHostState,
        text = { if (it == GuiTlsFile.CERTIFICATE) certificateSelectedMessage else privateKeySelectedMessage },
    )

    fun switchToAppPage(targetPage: AppPage) {
        if (targetPage in visibleBottomBarPages) {
            currentPageMain = targetPage
        } else {
            navigateToAppSubPage(targetPage.plainSubPage())
        }

        when (targetPage) {
            AppPage.DEVICES -> if (devicesUiState.hasLoaded) {
                devicesViewModel.refreshInBackground()
            } else {
                devicesViewModel.refreshDevices()
            }
            AppPage.FOLDERS -> if (foldersUiState.hasLoaded) {
                foldersViewModel.refreshInBackground()
            } else {
                foldersViewModel.refreshFolders()
            }
            AppPage.RECENT_CHANGES -> if (recentChangesUiState.hasLoaded) {
                recentChangesViewModel.refreshInBackground()
            } else {
                recentChangesViewModel.refreshRecentChanges()
            }
            AppPage.SETTINGS -> settingViewModel.refreshSettings()
            AppPage.CORE, AppPage.WEBUI -> Unit
        }
    }

    LaunchedEffect(visibleBottomBarPages) {
        if (currentPageMain !in visibleBottomBarPages) {
            switchToAppPage(visibleDefaultPage)
        }
    }

    AppTheme(
        controller = controller,
    ) {
        val swipeBackDirection = when (LocalLayoutDirection.current) {
            LayoutDirection.Ltr -> NavSwipeDirection.LeftToRight
            LayoutDirection.Rtl -> NavSwipeDirection.RightToLeft
        }

        val pagePaddingHorizontal = 12.dp
        val anyBarBlurEnabled = mainUiState.topBarBlurEnabled || mainUiState.bottomBarBlurEnabled
        val bottomBarBackdrop = rememberBarBackdrop(enabled = mainUiState.bottomBarBlurEnabled)

        @Composable
        fun MainPageScaffold(
            page: AppPage,
            bottomPadding: Dp,
            navigationActions: @Composable () -> Unit = {},
            actions: @Composable () -> Unit = {},
            content: @Composable (PaddingValues, ScrollBehavior) -> Unit,
        ) {
            val scrollBehavior = mainScrollBehaviors.getValue(page)
            val backdrop = rememberBarBackdrop(enabled = mainUiState.topBarBlurEnabled)
            mainPageStates.SaveableStateProvider(page.name) {
                Scaffold(
                    topBar = {
                        AdaptiveTopAppBar(
                            title = page.localizedTitle(),
                            showTopAppBar = true,
                            isWideScreen = false,
                            scrollBehavior = scrollBehavior,
                            backdrop = backdrop,
                            navigationIcon = {
                                Row {
                                    if (AppPage.CORE !in visibleBottomBarPages) {
                                        IconButton(onClick = { switchToAppPage(AppPage.CORE) }) {
                                            Icon(
                                                imageVector = AppPage.CORE.icon,
                                                contentDescription = AppPage.CORE.localizedTitle(),
                                            )
                                        }
                                    }
                                    navigationActions()
                                }
                            },
                            actions = { actions() },
                        )
                    },
                ) { padding ->
                    val barPadding = PaddingValues(
                        top = padding.calculateTopPadding(),
                        bottom = bottomPadding,
                    )
                    val isWebUi = page == AppPage.WEBUI
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
                            .barBackdropSource(backdrop.takeUnless { isWebUi })
                            .nestedScroll(scrollBehavior.nestedScrollConnection),
                        propagateMinConstraints = true,
                    ) {
                        if (isWebUi && backdrop != null) {
                            Box(Modifier.matchParentSize().barBackdropSource(backdrop))
                        }
                        content(if (isWebUi) barPadding else barPadding.withPageContentSpacing(), scrollBehavior)
                    }
                }
            }
        }

        PredictiveBackHandler(
            enabled = navController.backStack.size == 1 &&
                currentPageMain != visibleDefaultPage,
            onProgress = {},
            onCommit = {
                switchToAppPage(visibleDefaultPage)
            },
            onCancel = {},
        )

        NavDisplay(
            navController = navController,
            effects = NavDisplayEffects(blockInputDuringTransition = true),
        ) {
            entry<AppRoute.Main> {
                val pageTransition = updateTransition(currentPageMain, label = "MainPageTransition")
                // Mount the WebView after entry and keep it out of the blur layer through exit.
                var webUiActive by remember { mutableStateOf(currentPageMain == AppPage.WEBUI) }
                val settled = !pageTransition.isRunning && pageTransition.currentState == currentPageMain
                LaunchedEffect(settled, currentPageMain) {
                    if (settled) webUiActive = currentPageMain == AppPage.WEBUI
                }
                Scaffold(
                    bottomBar = {
                        AppNavigationBar(
                            entries = AppPage.entries,
                            showLabels = mainUiState.showBottomBarLabels,
                            visibleBottomBarPages = visibleBottomBarPages,
                            currentPage = currentPageMain,
                            switchToAppPage = ::switchToAppPage,
                            floating = mainUiState.floatingBottomBar,
                            showDivider = AppTheme.showBorders || !AppTheme.isDynamicColor || mainUiState.floatingBottomBar,
                            backdrop = bottomBarBackdrop,
                        )
                    },
                    snackbarHost = {
                        Column {
                            SnackbarHost(state = snackbarHostState)
                            SnackbarHost(state = settingSnackbarHostState)
                            SnackbarHost(state = restartSnackbarHostState)
                        }
                    },
                ) { padding ->
                    val bottomPadding = padding.calculateBottomPadding()
                    Box(Modifier.fillMaxSize()) {
                        if (webUiActive && bottomBarBackdrop != null) {
                            Box(Modifier.matchParentSize().barBackdropSource(bottomBarBackdrop))
                        }
                        val forward = with(pageTransition.segment) { targetState.ordinal > initialState.ordinal }
                        val enter = slideInHorizontally { if (forward) it else -it }
                        val exit = slideOutHorizontally { if (forward) -it else it }

                        // Animate only the selected destinations, even for non-adjacent tabs.
                        pageTransition.AnimatedContent(
                            modifier = Modifier.fillMaxSize()
                                .barBackdropSource(bottomBarBackdrop.takeUnless { webUiActive }),
                            transitionSpec = { enter togetherWith exit },
                        ) { page ->
                            when (page) {
                                AppPage.DEVICES -> MainPageScaffold(
                                    page = page,
                                    bottomPadding = bottomPadding,
                                    actions = {
                                        if (coreUiState.state == CoreState.RUNNING) {
                                            if (devicesUiState.showPauseAllDevices) {
                                                IconButton(
                                                    onClick = devicesViewModel::pauseAllDevices,
                                                    enabled = devicesUiState.canPauseAllDevices,
                                                ) {
                                                    Icon(
                                                        imageVector = MingCuteIcons.Pause,
                                                        contentDescription = stringResource(Res.string.device_action_pause_all),
                                                    )
                                                }
                                            }
                                            if (devicesUiState.showResumeAllDevices) {
                                                IconButton(
                                                    onClick = devicesViewModel::resumeAllDevices,
                                                    enabled = devicesUiState.canResumeAllDevices,
                                                ) {
                                                    Icon(
                                                        imageVector = MingCuteIcons.Play,
                                                        contentDescription = stringResource(Res.string.device_action_resume_all),
                                                    )
                                                }
                                            }
                                            IconButton(
                                                onClick = {
                                                    existingDevice = null
                                                    pendingDevice = null
                                                    navigateToAppSubPage(AppSubPage.DEVICE_ADD)
                                                },
                                                content = {
                                                    Icon(
                                                        contentDescription = stringResource(Res.string.device_action_add_device),
                                                        imageVector = MingCuteIcons.Add
                                                    )
                                                },
                                            )
                                        }
                                    },
                                ) { uiPadding, pageScrollBehavior ->
                                    DevicesScreen(
                                        uiPadding = uiPadding,
                                        pagePaddingHorizontal = pagePaddingHorizontal,
                                        snackbarHostState = snackbarHostState,
                                        showLoadErrorAsSnackbar = false,
                                        uiState = devicesUiState,
                                        coreState = coreUiState.state,
                                        topAppBarScrollBehavior = pageScrollBehavior,
                                        refreshDevices = devicesViewModel::refreshDevices,
                                        onAddPendingDevice = { device ->
                                            existingDevice = null
                                            pendingDevice = device
                                            navigateToAppSubPage(AppSubPage.DEVICE_ADD)
                                        },
                                        dismissPendingDevice = devicesViewModel::dismissPendingDevice,
                                        ignorePendingDevice = devicesViewModel::ignorePendingDevice,
                                        pauseDevice = devicesViewModel::pauseDevice,
                                        onEditDevice = { device ->
                                            existingDevice = device
                                            pendingDevice = null
                                            navigateToAppSubPage(AppSubPage.DEVICE_ADD)
                                        },
                                    )
                                }

                                AppPage.FOLDERS -> MainPageScaffold(
                                    page = page,
                                    bottomPadding = bottomPadding,
                                    navigationActions = {
                                        if (coreUiState.state == CoreState.RUNNING) {
                                            if (foldersUiState.showPauseAllFolders) {
                                                IconButton(
                                                    onClick = foldersViewModel::pauseAllFolders,
                                                    enabled = foldersUiState.canPauseAllFolders,
                                                ) {
                                                    Icon(
                                                        imageVector = MingCuteIcons.Pause,
                                                        contentDescription = stringResource(Res.string.folder_action_pause_all),
                                                    )
                                                }
                                            }
                                            if (foldersUiState.showResumeAllFolders) {
                                                IconButton(
                                                    onClick = foldersViewModel::resumeAllFolders,
                                                    enabled = foldersUiState.canResumeAllFolders,
                                                ) {
                                                    Icon(
                                                        imageVector = MingCuteIcons.Play,
                                                        contentDescription = stringResource(Res.string.folder_action_resume_all),
                                                    )
                                                }
                                            }
                                        }
                                    },
                                    actions = {
                                        if (coreUiState.state == CoreState.RUNNING) {
                                            IconButton(
                                                onClick = foldersViewModel::rescanAllFolders,
                                                enabled = foldersUiState.canRescanAllFolders,
                                            ) {
                                                Icon(
                                                    imageVector = MingCuteIcons.Refresh,
                                                    contentDescription = stringResource(Res.string.folder_action_rescan_all),
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    existingFolder = null
                                                    pendingFolder = null
                                                    selectedFolderPath = null
                                                    folderPathChooserFolderId = null
                                                    devicesViewModel.refreshDevices()
                                                    navigateToAppSubPage(AppSubPage.FOLDER_ADD)
                                                },
                                                content = {
                                                    Icon(
                                                        contentDescription = stringResource(Res.string.folder_action_add_folder),
                                                        imageVector = MingCuteIcons.Add,
                                                    )
                                                },
                                            )
                                        }
                                    },
                                ) { uiPadding, pageScrollBehavior ->
                                    FoldersScreen(
                                        uiPadding = uiPadding,
                                        pagePaddingHorizontal = pagePaddingHorizontal,
                                        uiState = foldersUiState,
                                        coreState = coreUiState.state,
                                        topAppBarScrollBehavior = pageScrollBehavior,
                                        refreshFolders = foldersViewModel::refreshFolders,
                                        onAddPendingFolder = { folder ->
                                            existingFolder = null
                                            pendingFolder = folder
                                            selectedFolderPath = null
                                            folderPathChooserFolderId = null
                                            devicesViewModel.refreshDevices()
                                            navigateToAppSubPage(AppSubPage.FOLDER_ADD)
                                        },
                                        dismissPendingFolder = foldersViewModel::dismissPendingFolder,
                                        ignorePendingFolder = foldersViewModel::ignorePendingFolder,
                                        setFolderPaused = foldersViewModel::setFolderPaused,
                                        rescanFolder = foldersViewModel::rescanFolder,
                                        snackbarHostState = snackbarHostState,
                                        showLoadErrorAsSnackbar = false,
                                        onEditFolder = { folder ->
                                            existingFolder = folder
                                            pendingFolder = null
                                            selectedFolderPath = folder.path
                                            folderPathChooserFolderId = null
                                            devicesViewModel.refreshDevices()
                                            navigateToAppSubPage(AppSubPage.FOLDER_ADD)
                                        },
                                    )
                                }

                                AppPage.SETTINGS -> MainPageScaffold(page, bottomPadding) { uiPadding, _ ->
                                    SettingScreen(
                                        uiPadding = uiPadding,
                                        pagePaddingHorizontal = pagePaddingHorizontal,
                                        uiState = settingUiState,
                                        developerModeEnabled = mainUiState.developerModeEnabled,
                                        navigateToAppSubPage = ::navigateToAppSubPage,
                                    )
                                }

                                AppPage.CORE -> MainPageScaffold(page, bottomPadding) { uiPadding, _ ->
                                    CoreScreen(
                                        uiPadding = uiPadding,
                                        pagePaddingHorizontal = pagePaddingHorizontal,
                                        uiState = coreUiState,
                                        startCore = coreViewModel::startCore,
                                        stopCore = coreViewModel::stopCore,
                                        visibleBottomBarPages = visibleBottomBarPages,
                                        snackbarHostState = snackbarHostState,
                                        developerModeEnabled = mainUiState.developerModeEnabled,
                                        toggleDeveloperMode = mainViewModel::toggleDeveloperMode,
                                        navigateToAppSubPage = ::navigateToAppSubPage,
                                        switchToAppPage = ::switchToAppPage,
                                    )
                                }

                                AppPage.RECENT_CHANGES -> MainPageScaffold(page, bottomPadding) { uiPadding, pageScrollBehavior ->
                                    RecentChangesScreen(
                                        uiPadding = uiPadding,
                                        pagePaddingHorizontal = pagePaddingHorizontal,
                                        uiState = recentChangesUiState,
                                        coreState = coreUiState.state,
                                        topAppBarScrollBehavior = pageScrollBehavior,
                                        refreshRecentChanges = recentChangesViewModel::refreshRecentChanges,
                                    )
                                }

                                AppPage.WEBUI -> MainPageScaffold(
                                    page = page,
                                    bottomPadding = bottomPadding,
                                    actions = {
                                        if (coreUiState.state == CoreState.RUNNING) {
                                            IconButton(
                                                onClick = { webUiReloadToken += 1 },
                                                content = {
                                                    Icon(
                                                        contentDescription = stringResource(Res.string.common_action_refresh),
                                                        imageVector = MingCuteIcons.Refresh,
                                                    )
                                                },
                                            )
                                        }
                                    },
                                ) { uiPadding, pageScrollBehavior ->
                                    if (webUiActive || coreUiState.state != CoreState.RUNNING) {
                                        WebviewScreen(
                                            uiPadding = uiPadding,
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            coreState = coreUiState.state,
                                            topAppBarScrollBehavior = pageScrollBehavior,
                                            webUiEndpoint = if (coreUiState.state == CoreState.RUNNING) {
                                                provideWebUiEndpoint()
                                            } else {
                                                null
                                            },
                                            reloadToken = webUiReloadToken,
                                            renderCoreWebUi = renderCoreWebUi,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            entry<AppRoute.Plain>(swipeDismiss = swipeBackDirection) { route ->
                val currentPagePlain = route.page
                val isWebUiPage = currentPagePlain == AppSubPage.MAIN_NONEXIST_NAVIGATOR_WEBUI
                val plainScrollBehavior = MiuixScrollBehavior()
                val plainBarBackdrop = rememberBarBackdrop(enabled = anyBarBlurEnabled)
                val navigateBack = {
                    if (currentPagePlain == AppSubPage.DEVICE_ADD) {
                        existingDevice = null
                        pendingDevice = null
                    }
                    if (currentPagePlain == AppSubPage.FOLDER_ADD) {
                        existingFolder = null
                        pendingFolder = null
                        selectedFolderPath = null
                    }
                    if (currentPagePlain == AppSubPage.SETTINGS_STORAGE_PERMISSION) {
                        folderPathChooserFolderId = null
                    }
                    navController.pop()
                    Unit
                }

                when (currentPagePlain) {
                    AppSubPage.DEBUG -> {
                        LogScreen(
                            uiState = logUiState,
                            selectCoreLogSource = logViewModel::selectCoreLogSource,
                            navigateBack = navigateBack,
                            pagePaddingHorizontal = pagePaddingHorizontal,
                            barBackdrop = plainBarBackdrop.takeIf { mainUiState.topBarBlurEnabled },
                        )
                    }
                    AppSubPage.SETTINGS_STORAGE_PERMISSION -> {
                        SettingStoragePermissionPage(
                            publicStorageAccessGranted = publicStorageAccessGranted,
                            requestPublicStorageAccess = requestPublicStorageAccess,
                            folderId = folderPathChooserFolderId,
                            selectedFolderPath = selectedFolderPath,
                            onFolderPathSelected = { selectedFolderPath = it },
                            navigateBack = navigateBack,
                            pagePaddingHorizontal = pagePaddingHorizontal,
                            barBackdrop = plainBarBackdrop.takeIf { mainUiState.topBarBlurEnabled },
                        )
                    }

                    AppSubPage.DEVICE_ADD -> {
                        EditDeviceScreen(
                            pagePaddingHorizontal = pagePaddingHorizontal,
                            isSubmitting = devicesUiState.isLoading,
                            snackbarHostState = deviceEditSnackbarHostState,
                            deviceGroups = devicesUiState.devices.map { it.group },
                            existingDevice = existingDevice,
                            pendingDevice = pendingDevice,
                            scannedDeviceId = scannedDeviceId,
                            scanDeviceQrCode = scanDeviceQrCode,
                            saveDevice = { configuration ->
                                if (existingDevice == null) devicesViewModel.addDevice(
                                    configuration
                                )
                                else devicesViewModel.updateDevice(configuration)
                                existingDevice = null
                                pendingDevice = null
                                navigateBack()
                            },
                            navigateBack = navigateBack,
                            barBackdrop = plainBarBackdrop.takeIf { mainUiState.topBarBlurEnabled },
                            deleteDevice = { deviceId ->
                                devicesViewModel.deleteDevice(
                                    deviceId = deviceId,
                                    onSuccess = navigateBack,
                                )
                            },
                        )
                    }

                    AppSubPage.FOLDER_ADD -> {
                        EditFolderScreen(
                            isSubmitting = foldersUiState.isLoading,
                            folderGroups = foldersUiState.folders.map { it.group },
                            snackbarHostState = folderEditSnackbarHostState,
                            devices = devicesUiState.devices,
                            existingFolder = existingFolder,
                            pendingFolder = pendingFolder,
                            selectedFolderPath = selectedFolderPath,
                            saveFolder = { configuration ->
                                if (existingFolder == null) foldersViewModel.addFolder(
                                    configuration
                                )
                                else foldersViewModel.updateFolder(configuration)
                                existingFolder = null
                                pendingFolder = null
                                selectedFolderPath = null
                                navigateBack()
                            },
                            openFolderPathChooserPage = { folderId ->
                                folderPathChooserFolderId = folderId
                                navigateToAppSubPage(AppSubPage.SETTINGS_STORAGE_PERMISSION)
                            },
                            deleteFolder = { folderId, deleteLocalFiles ->
                                foldersViewModel.deleteFolder(
                                    folderId = folderId,
                                    deleteLocalFiles = deleteLocalFiles,
                                    onSuccess = navigateBack,
                                )
                            },
                            navigateBack = navigateBack,
                            pagePaddingHorizontal = pagePaddingHorizontal,
                            barBackdrop = plainBarBackdrop.takeIf { mainUiState.topBarBlurEnabled },
                        )
                    }

                    AppSubPage.DEV -> {
                        DevSettingPage(
                            switchToAppPage = { appPage ->
                                switchToAppPage(appPage)
                                navController.popUntil { it is AppRoute.Main }
                            },
                            navigateToAppSubPage = { appSubPage ->
                                if (appSubPage != currentPagePlain) {
                                    navigateToAppSubPage(appSubPage)
                                }
                            },
                            navigateBack = navigateBack,
                            pagePaddingHorizontal = pagePaddingHorizontal,
                            barBackdrop = plainBarBackdrop.takeIf { mainUiState.topBarBlurEnabled },
                            developerModeEnabled = mainUiState.developerModeEnabled,
                            toggleDeveloperMode = mainViewModel::toggleDeveloperMode,
                        )
                    }

                    AppSubPage.SETTINGS_BACKGROUND_RUNNING -> {
                        SettingBackgroundRunningPage(
                            batteryOptimizationExempt = batteryOptimizationExempt,
                            requestBatteryOptimizationExemption = requestBatteryOptimizationExemption,
                            openAppDetailsSettings = openAppDetailsSettings,
                            navigateBack = navigateBack,
                            pagePaddingHorizontal = pagePaddingHorizontal,
                            barBackdrop = plainBarBackdrop.takeIf { mainUiState.topBarBlurEnabled },
                        )
                    }

                    AppSubPage.SETTINGS_THEME -> {
                        SettingThemePage(
                            uiState = mainUiState,
                            visibleBottomBarPages = visibleBottomBarPages,
                            onBottomBarPageToggled = mainViewModel::onBottomBarPageToggled,
                            onDefaultBottomBarPageSelected = mainViewModel::onDefaultBottomBarPageSelected,
                            onFloatingBottomBarChanged = mainViewModel::onFloatingBottomBarChanged,
                            onTopBarBlurChanged = mainViewModel::onTopBarBlurChanged,
                            onShowBottomBarLabelsChanged = mainViewModel::onShowBottomBarLabelsChanged,
                            onBottomBarBlurChanged = mainViewModel::onBottomBarBlurChanged,
                            onMonetEnabledChanged = mainViewModel::onMonetEnabledChanged,
                            onThemeModeChanged = mainViewModel::onThemeModeChanged,
                            onShowBordersChanged = mainViewModel::onShowBordersChanged,
                            onEnhanceContrastChanged = mainViewModel::onEnhanceContrastChanged,
                            onShowStateIndicatorsChanged = mainViewModel::onShowStateIndicatorsChanged,
                            navigateBack = navigateBack,
                            topAppBarScrollBehavior = plainScrollBehavior,
                            pagePaddingHorizontal = pagePaddingHorizontal,
                            barBackdrop = plainBarBackdrop,
                        )
                    }

                    AppSubPage.SETTINGS_DISCOVERY_EDIT -> {
                        SettingEditDiscoveryScreen(
                            uiState = settingUiState,
                            updateDiscoveryAddresses = settingViewModel::updateDiscoveryAddresses,
                            pingDiscoveryServer = settingViewModel::pingDiscoveryServer,
                            clearDiscoveryServerPingState = settingViewModel::clearDiscoveryServerPingState,
                            navigateBack = navigateBack,
                            pagePaddingHorizontal = pagePaddingHorizontal,
                            barBackdrop = plainBarBackdrop,
                        )
                    }

                    AppSubPage.SETTINGS_LISTEN_EDIT -> {
                        SettingEditListenScreen(
                            uiState = settingUiState,
                            updateListenAddressSetting = settingViewModel::updateListenAddressSetting,
                            validateListenRelayAddress = settingViewModel::validateListenRelayAddress,
                            navigateBack = navigateBack,
                            pagePaddingHorizontal = pagePaddingHorizontal,
                            barBackdrop = plainBarBackdrop,
                        )
                    }

                    else -> {
                        Scaffold(
                            topBar = {
                                BlurredSmallTopAppBar(
                                    title = currentPagePlain.localizedTitle(),
                                    scrollBehavior = plainScrollBehavior,
                                    backdrop = plainBarBackdrop.takeIf { mainUiState.topBarBlurEnabled },
                                    navigationIcon = {
                                        IconButton(onClick = navigateBack) {
                                            Icon(
                                                imageVector = MingCuteIcons.ArrowLeft,
                                                contentDescription = stringResource(Res.string.common_action_back),
                                            )
                                        }
                                    },
                                    actions = {
                                        if (currentPagePlain == AppSubPage.MAIN_NONEXIST_NAVIGATOR_CONNECTION && coreUiState.state == CoreState.RUNNING) {
                                            if (devicesUiState.showPauseAllDevices) {
                                                IconButton(
                                                    onClick = devicesViewModel::pauseAllDevices,
                                                    enabled = devicesUiState.canPauseAllDevices,
                                                ) {
                                                    Icon(
                                                        imageVector = MingCuteIcons.Pause,
                                                        contentDescription = stringResource(Res.string.device_action_pause_all),
                                                    )
                                                }
                                            }
                                            if (devicesUiState.showResumeAllDevices) {
                                                IconButton(
                                                    onClick = devicesViewModel::resumeAllDevices,
                                                    enabled = devicesUiState.canResumeAllDevices,
                                                ) {
                                                    Icon(
                                                        imageVector = MingCuteIcons.Play,
                                                        contentDescription = stringResource(Res.string.device_action_resume_all),
                                                    )
                                                }
                                            }
                                            IconButton(
                                                onClick = {
                                                    existingDevice = null
                                                    pendingDevice = null
                                                    navigateToAppSubPage(AppSubPage.DEVICE_ADD)
                                                },
                                                content = {
                                                    Icon(
                                                        contentDescription = stringResource(Res.string.device_action_add_device),
                                                        imageVector = MingCuteIcons.Add
                                                    )
                                                },
                                            )
                                        }
                                        if (currentPagePlain == AppSubPage.MAIN_NONEXIST_NAVIGATOR_WEBUI && coreUiState.state == CoreState.RUNNING) {
                                            IconButton(
                                                onClick = { webUiReloadToken += 1 },
                                                content = {
                                                    Icon(
                                                        contentDescription = stringResource(Res.string.common_action_refresh),
                                                        imageVector = MingCuteIcons.Refresh,
                                                    )
                                                },
                                            )
                                        }
                                        if (currentPagePlain == AppSubPage.MAIN_NONEXIST_NAVIGATOR_FOLDER && coreUiState.state == CoreState.RUNNING) {
                                            if (foldersUiState.showPauseAllFolders) {
                                                IconButton(
                                                    onClick = foldersViewModel::pauseAllFolders,
                                                    enabled = foldersUiState.canPauseAllFolders,
                                                ) {
                                                    Icon(
                                                        imageVector = MingCuteIcons.Pause,
                                                        contentDescription = stringResource(Res.string.folder_action_pause_all),
                                                    )
                                                }
                                            }
                                            if (foldersUiState.showResumeAllFolders) {
                                                IconButton(
                                                    onClick = foldersViewModel::resumeAllFolders,
                                                    enabled = foldersUiState.canResumeAllFolders,
                                                ) {
                                                    Icon(
                                                        imageVector = MingCuteIcons.Play,
                                                        contentDescription = stringResource(Res.string.folder_action_resume_all),
                                                    )
                                                }
                                            }
                                            IconButton(
                                                onClick = foldersViewModel::rescanAllFolders,
                                                enabled = foldersUiState.canRescanAllFolders,
                                            ) {
                                                Icon(
                                                    imageVector = MingCuteIcons.Refresh,
                                                    contentDescription = stringResource(Res.string.folder_action_rescan_all),
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    existingFolder = null
                                                    pendingFolder = null
                                                    selectedFolderPath = null
                                                    folderPathChooserFolderId = null
                                                    devicesViewModel.refreshDevices()
                                                    navigateToAppSubPage(AppSubPage.FOLDER_ADD)
                                                },
                                                content = {
                                                    Icon(
                                                        contentDescription = stringResource(Res.string.folder_action_add_folder),
                                                        imageVector = MingCuteIcons.Add,
                                                    )
                                                },
                                            )
                                        }
                                    }
                                )
                            },
                            snackbarHost = {
                                Column {
                                    SnackbarHost(state = plainPageSnackbarHostState)
                                    SnackbarHost(state = settingSnackbarHostState)
                                    SnackbarHost(state = restartSnackbarHostState)
                                }
                            },
                            containerColor = AppTheme.colorScheme.surface,
                        ) { padding ->
                            val subPagePadding = padding.withPageContentSpacing()
                            Box (
                                modifier = Modifier
                                    .barBackdropSource(plainBarBackdrop.takeUnless { isWebUiPage })
                                    .nestedScroll(
                                        plainScrollBehavior.nestedScrollConnection,
                                    )
                            ) {
                                if (isWebUiPage && plainBarBackdrop != null) {
                                    Box(Modifier.matchParentSize().barBackdropSource(plainBarBackdrop))
                                }
                                when (currentPagePlain) {
                                    AppSubPage.ABOUT -> {
                                        AboutScreen(
                                            versionName = versionName,
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = padding,
                                        )
                                    }

                                    AppSubPage.LICENCE -> {
                                        LicenceScreen(
                                            selectedCore = coreUiState.selectedCore,
                                            activeCoreVersion = coreUiState.version,
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = padding,
                                        )
                                    }

                                    AppSubPage.SETTINGS_CORE_MANAGE -> {
                                        SettingCoreSelectScreen(
                                            uiState = coreUiState,
                                            selectCore = coreViewModel::selectCore,
                                            requestCoreImport = coreViewModel::requestCoreImport,
                                            deleteCore = coreViewModel::deleteCore,
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = subPagePadding,
                                        )
                                    }

                                    AppSubPage.SETTINGS_BACKGROUND_RUNNING_NETWORK -> {
                                        SettingBackgroundRunningNetworkPage(
                                            uiState = settingUiState,
                                            updateAutoStartNetworkCondition = settingViewModel::updateAutoStartNetworkCondition,
                                            currentWifiName = currentWifiName,
                                            wifiNameAccessGranted = wifiNameAccessGranted,
                                            locationServiceEnabled = locationServiceEnabled,
                                            requestWifiNameAccess = requestWifiNameAccess,
                                            openLocationSettings = openLocationSettings,
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = padding,
                                        )
                                    }

                                    AppSubPage.SETTINGS_BACKGROUND_RUNNING_BATTERY -> {
                                        SettingBackgroundRunningBatteryPage(
                                            uiState = settingUiState,
                                            updateAutoStartBatteryCondition = settingViewModel::updateAutoStartBatteryCondition,
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = subPagePadding,
                                        )
                                    }

                                    AppSubPage.SETTINGS_BACKGROUND_RUNNING_DURATION -> {
                                        SettingBackgroundRunningDurationPage(
                                            uiState = settingUiState,
                                            updateAutoStartScheduleEnabled = settingViewModel::updateAutoStartScheduleEnabled,
                                            addExecuteSchedule = settingViewModel::addExecuteSchedule,
                                            updateExecuteSchedule = settingViewModel::updateExecuteSchedule,
                                            removeExecuteSchedule = settingViewModel::removeExecuteSchedule,
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = subPagePadding,
                                        )
                                    }

                                    AppSubPage.SETTINGS_BACKGROUND_RUNNING_ADVANCED -> {
                                        SettingBackgroundRunningAdvancedPage(
                                            uiState = settingUiState,
                                            addStartCronTrigger = settingViewModel::addStartCronTrigger,
                                            updateStartCronTrigger = settingViewModel::updateStartCronTrigger,
                                            removeStartCronTrigger = settingViewModel::removeStartCronTrigger,
                                            addStopCronTrigger = settingViewModel::addStopCronTrigger,
                                            updateStopCronTrigger = settingViewModel::updateStopCronTrigger,
                                            removeStopCronTrigger = settingViewModel::removeStopCronTrigger,
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = subPagePadding,
                                        )
                                    }

                                    AppSubPage.SETTINGS_PERMISSIONS -> {
                                        SettingPermissionPage(
                                            openBackgroundPermissionPage = {
                                                navigateToAppSubPage(AppSubPage.SETTINGS_BACKGROUND_RUNNING)
                                            },
                                            openStoragePermissionPage = {
                                                folderPathChooserFolderId = null
                                                navigateToAppSubPage(AppSubPage.SETTINGS_STORAGE_PERMISSION)
                                            },
                                            openPositionPermissionPage = {
                                                navigateToAppSubPage(AppSubPage.SETTINGS_POSITION_PERMISSION)
                                            },
                                            localNetworkPermissionRequired = localNetworkPermissionRequired,
                                            openLocalNetworkPermissionPage = {
                                                navigateToAppSubPage(AppSubPage.SETTINGS_LOCAL_NETWORK_PERMISSION)
                                            },
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = subPagePadding,
                                        )
                                    }

                                    AppSubPage.SETTINGS_LOCAL_NETWORK_PERMISSION -> {
                                        SettingLocalNetworkPermissionPage(
                                            localNetworkAccessGranted = localNetworkAccessGranted,
                                            requestLocalNetworkAccess = requestLocalNetworkAccess,
                                            openAppDetailsSettings = openAppDetailsSettings,
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = subPagePadding,
                                        )
                                    }

                                    AppSubPage.SETTINGS_POSITION_PERMISSION -> {
                                        SettingPositionPermissionPage(
                                            wifiNameAccessGranted = wifiNameAccessGranted,
                                            requestWifiNameAccess = requestWifiNameAccess,
                                            openLocationSettings = openLocationSettings,
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = subPagePadding,
                                        )
                                    }

                                    AppSubPage.SETTINGS_BACKUP -> {
                                        SettingBackupPage(
                                            uiState = backupUiState,
                                            requestBackupExport = backupViewModel::requestBackupExport,
                                            requestBackupImport = backupViewModel::requestBackupImport,
                                            confirmBackupImport = backupViewModel::confirmBackupImport,
                                            cancelBackupImport = backupViewModel::cancelBackupImport,
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = subPagePadding,
                                        )
                                    }

                                    AppSubPage.SETTINGS_LANGUAGE_REGION -> {
                                        SettingLanguageRegionPage(
                                            appLanguage = mainUiState.appLanguage,
                                            applyAppLanguage = { language ->
                                                mainViewModel.onAppLanguageChanged(language)
                                                applyAppLanguage(language)
                                            },
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = subPagePadding,
                                        )
                                    }

                                    AppSubPage.SETTINGS_COMMON -> {
                                        SettingCommonScreen(
                                            uiState = settingUiState,
                                            submitSettingEdit = { field, value ->
                                                settingViewModel.submitSettingEdit(field, value)
                                            },
                                            updateUsageReportingEnabled = {
                                                settingViewModel.updateSettingForm(usageReportingEnabled = it)
                                            },
                                            navigateToAppSubPage = ::navigateToAppSubPage,
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = subPagePadding,
                                        )
                                    }

                                    AppSubPage.SETTINGS_STORAGE -> {
                                        SettingStorageScreen(
                                            uiState = settingUiState,
                                            submitSettingEdit = settingViewModel::submitSettingEdit,
                                            openStoragePermissionPage = {
                                                folderPathChooserFolderId = null
                                                navigateToAppSubPage(AppSubPage.SETTINGS_STORAGE_PERMISSION)
                                            },
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = subPagePadding,
                                        )
                                    }

                                    AppSubPage.SETTINGS_WEBUI -> {
                                        SettingWebuiScreen(
                                            uiState = settingUiState,
                                            setGuiUnixSocket = settingViewModel::setGuiUnixSocket,
                                            submitSettingEdit = { field, value ->
                                                settingViewModel.submitSettingEdit(field, value)
                                            },
                                            updateGuiAuthenticationEnabled = {
                                                settingViewModel.updateSettingForm(guiAuthenticationEnabled = it)
                                            },
                                            updateGuiUseTls = {
                                                settingViewModel.updateSettingForm(guiUseTls = it)
                                            },
                                            stageGuiTlsFile = settingViewModel::stageGuiTlsFile,
                                            reportSettingError = settingViewModel::reportSettingError,
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = subPagePadding,
                                        )
                                    }

                                    AppSubPage.SETTINGS_CONNECTION -> {
                                        SettingConnectionScreen(
                                            uiState = settingUiState,
                                            openListenAddressesEditor = {
                                                navigateToAppSubPage(AppSubPage.SETTINGS_LISTEN_EDIT)
                                            },
                                            openDiscoveryServersEditor = {
                                                navigateToAppSubPage(AppSubPage.SETTINGS_DISCOVERY_EDIT)
                                            },
                                            submitSettingEdit = { field, value ->
                                                settingViewModel.submitSettingEdit(field, value)
                                            },
                                            updateLimitBandwidthInLan = {
                                                settingViewModel.updateSettingForm(limitBandwidthInLan = it)
                                            },
                                            updateGlobalDiscoveryEnabled = {
                                                settingViewModel.updateSettingForm(globalDiscoveryEnabled = it)
                                            },
                                            updateAnnounceLanAddresses = {
                                                settingViewModel.updateSettingForm(announceLanAddresses = it)
                                            },
                                            updateLocalDiscoveryEnabled = {
                                                settingViewModel.updateSettingForm(localDiscoveryEnabled = it)
                                            },
                                            updateNatEnabled = {
                                                settingViewModel.updateSettingForm(natEnabled = it)
                                            },
                                            updateRelaysEnabled = {
                                                settingViewModel.updateSettingForm(relaysEnabled = it)
                                            },
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = subPagePadding,
                                        )
                                    }

                                    AppSubPage.SETTINGS_AUTOSTART -> {
                                        SettingAutomationScreen(
                                            uiState = settingUiState,
                                            updateAutoStartMode = settingViewModel::updateAutoStartMode,
                                            updateAutoStartIntermittentCondition = settingViewModel::updateAutoStartIntermittentCondition,
                                            navigateToAppSubPage = ::navigateToAppSubPage,
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = subPagePadding,
                                        )
                                    }

                                    AppSubPage.SETTINGS_IGNORED -> {
                                        SettingEditIgnoredItemPage(
                                            unignoreDevice = settingViewModel::unignoreDevice,
                                            unignoreFolder = settingViewModel::unignoreFolder,
                                            uiState = settingUiState,
                                            refreshIgnoredItems = settingViewModel::refreshIgnoredItems,
                                            pagePaddingHorizontal = pagePaddingHorizontal,
                                            padding = subPagePadding,
                                        )
                                    }

                                    AppSubPage.MAIN_NONEXIST_NAVIGATOR_CONNECTION -> DevicesScreen(
                                        uiPadding = subPagePadding,
                                        pagePaddingHorizontal = pagePaddingHorizontal,
                                        snackbarHostState = plainPageSnackbarHostState,
                                        showLoadErrorAsSnackbar = true,
                                        uiState = devicesUiState,
                                        coreState = coreUiState.state,
                                        topAppBarScrollBehavior = plainScrollBehavior,
                                        refreshDevices = devicesViewModel::refreshDevices,
                                        onAddPendingDevice = { device ->
                                            existingDevice = null
                                            pendingDevice = device
                                            navigateToAppSubPage(AppSubPage.DEVICE_ADD)
                                        },
                                        dismissPendingDevice = devicesViewModel::dismissPendingDevice,
                                        ignorePendingDevice = devicesViewModel::ignorePendingDevice,
                                        pauseDevice = devicesViewModel::pauseDevice,
                                        onEditDevice = { device ->
                                            existingDevice = device
                                            pendingDevice = null
                                            navigateToAppSubPage(AppSubPage.DEVICE_ADD)
                                        },
                                    )

                                    AppSubPage.MAIN_NONEXIST_NAVIGATOR_CORE -> CoreScreen(
                                        uiPadding = subPagePadding,
                                        pagePaddingHorizontal = pagePaddingHorizontal,
                                        uiState = coreUiState,
                                        startCore = coreViewModel::startCore,
                                        stopCore = coreViewModel::stopCore,
                                        visibleBottomBarPages = visibleBottomBarPages,
                                        snackbarHostState = snackbarHostState,
                                        developerModeEnabled = mainUiState.developerModeEnabled,
                                        toggleDeveloperMode = mainViewModel::toggleDeveloperMode,
                                        navigateToAppSubPage = ::navigateToAppSubPage,
                                        switchToAppPage = ::switchToAppPage,
                                    )

                                    AppSubPage.MAIN_NONEXIST_NAVIGATOR_WEBUI ->  WebviewScreen(
                                        uiPadding = padding,
                                        pagePaddingHorizontal = pagePaddingHorizontal,
                                        coreState = coreUiState.state,
                                        topAppBarScrollBehavior = plainScrollBehavior,
                                        webUiEndpoint = if (coreUiState.state == CoreState.RUNNING) {
                                            provideWebUiEndpoint()
                                        } else {
                                            null
                                        },
                                        reloadToken = webUiReloadToken,
                                        renderCoreWebUi = renderCoreWebUi,
                                    )

                                    AppSubPage.MAIN_NONEXIST_NAVIGATOR_RECENT_CHANGE -> RecentChangesScreen(
                                        uiPadding = subPagePadding,
                                        pagePaddingHorizontal = pagePaddingHorizontal,
                                        uiState = recentChangesUiState,
                                        coreState = coreUiState.state,
                                        topAppBarScrollBehavior = plainScrollBehavior,
                                        refreshRecentChanges = recentChangesViewModel::refreshRecentChanges,
                                    )

                                    AppSubPage.MAIN_NONEXIST_NAVIGATOR_SETTING -> SettingScreen(
                                        uiPadding = subPagePadding,
                                        pagePaddingHorizontal = pagePaddingHorizontal,
                                        uiState = settingUiState,
                                        developerModeEnabled = mainUiState.developerModeEnabled,
                                        navigateToAppSubPage = ::navigateToAppSubPage,
                                    )

                                    AppSubPage.MAIN_NONEXIST_NAVIGATOR_FOLDER -> FoldersScreen(
                                        uiPadding = subPagePadding,
                                        pagePaddingHorizontal = pagePaddingHorizontal,
                                        uiState = foldersUiState,
                                        coreState = coreUiState.state,
                                        topAppBarScrollBehavior = plainScrollBehavior,
                                        refreshFolders = foldersViewModel::refreshFolders,
                                        onAddPendingFolder = { folder ->
                                            existingFolder = null
                                            pendingFolder = folder
                                            selectedFolderPath = null
                                            folderPathChooserFolderId = null
                                            devicesViewModel.refreshDevices()
                                            navigateToAppSubPage(AppSubPage.FOLDER_ADD)
                                        },
                                        dismissPendingFolder = foldersViewModel::dismissPendingFolder,
                                        ignorePendingFolder = foldersViewModel::ignorePendingFolder,
                                        setFolderPaused = foldersViewModel::setFolderPaused,
                                        rescanFolder = foldersViewModel::rescanFolder,
                                        snackbarHostState = plainPageSnackbarHostState,
                                        showLoadErrorAsSnackbar = true,
                                        onEditFolder = { folder ->
                                            existingFolder = folder
                                            pendingFolder = null
                                            selectedFolderPath = folder.path
                                            folderPathChooserFolderId = null
                                            devicesViewModel.refreshDevices()
                                            navigateToAppSubPage(AppSubPage.FOLDER_ADD)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Serializable
private sealed interface AppRoute : NavKey {
    @Serializable
    data object Main : AppRoute

    @Serializable
    data class Plain(val page: AppSubPage) : AppRoute
}

internal val AppPage.icon: ImageVector
    get() = when (this) {
        AppPage.DEVICES -> MingCuteIcons.Device
        AppPage.FOLDERS -> MingCuteIcons.Folder
        AppPage.CORE -> MingCuteIcons.Home4
        AppPage.WEBUI -> MingCuteIcons.Earth4Filled
        AppPage.RECENT_CHANGES -> MingCuteIcons.FileDownload
        AppPage.SETTINGS -> MingCuteIcons.Settings
    }

/** Plain page route used when [AppPage] is not part of the visible bottom bar. */
private fun AppPage.plainSubPage(): AppSubPage = when (this) {
    AppPage.DEVICES -> AppSubPage.MAIN_NONEXIST_NAVIGATOR_CONNECTION
    AppPage.FOLDERS -> AppSubPage.MAIN_NONEXIST_NAVIGATOR_FOLDER
    AppPage.CORE -> AppSubPage.MAIN_NONEXIST_NAVIGATOR_CORE
    AppPage.WEBUI -> AppSubPage.MAIN_NONEXIST_NAVIGATOR_WEBUI
    AppPage.RECENT_CHANGES -> AppSubPage.MAIN_NONEXIST_NAVIGATOR_RECENT_CHANGE
    AppPage.SETTINGS -> AppSubPage.MAIN_NONEXIST_NAVIGATOR_SETTING
}

@Serializable
internal enum class AppSubPage {
    DEBUG,
    DEVICE_ADD,
    FOLDER_ADD,
    ABOUT,
    LICENCE,
    SETTINGS_COMMON,
    SETTINGS_STORAGE,
    SETTINGS_WEBUI,
    SETTINGS_CONNECTION,
    SETTINGS_AUTOSTART,
    SETTINGS_LISTEN_EDIT,
    SETTINGS_DISCOVERY_EDIT,
    SETTINGS_STORAGE_PERMISSION,
    SETTINGS_CORE_MANAGE,
    SETTINGS_BACKGROUND_RUNNING,
    SETTINGS_BACKGROUND_RUNNING_NETWORK,
    SETTINGS_BACKGROUND_RUNNING_BATTERY,
    SETTINGS_BACKGROUND_RUNNING_DURATION,
    SETTINGS_BACKGROUND_RUNNING_ADVANCED,
    SETTINGS_POSITION_PERMISSION,
    SETTINGS_LOCAL_NETWORK_PERMISSION,
    SETTINGS_PERMISSIONS,
    SETTINGS_THEME,
    SETTINGS_LANGUAGE_REGION,
    SETTINGS_BACKUP,
    SETTINGS_IGNORED,
    DEV,
    MAIN_NONEXIST_NAVIGATOR_CONNECTION,
    MAIN_NONEXIST_NAVIGATOR_FOLDER,
    MAIN_NONEXIST_NAVIGATOR_CORE,
    MAIN_NONEXIST_NAVIGATOR_WEBUI,
    MAIN_NONEXIST_NAVIGATOR_RECENT_CHANGE,
    MAIN_NONEXIST_NAVIGATOR_SETTING,
}

private val AppSubPage.titleResource: StringResource
    get() = when (this) {
        AppSubPage.DEBUG -> Res.string.setting_page_debug
        AppSubPage.DEVICE_ADD -> Res.string.common_label_device
        AppSubPage.FOLDER_ADD -> Res.string.common_label_folder
        AppSubPage.ABOUT -> Res.string.about_page_about
        AppSubPage.LICENCE -> Res.string.about_page_licenses
        AppSubPage.SETTINGS_COMMON -> Res.string.setting_page_common
        AppSubPage.SETTINGS_STORAGE -> Res.string.setting_page_storage
        AppSubPage.SETTINGS_WEBUI -> Res.string.setting_page_webui
        AppSubPage.SETTINGS_CONNECTION -> Res.string.setting_page_connection
        AppSubPage.SETTINGS_AUTOSTART -> Res.string.setting_page_automation
        AppSubPage.SETTINGS_LISTEN_EDIT -> Res.string.setting_page_listen_addresses
        AppSubPage.SETTINGS_DISCOVERY_EDIT -> Res.string.setting_page_discovery_servers
        AppSubPage.SETTINGS_STORAGE_PERMISSION -> Res.string.setting_page_storage_permission
        AppSubPage.SETTINGS_CORE_MANAGE -> Res.string.setting_page_core_management
        AppSubPage.SETTINGS_BACKGROUND_RUNNING -> Res.string.setting_page_background_running
        AppSubPage.SETTINGS_BACKGROUND_RUNNING_NETWORK -> Res.string.setting_page_network_conditions
        AppSubPage.SETTINGS_BACKGROUND_RUNNING_BATTERY -> Res.string.setting_page_battery_conditions
        AppSubPage.SETTINGS_BACKGROUND_RUNNING_DURATION -> Res.string.setting_page_time_ranges
        AppSubPage.SETTINGS_BACKGROUND_RUNNING_ADVANCED -> Res.string.common_advanced
        AppSubPage.SETTINGS_POSITION_PERMISSION -> Res.string.setting_page_location_permission
        AppSubPage.SETTINGS_LOCAL_NETWORK_PERMISSION -> Res.string.setting_page_local_network_permission
        AppSubPage.SETTINGS_PERMISSIONS -> Res.string.setting_page_permissions
        AppSubPage.SETTINGS_THEME -> Res.string.setting_page_appearance
        AppSubPage.SETTINGS_LANGUAGE_REGION -> Res.string.setting_page_language_region
        AppSubPage.SETTINGS_BACKUP -> Res.string.setting_page_backup
        AppSubPage.SETTINGS_IGNORED -> Res.string.setting_page_ignored
        AppSubPage.DEV -> Res.string.setting_page_developer_settings
        AppSubPage.MAIN_NONEXIST_NAVIGATOR_CORE -> Res.string.core_page_home
        AppSubPage.MAIN_NONEXIST_NAVIGATOR_WEBUI -> Res.string.webui_page_webui
        AppSubPage.MAIN_NONEXIST_NAVIGATOR_FOLDER -> Res.string.folder_page_folders
        AppSubPage.MAIN_NONEXIST_NAVIGATOR_SETTING -> Res.string.setting_page_settings
        AppSubPage.MAIN_NONEXIST_NAVIGATOR_RECENT_CHANGE -> Res.string.recent_page_recent_changes
        AppSubPage.MAIN_NONEXIST_NAVIGATOR_CONNECTION -> Res.string.device_page_connections
    }

@Composable
internal fun AppSubPage.localizedTitle(): String = stringResource(titleResource)
