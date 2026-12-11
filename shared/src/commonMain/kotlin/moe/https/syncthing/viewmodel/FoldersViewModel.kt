package moe.https.syncthing.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import moe.https.syncthing.core.FoldersController
import moe.https.syncthing.core.NewFolderConfiguration
import moe.https.syncthing.core.PendingMessage
import moe.https.syncthing.core.PendingMessages
import moe.https.syncthing.core.SyncthingPendingFolder
import moe.https.syncthing.core.localizedUserMessageOrNull
import moe.https.syncthing.generated.resources.*
import moe.https.syncthing.ui.model.FoldersUiState
import moe.https.syncthing.ui.model.updateFrom
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getString

class FoldersViewModel(
    private val foldersController: FoldersController,
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(FoldersUiState())
    val uiState: StateFlow<FoldersUiState> = mutableUiState.asStateFlow()
    private val pendingActionMessages = PendingMessages<String>()
    val actionMessages = pendingActionMessages.messages

    fun consumeActionMessages(message: PendingMessage<String>): Boolean =
        pendingActionMessages.consume(message)

    private val refreshMutex = Mutex()

    fun refreshFolders() = refreshFolders(showLoading = true)

    fun refreshInBackground() = refreshFolders(showLoading = false)

    private fun refreshFolders(showLoading: Boolean) {
        viewModelScope.launch {
            // Repeated refreshes must not queue behind a slow request.
            if (!refreshMutex.tryLock()) return@launch
            try {
                refreshSnapshot(showLoading)
            } finally {
                refreshMutex.unlock()
            }
        }
    }

    private suspend fun refreshSnapshot(showLoading: Boolean) {
        mutableUiState.update {
            it.copy(isLoading = showLoading || !it.hasLoaded, loadError = null)
        }
        try {
            val snapshot = foldersController.loadFolders()
            mutableUiState.update { it.updateFrom(snapshot) }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Throwable) {
            val errorMessage = error.userMessage()
            mutableUiState.update {
                it.copy(hasLoaded = true, loadError = errorMessage)
            }
        } finally {
            mutableUiState.update { it.copy(isLoading = false) }
        }
    }

    fun rescanFolder(folderId: String) {
        val normalizedFolderId = folderId.trim()
        if (normalizedFolderId.isBlank()) {
            showError(Res.string.folder_error_folder_id_required)
            return
        }
        val state = mutableUiState.value
        val folder = state.folders.firstOrNull { it.id == normalizedFolderId } ?: return
        if (state.isLoading || state.isPausingAllFolders || state.isResumingAllFolders ||
            state.isRescanningAllFolders || folder.paused ||
            folder.state == "scanning" || folder.state == "scan-wait" ||
            normalizedFolderId in state.rescanningFolderIds
        ) return

        mutableUiState.update {
            it.copy(
                rescanningFolderIds = it.rescanningFolderIds + normalizedFolderId,
                actionError = null,
            )
        }
        viewModelScope.launch {
            try {
                // Scans can take minutes; do not hold the snapshot refresh mutex.
                foldersController.rescanFolder(normalizedFolderId)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                val errorMessage = error.userMessage()
                pendingActionMessages.add(errorMessage)
                mutableUiState.update { it.copy(actionError = errorMessage) }
            } finally {
                mutableUiState.update {
                    it.copy(rescanningFolderIds = it.rescanningFolderIds - normalizedFolderId)
                }
            }
            // A refresh started before scan completion may contain old statistics.
            // Always fetch once more after it finishes, rather than dropping this refresh.
            refreshMutex.withLock { refreshSnapshot(showLoading = false) }
        }
    }

    fun pauseAllFolders() {
        setAllFoldersPaused(true)
    }

    fun resumeAllFolders() {
        setAllFoldersPaused(false)
    }

    private fun setAllFoldersPaused(paused: Boolean) {
        val state = mutableUiState.value
        if (paused && !state.canPauseAllFolders || !paused && !state.canResumeAllFolders) return
        mutableUiState.update {
            it.copy(
                isPausingAllFolders = paused,
                isResumingAllFolders = !paused,
                actionError = null,
            )
        }
        viewModelScope.launch {
            try {
                refreshMutex.withLock {
                    mutableUiState.update { it.copy(isLoading = true) }
                    try {
                        if (paused) foldersController.pauseAllFolders() else foldersController.resumeAllFolders()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Throwable) {
                        val errorMessage = error.userMessage()
                        pendingActionMessages.add(errorMessage)
                        mutableUiState.update { it.copy(actionError = errorMessage) }
                    }
                    refreshSnapshot(showLoading = true)
                }
            } finally {
                mutableUiState.update {
                    it.copy(isPausingAllFolders = false, isResumingAllFolders = false, isLoading = false)
                }
            }
        }
    }

    fun rescanAllFolders() {
        if (!mutableUiState.value.canRescanAllFolders) return
        mutableUiState.update { it.copy(isRescanningAllFolders = true, actionError = null) }
        viewModelScope.launch {
            try {
                // Like a single-folder scan, a full scan must not block snapshot refreshes.
                foldersController.rescanAllFolders()
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                val errorMessage = error.userMessage()
                pendingActionMessages.add(errorMessage)
                mutableUiState.update { it.copy(actionError = errorMessage) }
            } finally {
                mutableUiState.update { it.copy(isRescanningAllFolders = false) }
            }
            refreshMutex.withLock { refreshSnapshot(showLoading = false) }
        }
    }

    fun addFolder(configuration: NewFolderConfiguration) {
        saveFolder(configuration, updating = false)
    }

    fun updateFolder(configuration: NewFolderConfiguration) {
        saveFolder(configuration, updating = true)
    }

    fun deleteFolder(
        folderId: String,
        deleteLocalFiles: Boolean,
        onSuccess: () -> Unit = {},
    ) {
        updateConfiguredFolder(folderId, onSuccess) { normalizedFolderId ->
            foldersController.deleteFolder(normalizedFolderId, deleteLocalFiles)
        }
    }

    fun setFolderPaused(folderId: String, paused: Boolean) {
        updateConfiguredFolder(folderId) { normalizedFolderId ->
            foldersController.setFolderPaused(normalizedFolderId, paused)
        }
    }

    fun dismissPendingFolder(folder: SyncthingPendingFolder) {
        updatePendingFolder {
            foldersController.dismissPendingFolder(folder)
        }
    }

    fun ignorePendingFolder(folder: SyncthingPendingFolder) {
        updatePendingFolder {
            foldersController.ignorePendingFolder(folder)
        }
    }

    private fun updatePendingFolder(
        operation: suspend () -> Unit,
    ) {
        viewModelScope.launch {
            refreshMutex.withLock {
                if (mutableUiState.value.isPendingFolderActionInProgress) return@withLock

                mutableUiState.update {
                    it.copy(isPendingFolderActionInProgress = true, actionError = null)
                }
                try {
                    operation()
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    val errorMessage = error.userMessage()
                    pendingActionMessages.add(errorMessage)
                    mutableUiState.update {
                        it.copy(isPendingFolderActionInProgress = false, actionError = errorMessage)
                    }
                    return@withLock
                }
                mutableUiState.update { it.copy(loadError = null) }
                try {
                    val pendingFolders = foldersController.loadPendingFolders()
                    mutableUiState.update {
                        it.copy(
                            pendingFolders = pendingFolders,
                            isPendingFolderActionInProgress = false,
                        )
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    val errorMessage = error.userMessage()
                    mutableUiState.update {
                        it.copy(
                            isPendingFolderActionInProgress = false,
                            loadError = errorMessage,
                        )
                    }
                }
            }
        }
    }

    private fun updateConfiguredFolder(
        folderId: String,
        onSuccess: () -> Unit = {},
        operation: suspend (String) -> Unit,
    ) {
        val normalizedFolderId = folderId.trim()
        if (normalizedFolderId.isBlank()) {
            showError(Res.string.folder_error_folder_id_required)
            return
        }

        viewModelScope.launch {
            refreshMutex.withLock {
                if (mutableUiState.value.isLoading) return@withLock

                mutableUiState.update { it.copy(isLoading = true, actionError = null) }
                try {
                    operation(normalizedFolderId)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    val errorMessage = error.userMessage()
                    pendingActionMessages.add(errorMessage)
                    mutableUiState.update {
                        it.copy(
                            isLoading = false,
                            actionError = errorMessage,
                        )
                    }
                    return@withLock
                }
                refreshSnapshot(showLoading = true)
                onSuccess()
            }
        }
    }

    private fun saveFolder(configuration: NewFolderConfiguration, updating: Boolean) {
        val normalizedConfiguration = configuration.copy(
            folderId = configuration.folderId.trim(),
            label = configuration.label.trim().ifBlank {
                configuration.folderId.trim()
            },
            group = configuration.group.trim(),
            path = configuration.path.trim(),
            devices = configuration.devices.map { device ->
                device.copy(deviceId = device.deviceId.trim())
            },
            availableDeviceIds = configuration.availableDeviceIds.map(String::trim).toSet(),
        )
        val validationMessage = when {
            normalizedConfiguration.folderId.isBlank() -> Res.string.folder_error_folder_id_required
            normalizedConfiguration.path.isBlank() -> Res.string.folder_error_folder_path_required
            normalizedConfiguration.versioningCleanoutDays < 0 ||
                normalizedConfiguration.versioningKeep < 0 ||
                normalizedConfiguration.versioningCleanupIntervalSeconds < 0 ||
                normalizedConfiguration.rescanIntervalSeconds < 0 -> Res.string.folder_error_time_count_nonnegative
            normalizedConfiguration.versioningCleanupIntervalSeconds > 31_536_000 ->
                Res.string.folder_error_cleanup_interval_year
            normalizedConfiguration.versioning == NewFolderConfiguration.Versioning.EXTERNAL &&
                normalizedConfiguration.versioningExternalCommand.isBlank() -> Res.string.folder_error_external_command_required
            else -> null
        }
        if (validationMessage != null) {
            showError(validationMessage)
            return
        }

        viewModelScope.launch {
            refreshMutex.withLock {
                if (mutableUiState.value.isLoading) return@withLock

                mutableUiState.update { it.copy(isLoading = true, actionError = null) }
                try {
                    if (updating) foldersController.updateFolder(normalizedConfiguration)
                    else foldersController.addFolder(normalizedConfiguration)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Throwable) {
                    val errorMessage = error.userMessage()
                    pendingActionMessages.add(errorMessage)
                    mutableUiState.update {
                        it.copy(
                            isLoading = false,
                            actionError = errorMessage,
                        )
                    }
                    return@withLock
                }
                refreshSnapshot(showLoading = true)
            }
        }
    }

    companion object {
        fun factory(foldersController: FoldersController): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                FoldersViewModel(foldersController)
            }
        }
    }

    private fun showError(resource: StringResource) {
        viewModelScope.launch {
            val errorMessage = getString(resource)
            pendingActionMessages.add(errorMessage)
            mutableUiState.update { it.copy(actionError = errorMessage) }
        }
    }
}

private suspend fun Throwable.userMessage(): String =
    localizedUserMessageOrNull()
        ?: this::class.simpleName?.takeIf(String::isNotBlank)
        ?: getString(Res.string.common_unknown)
