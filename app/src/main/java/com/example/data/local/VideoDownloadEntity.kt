package com.example.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "video_downloads",
    indices = [
        Index(value = ["status"]),
        Index(value = ["resolution"]),
        Index(value = ["completedAt"]),
    ],
)
data class VideoDownloadEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val sourceUrl: String,
    val downloadUrl: String,
    val resolution: String,
    val mimeType: String = "video/mp4",
    val totalBytes: Long = -1L,
    val downloadedBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val durationMs: Long = 0L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val localUri: String? = null,
    val localFilePath: String? = null,
    val storagePath: String = "",
    val tempFilePath: String? = null,
    val thumbnailPath: String? = null,
    val remoteThumbnailUrl: String? = null,
    val sourceDomain: String = "",
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val completedAt: Long? = null,
    val workRequestId: String? = null,
) {
    val downloadDateMillis: Long
        get() = completedAt ?: createdAt

    val resolvedFilePath: String
        get() = storagePath.ifBlank { localFilePath ?: localUri.orEmpty() }

    val progressFraction: Float
        get() = when {
            status == DownloadStatus.COMPLETED -> 1f
            totalBytes > 0L -> (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            else -> 0f
        }

    val progressPercent: Int
        get() = (progressFraction * 100f).toInt().coerceIn(0, 100)
}
