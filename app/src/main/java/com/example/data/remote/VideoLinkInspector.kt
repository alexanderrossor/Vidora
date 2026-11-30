package com.example.data.remote

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.net.URLDecoder
import kotlin.math.abs

enum class ResolutionTier(val label: String, val targetHeight: Int) {
    P360("360p", 360),
    P480("480p", 480),
    P720("720p", 720),
    P1080("1080p", 1080),
    P2K("2K", 1440),
    P4K("4K", 2160),
    AUDIO_MP3("MP3", 0),
    AUDIO_M4A("M4A", 0);

    companion object {
        fun fromHeight(height: Int): ResolutionTier {
            if (height <= 0) return P720
            return entries.filter { it.targetHeight > 0 }.minByOrNull { abs(it.targetHeight - height) } ?: P720
        }

        fun fromLabel(raw: String): ResolutionTier? {
            val normalized = raw.trim().lowercase()
            return entries.firstOrNull { normalized.contains(it.label.lowercase()) }
        }
    }
}

data class VideoQualityOption(
    val tier: ResolutionTier,
    val isAvailable: Boolean,
    val downloadUrl: String = "",
    val fileSizeBytes: Long = -1L,
    val mimeType: String = "video/mp4",
    val actualWidth: Int = 0,
    val actualHeight: Int = 0,
)

data class VideoPreview(
    val title: String,
    val sourceUrl: String,
    val sourceDomain: String,
    val durationMs: Long,
    val remoteThumbnailUrl: String?,
    val localPreviewThumbPath: String?,
    val resolvedViaBackend: Boolean,
    val licenseNote: String?,
    val qualityOptions: List<VideoQualityOption>,
) {
    val defaultSelectedOption: VideoQualityOption?
        get() = qualityOptions.lastOrNull { it.isAvailable }
}

sealed class LinkInspectionResult {
    data class Success(val preview: VideoPreview) : LinkInspectionResult()
    data object InvalidUrl : LinkInspectionResult()
    data object UnsafeUrl : LinkInspectionResult()
    data object NeedsBackendResolver : LinkInspectionResult()
    data class Failure(val reason: String) : LinkInspectionResult()
}

sealed class BackendHealthResult {
    data class Connected(val latencyMs: Long) : BackendHealthResult()
    data class Failed(val reason: String) : BackendHealthResult()
}

class VideoLinkInspector(
    private val context: Context,
    private val okHttpClient: OkHttpClient,
    private val backendApiClient: BackendApiClient,
) {

    suspend fun testBackendConnection(baseUrl: String, authToken: String): BackendHealthResult =
        withContext(Dispatchers.IO) {
            val validation = UrlSecurityValidator.validateBackendBaseUrl(baseUrl)
            if (validation !is UrlValidationResult.Valid) {
                return@withContext BackendHealthResult.Failed("Invalid HTTPS backend URL")
            }
            val startMs = System.currentTimeMillis()
            try {
                val service = backendApiClient.createService(validation.normalizedUrl, authToken)
                val response = service.healthCheck()
                val elapsed = System.currentTimeMillis() - startMs
                if (response.isSuccessful) {
                    BackendHealthResult.Connected(elapsed)
                } else {
                    BackendHealthResult.Failed("HTTP ${response.code()}")
                }
            } catch (e: Exception) {
                BackendHealthResult.Failed(e.localizedMessage ?: "Network error")
            }
        }

    suspend fun inspectLink(
        rawUrl: String,
        backendBaseUrl: String,
        backendAuthToken: String,
    ): LinkInspectionResult = withContext(Dispatchers.IO) {
        val validation = UrlSecurityValidator.validateMediaUrl(rawUrl)
        val validUrl = when (validation) {
            is UrlValidationResult.InvalidSyntax -> return@withContext LinkInspectionResult.InvalidUrl
            is UrlValidationResult.UnsafeTarget -> return@withContext LinkInspectionResult.UnsafeUrl
            is UrlValidationResult.Valid -> validation
        }

        val hasBackend = backendBaseUrl.isNotBlank() &&
            UrlSecurityValidator.validateBackendBaseUrl(backendBaseUrl) is UrlValidationResult.Valid

        // 1. If a backend server is configured, try resolving through it first unless URL is explicitly a direct video file
        if (hasBackend && !looksLikeDirectVideoPath(validUrl.normalizedUrl)) {
            val backendResult = resolveViaBackend(
                sourceUrl = validUrl.normalizedUrl,
                sourceDomain = validUrl.host,
                backendBaseUrl = backendBaseUrl,
                backendAuthToken = backendAuthToken,
            )
            if (backendResult is LinkInspectionResult.Success) {
                return@withContext backendResult
            }
            // If backend failed on an HTML page, return the backend failure directly
            return@withContext backendResult
        }

        // 2. Probe direct authorized media stream via HTTP HEAD (with Range GET fallback)
        val directResult = inspectDirectVideoUrl(validUrl.normalizedUrl, validUrl.host)
        if (directResult is LinkInspectionResult.NeedsBackendResolver && hasBackend) {
            // URL looked like media or unknown, turned out to be a portal page — try configured backend
            return@withContext resolveViaBackend(
                sourceUrl = validUrl.normalizedUrl,
                sourceDomain = validUrl.host,
                backendBaseUrl = backendBaseUrl,
                backendAuthToken = backendAuthToken,
            )
        }
        return@withContext directResult
    }

    private suspend fun resolveViaBackend(
        sourceUrl: String,
        sourceDomain: String,
        backendBaseUrl: String,
        backendAuthToken: String,
    ): LinkInspectionResult {
        val validatedBackend = UrlSecurityValidator.validateBackendBaseUrl(backendBaseUrl)
        if (validatedBackend !is UrlValidationResult.Valid) {
            return LinkInspectionResult.Failure("Invalid backend server URL")
        }
        return try {
            val api = backendApiClient.createService(validatedBackend.normalizedUrl, backendAuthToken)
            val response = api.resolveLink(ResolveLinkRequest(url = sourceUrl))
            if (!response.isSuccessful) {
                return LinkInspectionResult.Failure("Backend HTTP ${response.code()}")
            }
            val body = response.body()
                ?: return LinkInspectionResult.Failure("Empty backend response")

            val mappedByTier = mutableMapOf<ResolutionTier, VideoQualityOption>()
            for (format in body.formats) {
                val urlCheck = UrlSecurityValidator.validateMediaUrl(format.downloadUrl)
                if (urlCheck !is UrlValidationResult.Valid) continue
                val dlUrl = urlCheck.normalizedUrl
                if (dlUrl.contains("youtube.com/watch") || (dlUrl.contains("youtu.be/") && !dlUrl.contains("googlevideo.com"))) {
                    continue
                }
                val tier = ResolutionTier.fromLabel(format.quality)
                    ?: ResolutionTier.fromHeight(format.height)
                mappedByTier[tier] = VideoQualityOption(
                    tier = tier,
                    isAvailable = true,
                    downloadUrl = dlUrl,
                    fileSizeBytes = format.fileSizeBytes,
                    mimeType = format.mimeType.ifBlank { "video/mp4" },
                    actualWidth = format.width,
                    actualHeight = format.height,
                )
            }

            val allTiers = ResolutionTier.entries.map { tier ->
                mappedByTier[tier] ?: VideoQualityOption(tier = tier, isAvailable = false)
            }

            val sanitizedThumb = body.thumbnailUrl?.takeIf {
                UrlSecurityValidator.validateMediaUrl(it) is UrlValidationResult.Valid
            }

            LinkInspectionResult.Success(
                VideoPreview(
                    title = UrlSecurityValidator.sanitizeFileName(body.title),
                    sourceUrl = sourceUrl,
                    sourceDomain = body.sourceDomain?.ifBlank { sourceDomain } ?: sourceDomain,
                    durationMs = (body.durationSeconds.coerceAtLeast(0L)) * 1000L,
                    remoteThumbnailUrl = sanitizedThumb,
                    localPreviewThumbPath = null,
                    resolvedViaBackend = true,
                    licenseNote = body.licenseNote,
                    qualityOptions = allTiers,
                )
            )
        } catch (e: Exception) {
            LinkInspectionResult.Failure(e.localizedMessage ?: "Backend connection failed")
        }
    }

    private fun inspectDirectVideoUrl(normalizedUrl: String, host: String): LinkInspectionResult {
        try {
            val headRequest = Request.Builder()
                .url(normalizedUrl)
                .head()
                .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
                .header("Accept", "video/mp4,video/webm,video/*,*/*")
                .build()

            var contentType: String
            var contentLength: Long
            var contentDisposition: String?
            var finalUrl: String

            okHttpClient.newCall(headRequest).execute().use { response ->
                finalUrl = response.request.url.toString()
                if (response.code == 405 || response.code == 501 || response.code == 403) {
                    // Server doesn't allow HEAD or blocked HEAD; probe first byte using GET Range
                    val rangeReq = Request.Builder()
                        .url(normalizedUrl)
                        .get()
                        .header("Range", "bytes=0-0")
                        .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36")
                        .header("Accept", "video/mp4,video/webm,video/*,*/*")
                        .build()
                    okHttpClient.newCall(rangeReq).execute().use { rangeResp ->
                        if (!rangeResp.isSuccessful && rangeResp.code != 206) {
                            val errText = when (rangeResp.code) {
                                403 -> "403 Prohibido: El servidor de origen denegó el acceso (enlace protegido o expirado)."
                                404 -> "404 No encontrado: El archivo multimedia ya no existe."
                                else -> "Error HTTP ${rangeResp.code} del servidor de origen."
                            }
                            return LinkInspectionResult.Failure(errText)
                        }
                        finalUrl = rangeResp.request.url.toString()
                        contentType = rangeResp.header("Content-Type").orEmpty().lowercase()
                        contentDisposition = rangeResp.header("Content-Disposition")
                        contentLength = parseTotalLengthFromRange(rangeResp.header("Content-Range"))
                            ?: rangeResp.header("Content-Length")?.toLongOrNull()
                            ?: -1L
                    }
                } else {
                    if (!response.isSuccessful) {
                        val errText = when (response.code) {
                            403 -> "403 Prohibido: El servidor de origen denegó el acceso (enlace protegido o expirado)."
                            404 -> "404 No encontrado: El archivo multimedia ya no existe."
                            else -> "Error HTTP ${response.code} del servidor de origen."
                        }
                        return LinkInspectionResult.Failure(errText)
                    }
                    contentType = response.header("Content-Type").orEmpty().lowercase()
                    contentDisposition = response.header("Content-Disposition")
                    contentLength = response.header("Content-Length")?.toLongOrNull() ?: -1L
                }
            }

            // Re-validate post-redirect URL against SSRF targets
            val postRedirectValidation = UrlSecurityValidator.validateMediaUrl(finalUrl)
            if (postRedirectValidation !is UrlValidationResult.Valid) {
                return LinkInspectionResult.UnsafeUrl
            }

            val cleanMime = contentType.substringBefore(';').trim()
            val isVideoContent = cleanMime.startsWith("video/") ||
                (cleanMime == "application/octet-stream" && looksLikeDirectVideoPath(finalUrl)) ||
                (cleanMime.isBlank() && looksLikeDirectVideoPath(finalUrl))

            if (!isVideoContent) {
                return if (cleanMime.contains("text/html") || cleanMime.contains("application/xhtml")) {
                    LinkInspectionResult.NeedsBackendResolver
                } else {
                    LinkInspectionResult.NeedsBackendResolver
                }
            }

            // Probe actual video metadata (width, height, duration, frame) with MediaMetadataRetriever
            val metadata = probeRemoteVideoMetadata(finalUrl)
            val detectedTier = ResolutionTier.fromHeight(metadata.height)
            val resolvedTitle = extractTitleFromUrl(finalUrl, contentDisposition)

            val options = ResolutionTier.entries.map { tier ->
                if (tier == detectedTier) {
                    VideoQualityOption(
                        tier = tier,
                        isAvailable = true,
                        downloadUrl = finalUrl,
                        fileSizeBytes = contentLength,
                        mimeType = if (cleanMime.startsWith("video/")) cleanMime else "video/mp4",
                        actualWidth = metadata.width,
                        actualHeight = metadata.height,
                    )
                } else {
                    VideoQualityOption(tier = tier, isAvailable = false)
                }
            }

            val platformName = detectPlatformName(host, normalizedUrl)

            return LinkInspectionResult.Success(
                VideoPreview(
                    title = resolvedTitle,
                    sourceUrl = normalizedUrl,
                    sourceDomain = platformName,
                    durationMs = metadata.durationMs,
                    remoteThumbnailUrl = null,
                    localPreviewThumbPath = metadata.previewThumbPath,
                    resolvedViaBackend = false,
                    licenseNote = null,
                    qualityOptions = options,
                )
            )
        } catch (e: Exception) {
            return LinkInspectionResult.Failure(e.localizedMessage ?: "Network error")
        }
    }

    private data class RemoteMetadata(
        val width: Int = 0,
        val height: Int = 0,
        val durationMs: Long = 0L,
        val previewThumbPath: String? = null,
    )

    private fun probeRemoteVideoMetadata(url: String): RemoteMetadata {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(url, hashMapOf("User-Agent" to "VidoraAndroid/1.0"))
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                ?.toIntOrNull() ?: 0
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                ?.toIntOrNull() ?: 0
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L

            val frame = retriever.getFrameAtTime(
                if (durationMs > 2000L) 1_500_000L else 0L,
                MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
            )
            val thumbPath = frame?.let { bitmap ->
                saveTempPreviewThumbnail(bitmap)
            }
            RemoteMetadata(
                width = width,
                height = height,
                durationMs = durationMs,
                previewThumbPath = thumbPath,
            )
        } catch (_: Exception) {
            RemoteMetadata()
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun saveTempPreviewThumbnail(bitmap: Bitmap): String? {
        return runCatching {
            val dir = File(context.cacheDir, "preview_thumbs").apply { mkdirs() }
            val file = File(dir, "preview_${System.currentTimeMillis()}.jpg")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
            }
            bitmap.recycle()
            file.absolutePath
        }.getOrNull()
    }

    private fun looksLikeDirectVideoPath(url: String): Boolean {
        val path = Uri.parse(url).path.orEmpty().lowercase()
        return path.endsWith(".mp4") ||
            path.endsWith(".webm") ||
            path.endsWith(".mkv") ||
            path.endsWith(".m4v") ||
            path.endsWith(".mov") ||
            path.endsWith(".3gp")
    }

    private fun parseTotalLengthFromRange(contentRange: String?): Long? {
        if (contentRange.isNullOrBlank()) return null
        val slashIndex = contentRange.lastIndexOf('/')
        if (slashIndex == -1 || slashIndex == contentRange.lastIndex) return null
        return contentRange.substring(slashIndex + 1).trim().toLongOrNull()
    }

    private fun extractTitleFromUrl(url: String, contentDisposition: String?): String {
        val fromDisposition = contentDisposition?.let { header ->
            val match = Regex("filename\\*?=(?:UTF-8''|\"?)([^\";]+)", RegexOption.IGNORE_CASE)
                .find(header)
            match?.groupValues?.getOrNull(1)?.let { raw ->
                runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
            }
        }
        val rawName = fromDisposition ?: Uri.parse(url).lastPathSegment.orEmpty()
        val withoutExt = rawName
            .substringBeforeLast('.')
            .replace('_', ' ')
            .replace('-', ' ')
        return UrlSecurityValidator.sanitizeFileName(withoutExt, fallback = "Vidora Video")
    }

    private fun detectPlatformName(rawHost: String, rawUrl: String): String {
        val lower = "$rawHost $rawUrl".lowercase()
        return when {
            lower.contains("youtube.com") || lower.contains("youtu.be") -> "YouTube"
            lower.contains("facebook.com") || lower.contains("fb.watch") || lower.contains("fb.gg") -> "Facebook"
            lower.contains("instagram.com") -> "Instagram"
            lower.contains("tiktok.com") -> "TikTok"
            lower.contains("twitter.com") || lower.contains("x.com") -> "X (Twitter)"
            lower.contains("pinterest.com") || lower.contains("pin.it") -> "Pinterest"
            lower.contains("reddit.com") || lower.contains("redd.it") -> "Reddit"
            lower.contains("vimeo.com") -> "Vimeo"
            lower.contains("dailymotion.com") || lower.contains("dai.ly") -> "Dailymotion"
            lower.contains("twitch.tv") -> "Twitch"
            lower.contains("snapchat.com") -> "Snapchat"
            else -> rawHost
        }
    }
}
