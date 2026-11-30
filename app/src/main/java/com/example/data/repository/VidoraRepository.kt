package com.example.data.repository

import android.content.Context
import android.net.Uri
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import com.example.data.local.DownloadStatus
import com.example.data.local.VideoDownloadDao
import com.example.data.local.VideoDownloadEntity
import com.example.data.preferences.AppLanguage
import com.example.data.preferences.ThemeMode
import com.example.data.preferences.UserPreferences
import com.example.data.preferences.UserPreferencesRepository
import com.example.data.remote.BackendHealthResult
import com.example.data.remote.LinkInspectionResult
import com.example.data.remote.VideoLinkInspector
import com.example.data.remote.VideoPreview
import com.example.data.remote.VideoQualityOption
import com.example.data.storage.MediaStoreVideoSaver
import com.example.data.worker.VideoDownloadWorker
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class VidoraRepository(
    context: Context,
    private val dao: VideoDownloadDao,
    private val preferencesRepository: UserPreferencesRepository,
    private val linkInspector: VideoLinkInspector,
    private val mediaSaver: MediaStoreVideoSaver,
) {
    private val appContext: Context = context.applicationContext
    private val workManager: WorkManager by lazy { WorkManager.getInstance(appContext) }

    val preferences: Flow<UserPreferences> = preferencesRepository.preferencesFlow
    val allDownloads: Flow<List<VideoDownloadEntity>> = dao.observeAllDownloads()
    val queueDownloads: Flow<List<VideoDownloadEntity>> = dao.observeQueueDownloads()
    val completedVideos: Flow<List<VideoDownloadEntity>> = dao.observeCompletedVideos()
    val completedResolutions: Flow<List<String>> = dao.observeDistinctCompletedResolutions()

    fun observeCompletedVideosByResolution(resolution: String): Flow<List<VideoDownloadEntity>> =
        dao.observeCompletedVideosByResolution(resolution)

    fun searchCompletedVideos(query: String): Flow<List<VideoDownloadEntity>> =
        dao.searchCompletedVideos(query)

    fun observeVideoById(id: Long): Flow<VideoDownloadEntity?> = dao.observeById(id)

    suspend fun inspectLink(rawUrl: String): LinkInspectionResult {
        val prefs = preferencesRepository.preferencesFlow.first()
        return linkInspector.inspectLink(
            rawUrl = rawUrl,
            backendBaseUrl = prefs.backendBaseUrl,
            backendAuthToken = prefs.backendAuthToken,
        )
    }

    suspend fun testBackendConnection(baseUrl: String, authToken: String): BackendHealthResult {
        return linkInspector.testBackendConnection(baseUrl, authToken)
    }

    suspend fun startDownload(preview: VideoPreview, quality: VideoQualityOption): Long {
        val entity = VideoDownloadEntity(
            title = preview.title,
            sourceUrl = preview.sourceUrl,
            downloadUrl = quality.downloadUrl,
            resolution = quality.tier.label,
            mimeType = quality.mimeType,
            totalBytes = quality.fileSizeBytes,
            downloadedBytes = 0L,
            speedBytesPerSec = 0L,
            durationMs = preview.durationMs,
            status = DownloadStatus.QUEUED,
            thumbnailPath = preview.localPreviewThumbPath,
            remoteThumbnailUrl = preview.remoteThumbnailUrl,
            sourceDomain = preview.sourceDomain,
            createdAt = System.currentTimeMillis(),
        )
        val id = dao.insert(entity)
        val tempFile = mediaSaver.getTempPartFile(id)
        dao.update(entity.copy(id = id, tempFilePath = tempFile.absolutePath))
        enqueueWorker(id)
        return id
    }

    suspend fun pauseDownload(downloadId: Long) {
        dao.updateStatus(downloadId, DownloadStatus.PAUSED, null)
        workManager.cancelUniqueWork(uniqueWorkName(downloadId))
    }

    suspend fun resumeDownload(downloadId: Long) {
        val entity = dao.getById(downloadId) ?: return
        if (entity.status == DownloadStatus.COMPLETED) return
        enqueueWorker(downloadId)
    }

    suspend fun retryDownload(downloadId: Long) {
        val entity = dao.getById(downloadId) ?: return
        if (entity.status == DownloadStatus.COMPLETED) return
        dao.updateStatus(downloadId, DownloadStatus.QUEUED, null)
        enqueueWorker(downloadId)
    }

    suspend fun cancelDownload(downloadId: Long) {
        val entity = dao.getById(downloadId) ?: return
        dao.updateStatus(downloadId, DownloadStatus.CANCELLED, null)
        workManager.cancelUniqueWork(uniqueWorkName(downloadId))
        entity.tempFilePath?.let { runCatching { File(it).delete() } }
        runCatching { mediaSaver.getTempPartFile(downloadId).delete() }
    }

    suspend fun removeQueueEntry(downloadId: Long) {
        val entity = dao.getById(downloadId) ?: return
        workManager.cancelUniqueWork(uniqueWorkName(downloadId))
        if (entity.status != DownloadStatus.COMPLETED) {
            entity.tempFilePath?.let { runCatching { File(it).delete() } }
            runCatching { mediaSaver.getTempPartFile(downloadId).delete() }
        }
        dao.deleteById(downloadId)
    }

    suspend fun renameVideo(downloadId: Long, newTitle: String): Boolean {
        val entity = dao.getById(downloadId) ?: return false
        val result = mediaSaver.renameVideo(entity, newTitle)
        if (result.success) {
            dao.updateTitleAndLocation(
                id = downloadId,
                newTitle = newTitle.trim(),
                newUri = result.newUri,
                newFilePath = result.newFilePath,
                newStoragePath = result.newStoragePath,
            )
        }
        return result.success
    }

    suspend fun deleteVideo(downloadId: Long) {
        val entity = dao.getById(downloadId) ?: return
        workManager.cancelUniqueWork(uniqueWorkName(downloadId))
        mediaSaver.deleteVideoFiles(entity)
        dao.deleteById(downloadId)
    }

    suspend fun insertExportedClip(entity: VideoDownloadEntity): Long {
        return dao.insert(entity)
    }

    suspend fun importLocalVideo(context: Context, uri: Uri): Long = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val tempFile = File(context.cacheDir, "imported_${System.currentTimeMillis()}.mp4")
        resolver.openInputStream(uri)?.use { input ->
            FileOutputStream(tempFile).use { output ->
                input.copyTo(output)
            }
        } ?: throw IllegalArgumentException("Could not open input stream from Uri")

        val title = "Imported Video"
        val saved = mediaSaver.saveCompletedVideo(
            tempFile = tempFile,
            title = title,
            resolution = "HD",
            mimeType = "video/mp4",
            downloadId = System.currentTimeMillis() % 100_000L,
        )

        val entity = VideoDownloadEntity(
            title = title,
            sourceUrl = uri.toString(),
            downloadUrl = "",
            resolution = "HD",
            mimeType = "video/mp4",
            totalBytes = saved.finalSizeBytes,
            downloadedBytes = saved.finalSizeBytes,
            durationMs = saved.durationMs,
            status = DownloadStatus.COMPLETED,
            localUri = saved.contentUri,
            localFilePath = saved.localFilePath,
            storagePath = saved.storagePath,
            thumbnailPath = saved.thumbnailPath,
            sourceDomain = "Local Import",
            createdAt = System.currentTimeMillis(),
            completedAt = System.currentTimeMillis(),
        )
        return@withContext dao.insert(entity)
    }

    fun getPlayableUri(entity: VideoDownloadEntity): Uri? = mediaSaver.getPlayableUri(entity)

    fun getShareableUri(entity: VideoDownloadEntity): Uri? = mediaSaver.getShareableUri(entity)

    suspend fun setThemeMode(mode: ThemeMode) = preferencesRepository.setThemeMode(mode)

    suspend fun setLanguage(language: AppLanguage) = preferencesRepository.setLanguage(language)

    suspend fun setWifiOnlyDownloads(enabled: Boolean) =
        preferencesRepository.setWifiOnlyDownloads(enabled)

    suspend fun setBackendConfig(baseUrl: String, authToken: String) =
        preferencesRepository.setBackendConfig(baseUrl, authToken)

    suspend fun clearBackendConfig() = preferencesRepository.clearBackendConfig()

    private suspend fun enqueueWorker(downloadId: Long) {
        val prefs = preferencesRepository.preferencesFlow.first()
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(
                if (prefs.wifiOnlyDownloads) NetworkType.UNMETERED else NetworkType.CONNECTED
            )
            .build()

        val inputData = Data.Builder()
            .putLong(VideoDownloadWorker.KEY_DOWNLOAD_ID, downloadId)
            .build()

        val request = OneTimeWorkRequestBuilder<VideoDownloadWorker>()
            .setConstraints(constraints)
            .setInputData(inputData)
            .addTag(WORK_TAG_DOWNLOAD)
            .build()

        dao.updateWorkRequest(
            id = downloadId,
            workRequestId = request.id.toString(),
            status = DownloadStatus.QUEUED,
        )

        workManager.enqueueUniqueWork(
            uniqueWorkName(downloadId),
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    private fun uniqueWorkName(downloadId: Long): String = "vidora_download_$downloadId"

    companion object {
        private const val WORK_TAG_DOWNLOAD = "vidora_video_download"
    }
}
