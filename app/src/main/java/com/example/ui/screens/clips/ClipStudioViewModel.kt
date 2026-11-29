package com.example.ui.screens.clips

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.ai.ViralClipAiService
import com.example.data.firebase.ClipInstructionPreset
import com.example.data.firebase.SavedViralClip
import com.example.data.firebase.UserProfile
import com.example.data.local.LocalStudioRepository
import com.example.data.local.VideoDownloadEntity
import com.example.data.repository.VidoraRepository
import com.example.data.remote.LinkInspectionResult
import com.example.data.storage.VideoClipTrimmer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SelectedClipSource(
    val uri: Uri,
    val title: String,
    val mimeType: String = "video/mp4",
    val durationMs: Long = 0L,
    val libraryVideoId: Long? = null,
)

data class ClipStudioUiState(
    val selectedSource: SelectedClipSource? = null,
    val instructionText: String = "",
    val targetPlatform: String = "all",
    val targetDurationSeconds: Int = 30,
    val isAnalyzing: Boolean = false,
    val exportingClipId: String? = null,
    val errorMessage: String? = null,
    val exportedUrisByClipId: Map<String, Uri> = emptyMap(),
    val youtubeUrlInput: String = "",
    val isInspectingUrl: Boolean = false,
)

class ClipStudioViewModel(
    private val vidoraRepository: VidoraRepository,
    private val studioRepository: LocalStudioRepository,
    private val aiService: ViralClipAiService,
    private val clipTrimmer: VideoClipTrimmer,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ClipStudioUiState())
    val uiState: StateFlow<ClipStudioUiState> = _uiState.asStateFlow()

    val libraryVideos: StateFlow<List<VideoDownloadEntity>> = vidoraRepository.completedVideos
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    val userProfile: StateFlow<UserProfile?> = studioRepository.observeUserProfile()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )

    val savedPresets: StateFlow<List<ClipInstructionPreset>> = studioRepository.observePresets()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    val viralClips: StateFlow<List<SavedViralClip>> = studioRepository.observeViralClips()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    fun selectLibraryVideo(entity: VideoDownloadEntity): Boolean {
        val uri = vidoraRepository.getShareableUri(entity) ?: vidoraRepository.getPlayableUri(entity)
            ?: return false
        _uiState.update {
            it.copy(
                selectedSource = SelectedClipSource(
                    uri = uri,
                    title = entity.title,
                    mimeType = entity.mimeType,
                    durationMs = entity.durationMs,
                    libraryVideoId = entity.id,
                ),
                errorMessage = null,
            )
        }
        return true
    }

    fun selectDeviceVideo(context: Context, uri: Uri) {
        viewModelScope.launch {
            val source = withContext(Dispatchers.IO) {
                var displayName = "Video"
                runCatching {
                    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (cursor.moveToFirst() && nameIdx >= 0) {
                            val raw = cursor.getString(nameIdx)
                            if (!raw.isNullOrBlank()) {
                                displayName = raw.substringBeforeLast(".")
                            }
                        }
                    }
                }
                val mime = context.contentResolver.getType(uri) ?: "video/mp4"
                var durationMs = 0L
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L
                } catch (_: Exception) {
                    durationMs = 0L
                } finally {
                    runCatching { retriever.release() }
                }

                SelectedClipSource(
                    uri = uri,
                    title = displayName.take(120),
                    mimeType = mime,
                    durationMs = durationMs,
                    libraryVideoId = null,
                )
            }
            _uiState.update {
                it.copy(selectedSource = source, errorMessage = null)
            }
        }
    }

    fun onYoutubeUrlChanged(url: String) {
        _uiState.update { it.copy(youtubeUrlInput = url, errorMessage = null) }
    }

    fun loadAndInspectYouTubeUrl(url: String, onLoaded: () -> Unit, onError: (String) -> Unit) {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) {
            onError("Enter a valid YouTube or video URL.")
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isInspectingUrl = true, errorMessage = null) }
            try {
                when (val result = vidoraRepository.inspectLink(trimmed)) {
                    is LinkInspectionResult.Success -> {
                        val preview = result.preview
                        val bestQuality = preview.qualityOptions.firstOrNull { it.isAvailable }
                        if (bestQuality == null || bestQuality.downloadUrl.isBlank()) {
                            _uiState.update { it.copy(isInspectingUrl = false) }
                            onError("No downloadable stream available for this video.")
                            return@launch
                        }
                        val downloadId = vidoraRepository.startDownload(preview, bestQuality)
                        val streamUri = Uri.parse(bestQuality.downloadUrl)
                        val source = SelectedClipSource(
                            uri = streamUri,
                            title = preview.title,
                            mimeType = bestQuality.mimeType,
                            durationMs = preview.durationMs,
                            libraryVideoId = downloadId,
                        )
                        _uiState.update {
                            it.copy(
                                selectedSource = source,
                                isInspectingUrl = false,
                                youtubeUrlInput = "",
                                errorMessage = null,
                            )
                        }
                        onLoaded()
                    }
                    is LinkInspectionResult.InvalidUrl -> {
                        _uiState.update { it.copy(isInspectingUrl = false) }
                        onError("Invalid video URL syntax.")
                    }
                    is LinkInspectionResult.UnsafeUrl -> {
                        _uiState.update { it.copy(isInspectingUrl = false) }
                        onError("Unsafe or restricted URL scheme.")
                    }
                    is LinkInspectionResult.NeedsBackendResolver -> {
                        _uiState.update { it.copy(isInspectingUrl = false) }
                        onError("This YouTube page link requires configuring the backend server in Settings.")
                    }
                    is LinkInspectionResult.Failure -> {
                        _uiState.update { it.copy(isInspectingUrl = false) }
                        onError(result.reason)
                    }
                }
            } catch (e: Exception) {
                _uiState.update { it.copy(isInspectingUrl = false) }
                onError(e.localizedMessage ?: "Inspection failed")
            }
        }
    }

    fun onInstructionChanged(text: String) {
        _uiState.update { it.copy(instructionText = text.take(600), errorMessage = null) }
    }

    fun onTargetPlatformChanged(platform: String) {
        _uiState.update { it.copy(targetPlatform = platform) }
    }

    fun onTargetDurationChanged(seconds: Int) {
        _uiState.update { it.copy(targetDurationSeconds = seconds) }
    }

    fun applyPreset(preset: ClipInstructionPreset) {
        _uiState.update {
            it.copy(
                instructionText = preset.instruction,
                targetPlatform = preset.targetPlatform,
                targetDurationSeconds = preset.clipDurationSeconds,
                errorMessage = null,
            )
        }
    }

    fun applyQuickInstruction(instruction: String) {
        _uiState.update {
            it.copy(instructionText = instruction, errorMessage = null)
        }
    }

    fun saveCurrentPreset(name: String, onResult: (Boolean, String?) -> Unit) {
        val trimmedName = name.trim()
        val current = _uiState.value
        val trimmedInstruction = current.instructionText.trim()
        if (trimmedName.isEmpty() || trimmedInstruction.length < 5) {
            onResult(false, null)
            return
        }
        viewModelScope.launch {
            val result = studioRepository.savePreset(
                name = trimmedName,
                instruction = trimmedInstruction,
                targetPlatform = current.targetPlatform,
                clipDurationSeconds = current.targetDurationSeconds,
            )
            if (result.isSuccess) {
                onResult(true, null)
            } else {
                onResult(false, result.exceptionOrNull()?.localizedMessage)
            }
        }
    }

    fun deletePreset(presetId: String, onDeleted: () -> Unit) {
        viewModelScope.launch {
            val result = studioRepository.deletePreset(presetId)
            if (result.isSuccess) {
                onDeleted()
            }
        }
    }

    fun analyzeSelectedVideo(languageTag: String) {
        val state = _uiState.value
        val source = state.selectedSource ?: return
        val instruction = state.instructionText.trim()
        if (instruction.length < 5 || state.isAnalyzing) return

        viewModelScope.launch {
            _uiState.update { it.copy(isAnalyzing = true, errorMessage = null) }
            try {
                val moments = aiService.analyzeVideoForViralClips(
                    videoUri = source.uri,
                    videoTitle = source.title,
                    instruction = instruction,
                    targetPlatform = state.targetPlatform,
                    targetDurationSeconds = state.targetDurationSeconds,
                    languageTag = languageTag,
                )

                val localClips = moments.map { m ->
                    SavedViralClip(
                        videoTitle = source.title,
                        clipTitle = m.clipTitle,
                        instructionUsed = instruction,
                        startSeconds = m.startSeconds,
                        endSeconds = m.endSeconds,
                        viralScore = m.viralScore,
                        category = m.category,
                        reason = m.reason,
                        hookCaption = m.hookCaption,
                        hashtags = m.hashtags,
                        recommendedPlatform = m.recommendedPlatform,
                        exported = false,
                    )
                }

                val saveResult = studioRepository.saveViralClips(localClips)
                if (saveResult.isFailure) {
                    _uiState.update {
                        it.copy(
                            isAnalyzing = false,
                            errorMessage = saveResult.exceptionOrNull()?.localizedMessage,
                        )
                    }
                } else {
                    _uiState.update { it.copy(isAnalyzing = false, errorMessage = null) }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isAnalyzing = false,
                        errorMessage = e.localizedMessage ?: e.javaClass.simpleName,
                    )
                }
            }
        }
    }

    fun exportViralClip(
        clip: SavedViralClip,
        onExported: (Uri?) -> Unit,
        onError: (String) -> Unit,
    ) {
        val source = _uiState.value.selectedSource
        if (source == null) {
            onError("NO_SOURCE")
            return
        }
        if (_uiState.value.exportingClipId != null) return

        viewModelScope.launch {
            _uiState.update { it.copy(exportingClipId = clip.id) }
            try {
                val (entity, shareUri) = clipTrimmer.trimAndSaveClip(
                    sourceUri = source.uri,
                    clipTitle = clip.clipTitle,
                    startSeconds = clip.startSeconds,
                    endSeconds = clip.endSeconds,
                    recommendedPlatform = clip.recommendedPlatform,
                )
                vidoraRepository.insertExportedClip(entity)
                if (clip.id.isNotBlank()) {
                    studioRepository.markClipExported(clip.id)
                }
                if (shareUri != null) {
                    _uiState.update { current ->
                        current.copy(
                            exportingClipId = null,
                            exportedUrisByClipId = current.exportedUrisByClipId + (clip.id to shareUri),
                        )
                    }
                } else {
                    _uiState.update { it.copy(exportingClipId = null) }
                }
                onExported(shareUri)
            } catch (e: Exception) {
                _uiState.update { it.copy(exportingClipId = null) }
                onError(e.localizedMessage ?: e.javaClass.simpleName)
            }
        }
    }

    fun deleteViralClip(clipId: String, onDeleted: () -> Unit) {
        viewModelScope.launch {
            val res = studioRepository.deleteViralClip(clipId)
            if (res.isSuccess) {
                onDeleted()
            }
        }
    }

    fun updateSocialPermissions(
        allowTikTok: Boolean,
        allowInstagram: Boolean,
        allowFacebook: Boolean,
        autoCopyCaption: Boolean,
    ) {
        viewModelScope.launch {
            studioRepository.updateSocialPermissions(
                allowTikTokShare = allowTikTok,
                allowInstagramShare = allowInstagram,
                allowFacebookShare = allowFacebook,
                autoCopyCaption = autoCopyCaption,
            )
        }
    }

    companion object {
        fun factory(
            vidoraRepository: VidoraRepository,
            studioRepository: LocalStudioRepository,
            aiService: ViralClipAiService,
            clipTrimmer: VideoClipTrimmer,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return ClipStudioViewModel(
                    vidoraRepository = vidoraRepository,
                    studioRepository = studioRepository,
                    aiService = aiService,
                    clipTrimmer = clipTrimmer,
                ) as T
            }
        }
    }
}
