package com.example.data.remote

import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class ResolveLinkRequest(
    val url: String,
)

@JsonClass(generateAdapter = true)
data class VideoFormatDto(
    val quality: String,
    val downloadUrl: String,
    val fileSizeBytes: Long = -1L,
    val mimeType: String = "video/mp4",
    val width: Int = 0,
    val height: Int = 0,
)

@JsonClass(generateAdapter = true)
data class ResolveLinkResponse(
    val title: String,
    val description: String? = null,
    val author: String? = null,
    val durationSeconds: Long = 0L,
    val thumbnailUrl: String? = null,
    val sourceDomain: String? = null,
    val licenseNote: String? = null,
    val formats: List<VideoFormatDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class HealthResponse(
    val status: String = "ok",
    val service: String? = null,
    val version: String? = null,
)
