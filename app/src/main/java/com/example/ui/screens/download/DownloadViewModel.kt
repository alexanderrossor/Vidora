package com.example.ui.screens.download

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.VideoDownloadEntity
import com.example.data.remote.LinkInspectionResult
import com.example.data.remote.ResolutionTier
import com.example.data.remote.VideoPreview
import com.example.data.repository.VidoraRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class InspectionErrorType {
    INVALID_URL,
    UNSAFE_URL,
    NEEDS_BACKEND,
    NETWORK_GENERIC,
}

sealed class InspectionUiState {
    data object Idle : InspectionUiState()
    data object Loading : InspectionUiState()
    data class PreviewReady(
        val preview: VideoPreview,
        val selectedTier: ResolutionTier,
    ) : InspectionUiState()

    data class Error(
        val type: InspectionErrorType,
        val detail: String = "",
    ) : InspectionUiState()
}

data class DownloadScreenState(
    val urlInput: String = "",
    val inspectionState: InspectionUiState = InspectionUiState.Idle,
    val isStartingDownload: Boolean = false,
)

class DownloadViewModel(
    private val repository: VidoraRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(DownloadScreenState())
    val uiState: StateFlow<DownloadScreenState> = _uiState.asStateFlow()

    val activeDownloads: StateFlow<List<VideoDownloadEntity>> = repository.queueDownloads
        .map { list -> list.take(3) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    fun onUrlChanged(newValue: String) {
        _uiState.update { state ->
            state.copy(
                urlInput = newValue,
                inspectionState = if (state.inspectionState is InspectionUiState.Error) {
                    InspectionUiState.Idle
                } else {
                    state.inspectionState
                },
            )
        }
    }

    fun clearUrl() {
        _uiState.update {
            DownloadScreenState()
        }
    }

    fun applyExternalUrl(url: String, autoInspect: Boolean = true) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return
        _uiState.update { it.copy(urlInput = trimmed) }
        if (autoInspect) {
            inspectCurrentUrl()
        }
    }

    fun inspectCurrentUrl() {
        val url = _uiState.value.urlInput.trim()
        if (url.isEmpty()) {
            _uiState.update {
                it.copy(inspectionState = InspectionUiState.Error(InspectionErrorType.INVALID_URL))
            }
            return
        }

        viewModelScope.launch {
            _uiState.update { it.copy(inspectionState = InspectionUiState.Loading) }
            when (val result = repository.inspectLink(url)) {
                is LinkInspectionResult.Success -> {
                    val defaultTier = result.preview.defaultSelectedOption?.tier ?: ResolutionTier.P720
                    _uiState.update {
                        it.copy(
                            inspectionState = InspectionUiState.PreviewReady(
                                preview = result.preview,
                                selectedTier = defaultTier,
                            )
                        )
                    }
                }
                LinkInspectionResult.InvalidUrl -> {
                    _uiState.update {
                        it.copy(inspectionState = InspectionUiState.Error(InspectionErrorType.INVALID_URL))
                    }
                }
                LinkInspectionResult.UnsafeUrl -> {
                    _uiState.update {
                        it.copy(inspectionState = InspectionUiState.Error(InspectionErrorType.UNSAFE_URL))
                    }
                }
                LinkInspectionResult.NeedsBackendResolver -> {
                    _uiState.update {
                        it.copy(inspectionState = InspectionUiState.Error(InspectionErrorType.NEEDS_BACKEND))
                    }
                }
                is LinkInspectionResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            inspectionState = InspectionUiState.Error(
                                type = InspectionErrorType.NETWORK_GENERIC,
                                detail = result.reason,
                            )
                        )
                    }
                }
            }
        }
    }

    fun selectResolution(tier: ResolutionTier) {
        _uiState.update { state ->
            val current = state.inspectionState
            if (current is InspectionUiState.PreviewReady) {
                val option = current.preview.qualityOptions.firstOrNull { it.tier == tier }
                if (option != null && option.isAvailable) {
                    state.copy(inspectionState = current.copy(selectedTier = tier))
                } else {
                    state
                }
            } else {
                state
            }
        }
    }

    fun startSelectedDownload(onEnqueued: () -> Unit) {
        val current = _uiState.value.inspectionState
        if (current !is InspectionUiState.PreviewReady) return
        val quality = current.preview.qualityOptions
            .firstOrNull { it.tier == current.selectedTier && it.isAvailable }
            ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isStartingDownload = true) }
            try {
                repository.startDownload(current.preview, quality)
                _uiState.update {
                    DownloadScreenState()
                }
                onEnqueued()
            } finally {
                _uiState.update { it.copy(isStartingDownload = false) }
            }
        }
    }

    fun pauseDownload(id: Long) {
        viewModelScope.launch { repository.pauseDownload(id) }
    }

    fun resumeDownload(id: Long) {
        viewModelScope.launch { repository.resumeDownload(id) }
    }

    fun cancelDownload(id: Long) {
        viewModelScope.launch { repository.cancelDownload(id) }
    }

    fun retryDownload(id: Long) {
        viewModelScope.launch { repository.retryDownload(id) }
    }

    companion object {
        fun factory(repository: VidoraRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return DownloadViewModel(repository) as T
                }
            }
    }
}
