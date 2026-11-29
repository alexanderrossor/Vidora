package com.example.ui.screens.queue

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.local.DownloadStatus
import com.example.data.local.VideoDownloadEntity
import com.example.data.repository.VidoraRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class QueueFilter {
    ACTIVE_QUEUE,
    ALL,
}

data class QueueUiState(
    val filter: QueueFilter = QueueFilter.ACTIVE_QUEUE,
    val items: List<VideoDownloadEntity> = emptyList(),
    val activeCount: Int = 0,
)

class QueueViewModel(
    private val repository: VidoraRepository,
) : ViewModel() {

    private val selectedFilter = MutableStateFlow(QueueFilter.ACTIVE_QUEUE)

    val uiState: StateFlow<QueueUiState> = combine(
        selectedFilter,
        repository.allDownloads,
    ) { filter, all ->
        val filtered = when (filter) {
            QueueFilter.ACTIVE_QUEUE -> all.filter { it.status != DownloadStatus.COMPLETED }
            QueueFilter.ALL -> all
        }
        QueueUiState(
            filter = filter,
            items = filtered,
            activeCount = all.count { it.status.isActive || it.status == DownloadStatus.PAUSED },
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = QueueUiState(),
    )

    fun setFilter(filter: QueueFilter) {
        selectedFilter.value = filter
    }

    fun pause(id: Long) {
        viewModelScope.launch { repository.pauseDownload(id) }
    }

    fun resume(id: Long) {
        viewModelScope.launch { repository.resumeDownload(id) }
    }

    fun cancel(id: Long) {
        viewModelScope.launch { repository.cancelDownload(id) }
    }

    fun retry(id: Long) {
        viewModelScope.launch { repository.retryDownload(id) }
    }

    fun removeEntry(id: Long) {
        viewModelScope.launch { repository.removeQueueEntry(id) }
    }

    companion object {
        fun factory(repository: VidoraRepository): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return QueueViewModel(repository) as T
                }
            }
    }
}
