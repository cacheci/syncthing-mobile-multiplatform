package moe.https.syncthing.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import moe.https.syncthing.core.CoreController
import moe.https.syncthing.core.PendingMessage
import moe.https.syncthing.ui.model.CoreUiEffect
import moe.https.syncthing.ui.model.CoreUiState

class CoreViewModel(
    private val coreController: CoreController,
) : ViewModel() {
    val uiState: StateFlow<CoreUiState> = coreController.snapshot
        .map(CoreUiState::from)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
            initialValue = CoreUiState.from(coreController.snapshot.value),
        )

    private val mutableEffects = MutableSharedFlow<CoreUiEffect>(
        extraBufferCapacity = 1,
    )
    val effects = mutableEffects.asSharedFlow()

    val coreOperationMessages = coreController.operationMessages

    fun consumeCoreOperationMessage(message: PendingMessage<String>): Boolean =
        coreController.consumeOperationMessage(message)

    fun startCore() {
        coreController.startCore()
    }

    fun stopCore() {
        coreController.stopCore()
    }

    fun requestCoreImport() {
        mutableEffects.tryEmit(CoreUiEffect.OpenCorePicker)
    }

    fun onCoreImportSourceSelected(sourceUri: String?) {
        if (sourceUri == null) return
        viewModelScope.launch {
            coreController.importCore(sourceUri)
        }
    }

    fun selectCore(coreId: String) {
        viewModelScope.launch {
            coreController.selectCore(coreId)
        }
    }

    fun deleteCore(coreId: String) {
        viewModelScope.launch {
            coreController.deleteCore(coreId)
        }
    }

    companion object {
        private const val STOP_TIMEOUT_MILLIS = 5_000L

        fun factory(coreController: CoreController): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                CoreViewModel(coreController)
            }
        }
    }
}
