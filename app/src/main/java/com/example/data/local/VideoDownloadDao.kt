package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface VideoDownloadDao {

    @Query("SELECT * FROM video_downloads ORDER BY createdAt DESC")
    fun observeAllDownloads(): Flow<List<VideoDownloadEntity>>

    @Query("SELECT * FROM video_downloads WHERE status != 'COMPLETED' ORDER BY createdAt DESC")
    fun observeQueueDownloads(): Flow<List<VideoDownloadEntity>>

    @Query("SELECT * FROM video_downloads WHERE status = 'COMPLETED' ORDER BY COALESCE(completedAt, createdAt) DESC")
    fun observeCompletedVideos(): Flow<List<VideoDownloadEntity>>

    @Query(
        """
        SELECT * FROM video_downloads
        WHERE status = 'COMPLETED' AND resolution = :resolution
        ORDER BY COALESCE(completedAt, createdAt) DESC
        """
    )
    fun observeCompletedVideosByResolution(resolution: String): Flow<List<VideoDownloadEntity>>

    @Query(
        """
        SELECT * FROM video_downloads
        WHERE status = 'COMPLETED'
          AND (
            title LIKE '%' || :query || '%'
            OR resolution LIKE '%' || :query || '%'
            OR storagePath LIKE '%' || :query || '%'
            OR sourceDomain LIKE '%' || :query || '%'
          )
        ORDER BY COALESCE(completedAt, createdAt) DESC
        """
    )
    fun searchCompletedVideos(query: String): Flow<List<VideoDownloadEntity>>

    @Query(
        """
        SELECT DISTINCT resolution FROM video_downloads
        WHERE status = 'COMPLETED' AND resolution != ''
        ORDER BY resolution DESC
        """
    )
    fun observeDistinctCompletedResolutions(): Flow<List<String>>

    @Query("SELECT COUNT(*) FROM video_downloads WHERE status = 'COMPLETED'")
    fun observeCompletedCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(CASE WHEN totalBytes > 0 THEN totalBytes ELSE 0 END), 0) FROM video_downloads WHERE status = 'COMPLETED'")
    fun observeCompletedStorageBytes(): Flow<Long>

    @Query("SELECT * FROM video_downloads WHERE id = :id LIMIT 1")
    fun observeById(id: Long): Flow<VideoDownloadEntity?>

    @Query("SELECT * FROM video_downloads WHERE id = :id LIMIT 1")
    suspend fun getById(id: Long): VideoDownloadEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(entity: VideoDownloadEntity): Long

    @Update
    suspend fun update(entity: VideoDownloadEntity)

    @Query(
        """
        UPDATE video_downloads
        SET downloadedBytes = :downloadedBytes,
            totalBytes = :totalBytes,
            speedBytesPerSec = :speedBytesPerSec,
            status = :status
        WHERE id = :id
        """
    )
    suspend fun updateProgress(
        id: Long,
        downloadedBytes: Long,
        totalBytes: Long,
        speedBytesPerSec: Long,
        status: DownloadStatus,
    )

    @Query(
        """
        UPDATE video_downloads
        SET status = :status,
            speedBytesPerSec = 0,
            errorMessage = :errorMessage
        WHERE id = :id
        """
    )
    suspend fun updateStatus(
        id: Long,
        status: DownloadStatus,
        errorMessage: String? = null,
    )

    @Query(
        """
        UPDATE video_downloads
        SET workRequestId = :workRequestId,
            status = :status,
            errorMessage = NULL
        WHERE id = :id
        """
    )
    suspend fun updateWorkRequest(
        id: Long,
        workRequestId: String?,
        status: DownloadStatus,
    )

    @Query(
        """
        UPDATE video_downloads
        SET status = 'COMPLETED',
            downloadedBytes = :finalSizeBytes,
            totalBytes = :finalSizeBytes,
            speedBytesPerSec = 0,
            durationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE durationMs END,
            localUri = :localUri,
            localFilePath = :localFilePath,
            storagePath = :storagePath,
            tempFilePath = NULL,
            thumbnailPath = :thumbnailPath,
            errorMessage = NULL,
            completedAt = :completedAt
        WHERE id = :id
        """
    )
    suspend fun markCompleted(
        id: Long,
        finalSizeBytes: Long,
        durationMs: Long,
        localUri: String?,
        localFilePath: String?,
        storagePath: String,
        thumbnailPath: String?,
        completedAt: Long,
    )

    @Query(
        """
        UPDATE video_downloads
        SET title = :newTitle,
            localUri = COALESCE(:newUri, localUri),
            localFilePath = COALESCE(:newFilePath, localFilePath),
            storagePath = COALESCE(:newStoragePath, storagePath)
        WHERE id = :id
        """
    )
    suspend fun updateTitleAndLocation(
        id: Long,
        newTitle: String,
        newUri: String?,
        newFilePath: String?,
        newStoragePath: String?,
    )

    @Query("DELETE FROM video_downloads WHERE id = :id")
    suspend fun deleteById(id: Long)
}
