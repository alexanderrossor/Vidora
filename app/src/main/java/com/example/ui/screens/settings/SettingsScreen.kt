package com.example.ui.screens.settings

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GppGood
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.SettingsBrightness
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.preferences.AppLanguage
import com.example.data.preferences.ThemeMode
import com.example.ui.theme.LocalVidoraColors

import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Public
import androidx.compose.runtime.rememberCoroutineScope
import com.example.data.social.SocialPublisher
import com.example.ui.screens.social.ConnectedSocialAccountsPanel
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    socialPublisher: SocialPublisher,
    onShowSnackbar: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val prefs by viewModel.preferences.collectAsStateWithLifecycle()
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val backendEditor by viewModel.backendEditor.collectAsStateWithLifecycle()
    val connectedAccounts by socialPublisher.accountsRepository.accounts.collectAsStateWithLifecycle()
    val selectedAccountId by socialPublisher.accountsRepository.selectedAccountId.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    val extColors = LocalVidoraColors.current

    var showToken by remember { mutableStateOf(false) }
    var showContract by remember { mutableStateOf(false) }

    val backendSavedMsg = stringResource(R.string.settings_backend_saved)
    val socialUpdatedMsg = stringResource(R.string.social_permission_updated)
    val accountDisconnectedMsg = stringResource(R.string.social_account_disconnected)

    val allowTikTok = userProfile?.allowTikTokShare ?: false
    val allowInstagram = userProfile?.allowInstagramShare ?: false
    val allowFacebook = userProfile?.allowFacebookShare ?: false
    val autoCopyCaption = userProfile?.autoCopyCaption ?: true

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            item {
                Text(
                    text = stringResource(R.string.settings_title),
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }

            // Section 0: Connected Social Accounts (Facebook, Instagram, TikTok)
            item {
                SettingsSectionCard(title = stringResource(R.string.social_accounts_section_title)) {
                    Text(
                        text = stringResource(R.string.social_accounts_section_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ConnectedSocialAccountsPanel(
                        accounts = connectedAccounts,
                        selectedAccountId = selectedAccountId,
                        socialPublisher = socialPublisher,
                        allowDisconnect = true,
                        onSelectAccount = { id ->
                            coroutineScope.launch {
                                socialPublisher.accountsRepository.selectAccount(id)
                            }
                        },
                        onDisconnectAccount = { id ->
                            coroutineScope.launch {
                                socialPublisher.accountsRepository.disconnectAccount(id)
                                onShowSnackbar(accountDisconnectedMsg)
                            }
                        },
                        onFeedback = onShowSnackbar,
                    )
                }
            }

            // Section 1: Social Publishing Permissions
            item {
                SettingsSectionCard(title = stringResource(R.string.settings_section_social)) {
                    Text(
                        text = stringResource(R.string.settings_social_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    SocialPermissionSettingRow(
                        icon = Icons.Rounded.Movie,
                        label = stringResource(R.string.settings_allow_tiktok),
                        checked = allowTikTok,
                        tag = "settings_switch_tiktok",
                        onCheckedChange = { enabled ->
                            viewModel.updateSocialPermissions(
                                allowTikTok = enabled,
                                allowInstagram = allowInstagram,
                                allowFacebook = allowFacebook,
                                autoCopyCaption = autoCopyCaption,
                                onSaved = { onShowSnackbar(socialUpdatedMsg) },
                            )
                        },
                    )
                    HorizontalDivider(color = extColors.subtleBorder.copy(alpha = 0.4f))
                    SocialPermissionSettingRow(
                        icon = Icons.Rounded.AutoAwesome,
                        label = stringResource(R.string.settings_allow_instagram),
                        checked = allowInstagram,
                        tag = "settings_switch_instagram",
                        onCheckedChange = { enabled ->
                            viewModel.updateSocialPermissions(
                                allowTikTok = allowTikTok,
                                allowInstagram = enabled,
                                allowFacebook = allowFacebook,
                                autoCopyCaption = autoCopyCaption,
                                onSaved = { onShowSnackbar(socialUpdatedMsg) },
                            )
                        },
                    )
                    HorizontalDivider(color = extColors.subtleBorder.copy(alpha = 0.4f))
                    SocialPermissionSettingRow(
                        icon = Icons.Rounded.Public,
                        label = stringResource(R.string.settings_allow_facebook),
                        checked = allowFacebook,
                        tag = "settings_switch_facebook",
                        onCheckedChange = { enabled ->
                            viewModel.updateSocialPermissions(
                                allowTikTok = allowTikTok,
                                allowInstagram = allowInstagram,
                                allowFacebook = enabled,
                                autoCopyCaption = autoCopyCaption,
                                onSaved = { onShowSnackbar(socialUpdatedMsg) },
                            )
                        },
                    )
                    HorizontalDivider(color = extColors.subtleBorder.copy(alpha = 0.4f))
                    SocialPermissionSettingRow(
                        icon = Icons.Rounded.ContentCopy,
                        label = stringResource(R.string.social_auto_copy_title),
                        checked = autoCopyCaption,
                        tag = "settings_switch_autocopy",
                        onCheckedChange = { enabled ->
                            viewModel.updateSocialPermissions(
                                allowTikTok = allowTikTok,
                                allowInstagram = allowInstagram,
                                allowFacebook = allowFacebook,
                                autoCopyCaption = enabled,
                                onSaved = { onShowSnackbar(socialUpdatedMsg) },
                            )
                        },
                    )
                }
            }

            // Section 1: Appearance & Language
            item {
                SettingsSectionCard(title = stringResource(R.string.settings_section_appearance)) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.settings_theme_label),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("theme_selector_row"),
                        ) {
                            val themeOptions = listOf(
                                ThemeMode.DARK to Pair(stringResource(R.string.theme_dark), Icons.Rounded.DarkMode),
                                ThemeMode.LIGHT to Pair(stringResource(R.string.theme_light), Icons.Rounded.LightMode),
                                ThemeMode.SYSTEM to Pair(stringResource(R.string.theme_system), Icons.Rounded.SettingsBrightness),
                            )
                            themeOptions.forEachIndexed { index, (mode, meta) ->
                                SegmentedButton(
                                    selected = prefs.themeMode == mode,
                                    onClick = { viewModel.setThemeMode(mode) },
                                    shape = SegmentedButtonDefaults.itemShape(index, themeOptions.size),
                                    modifier = Modifier.testTag("theme_option_${mode.name.lowercase()}"),
                                    colors = SegmentedButtonDefaults.colors(
                                        activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        activeContentColor = MaterialTheme.colorScheme.primary,
                                    ),
                                    icon = {
                                        Icon(
                                            imageVector = meta.second,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
                                ) {
                                    Text(meta.first, maxLines = 1)
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = extColors.subtleBorder.copy(alpha = 0.5f))

                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Language,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.settings_language_label),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        SingleChoiceSegmentedButtonRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("language_selector_row"),
                        ) {
                            val langOptions = listOf(
                                AppLanguage.SPANISH to stringResource(R.string.language_spanish),
                                AppLanguage.ENGLISH to stringResource(R.string.language_english),
                            )
                            langOptions.forEachIndexed { index, (lang, label) ->
                                SegmentedButton(
                                    selected = prefs.language == lang,
                                    onClick = { viewModel.setLanguage(lang) },
                                    shape = SegmentedButtonDefaults.itemShape(index, langOptions.size),
                                    modifier = Modifier.testTag("language_option_${lang.languageTag}"),
                                    colors = SegmentedButtonDefaults.colors(
                                        activeContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                        activeContentColor = MaterialTheme.colorScheme.primary,
                                    ),
                                ) {
                                    Text(label)
                                }
                            }
                        }
                    }
                }
            }

            // Section 2: Downloads & Storage
            item {
                SettingsSectionCard(title = stringResource(R.string.settings_section_downloads)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Wifi,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(R.string.settings_wifi_only_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = stringResource(R.string.settings_wifi_only_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(10.dp))
                        Switch(
                            checked = prefs.wifiOnlyDownloads,
                            onCheckedChange = viewModel::setWifiOnly,
                            modifier = Modifier.testTag("wifi_only_switch"),
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                            ),
                        )
                    }

                    HorizontalDivider(color = extColors.subtleBorder.copy(alpha = 0.5f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = stringResource(R.string.settings_storage_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    stringResource(R.string.settings_storage_mediastore)
                                } else {
                                    stringResource(R.string.settings_storage_legacy)
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Section 3: Configurable Authorized Backend Server
            item {
                SettingsSectionCard(title = stringResource(R.string.settings_section_backend)) {
                    Text(
                        text = stringResource(R.string.settings_backend_description),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    OutlinedTextField(
                        value = backendEditor.baseUrlInput,
                        onValueChange = viewModel::onBackendUrlChanged,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("backend_url_input"),
                        label = { Text(stringResource(R.string.settings_backend_url_label)) },
                        placeholder = { Text(stringResource(R.string.settings_backend_url_placeholder)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Dns,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        isError = backendEditor.validationError,
                        supportingText = if (backendEditor.validationError) {
                            { Text(stringResource(R.string.settings_backend_invalid_url)) }
                        } else null,
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = extColors.subtleBorder,
                        ),
                    )

                    OutlinedTextField(
                        value = backendEditor.tokenInput,
                        onValueChange = viewModel::onBackendTokenChanged,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("backend_token_input"),
                        label = { Text(stringResource(R.string.settings_backend_token_label)) },
                        placeholder = { Text(stringResource(R.string.settings_backend_token_placeholder)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Key,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        },
                        trailingIcon = {
                            IconButton(onClick = { showToken = !showToken }) {
                                Icon(
                                    imageVector = if (showToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = null,
                                )
                            }
                        },
                        visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            unfocusedBorderColor = extColors.subtleBorder,
                        ),
                    )

                    // Live connection test status
                    when (val test = backendEditor.testState) {
                        ConnectionTestUiState.Idle -> Unit
                        ConnectionTestUiState.Testing -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = stringResource(R.string.settings_backend_testing),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        is ConnectionTestUiState.Connected -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = stringResource(R.string.settings_backend_connected, test.latencyMs),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }

                        is ConnectionTestUiState.Failed -> {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = stringResource(R.string.settings_backend_failed, test.reason),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                viewModel.saveBackendConfig { onShowSnackbar(backendSavedMsg) }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("save_backend_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            ),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CloudDone,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.settings_backend_save))
                        }

                        FilledTonalButton(
                            onClick = viewModel::testBackendConnection,
                            enabled = backendEditor.baseUrlInput.isNotBlank() &&
                                backendEditor.testState !is ConnectionTestUiState.Testing,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("test_backend_button"),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(stringResource(R.string.settings_backend_test))
                        }
                    }

                    if (prefs.backendBaseUrl.isNotBlank()) {
                        OutlinedButton(
                            onClick = {
                                viewModel.clearBackendConfig { onShowSnackbar(backendSavedMsg) }
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("clear_backend_button"),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Text(stringResource(R.string.settings_backend_clear))
                        }
                    }

                    // Collapsible API Contract Docs
                    TextButton(
                        onClick = { showContract = !showContract },
                        contentPadding = PaddingValues(horizontal = 4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Code,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.settings_backend_contract_title))
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = if (showContract) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    AnimatedVisibility(visible = showContract) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                                .padding(12.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.settings_backend_contract_body),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }

            // Section 4: Legal, Copyright & Google Play Compliance
            item {
                SettingsSectionCard(title = stringResource(R.string.settings_section_legal)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GppGood,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.legal_notice_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.legal_notice_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    HorizontalDivider(color = extColors.subtleBorder.copy(alpha = 0.5f))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = stringResource(R.string.legal_privacy_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.legal_privacy_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun SettingsSectionCard(
    title: String,
    content: @Composable () -> Unit,
) {
    val extColors = LocalVidoraColors.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, extColors.subtleBorder.copy(alpha = 0.7f)),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                content()
            }
        }
    }
}

@Composable
private fun SocialPermissionSettingRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    checked: Boolean,
    tag: String,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(tag),
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
            ),
        )
    }
}
