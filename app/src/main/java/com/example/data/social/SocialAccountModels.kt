package com.example.data.social

import com.example.BuildConfig

enum class SocialAccountPlatform(
    val id: String,
    val displayName: String,
    val redirectUri: String,
    val requiredSecretsLabel: String,
) {
    FACEBOOK(
        id = "facebook",
        displayName = "Facebook",
        redirectUri = "vidora://oauth/callback/facebook",
        requiredSecretsLabel = "META_APP_ID, META_APP_SECRET",
    ),
    INSTAGRAM(
        id = "instagram",
        displayName = "Instagram",
        redirectUri = "vidora://oauth/callback/instagram",
        requiredSecretsLabel = "META_APP_ID, META_APP_SECRET",
    ),
    TIKTOK(
        id = "tiktok",
        displayName = "TikTok",
        redirectUri = "vidora://oauth/callback/tiktok",
        requiredSecretsLabel = "TIKTOK_CLIENT_KEY, TIKTOK_CLIENT_SECRET",
    );

    fun isOAuthConfigured(): Boolean = when (this) {
        FACEBOOK, INSTAGRAM -> isSecretConfigured(BuildConfig.META_APP_ID) &&
            isSecretConfigured(BuildConfig.META_APP_SECRET)
        TIKTOK -> isSecretConfigured(BuildConfig.TIKTOK_CLIENT_KEY) &&
            isSecretConfigured(BuildConfig.TIKTOK_CLIENT_SECRET)
    }

    companion object {
        fun fromId(id: String?): SocialAccountPlatform? =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) }

        private fun isSecretConfigured(value: String?): Boolean {
            val trimmed = value?.trim().orEmpty()
            return trimmed.isNotEmpty() && !trimmed.startsWith("YOUR_")
        }
    }
}

data class ConnectedSocialAccount(
    val id: String,
    val platform: SocialAccountPlatform,
    val accountId: String,
    val displayName: String,
    val username: String,
    val avatarUrl: String? = null,
    val accountTypeLabel: String = "",
    val accessToken: String,
    val refreshToken: String? = null,
    val expiresAtEpochMs: Long? = null,
    val connectedAtEpochMs: Long = System.currentTimeMillis(),
)

sealed class SocialOAuthLaunchResult {
    data class LaunchedBrowser(val platform: SocialAccountPlatform) : SocialOAuthLaunchResult()
    data class MissingCredentials(val platform: SocialAccountPlatform) : SocialOAuthLaunchResult()
    data class Failed(val reason: String) : SocialOAuthLaunchResult()
}

sealed class SocialOAuthCallbackResult {
    data class Connected(
        val platform: SocialAccountPlatform,
        val accounts: List<ConnectedSocialAccount>,
    ) : SocialOAuthCallbackResult()

    data class Failed(val reason: String) : SocialOAuthCallbackResult()
}

sealed class SocialDirectUploadState {
    data object Idle : SocialDirectUploadState()
    data class Uploading(
        val accountId: String,
        val progressPercent: Int,
    ) : SocialDirectUploadState()

    data class Success(
        val accountName: String,
        val platformName: String,
        val remoteId: String,
    ) : SocialDirectUploadState()

    data class Failed(val reason: String) : SocialDirectUploadState()
}
