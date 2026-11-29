package com.example.data.firebase

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * Cloud persistence repository backed by the provisioned named Firestore database.
 * Every query and write matches /firestore.rules field-for-field.
 */
class CloudStudioRepository(context: Context) {

    private val appContext: Context = context.applicationContext

    // Always bind explicitly to the provisioned named Firestore database.
    private val db: FirebaseFirestore by lazy {
        FirebaseFirestore.getInstance(appContext.getString(R.string.firestore_database_id))
    }

    private fun requireUserId(): String =
        Firebase.auth.currentUser?.uid ?: throw IllegalStateException("Authentication required")

    private fun userDocRef(uid: String) = db.collection("users").document(uid)

    private fun presetsCollection(uid: String) =
        userDocRef(uid).collection("clipPresets")

    private fun viralClipsCollection(uid: String) =
        userDocRef(uid).collection("viralClips")

    /**
     * Ensures the signed-in user's profile exists or refreshes display metadata without touching
     * user-managed social sharing permission toggles.
     */
    suspend fun ensureUserProfile(user: FirebaseUser): Result<Unit> {
        val uid = user.uid
        val path = "users/$uid"
        return try {
            val docRef = userDocRef(uid)
            val snapshot = docRef.get().await()
            val safeName = (user.displayName?.trim()?.takeIf { it.isNotEmpty() }
                ?: user.email?.substringBefore("@")?.takeIf { it.isNotEmpty() }
                ?: "Vidora Creator").take(80)
            val safeEmail = user.email?.trim()?.take(160)?.takeIf { it.isNotEmpty() }
            val safePhoto = user.photoUrl?.toString()?.trim()?.take(500)?.takeIf { it.isNotEmpty() }

            if (!snapshot.exists()) {
                val createPayload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "email" to safeEmail,
                    "photoUrl" to safePhoto,
                    "allowTikTokShare" to false,
                    "allowInstagramShare" to false,
                    "allowFacebookShare" to false,
                    "autoCopyCaption" to true,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                ).filterValues { it != null }
                docRef.set(createPayload).await()
            } else {
                val updatePayload = mapOf<String, Any?>(
                    "displayName" to safeName,
                    "email" to safeEmail,
                    "photoUrl" to safePhoto,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ).filterValues { it != null }
                docRef.update(updatePayload).await()
            }
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    fun observeUserProfile(uid: String): Flow<UserProfile?> = callbackFlow {
        val path = "users/$uid"
        val registration = userDocRef(uid).addSnapshotListener { snapshot, error ->
            if (error != null) {
                close(error)
                return@addSnapshotListener
            }
            val profile = snapshot?.takeIf { it.exists() }?.toObject(
                UserProfile::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
            )
            trySend(profile)
        }
        awaitClose { registration.remove() }
    }.catch { cause ->
        val firestoreError = cause.unwrapFirestoreException()
        if (firestoreError != null) {
            handleFirestoreError(firestoreError, OperationType.GET, "users/$uid")
            emit(null)
        } else if (cause is CancellationException) {
            throw cause
        } else {
            handleFirestoreError(
                cause as? Exception ?: RuntimeException(cause),
                OperationType.GET,
                "users/$uid",
            )
            emit(null)
        }
    }

    suspend fun updateSocialPermissions(
        allowTikTokShare: Boolean,
        allowInstagramShare: Boolean,
        allowFacebookShare: Boolean,
        autoCopyCaption: Boolean,
    ): Result<Unit> {
        val uid = requireUserId()
        val path = "users/$uid"
        return try {
            val docRef = userDocRef(uid)
            val snapshot = docRef.get().await()
            if (!snapshot.exists()) {
                val user = Firebase.auth.currentUser
                if (user != null) {
                    ensureUserProfile(user).getOrThrow()
                }
            }
            val updates = mapOf<String, Any>(
                "allowTikTokShare" to allowTikTokShare,
                "allowInstagramShare" to allowInstagramShare,
                "allowFacebookShare" to allowFacebookShare,
                "autoCopyCaption" to autoCopyCaption,
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    fun observePresets(uid: String): Flow<List<ClipInstructionPreset>> = callbackFlow {
        val registration = presetsCollection(uid)
            .orderBy("updatedAt", Query.Direction.DESCENDING)
            .limit(30)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { doc ->
                    doc.toObject(
                        ClipInstructionPreset::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                } ?: emptyList()
                trySend(list)
            }
        awaitClose { registration.remove() }
    }.catch { cause ->
        val firestoreError = cause.unwrapFirestoreException()
        if (firestoreError != null) {
            handleFirestoreError(firestoreError, OperationType.LIST, "users/$uid/clipPresets")
            emit(emptyList())
        } else if (cause is CancellationException) {
            throw cause
        } else {
            handleFirestoreError(
                cause as? Exception ?: RuntimeException(cause),
                OperationType.LIST,
                "users/$uid/clipPresets",
            )
            emit(emptyList())
        }
    }

    suspend fun savePreset(
        name: String,
        instruction: String,
        targetPlatform: String,
        clipDurationSeconds: Int,
    ): Result<String> {
        val uid = requireUserId()
        val presetId = "preset_${UUID.randomUUID().toString().replace("-", "").take(20)}"
        val path = "users/$uid/clipPresets/$presetId"
        return try {
            val safePlatform = targetPlatform.lowercase().takeIf {
                it in setOf("tiktok", "instagram", "facebook", "all")
            } ?: "all"
            val payload = mapOf<String, Any>(
                "userId" to uid,
                "name" to name.trim().take(60),
                "instruction" to instruction.trim().take(600),
                "targetPlatform" to safePlatform,
                "clipDurationSeconds" to clipDurationSeconds.coerceIn(5, 180),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            presetsCollection(uid).document(presetId).set(payload).await()
            Result.success(presetId)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun deletePreset(presetId: String): Result<Unit> {
        val uid = requireUserId()
        val path = "users/$uid/clipPresets/$presetId"
        return try {
            presetsCollection(uid).document(presetId).delete().await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    fun observeViralClips(uid: String): Flow<List<SavedViralClip>> = callbackFlow {
        val registration = viralClipsCollection(uid)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(40)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(error)
                    return@addSnapshotListener
                }
                val list = snapshot?.documents?.mapNotNull { doc ->
                    doc.toObject(
                        SavedViralClip::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                    )
                } ?: emptyList()
                trySend(list)
            }
        awaitClose { registration.remove() }
    }.catch { cause ->
        val firestoreError = cause.unwrapFirestoreException()
        if (firestoreError != null) {
            handleFirestoreError(firestoreError, OperationType.LIST, "users/$uid/viralClips")
            emit(emptyList())
        } else if (cause is CancellationException) {
            throw cause
        } else {
            handleFirestoreError(
                cause as? Exception ?: RuntimeException(cause),
                OperationType.LIST,
                "users/$uid/viralClips",
            )
            emit(emptyList())
        }
    }

    suspend fun saveViralClips(clips: List<SavedViralClip>): Result<List<String>> {
        val uid = requireUserId()
        val ids = mutableListOf<String>()
        return try {
            val batch = db.batch()
            clips.forEach { clip ->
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

                val payload = mapOf<String, Any>(
                    "userId" to uid,
                    "videoTitle" to clip.videoTitle.trim().ifEmpty { "Vidora Video" }.take(140),
                    "clipTitle" to clip.clipTitle.trim().ifEmpty { "Viral Clip" }.take(120),
                    "instructionUsed" to clip.instructionUsed.trim().ifEmpty { "Viral highlights" }.take(600),
                    "startSeconds" to safeStart,
                    "endSeconds" to safeEnd,
                    "viralScore" to clip.viralScore.coerceIn(0, 100),
                    "category" to clip.category.trim().ifEmpty { "Viral" }.take(40),
                    "reason" to clip.reason.trim().ifEmpty { "High engagement moment" }.take(500),
                    "hookCaption" to clip.hookCaption.trim().take(500),
                    "hashtags" to safeHashtags,
                    "recommendedPlatform" to safePlatform,
                    "exported" to false,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
                batch.set(viralClipsCollection(uid).document(clipId), payload)
            }
            batch.commit().await()
            Result.success(ids)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, "users/$uid/viralClips")
            Result.failure(e)
        }
    }

    suspend fun markClipExported(clipId: String): Result<Unit> {
        val uid = requireUserId()
        val path = "users/$uid/viralClips/$clipId"
        return try {
            viralClipsCollection(uid).document(clipId).update(
                mapOf(
                    "exported" to true,
                    "updatedAt" to FieldValue.serverTimestamp(),
                ),
            ).await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteViralClip(clipId: String): Result<Unit> {
        val uid = requireUserId()
        val path = "users/$uid/viralClips/$clipId"
        return try {
            viralClipsCollection(uid).document(clipId).delete().await()
            Result.success(Unit)
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    private fun Throwable.unwrapFirestoreException(): FirebaseFirestoreException? {
        var current: Throwable? = this
        while (current != null) {
            if (current is FirebaseFirestoreException) return current
            current = current.cause
        }
        return null
    }
}
