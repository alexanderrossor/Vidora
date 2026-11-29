package com.example.data.storage

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.example.data.local.VideoDownloadEntity
import com.example.data.remote.UrlSecurityValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class SavedMediaResult(
    val contentUri: String?,
    val localFilePath: String?,
    val storagePath: String,
    val finalSizeBytes: Long,
    val durationMs: Long,
    val thumbnailPath: String?,
)

data class RenameMediaResult(
    val success: Boolean,
    val newUri: String? = null,
    val newFilePath: String? = null,
    val newStoragePath: String? = null,
)

/**
 * Play-Policy-compliant storage manager using MediaStore on Android 10+ (zero broad storage permissions)
 * and app-scoped external Movies directory on Android 7–9.
 */
class MediaStoreVideoSaver(private val context: Context) {

    fun getTempPartFile(downloadId: Long): File {
        val dir = File(context.filesDir, "downloads_temp").apply { mkdirs() }
        return File(dir, "vidora_part_$downloadId.part")
    }

    suspend fun saveCompletedVideo(
        tempFile: File,
        title: String,
        resolution: String,
        mimeType: String,
        downloadId: Long,
    ): SavedMediaResult = withContext(Dispatchers.IO) {
        val safeTitle = UrlSecurityValidator.sanitizeFileName(title)
        val extension = extensionForMime(mimeType)
        val displayName = "${safeTitle}_${resolution}.$extension"

        val metadata = extractLocalMetadata(tempFile, downloadId)
        val finalSize = tempFile.length()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Vidora")
                put(MediaStore.Video.Media.IS_PENDING, 1)
                if (metadata.durationMs > 0L) {
                    put(MediaStore.Video.Media.DURATION, metadata.durationMs)
                }
            }

            val insertedUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            if (insertedUri != null) {
                try {
                    resolver.openOutputStream(insertedUri)?.use { output ->
                        FileInputStream(tempFile).use { input ->
                            input.copyTo(output, bufferSize = 64 * 1024)
                        }
                    } ?: error("Unable to open MediaStore output stream")

                    val completeValues = ContentValues().apply {
                        put(MediaStore.Video.Media.IS_PENDING, 0)
                    }
                    resolver.update(insertedUri, completeValues, null, null)
                    tempFile.delete()

                    return@withContext SavedMediaResult(
                        contentUri = insertedUri.toString(),
                        localFilePath = null,
                        storagePath = "${Environment.DIRECTORY_MOVIES}/Vidora/$displayName",
                        finalSizeBytes = finalSize,
                        durationMs = metadata.durationMs,
                        thumbnailPath = metadata.thumbnailPath,
                    )
                } catch (e: Exception) {
                    runCatching { resolver.delete(insertedUri, null, null) }
                    throw e
                }
            }
        }

        // Scoped app external Movies directory fallback (API 24-28 or if MediaStore insert fails)
        val moviesBase = context.getExternalFilesDir(Environment.DIRECTORY_MOVIES)
            ?: File(context.filesDir, "videos")
        val targetDir = File(moviesBase, "Vidora").apply { mkdirs() }
        val uniqueFile = resolveUniqueFile(targetDir, "${safeTitle}_${resolution}", extension)

        FileInputStream(tempFile).use { input ->
            FileOutputStream(uniqueFile).use { output ->
                input.copyTo(output, bufferSize = 64 * 1024)
            }
        }
        tempFile.delete()

        SavedMediaResult(
            contentUri = null,
            localFilePath = uniqueFile.absolutePath,
            storagePath = uniqueFile.absolutePath,
            finalSizeBytes = finalSize,
            durationMs = metadata.durationMs,
            thumbnailPath = metadata.thumbnailPath,
        )
    }

    suspend fun renameVideo(entity: VideoDownloadEntity, newTitle: String): RenameMediaResult =
        withContext(Dispatchers.IO) {
            val safeTitle = UrlSecurityValidator.sanitizeFileName(newTitle)
            val ext = extensionForMime(entity.mimeType)
            val newDisplayName = "${safeTitle}_${entity.resolution}.$ext"

            entity.localUri?.let { uriStr ->
                val uri = Uri.parse(uriStr)
                val updated = runCatching {
                    val values = ContentValues().apply {
                        put(MediaStore.Video.Media.DISPLAY_NAME, newDisplayName)
                    }
                    context.contentResolver.update(uri, values, null, null) > 0
                }.getOrDefault(false)
                if (updated) {
                    return@withContext RenameMediaResult(
                        success = true,
                        newUri = uriStr,
                        newStoragePath = "${Environment.DIRECTORY_MOVIES}/Vidora/$newDisplayName",
                    )
                }
            }

            entity.localFilePath?.let { path ->
                val oldFile = File(path)
                if (oldFile.exists()) {
                    val parent = oldFile.parentFile ?: return@withContext RenameMediaResult(false)
                    val target = resolveUniqueFile(parent, "${safeTitle}_${entity.resolution}", ext)
                    if (oldFile.renameTo(target)) {
                        return@withContext RenameMediaResult(
                            success = true,
                            newFilePath = target.absolutePath,
                            newStoragePath = target.absolutePath,
                        )
                    }
                }
            }

            // Metadata-only fallback if physical rename was not applicable
            RenameMediaResult(success = true)
        }

    suspend fun deleteVideoFiles(entity: VideoDownloadEntity) = withContext(Dispatchers.IO) {
        entity.localUri?.let { uriStr ->
            runCatching { context.contentResolver.delete(Uri.parse(uriStr), null, null) }
        }
        entity.localFilePath?.let { path ->
            runCatching { File(path).delete() }
        }
        entity.tempFilePath?.let { path ->
            runCatching { File(path).delete() }
        }
        entity.thumbnailPath?.let { path ->
            runCatching { File(path).delete() }
        }
        runCatching { getTempPartFile(entity.id).delete() }
    }

    fun getPlayableUri(entity: VideoDownloadEntity): Uri? {
        entity.localUri?.let { uriStr ->
            val uri = Uri.parse(uriStr)
            val readable = runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
            }.getOrDefault(false)
            if (readable) return uri
        }
        entity.localFilePath?.let { path ->
            val file = File(path)
            if (file.exists()) return Uri.fromFile(file)
        }
        return null
    }

    fun getShareableUri(entity: VideoDownloadEntity): Uri? {
        entity.localUri?.let { uriStr ->
            val uri = Uri.parse(uriStr)
            val readable = runCatching {
                context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
            }.getOrDefault(false)
            if (readable) return uri
        }
        entity.localFilePath?.let { path ->
            val file = File(path)
            if (file.exists()) {
                return runCatching {
                    FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        file,
                    )
                }.getOrNull()
            }
        }
        return null
    }

    private data class LocalMetadata(
        val durationMs: Long = 0L,
        val thumbnailPath: String? = null,
    )

    private fun extractLocalMetadata(videoFile: File, downloadId: Long): LocalMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoFile.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val frame = retriever.getFrameAtTime(
                if (durationMs > 2000L) 1_500_000L else 0L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
            )
            val thumbPath = frame?.let { bitmap ->
                val dir = File(context.cacheDir, "thumbnails").apply { mkdirs() }
                val thumbFile = File(dir, "thumb_$downloadId.jpg")
                FileOutputStream(thumbFile).use { out ->
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 84, out)
                }
                bitmap.recycle()
                thumbFile.absolutePath
            }
            LocalMetadata(durationMs = durationMs, thumbnailPath = thumbPath)
        } catch (_: Exception) {
            LocalMetadata()
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun extensionForMime(mimeType: String): String {
        return when (mimeType.lowercase()) {
            "video/webm" -> "webm"
            "video/x-matroska" -> "mkv"
            "video/quicktime" -> "mov"
            "video/3gpp" -> "3gp"
            else -> "mp4"
        }
    }

    private fun resolveUniqueFile(dir: File, baseName: String, ext: String): File {
        var candidate = File(dir, "$baseName.$ext")
        var suffix = 1
        while (candidate.exists()) {
            candidate = File(dir, "${baseName}_$suffix.$ext")
            suffix++
        }
        return candidate
    }
}
