package com.example.data.social

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Uploads local device videos directly to the user's selected OAuth-connected
 * Facebook Page, Instagram Business/Creator account (Reels), or TikTok account.
 */
class SocialDirectUploader(
    context: Context,
    baseOkHttpClient: OkHttpClient,
) {
    private val appContext = context.applicationContext
    private val uploadClient: OkHttpClient = baseOkHttpClient.newBuilder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.MINUTES)
        .readTimeout(2, TimeUnit.MINUTES)
        .build()

    suspend fun uploadToAccount(
        account: ConnectedSocialAccount,
        videoUri: Uri,
        videoTitle: String,
        captionText: String,
        mimeType: String,
        onProgress: (Int) -> Unit,
    ): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val fileSize = queryVideoSizeBytes(videoUri)
            if (fileSize <= 0L) {
                throw IOException("Unable to read local video file size")
            }
            val safeMime = mimeType.ifBlank { "video/mp4" }
            val safeCaption = captionText.trim().ifBlank { videoTitle.trim() }.take(2200)
            val safeTitle = videoTitle.trim().ifBlank { "Vidora Video" }.take(120)

            onProgress(5)
            when (account.platform) {
                SocialAccountPlatform.FACEBOOK -> uploadToFacebookPage(
                    account = account,
                    videoUri = videoUri,
                    fileSize = fileSize,
                    mimeType = safeMime,
                    title = safeTitle,
                    description = safeCaption,
                    onProgress = onProgress,
                )
                SocialAccountPlatform.INSTAGRAM -> uploadToInstagramReels(
                    account = account,
                    videoUri = videoUri,
                    fileSize = fileSize,
                    mimeType = safeMime,
                    caption = safeCaption,
                    onProgress = onProgress,
                )
                SocialAccountPlatform.TIKTOK -> uploadToTikTok(
                    account = account,
                    videoUri = videoUri,
                    fileSize = fileSize,
                    mimeType = safeMime,
                    onProgress = onProgress,
                )
            }
        }
    }

    private fun uploadToFacebookPage(
        account: ConnectedSocialAccount,
        videoUri: Uri,
        fileSize: Long,
        mimeType: String,
        title: String,
        description: String,
        onProgress: (Int) -> Unit,
    ): String {
        val safePageId = sanitizeAccountId(account.accountId)
        val fileBody = StreamingUriRequestBody(
            context = appContext,
            uri = videoUri,
            contentType = mimeType.toMediaType(),
            contentLength = fileSize,
            onProgress = { pct -> onProgress(5 + (pct * 0.90f).toInt()) },
        )

        val multipart = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("title", title)
            .addFormDataPart("description", description)
            .addFormDataPart("source", "vidora_upload.mp4", fileBody)
            .build()

        val request = Request.Builder()
            .url("https://graph-video.facebook.com/$META_GRAPH_VERSION/$safePageId/videos")
            .header("Authorization", "Bearer ${account.accessToken}")
            .post(multipart)
            .build()

        val json = executeJson(request)
        onProgress(100)
        return json.optString("id").ifBlank { "published" }
    }

    private suspend fun uploadToInstagramReels(
        account: ConnectedSocialAccount,
        videoUri: Uri,
        fileSize: Long,
        mimeType: String,
        caption: String,
        onProgress: (Int) -> Unit,
    ): String {
        val safeIgUserId = sanitizeAccountId(account.accountId)

        // Step 1: Initialize Instagram Reels resumable upload container
        val initForm = FormBody.Builder()
            .add("media_type", "REELS")
            .add("upload_type", "resumable")
            .add("caption", caption)
            .build()
        val initRequest = Request.Builder()
            .url("https://graph.facebook.com/$META_GRAPH_VERSION/$safeIgUserId/media")
            .header("Authorization", "Bearer ${account.accessToken}")
            .post(initForm)
            .build()

        val initJson = executeJson(initRequest)
        val containerId = initJson.optString("id")
        val uploadUri = initJson.optString("uri")
        if (containerId.isBlank() || uploadUri.isBlank()) {
            throw IllegalStateException("Instagram upload container initialization failed")
        }
        validateAllowedUploadHost(uploadUri, allowedSuffixes = listOf(".facebook.com"))
        onProgress(15)

        // Step 2: Stream local video file to Meta rupload endpoint
        val streamBody = StreamingUriRequestBody(
            context = appContext,
            uri = videoUri,
            contentType = mimeType.toMediaType(),
            contentLength = fileSize,
            onProgress = { pct -> onProgress(15 + (pct * 0.70f).toInt()) },
        )
        val uploadRequest = Request.Builder()
            .url(uploadUri)
            .header("Authorization", "OAuth ${account.accessToken}")
            .header("offset", "0")
            .header("file_size", fileSize.toString())
            .post(streamBody)
            .build()

        executeJson(uploadRequest)
        onProgress(88)

        // Step 3: Poll container readiness briefly, then publish
        val safeContainerId = sanitizeAccountId(containerId)
        repeat(8) { attempt ->
            val statusReq = Request.Builder()
                .url("https://graph.facebook.com/$META_GRAPH_VERSION/$safeContainerId?fields=status_code")
                .header("Authorization", "Bearer ${account.accessToken}")
                .get()
                .build()
            val statusJson = runCatching { executeJson(statusReq) }.getOrNull()
            val statusCode = statusJson?.optString("status_code").orEmpty()
            if (statusCode.equals("FINISHED", ignoreCase = true)) {
                return@repeat
            }
            if (statusCode.equals("ERROR", ignoreCase = true)) {
                throw IllegalStateException("Instagram rejected the uploaded video container")
            }
            if (attempt < 7) delay(1_500L)
        }

        val publishForm = FormBody.Builder()
            .add("creation_id", safeContainerId)
            .build()
        val publishRequest = Request.Builder()
            .url("https://graph.facebook.com/$META_GRAPH_VERSION/$safeIgUserId/media_publish")
            .header("Authorization", "Bearer ${account.accessToken}")
            .post(publishForm)
            .build()

        val publishJson = executeJson(publishRequest)
        onProgress(100)
        return publishJson.optString("id").ifBlank { safeContainerId }
    }

    private fun uploadToTikTok(
        account: ConnectedSocialAccount,
        videoUri: Uri,
        fileSize: Long,
        mimeType: String,
        onProgress: (Int) -> Unit,
    ): String {
        // Step 1: Initialize TikTok Content Posting API v2 file upload (draft inbox)
        val initPayload = JSONObject().apply {
            put(
                "source_info",
                JSONObject().apply {
                    put("source", "FILE_UPLOAD")
                    put("video_size", fileSize)
                    put("chunk_size", fileSize)
                    put("total_chunk_count", 1)
                },
            )
        }

        val initRequest = Request.Builder()
            .url("https://open.tiktokapis.com/v2/post/publish/inbox/video/init/")
            .header("Authorization", "Bearer ${account.accessToken}")
            .post(initPayload.toString().toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val initJson = executeJson(initRequest)
        val errorObj = initJson.optJSONObject("error")
        val errorCode = errorObj?.optString("code").orEmpty()
        if (errorCode.isNotBlank() && !errorCode.equals("ok", ignoreCase = true)) {
            throw IllegalStateException(errorObj?.optString("message")?.ifBlank { errorCode } ?: errorCode)
        }

        val dataObj = initJson.optJSONObject("data")
        val publishId = dataObj?.optString("publish_id").orEmpty()
        val uploadUrl = dataObj?.optString("upload_url").orEmpty()
        if (publishId.isBlank() || uploadUrl.isBlank()) {
            throw IllegalStateException("TikTok upload initialization did not return an upload URL")
        }
        validateAllowedUploadHost(
            uploadUrl,
            allowedSuffixes = listOf(".tiktokapis.com", ".tiktokv.com", ".tiktokcdn.com"),
        )
        onProgress(15)

        // Step 2: Stream local video bytes via HTTP PUT with Content-Range
        val streamBody = StreamingUriRequestBody(
            context = appContext,
            uri = videoUri,
            contentType = mimeType.toMediaType(),
            contentLength = fileSize,
            onProgress = { pct -> onProgress(15 + (pct * 0.85f).toInt()) },
        )

        val putRequest = Request.Builder()
            .url(uploadUrl)
            .header("Content-Range", "bytes 0-${fileSize - 1}/$fileSize")
            .put(streamBody)
            .build()

        uploadClient.newCall(putRequest).execute().use { response ->
            if (!response.isSuccessful) {
                throw IllegalStateException("TikTok upload failed with HTTP ${response.code}")
            }
        }
        onProgress(100)
        return publishId
    }

    private fun executeJson(request: Request): JSONObject {
        uploadClient.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
            if (!response.isSuccessful) {
                val detail = json.optJSONObject("error")?.optString("message")
                    ?: json.optString("error_description").takeIf { it.isNotBlank() }
                    ?: "HTTP ${response.code}"
                throw IllegalStateException(detail.take(240))
            }
            return json
        }
    }

    private fun validateAllowedUploadHost(url: String, allowedSuffixes: List<String>) {
        val parsed = url.toHttpUrlOrNull()
            ?: throw SecurityException("Invalid upload endpoint URL")
        if (parsed.scheme != "https") {
            throw SecurityException("Upload endpoint must use HTTPS")
        }
        val host = parsed.host.lowercase()
        val allowed = allowedSuffixes.any { suffix ->
            host.endsWith(suffix) || host == suffix.removePrefix(".")
        }
        if (!allowed) {
            throw SecurityException("Unexpected upload host: $host")
        }
    }

    private fun sanitizeAccountId(raw: String): String {
        val clean = raw.trim()
        require(clean.matches(Regex("^[A-Za-z0-9._-]{1,128}$"))) {
            "Invalid social account identifier"
        }
        return clean
    }

    private fun queryVideoSizeBytes(uri: Uri): Long {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.SIZE)
            if (cursor.moveToFirst() && idx >= 0 && !cursor.isNull(idx)) {
                val size = cursor.getLong(idx)
                if (size > 0L) return size
            }
        }
        appContext.contentResolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
            if (afd.length > 0L) return afd.length
        }
        return 0L
    }

    private class StreamingUriRequestBody(
        private val context: Context,
        private val uri: Uri,
        private val contentType: MediaType,
        private val contentLength: Long,
        private val onProgress: (Int) -> Unit,
    ) : RequestBody() {
        override fun contentType(): MediaType = contentType
        override fun contentLength(): Long = contentLength

        override fun writeTo(sink: BufferedSink) {
            val input = context.contentResolver.openInputStream(uri)
                ?: throw IOException("Unable to open video stream")
            input.use { stream ->
                val buffer = ByteArray(64 * 1024)
                var uploaded = 0L
                var lastReportedPct = -1
                while (true) {
                    val read = stream.read(buffer)
                    if (read <= 0) break
                    sink.write(buffer, 0, read)
                    uploaded += read
                    if (contentLength > 0L) {
                        val pct = ((uploaded * 100L) / contentLength).toInt().coerceIn(0, 100)
                        if (pct != lastReportedPct) {
                            lastReportedPct = pct
                            onProgress(pct)
                        }
                    }
                }
            }
        }
    }

    companion object {
        private const val META_GRAPH_VERSION = "v21.0"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
