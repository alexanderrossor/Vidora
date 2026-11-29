package com.example.ui.screens.clips

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.firebase.SavedViralClip
import com.example.data.social.SocialPublisher
import com.example.ui.components.MediaFormatters
import com.example.ui.screens.social.SocialPublishRequest
import com.example.ui.screens.social.SocialPublishSheet
import com.example.ui.theme.LocalVidoraColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ClipStudioScreen(
    viewModel: ClipStudioViewModel,
    socialPublisher: SocialPublisher,
    languageTag: String,
    onShowSnackbar: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val libraryVideos by viewModel.libraryVideos.collectAsStateWithLifecycle()
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val savedPresets by viewModel.savedPresets.collectAsStateWithLifecycle()
    val viralClips by viewModel.viralClips.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val extColors = LocalVidoraColors.current

    var showLibraryPicker by remember { mutableStateOf(false) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var presetNameInput by remember { mutableStateOf("") }
    var publishRequest by remember { mutableStateOf<SocialPublishRequest?>(null) }

    // Play-Policy-compliant zero-permission Android Photo Picker for videos
    val deviceVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.selectDeviceVideo(context, uri)
        }
    }

    val funnyPrompt = stringResource(R.string.clips_preset_funny_prompt)
    val dramaPrompt = stringResource(R.string.clips_preset_drama_prompt)
    val viralPrompt = stringResource(R.string.clips_preset_viral_prompt)

    val presetSavedMsg = stringResource(R.string.clips_preset_saved)
    val presetDeletedMsg = stringResource(R.string.clips_preset_deleted)
    val clipDeletedMsg = stringResource(R.string.clips_clip_deleted)
    val exportSuccessMsg = stringResource(R.string.clips_export_success)
    val exportNeedsSourceMsg = stringResource(R.string.clips_export_needs_source)
    val errorNoVideoMsg = stringResource(R.string.clips_error_no_video)
    val errorInstructionShortMsg = stringResource(R.string.clips_error_instruction_short)
    val errorExportFormat = stringResource(R.string.clips_error_export_failed)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // Header
            item {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.clips_title),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = stringResource(R.string.clips_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            // Step 1: Select Source Video Card
            item {
                Surface(
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, extColors.subtleBorder.copy(alpha = 0.7f)),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.clips_select_video_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        val source = state.selectedSource
                        if (source != null) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Movie,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = source.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (source.durationMs > 0L) {
                                            Text(
                                                text = MediaFormatters.formatDuration(source.durationMs),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = MaterialTheme.colorScheme.primary,
                                    ) {
                                        Text(
                                            text = stringResource(R.string.clips_selected_video_badge),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                        } else {
                            Text(
                                text = stringResource(R.string.clips_no_video_selected),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            FilledTonalButton(
                                onClick = { showLibraryPicker = true },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("clips_pick_library_button"),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.VideoLibrary,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.clips_pick_from_library),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    deviceVideoPicker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("clips_pick_device_button"),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FolderOpen,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.clips_pick_from_device),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        // YouTube Link Input & Direct Load
                        Spacer(modifier = Modifier.height(4.dp))
                        OutlinedTextField(
                            value = state.youtubeUrlInput,
                            onValueChange = viewModel::onYoutubeUrlChanged,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("clips_youtube_url_input"),
                            label = { Text(stringResource(R.string.clips_youtube_url_title)) },
                            placeholder = { Text(stringResource(R.string.clips_youtube_url_placeholder)) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                        )
                        Button(
                            onClick = {
                                viewModel.loadAndInspectYouTubeUrl(
                                    url = state.youtubeUrlInput,
                                    onLoaded = { onShowSnackbar("YouTube video loaded successfully for AI clips!") },
                                    onError = { err -> onShowSnackbar(err) },
                                )
                            },
                            enabled = !state.isInspectingUrl && state.youtubeUrlInput.isNotBlank(),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("clips_load_youtube_button"),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            ),
                        ) {
                            if (state.isInspectingUrl) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.clips_inspecting_url))
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.clips_btn_inspect_url))
                            }
                        }
                    }
                }
            }

            // Step 2: Capture Instructions Card
            item {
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
                        Text(
                            text = stringResource(R.string.clips_instructions_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )

                        // Quick Starter Presets
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AssistChip(
                                onClick = { viewModel.applyQuickInstruction(funnyPrompt) },
                                label = { Text(stringResource(R.string.clips_preset_funny)) },
                                modifier = Modifier.testTag("preset_chip_funny"),
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                ),
                            )
                            AssistChip(
                                onClick = { viewModel.applyQuickInstruction(dramaPrompt) },
                                label = { Text(stringResource(R.string.clips_preset_drama)) },
                                modifier = Modifier.testTag("preset_chip_drama"),
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                ),
                            )
                            AssistChip(
                                onClick = { viewModel.applyQuickInstruction(viralPrompt) },
                                label = { Text(stringResource(R.string.clips_preset_viral)) },
                                modifier = Modifier.testTag("preset_chip_viral"),
                                colors = AssistChipDefaults.assistChipColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                                ),
                            )
                        }

                        // Saved Cloud Presets
                        if (savedPresets.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = stringResource(R.string.clips_saved_presets_title),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    savedPresets.forEach { preset ->
                                        InputChip(
                                            selected = state.instructionText == preset.instruction,
                                            onClick = { viewModel.applyPreset(preset) },
                                            label = { Text(preset.name, maxLines = 1) },
                                            trailingIcon = {
                                                IconButton(
                                                    onClick = {
                                                        viewModel.deletePreset(preset.id) {
                                                            onShowSnackbar(presetDeletedMsg)
                                                        }
                                                    },
                                                    modifier = Modifier.size(20.dp),
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Close,
                                                        contentDescription = stringResource(R.string.action_delete),
                                                        modifier = Modifier.size(14.dp),
                                                    )
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        // Custom Instructions TextField
                        OutlinedTextField(
                            value = state.instructionText,
                            onValueChange = viewModel::onInstructionChanged,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("clips_instruction_input"),
                            label = { Text(stringResource(R.string.clips_instruction_label)) },
                            placeholder = { Text(stringResource(R.string.clips_instruction_placeholder)) },
                            minLines = 3,
                            maxLines = 5,
                            shape = RoundedCornerShape(16.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = MaterialTheme.colorScheme.primary,
                                unfocusedBorderColor = extColors.subtleBorder,
                            ),
                        )

                        // Target Platform Chips
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = stringResource(R.string.clips_target_platform_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                listOf(
                                    "all" to R.string.clips_platform_all,
                                    "tiktok" to R.string.clips_platform_tiktok,
                                    "instagram" to R.string.clips_platform_instagram,
                                    "facebook" to R.string.clips_platform_facebook,
                                ).forEach { (id, labelRes) ->
                                    FilterChip(
                                        selected = state.targetPlatform == id,
                                        onClick = { viewModel.onTargetPlatformChanged(id) },
                                        label = { Text(stringResource(labelRes)) },
                                        modifier = Modifier.testTag("platform_chip_$id"),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                                        ),
                                    )
                                }
                            }
                        }

                        // Target Duration Chips
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = stringResource(R.string.clips_duration_label),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(15, 30, 60).forEach { seconds ->
                                    FilterChip(
                                        selected = state.targetDurationSeconds == seconds,
                                        onClick = { viewModel.onTargetDurationChanged(seconds) },
                                        label = { Text(stringResource(R.string.clips_duration_seconds, seconds)) },
                                        modifier = Modifier.testTag("duration_chip_$seconds"),
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.primary,
                                        ),
                                    )
                                }
                            }
                        }

                        // Error Banner if AI failed
                        if (!state.errorMessage.isNullOrBlank()) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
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
                                        text = stringResource(
                                            R.string.clips_error_ai_failed,
                                            state.errorMessage.orEmpty(),
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                    )
                                }
                            }
                        }

                        // Save Preset + Analyze CTA
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    if (state.instructionText.trim().length < 5) {
                                        onShowSnackbar(errorInstructionShortMsg)
                                    } else {
                                        presetNameInput = ""
                                        showSavePresetDialog = true
                                    }
                                },
                                modifier = Modifier
                                    .height(52.dp)
                                    .testTag("clips_save_preset_button"),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.BookmarkAdd,
                                    contentDescription = stringResource(R.string.clips_save_preset),
                                    modifier = Modifier.size(18.dp),
                                )
                            }

                            Button(
                                onClick = {
                                    when {
                                        state.selectedSource == null -> onShowSnackbar(errorNoVideoMsg)
                                        state.instructionText.trim().length < 5 -> onShowSnackbar(errorInstructionShortMsg)
                                        else -> viewModel.analyzeSelectedVideo(languageTag)
                                    }
                                },
                                enabled = !state.isAnalyzing,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(52.dp)
                                    .testTag("clips_analyze_button"),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                            ) {
                                if (state.isAnalyzing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.clips_analyzing),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.clips_btn_analyze),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Step 3: Detected Viral Clips Header
            item {
                Text(
                    text = stringResource(R.string.clips_detected_title, viralClips.size),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }

            if (viralClips.isEmpty()) {
                item {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, extColors.subtleBorder.copy(alpha = 0.6f)),
                    ) {
                        Text(
                            text = stringResource(R.string.clips_empty_results),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(20.dp),
                        )
                    }
                }
            } else {
                items(viralClips, key = { it.id }) { clip ->
                    val isExporting = state.exportingClipId == clip.id
                    val exportedUri = state.exportedUrisByClipId[clip.id]
                    ViralClipResultCard(
                        clip = clip,
                        isExporting = isExporting,
                        onExport = {
                            viewModel.exportViralClip(
                                clip = clip,
                                onExported = { onShowSnackbar(exportSuccessMsg) },
                                onError = { code ->
                                    if (code == "NO_SOURCE") {
                                        onShowSnackbar(exportNeedsSourceMsg)
                                    } else {
                                        onShowSnackbar(String.format(errorExportFormat, code))
                                    }
                                },
                            )
                        },
                        onPublish = {
                            val uriToShare = exportedUri ?: state.selectedSource?.uri
                            if (uriToShare == null) {
                                onShowSnackbar(exportNeedsSourceMsg)
                            } else {
                                val hashtagsLine = clip.hashtags.joinToString(" ")
                                val fullCaption = listOf(clip.hookCaption, hashtagsLine)
                                    .filter { it.isNotBlank() }
                                    .joinToString("\n\n")
                                publishRequest = SocialPublishRequest(
                                    videoUri = uriToShare,
                                    videoTitle = clip.clipTitle,
                                    mimeType = state.selectedSource?.mimeType ?: "video/mp4",
                                    initialCaption = fullCaption,
                                )
                            }
                        },
                        onDelete = {
                            viewModel.deleteViralClip(clip.id) {
                                onShowSnackbar(clipDeletedMsg)
                            }
                        },
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }

    // Library Video Picker Bottom Sheet
    if (showLibraryPicker) {
        val pickerSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showLibraryPicker = false },
            sheetState = pickerSheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = stringResource(R.string.clips_library_picker_title),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )

                if (libraryVideos.isEmpty()) {
                    Text(
                        text = stringResource(R.string.clips_library_picker_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.height(320.dp),
                    ) {
                        items(libraryVideos, key = { it.id }) { video ->
                            Surface(
                                onClick = {
                                    viewModel.selectLibraryVideo(video)
                                    showLibraryPicker = false
                                },
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.background,
                                border = BorderStroke(1.dp, extColors.subtleBorder),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Movie,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = video.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${video.resolution} · ${MediaFormatters.formatDuration(video.durationMs)}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    // Save Preset Dialog
    if (showSavePresetDialog) {
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            title = { Text(stringResource(R.string.clips_dialog_preset_title)) },
            text = {
                OutlinedTextField(
                    value = presetNameInput,
                    onValueChange = { presetNameInput = it.take(60) },
                    label = { Text(stringResource(R.string.clips_dialog_preset_name)) },
                    placeholder = { Text(stringResource(R.string.clips_dialog_preset_placeholder)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("preset_name_input"),
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.saveCurrentPreset(presetNameInput) { ok, err ->
                            if (ok) {
                                showSavePresetDialog = false
                                onShowSnackbar(presetSavedMsg)
                            } else if (!err.isNullOrBlank()) {
                                onShowSnackbar(err)
                            }
                        }
                    },
                    enabled = presetNameInput.trim().isNotEmpty(),
                    modifier = Modifier.testTag("confirm_save_preset_button"),
                ) {
                    Text(stringResource(R.string.btn_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { showSavePresetDialog = false }) {
                    Text(stringResource(R.string.btn_cancel_dialog))
                }
            },
        )
    }

    // Social Publishing Bottom Sheet
    publishRequest?.let { req ->
        SocialPublishSheet(
            request = req,
            userProfile = userProfile,
            socialPublisher = socialPublisher,
            onUpdatePermissions = viewModel::updateSocialPermissions,
            onDismiss = { publishRequest = null },
            onFeedback = onShowSnackbar,
        )
    }
}

@Composable
private fun ViralClipResultCard(
    clip: SavedViralClip,
    isExporting: Boolean,
    onExport: () -> Unit,
    onPublish: () -> Unit,
    onDelete: () -> Unit,
) {
    val extColors = LocalVidoraColors.current
    val startStr = MediaFormatters.formatDuration(clip.startSeconds * 1000L)
    val endStr = MediaFormatters.formatDuration(clip.endSeconds * 1000L)

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, extColors.subtleBorder.copy(alpha = 0.7f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("viral_clip_card_${clip.id}"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Badges Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            text = stringResource(R.string.clips_viral_score, clip.viralScore),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = stringResource(R.string.clips_time_range, startStr, endStr),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                    ) {
                        Text(
                            text = clip.recommendedPlatform.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }

                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = stringResource(R.string.clips_delete_clip),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            // Title & Category
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = clip.clipTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${clip.category} · ${clip.videoTitle}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // AI Reasoning
            if (clip.reason.isNotBlank()) {
                Text(
                    text = clip.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // Hook Caption & Hashtags Preview
            if (clip.hookCaption.isNotBlank() || clip.hashtags.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.65f),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (clip.hookCaption.isNotBlank()) {
                            Text(
                                text = clip.hookCaption,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        if (clip.hashtags.isNotEmpty()) {
                            Text(
                                text = clip.hashtags.joinToString(" "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = extColors.subtleBorder.copy(alpha = 0.4f))

            // Export MP4 & Publish Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FilledTonalButton(
                    onClick = onExport,
                    enabled = !isExporting,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("export_clip_${clip.id}"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    if (isExporting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.clips_exporting))
                    } else {
                        Icon(
                            imageVector = if (clip.exported) Icons.Rounded.CheckCircle else Icons.Rounded.ContentCut,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(
                                if (clip.exported) R.string.clips_exported_badge else R.string.clips_btn_export,
                            ),
                            maxLines = 1,
                        )
                    }
                }

                Button(
                    onClick = onPublish,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("publish_clip_${clip.id}"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.clips_btn_publish))
                }
            }
        }
    }
}
