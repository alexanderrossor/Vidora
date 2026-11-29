package com.example

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.data.firebase.configureAppCheck
import com.example.data.preferences.ThemeMode
import com.example.data.preferences.UserPreferences
import com.example.data.social.SocialOAuthCallbackResult
import com.example.ui.navigation.VidoraApp
import com.example.ui.theme.VidoraTheme
import kotlinx.coroutines.launch
import java.util.Locale

private class LocalizedActivityContextWrapper(
    activity: ComponentActivity,
    private val localizedContext: Context,
) : ContextWrapper(activity) {
    override fun getResources(): Resources = localizedContext.resources
    override fun getAssets(): AssetManager = localizedContext.assets
}

class MainActivity : ComponentActivity() {

    private val sharedIncomingUrl = mutableStateOf<String?>(null)
    private val oauthFeedbackMessage = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // CRITICAL: Configure Firebase App Check before any Firebase AI Logic call.
        configureAppCheck(this, intent)

        enableEdgeToEdge()
        val appContainer = (application as VidoraApplication).container
        handleIncomingIntent(intent, appContainer)

        setContent {
            val prefs by appContainer.repository.preferences.collectAsStateWithLifecycle(
                initialValue = UserPreferences(),
            )
            val systemDark = isSystemInDarkTheme()
            val isDarkTheme = when (prefs.themeMode) {
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
                ThemeMode.SYSTEM -> systemDark
            }

            LaunchedEffect(isDarkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT,
                        )
                    },
                    navigationBarStyle = if (isDarkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT,
                        )
                    },
                )
            }

            // Wrap MainActivity so localized resources update instantaneously while preserving
            // ActivityResultRegistryOwner, OnBackPressedDispatcherOwner, and Activity delegation.
            val baseConfig = LocalConfiguration.current
            val (localizedConfig, localizedWrapper) = remember(prefs.language, baseConfig) {
                val locale = Locale.forLanguageTag(prefs.language.languageTag)
                Locale.setDefault(locale)
                val updatedConfig = Configuration(baseConfig).apply {
                    setLocale(locale)
                }
                val configContext = createConfigurationContext(updatedConfig)
                updatedConfig to LocalizedActivityContextWrapper(this@MainActivity, configContext)
            }

            CompositionLocalProvider(
                LocalConfiguration provides localizedConfig,
                LocalContext provides localizedWrapper,
                LocalActivityResultRegistryOwner provides this@MainActivity,
                LocalOnBackPressedDispatcherOwner provides this@MainActivity,
            ) {
                VidoraTheme(darkTheme = isDarkTheme) {
                    VidoraApp(
                        repository = appContainer.repository,
                        studioRepository = appContainer.studioRepository,
                        aiService = appContainer.viralClipAiService,
                        clipTrimmer = appContainer.clipTrimmer,
                        socialPublisher = appContainer.socialPublisher,
                        isDarkTheme = isDarkTheme,
                        languageTag = prefs.language.languageTag,
                        incomingSharedUrl = sharedIncomingUrl.value,
                        onConsumedSharedUrl = { sharedIncomingUrl.value = null },
                        oauthFeedbackMessage = oauthFeedbackMessage.value,
                        onConsumedOAuthFeedback = { oauthFeedbackMessage.value = null },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val appContainer = (application as VidoraApplication).container
        handleIncomingIntent(intent, appContainer)
    }

    private fun handleIncomingIntent(intent: Intent?, appContainer: AppContainer) {
        if (intent == null) return
        val dataUri = intent.data
        if (intent.action == Intent.ACTION_VIEW && appContainer.socialOAuthManager.isOAuthCallbackUri(dataUri)) {
            val callbackUri = dataUri ?: return
            lifecycleScope.launch {
                when (val result = appContainer.socialOAuthManager.handleOAuthCallback(callbackUri)) {
                    is SocialOAuthCallbackResult.Connected -> {
                        oauthFeedbackMessage.value = getString(
                            R.string.social_account_connected_success,
                            result.platform.displayName,
                            result.accounts.size,
                        )
                    }
                    is SocialOAuthCallbackResult.Failed -> {
                        oauthFeedbackMessage.value = getString(
                            R.string.social_account_oauth_error,
                            result.reason,
                        )
                    }
                }
            }
            return
        }
        extractSharedUrl(intent)
    }

    private fun extractSharedUrl(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
            if (!text.isNullOrEmpty()) {
                val extracted = Regex("https?://\\S+").find(text)?.value ?: text
                sharedIncomingUrl.value = extracted
            }
        }
    }
}
