package com.example.video.ui

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.FormatBadgePill
import com.example.ui.components.StudioCard
import com.example.ui.components.VerificationBadge
import com.example.ui.theme.TechMonoFamily
import com.example.ui.theme.VinylStageColor
import com.example.ui.theme.VinylStageForeground
import com.example.ui.theme.VinylStageScrim
import com.example.ui.util.FormatUtils
import com.example.video.model.AudioSizeEstimator
import com.example.video.model.BatchConversionState
import com.example.video.model.BatchEstimatedAudioSize
import com.example.video.model.ConversionItemStatus
import com.example.video.model.ExtractionMode
import com.example.video.model.M4aBitrate
import com.example.video.model.Mp3Bitrate
import com.example.video.model.OutputAudioFormat
import com.example.video.model.SaveFolderConfig
import com.example.video.model.VideoCoverSource
import com.example.video.model.VideoQueueItem
import kotlin.math.roundToInt

private val SUPPORTED_VIDEO_BADGES = listOf("MP4", "MKV", "MOV", "AVI", "3GP", "WEBM")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VideoHomeScreen(
    uiState: VideoUiState,
    queue: List<VideoQueueItem>,
    batchState: BatchConversionState,
    saveFolder: SaveFolderConfig,
    onBack: () -> Unit,
    onPickVideos: () -> Unit,
    onOpenItemConfig: (String) -> Unit,
    onRemoveItem: (String) -> Unit,
    onClearQueue: () -> Unit,
    onPickSaveFolder: () -> Unit,
    onResetSaveFolder: () -> Unit,
    onSelectFormat: (OutputAudioFormat) -> Unit,
    onSelectBitrate: (Mp3Bitrate) -> Unit,
    onSelectM4aBitrate: (M4aBitrate) -> Unit = {},
    onToggleStreamCopy: (Boolean) -> Unit,
    onStartConversion: () -> Unit,
    onOpenProgress: () -> Unit,
    onOpenResults: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = true) { onBack() }

    val pendingConvertible = queue.count {
        it.status != ConversionItemStatus.COMPLETED && it.hasAudioTrack
    }
    val hasLastResults = !batchState.isRunning &&
        (batchState.results.isNotEmpty() || batchState.failures.isNotEmpty())

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.video_section_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("video_home_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            if (queue.isNotEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedButton(
                            onClick = onPickVideos,
                            enabled = !batchState.isRunning && !uiState.isProbing,
                            modifier = Modifier
                                .height(52.dp)
                                .testTag("video_home_add_more_button"),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.video_action_add_more),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        Button(
                            onClick = onStartConversion,
                            enabled = !batchState.isRunning && !uiState.isProbing && pendingConvertible > 0,
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("video_home_start_button"),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (pendingConvertible > 1) {
                                    stringResource(R.string.video_action_start_batch, pendingConvertible)
                                } else {
                                    stringResource(R.string.video_action_start_single)
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
                    .then(if (queue.isEmpty()) Modifier.navigationBarsPadding() else Modifier),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (batchState.isRunning) {
                    item(key = "running_banner") {
                        val pct = (batchState.overallProgress * 100f).roundToInt().coerceIn(0, 100)
                        StudioCard(
                            onClick = onOpenProgress,
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                            cornerRadius = 18.dp,
                            contentPadding = 14.dp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("video_home_running_banner"),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    strokeWidth = 2.4.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.video_running_banner_title),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.video_running_banner_sub,
                                            batchState.currentIndex.coerceAtLeast(1),
                                            batchState.totalCount.coerceAtLeast(1),
                                            pct,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            LinearProgressIndicator(
                                progress = { batchState.overallProgress.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(CircleShape),
                            )
                        }
                    }
                }

                if (uiState.isProbing) {
                    item(key = "probing_banner") {
                        StudioCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 16.dp,
                            contentPadding = 14.dp,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.2.dp,
                                )
                                Text(
                                    text = stringResource(R.string.video_probing_files, uiState.probingCount),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                }

                if (queue.isEmpty()) {
                    item(key = "empty_hero") {
                        StudioCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("video_home_empty_card"),
                            cornerRadius = 26.dp,
                            contentPadding = 24.dp,
                        ) {
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(68.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.VideoLibrary,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(32.dp),
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.video_empty_title),
                                    style = MaterialTheme.typography.headlineSmall,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    text = stringResource(R.string.video_empty_subtitle),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        SUPPORTED_VIDEO_BADGES.forEach { ext ->
                                            FormatBadgePill(label = ext)
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Button(
                                    onClick = onPickVideos,
                                    enabled = !uiState.isProbing,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(54.dp)
                                        .testTag("video_home_pick_button"),
                                    shape = RoundedCornerShape(16.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.VideoLibrary,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(stringResource(R.string.video_action_pick))
                                }

                                if (hasLastResults) {
                                    TextButton(
                                        onClick = onOpenResults,
                                        modifier = Modifier.testTag("video_home_last_results_button"),
                                    ) {
                                        Text(stringResource(R.string.video_action_view_last_results))
                                    }
                                }
                            }
                        }
                    }

                    item(key = "highlights") {
                        StudioCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 20.dp,
                            contentPadding = 16.dp,
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                FeatureHighlightRow(
                                    icon = Icons.Rounded.Album,
                                    title = stringResource(R.string.video_feat_cover_title),
                                    subtitle = stringResource(R.string.video_feat_cover_desc),
                                )
                                FeatureHighlightRow(
                                    icon = Icons.Rounded.HighQuality,
                                    title = stringResource(R.string.video_feat_quality_title),
                                    subtitle = stringResource(R.string.video_feat_quality_desc),
                                )
                                FeatureHighlightRow(
                                    icon = Icons.Rounded.LibraryMusic,
                                    title = stringResource(R.string.video_feat_batch_title),
                                    subtitle = stringResource(R.string.video_feat_batch_desc),
                                )
                            }
                        }
                    }
                } else {
                    item(key = "save_folder") {
                        SaveFolderCard(
                            saveFolder = saveFolder,
                            enabled = !batchState.isRunning,
                            onPickFolder = onPickSaveFolder,
                            onResetDefault = onResetSaveFolder,
                        )
                    }

                    item(key = "batch_settings") {
                        val compatibleCount = queue.count {
                            it.hasAudioTrack && com.example.video.model.isCodecCompatibleForStreamCopy(
                                it.normalizedCodec,
                                uiState.defaultFormat,
                            )
                        }
                        val batchEstimate = AudioSizeEstimator.estimateBatch(queue)
                        val lossyToFlacCount = queue.count { it.isLossyToFlac }
                        BatchSettingsCard(
                            format = uiState.defaultFormat,
                            bitrate = uiState.defaultBitrate,
                            m4aBitrate = uiState.defaultM4aBitrate,
                            streamCopy = uiState.defaultExtractionMode == ExtractionMode.STREAM_COPY,
                            compatibleCount = compatibleCount,
                            lossyToFlacCount = lossyToFlacCount,
                            totalCount = queue.size,
                            batchEstimate = batchEstimate,
                            enabled = !batchState.isRunning,
                            onSelectFormat = onSelectFormat,
                            onSelectBitrate = onSelectBitrate,
                            onSelectM4aBitrate = onSelectM4aBitrate,
                            onToggleStreamCopy = onToggleStreamCopy,
                        )
                    }

                    item(key = "queue_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.video_queue_header, queue.size),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                            )
                            if (hasLastResults) {
                                TextButton(
                                    onClick = onOpenResults,
                                    modifier = Modifier.testTag("video_home_results_link"),
                                ) {
                                    Text(stringResource(R.string.video_action_view_results))
                                }
                            }
                            if (!batchState.isRunning) {
                                TextButton(
                                    onClick = onClearQueue,
                                    modifier = Modifier.testTag("video_home_clear_queue_button"),
                                ) {
                                    Text(stringResource(R.string.video_action_clear_queue))
                                }
                            }
                        }
                    }

                    items(items = queue, key = { it.id }) { item ->
                        VideoQueueRowCard(
                            item = item,
                            canEdit = !batchState.isRunning,
                            onCustomize = { onOpenItemConfig(item.id) },
                            onRemove = { onRemoveItem(item.id) },
                        )
                    }
                }

                item(key = "bottom_space") {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun FeatureHighlightRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
) {
    Row(
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(19.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SaveFolderCard(
    saveFolder: SaveFolderConfig,
    enabled: Boolean,
    onPickFolder: () -> Unit,
    onResetDefault: () -> Unit,
) {
    val hasCustom = !saveFolder.treeUriString.isNullOrBlank()
    val folderText = when {
        hasCustom -> saveFolder.displayName?.takeIf { it.isNotBlank() }
            ?: stringResource(R.string.video_folder_custom)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ->
            stringResource(R.string.video_folder_default_mediastore)
        else -> stringResource(R.string.video_folder_pick_required)
    }

    StudioCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 18.dp,
        contentPadding = 14.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.FolderOpen,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.video_folder_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = folderText,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (hasCustom && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && enabled) {
                IconButton(
                    onClick = onResetDefault,
                    modifier = Modifier.testTag("video_folder_reset_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.video_cd_reset_folder),
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
            TextButton(
                onClick = onPickFolder,
                enabled = enabled,
                modifier = Modifier.testTag("video_folder_change_button"),
            ) {
                Text(stringResource(R.string.video_folder_change))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BatchSettingsCard(
    format: OutputAudioFormat,
    bitrate: Mp3Bitrate,
    m4aBitrate: M4aBitrate,
    streamCopy: Boolean,
    compatibleCount: Int,
    lossyToFlacCount: Int,
    totalCount: Int,
    batchEstimate: BatchEstimatedAudioSize,
    enabled: Boolean,
    onSelectFormat: (OutputAudioFormat) -> Unit,
    onSelectBitrate: (Mp3Bitrate) -> Unit,
    onSelectM4aBitrate: (M4aBitrate) -> Unit,
    onToggleStreamCopy: (Boolean) -> Unit,
) {
    StudioCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        contentPadding = 16.dp,
    ) {
        Text(
            text = stringResource(R.string.video_batch_settings_title),
            style = MaterialTheme.typography.titleSmall,
        )
        Spacer(modifier = Modifier.height(8.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            OutputAudioFormat.entries.forEach { option ->
                FilterChip(
                    selected = format == option,
                    enabled = enabled,
                    onClick = { onSelectFormat(option) },
                    label = { Text(option.label) },
                    modifier = Modifier.testTag("video_batch_format_${option.extension}"),
                )
            }
        }

        if (format == OutputAudioFormat.MP3) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.video_bitrate_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(6.dp))
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Mp3Bitrate.entries.forEach { br ->
                        FilterChip(
                            selected = bitrate == br,
                            enabled = enabled,
                            onClick = { onSelectBitrate(br) },
                            label = {
                                Text(
                                    text = "${br.kbps} Kbps",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                                )
                            },
                            modifier = Modifier.testTag("video_batch_bitrate_${br.kbps}"),
                        )
                    }
                }
            }
        } else if (format == OutputAudioFormat.M4A) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.video_m4a_bitrate_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.video_m4a_bitrate_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(6.dp))
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    M4aBitrate.entries.forEach { br ->
                        FilterChip(
                            selected = m4aBitrate == br,
                            enabled = enabled,
                            onClick = { onSelectM4aBitrate(br) },
                            label = {
                                Text(
                                    text = "${br.kbps} Kbps",
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                                )
                            },
                            modifier = Modifier.testTag("video_batch_m4a_bitrate_${br.kbps}"),
                        )
                    }
                }
            }
        } else if (format == OutputAudioFormat.FLAC) {
            Spacer(modifier = Modifier.height(10.dp))
            if (lossyToFlacCount > 0) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("video_batch_flac_lossy_warning"),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = stringResource(R.string.video_flac_lossy_batch_warning, lossyToFlacCount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            } else {
                Text(
                    text = stringResource(R.string.video_flac_lossless_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = stringResource(R.string.video_stream_copy_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                Text(
                    text = if (streamCopy) {
                        stringResource(
                            R.string.video_stream_copy_batch_status,
                            compatibleCount,
                            totalCount,
                            format.shortLabel,
                        )
                    } else {
                        stringResource(R.string.video_stream_copy_desc)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(
                checked = streamCopy,
                enabled = enabled,
                onCheckedChange = onToggleStreamCopy,
                modifier = Modifier.testTag("video_batch_stream_copy_switch"),
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = stringResource(R.string.video_estimated_size_batch_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = formatBatchEstimatedAudioSizeText(batchEstimate),
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = TechMonoFamily,
                            fontWeight = FontWeight.SemiBold,
                        ),
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VideoQueueRowCard(
    item: VideoQueueItem,
    canEdit: Boolean,
    onCustomize: () -> Unit,
    onRemove: () -> Unit,
) {
    val thumb = rememberVersionedBitmap(
        path = item.activePreviewPath,
        revision = item.coverConfig.coverRevision,
        maxDimension = 260,
    )
    val modeLabel = when {
        item.willUseStreamCopy -> stringResource(R.string.video_mode_copy_short)
        item.outputFormat == OutputAudioFormat.MP3 -> "${item.mp3Bitrate.kbps}k"
        item.outputFormat == OutputAudioFormat.M4A -> "${item.m4aBitrate.kbps}k"
        else -> item.outputFormat.tagStandard.substringBefore(' ')
    }

    StudioCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("video_queue_item_${item.id}"),
        onClick = if (canEdit) onCustomize else null,
        cornerRadius = 18.dp,
        contentPadding = 12.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(VinylStageColor),
                contentAlignment = Alignment.Center,
            ) {
                if (thumb != null) {
                    Image(
                        bitmap = thumb.asImageBitmap(),
                        contentDescription = stringResource(R.string.cd_album_cover),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Image(
                        painter = painterResource(R.drawable.img_empty_cover_1797535431053),
                        contentDescription = stringResource(R.string.cd_empty_cover),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth(),
                    color = VinylStageScrim,
                ) {
                    Text(
                        text = videoCoverOriginLabel(item.coverConfig.source, item.originalArtworkOrigin),
                        style = MaterialTheme.typography.labelSmall,
                        color = VinylStageForeground,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                    )
                }
            }

            val itemEstimate = AudioSizeEstimator.estimate(item)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = item.outputFileName.ifBlank { item.sourceDisplayName },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = "${item.resolutionLabel} · ${FormatUtils.formatDuration(item.effectiveDurationMs)} · ${FormatUtils.formatFileSize(item.sizeBytes)} · ${item.codecDisplayLabel}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FormatBadgePill(label = "${item.outputFormat.shortLabel} · $modeLabel")
                    if (item.willUseStreamCopy) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = stringResource(R.string.video_mode_copy_short),
                            tint = MaterialTheme.colorScheme.tertiary,
                            modifier = Modifier
                                .size(16.dp)
                                .align(Alignment.CenterVertically),
                        )
                    }
                    if (item.isTrimmed) {
                        Icon(
                            imageVector = Icons.Rounded.ContentCut,
                            contentDescription = stringResource(R.string.video_trim_title),
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .size(15.dp)
                                .align(Alignment.CenterVertically),
                        )
                    }
                    if (item.status == ConversionItemStatus.COMPLETED) {
                        VerificationBadge(verified = true)
                    }
                }
                if (item.hasAudioTrack) {
                    Text(
                        text = stringResource(
                            R.string.video_estimated_size_item_label,
                            formatEstimatedAudioSizeText(itemEstimate),
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!item.hasAudioTrack) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = stringResource(R.string.video_error_no_audio_track),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                } else if (item.status == ConversionItemStatus.FAILED && !item.errorMessage.isNullOrBlank()) {
                    Text(
                        text = item.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        if (canEdit) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                FilledTonalButton(
                    onClick = onCustomize,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("video_queue_customize_${item.id}"),
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.video_action_customize),
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    )
                }

                if (item.coverConfig.source !is VideoCoverSource.None && item.coverConfig.croppedCoverFilePath != null) {
                    Text(
                        text = "${item.coverConfig.croppedWidth}×${item.coverConfig.croppedHeight}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                IconButton(
                    onClick = onRemove,
                    modifier = Modifier.testTag("video_queue_remove_${item.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = stringResource(R.string.video_cd_remove_item),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
