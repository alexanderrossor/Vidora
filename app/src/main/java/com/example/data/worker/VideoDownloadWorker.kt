package com.example.data.worker

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import com.example.MainActivity
import com.example.R
import com.example.VidoraApplication
import com.example.data.local.DownloadStatus
import com.example.data.remote.UrlSecurityValidator
import com.example.data.remote.UrlValidationResult
import com.example.ui.components.MediaFormatters
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream

class VideoDownloadWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val downloadId = inputData.getLong(KEY_DOWNLOAD_ID, -1L)
        if (downloadId <= 0L) return@withContext Result.failure()

        val app = applicationContext as VidoraApplication
        val dao = app.container.database.videoDownloadDao()
        val okHttp = app.container.okHttpClient
        val mediaSaver = app.container.mediaSaver

        val entity = dao.getById(downloadId) ?: return@withContext Result.failure()

        // Re-validate download URL before opening any socket
        val urlValidation = UrlSecurityValidator.validateMediaUrl(entity.downloadUrl)
        if (urlValidation !is UrlValidationResult.Valid) {
            dao.updateStatus(downloadId, DownloadStatus.FAILED, "Blocked unsafe download URL")
            return@withContext Result.failure()
        }
        val normalizedDlUrl = urlValidation.normalizedUrl
        if (normalizedDlUrl.contains("youtube.com/watch") || (normalizedDlUrl.contains("youtu.be/") && !normalizedDlUrl.contains("googlevideo.com"))) {
            dao.updateStatus(downloadId, DownloadStatus.FAILED, "No se puede descargar directamente una página web de YouTube. Enlace de video no disponible.")
            return@withContext Result.failure()
        }

        val notificationId = NOTIFICATION_BASE_ID + (downloadId % 10_000L).toInt()
        val tempFile = mediaSaver.getTempPartFile(downloadId)

        try {
            trySetForegroundSafe(
                createForegroundInfo(
                    notificationId = notificationId,
                    title = entity.title,
                    progressPercent = entity.progressPercent,
                    speedText = "",
                    indeterminate = entity.totalBytes <= 0L,
                )
            )

            val existingBytes = if (tempFile.exists()) tempFile.length() else 0L
            val requestBuilder = Request.Builder()
                .url(urlValidation.normalizedUrl)
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
                .header("Accept", "video/mp4,video/webm,video/*,*/*")

            if (existingBytes > 0L) {
                requestBuilder.header("Range", "bytes=$existingBytes-")
            }

            dao.updateProgress(
                id = downloadId,
                downloadedBytes = existingBytes,
                totalBytes = entity.totalBytes,
                speedBytesPerSec = 0L,
                status = DownloadStatus.DOWNLOADING,
            )

            okHttp.newCall(requestBuilder.build()).execute().use { response ->
                // Verify final redirected URL is safe
                val finalUrlCheck = UrlSecurityValidator.validateMediaUrl(response.request.url.toString())
                if (finalUrlCheck !is UrlValidationResult.Valid) {
                    dao.updateStatus(downloadId, DownloadStatus.FAILED, "Destino de redirección no seguro bloqueado")
                    return@withContext Result.failure()
                }

                val contentType = response.header("Content-Type").orEmpty().lowercase()
                if (contentType.contains("text/html") || contentType.contains("application/json") || contentType.contains("application/xhtml")) {
                    tempFile.delete()
                    dao.updateStatus(downloadId, DownloadStatus.FAILED, "El servidor devolvió una página web o JSON en lugar de un archivo multimedia.")
                    return@withContext Result.failure()
                }

                if (!response.isSuccessful && response.code != 206) {
                    if (response.code == 416 && existingBytes > 0L) {
                        // Range not satisfiable; clear part and retry fresh on next attempt
                        tempFile.delete()
                    }
                    val errDetail = when (response.code) {
                        403 -> "403 Prohibido: El servidor de origen denegó el acceso (enlace protegido o expirado)."
                        404 -> "404 No encontrado: El archivo multimedia ya no existe."
                        410 -> "410 No disponible: El recurso multimedia fue eliminado."
                        else -> "Error HTTP ${response.code} del servidor de origen."
                    }
                    dao.updateStatus(downloadId, DownloadStatus.FAILED, errDetail)
                    return@withContext Result.failure()
                }

                val isResuming = response.code == 206 && existingBytes > 0L
                val body = response.body
                    ?: run {
                        dao.updateStatus(downloadId, DownloadStatus.FAILED, "Empty response body")
                        return@withContext Result.failure()
                    }

                val contentLength = body.contentLength()
                val totalBytes = when {
                    isResuming && contentLength > 0L -> existingBytes + contentLength
                    contentLength > 0L -> contentLength
                    entity.totalBytes > 0L -> entity.totalBytes
                    else -> -1L
                }

                var downloadedBytes = if (isResuming) existingBytes else 0L
                if (!isResuming && tempFile.exists()) {
                    tempFile.delete()
                }

                val buffer = ByteArray(32 * 1024)
                var lastUpdateAt = System.currentTimeMillis()
                var bytesSinceLastUpdate = 0L
                var lastNotificationAt = 0L

                FileOutputStream(tempFile, isResuming).use { fileOut ->
                    body.byteStream().use { inputStream ->
                        while (true) {
                            if (isStopped) {
                                handleStopCondition(dao, downloadId, tempFile)
                                return@withContext Result.success()
                            }

                            val read = inputStream.read(buffer)
                            if (read == -1) break

                            fileOut.write(buffer, 0, read)
                            downloadedBytes += read
                            bytesSinceLastUpdate += read

                            val now = System.currentTimeMillis()
                            val elapsedMs = now - lastUpdateAt
                            if (elapsedMs >= 350L) {
                                val speedBytesPerSec = (bytesSinceLastUpdate * 1000L) / elapsedMs.coerceAtLeast(1L)
                                dao.updateProgress(
                                    id = downloadId,
                                    downloadedBytes = downloadedBytes,
                                    totalBytes = totalBytes,
                                    speedBytesPerSec = speedBytesPerSec,
                                    status = DownloadStatus.DOWNLOADING,
                                )
                                lastUpdateAt = now
                                bytesSinceLastUpdate = 0L

                                if (now - lastNotificationAt >= 900L) {
                                    val percent = if (totalBytes > 0L) {
                                        ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                    } else {
                                        0
                                    }
                                    trySetForegroundSafe(
                                        createForegroundInfo(
                                            notificationId = notificationId,
                                            title = entity.title,
                                            progressPercent = percent,
                                            speedText = MediaFormatters.formatSpeed(speedBytesPerSec),
                                            indeterminate = totalBytes <= 0L,
                                        )
                                    )
                                    lastNotificationAt = now
                                }
                            }
                        }
                    }
                    fileOut.flush()
                }
            }

            if (isStopped) {
                handleStopCondition(dao, downloadId, tempFile)
                return@withContext Result.success()
            }

            // Verify file integrity, tracks, and non-empty status before completion
            val validationError = validateDownloadedFile(tempFile, entity.totalBytes)
            if (validationError != null) {
                Log.e("VideoDownloadWorker", "Validation failed for download ID $downloadId: $validationError")
                runCatching { tempFile.delete() }
                dao.updateStatus(downloadId, DownloadStatus.FAILED, validationError)
                postCompletionNotification(notificationId + 50_000, entity.title, success = false)
                return@withContext Result.failure()
            }

            val saved = mediaSaver.saveCompletedVideo(
                tempFile = tempFile,
                title = entity.title,
                resolution = entity.resolution,
                mimeType = entity.mimeType,
                downloadId = downloadId,
            )

            dao.markCompleted(
                id = downloadId,
                finalSizeBytes = saved.finalSizeBytes,
                durationMs = saved.durationMs,
                localUri = saved.contentUri,
                localFilePath = saved.localFilePath,
                storagePath = saved.storagePath,
                thumbnailPath = saved.thumbnailPath,
                completedAt = System.currentTimeMillis(),
            )

            postCompletionNotification(notificationId + 50_000, entity.title, success = true)
            Result.success()
        } catch (ce: CancellationException) {
            handleStopCondition(dao, downloadId, tempFile)
            throw ce
        } catch (e: Exception) {
            val latest = dao.getById(downloadId)
            if (latest?.status == DownloadStatus.PAUSED || latest?.status == DownloadStatus.CANCELLED) {
                if (latest.status == DownloadStatus.CANCELLED) {
                    runCatching { tempFile.delete() }
                }
                return@withContext Result.success()
            }
            dao.updateStatus(
                id = downloadId,
                status = DownloadStatus.FAILED,
                errorMessage = e.localizedMessage ?: "Download interrupted",
            )
            postCompletionNotification(notificationId + 50_000, entity.title, success = false)
            Result.failure()
        }
    }

    private suspend fun handleStopCondition(
        dao: com.example.data.local.VideoDownloadDao,
        downloadId: Long,
        tempFile: java.io.File,
    ) {
        val current = dao.getById(downloadId)
        when (current?.status) {
            DownloadStatus.CANCELLED -> {
                runCatching { tempFile.delete() }
            }
            DownloadStatus.PAUSED -> {
                // Keep partial file on disk for HTTP Range resume
                dao.updateStatus(downloadId, DownloadStatus.PAUSED, null)
            }
            else -> {
                dao.updateStatus(downloadId, DownloadStatus.PAUSED, null)
            }
        }
    }

    private suspend fun trySetForegroundSafe(foregroundInfo: ForegroundInfo) {
        runCatching { setForeground(foregroundInfo) }
    }

    private fun createForegroundInfo(
        notificationId: Int,
        title: String,
        progressPercent: Int,
        speedText: String,
        indeterminate: Boolean,
    ): ForegroundInfo {
        val launchIntent = Intent(applicationContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            applicationContext,
            notificationId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val contentText = if (speedText.isNotBlank()) {
            applicationContext.getString(R.string.notification_downloading_text, progressPercent, speedText)
        } else {
            "$progressPercent%"
        }

        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(applicationContext.getString(R.string.notification_downloading_title, title))
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, progressPercent, indeterminate)
            .setContentIntent(pendingIntent)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(
                notificationId,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    private fun postCompletionNotification(notificationId: Int, title: String, success: Boolean) {
        runCatching {
            val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val launchIntent = Intent(applicationContext, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                applicationContext,
                notificationId,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                .setSmallIcon(
                    if (success) android.R.drawable.stat_sys_download_done
                    else android.R.drawable.stat_notify_error
                )
                .setContentTitle(
                    applicationContext.getString(
                        if (success) R.string.notification_completed_title else R.string.notification_failed_title
                    )
                )
                .setContentText(title)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()
            manager.notify(notificationId, notification)
        }
    }

    private fun validateDownloadedFile(file: File, expectedSize: Long): String? {
        if (!file.exists()) {
            Log.e("VideoDownloadWorker", "Validation error: File does not exist at ${file.absolutePath}")
            return "El archivo descargado no existe en disco."
        }
        val actualSize = file.length()
        Log.d("VideoDownloadWorker", "Validating downloaded file: path=${file.absolutePath}, size=$actualSize bytes, expectedSize=$expectedSize")

        if (actualSize <= 0L) {
            Log.e("VideoDownloadWorker", "Validation error: File is empty (0 bytes)")
            return "El archivo descargado está vacío (0 bytes)."
        }

        if (expectedSize > 0L && actualSize < expectedSize) {
            Log.w("VideoDownloadWorker", "Validation warning: Downloaded size ($actualSize) is less than expected size ($expectedSize)")
        }

        // Inspect header bytes to catch HTML or JSON error responses
        try {
            file.inputStream().use { input ->
                val headerBuffer = ByteArray(64)
                val readCount = input.read(headerBuffer)
                if (readCount > 0) {
                    val headerStr = String(headerBuffer, 0, readCount, Charsets.UTF_8).trim()
                    if (headerStr.startsWith("<html", ignoreCase = true) ||
                        headerStr.startsWith("<!DOCTYPE", ignoreCase = true) ||
                        headerStr.startsWith("{") ||
                        (headerStr.contains("error", ignoreCase = true) && headerStr.contains("code", ignoreCase = true))) {
                        Log.e("VideoDownloadWorker", "Validation error: Server returned HTML/JSON error page: $headerStr")
                        return "El servidor devolvió un error o página HTML en lugar de contenido multimedia."
                    }
                }
            }
        } catch (e: Exception) {
            Log.w("VideoDownloadWorker", "Could not inspect file header: ${e.message}")
        }

        // Validate using MediaExtractor to ensure valid container structure (ftyp, moov, mdat) and tracks
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            val trackCount = extractor.trackCount
            if (trackCount <= 0) {
                Log.e("VideoDownloadWorker", "Validation error: MediaExtractor found 0 tracks")
                return "El archivo descargado no contiene pistas multimedia válidas."
            }

            var hasVideo = false
            var hasAudio = false
            val trackDetails = StringBuilder()

            for (i in 0 until trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: "unknown"
                trackDetails.append("[Track $i: MIME=$mime] ")
                if (mime.startsWith("video/")) {
                    hasVideo = true
                    val w = format.getInteger(MediaFormat.KEY_WIDTH, 0)
                    val h = format.getInteger(MediaFormat.KEY_HEIGHT, 0)
                    Log.d("VideoDownloadWorker", "Valid video track: MIME=$mime, resolution=${w}x${h}")
                }
                if (mime.startsWith("audio/")) {
                    hasAudio = true
                    val sr = format.getInteger(MediaFormat.KEY_SAMPLE_RATE, 0)
                    Log.d("VideoDownloadWorker", "Valid audio track: MIME=$mime, sampleRate=$sr")
                }
            }

            Log.i("VideoDownloadWorker", "Media file successfully validated. Tracks: $trackDetails")
            if (!hasVideo && !hasAudio) {
                "El archivo descargado no contiene pistas de audio o video reconocidas."
            } else {
                null
            }
        } catch (e: Exception) {
            Log.e("VideoDownloadWorker", "MediaExtractor validation failed: ${e.message}", e)
            "El archivo descargado está corrupto, incompleto o no tiene una estructura MP4/WebM válida (${e.localizedMessage ?: "error de análisis"})."
        } finally {
            runCatching { extractor.release() }
        }
    }

    companion object {
        const val KEY_DOWNLOAD_ID = "key_download_id"
        const val CHANNEL_ID = "vidora_downloads_channel"
        private const val NOTIFICATION_BASE_ID = 4100

        fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    context.getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW,
                ).apply {
                    description = context.getString(R.string.notification_channel_desc)
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }
}
