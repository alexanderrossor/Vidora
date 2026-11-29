package com.example.data.local

import android.content.Context
import android.content.SharedPreferences
import com.example.data.firebase.ClipInstructionPreset
import com.example.data.firebase.SavedViralClip
import com.example.data.firebase.UserProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Local device persistence for AI Clip Studio presets, detected viral clips,
 * and social publishing permissions when running in direct-access mode without login.
 */
class LocalStudioRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val writeMutex = Mutex()

    private val _userProfile = MutableStateFlow(loadUserProfile())
    private val _presets = MutableStateFlow(loadPresets())
    private val _viralClips = MutableStateFlow(loadViralClips())

    fun observeUserProfile(): Flow<UserProfile?> = _userProfile.asStateFlow()

    fun observePresets(): Flow<List<ClipInstructionPreset>> = _presets.asStateFlow()

    fun observeViralClips(): Flow<List<SavedViralClip>> = _viralClips.asStateFlow()

    suspend fun updateSocialPermissions(
        allowTikTokShare: Boolean,
        allowInstagramShare: Boolean,
        allowFacebookShare: Boolean,
        autoCopyCaption: Boolean,
    ): Result<Unit> = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            runCatching {
                val updated = _userProfile.value.copy(
                    allowTikTokShare = allowTikTokShare,
                    allowInstagramShare = allowInstagramShare,
                    allowFacebookShare = allowFacebookShare,
                    autoCopyCaption = autoCopyCaption,
                )
                prefs.edit()
                    .putBoolean(KEY_ALLOW_TIKTOK, allowTikTokShare)
                    .putBoolean(KEY_ALLOW_INSTAGRAM, allowInstagramShare)
                    .putBoolean(KEY_ALLOW_FACEBOOK, allowFacebookShare)
                    .putBoolean(KEY_AUTO_COPY_CAPTION, autoCopyCaption)
                    .apply()
                _userProfile.value = updated
            }
        }
    }

    suspend fun savePreset(
        name: String,
        instruction: String,
        targetPlatform: String,
        clipDurationSeconds: Int,
    ): Result<String> = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            runCatching {
                val presetId = "preset_${UUID.randomUUID().toString().replace("-", "").take(20)}"
                val safePlatform = targetPlatform.lowercase().takeIf {
                    it in setOf("tiktok", "instagram", "facebook", "all")
                } ?: "all"
                val newPreset = ClipInstructionPreset(
                    id = presetId,
                    userId = LOCAL_USER_ID,
                    name = name.trim().take(60),
                    instruction = instruction.trim().take(600),
                    targetPlatform = safePlatform,
                    clipDurationSeconds = clipDurationSeconds.coerceIn(5, 180),
                )
                val updated = (listOf(newPreset) + _presets.value).take(30)
                persistPresets(updated)
                _presets.value = updated
                presetId
            }
        }
    }

    suspend fun deletePreset(presetId: String): Result<Unit> = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            runCatching {
                val updated = _presets.value.filterNot { it.id == presetId }
                persistPresets(updated)
                _presets.value = updated
            }
        }
    }

    suspend fun saveViralClips(clips: List<SavedViralClip>): Result<List<String>> = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            runCatching {
                val ids = mutableListOf<String>()
                val normalized = clips.map { clip ->
                    val clipId = "clip_${UUID.randomUUID().toString().replace("-", "").take(20)}"
                    ids.add(clipId)
                    val safeStart = clip.startSeconds.coerceIn(0, 86399)
                    val safeEnd = clip.endSeconds.coerceIn(safeStart + 1, 86400)
                    val safePlatform = clip.recommendedPlatform.lowercase().takeIf {
                        it in setOf("tiktok", "instagram", "facebook")
                    } ?: "tiktok"
                    val safeHashtags = clip.hashtags
                        .map { it.trim().take(40) }
                        .filter { it.isNotEmpty() }
                        .take(15)

                    clip.copy(
                        id = clipId,
                        userId = LOCAL_USER_ID,
                        videoTitle = clip.videoTitle.trim().ifEmpty { "Vidora Video" }.take(140),
                        clipTitle = clip.clipTitle.trim().ifEmpty { "Viral Clip" }.take(120),
                        instructionUsed = clip.instructionUsed.trim().ifEmpty { "Viral highlights" }.take(600),
                        startSeconds = safeStart,
                        endSeconds = safeEnd,
                        viralScore = clip.viralScore.coerceIn(0, 100),
                        category = clip.category.trim().ifEmpty { "Viral" }.take(40),
                        reason = clip.reason.trim().ifEmpty { "High engagement moment" }.take(500),
                        hookCaption = clip.hookCaption.trim().take(500),
                        hashtags = safeHashtags,
                        recommendedPlatform = safePlatform,
                        exported = false,
                    )
                }
                val updated = (normalized + _viralClips.value).take(40)
                persistViralClips(updated)
                _viralClips.value = updated
                ids
            }
        }
    }

    suspend fun markClipExported(clipId: String): Result<Unit> = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            runCatching {
                val updated = _viralClips.value.map { clip ->
                    if (clip.id == clipId) clip.copy(exported = true) else clip
                }
                persistViralClips(updated)
                _viralClips.value = updated
            }
        }
    }

    suspend fun deleteViralClip(clipId: String): Result<Unit> = withContext(Dispatchers.IO) {
        writeMutex.withLock {
            runCatching {
                val updated = _viralClips.value.filterNot { it.id == clipId }
                persistViralClips(updated)
                _viralClips.value = updated
            }
        }
    }

    private fun loadUserProfile(): UserProfile {
        return UserProfile(
            id = LOCAL_USER_ID,
            userId = LOCAL_USER_ID,
            displayName = "Vidora",
            allowTikTokShare = prefs.getBoolean(KEY_ALLOW_TIKTOK, false),
            allowInstagramShare = prefs.getBoolean(KEY_ALLOW_INSTAGRAM, false),
            allowFacebookShare = prefs.getBoolean(KEY_ALLOW_FACEBOOK, false),
            autoCopyCaption = prefs.getBoolean(KEY_AUTO_COPY_CAPTION, true),
        )
    }

    private fun loadPresets(): List<ClipInstructionPreset> {
        val raw = prefs.getString(KEY_PRESETS_JSON, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    add(
                        ClipInstructionPreset(
                            id = obj.optString("id"),
                            userId = LOCAL_USER_ID,
                            name = obj.optString("name"),
                            instruction = obj.optString("instruction"),
                            targetPlatform = obj.optString("targetPlatform", "all"),
                            clipDurationSeconds = obj.optInt("clipDurationSeconds", 30),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistPresets(presets: List<ClipInstructionPreset>) {
        val array = JSONArray()
        presets.forEach { preset ->
            array.put(
                JSONObject().apply {
                    put("id", preset.id)
                    put("name", preset.name)
                    put("instruction", preset.instruction)
                    put("targetPlatform", preset.targetPlatform)
                    put("clipDurationSeconds", preset.clipDurationSeconds)
                },
            )
        }
        prefs.edit().putString(KEY_PRESETS_JSON, array.toString()).apply()
    }

    private fun loadViralClips(): List<SavedViralClip> {
        val raw = prefs.getString(KEY_CLIPS_JSON, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val tagsJson = obj.optJSONArray("hashtags")
                    val tags = buildList {
                        if (tagsJson != null) {
                            for (j in 0 until tagsJson.length()) {
                                val tag = tagsJson.optString(j)
                                if (tag.isNotBlank()) add(tag)
                            }
                        }
                    }
                    add(
                        SavedViralClip(
                            id = obj.optString("id"),
                            userId = LOCAL_USER_ID,
                            videoTitle = obj.optString("videoTitle"),
                            clipTitle = obj.optString("clipTitle"),
                            instructionUsed = obj.optString("instructionUsed"),
                            startSeconds = obj.optInt("startSeconds", 0),
                            endSeconds = obj.optInt("endSeconds", 15),
                            viralScore = obj.optInt("viralScore", 0),
                            category = obj.optString("category"),
                            reason = obj.optString("reason"),
                            hookCaption = obj.optString("hookCaption"),
                            hashtags = tags,
                            recommendedPlatform = obj.optString("recommendedPlatform", "tiktok"),
                            exported = obj.optBoolean("exported", false),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistViralClips(clips: List<SavedViralClip>) {
        val array = JSONArray()
        clips.forEach { clip ->
            array.put(
                JSONObject().apply {
                    put("id", clip.id)
                    put("videoTitle", clip.videoTitle)
                    put("clipTitle", clip.clipTitle)
                    put("instructionUsed", clip.instructionUsed)
                    put("startSeconds", clip.startSeconds)
                    put("endSeconds", clip.endSeconds)
                    put("viralScore", clip.viralScore)
                    put("category", clip.category)
                    put("reason", clip.reason)
                    put("hookCaption", clip.hookCaption)
                    put("hashtags", JSONArray(clip.hashtags))
                    put("recommendedPlatform", clip.recommendedPlatform)
                    put("exported", clip.exported)
                },
            )
        }
        prefs.edit().putString(KEY_CLIPS_JSON, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "vidora_local_studio_prefs"
        private const val LOCAL_USER_ID = "local_device_user"
        private const val KEY_ALLOW_TIKTOK = "allow_tiktok_share"
        private const val KEY_ALLOW_INSTAGRAM = "allow_instagram_share"
        private const val KEY_ALLOW_FACEBOOK = "allow_facebook_share"
        private const val KEY_AUTO_COPY_CAPTION = "auto_copy_caption"
        private const val KEY_PRESETS_JSON = "clip_presets_json"
        private const val KEY_CLIPS_JSON = "viral_clips_json"
    }
}
