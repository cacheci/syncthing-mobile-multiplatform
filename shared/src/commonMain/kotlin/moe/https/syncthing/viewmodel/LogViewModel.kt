package moe.https.syncthing.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import moe.https.syncthing.core.CoreLogReader
import moe.https.syncthing.core.CoreLogSource
import moe.https.syncthing.core.localizedUserMessageOrNull
import moe.https.syncthing.generated.resources.*
import moe.https.syncthing.ui.model.LogUiState
import org.jetbrains.compose.resources.getString
import kotlin.time.Duration.Companion.milliseconds

class LogViewModel(
    private val coreLogReader: CoreLogReader,
) : ViewModel() {
    private val mutableUiState = MutableStateFlow(LogUiState())
    val uiState: StateFlow<LogUiState> = mutableUiState.asStateFlow()

    private val readMutex = Mutex()
    private var pollingJob: Job? = null

    fun selectCoreLogSource(coreLogSource: CoreLogSource) {
        if (mutableUiState.value.source == coreLogSource) return
        mutableUiState.update {
            it.copy(
                source = coreLogSource,
                content = "",
                refreshedAt = null,
                error = null,
            )
        }
        refreshCoreLog()
    }

    fun onCoreLogPageVisibilityChanged(visible: Boolean) {
        if (!visible) {
            pollingJob?.cancel()
            pollingJob = null
            return
        }
        if (pollingJob?.isActive == true) return
        pollingJob = viewModelScope.launch {
            while (isActive) {
                loadCoreLog()
                delay(REFRESH_INTERVAL_MILLIS.milliseconds)
            }
        }
    }

    fun refreshCoreLog() {
        viewModelScope.launch { loadCoreLog() }
    }

    private suspend fun loadCoreLog() = readMutex.withLock {
        val source = mutableUiState.value.source
        mutableUiState.update { it.copy(isLoading = true, error = null) }
        runCatching { coreLogReader.readCoreLog(source) }
            .onSuccess { result ->
                if (mutableUiState.value.source == source) {
                    mutableUiState.update {
                        it.copy(
                            content = result.text,
                            refreshedAt = result.refreshedAt,
                            isLoading = false,
                            error = null,
                        )
                    }
                }
            }
            .onFailure { error ->
                if (mutableUiState.value.source == source) {
                    val errorMessage = error.localizedUserMessageOrNull()
                        ?: error::class.simpleName
                        ?: getString(Res.string.log_error_read_logs)
                    mutableUiState.update {
                        it.copy(
                            isLoading = false,
                            error = errorMessage,
                        )
                    }
                }
            }
    }

    companion object {
        private const val REFRESH_INTERVAL_MILLIS = 2_000L

        fun factory(coreLogReader: CoreLogReader): ViewModelProvider.Factory = viewModelFactory {
            initializer {
                LogViewModel(coreLogReader)
            }
        }
    }
}
