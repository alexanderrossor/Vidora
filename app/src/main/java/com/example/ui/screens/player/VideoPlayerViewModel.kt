package com.example.ui.screens.player

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.VideoDownloadEntity
import com.example.data.repository.VidoraRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

sealed class PlayerVideoState {
    data object Loading : PlayerVideoState()
    data class Ready(
        val video: VideoDownloadEntity,
        val uri: Uri,
        val shareableUri: Uri?,
    ) : PlayerVideoState()
    data object Unavailable : PlayerVideoState()
}

class VideoPlayerViewModel(
    videoId: Long,
    private val repository: VidoraRepository,
) : ViewModel() {

    val state: StateFlow<PlayerVideoState> = repository.observeVideoById(videoId)
        .map { entity ->
            if (entity == null) {
                PlayerVideoState.Unavailable
            } else {
                val uri = repository.getPlayableUri(entity)
                if (uri != null) {
                    PlayerVideoState.Ready(
                        video = entity,
                        uri = uri,
                        shareableUri = repository.getShareableUri(entity),
                    )
                } else {
                    PlayerVideoState.Unavailable
                }
            }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = PlayerVideoState.Loading,
        )

    companion object {
        fun factory(videoId: Long, repository: VidoraRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return VideoPlayerViewModel(videoId, repository) as T
                }
            }
    }
}
