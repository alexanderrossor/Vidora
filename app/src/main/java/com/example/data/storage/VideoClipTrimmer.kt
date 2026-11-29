package com.example.data.storage

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.util.Log
import com.example.data.local.DownloadStatus
import com.example.data.local.VideoDownloadEntity
import com.example.data.remote.UrlSecurityValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer

data class ExportedClipResult(
    val entity: VideoDownloadEntity,
    val shareableUri: Uri?,
)

/**
 * Lossless on-device MP4 video clip trimmer using Android MediaExtractor + MediaMuxer.
 * Saves exported viral clips into Movies/Vidora via MediaStoreVideoSaver so they can be
 * played offline and published directly to TikTok, Instagram, and Facebook.
 */
class VideoClipTrimmer(
    context: Context,
    private val mediaSaver: MediaStoreVideoSaver,
) {
    private val appContext: Context = context.applicationContext

    suspend fun trimAndSaveClip(
        sourceUri: Uri,
        clipTitle: String,
        startSeconds: Int,
        endSeconds: Int,
        recommendedPlatform: String,
    ): Pair<VideoDownloadEntity, Uri?> = withContext(Dispatchers.IO) {
        val tempDir = File(appContext.cacheDir, "clip_exports").apply { mkdirs() }
        val safeBase = UrlSecurityValidator.sanitizeFileName(clipTitle)
        val tempOutput = File(tempDir, "${safeBase}_${System.currentTimeMillis()}.mp4")

        val startUs = startSeconds.coerceAtLeast(0).toLong() * 1_000_000L
        val endUs = endSeconds.coerceAtLeast(startSeconds + 1).toLong() * 1_000_000L

        var rotationDegrees = 0
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(appContext, sourceUri)
            rotationDegrees = retriever.extractMetadata(
                MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION,
            )?.toIntOrNull() ?: 0
        } catch (_: Exception) {
            rotationDegrees = 0
        } finally {
            runCatching { retriever.release() }
        }

        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false

        try {
            extractor.setDataSource(appContext, sourceUri, null)
            muxer = MediaMuxer(tempOutput.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (rotationDegrees != 0) {
                muxer.setOrientationHint(rotationDegrees)
            }

            val trackIndexMap = mutableMapOf<Int, Int>()
            var maxBufferSize = 256 * 1024

            for (trackIndex in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(trackIndex)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("video/") || mime.startsWith("audio/")) {
                    extractor.selectTrack(trackIndex)
                    val dstIndex = muxer.addTrack(format)
                    trackIndexMap[trackIndex] = dstIndex
                    if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                        val size = format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
                        if (size > maxBufferSize) {
                            maxBufferSize = size
                        }
                    }
                }
            }

            if (trackIndexMap.isEmpty()) {
                throw IllegalStateException("No compatible video or audio tracks found")
            }

            muxer.start()
            muxerStarted = true

            extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val buffer = ByteBuffer.allocate(maxBufferSize)
            val bufferInfo = MediaCodec.BufferInfo()
            val trackStartUs = mutableMapOf<Int, Long>()
            var wroteSamples = 0

            while (true) {
                bufferInfo.offset = 0
                bufferInfo.size = extractor.readSampleData(buffer, 0)
                if (bufferInfo.size < 0) {
                    break
                }

                val sampleTimeUs = extractor.sampleTime
                if (sampleTimeUs > endUs) {
                    break
                }

                val sourceTrack = extractor.sampleTrackIndex
                val dstTrack = trackIndexMap[sourceTrack]
                if (dstTrack != null && sampleTimeUs >= 0L) {
                    val baseTimeUs = trackStartUs.getOrPut(sourceTrack) { sampleTimeUs }
                    val adjustedTimeUs = (sampleTimeUs - baseTimeUs).coerceAtLeast(0L)
                    bufferInfo.presentationTimeUs = adjustedTimeUs
                    bufferInfo.flags = mapSampleFlags(extractor.sampleFlags)
                    muxer.writeSampleData(dstTrack, buffer, bufferInfo)
                    wroteSamples++
                }

                if (!extractor.advance()) {
                    break
                }
            }

            if (wroteSamples == 0) {
                throw IllegalStateException("No video samples available in the selected time range")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed trimming clip from $sourceUri", e)
            runCatching { tempOutput.delete() }
            throw e
        } finally {
            runCatching {
                if (muxerStarted) {
                    muxer?.stop()
                }
            }
            runCatching { muxer?.release() }
            runCatching { extractor.release() }
        }

        val clipIdSeed = System.currentTimeMillis()
        val saved = mediaSaver.saveCompletedVideo(
            tempFile = tempOutput,
            title = clipTitle,
            resolution = "CLIP",
            mimeType = "video/mp4",
            downloadId = clipIdSeed,
        )

        val now = System.currentTimeMillis()
        val entity = VideoDownloadEntity(
            title = clipTitle.trim().take(120),
            sourceUrl = sourceUri.toString(),
            downloadUrl = sourceUri.toString(),
            resolution = "CLIP · ${recommendedPlatform.uppercase()}",
            mimeType = "video/mp4",
            totalBytes = saved.finalSizeBytes,
            downloadedBytes = saved.finalSizeBytes,
            speedBytesPerSec = 0L,
            durationMs = if (saved.durationMs > 0L) saved.durationMs else (endSeconds - startSeconds) * 1000L,
            status = DownloadStatus.COMPLETED,
            localUri = saved.contentUri,
            localFilePath = saved.localFilePath,
            storagePath = saved.storagePath,
            thumbnailPath = saved.thumbnailPath,
            sourceDomain = "Vidora AI Clip",
            createdAt = now,
            completedAt = now,
        )

        val shareUri = mediaSaver.getShareableUri(entity)
        entity to shareUri
    }

    private fun mapSampleFlags(extractorFlags: Int): Int {
        var codecFlags = 0
        if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
            codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_KEY_FRAME
        }
        if ((extractorFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
            codecFlags = codecFlags or MediaCodec.BUFFER_FLAG_PARTIAL_FRAME
        }
        return codecFlags
    }

    companion object {
        private const val TAG = "VideoClipTrimmer"
    }
}
