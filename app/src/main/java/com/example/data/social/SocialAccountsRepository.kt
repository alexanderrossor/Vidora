package com.example.data.social

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists OAuth-connected Facebook, Instagram, and TikTok accounts locally with
 * Android Keystore-encrypted access/refresh tokens and tracks the selected target account.
 */
class SocialAccountsRepository(
    context: Context,
    private val tokenVault: SocialTokenVault = SocialTokenVault(),
) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val mutex = Mutex()

    private val _accounts = MutableStateFlow(loadAccounts())
    val accounts: StateFlow<List<ConnectedSocialAccount>> = _accounts.asStateFlow()

    private val _selectedAccountId = MutableStateFlow(loadSelectedAccountId(_accounts.value))
    val selectedAccountId: StateFlow<String?> = _selectedAccountId.asStateFlow()

    suspend fun upsertAccounts(newAccounts: List<ConnectedSocialAccount>) = withContext(Dispatchers.IO) {
        if (newAccounts.isEmpty()) return@withContext
        mutex.withLock {
            val byId = _accounts.value.associateBy { it.id }.toMutableMap()
            newAccounts.forEach { account ->
                byId[account.id] = account
            }
            val merged = byId.values.sortedByDescending { it.connectedAtEpochMs }
            persistAccounts(merged)
            _accounts.value = merged

            val currentSelected = _selectedAccountId.value
            val resolvedSelection = if (currentSelected != null && merged.any { it.id == currentSelected }) {
                currentSelected
            } else {
                newAccounts.first().id
            }
            prefs.edit().putString(KEY_SELECTED_ACCOUNT_ID, resolvedSelection).apply()
            _selectedAccountId.value = resolvedSelection
        }
    }

    suspend fun selectAccount(accountId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (_accounts.value.any { it.id == accountId }) {
                prefs.edit().putString(KEY_SELECTED_ACCOUNT_ID, accountId).apply()
                _selectedAccountId.value = accountId
            }
        }
    }

    suspend fun disconnectAccount(accountId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val remaining = _accounts.value.filterNot { it.id == accountId }
            persistAccounts(remaining)
            _accounts.value = remaining

            val nextSelected = when {
                _selectedAccountId.value != accountId -> _selectedAccountId.value
                remaining.isNotEmpty() -> remaining.first().id
                else -> null
            }
            if (nextSelected != null) {
                prefs.edit().putString(KEY_SELECTED_ACCOUNT_ID, nextSelected).apply()
            } else {
                prefs.edit().remove(KEY_SELECTED_ACCOUNT_ID).apply()
            }
            _selectedAccountId.value = nextSelected
        }
    }

    fun getAccountById(accountId: String?): ConnectedSocialAccount? {
        if (accountId.isNullOrBlank()) return null
        return _accounts.value.firstOrNull { it.id == accountId }
    }

    private fun loadSelectedAccountId(loaded: List<ConnectedSocialAccount>): String? {
        val stored = prefs.getString(KEY_SELECTED_ACCOUNT_ID, null)
        return when {
            stored != null && loaded.any { it.id == stored } -> stored
            loaded.isNotEmpty() -> loaded.first().id
            else -> null
        }
    }

    private fun loadAccounts(): List<ConnectedSocialAccount> {
        val raw = prefs.getString(KEY_ACCOUNTS_JSON, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val platform = SocialAccountPlatform.fromId(obj.optString("platform")) ?: continue
                    val accessToken = tokenVault.decrypt(obj.optString("accessTokenEnc"))
                    if (accessToken.isBlank()) continue
                    val refreshEnc = obj.optString("refreshTokenEnc")
                    val refreshToken = if (refreshEnc.isNotBlank()) {
                        tokenVault.decrypt(refreshEnc).takeIf { it.isNotBlank() }
                    } else null
                    add(
                        ConnectedSocialAccount(
                            id = obj.optString("id"),
                            platform = platform,
                            accountId = obj.optString("accountId"),
                            displayName = obj.optString("displayName"),
                            username = obj.optString("username"),
                            avatarUrl = obj.optString("avatarUrl").takeIf { it.isNotBlank() },
                            accountTypeLabel = obj.optString("accountTypeLabel"),
                            accessToken = accessToken,
                            refreshToken = refreshToken,
                            expiresAtEpochMs = if (obj.has("expiresAtEpochMs")) {
                                obj.optLong("expiresAtEpochMs").takeIf { it > 0L }
                            } else null,
                            connectedAtEpochMs = obj.optLong("connectedAtEpochMs", System.currentTimeMillis()),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persistAccounts(accounts: List<ConnectedSocialAccount>) {
        val array = JSONArray()
        accounts.forEach { acc ->
            array.put(
                JSONObject().apply {
                    put("id", acc.id)
                    put("platform", acc.platform.id)
                    put("accountId", acc.accountId)
                    put("displayName", acc.displayName)
                    put("username", acc.username)
                    if (!acc.avatarUrl.isNullOrBlank()) put("avatarUrl", acc.avatarUrl)
                    put("accountTypeLabel", acc.accountTypeLabel)
                    put("accessTokenEnc", tokenVault.encrypt(acc.accessToken))
                    if (!acc.refreshToken.isNullOrBlank()) {
                        put("refreshTokenEnc", tokenVault.encrypt(acc.refreshToken))
                    }
                    acc.expiresAtEpochMs?.let { put("expiresAtEpochMs", it) }
                    put("connectedAtEpochMs", acc.connectedAtEpochMs)
                },
            )
        }
        prefs.edit().putString(KEY_ACCOUNTS_JSON, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "vidora_connected_social_accounts"
        private const val KEY_ACCOUNTS_JSON = "accounts_json"
        private const val KEY_SELECTED_ACCOUNT_ID = "selected_account_id"
    }
}
