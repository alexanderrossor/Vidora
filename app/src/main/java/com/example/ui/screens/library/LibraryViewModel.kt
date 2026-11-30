package com.example.ui.screens.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.VideoDownloadEntity
import com.example.data.remote.UrlSecurityValidator
import com.example.data.repository.VidoraRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class LibraryUiState(
    val searchQuery: String = "",
    val selectedResolution: String? = null,
    val availableResolutions: List<String> = emptyList(),
    val videos: List<VideoDownloadEntity> = emptyList(),
    val totalVideoCount: Int = 0,
    val totalStorageBytes: Long = 0L,
)

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModel(
    private val repository: VidoraRepository,
) : ViewModel() {

    private val searchQueryFlow = MutableStateFlow("")
    private val selectedResolutionFlow = MutableStateFlow<String?>(null)

    private val searchedVideosFlow = searchQueryFlow.flatMapLatest { rawQuery ->
        val trimmed = rawQuery.trim()
        if (trimmed.isEmpty()) {
            repository.completedVideos
        } else {
            repository.searchCompletedVideos(trimmed)
        }
    }

    val uiState: StateFlow<LibraryUiState> = combine(
        searchQueryFlow,
        selectedResolutionFlow,
        repository.completedResolutions,
        repository.completedVideos,
        searchedVideosFlow,
    ) { query, selectedRes, resolutions, allCompleted, searched ->
        val effectiveRes = selectedRes?.takeIf { it in resolutions }
        val filtered = if (effectiveRes == null) {
            searched
        } else {
            searched.filter { it.resolution == effectiveRes }
        }
        LibraryUiState(
            searchQuery = query,
            selectedResolution = effectiveRes,
            availableResolutions = resolutions,
            videos = filtered,
            totalVideoCount = allCompleted.size,
            totalStorageBytes = allCompleted.sumOf { it.totalBytes.coerceAtLeast(0L) },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LibraryUiState(),
    )

    fun onSearchQueryChanged(query: String) {
        searchQueryFlow.value = query
    }

    fun onResolutionSelected(resolution: String?) {
        selectedResolutionFlow.value = resolution
    }

    fun renameVideo(videoId: Long, rawTitle: String, onResult: (Boolean) -> Unit) {
        val sanitized = UrlSecurityValidator.sanitizeFileName(rawTitle, fallback = "")
        if (sanitized.isBlank()) {
            onResult(false)
            return
        }
        viewModelScope.launch {
            val ok = repository.renameVideo(videoId, sanitized)
            onResult(ok)
        }
    }

    fun deleteVideo(videoId: Long, onDeleted: () -> Unit) {
        viewModelScope.launch {
            repository.deleteVideo(videoId)
            onDeleted()
        }
    }

    fun getShareableUri(video: VideoDownloadEntity): Uri? {
        return repository.getShareableUri(video)
    }

    fun importVideo(context: android.content.Context, uri: Uri, onImported: (Boolean) -> Unit) {
        viewModelScope.launch {
            val res = runCatching { repository.importLocalVideo(context, uri) }.getOrNull()
            onImported(res != null && res > 0L)
        }
    }

    companion object {
        fun factory(repository: VidoraRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return LibraryViewModel(repository) as T
                }
            }
    }
}
