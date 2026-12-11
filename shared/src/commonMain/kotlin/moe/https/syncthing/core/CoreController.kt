package moe.https.syncthing.core

import kotlinx.coroutines.flow.StateFlow

interface CoreController {
    val snapshot: StateFlow<CoreSnapshot>
    val operationMessages: StateFlow<List<PendingMessage<String>>>

    fun consumeOperationMessage(message: PendingMessage<String>): Boolean

    fun startCore()

    fun stopCore()

    suspend fun selectCore(coreId: String)

    suspend fun deleteCore(coreId: String)

    suspend fun importCore(sourceUri: String)
}

interface DevicesController {
    suspend fun loadDevices(): DevicesSnapshot
    suspend fun loadPendingDevices(): List<SyncthingPendingDevice>

    suspend fun addDevice(configuration: NewDeviceConfiguration)
    suspend fun updateDevice(configuration: NewDeviceConfiguration)
    suspend fun deleteDevice(deviceId: String)
    suspend fun setDevicePaused(deviceId: String, paused: Boolean)
    suspend fun pauseAllDevices()
    suspend fun resumeAllDevices()
    suspend fun dismissPendingDevice(deviceId: String)
    suspend fun ignorePendingDevice(device: SyncthingPendingDevice)
}

interface FoldersController {
    suspend fun loadFolders(): FoldersSnapshot
    suspend fun loadPendingFolders(): List<SyncthingPendingFolder>

    suspend fun addFolder(configuration: NewFolderConfiguration)
    suspend fun updateFolder(configuration: NewFolderConfiguration)
    suspend fun deleteFolder(folderId: String, deleteLocalFiles: Boolean)
    suspend fun setFolderPaused(folderId: String, paused: Boolean)
    suspend fun rescanFolder(folderId: String)
    suspend fun pauseAllFolders()
    suspend fun resumeAllFolders()
    suspend fun rescanAllFolders()
    suspend fun dismissPendingFolder(folder: SyncthingPendingFolder)
    suspend fun ignorePendingFolder(folder: SyncthingPendingFolder)
}

interface RecentChangesController {
    suspend fun loadRecentChanges(): List<SyncthingRecentChange>
}

interface SettingController {
    suspend fun loadIgnoredItems(): IgnoredItemsSnapshot

    suspend fun unignoreDevice(deviceId: String)

    suspend fun unignoreFolder(folderId: String, deviceId: String)

    suspend fun restartCore(): Boolean = false

    suspend fun loadSetting(): SettingSnapshot

    suspend fun pingDiscoveryServer(address: String): Long

    suspend fun saveSetting(
        configuration: SettingConfiguration,
        guiTlsFiles: Map<GuiTlsFile, ByteArray> = emptyMap(),
    ): SettingSaveResult

    suspend fun saveSettingChange(
        previous: SettingConfiguration,
        configuration: SettingConfiguration,
        guiTlsFiles: Map<GuiTlsFile, ByteArray> = emptyMap(),
    ): SettingSaveResult = saveSetting(configuration, guiTlsFiles)
}
