package com.example.data.social

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import com.example.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Implements OAuth2 Authorization Code + PKCE (RFC 7636 S256) for linking official
 * Facebook Pages, Instagram Business/Creator accounts, and TikTok accounts.
 */
class SocialOAuthManager(
    context: Context,
    private val okHttpClient: OkHttpClient,
    private val accountsRepository: SocialAccountsRepository,
    private val tokenVault: SocialTokenVault = SocialTokenVault(),
) {
    private val appContext = context.applicationContext
    private val pendingPrefs =
        appContext.getSharedPreferences(PENDING_OAUTH_PREFS, Context.MODE_PRIVATE)
    private val secureRandom = SecureRandom()

    suspend fun beginOAuthFlow(
        activityContext: Context,
        platform: SocialAccountPlatform,
    ): SocialOAuthLaunchResult = withContext(Dispatchers.IO) {
        val state = generateRandomUrlSafeToken(32)
        val codeVerifier = generateRandomUrlSafeToken(48)
        val codeChallenge = deriveS256Challenge(codeVerifier)

        savePendingSession(
            platform = platform,
            state = state,
            codeVerifier = codeVerifier,
        )

        val backendBaseUrl = "https://vidora-syco.onrender.com"
        val redirectUri = "https://vidora-syco.onrender.com/auth/meta/callback"

        try {
            val authUri = when (platform) {
                SocialAccountPlatform.FACEBOOK, SocialAccountPlatform.INSTAGRAM -> {
                    val requestUrl = "$backendBaseUrl/auth/meta?redirect_uri=$redirectUri"
                    val request = Request.Builder().url(requestUrl).get().build()
                    okHttpClient.newCall(request).execute().use { response ->
                        val raw = response.body?.string().orEmpty()
                        val json = JSONObject(raw)
                        val authUrl = json.optString("auth_url")
                        if (authUrl.isBlank()) {
                            return@withContext SocialOAuthLaunchResult.Failed("Could not retrieve auth_url from backend")
                        }
                        Uri.parse(authUrl)
                    }
                }
                SocialAccountPlatform.TIKTOK -> {
                    buildTikTokAuthorizeUri(
                        platform = platform,
                        state = state,
                        codeChallenge = codeChallenge,
                    )
                }
            }

            withContext(Dispatchers.Main) {
                val customTabsIntent = androidx.browser.customtabs.CustomTabsIntent.Builder().build()
                customTabsIntent.launchUrl(activityContext, authUri)
            }
            SocialOAuthLaunchResult.LaunchedBrowser(platform)
        } catch (e: Exception) {
            clearPendingSession()
            SocialOAuthLaunchResult.Failed(e.localizedMessage ?: "Unable to launch OAuth browser")
        }
    }

    fun isOAuthCallbackUri(uri: Uri?): Boolean {
        if (uri == null) return false
        return uri.scheme == "vidora" &&
            uri.host == "oauth" &&
            uri.path?.startsWith("/callback") == true
    }

    suspend fun handleOAuthCallback(uri: Uri): SocialOAuthCallbackResult = withContext(Dispatchers.IO) {
        if (!isOAuthCallbackUri(uri)) {
            return@withContext SocialOAuthCallbackResult.Failed("Invalid OAuth callback URI")
        }

        val errorParam = uri.getQueryParameter("error_description")
            ?: uri.getQueryParameter("error")
        if (!errorParam.isNullOrBlank()) {
            clearPendingSession()
            return@withContext SocialOAuthCallbackResult.Failed(errorParam.take(200))
        }

        val providerSegment = uri.lastPathSegment
        val callbackPlatform = SocialAccountPlatform.fromId(providerSegment)
            ?: return@withContext SocialOAuthCallbackResult.Failed("Unknown social provider callback")

        val returnedState = uri.getQueryParameter("state").orEmpty()
        val authCode = uri.getQueryParameter("code").orEmpty()
        if (returnedState.isBlank() || authCode.isBlank()) {
            clearPendingSession()
            return@withContext SocialOAuthCallbackResult.Failed("Missing authorization code or state")
        }

        val pending = consumePendingSession()
            ?: return@withContext SocialOAuthCallbackResult.Failed("OAuth session expired. Please try connecting again.")

        val stateMatches = MessageDigest.isEqual(
            pending.state.toByteArray(Charsets.UTF_8),
            returnedState.toByteArray(Charsets.UTF_8),
        )
        if (!stateMatches || pending.platform != callbackPlatform) {
            return@withContext SocialOAuthCallbackResult.Failed("OAuth state verification failed")
        }

        return@withContext try {
            val connectedAccounts = when (callbackPlatform) {
                SocialAccountPlatform.FACEBOOK -> completeMetaOAuth(
                    platform = SocialAccountPlatform.FACEBOOK,
                    code = authCode,
                    codeVerifier = pending.codeVerifier,
                )
                SocialAccountPlatform.INSTAGRAM -> completeMetaOAuth(
                    platform = SocialAccountPlatform.INSTAGRAM,
                    code = authCode,
                    codeVerifier = pending.codeVerifier,
                )
                SocialAccountPlatform.TIKTOK -> completeTikTokOAuth(
                    code = authCode,
                    codeVerifier = pending.codeVerifier,
                )
            }

            if (connectedAccounts.isEmpty()) {
                SocialOAuthCallbackResult.Failed(
                    "No publishable ${callbackPlatform.displayName} account or Page was returned by the provider.",
                )
            } else {
                accountsRepository.upsertAccounts(connectedAccounts)
                SocialOAuthCallbackResult.Connected(callbackPlatform, connectedAccounts)
            }
        } catch (e: Exception) {
            SocialOAuthCallbackResult.Failed(e.localizedMessage ?: "OAuth token exchange failed")
        }
    }

    private fun buildMetaAuthorizeUri(
        platform: SocialAccountPlatform,
        scopes: String,
        state: String,
        codeChallenge: String,
    ): Uri {
        return Uri.parse("https://www.facebook.com/$META_GRAPH_VERSION/dialog/oauth")
            .buildUpon()
            .appendQueryParameter("client_id", BuildConfig.META_APP_ID.trim())
            .appendQueryParameter("redirect_uri", platform.redirectUri)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", scopes)
            .appendQueryParameter("state", state)
            .appendQueryParameter("code_challenge", codeChallenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .build()
    }

    private fun buildTikTokAuthorizeUri(
        platform: SocialAccountPlatform,
        state: String,
        codeChallenge: String,
    ): Uri {
        return Uri.parse("https://www.tiktok.com/v2/auth/authorize/")
            .buildUpon()
            .appendQueryParameter("client_key", BuildConfig.TIKTOK_CLIENT_KEY.trim())
            .appendQueryParameter("redirect_uri", platform.redirectUri)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", "user.info.basic,video.upload,video.publish")
            .appendQueryParameter("state", state)
            .appendQueryParameter("code_challenge", codeChallenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .build()
    }

    private fun completeMetaOAuth(
        platform: SocialAccountPlatform,
        code: String,
        codeVerifier: String,
    ): List<ConnectedSocialAccount> {
        val tokenBody = FormBody.Builder()
            .add("client_id", BuildConfig.META_APP_ID.trim())
            .add("client_secret", BuildConfig.META_APP_SECRET.trim())
            .add("redirect_uri", platform.redirectUri)
            .add("code", code)
            .add("code_verifier", codeVerifier)
            .build()

        val tokenRequest = Request.Builder()
            .url("https://graph.facebook.com/$META_GRAPH_VERSION/oauth/access_token")
            .post(tokenBody)
            .build()

        val tokenJson = executeJsonRequest(tokenRequest)
        val userAccessToken = tokenJson.optString("access_token")
        if (userAccessToken.isBlank()) {
            val apiError = tokenJson.optJSONObject("error")?.optString("message")
            throw IllegalStateException(apiError ?: "Meta access token missing")
        }
        val expiresIn = tokenJson.optLong("expires_in", 0L)
        val expiresAt = if (expiresIn > 0L) System.currentTimeMillis() + expiresIn * 1000L else null

        val pagesUrl = "https://graph.facebook.com/$META_GRAPH_VERSION/me/accounts".toHttpUrl()
            .newBuilder()
            .addQueryParameter(
                "fields",
                "id,name,access_token,picture{url},instagram_business_account{id,username,name,profile_picture_url}",
            )
            .build()

        val pagesRequest = Request.Builder()
            .url(pagesUrl)
            .header("Authorization", "Bearer $userAccessToken")
            .get()
            .build()

        val pagesJson = executeJsonRequest(pagesRequest)
        val dataArray = pagesJson.optJSONArray("data")
        val discovered = mutableListOf<ConnectedSocialAccount>()
        val now = System.currentTimeMillis()

        if (dataArray != null) {
            for (i in 0 until dataArray.length()) {
                val page = dataArray.optJSONObject(i) ?: continue
                val pageId = page.optString("id")
                val pageName = page.optString("name").ifBlank { "Facebook Page" }
                val pageToken = page.optString("access_token").ifBlank { userAccessToken }
                val pageAvatar = page.optJSONObject("picture")
                    ?.optJSONObject("data")
                    ?.optString("url")
                    ?.takeIf { it.isNotBlank() }

                if (platform == SocialAccountPlatform.FACEBOOK && pageId.isNotBlank()) {
                    discovered.add(
                        ConnectedSocialAccount(
                            id = "facebook_$pageId",
                            platform = SocialAccountPlatform.FACEBOOK,
                            accountId = pageId,
                            displayName = pageName,
                            username = pageName,
                            avatarUrl = pageAvatar,
                            accountTypeLabel = "Facebook Page",
                            accessToken = pageToken,
                            expiresAtEpochMs = expiresAt,
                            connectedAtEpochMs = now,
                        ),
                    )
                }

                val igObj = page.optJSONObject("instagram_business_account")
                if (igObj != null) {
                    val igId = igObj.optString("id")
                    val igUsername = igObj.optString("username").ifBlank { pageName }
                    val igName = igObj.optString("name").ifBlank { "@$igUsername" }
                    val igAvatar = igObj.optString("profile_picture_url").takeIf { it.isNotBlank() }
                    if (igId.isNotBlank()) {
                        discovered.add(
                            ConnectedSocialAccount(
                                id = "instagram_$igId",
                                platform = SocialAccountPlatform.INSTAGRAM,
                                accountId = igId,
                                displayName = igName,
                                username = if (igUsername.startsWith("@")) igUsername else "@$igUsername",
                                avatarUrl = igAvatar,
                                accountTypeLabel = "Instagram Reels",
                                accessToken = pageToken,
                                expiresAtEpochMs = expiresAt,
                                connectedAtEpochMs = now,
                            ),
                        )
                    }
                }
            }
        }

        // Fallback: if Facebook user has no managed Pages yet, record the user profile for visibility
        if (discovered.isEmpty() && platform == SocialAccountPlatform.FACEBOOK) {
            val meUrl = "https://graph.facebook.com/$META_GRAPH_VERSION/me".toHttpUrl()
                .newBuilder()
                .addQueryParameter("fields", "id,name,picture{url}")
                .build()
            val meJson = executeJsonRequest(
                Request.Builder()
                    .url(meUrl)
                    .header("Authorization", "Bearer $userAccessToken")
                    .get()
                    .build(),
            )
            val uid = meJson.optString("id")
            if (uid.isNotBlank()) {
                val name = meJson.optString("name").ifBlank { "Facebook" }
                val avatar = meJson.optJSONObject("picture")
                    ?.optJSONObject("data")
                    ?.optString("url")
                    ?.takeIf { it.isNotBlank() }
                discovered.add(
                    ConnectedSocialAccount(
                        id = "facebook_$uid",
                        platform = SocialAccountPlatform.FACEBOOK,
                        accountId = uid,
                        displayName = name,
                        username = name,
                        avatarUrl = avatar,
                        accountTypeLabel = "Facebook",
                        accessToken = userAccessToken,
                        expiresAtEpochMs = expiresAt,
                        connectedAtEpochMs = now,
                    ),
                )
            }
        }

        return discovered
    }

    private fun completeTikTokOAuth(
        code: String,
        codeVerifier: String,
    ): List<ConnectedSocialAccount> {
        val tokenBody = FormBody.Builder()
            .add("client_key", BuildConfig.TIKTOK_CLIENT_KEY.trim())
            .add("client_secret", BuildConfig.TIKTOK_CLIENT_SECRET.trim())
            .add("code", code)
            .add("grant_type", "authorization_code")
            .add("redirect_uri", SocialAccountPlatform.TIKTOK.redirectUri)
            .add("code_verifier", codeVerifier)
            .build()

        val tokenRequest = Request.Builder()
            .url("https://open.tiktokapis.com/v2/oauth/token/")
            .post(tokenBody)
            .build()

        val tokenJson = executeJsonRequest(tokenRequest)
        val accessToken = tokenJson.optString("access_token")
        if (accessToken.isBlank()) {
            val errMsg = tokenJson.optString("error_description")
                .ifBlank { tokenJson.optString("error") }
                .ifBlank { "TikTok access token missing" }
            throw IllegalStateException(errMsg)
        }
        val refreshToken = tokenJson.optString("refresh_token").takeIf { it.isNotBlank() }
        val openId = tokenJson.optString("open_id")
        val expiresIn = tokenJson.optLong("expires_in", 0L)
        val expiresAt = if (expiresIn > 0L) System.currentTimeMillis() + expiresIn * 1000L else null

        val profileUrl = "https://open.tiktokapis.com/v2/user/info/".toHttpUrl()
            .newBuilder()
            .addQueryParameter("fields", "open_id,display_name,username,avatar_url")
            .build()
        val profileRequest = Request.Builder()
            .url(profileUrl)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        val profileJson = runCatching { executeJsonRequest(profileRequest) }.getOrNull()
        val userObj = profileJson?.optJSONObject("data")?.optJSONObject("user")

        val resolvedOpenId = userObj?.optString("open_id")?.takeIf { it.isNotBlank() }
            ?: openId.ifBlank { "tiktok_creator" }
        val rawUsername = userObj?.optString("username")?.takeIf { it.isNotBlank() }
        val displayName = userObj?.optString("display_name")?.takeIf { it.isNotBlank() }
            ?: rawUsername
            ?: "TikTok Creator"
        val avatarUrl = userObj?.optString("avatar_url")?.takeIf { it.isNotBlank() }

        return listOf(
            ConnectedSocialAccount(
                id = "tiktok_$resolvedOpenId",
                platform = SocialAccountPlatform.TIKTOK,
                accountId = resolvedOpenId,
                displayName = displayName,
                username = rawUsername?.let { if (it.startsWith("@")) it else "@$it" } ?: displayName,
                avatarUrl = avatarUrl,
                accountTypeLabel = "TikTok Creator",
                accessToken = accessToken,
                refreshToken = refreshToken,
                expiresAtEpochMs = expiresAt,
                connectedAtEpochMs = System.currentTimeMillis(),
            ),
        )
    }

    private fun executeJsonRequest(request: Request): JSONObject {
        okHttpClient.newCall(request).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val json = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
            if (!response.isSuccessful) {
                val detail = json.optJSONObject("error")?.optString("message")
                    ?: json.optString("error_description").takeIf { it.isNotBlank() }
                    ?: "HTTP ${response.code}"
                throw IllegalStateException(detail.take(220))
            }
            return json
        }
    }

    private fun generateRandomUrlSafeToken(byteCount: Int): String {
        val bytes = ByteArray(byteCount)
        secureRandom.nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private fun deriveS256Challenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }

    private data class PendingOAuthSession(
        val platform: SocialAccountPlatform,
        val state: String,
        val codeVerifier: String,
    )

    private fun savePendingSession(
        platform: SocialAccountPlatform,
        state: String,
        codeVerifier: String,
    ) {
        pendingPrefs.edit()
            .putString(KEY_PENDING_PLATFORM, platform.id)
            .putString(KEY_PENDING_STATE, tokenVault.encrypt(state))
            .putString(KEY_PENDING_VERIFIER, tokenVault.encrypt(codeVerifier))
            .putLong(KEY_PENDING_EXPIRES_AT, System.currentTimeMillis() + SESSION_TTL_MS)
            .apply()
    }

    private fun consumePendingSession(): PendingOAuthSession? {
        val expiresAt = pendingPrefs.getLong(KEY_PENDING_EXPIRES_AT, 0L)
        val platformId = pendingPrefs.getString(KEY_PENDING_PLATFORM, null)
        val stateEnc = pendingPrefs.getString(KEY_PENDING_STATE, null).orEmpty()
        val verifierEnc = pendingPrefs.getString(KEY_PENDING_VERIFIER, null).orEmpty()
        clearPendingSession()

        if (System.currentTimeMillis() > expiresAt) return null
        val platform = SocialAccountPlatform.fromId(platformId) ?: return null
        val state = tokenVault.decrypt(stateEnc)
        val verifier = tokenVault.decrypt(verifierEnc)
        if (state.isBlank() || verifier.isBlank()) return null
        return PendingOAuthSession(platform = platform, state = state, codeVerifier = verifier)
    }

    private fun clearPendingSession() {
        pendingPrefs.edit().clear().apply()
    }

    companion object {
        private const val META_GRAPH_VERSION = "v21.0"
        private const val PENDING_OAUTH_PREFS = "vidora_pending_social_oauth"
        private const val KEY_PENDING_PLATFORM = "platform"
        private const val KEY_PENDING_STATE = "state"
        private const val KEY_PENDING_VERIFIER = "verifier"
        private const val KEY_PENDING_EXPIRES_AT = "expires_at"
        private const val SESSION_TTL_MS = 10 * 60 * 1000L
    }
}
