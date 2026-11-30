package com.example.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM,
}

enum class AppLanguage(val languageTag: String) {
    SPANISH("es"),
    ENGLISH("en"),
}

data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val language: AppLanguage = AppLanguage.SPANISH,
    val backendBaseUrl: String = "",
    val backendAuthToken: String = "",
    val wifiOnlyDownloads: Boolean = false,
)

private val Context.vidoraDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "vidora_user_preferences",
)

class UserPreferencesRepository(private val context: Context) {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val APP_LANGUAGE = stringPreferencesKey("app_language")
        val BACKEND_BASE_URL = stringPreferencesKey("backend_base_url")
        val BACKEND_AUTH_TOKEN = stringPreferencesKey("backend_auth_token")
        val WIFI_ONLY_DOWNLOADS = booleanPreferencesKey("wifi_only_downloads")
    }

    val preferencesFlow: Flow<UserPreferences> = context.vidoraDataStore.data.map { prefs ->
        UserPreferences(
            themeMode = prefs[Keys.THEME_MODE]
                ?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() }
                ?: ThemeMode.DARK,
            language = prefs[Keys.APP_LANGUAGE]
                ?.let { runCatching { AppLanguage.valueOf(it) }.getOrNull() }
                ?: AppLanguage.SPANISH,
            backendBaseUrl = prefs[Keys.BACKEND_BASE_URL]?.takeIf { it.isNotBlank() } ?: "https://vidora-syco.onrender.com",
            backendAuthToken = prefs[Keys.BACKEND_AUTH_TOKEN].orEmpty(),
            wifiOnlyDownloads = prefs[Keys.WIFI_ONLY_DOWNLOADS] ?: false,
        )
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.vidoraDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.vidoraDataStore.edit { it[Keys.APP_LANGUAGE] = language.name }
    }

    suspend fun setWifiOnlyDownloads(enabled: Boolean) {
        context.vidoraDataStore.edit { it[Keys.WIFI_ONLY_DOWNLOADS] = enabled }
    }

    suspend fun setBackendConfig(baseUrl: String, authToken: String) {
        context.vidoraDataStore.edit {
            it[Keys.BACKEND_BASE_URL] = baseUrl.trim()
            it[Keys.BACKEND_AUTH_TOKEN] = authToken.trim()
        }
    }

    suspend fun clearBackendConfig() {
        context.vidoraDataStore.edit {
            it.remove(Keys.BACKEND_BASE_URL)
            it.remove(Keys.BACKEND_AUTH_TOKEN)
        }
    }
}
