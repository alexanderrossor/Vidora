package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.social.ConnectedSocialAccount
import com.example.data.social.SocialAccountPlatform
import com.example.data.social.SocialAccountsRepository
import com.example.data.social.SocialOAuthCallbackResult
import com.example.data.social.SocialOAuthManager
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SocialAccountsRepositoryTest {

    @Test
    fun `upsert select and disconnect social accounts updates active selection`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SocialAccountsRepository(context)

        val fbAccount = ConnectedSocialAccount(
            id = "facebook_1001",
            platform = SocialAccountPlatform.FACEBOOK,
            accountId = "1001",
            displayName = "Vidora Studio Page",
            username = "Vidora Studio Page",
            accountTypeLabel = "Facebook Page",
            accessToken = "test_fb_token_1",
            connectedAtEpochMs = 1_000L,
        )
        val igAccount = ConnectedSocialAccount(
            id = "instagram_2002",
            platform = SocialAccountPlatform.INSTAGRAM,
            accountId = "2002",
            displayName = "Vidora Reels",
            username = "@vidorareels",
            accountTypeLabel = "Instagram Reels",
            accessToken = "test_ig_token_2",
            connectedAtEpochMs = 2_000L,
        )
        val ttAccount = ConnectedSocialAccount(
            id = "tiktok_3003",
            platform = SocialAccountPlatform.TIKTOK,
            accountId = "3003",
            displayName = "Vidora TikTok",
            username = "@vidoratiktok",
            accountTypeLabel = "TikTok Creator",
            accessToken = "test_tt_token_3",
            connectedAtEpochMs = 3_000L,
        )

        repo.upsertAccounts(listOf(fbAccount, igAccount, ttAccount))
        assertEquals(3, repo.accounts.value.size)
        assertEquals("facebook_1001", repo.selectedAccountId.value)

        // Switch active target account to TikTok
        repo.selectAccount("tiktok_3003")
        assertEquals("tiktok_3003", repo.selectedAccountId.value)
        assertEquals("test_tt_token_3", repo.getAccountById("tiktok_3003")?.accessToken)

        // Disconnect selected account and verify fallback
        repo.disconnectAccount("tiktok_3003")
        assertEquals(2, repo.accounts.value.size)
        assertEquals("instagram_2002", repo.selectedAccountId.value)

        // Disconnect remaining accounts
        repo.disconnectAccount("instagram_2002")
        repo.disconnectAccount("facebook_1001")
        assertTrue(repo.accounts.value.isEmpty())
        assertNull(repo.selectedAccountId.value)
    }

    @Test
    fun `oauth manager validates callback uri and rejects forged state`() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SocialAccountsRepository(context)
        val oauth = SocialOAuthManager(context, OkHttpClient(), repo)

        assertTrue(oauth.isOAuthCallbackUri(Uri.parse("vidora://oauth/callback/facebook?code=abc&state=xyz")))
        assertTrue(oauth.isOAuthCallbackUri(Uri.parse("vidora://oauth/callback/instagram?code=abc&state=xyz")))
        assertTrue(oauth.isOAuthCallbackUri(Uri.parse("vidora://oauth/callback/tiktok?code=abc&state=xyz")))
        assertFalse(oauth.isOAuthCallbackUri(Uri.parse("https://example.com/oauth/callback")))

        // Callback without an active PKCE session must fail safely
        val result = oauth.handleOAuthCallback(
            Uri.parse("vidora://oauth/callback/tiktok?code=forged_code&state=forged_state"),
        )
        assertTrue(result is SocialOAuthCallbackResult.Failed)
    }
}
