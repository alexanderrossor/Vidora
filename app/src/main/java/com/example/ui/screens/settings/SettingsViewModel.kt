package com.example.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.firebase.UserProfile
import com.example.data.local.LocalStudioRepository
import com.example.data.preferences.AppLanguage
import com.example.data.preferences.ThemeMode
import com.example.data.preferences.UserPreferences
import com.example.data.remote.BackendHealthResult
import com.example.data.remote.UrlSecurityValidator
import com.example.data.remote.UrlValidationResult
import com.example.data.repository.VidoraRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed class ConnectionTestUiState {
    data object Idle : ConnectionTestUiState()
    data object Testing : ConnectionTestUiState()
    data class Connected(val latencyMs: Long) : ConnectionTestUiState()
    data class Failed(val reason: String) : ConnectionTestUiState()
}

data class BackendEditorState(
    val baseUrlInput: String = "",
    val tokenInput: String = "",
    val hasSyncedFromPrefs: Boolean = false,
    val validationError: Boolean = false,
    val testState: ConnectionTestUiState = ConnectionTestUiState.Idle,
)

class SettingsViewModel(
    private val repository: VidoraRepository,
    private val studioRepository: LocalStudioRepository,
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = repository.preferences
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = UserPreferences(),
        )

    val userProfile: StateFlow<UserProfile?> = studioRepository.observeUserProfile()
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = null,
        )

    private val _backendEditor = MutableStateFlow(BackendEditorState())
    val backendEditor: StateFlow<BackendEditorState> = _backendEditor.asStateFlow()

    init {
        viewModelScope.launch {
            repository.preferences.collect { prefs ->
                _backendEditor.update { current ->
                    if (!current.hasSyncedFromPrefs) {
                        current.copy(
                            baseUrlInput = prefs.backendBaseUrl,
                            tokenInput = prefs.backendAuthToken,
                            hasSyncedFromPrefs = true,
                        )
                    } else {
                        current
                    }
                }
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { repository.setThemeMode(mode) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch { repository.setLanguage(language) }
    }

    fun setWifiOnly(enabled: Boolean) {
        viewModelScope.launch { repository.setWifiOnlyDownloads(enabled) }
    }

    fun updateSocialPermissions(
        allowTikTok: Boolean,
        allowInstagram: Boolean,
        allowFacebook: Boolean,
        autoCopyCaption: Boolean,
        onSaved: (() -> Unit)? = null,
    ) {
        viewModelScope.launch {
            val res = studioRepository.updateSocialPermissions(
                allowTikTokShare = allowTikTok,
                allowInstagramShare = allowInstagram,
                allowFacebookShare = allowFacebook,
                autoCopyCaption = autoCopyCaption,
            )
            if (res.isSuccess) {
                onSaved?.invoke()
            }
        }
    }

    fun onBackendUrlChanged(value: String) {
        _backendEditor.update {
            it.copy(
                baseUrlInput = value,
                validationError = false,
                testState = ConnectionTestUiState.Idle,
            )
        }
    }

    fun onBackendTokenChanged(value: String) {
        _backendEditor.update {
            it.copy(
                tokenInput = value,
                testState = ConnectionTestUiState.Idle,
            )
        }
    }

    fun saveBackendConfig(onSaved: () -> Unit) {
        val rawUrl = _backendEditor.value.baseUrlInput.trim()
        val token = _backendEditor.value.tokenInput.trim()
        if (rawUrl.isEmpty()) {
            clearBackendConfig(onSaved)
            return
        }
        val validation = UrlSecurityValidator.validateBackendBaseUrl(rawUrl)
        if (validation !is UrlValidationResult.Valid) {
            _backendEditor.update { it.copy(validationError = true) }
            return
        }

        viewModelScope.launch {
            repository.setBackendConfig(validation.normalizedUrl, token)
            _backendEditor.update {
                it.copy(
                    baseUrlInput = validation.normalizedUrl,
                    validationError = false,
                )
            }
            onSaved()
        }
    }

    fun clearBackendConfig(onCleared: () -> Unit) {
        viewModelScope.launch {
            repository.clearBackendConfig()
            _backendEditor.update {
                it.copy(
                    baseUrlInput = "",
                    tokenInput = "",
                    validationError = false,
                    testState = ConnectionTestUiState.Idle,
                )
            }
            onCleared()
        }
    }

    fun testBackendConnection() {
        val rawUrl = _backendEditor.value.baseUrlInput.trim()
        val token = _backendEditor.value.tokenInput.trim()
        val validation = UrlSecurityValidator.validateBackendBaseUrl(rawUrl)
        if (validation !is UrlValidationResult.Valid) {
            _backendEditor.update { it.copy(validationError = true) }
            return
        }
        viewModelScope.launch {
            _backendEditor.update { it.copy(testState = ConnectionTestUiState.Testing) }
            when (val result = repository.testBackendConnection(validation.normalizedUrl, token)) {
                is BackendHealthResult.Connected -> {
                    _backendEditor.update {
                        it.copy(testState = ConnectionTestUiState.Connected(result.latencyMs))
                    }
                }
                is BackendHealthResult.Failed -> {
                    _backendEditor.update {
                        it.copy(testState = ConnectionTestUiState.Failed(result.reason))
                    }
                }
            }
        }
    }

    companion object {
        fun factory(
            repository: VidoraRepository,
            studioRepository: LocalStudioRepository,
        ): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return SettingsViewModel(repository, studioRepository) as T
                }
            }
    }
}
