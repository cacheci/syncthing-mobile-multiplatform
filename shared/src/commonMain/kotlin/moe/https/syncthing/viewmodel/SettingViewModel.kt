package moe.https.syncthing.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.eygraber.uri.Uri
import com.eygraber.uri.toKmpUriOrNull
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import moe.https.syncthing.core.buildListenAddresses
import moe.https.syncthing.core.isRelayOrDefaultAddress
import moe.https.syncthing.core.GuiTlsFile
import moe.https.syncthing.core.PendingMessage
import moe.https.syncthing.core.PendingMessages
import moe.https.syncthing.core.SettingAccessMode
import moe.https.syncthing.core.SettingConfiguration
import moe.https.syncthing.core.SettingController
import moe.https.syncthing.core.SettingSaveResult
import moe.https.syncthing.core.SettingSnapshot
import moe.https.syncthing.core.localizedUserMessageOrNull
import moe.https.syncthing.core.retrySettingSave
import moe.https.syncthing.generated.resources.Res
import moe.https.syncthing.generated.resources.common_unknown
import moe.https.syncthing.generated.resources.setting_error_discovery_address_required
import moe.https.syncthing.generated.resources.setting_error_restart_core
import moe.https.syncthing.storage.AppSettingsStorage
import moe.https.syncthing.ui.model.AppThemeMode
import moe.https.syncthing.ui.model.DiscoveryServerPingState
import moe.https.syncthing.ui.model.SettingFormState
import moe.https.syncthing.ui.model.SettingUiState
import moe.https.syncthing.ui.util.AutoStartCondition
import moe.https.syncthing.ui.util.AutoStartModeType
import moe.https.syncthing.ui.util.BatteryRunCondition
import moe.https.syncthing.ui.util.CronTrigger
import moe.https.syncthing.ui.util.ExecuteSchedule
import moe.https.syncthing.ui.util.IntermittentRunCondition
import moe.https.syncthing.ui.util.ListenAddressListItem
import moe.https.syncthing.ui.util.ListenAddressSetting
import moe.https.syncthing.ui.util.NetworkRunCondition
import moe.https.syncthing.ui.util.SettingProtocolStack
import moe.https.syncthing.ui.util.UriProtocolStack
import moe.https.syncthing.ui.util.loadAutoStartCondition
import moe.https.syncthing.ui.util.normalized
import moe.https.syncthing.ui.util.saveAutoStartCondition
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

class SettingViewModel(
    private val settingController: SettingController,
    private val appSettingsStorage: AppSettingsStorage,
    private val onAutoStartSettingsChanged: () -> Unit = {},
) : ViewModel() {
    private val savedListenSetting = loadSavedListenSetting()
    private var disabledRelayAddresses = savedListenSetting.relays.filterNot { it.enabled }
    private var disabledDiscoveryAddresses = loadSavedDiscoverySetting().filterNot { it.enabled }
    private val initialListenSetting = savedListenSetting.copy(relays = emptyList())
    private val initialProtocolStack = loadAddressProtocolStack()
    private val initialActualListenStack = resolveActualListenStack(
        protocolStack = initialProtocolStack,
        customListenStack = initialListenSetting.stackPrefer,
    )
    private val mutableUiState = MutableStateFlow(
        SettingUiState(
            guiUnixSocket = loadGuiUnixSocket(),
            autoStartMode = loadAutoStartMode(),
            autoStartCondition = loadAutoStartCondition(appSettingsStorage),
            listenAddressSetting = initialListenSetting,
            discoveryAddresses = emptyList(),
            addressProtocolStack = initialProtocolStack,
            actualListenStack = initialActualListenStack,
        ),
    )
    val uiState: StateFlow<SettingUiState> = mutableUiState.asStateFlow()
    private val operationMutex = Mutex()
    private val saveRequests = Channel<SettingSaveRequest>(Channel.UNLIMITED)
    private val pendingIgnoredItemMessages = PendingMessages<String>()
    val ignoredItemMessages = pendingIgnoredItemMessages.messages

    fun consumeIgnoredItemMessages(message: PendingMessage<String>): Boolean =
        pendingIgnoredItemMessages.consume(message)

    private val pendingTlsNotices = PendingMessages<GuiTlsFile>()
    val tlsNotices = pendingTlsNotices.messages

    fun consumeTlsNotices(message: PendingMessage<GuiTlsFile>): Boolean {
        if (!pendingTlsNotices.consume(message)) return false
        if (pendingTlsNotices.messages.value.isEmpty()) clearSelectedGuiTlsFile()
        return true
    }

    private val loadErrorMessages = Channel<String>(Channel.UNLIMITED)
    val loadErrors: Flow<String> = loadErrorMessages.receiveAsFlow()

    private val saveErrorMessages = Channel<String>(Channel.UNLIMITED)
    private val saveState = SettingSaveState()
    val saveErrors: Flow<String> = saveErrorMessages.receiveAsFlow()
    private var confirmedListenSetting = initialListenSetting
    private var confirmedDiscoveryAddresses = emptyList<ListenAddressListItem>()
    private var confirmedActualListenStack = initialActualListenStack
    private var confirmedProtocolStack = initialProtocolStack
    private var desiredGuiTheme: SettingConfiguration.GuiTheme? = null

    init {
        viewModelScope.launch {
            for (request in saveRequests) {
                operationMutex.withLock {
                    if (!saveState.isSuperseded(request)) saveSettingChange(request)
                }
            }
        }
    }

    private fun canEditSetting(): Boolean {
        val state = mutableUiState.value
        return state.settingRaw != null && state.accessMode != null &&
            !state.isLoading && !state.isSaving
    }

    private fun requestSave(
        fields: Set<SettingSaveField>,
        guiTlsFiles: Map<GuiTlsFile, ByteArray> = emptyMap(),
    ) {
        if (fields.isEmpty()) return
        val state = mutableUiState.value
        val setting = state.settingRaw ?: return
        val saveFields = if (SettingSaveField.AUTHENTICATION in fields &&
            state.formState.settingChangeError(setting, state.accessMode, setOf(SettingSaveField.AUTHENTICATION)) != null) {
            fields - SettingSaveField.AUTHENTICATION
        } else {
            fields
        }
        // Keep incomplete credentials in their own editor; never block another setting's request.
        if (saveFields.isEmpty()) return
        val version = saveState.edit(saveFields)
        val request = SettingSaveRequest(
            version = version,
            fields = saveFields,
            form = mergeSettingForm(SettingFormState(), state.formState, saveFields),
            listen = mergeListenSetting(confirmedListenSetting, state.listenAddressSetting, saveFields)
                .let { it.copy(relays = it.relays.toList()) },
            listenStack = if (SettingSaveField.LISTEN_STACK in saveFields) state.actualListenStack else confirmedActualListenStack,
            protocolStack = if (SettingSaveField.PROTOCOL_STACK in saveFields) state.addressProtocolStack else confirmedProtocolStack,
            discovery = if (SettingSaveField.DISCOVERY_SERVERS in saveFields) state.discoveryAddresses.toList() else emptyList(),
            guiTlsFiles = guiTlsFiles.mapValues { (_, content) -> content.copyOf() },
        )
        mutableUiState.update { it.copy(isSaving = true, errorMessage = null) }
        if (saveRequests.trySend(request).isFailure) finishRequest(request)
    }

    fun updateListenAddressSetting(listenAddressSetting: ListenAddressSetting) {
        val currentState = mutableUiState.value
        if (!canEditSetting() || listenAddressSetting == currentState.listenAddressSetting) return
        val before = currentState.listenAddressSetting
        val fields = buildSet {
            if (before.tcp != listenAddressSetting.tcp) add(SettingSaveField.LISTEN_TCP)
            if (before.quic != listenAddressSetting.quic) add(SettingSaveField.LISTEN_QUIC)
            if (before.port != listenAddressSetting.port) add(SettingSaveField.LISTEN_PORT)
            if (before.stackPrefer != listenAddressSetting.stackPrefer) add(SettingSaveField.LISTEN_STACK)
            if (before.relays != listenAddressSetting.relays) add(SettingSaveField.RELAY_SERVERS)
        }
        val nextListenStack = if (SettingSaveField.LISTEN_STACK in fields &&
            currentState.addressProtocolStack == SettingProtocolStack.CUSTOM
        ) {
            listenAddressSetting.stackPrefer
        } else {
            currentState.actualListenStack
        }
        mutableUiState.update {
            it.copy(
                listenAddressSetting = listenAddressSetting,
                actualListenStack = nextListenStack,
            )
        }
        requestSave(fields)
    }

    fun updateDiscoveryAddresses(discoveryAddresses: List<ListenAddressListItem>) {
        val currentState = mutableUiState.value
        if (!canEditSetting() || discoveryAddresses == currentState.discoveryAddresses) return
        mutableUiState.update { it.copy(discoveryAddresses = discoveryAddresses.toList()) }
        requestSave(setOf(SettingSaveField.DISCOVERY_SERVERS))
    }

    fun updateAddressProtocolStack(stack: SettingProtocolStack) {
        val currentState = mutableUiState.value
        if (!canEditSetting() || stack == currentState.addressProtocolStack) return
        val nextListenStack = resolveActualListenStack(stack, currentState.listenAddressSetting.stackPrefer)
        mutableUiState.update {
            it.copy(
                addressProtocolStack = stack,
                actualListenStack = nextListenStack,
                formState = it.formState.copy(guiListenAddress = stack.guiListenAddress),
            )
        }
        requestSave(
            setOf(
                SettingSaveField.GUI_LISTEN_ADDRESS,
                SettingSaveField.PROTOCOL_STACK,
                SettingSaveField.LISTEN_STACK,
            ),
        )
    }

    private fun loadGuiUnixSocket(): Boolean =
        appSettingsStorage.getBoolean(AppSettingsStorage.KEY_GUI_UNIX_SOCKET, true)

    private fun loadAutoStartMode(): AutoStartModeType =
        appSettingsStorage.getString(AppSettingsStorage.KEY_AUTO_START_MODE)
            ?.let { storedValue ->
                AutoStartModeType.entries.firstOrNull { it.name == storedValue }
            }
            ?: AutoStartModeType.DISABLED

    private fun loadAddressProtocolStack(): SettingProtocolStack =
        appSettingsStorage.getString(AppSettingsStorage.KEY_PROTOCOL_STACK)
            ?.let { storedValue ->
                SettingProtocolStack.entries.firstOrNull { it.name == storedValue }
            }
            ?: SettingProtocolStack.DUAL

    private fun resolveActualListenStack(
        protocolStack: SettingProtocolStack,
        customListenStack: UriProtocolStack,
    ): UriProtocolStack = when (protocolStack) {
        SettingProtocolStack.CUSTOM -> customListenStack
        SettingProtocolStack.IPV4 -> UriProtocolStack.IPV4
        SettingProtocolStack.IPV6 -> UriProtocolStack.IPV6
        SettingProtocolStack.DUAL -> UriProtocolStack.DUAL
    }

    fun setGuiUnixSocket(enabled: Boolean) {
        if (mutableUiState.value.guiUnixSocket == enabled) return
        appSettingsStorage.putBoolean(AppSettingsStorage.KEY_GUI_UNIX_SOCKET, enabled)
        mutableUiState.update {
            val running = it.accessMode == SettingAccessMode.REST
            it.copy(
                guiUnixSocket = enabled,
                restartRequired = it.restartRequired || running,
                showRestartPrompt = it.showRestartPrompt || running,
            )
        }
    }

    fun onRestartPromptDismissed() {
        mutableUiState.update { it.copy(showRestartPrompt = false) }
    }

    fun restartCore() {
        viewModelScope.launch {
            operationMutex.withLock {
                if (!mutableUiState.value.restartRequired) return@withLock
                try {
                    if (settingController.restartCore()) {
                        onRestartPromptDismissed()
                    } else {
                        showError(Res.string.setting_error_restart_core)
                        mutableUiState.update { it.copy(showRestartPrompt = true) }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    reportSettingError(error.userMessageOrNull() ?: getString(Res.string.common_unknown))
                    mutableUiState.update { it.copy(showRestartPrompt = true) }
                }
            }
        }
    }

    fun updateAutoStartMode(mode: AutoStartModeType) {
        if (mode == mutableUiState.value.autoStartMode) return
        mutableUiState.update { it.copy(autoStartMode = mode) }
        appSettingsStorage.putString(
            AppSettingsStorage.KEY_AUTO_START_MODE,
            mode.name,
        )
        onAutoStartSettingsChanged()
    }

    fun updateAutoStartNetworkCondition(networkCondition: NetworkRunCondition) {
        updateAutoStartCondition(
            mutableUiState.value.autoStartCondition.copy(network = networkCondition),
        )
    }

    fun updateAutoStartBatteryCondition(batteryCondition: BatteryRunCondition) {
        updateAutoStartCondition(
            mutableUiState.value.autoStartCondition.copy(battery = batteryCondition),
        )
    }

    fun updateAutoStartScheduleEnabled(enabled: Boolean) {
        updateAutoStartCondition(
            mutableUiState.value.autoStartCondition.copy(scheduleEnabled = enabled),
        )
    }

    fun updateAutoStartIntermittentCondition(intermittentCondition: IntermittentRunCondition) {
        updateAutoStartCondition(
            mutableUiState.value.autoStartCondition.copy(intermittent = intermittentCondition),
        )
    }

    private fun updateAutoStartCondition(condition: AutoStartCondition) {
        val normalizedCondition = condition.normalized()
        if (normalizedCondition == mutableUiState.value.autoStartCondition) return
        mutableUiState.update { it.copy(autoStartCondition = normalizedCondition) }
        saveAutoStartCondition(appSettingsStorage, normalizedCondition)
        onAutoStartSettingsChanged()
    }

    fun addExecuteSchedule() {
        val condition = mutableUiState.value.autoStartCondition
        val nextId = (condition.schedules.maxOfOrNull(ExecuteSchedule::id) ?: 0L) + 1L
        updateAutoStartCondition(
            condition.copy(
                schedules = condition.schedules + ExecuteSchedule(id = nextId),
            ),
        )
    }

    fun updateExecuteSchedule(schedule: ExecuteSchedule) {
        val condition = mutableUiState.value.autoStartCondition
        updateAutoStartCondition(
            condition.copy(
                schedules = condition.schedules.map { current ->
                    if (current.id == schedule.id) schedule else current
                },
            ),
        )
    }

    fun removeExecuteSchedule(id: Long) {
        val condition = mutableUiState.value.autoStartCondition
        updateAutoStartCondition(
            condition.copy(
                schedules = condition.schedules.filterNot { it.id == id },
            ),
        )
    }

    fun addStartCronTrigger() {
        val condition = mutableUiState.value.autoStartCondition
        val nextId = (condition.startCronTriggers.maxOfOrNull(CronTrigger::id) ?: 0L) + 1L
        updateAutoStartCondition(
            condition.copy(
                startCronTriggers = condition.startCronTriggers + CronTrigger(id = nextId),
            ),
        )
    }

    fun updateStartCronTrigger(trigger: CronTrigger) {
        val condition = mutableUiState.value.autoStartCondition
        updateAutoStartCondition(
            condition.copy(
                startCronTriggers = condition.startCronTriggers.map { current ->
                    if (current.id == trigger.id) trigger else current
                },
            ),
        )
    }

    fun removeStartCronTrigger(id: Long) {
        val condition = mutableUiState.value.autoStartCondition
        updateAutoStartCondition(
            condition.copy(
                startCronTriggers = condition.startCronTriggers.filterNot { it.id == id },
            ),
        )
    }

    fun addStopCronTrigger() {
        val condition = mutableUiState.value.autoStartCondition
        val nextId = (condition.stopCronTriggers.maxOfOrNull(CronTrigger::id) ?: 0L) + 1L
        updateAutoStartCondition(
            condition.copy(
                stopCronTriggers = condition.stopCronTriggers + CronTrigger(
                    id = nextId,
                    expression = "0 16 * * *",
                ),
            ),
        )
    }

    fun updateStopCronTrigger(trigger: CronTrigger) {
        val condition = mutableUiState.value.autoStartCondition
        updateAutoStartCondition(
            condition.copy(
                stopCronTriggers = condition.stopCronTriggers.map { current ->
                    if (current.id == trigger.id) trigger else current
                },
            ),
        )
    }

    fun removeStopCronTrigger(id: Long) {
        val condition = mutableUiState.value.autoStartCondition
        updateAutoStartCondition(
            condition.copy(
                stopCronTriggers = condition.stopCronTriggers.filterNot { it.id == id },
            ),
        )
    }

    fun pingDiscoveryServer(address: String) {
        val normalizedAddress = address.trim()
        if (normalizedAddress.isBlank()) {
            viewModelScope.launch {
                setDiscoveryServerPingState(
                    normalizedAddress,
                    DiscoveryServerPingState.Failure(
                        getString(Res.string.setting_error_discovery_address_required),
                    ),
                )
            }
            return
        }
        if (mutableUiState.value.discoveryServerPingStates[normalizedAddress] == DiscoveryServerPingState.InProgress) {
            return
        }

        setDiscoveryServerPingState(normalizedAddress, DiscoveryServerPingState.InProgress)
        viewModelScope.launch {
            try {
                val latencyMillis = settingController.pingDiscoveryServer(normalizedAddress)
                setDiscoveryServerPingState(
                    normalizedAddress,
                    DiscoveryServerPingState.Success(latencyMillis),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                setDiscoveryServerPingState(
                    normalizedAddress,
                    DiscoveryServerPingState.Failure(
                        error.userMessageOrNull() ?: getString(Res.string.common_unknown),
                    ),
                )
            }
        }
    }

    fun clearDiscoveryServerPingState(address: String) {
        val normalizedAddress = address.trim()
        mutableUiState.update {
            if (normalizedAddress !in it.discoveryServerPingStates) {
                it
            } else {
                it.copy(discoveryServerPingStates = it.discoveryServerPingStates - normalizedAddress)
            }
        }
    }

    private fun setDiscoveryServerPingState(address: String, pingState: DiscoveryServerPingState) {
        mutableUiState.update {
            it.copy(discoveryServerPingStates = it.discoveryServerPingStates + (address to pingState))
        }
    }


    fun onCoreUnavailable() {
        mutableUiState.update {
            it.copy(
                restartRequired = false,
                showRestartPrompt = false,
            )
        }
    }

    fun refreshIgnoredItems() = updateIgnoredItems()

    fun unignoreDevice(deviceId: String) = updateIgnoredItems {
        settingController.unignoreDevice(deviceId)
    }

    fun unignoreFolder(folderId: String, deviceId: String) = updateIgnoredItems {
        settingController.unignoreFolder(folderId, deviceId)
    }

    private fun updateIgnoredItems(operation: (suspend () -> Unit)? = null) {
        if (mutableUiState.value.isLoadingIgnoredItems) return
        mutableUiState.update {
            it.copy(isLoadingIgnoredItems = true, ignoredItemsErrorMessage = null)
        }
        viewModelScope.launch {
            try {
                operationMutex.withLock {
                    operation?.invoke()
                    val snapshot = settingController.loadIgnoredItems()
                    mutableUiState.update {
                        it.copy(
                            ignoredDevices = snapshot.devices,
                            ignoredFolders = snapshot.folders,
                            hasLoadedIgnoredItems = true,
                        )
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                val message = error.userMessageOrNull() ?: getString(Res.string.common_unknown)
                mutableUiState.update { it.copy(ignoredItemsErrorMessage = message) }
                val state = mutableUiState.value
                val hasVisibleContent = state.ignoredDevices.isNotEmpty() || state.ignoredFolders.isNotEmpty()
                // Without visible content the page shows the failure inline, so a snackbar would repeat it.
                if (hasVisibleContent &&
                    pendingIgnoredItemMessages.messages.value.none { it.value == message }
                ) {
                    pendingIgnoredItemMessages.add(message)
                }
            } finally {
                mutableUiState.update { it.copy(isLoadingIgnoredItems = false) }
            }
        }
    }

    fun refreshSettings() {
        viewModelScope.launch {
            operationMutex.withLock {
                mutableUiState.update {
                    it.copy(
                        isLoading = true,
                        loadError = null,
                    )
                }
                try {
                    val snapshot = settingController.loadSetting()
                    applyConfirmedSnapshot(snapshot)
                    reconcileGuiTheme()
                    if (snapshot.accessMode == SettingAccessMode.REST) {
                        refreshIgnoredItems()
                    } else {
                        mutableUiState.update {
                            it.copy(
                                ignoredDevices = emptyList(),
                                ignoredFolders = emptyList(),
                                hasLoadedIgnoredItems = false,
                                ignoredItemsErrorMessage = null,
                            )
                        }
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    val message = error.userMessageOrNull() ?: getString(Res.string.common_unknown)
                    mutableUiState.update {
                        it.copy(
                            isLoading = false,
                            hasLoaded = true,
                            loadError = message,
                        )
                    }
                    loadErrorMessages.trySend(message)
                }
            }
        }
    }

    fun syncGuiTheme(mode: AppThemeMode) {
        desiredGuiTheme = when (mode) {
            AppThemeMode.SYSTEM -> SettingConfiguration.GuiTheme.DEFAULT
            AppThemeMode.LIGHT -> SettingConfiguration.GuiTheme.LIGHT
            AppThemeMode.DARK -> SettingConfiguration.GuiTheme.BLACK
        }
        refreshSettings()
    }

    private fun reconcileGuiTheme() {
        val theme = desiredGuiTheme ?: return
        if (!canEditSetting() || mutableUiState.value.formState.guiTheme == theme) return
        updateSettingForm(guiTheme = theme)
    }

    internal fun submitSettingEdit(
        field: SettingEditField,
        value: String,
        unit: SettingConfiguration.DiskSpaceUnit = mutableUiState.value.formState.minHomeDiskFreeUnit,
    ): Boolean {
        val state = mutableUiState.value
        val validation = validateSettingEdit(state, field, value, unit)
        if (!validation.canSubmit) {
            validation.error?.let { error -> viewModelScope.launch { showError(error) } }
            return false
        }
        val form = field.applyTo(state.formState, value, unit)
        mutableUiState.update {
            it.copy(
                formState = form,
            )
        }
        requestSave(changedSettingFormFields(state.formState, form))
        return true
    }

    fun updateSettingForm(
        deviceName: String? = null,
        minHomeDiskFree: String? = null,
        minHomeDiskFreeUnit: SettingConfiguration.DiskSpaceUnit? = null,
        usageReportingEnabled: Boolean? = null,
        guiListenAddress: String? = null,
        guiPort: String? = null,
        guiAuthenticationEnabled: Boolean? = null,
        guiUser: String? = null,
        newGuiPassword: String? = null,
        guiTheme: SettingConfiguration.GuiTheme? = null,
        guiUseTls: Boolean? = null,
        listenAddresses: String? = null,
        maxSendKiBPerSecond: String? = null,
        maxReceiveKiBPerSecond: String? = null,
        reconnectionIntervalSeconds: String? = null,
        limitBandwidthInLan: Boolean? = null,
        globalDiscoveryEnabled: Boolean? = null,
        globalDiscoveryServers: String? = null,
        localDiscoveryEnabled: Boolean? = null,
        localDiscoveryPort: String? = null,
        localDiscoveryMulticastAddress: String? = null,
        announceLanAddresses: Boolean? = null,
        natEnabled: Boolean? = null,
        relaysEnabled: Boolean? = null,
        alwaysLocalNetworks: String? = null,
        connectionLimitMax: String? = null,
    ) {
        if (!canEditSetting()) return
        var changedFields = emptySet<SettingSaveField>()
        mutableUiState.update { state ->
            val setting = state.settingRaw
            if (setting == null) {
                state
            } else {
                val currentFormState = state.formState
                val changedFormState = currentFormState.copy(
                    deviceName = deviceName ?: currentFormState.deviceName,
                    minHomeDiskFree = minHomeDiskFree ?: currentFormState.minHomeDiskFree,
                    minHomeDiskFreeUnit = minHomeDiskFreeUnit ?: currentFormState.minHomeDiskFreeUnit,
                    usageReportingEnabled = usageReportingEnabled ?: currentFormState.usageReportingEnabled,
                    guiListenAddress = guiListenAddress ?: currentFormState.guiListenAddress,
                    guiPort = guiPort ?: currentFormState.guiPort,
                    guiAuthenticationEnabled =
                        guiAuthenticationEnabled ?: currentFormState.guiAuthenticationEnabled,
                    guiUser = guiUser ?: currentFormState.guiUser,
                    newGuiPassword = newGuiPassword ?: currentFormState.newGuiPassword,
                    guiTheme = guiTheme ?: currentFormState.guiTheme,
                    guiUseTls = guiUseTls ?: currentFormState.guiUseTls,
                    listenAddresses = listenAddresses ?: currentFormState.listenAddresses,
                    maxSendKiBPerSecond =
                        maxSendKiBPerSecond ?: currentFormState.maxSendKiBPerSecond,
                    maxReceiveKiBPerSecond =
                        maxReceiveKiBPerSecond ?: currentFormState.maxReceiveKiBPerSecond,
                    reconnectionIntervalSeconds =
                        reconnectionIntervalSeconds ?: currentFormState.reconnectionIntervalSeconds,
                    limitBandwidthInLan = limitBandwidthInLan ?: currentFormState.limitBandwidthInLan,
                    globalDiscoveryEnabled =
                        globalDiscoveryEnabled ?: currentFormState.globalDiscoveryEnabled,
                    globalDiscoveryServers =
                        globalDiscoveryServers ?: currentFormState.globalDiscoveryServers,
                    localDiscoveryEnabled =
                        localDiscoveryEnabled ?: currentFormState.localDiscoveryEnabled,
                    localDiscoveryPort = localDiscoveryPort ?: currentFormState.localDiscoveryPort,
                    localDiscoveryMulticastAddress =
                        localDiscoveryMulticastAddress ?: currentFormState.localDiscoveryMulticastAddress,
                    announceLanAddresses = announceLanAddresses ?: currentFormState.announceLanAddresses,
                    natEnabled = natEnabled ?: currentFormState.natEnabled,
                    relaysEnabled = relaysEnabled ?: currentFormState.relaysEnabled,
                    alwaysLocalNetworks = alwaysLocalNetworks ?: currentFormState.alwaysLocalNetworks,
                    connectionLimitMax = connectionLimitMax ?: currentFormState.connectionLimitMax,
                )
                changedFields = changedSettingFormFields(currentFormState, changedFormState)
                if (changedFormState == currentFormState) {
                    state
                } else {
                    state.copy(
                        formState = changedFormState,
                    )
                }
            }
        }
        requestSave(changedFields)
    }

    fun stageGuiTlsFile(type: GuiTlsFile, content: ByteArray) {
        if (!canEditSetting()) return
        mutableUiState.update {
            it.copy(
                errorMessage = null,
                selectedGuiTlsFile = type,
            )
        }
        val field = when (type) {
            GuiTlsFile.CERTIFICATE -> SettingSaveField.TLS_CERTIFICATE
            GuiTlsFile.PRIVATE_KEY -> SettingSaveField.TLS_PRIVATE_KEY
        }
        requestSave(setOf(field), mapOf(type to content))
    }

    private fun clearSelectedGuiTlsFile() {
        mutableUiState.update { it.copy(selectedGuiTlsFile = null) }
    }

    fun reportSettingError(message: String) {
        mutableUiState.update {
            it.copy(errorMessage = message, selectedGuiTlsFile = null)
        }
        saveErrorMessages.trySend(message)
    }

    private suspend fun saveSettingChange(request: SettingSaveRequest) {
        val state = mutableUiState.value
        val previous = state.settingRaw ?: run {
            finishRequest(request)
            return
        }
        val fields = request.fields
        val listen = mergeListenSetting(confirmedListenSetting, request.listen, fields)
        val listenStack = if (SettingSaveField.LISTEN_STACK in fields) request.listenStack else confirmedActualListenStack
        val discovery = if (SettingSaveField.DISCOVERY_SERVERS in fields) request.discovery else confirmedDiscoveryAddresses
        val directListenChanged = fields.any { it in directListenFields } &&
            (listen.copy(relays = emptyList()) != confirmedListenSetting.copy(relays = emptyList()) ||
                listenStack != confirmedActualListenStack)
        var form = mergeSettingForm(previous.toFormState(), request.form, fields)
        if (fields.any { it in directListenFields || it == SettingSaveField.RELAY_SERVERS }) {
            form = form.copy(listenAddresses = buildListenAddresses(
                previous.listenAddresses,
                buildDirectAndRelayListenAddresses(listen, listenStack).toValues(),
                listen.relays.filter { it.enabled }.map { it.uri },
                directListenChanged,
            ).joinToString(", "))
        }
        if (SettingSaveField.DISCOVERY_SERVERS in fields) {
            form = form.copy(globalDiscoveryServers = buildEnabledDiscoveryServersString(discovery))
        }
        val validationError = form.settingChangeError(previous, state.accessMode, fields)
        if (validationError != null) {
            finishRequest(request)
            showError(validationError)
            return
        }
        val configuration = buildSettingConfiguration(previous, form, fields)
        try {
            val result = if (configuration != previous || request.guiTlsFiles.isNotEmpty()) {
                retrySettingSave {
                    settingController.saveSettingChange(previous, configuration, request.guiTlsFiles)
                }
            } else {
                SettingSaveResult(restartRequired = false, accessMode = requireNotNull(state.accessMode))
            }
            val confirmed = configuration.copy(
                guiPasswordConfigured = configuration.guiPasswordConfigured || configuration.guiAuthenticationEnabled,
                newGuiPassword = "",
            )
            confirmRequestPreferences(request, listen, listenStack, discovery)
            saveState.finish(request)
            request.fields.forEach { field ->
                when (field) {
                    SettingSaveField.TLS_CERTIFICATE -> pendingTlsNotices.add(GuiTlsFile.CERTIFICATE)
                    SettingSaveField.TLS_PRIVATE_KEY -> pendingTlsNotices.add(GuiTlsFile.PRIVATE_KEY)
                    else -> Unit
                }
            }
            applyConfirmedSnapshot(SettingSnapshot(confirmed, result.accessMode))
            mutableUiState.update { current ->
                val restartNeeded = result.restartRequired && result.accessMode == SettingAccessMode.REST
                current.copy(
                    isSaving = false,
                    restartRequired = current.restartRequired || restartNeeded,
                    showRestartPrompt = current.showRestartPrompt || restartNeeded,
                )
            }
            reconcileGuiTheme()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            finishRequest(request)
            val message = error.userMessageOrNull() ?: getString(Res.string.common_unknown)
            reportSettingError(message)
        }
    }

    private fun finishRequest(request: SettingSaveRequest) {
        saveState.finish(request)
        val state = mutableUiState.value
        state.settingRaw?.let(::mergeConfirmedDrafts)
        mutableUiState.update { it.copy(isSaving = false) }
    }

    private fun confirmRequestPreferences(
        request: SettingSaveRequest,
        listen: ListenAddressSetting,
        listenStack: UriProtocolStack,
        discovery: List<ListenAddressListItem>,
    ) {
        val fields = request.fields
        if (fields.any { it in directListenFields || it == SettingSaveField.RELAY_SERVERS }) {
            confirmedListenSetting = listen
            confirmedActualListenStack = listenStack
            disabledRelayAddresses = listen.relays.filterNot { it.enabled }
            appSettingsStorage.putString(
                AppSettingsStorage.KEY_LISTEN_PREFERENCE,
                Json.encodeToString(listen.trim().copy(relays = disabledRelayAddresses)),
            )
        }
        if (SettingSaveField.DISCOVERY_SERVERS in fields) {
            confirmedDiscoveryAddresses = discovery
            disabledDiscoveryAddresses = discovery.filterNot { it.enabled }
            appSettingsStorage.putString(
                AppSettingsStorage.KEY_DISCOVERY_PREFERENCE,
                Json.encodeToString(disabledDiscoveryAddresses.trim()),
            )
        }
        if (SettingSaveField.PROTOCOL_STACK in fields) {
            confirmedProtocolStack = request.protocolStack
            appSettingsStorage.putString(AppSettingsStorage.KEY_PROTOCOL_STACK, confirmedProtocolStack.name)
        }
    }

    private fun applyConfirmedSnapshot(snapshot: SettingSnapshot) {
        confirmedListenSetting = confirmedListenSetting.copy(relays = mergeCoreServerAddresses(
            snapshot.configuration.listenAddresses.filter(::isRelayOrDefaultAddress),
            disabledRelayAddresses,
        ))
        confirmedDiscoveryAddresses = mergeCoreServerAddresses(
            snapshot.configuration.globalDiscoveryServers,
            disabledDiscoveryAddresses,
        )
        mutableUiState.update {
            it.copy(
                settingRaw = snapshot.configuration,
                guiUnixSocket = loadGuiUnixSocket(),
                accessMode = snapshot.accessMode,
                isLoading = false,
                hasLoaded = true,
                loadError = null,
                errorMessage = null,
            )
        }
        mergeConfirmedDrafts(snapshot.configuration)
    }

    private fun mergeConfirmedDrafts(configuration: SettingConfiguration) {
        val fields = saveState.pendingFields
        mutableUiState.update { state ->
            val nextListen = mergeListenSetting(confirmedListenSetting, state.listenAddressSetting, fields)
            val nextDiscovery = if (SettingSaveField.DISCOVERY_SERVERS !in fields) {
                confirmedDiscoveryAddresses
            } else {
                state.discoveryAddresses
            }
            val nextProtocolStack = if (SettingSaveField.PROTOCOL_STACK !in fields) {
                confirmedProtocolStack
            } else {
                state.addressProtocolStack
            }
            val nextListenStack = if (SettingSaveField.LISTEN_STACK !in fields) {
                confirmedActualListenStack
            } else {
                state.actualListenStack
            }
            val form = mergeSettingForm(configuration.toFormState(), state.formState, fields)
            state.copy(
                formState = form,
                listenAddressSetting = nextListen,
                discoveryAddresses = nextDiscovery,
                addressProtocolStack = nextProtocolStack,
                actualListenStack = nextListenStack,
            )
        }
    }

    private fun loadSavedListenSetting(): ListenAddressSetting {
        return runCatching {
            Json.decodeFromString<ListenAddressSetting>(
                appSettingsStorage.getString(AppSettingsStorage.KEY_LISTEN_PREFERENCE)!!,
            )
        }.getOrDefault(
            ListenAddressSetting(
                stackPrefer = UriProtocolStack.DUAL,
                tcp = true,
                quic = true,
                port = 22000,
                relays = emptyList(),
            ),
        )
    }

    private suspend fun showError(resource: StringResource) {
        reportSettingError(getString(resource))
    }

    private fun loadSavedDiscoverySetting(): List<ListenAddressListItem> {
        return runCatching {
            Json.decodeFromString<List<ListenAddressListItem>>(
                appSettingsStorage.getString(AppSettingsStorage.KEY_DISCOVERY_PREFERENCE)!!,
            )
        }.getOrDefault(emptyList())
    }

    private fun buildDirectAndRelayListenAddresses(
        listenAddressSetting: ListenAddressSetting,
        listenStack: UriProtocolStack,
    ): String {
        val result = mutableListOf<String>()

        if (doesUriProtocolStackMatch(listenStack, UriProtocolStack.IPV4)) {
            if (listenAddressSetting.tcp) result += ("tcp4://0.0.0.0:" + listenAddressSetting.port.toString())
            if (listenAddressSetting.quic) result += ("quic4://0.0.0.0:" + listenAddressSetting.port.toString())
        }
        if (doesUriProtocolStackMatch(listenStack, UriProtocolStack.IPV6)) {
            if (listenAddressSetting.tcp) result += ("tcp6://[::]:" + listenAddressSetting.port.toString())
            if (listenAddressSetting.quic) result += ("quic6://[::]:" + listenAddressSetting.port.toString())
        }

        for (item in listenAddressSetting.relays) {
            if (item.enabled) result += item.uri
        }

        return result.joinToString(", ")
    }

    private fun buildEnabledDiscoveryServersString(
        listenAddressListItem: List<ListenAddressListItem>,
    ): String {
        val result = mutableListOf<String>()
        for (item in listenAddressListItem) {
            if (item.enabled) result += item.uri
        }
        return result.joinToString(", ")
    }

    fun validateListenRelayAddress(address: String): Boolean = isRelayOrDefaultAddress(address)

    private fun doesUriProtocolStackMatch(parent: UriProtocolStack, item: UriProtocolStack): Boolean =
        (parent == UriProtocolStack.DUAL) || (item == UriProtocolStack.DUAL) || (parent == item)

    companion object {
        fun factory(
            settingController: SettingController,
            appSettingsStorage: AppSettingsStorage,
            onAutoStartSettingsChanged: () -> Unit = {},
        ): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                SettingViewModel(
                    settingController = settingController,
                    appSettingsStorage = appSettingsStorage,
                    onAutoStartSettingsChanged = onAutoStartSettingsChanged,
                )
            }
        }
    }
}

internal fun mergeCoreServerAddresses(
    coreAddresses: List<String>,
    disabledAddresses: List<ListenAddressListItem>,
): List<ListenAddressListItem> =
    coreAddresses.map { ListenAddressListItem(enabled = true, uri = it) } +
        disabledAddresses.filter { disabled ->
            !disabled.enabled && disabled.uri !in coreAddresses
        }

private fun ListenAddressSetting.trim(): ListenAddressSetting =
    copy(
        relays = relays.map { relayItem ->
            relayItem.copy(uri = ( rebuildUriOrNot(relayItem.uri)) )
        }
    )

private fun List<ListenAddressListItem>.trim(): List<ListenAddressListItem> =
    map { item ->
        item.copy(
            uri = rebuildUriOrNot(item.uri),
        )
    }

private fun rebuildUriOrNot(raw: String): String {
    val parsed = raw.trim().toKmpUriOrNull() ?: return raw
    val scheme = parsed.scheme?.lowercase() ?: return raw
    val authority = parsed.encodedAuthority ?: return raw

    if (!parsed.isHierarchical || parsed.host.isNullOrBlank()) {
        return raw
    }

    return Uri.Builder()
        .scheme(scheme)
        .encodedAuthority(authority)
        .path(parsed.path)
        .encodedQuery(parsed.encodedQuery)
        .fragment(parsed.fragment)
        .build()
        .toString()
}

internal fun SettingConfiguration.toFormState(): SettingFormState {
    val defaults = SettingConfiguration.startupDefaults()
    return SettingFormState(
        deviceName = deviceName,
        minHomeDiskFree = minHomeDiskFree.editableStringUnless(defaults.minHomeDiskFree),
        minHomeDiskFreeUnit = minHomeDiskFreeUnit,
        usageReportingEnabled = usageReportingEnabled,
        guiListenAddress = guiListenAddress,
        guiPort = guiPort.editableStringUnless(defaults.guiPort),
        guiAuthenticationEnabled = guiAuthenticationEnabled,
        guiUser = guiUser,
        newGuiPassword = "",
        guiTheme = guiTheme,
        guiUseTls = guiUseTls,
        listenAddresses = listenAddresses.joinToString(", "),
        globalDiscoveryServers = globalDiscoveryServers.joinToString(", "),
        maxSendKiBPerSecond = maxSendKiBPerSecond.editableStringUnless(defaults.maxSendKiBPerSecond),
        maxReceiveKiBPerSecond = maxReceiveKiBPerSecond.editableStringUnless(defaults.maxReceiveKiBPerSecond),
        reconnectionIntervalSeconds =
            reconnectionIntervalSeconds.editableStringUnless(defaults.reconnectionIntervalSeconds),
        limitBandwidthInLan = limitBandwidthInLan,
        globalDiscoveryEnabled = globalDiscoveryEnabled,
        localDiscoveryEnabled = localDiscoveryEnabled,
        localDiscoveryPort = localDiscoveryPort.editableStringUnless(defaults.localDiscoveryPort),
        localDiscoveryMulticastAddress =
            localDiscoveryMulticastAddress.takeUnless { it == defaults.localDiscoveryMulticastAddress }.orEmpty(),
        announceLanAddresses = announceLanAddresses,
        natEnabled = natEnabled,
        relaysEnabled = relaysEnabled,
        alwaysLocalNetworks = alwaysLocalNetworks.editableStringUnless(defaults.alwaysLocalNetworks),
        connectionLimitMax = connectionLimitMax.editableStringUnless(defaults.connectionLimitMax),
    )
}

private fun Double.editableString(): String =
    if (this % 1.0 == 0.0) toLong().toString() else toString()

private fun Double.editableStringUnless(defaultValue: Double): String =
    takeUnless { it == defaultValue }?.editableString().orEmpty()

private fun Int.editableStringUnless(defaultValue: Int): String =
    takeUnless { it == defaultValue }?.toString().orEmpty()

private fun List<String>.editableStringUnless(defaultValue: List<String>): String =
    takeUnless { it == defaultValue }?.joinToString("\n").orEmpty()

internal fun SettingFormState.toConfiguration(setting: SettingConfiguration): SettingConfiguration {
    val defaults = SettingConfiguration.startupDefaults()
    return setting.copy(
        deviceName = deviceName,
        minHomeDiskFree = minHomeDiskFree.toDoubleOrNull() ?: defaults.minHomeDiskFree,
        minHomeDiskFreeUnit = minHomeDiskFreeUnit,
        usageReportingEnabled = usageReportingEnabled,
        guiListenAddress = guiListenAddress,
        guiPort = guiPort.toIntOrNull() ?: defaults.guiPort,
        guiAuthenticationEnabled = guiAuthenticationEnabled,
        guiUser = guiUser,
        newGuiPassword = if (guiAuthenticationEnabled) newGuiPassword else "",
        guiTheme = guiTheme,
        guiUseTls = guiUseTls,
        listenAddresses = listenAddresses.toValues(),
        maxSendKiBPerSecond = maxSendKiBPerSecond.toIntOrNull() ?: defaults.maxSendKiBPerSecond,
        maxReceiveKiBPerSecond = maxReceiveKiBPerSecond.toIntOrNull() ?: defaults.maxReceiveKiBPerSecond,
        reconnectionIntervalSeconds =
            reconnectionIntervalSeconds.toIntOrNull() ?: defaults.reconnectionIntervalSeconds,
        limitBandwidthInLan = limitBandwidthInLan,
        globalDiscoveryEnabled = globalDiscoveryEnabled,
        globalDiscoveryServers = globalDiscoveryServers.toValues(),
        localDiscoveryEnabled = localDiscoveryEnabled,
        localDiscoveryPort = localDiscoveryPort.toIntOrNull() ?: defaults.localDiscoveryPort,
        localDiscoveryMulticastAddress =
            localDiscoveryMulticastAddress.ifBlank { defaults.localDiscoveryMulticastAddress },
        announceLanAddresses = announceLanAddresses,
        natEnabled = natEnabled,
        relaysEnabled = relaysEnabled,
        alwaysLocalNetworks = alwaysLocalNetworks.toValues().ifEmpty { defaults.alwaysLocalNetworks },
        connectionLimitMax = connectionLimitMax.toIntOrNull() ?: defaults.connectionLimitMax,
    )
}

private fun String.toValues(): List<String> = split(',', '\n')
    .map(String::trim)
    .filter(String::isNotBlank)

internal fun SettingConfiguration.trim(): SettingConfiguration = copy(
    deviceName = deviceName.trim(),
    guiListenAddress = guiListenAddress.trim().removePrefix("[").removeSuffix("]"),
    guiUser = guiUser.trim(),
    listenAddresses = listenAddresses.normalizedValues(),
    globalDiscoveryServers = globalDiscoveryServers.normalizedValues(),
    localDiscoveryMulticastAddress = localDiscoveryMulticastAddress.trim(),
    alwaysLocalNetworks = alwaysLocalNetworks.normalizedValues(),
)

private fun List<String>.normalizedValues(): List<String> = map(String::trim)
    .filter(String::isNotBlank)
    .distinct()

private suspend fun Throwable.userMessageOrNull(): String? =
    localizedUserMessageOrNull()
        ?: this::class.simpleName?.takeIf(String::isNotBlank)
