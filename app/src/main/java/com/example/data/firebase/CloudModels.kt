package com.example.data.firebase

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

/**
 * Per-user profile and explicit social publishing permissions stored at /users/{userId}.
 * Strictly mirrors UserProfile in firebase-blueprint.json and firestore.rules.
 */
@Keep
@IgnoreExtraProperties
data class UserProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "",
    val email: String? = null,
    val photoUrl: String? = null,
    val allowTikTokShare: Boolean = false,
    val allowInstagramShare: Boolean = false,
    val allowFacebookShare: Boolean = false,
    val autoCopyCaption: Boolean = true,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

/**
 * Reusable natural-language AI clip capture preset stored at /users/{userId}/clipPresets/{presetId}.
 * Strictly mirrors ClipInstructionPreset in firebase-blueprint.json and firestore.rules.
 */
@Keep
@IgnoreExtraProperties
data class ClipInstructionPreset(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val instruction: String = "",
    val targetPlatform: String = "all",
    val clipDurationSeconds: Int = 30,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

/**
 * AI-detected viral clip stored at /users/{userId}/viralClips/{clipId}.
 * Strictly mirrors SavedViralClip in firebase-blueprint.json and firestore.rules.
 */
@Keep
@IgnoreExtraProperties
data class SavedViralClip(
    @DocumentId val id: String = "",
    val userId: String = "",
    val videoTitle: String = "",
    val clipTitle: String = "",
    val instructionUsed: String = "",
    val startSeconds: Int = 0,
    val endSeconds: Int = 15,
    val viralScore: Int = 0,
    val category: String = "",
    val reason: String = "",
    val hookCaption: String = "",
    val hashtags: List<String> = emptyList(),
    val recommendedPlatform: String = "tiktok",
    val exported: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)
