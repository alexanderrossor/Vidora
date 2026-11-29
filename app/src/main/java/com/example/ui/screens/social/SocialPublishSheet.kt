package com.example.ui.screens.social

import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.firebase.UserProfile
import com.example.data.social.SocialDirectUploadState
import com.example.data.social.SocialPlatform
import com.example.data.social.SocialPublishOutcome
import com.example.data.social.SocialPublisher
import com.example.ui.theme.LocalVidoraColors
import kotlinx.coroutines.launch

data class SocialPublishRequest(
    val videoUri: Uri,
    val videoTitle: String,
    val mimeType: String = "video/mp4",
    val initialCaption: String = "",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SocialPublishSheet(
    request: SocialPublishRequest,
    userProfile: UserProfile?,
    socialPublisher: SocialPublisher,
    onUpdatePermissions: (
        allowTikTok: Boolean,
        allowInstagram: Boolean,
        allowFacebook: Boolean,
        autoCopyCaption: Boolean,
    ) -> Unit,
    onDismiss: () -> Unit,
    onFeedback: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val context = LocalContext.current
    val extColors = LocalVidoraColors.current
    val coroutineScope = rememberCoroutineScope()

    var captionText by remember(request) {
        mutableStateOf(request.initialCaption.ifBlank { request.videoTitle })
    }
    var uploadState by remember(request) {
        mutableStateOf<SocialDirectUploadState>(SocialDirectUploadState.Idle)
    }

    val connectedAccounts by socialPublisher.accountsRepository.accounts.collectAsStateWithLifecycle()
    val selectedAccountId by socialPublisher.accountsRepository.selectedAccountId.collectAsStateWithLifecycle()
    val selectedAccount = remember(connectedAccounts, selectedAccountId) {
        connectedAccounts.firstOrNull { it.id == selectedAccountId } ?: connectedAccounts.firstOrNull()
    }

    val allowTikTok = userProfile?.allowTikTokShare ?: false
    val allowInstagram = userProfile?.allowInstagramShare ?: false
    val allowFacebook = userProfile?.allowFacebookShare ?: false
    val autoCopyCaption = userProfile?.autoCopyCaption ?: true

    val tiktokInstalled = remember(socialPublisher) { socialPublisher.isInstalled(SocialPlatform.TIKTOK) }
    val instagramInstalled = remember(socialPublisher) { socialPublisher.isInstalled(SocialPlatform.INSTAGRAM_REELS) }
    val facebookInstalled = remember(socialPublisher) { socialPublisher.isInstalled(SocialPlatform.FACEBOOK) }

    val chooserTitle = stringResource(R.string.share_chooser_title)
    val blockedFormat = stringResource(R.string.social_permission_blocked)
    val openedFormat = stringResource(R.string.social_launched_app)
    val copiedOpenedFormat = stringResource(R.string.social_launched_copied)
    val fallbackFormat = stringResource(R.string.social_launched_fallback)
    val uploadSuccessFormat = stringResource(R.string.social_direct_upload_success)
    val uploadErrorFormat = stringResource(R.string.social_direct_upload_error)
    val disconnectedMsg = stringResource(R.string.social_account_disconnected)

    val launchPlatform: (SocialPlatform, Boolean) -> Unit = { platform, allowed ->
        if (!allowed) {
            onFeedback(String.format(blockedFormat, platform.displayName))
        } else {
            when (
                val outcome = socialPublisher.publishVideo(
                    activityContext = context,
                    videoUri = request.videoUri,
                    mimeType = request.mimeType,
                    platform = platform,
                    captionText = captionText,
                    autoCopyCaption = autoCopyCaption,
                    chooserTitle = chooserTitle,
                )
            ) {
                is SocialPublishOutcome.OpenedTargetApp -> {
                    val msg = if (outcome.captionCopied) {
                        String.format(copiedOpenedFormat, outcome.platformName)
                    } else {
                        String.format(openedFormat, outcome.platformName)
                    }
                    onFeedback(msg)
                    onDismiss()
                }
                is SocialPublishOutcome.OpenedSystemFallback -> {
                    onFeedback(String.format(fallbackFormat, outcome.platformName))
                    onDismiss()
                }
                is SocialPublishOutcome.Failed -> {
                    onFeedback(outcome.reason)
                }
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.social_sheet_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = request.videoTitle,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.social_sheet_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Viral Caption & Hashtags Input
            OutlinedTextField(
                value = captionText,
                onValueChange = { captionText = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("social_caption_input"),
                label = { Text(stringResource(R.string.social_caption_label)) },
                placeholder = { Text(stringResource(R.string.social_caption_placeholder)) },
                minLines = 2,
                maxLines = 4,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = extColors.subtleBorder,
                ),
            )

            HorizontalDivider(color = extColors.subtleBorder.copy(alpha = 0.5f))

            // Section A: Direct API Upload to Selected Connected Account
            Text(
                text = stringResource(R.string.social_direct_upload_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )

            if (connectedAccounts.isEmpty()) {
                Text(
                    text = stringResource(R.string.social_direct_upload_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            ConnectedSocialAccountsPanel(
                accounts = connectedAccounts,
                selectedAccountId = selectedAccount?.id,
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
                        onFeedback(disconnectedMsg)
                    }
                },
                onFeedback = onFeedback,
            )

            // Direct Upload Progress / Error / Primary CTA
            when (val state = uploadState) {
                is SocialDirectUploadState.Uploading -> {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(
                                R.string.social_direct_uploading,
                                selectedAccount?.displayName ?: "",
                                state.progressPercent,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        LinearProgressIndicator(
                            progress = { state.progressPercent / 100f },
                            modifier = Modifier.fillMaxWidth(),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
                is SocialDirectUploadState.Failed -> {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                            )
                            Text(
                                text = String.format(uploadErrorFormat, state.reason),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }
                else -> Unit
            }

            AnimatedVisibility(visible = selectedAccount != null) {
                selectedAccount?.let { targetAccount ->
                    val isUploading = uploadState is SocialDirectUploadState.Uploading
                    Button(
                        onClick = {
                            if (!isUploading) {
                                coroutineScope.launch {
                                    uploadState = SocialDirectUploadState.Uploading(targetAccount.id, 0)
                                    val result = socialPublisher.directUploader.uploadToAccount(
                                        account = targetAccount,
                                        videoUri = request.videoUri,
                                        videoTitle = request.videoTitle,
                                        captionText = captionText,
                                        mimeType = request.mimeType,
                                        onProgress = { pct ->
                                            uploadState = SocialDirectUploadState.Uploading(targetAccount.id, pct)
                                        },
                                    )
                                    result.onSuccess { remoteId ->
                                        uploadState = SocialDirectUploadState.Success(
                                            accountName = targetAccount.displayName,
                                            platformName = targetAccount.platform.displayName,
                                            remoteId = remoteId,
                                        )
                                        onFeedback(
                                            String.format(
                                                uploadSuccessFormat,
                                                targetAccount.displayName,
                                                targetAccount.platform.displayName,
                                            ),
                                        )
                                        onDismiss()
                                    }.onFailure { err ->
                                        uploadState = SocialDirectUploadState.Failed(
                                            err.localizedMessage ?: "Upload error",
                                        )
                                    }
                                }
                            }
                        },
                        enabled = !isUploading,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("direct_upload_selected_account_button"),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudUpload,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(
                                R.string.social_direct_upload_btn,
                                targetAccount.displayName,
                                targetAccount.platform.displayName,
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            HorizontalDivider(color = extColors.subtleBorder.copy(alpha = 0.5f))

            // Section B: Quick Share via Installed Native Social Apps
            Text(
                text = stringResource(R.string.social_quick_share_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )

            // Auto-Copy Toggle
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCopy,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Column {
                            Text(
                                text = stringResource(R.string.social_auto_copy_title),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = stringResource(R.string.social_auto_copy_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Switch(
                        checked = autoCopyCaption,
                        onCheckedChange = { checked ->
                            onUpdatePermissions(allowTikTok, allowInstagram, allowFacebook, checked)
                        },
                        modifier = Modifier.testTag("social_auto_copy_switch"),
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                            checkedTrackColor = MaterialTheme.colorScheme.primary,
                        ),
                    )
                }
            }

            // TikTok Quick App Card
            SocialPlatformPublishCard(
                title = "TikTok",
                icon = Icons.Rounded.Movie,
                accentColor = Color(0xFF28E6B5),
                isInstalled = tiktokInstalled,
                permissionGranted = allowTikTok,
                onTogglePermission = { granted ->
                    onUpdatePermissions(granted, allowInstagram, allowFacebook, autoCopyCaption)
                },
                primaryButtonLabel = stringResource(R.string.social_publish_tiktok),
                onPrimaryClick = { launchPlatform(SocialPlatform.TIKTOK, allowTikTok) },
                switchTag = "permission_switch_tiktok",
                buttonTag = "publish_tiktok_button",
            )

            // Instagram Quick App Card (Reels/Feed + Stories)
            SocialPlatformPublishCard(
                title = "Instagram",
                icon = Icons.Rounded.AutoAwesome,
                accentColor = Color(0xFFE1306C),
                isInstalled = instagramInstalled,
                permissionGranted = allowInstagram,
                onTogglePermission = { granted ->
                    onUpdatePermissions(allowTikTok, granted, allowFacebook, autoCopyCaption)
                },
                primaryButtonLabel = stringResource(R.string.social_publish_instagram_reels),
                onPrimaryClick = { launchPlatform(SocialPlatform.INSTAGRAM_REELS, allowInstagram) },
                secondaryButtonLabel = stringResource(R.string.social_publish_instagram_story),
                onSecondaryClick = { launchPlatform(SocialPlatform.INSTAGRAM_STORY, allowInstagram) },
                switchTag = "permission_switch_instagram",
                buttonTag = "publish_instagram_button",
            )

            // Facebook Quick App Card
            SocialPlatformPublishCard(
                title = "Facebook",
                icon = Icons.Rounded.Public,
                accentColor = Color(0xFF1877F2),
                isInstalled = facebookInstalled,
                permissionGranted = allowFacebook,
                onTogglePermission = { granted ->
                    onUpdatePermissions(allowTikTok, allowInstagram, granted, autoCopyCaption)
                },
                primaryButtonLabel = stringResource(R.string.social_publish_facebook),
                onPrimaryClick = { launchPlatform(SocialPlatform.FACEBOOK, allowFacebook) },
                switchTag = "permission_switch_facebook",
                buttonTag = "publish_facebook_button",
            )

            // Universal Android Share Sheet Fallback
            OutlinedButton(
                onClick = {
                    socialPublisher.shareViaSystemChooser(
                        activityContext = context,
                        videoUri = request.videoUri,
                        mimeType = request.mimeType,
                        captionText = captionText,
                        chooserTitle = chooserTitle,
                    )
                    onDismiss()
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("publish_system_share_button"),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.social_publish_other))
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun SocialPlatformPublishCard(
    title: String,
    icon: ImageVector,
    accentColor: Color,
    isInstalled: Boolean,
    permissionGranted: Boolean,
    onTogglePermission: (Boolean) -> Unit,
    primaryButtonLabel: String,
    onPrimaryClick: () -> Unit,
    switchTag: String,
    buttonTag: String,
    secondaryButtonLabel: String? = null,
    onSecondaryClick: (() -> Unit)? = null,
) {
    val extColors = LocalVidoraColors.current

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.background.copy(alpha = 0.65f),
        border = BorderStroke(
            width = 1.dp,
            color = if (permissionGranted) accentColor.copy(alpha = 0.55f) else extColors.subtleBorder,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(22.dp),
                    )
                    Column {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(
                                    if (permissionGranted) {
                                        R.string.social_permission_granted
                                    } else {
                                        R.string.social_permission_required
                                    },
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (permissionGranted) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                            Text(
                                text = "·",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = stringResource(
                                    if (isInstalled) {
                                        R.string.social_app_installed
                                    } else {
                                        R.string.social_app_not_installed
                                    },
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Switch(
                    checked = permissionGranted,
                    onCheckedChange = onTogglePermission,
                    modifier = Modifier.testTag(switchTag),
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                    ),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onPrimaryClick,
                    enabled = permissionGranted,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag(buttonTag),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(
                        imageVector = if (permissionGranted) Icons.Rounded.CheckCircle else Icons.Rounded.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = primaryButtonLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                if (secondaryButtonLabel != null && onSecondaryClick != null) {
                    FilledTonalButton(
                        onClick = onSecondaryClick,
                        enabled = permissionGranted,
                        modifier = Modifier.height(48.dp),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.VideoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = secondaryButtonLabel,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
