package com.example.data.social

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

enum class SocialPlatform(
    val id: String,
    val displayName: String,
    val packageCandidates: List<String>,
) {
    TIKTOK(
        id = "tiktok",
        displayName = "TikTok",
        packageCandidates = listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
    ),
    INSTAGRAM_REELS(
        id = "instagram",
        displayName = "Instagram",
        packageCandidates = listOf("com.instagram.android"),
    ),
    INSTAGRAM_STORY(
        id = "instagram_story",
        displayName = "Instagram Story",
        packageCandidates = listOf("com.instagram.android"),
    ),
    FACEBOOK(
        id = "facebook",
        displayName = "Facebook",
        packageCandidates = listOf("com.facebook.katana", "com.facebook.lite"),
    ),
}

sealed class SocialPublishOutcome {
    data class OpenedTargetApp(val platformName: String, val captionCopied: Boolean) : SocialPublishOutcome()
    data class OpenedSystemFallback(val platformName: String, val captionCopied: Boolean) : SocialPublishOutcome()
    data class Failed(val reason: String) : SocialPublishOutcome()
}

/**
 * Play-Policy-compliant social media publisher that detects installed TikTok, Instagram,
 * and Facebook apps via manifest <queries> declarations and shares local video URIs
 * using FLAG_GRANT_READ_URI_PERMISSION.
 */
class SocialPublisher(
    context: Context,
    val accountsRepository: SocialAccountsRepository,
    val oAuthManager: SocialOAuthManager,
    val directUploader: SocialDirectUploader,
) {

    private val appContext: Context = context.applicationContext

    fun findInstalledPackage(platform: SocialPlatform): String? {
        val pm = appContext.packageManager
        for (pkg in platform.packageCandidates) {
            val installed = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
                true
            }.getOrDefault(false)
            if (installed) return pkg
        }
        return null
    }

    fun isInstalled(platform: SocialPlatform): Boolean = findInstalledPackage(platform) != null

    fun publishVideo(
        activityContext: Context,
        videoUri: Uri,
        mimeType: String,
        platform: SocialPlatform,
        captionText: String,
        autoCopyCaption: Boolean,
        chooserTitle: String,
    ): SocialPublishOutcome {
        val safeMime = mimeType.ifBlank { "video/mp4" }
        val cleanCaption = captionText.trim()
        var copied = false

        if (autoCopyCaption && cleanCaption.isNotEmpty()) {
            val clipboard = activityContext.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("Vidora Caption", cleanCaption))
            copied = true
        }

        val installedPkg = findInstalledPackage(platform)

        if (installedPkg != null) {
            val targetIntent = if (platform == SocialPlatform.INSTAGRAM_STORY) {
                Intent("com.instagram.share.ADD_TO_STORY").apply {
                    setDataAndType(videoUri, safeMime)
                    setPackage(installedPkg)
                    putExtra("source_application", activityContext.packageName)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    clipData = ClipData.newRawUri("Vidora Video", videoUri)
                }
            } else {
                Intent(Intent.ACTION_SEND).apply {
                    type = safeMime
                    setPackage(installedPkg)
                    putExtra(Intent.EXTRA_STREAM, videoUri)
                    if (cleanCaption.isNotEmpty()) {
                        putExtra(Intent.EXTRA_TEXT, cleanCaption)
                    }
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    clipData = ClipData.newRawUri("Vidora Video", videoUri)
                }
            }

            runCatching {
                activityContext.grantUriPermission(
                    installedPkg,
                    videoUri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
                )
            }

            val canHandle = targetIntent.resolveActivity(activityContext.packageManager) != null
            if (canHandle) {
                val started = runCatching {
                    activityContext.startActivity(targetIntent)
                    true
                }.getOrDefault(false)
                if (started) {
                    return SocialPublishOutcome.OpenedTargetApp(
                        platformName = platform.displayName,
                        captionCopied = copied,
                    )
                }
            }
        }

        // Graceful fallback to system Android share sheet so publishing always succeeds
        return shareViaSystemChooser(
            activityContext = activityContext,
            videoUri = videoUri,
            mimeType = safeMime,
            captionText = cleanCaption,
            chooserTitle = chooserTitle,
            fallbackPlatformName = platform.displayName,
            captionCopied = copied,
        )
    }

    fun shareViaSystemChooser(
        activityContext: Context,
        videoUri: Uri,
        mimeType: String,
        captionText: String,
        chooserTitle: String,
        fallbackPlatformName: String = "Android",
        captionCopied: Boolean = false,
    ): SocialPublishOutcome {
        return try {
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType.ifBlank { "video/mp4" }
                putExtra(Intent.EXTRA_STREAM, videoUri)
                if (captionText.isNotBlank()) {
                    putExtra(Intent.EXTRA_TEXT, captionText.trim())
                }
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                clipData = ClipData.newRawUri("Vidora Video", videoUri)
            }
            val chooser = Intent.createChooser(sendIntent, chooserTitle).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activityContext.startActivity(chooser)
            SocialPublishOutcome.OpenedSystemFallback(
                platformName = fallbackPlatformName,
                captionCopied = captionCopied,
            )
        } catch (e: Exception) {
            SocialPublishOutcome.Failed(e.localizedMessage ?: "Unable to launch share sheet")
        }
    }
}
