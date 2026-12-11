package moe.https.syncthing.ui.model

import moe.https.syncthing.core.SettingAccessMode
import moe.https.syncthing.core.SettingConfiguration
import moe.https.syncthing.core.GuiTlsFile
import moe.https.syncthing.core.SyncthingIgnoredDevice
import moe.https.syncthing.core.SyncthingIgnoredFolder
import moe.https.syncthing.ui.util.AutoStartCondition
import moe.https.syncthing.ui.util.AutoStartModeType
import moe.https.syncthing.ui.util.ListenAddressListItem
import moe.https.syncthing.ui.util.ListenAddressSetting
import moe.https.syncthing.ui.util.SettingProtocolStack
import moe.https.syncthing.ui.util.UriProtocolStack

sealed interface DiscoveryServerPingState {
    data object InProgress : DiscoveryServerPingState
    data class Success(val latencyMillis: Long) : DiscoveryServerPingState
    data class Failure(val message: String) : DiscoveryServerPingState
}

data class SettingUiState(
    val settingRaw: SettingConfiguration? = null,
    val formState: SettingFormState = SettingFormState(),
    val accessMode: SettingAccessMode? = null,
    val isLoading: Boolean = false,
    val isSaving: Boolean = false,
    val hasLoaded: Boolean = false,
    // Kept for existing callers; operation failures are separate from loadError.
    val errorMessage: String? = null,
    val selectedGuiTlsFile: GuiTlsFile? = null,
    val restartRequired: Boolean = false,
    val showRestartPrompt: Boolean = false,
    val ignoredDevices: List<SyncthingIgnoredDevice> = emptyList(),
    val ignoredFolders: List<SyncthingIgnoredFolder> = emptyList(),
    val isLoadingIgnoredItems: Boolean = false,
    val hasLoadedIgnoredItems: Boolean = false,
    val ignoredItemsErrorMessage: String? = null,
    val loadError: String? = null,
    val guiUnixSocket: Boolean = true,
    val autoStartMode: AutoStartModeType = AutoStartModeType.DISABLED,
    val autoStartCondition: AutoStartCondition = AutoStartCondition(),
    val listenAddressSetting: ListenAddressSetting = ListenAddressSetting(
        stackPrefer = UriProtocolStack.DUAL,
        tcp = true,
        quic = true,
        port = 22000,
        relays = emptyList(),
    ),
    val discoveryAddresses: List<ListenAddressListItem> = emptyList(),
    val addressProtocolStack: SettingProtocolStack = SettingProtocolStack.DUAL,
    val actualListenStack: UriProtocolStack = UriProtocolStack.DUAL,
    val discoveryServerPingStates: Map<String, DiscoveryServerPingState> = emptyMap(),
)

data class SettingFormState(
    val deviceName: String = "",
    val minHomeDiskFree: String = "",
    val minHomeDiskFreeUnit: SettingConfiguration.DiskSpaceUnit = SettingConfiguration.DiskSpaceUnit.PERCENT,
    val usageReportingEnabled: Boolean = false,
    val guiListenAddress: String = "",
    val guiPort: String = "",
    val guiAuthenticationEnabled: Boolean = false,
    val guiUser: String = "",
    val newGuiPassword: String = "",
    val guiTheme: SettingConfiguration.GuiTheme = SettingConfiguration.GuiTheme.DEFAULT,
    val guiUseTls: Boolean = false,
    val listenAddresses: String = "",
    val maxSendKiBPerSecond: String = "",
    val maxReceiveKiBPerSecond: String = "",
    val reconnectionIntervalSeconds: String = "",
    val limitBandwidthInLan: Boolean = false,
    val globalDiscoveryEnabled: Boolean = false,
    val globalDiscoveryServers: String = "",
    val localDiscoveryEnabled: Boolean = false,
    val localDiscoveryPort: String = "",
    val localDiscoveryMulticastAddress: String = "",
    val announceLanAddresses: Boolean = false,
    val natEnabled: Boolean = false,
    val relaysEnabled: Boolean = false,
    val alwaysLocalNetworks: String = "",
    val connectionLimitMax: String = "",
)
