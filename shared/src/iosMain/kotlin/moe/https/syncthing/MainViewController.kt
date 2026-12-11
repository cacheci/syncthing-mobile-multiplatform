package moe.https.syncthing

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.window.ComposeUIViewController
import moe.https.syncthing.storage.AppSettingsStorage
import moe.https.syncthing.storage.NSUserDefaultsAppSettingsStorage
import moe.https.syncthing.generated.resources.*
import moe.https.syncthing.ui.model.AppLanguage
import moe.https.syncthing.viewmodel.BackupViewModel
import moe.https.syncthing.viewmodel.CoreViewModel
import moe.https.syncthing.viewmodel.DevicesViewModel
import moe.https.syncthing.viewmodel.FoldersViewModel
import moe.https.syncthing.viewmodel.LogViewModel
import moe.https.syncthing.viewmodel.MainViewModel
import moe.https.syncthing.viewmodel.RecentChangesViewModel
import moe.https.syncthing.viewmodel.SettingViewModel
import platform.Foundation.NSBundle
import platform.Foundation.NSUserDefaults
import platform.Foundation.NSURL
import platform.UIKit.UIApplication
import platform.UIKit.UIApplicationOpenSettingsURLString
import platform.UIKit.UIViewController
import org.jetbrains.compose.resources.stringResource

fun MainViewController(): UIViewController {
    val appSettingsStorage = NSUserDefaultsAppSettingsStorage()
    val language = appSettingsStorage.getString(AppSettingsStorage.KEY_APP_LANGUAGE)
        ?.let { name -> AppLanguage.entries.firstOrNull { it.name == name } }
        ?: AppLanguage.SYSTEM
    if (language != AppLanguage.SYSTEM) applyAppLanguage(language)
    return ComposeUIViewController { IosApp(appSettingsStorage) }
}

@Composable
private fun IosApp(appSettingsStorage: NSUserDefaultsAppSettingsStorage) {
    val mainViewModel = remember { MainViewModel(appSettingsStorage) }
    val mainUiState by mainViewModel.uiState.collectAsState()

    key(mainUiState.appLanguage) {
        val coreUnavailableMessage = stringResource(Res.string.core_ios_core_unavailable)
        val services = remember { IosUnavailablePlatformServices(coreUnavailableMessage) }
        val coreViewModel = remember { CoreViewModel(coreController = services) }
        val logViewModel = remember { LogViewModel(coreLogReader = services) }
        val devicesViewModel = remember { DevicesViewModel(devicesController = services) }
        val foldersViewModel = remember { FoldersViewModel(foldersController = services) }
        val recentChangesViewModel = remember { RecentChangesViewModel(recentChangesController = services) }
        val settingViewModel = remember { SettingViewModel(settingController = services, appSettingsStorage = appSettingsStorage) }
        val backupViewModel = remember { BackupViewModel(backupController = services) }
        App(
            coreViewModel = coreViewModel,
            logViewModel = logViewModel,
            devicesViewModel = devicesViewModel,
            foldersViewModel = foldersViewModel,
            recentChangesViewModel = recentChangesViewModel,
            settingViewModel = settingViewModel,
            mainViewModel = mainViewModel,
            backupViewModel = backupViewModel,
            versionName = appVersionName(),
            applyAppLanguage = ::applyAppLanguage,
            scanDeviceQrCode = {},
            publicStorageAccessGranted = false,
            requestPublicStorageAccess = ::openApplicationSettings,
            localNetworkPermissionRequired = false,
            localNetworkAccessGranted = false,
            requestLocalNetworkAccess = {},
            currentWifiName = null,
            wifiNameAccessGranted = false,
            locationServiceEnabled = false,
            requestWifiNameAccess = ::openApplicationSettings,
            openLocationSettings = ::openApplicationSettings,
            batteryOptimizationExempt = true,
            requestBatteryOptimizationExemption = {},
            openAppDetailsSettings = ::openApplicationSettings,
            scannedDeviceId = "",
            provideWebUiEndpoint = { "" },
            renderCoreWebUi = { _, _, _, _, _, _, modifier ->
                Box(modifier = modifier.fillMaxSize())
            },
        )
    }
}

private fun applyAppLanguage(language: AppLanguage) {
    val defaults = NSUserDefaults.standardUserDefaults
    when (language) {
        AppLanguage.SYSTEM -> {
            val previous = defaults.stringArrayForKey(PREVIOUS_APPLE_LANGUAGES_KEY)
            if (previous.isNullOrEmpty()) {
                defaults.removeObjectForKey("AppleLanguages")
            } else {
                defaults.setObject(previous, "AppleLanguages")
            }
            defaults.removeObjectForKey(PREVIOUS_APPLE_LANGUAGES_KEY)
        }
        AppLanguage.ZH, AppLanguage.EN -> {
            if (defaults.objectForKey(PREVIOUS_APPLE_LANGUAGES_KEY) == null) {
                defaults.setObject(
                    defaults.stringArrayForKey("AppleLanguages") ?: emptyList<String>(),
                    PREVIOUS_APPLE_LANGUAGES_KEY,
                )
            }
            defaults.setObject(
                listOf(if (language == AppLanguage.ZH) "zh-Hans" else "en"),
                "AppleLanguages",
            )
        }
    }
}

private const val PREVIOUS_APPLE_LANGUAGES_KEY = "previous_apple_languages"

private fun appVersionName(): String =
    NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String
        ?: "1.0"

private fun openApplicationSettings() {
    val url = NSURL.URLWithString(UIApplicationOpenSettingsURLString) ?: return
    UIApplication.sharedApplication.openURL(
        url = url,
        options = emptyMap<Any?, Any>(),
        completionHandler = null,
    )
}
