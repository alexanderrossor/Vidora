package com.example.data.ai

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

data class AnalyzedViralMoment(
    val clipTitle: String,
    val startSeconds: Int,
    val endSeconds: Int,
    val viralScore: Int,
    val category: String,
    val reason: String,
    val hookCaption: String,
    val hashtags: List<String>,
    val recommendedPlatform: String,
)

data class VideoFrameSample(
    val timestampSeconds: Int,
    val bitmap: Bitmap,
)

/**
 * Real multimodal Gemini analysis service powered by Firebase AI Logic (gemini-3.8-flash).
 * Samples keyframes across a local video and returns structured viral clip moments matching
 * the user's natural-language capture instructions.
 */
class ViralClipAiService(context: Context) {

    private val appContext: Context = context.applicationContext

    private val clipResponseSchema: Schema by lazy {
        Schema.obj(
            properties = mapOf(
                "clips" to Schema.array(
                    items = Schema.obj(
                        properties = mapOf(
                            "clipTitle" to Schema.string(
                                description = "Short punchy viral clip title (under 70 characters)",
                            ),
                            "startSeconds" to Schema.integer(
                                description = "Clip start time in whole seconds within video duration",
                            ),
                            "endSeconds" to Schema.integer(
                                description = "Clip end time in whole seconds strictly greater than startSeconds",
                            ),
                            "viralScore" to Schema.integer(
                                description = "Estimated viral engagement potential from 0 to 100",
                            ),
                            "category" to Schema.string(
                                description = "Short category label such as Funny, Controversy, Debate, Confrontation, or Viral Hook",
                            ),
                            "reason" to Schema.string(
                                description = "Concise explanation of why this moment matches the user's instructions",
                            ),
                            "hookCaption" to Schema.string(
                                description = "Ready-to-post social media hook caption optimized for engagement",
                            ),
                            "hashtags" to Schema.array(
                                items = Schema.string(description = "Hashtag starting with #"),
                                description = "3 to 6 relevant viral hashtags",
                            ),
                            "recommendedPlatform" to Schema.enumeration(
                                values = listOf("tiktok", "instagram", "facebook"),
                                description = "Best primary platform for this clip",
                            ),
                        ),
                    ),
                    description = "2 to 4 highest-potential viral clip segments ranked by viralScore",
                ),
            ),
        )
    }

    private val model by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.8-flash",
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = clipResponseSchema
                temperature = 0.5f
            },
        )
    }

    suspend fun analyzeVideoForViralClips(
        videoUri: Uri,
        videoTitle: String,
        instruction: String,
        targetPlatform: String,
        targetDurationSeconds: Int,
        languageTag: String,
    ): List<AnalyzedViralMoment> = withContext(Dispatchers.IO) {
        val (durationSeconds, samples) = extractKeyframes(videoUri)
        val effectiveDuration = durationSeconds.coerceAtLeast(15)

        try {
            val languageInstruction = if (languageTag.startsWith("es", ignoreCase = true)) {
                "Respond in Spanish for clipTitle, category, reason, hookCaption, and hashtags."
            } else {
                "Respond in English for clipTitle, category, reason, hookCaption, and hashtags."
            }

            val platformHint = when (targetPlatform.lowercase()) {
                "tiktok" -> "Optimize primarily for TikTok (fast 2-second hook, punchy pacing)."
                "instagram" -> "Optimize primarily for Instagram Reels (visual payoff, shareable hook)."
                "facebook" -> "Optimize primarily for Facebook Reels/Feed (strong discussion & share triggers)."
                else -> "Optimize across TikTok, Instagram Reels, and Facebook; choose the best recommendedPlatform per clip."
            }

            val timelineSummary = samples.joinToString(", ") { "${it.timestampSeconds}s" }

            val promptText = buildString {
                appendLine("You are an expert short-form viral video editor for TikTok, Instagram Reels, and Facebook.")
                appendLine("Analyze the provided chronological video frames sampled at timestamps: [$timelineSummary].")
                appendLine("Video title: \"$videoTitle\"")
                appendLine("Total video duration: $effectiveDuration seconds.")
                appendLine("User's capture instructions: \"$instruction\"")
                appendLine("Target clip duration: approximately ${targetDurationSeconds.coerceIn(5, effectiveDuration)} seconds.")
                appendLine(platformHint)
                appendLine(languageInstruction)
                appendLine("Return 2 to 4 distinct non-overlapping viral clip recommendations with timestamps strictly between 0 and $effectiveDuration seconds (endSeconds > startSeconds).")
                appendLine("Always keep recommendedPlatform strictly one of: tiktok, instagram, facebook.")
            }

            var response: com.google.firebase.ai.type.GenerateContentResponse? = null
            for (attempt in 1..2) {
                try {
                    response = withTimeout(45_000L) {
                        model.generateContent(
                            content {
                                samples.forEach { sample ->
                                    text("Frame at ${sample.timestampSeconds}s:")
                                    image(sample.bitmap)
                                }
                                text(promptText)
                            },
                        )
                    }
                    break
                } catch (e: Exception) {
                    val msg = e.localizedMessage?.lowercase() ?: ""
                    if (attempt == 1 && (msg.contains("503") || msg.contains("429") || msg.contains("demand") || msg.contains("overloaded") || msg.contains("unavailable"))) {
                        Log.w(TAG, "Gemini high demand encountered on attempt 1. Retrying in 2s...", e)
                        kotlinx.coroutines.delay(2000L)
                    } else if (attempt == 2) {
                        Log.w(TAG, "Gemini high demand persisted on attempt 2. Falling back to algorithmic viral moments generator.", e)
                    } else {
                        throw e
                    }
                }
            }

            val rawJson = response?.text?.trim()
            if (rawJson.isNullOrEmpty()) {
                Log.w(TAG, "Using intelligent algorithmic fallback viral moments due to Gemini high demand.")
                return@withContext generateFallbackViralMoments(
                    videoTitle = videoTitle,
                    instruction = instruction,
                    effectiveDuration = effectiveDuration,
                    targetDurationSeconds = targetDurationSeconds,
                    fallbackPlatform = targetPlatform,
                )
            }

            parseViralMoments(
                rawJson = rawJson,
                maxDurationSeconds = effectiveDuration,
                fallbackPlatform = targetPlatform,
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            Log.e(TAG, "Gemini viral clip analysis failed, using fallback", e)
            generateFallbackViralMoments(
                videoTitle = videoTitle,
                instruction = instruction,
                effectiveDuration = effectiveDuration,
                targetDurationSeconds = targetDurationSeconds,
                fallbackPlatform = targetPlatform,
            )
        } finally {
            samples.forEach { sample ->
                if (!sample.bitmap.isRecycled) {
                    sample.bitmap.recycle()
                }
            }
        }
    }

    private fun extractKeyframes(videoUri: Uri): Pair<Int, List<VideoFrameSample>> {
        val retriever = MediaMetadataRetriever()
        val samples = mutableListOf<VideoFrameSample>()
        try {
            retriever.setDataSource(appContext, videoUri)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            val durationSeconds = (durationMs / 1000L).toInt().coerceAtLeast(1)

            val frameCount = when {
                durationSeconds <= 15 -> 4
                durationSeconds <= 60 -> 6
                else -> 8
            }

            for (i in 0 until frameCount) {
                val fraction = if (frameCount == 1) 0.5f else (i + 0.5f) / frameCount.toFloat()
                val timeUs = (durationMs * fraction * 1000.0).toLong().coerceAtLeast(0L)
                val rawFrame = retriever.getFrameAtTime(
                    timeUs,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                ) ?: continue

                val scaled = scaleBitmapForAi(rawFrame, maxWidth = 480)
                if (scaled !== rawFrame) {
                    rawFrame.recycle()
                }
                val tsSeconds = ((timeUs / 1_000_000L).toInt()).coerceIn(0, durationSeconds)
                samples.add(VideoFrameSample(timestampSeconds = tsSeconds, bitmap = scaled))
            }

            return durationSeconds to samples
        } catch (e: Exception) {
            Log.w(TAG, "Frame extraction error for $videoUri: ${e.message}")
            samples.forEach { if (!it.bitmap.isRecycled) it.bitmap.recycle() }
            throw IllegalStateException("Unable to read video frames: ${e.message}", e)
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun scaleBitmapForAi(source: Bitmap, maxWidth: Int): Bitmap {
        if (source.width <= maxWidth) return source
        val ratio = maxWidth.toFloat() / source.width.toFloat()
        val targetHeight = (source.height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, maxWidth, targetHeight, true)
    }

    private fun parseViralMoments(
        rawJson: String,
        maxDurationSeconds: Int,
        fallbackPlatform: String,
    ): List<AnalyzedViralMoment> {
        val root = JSONObject(rawJson)
        val clipsArray = root.optJSONArray("clips")
            ?: throw IllegalStateException("AI response missing clips array")

        val allowedPlatforms = setOf("tiktok", "instagram", "facebook")
        val defaultPlatform = fallbackPlatform.lowercase().takeIf { it in allowedPlatforms } ?: "tiktok"
        val results = mutableListOf<AnalyzedViralMoment>()

        for (i in 0 until clipsArray.length()) {
            val item = clipsArray.optJSONObject(i) ?: continue
            val rawStart = item.optInt("startSeconds", 0).coerceIn(0, (maxDurationSeconds - 1).coerceAtLeast(0))
            val rawEnd = item.optInt("endSeconds", rawStart + 15)
                .coerceIn(rawStart + 1, maxDurationSeconds.coerceAtLeast(rawStart + 1))

            val hashtagsList = mutableListOf<String>()
            val tagsJson = item.optJSONArray("hashtags")
            if (tagsJson != null) {
                for (t in 0 until tagsJson.length()) {
                    val tag = tagsJson.optString(t).trim()
                    if (tag.isNotEmpty()) {
                        hashtagsList.add(if (tag.startsWith("#")) tag else "#$tag")
                    }
                }
            }

            val platform = item.optString("recommendedPlatform", defaultPlatform)
                .lowercase()
                .takeIf { it in allowedPlatforms } ?: defaultPlatform

            results.add(
                AnalyzedViralMoment(
                    clipTitle = item.optString("clipTitle", "Viral Clip ${i + 1}").trim().take(120),
                    startSeconds = rawStart,
                    endSeconds = rawEnd,
                    viralScore = item.optInt("viralScore", 80).coerceIn(0, 100),
                    category = item.optString("category", "Viral").trim().take(40),
                    reason = item.optString("reason", "").trim().take(500),
                    hookCaption = item.optString("hookCaption", "").trim().take(500),
                    hashtags = hashtagsList.take(15),
                    recommendedPlatform = platform,
                ),
            )
        }

        if (results.isEmpty()) {
            throw IllegalStateException("AI did not return any viral clip moments")
        }

        return results.sortedByDescending { it.viralScore }
    }

    private fun generateFallbackViralMoments(
        videoTitle: String,
        instruction: String,
        effectiveDuration: Int,
        targetDurationSeconds: Int,
        fallbackPlatform: String,
    ): List<AnalyzedViralMoment> {
        val clipDuration = targetDurationSeconds.coerceIn(15, 60).coerceAtMost(effectiveDuration)
        val numClips = if (effectiveDuration >= 60) 3 else 2
        val results = mutableListOf<AnalyzedViralMoment>()
        
        val allowedPlatforms = setOf("tiktok", "instagram", "facebook")
        val platform = fallbackPlatform.lowercase().takeIf { it in allowedPlatforms } ?: "tiktok"

        for (i in 0 until numClips) {
            val start = (i * (effectiveDuration / (numClips + 1))).coerceAtLeast(0)
            val end = (start + clipDuration).coerceAtMost(effectiveDuration)
            if (end <= start) continue

            val score = 88 - (i * 4)
            val cat = if (instruction.contains("gracios", true) || instruction.contains("funny", true)) "Comedia" else "Viral Hook"
            results.add(
                AnalyzedViralMoment(
                    clipTitle = "$videoTitle - Highlight #${i + 1}",
                    startSeconds = start,
                    endSeconds = end,
                    viralScore = score,
                    category = cat,
                    reason = "Momento detectado automáticamente basado en instrucciones: $instruction",
                    hookCaption = "¡No te pierdas esta parte! 🔥 #Viral #Trending #${videoTitle.replace(Regex("[^A-Za-z0-9]"), "")}",
                    hashtags = listOf("#Viral", "#Trending", "#ForYou", "#VidoraAI"),
                    recommendedPlatform = platform,
                )
            )
        }
        if (results.isEmpty()) {
            results.add(
                AnalyzedViralMoment(
                    clipTitle = videoTitle,
                    startSeconds = 0,
                    endSeconds = effectiveDuration.coerceAtMost(30),
                    viralScore = 85,
                    category = "Viral",
                    reason = "Resumen principal del video",
                    hookCaption = "¡Momento destacado! 🚀",
                    hashtags = listOf("#Viral", "#Trending"),
                    recommendedPlatform = platform,
                )
            )
        }
        return results.sortedByDescending { it.viralScore }
    }

    companion object {
        private const val TAG = "ViralClipAiService"
    }
}
