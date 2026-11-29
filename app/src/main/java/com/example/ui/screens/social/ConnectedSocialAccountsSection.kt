package com.example.ui.screens.social

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddLink
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.social.ConnectedSocialAccount
import com.example.data.social.SocialAccountPlatform
import com.example.data.social.SocialOAuthLaunchResult
import com.example.data.social.SocialPublisher
import com.example.ui.theme.LocalVidoraColors
import kotlinx.coroutines.launch

fun socialPlatformAccent(platform: SocialAccountPlatform): Color = when (platform) {
    SocialAccountPlatform.FACEBOOK -> Color(0xFF1877F2)
    SocialAccountPlatform.INSTAGRAM -> Color(0xFFE1306C)
    SocialAccountPlatform.TIKTOK -> Color(0xFF28E6B5)
}

fun socialPlatformIcon(platform: SocialAccountPlatform): ImageVector = when (platform) {
    SocialAccountPlatform.FACEBOOK -> Icons.Rounded.Public
    SocialAccountPlatform.INSTAGRAM -> Icons.Rounded.AutoAwesome
    SocialAccountPlatform.TIKTOK -> Icons.Rounded.Movie
}

@Composable
fun ConnectedSocialAccountsPanel(
    accounts: List<ConnectedSocialAccount>,
    selectedAccountId: String?,
    socialPublisher: SocialPublisher,
    allowDisconnect: Boolean,
    onSelectAccount: (String) -> Unit,
    onDisconnectAccount: (String) -> Unit,
    onFeedback: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val extColors = LocalVidoraColors.current
    val coroutineScope = rememberCoroutineScope()

    var showSetupGuide by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var manualPlatform by remember { mutableStateOf(SocialAccountPlatform.FACEBOOK) }
    var manualIdInput by remember { mutableStateOf("") }
    var manualTokenInput by remember { mutableStateOf("") }

    val secretsNeededFormat = stringResource(R.string.social_account_secrets_needed)
    val browserOpenedFormat = stringResource(R.string.social_account_oauth_browser_opened)
    val connectedSuccessFormat = stringResource(R.string.social_account_connected_success)

    val launchConnect: (SocialAccountPlatform) -> Unit = { platform ->
        coroutineScope.launch {
            when (val result = socialPublisher.oAuthManager.beginOAuthFlow(context, platform)) {
                is SocialOAuthLaunchResult.LaunchedBrowser -> {
                    onFeedback(String.format(browserOpenedFormat, platform.displayName))
                }
                is SocialOAuthLaunchResult.MissingCredentials -> {
                    showSetupGuide = true
                    onFeedback(
                        String.format(
                            secretsNeededFormat,
                            platform.requiredSecretsLabel,
                            platform.displayName,
                        ),
                    )
                }
                is SocialOAuthLaunchResult.Failed -> {
                    onFeedback(result.reason)
                }
            }
        }
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Connected accounts list (selectable for direct upload)
        if (accounts.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                accounts.forEach { account ->
                    val isSelected = account.id == selectedAccountId
                    val accent = socialPlatformAccent(account.platform)
                    Surface(
                        onClick = { onSelectAccount(account.id) },
                        shape = RoundedCornerShape(16.dp),
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        } else {
                            MaterialTheme.colorScheme.background.copy(alpha = 0.6f)
                        },
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) accent else extColors.subtleBorder.copy(alpha = 0.7f),
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("social_account_item_${account.id}"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = if (isSelected) {
                                    Icons.Rounded.CheckCircle
                                } else {
                                    Icons.Rounded.RadioButtonUnchecked
                                },
                                contentDescription = null,
                                tint = if (isSelected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp),
                            )

                            if (!account.avatarUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = account.avatarUrl,
                                    contentDescription = account.displayName,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape),
                                )
                            } else {
                                Surface(
                                    shape = CircleShape,
                                    color = accent.copy(alpha = 0.16f),
                                    modifier = Modifier.size(38.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = socialPlatformIcon(account.platform),
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier.size(20.dp),
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = account.displayName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    if (isSelected) {
                                        Surface(
                                            shape = RoundedCornerShape(6.dp),
                                            color = accent.copy(alpha = 0.18f),
                                        ) {
                                            Text(
                                                text = stringResource(R.string.social_account_selected_badge),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = accent,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = "${account.platform.displayName} · ${account.username}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            if (allowDisconnect) {
                                IconButton(
                                    onClick = { onDisconnectAccount(account.id) },
                                    modifier = Modifier.testTag("disconnect_social_${account.id}"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.LinkOff,
                                        contentDescription = stringResource(R.string.social_account_disconnect),
                                        tint = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Connect buttons for Facebook, Instagram, and TikTok
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SocialAccountPlatform.entries.forEach { platform ->
                val accent = socialPlatformAccent(platform)
                val connectedCount = accounts.count { it.platform == platform }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, extColors.subtleBorder.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = accent.copy(alpha = 0.16f),
                                modifier = Modifier.size(34.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = socialPlatformIcon(platform),
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }
                            Column {
                                Text(
                                    text = platform.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = if (connectedCount > 0) {
                                        stringResource(R.string.social_account_connected_badge)
                                    } else {
                                        stringResource(R.string.social_account_not_connected)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (connectedCount > 0) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }

                        FilledTonalButton(
                            onClick = { launchConnect(platform) },
                            shape = RoundedCornerShape(12.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("connect_social_${platform.id}"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AddLink,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.social_account_connect),
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
        }

        // Secure Manual Link Button (passing ID & Token securely encrypted with Android Keystore)
        FilledTonalButton(
            onClick = { showManualDialog = true },
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("manual_link_social_button"),
            shape = RoundedCornerShape(14.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.Lock,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.social_account_manual_link))
        }

        // Collapsible OAuth2 Redirect URI & Secrets setup details
        TextButton(
            onClick = { showSetupGuide = !showSetupGuide },
            contentPadding = PaddingValues(horizontal = 4.dp),
            modifier = Modifier.testTag("social_oauth_setup_toggle"),
        ) {
            Icon(
                imageVector = Icons.Rounded.Info,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(stringResource(R.string.social_oauth_setup_title))
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                imageVector = if (showSetupGuide) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
            )
        }

        AnimatedVisibility(visible = showSetupGuide) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
                    .padding(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.social_oauth_setup_body),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }

    if (showManualDialog) {
        AlertDialog(
            onDismissRequest = { showManualDialog = false },
            title = { Text(stringResource(R.string.social_account_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Tus credenciales se cifran localmente mediante Android Keystore (AES-256-GCM) para protegerlas contra accesos no autorizados.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = manualIdInput,
                        onValueChange = { manualIdInput = it },
                        label = { Text(stringResource(R.string.social_account_id_label)) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("manual_account_id_input"),
                    )
                    OutlinedTextField(
                        value = manualTokenInput,
                        onValueChange = { manualTokenInput = it },
                        label = { Text(stringResource(R.string.social_account_token_label)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("manual_account_token_input"),
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cleanId = manualIdInput.trim()
                        val cleanToken = manualTokenInput.trim()
                        if (cleanId.isNotBlank() && cleanToken.isNotBlank()) {
                            val account = ConnectedSocialAccount(
                                id = "manual_${manualPlatform.id}_$cleanId",
                                platform = manualPlatform,
                                accountId = cleanId,
                                displayName = "${manualPlatform.displayName} ($cleanId)",
                                username = "@page_$cleanId",
                                accountTypeLabel = "Secure Page",
                                accessToken = cleanToken,
                                connectedAtEpochMs = System.currentTimeMillis(),
                            )
                            coroutineScope.launch {
                                socialPublisher.accountsRepository.upsertAccounts(listOf(account))
                                showManualDialog = false
                                manualIdInput = ""
                                manualTokenInput = ""
                                onFeedback(String.format(connectedSuccessFormat, manualPlatform.displayName, 1))
                            }
                        }
                    },
                    modifier = Modifier.testTag("manual_account_save_button"),
                ) {
                    Text(stringResource(R.string.social_account_dialog_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) {
                    Text(stringResource(R.string.btn_cancel_dialog))
                }
            },
        )
    }
}
