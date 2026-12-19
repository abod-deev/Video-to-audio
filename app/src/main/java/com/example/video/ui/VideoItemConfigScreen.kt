package com.example.video.ui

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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MovieFilter
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RangeSlider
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.TrackMetadata
import com.example.ui.components.FormatBadgePill
import com.example.ui.components.StudioCard
import com.example.ui.theme.TechMonoFamily
import com.example.ui.theme.VinylStageColor
import com.example.ui.util.FormatUtils
import com.example.video.model.AudioSizeEstimator
import com.example.video.model.ExtractionMode
import com.example.video.model.M4aBitrate
import com.example.video.model.Mp3Bitrate
import com.example.video.model.OriginalArtworkOrigin
import com.example.video.model.OutputAudioFormat
import com.example.video.model.VideoCoverSource
import com.example.video.model.VideoQueueItem
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VideoItemConfigScreen(
    item: VideoQueueItem,
    canConvertDirectly: Boolean,
    onBack: () -> Unit,
    onCaptureFrame: (Long) -> Unit,
    onUseOriginalThumbnail: () -> Unit,
    onOpenFramePicker: () -> Unit,
    onPickCoverGallery: () -> Unit,
    onPickCoverFiles: () -> Unit,
    onSetCoverNone: () -> Unit,
    onOpenCrop: () -> Unit,
    onOpenPreview: () -> Unit,
    onTrimChange: (Long, Long) -> Unit,
    onResetTrim: () -> Unit,
    onOutputFileNameChange: (String) -> Unit,
    onMetadataChange: (TrackMetadata) -> Unit,
    onSelectFormat: (OutputAudioFormat) -> Unit,
    onSelectBitrate: (Mp3Bitrate) -> Unit,
    onSelectM4aBitrate: (M4aBitrate) -> Unit = {},
    onToggleStreamCopy: (Boolean) -> Unit,
    onConvertNow: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = true) { onBack() }

    val coverBitmap = rememberVersionedBitmap(
        path = item.activePreviewPath,
        revision = item.coverConfig.coverRevision,
        maxDimension = 512,
    )
    val hasActiveCover = item.coverConfig.source !is VideoCoverSource.None &&
        !item.activePreviewPath.isNullOrBlank()
    val streamCopyEnabled = item.extractionMode == ExtractionMode.STREAM_COPY
    val estimatedSize = AudioSizeEstimator.estimate(item)

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.video_config_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("video_config_back_button"),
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
                ) {
                    if (canConvertDirectly && item.hasAudioTrack) {
                        OutlinedButton(
                            onClick = onBack,
                            modifier = Modifier
                                .height(52.dp)
                                .testTag("video_config_done_button"),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.video_action_save_config),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Button(
                            onClick = onConvertNow,
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("video_config_convert_now_button"),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.video_action_convert_now),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    } else {
                        Button(
                            onClick = onBack,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("video_config_done_button"),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.video_action_save_config))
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 640.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (!item.hasAudioTrack) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Text(
                                text = stringResource(R.string.video_error_no_audio_track_detail),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                            )
                        }
                    }
                }

                // 1. Compact video preview player + file specs
                StudioCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    contentPadding = 14.dp,
                ) {
                    CompactVideoPreviewPlayer(
                        videoUriString = item.sourceUriString,
                        fallbackThumbnailPath = item.originalThumbnailPath,
                        videoDurationMs = item.durationMs,
                        onCaptureFrame = onCaptureFrame,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.video_source_info_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = item.sourceDisplayName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = stringResource(R.string.video_source_size_label),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = FormatUtils.formatFileSize(item.sizeBytes),
                                style = MaterialTheme.typography.labelLarge.copy(fontFamily = TechMonoFamily),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (item.containerExt.isNotBlank()) {
                                FormatBadgePill(label = item.containerExt)
                            }
                            FormatBadgePill(label = item.resolutionLabel)
                            FormatBadgePill(label = FormatUtils.formatDuration(item.durationMs))
                            FormatBadgePill(label = item.codecDisplayLabel)
                        }
                    }
                }

                // 2. Cover art section (core feature)
                StudioCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    contentPadding = 16.dp,
                ) {
                    Text(
                        text = stringResource(R.string.video_cover_section_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringResource(R.string.video_cover_section_sub, item.outputFormat.tagStandard),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(VinylStageColor),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (coverBitmap != null) {
                                Image(
                                    bitmap = coverBitmap.asImageBitmap(),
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
                        }

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            val originBadge = videoCoverOriginLabel(
                                item.coverConfig.source,
                                item.originalArtworkOrigin,
                            )
                            val srcTitle = when (val s = item.coverConfig.source) {
                                VideoCoverSource.OriginalThumbnail -> when (item.originalArtworkOrigin) {
                                    OriginalArtworkOrigin.EMBEDDED ->
                                        stringResource(R.string.video_cover_desc_embedded)
                                    OriginalArtworkOrigin.SYSTEM ->
                                        stringResource(R.string.video_cover_desc_system)
                                    OriginalArtworkOrigin.NONE ->
                                        stringResource(R.string.video_cover_desc_none)
                                }
                                is VideoCoverSource.VideoFrame ->
                                    stringResource(
                                        R.string.video_cover_desc_frame,
                                        if (s.timestampMs == 0L) "00:00" else FormatUtils.formatDuration(s.timestampMs),
                                    )
                                is VideoCoverSource.GalleryImage ->
                                    stringResource(R.string.video_cover_desc_gallery)
                                VideoCoverSource.None ->
                                    stringResource(R.string.video_cover_desc_none)
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (hasActiveCover) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                            ) {
                                Text(
                                    text = originBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (hasActiveCover) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                            Text(text = srcTitle, style = MaterialTheme.typography.titleSmall)
                            if (hasActiveCover && item.coverConfig.croppedWidth > 0) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = "${item.coverConfig.croppedWidth}×${item.coverConfig.croppedHeight} · ${item.coverConfig.outputFormat.label} · ${FormatUtils.formatFileSize(item.coverConfig.croppedSizeBytes.toLong())}",
                                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                val origCoverBytes = item.coverConfig.originalCoverSizeBytes
                                val newCoverBytes = item.coverConfig.croppedSizeBytes.toLong()
                                if (origCoverBytes > 0L && newCoverBytes > 0L) {
                                    val deltaPct = (((origCoverBytes - newCoverBytes).toDouble() / origCoverBytes.toDouble()) * 100.0).roundToInt()
                                    val deltaText = when {
                                        deltaPct > 0 -> stringResource(R.string.cover_editor_saved_percent, deltaPct)
                                        deltaPct < 0 -> stringResource(R.string.cover_editor_size_increased_percent, -deltaPct)
                                        else -> stringResource(R.string.cover_editor_size_same)
                                    }
                                    Text(
                                        text = stringResource(
                                            R.string.cover_editor_size_before_after,
                                            FormatUtils.formatFileSize(origCoverBytes),
                                            FormatUtils.formatFileSize(newCoverBytes),
                                            deltaText,
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (deltaPct > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.testTag("video_item_cover_savings"),
                                    )
                                }
                            } else if (hasActiveCover) {
                                Text(
                                    text = stringResource(R.string.video_cover_auto_square_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            } else if (item.originalThumbnailPath == null &&
                                item.coverConfig.source is VideoCoverSource.None
                            ) {
                                Text(
                                    text = stringResource(R.string.video_cover_no_thumb_hint),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilterChip(
                            selected = item.coverConfig.source is VideoCoverSource.OriginalThumbnail,
                            enabled = !item.originalThumbnailPath.isNullOrBlank(),
                            onClick = onUseOriginalThumbnail,
                            leadingIcon = {
                                Icon(Icons.Rounded.Image, null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text(stringResource(R.string.video_cover_src_original)) },
                            modifier = Modifier.testTag("video_cover_chip_original"),
                        )
                        FilterChip(
                            selected = item.coverConfig.source is VideoCoverSource.VideoFrame,
                            onClick = onOpenFramePicker,
                            leadingIcon = {
                                Icon(Icons.Rounded.MovieFilter, null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text(stringResource(R.string.video_cover_pick_frame)) },
                            modifier = Modifier.testTag("video_cover_chip_frame"),
                        )
                        FilterChip(
                            selected = item.coverConfig.source is VideoCoverSource.GalleryImage,
                            onClick = onPickCoverGallery,
                            leadingIcon = {
                                Icon(Icons.Rounded.PhotoLibrary, null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text(stringResource(R.string.video_cover_src_gallery)) },
                            modifier = Modifier.testTag("video_cover_chip_gallery"),
                        )
                        FilterChip(
                            selected = item.coverConfig.source is VideoCoverSource.None,
                            onClick = onSetCoverNone,
                            leadingIcon = {
                                Icon(Icons.Rounded.Block, null, modifier = Modifier.size(16.dp))
                            },
                            label = { Text(stringResource(R.string.video_cover_src_none)) },
                            modifier = Modifier.testTag("video_cover_chip_none"),
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))
                    if (hasActiveCover) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = onOpenCrop,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("video_cover_crop_button"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                            ) {
                                Icon(Icons.Rounded.Crop, null, modifier = Modifier.size(17.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.video_cover_action_crop),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            OutlinedButton(
                                onClick = onOpenPreview,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("video_cover_preview_button"),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp),
                            ) {
                                Icon(Icons.Rounded.Visibility, null, modifier = Modifier.size(17.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.video_cover_action_preview),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        TextButton(
                            onClick = onPickCoverFiles,
                            modifier = Modifier
                                .align(Alignment.Start)
                                .testTag("video_cover_files_text_button"),
                        ) {
                            Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.cover_editor_pick_files))
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            FilledTonalButton(
                                onClick = onOpenFramePicker,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("video_cover_manual_frame_button"),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Rounded.MovieFilter, null, modifier = Modifier.size(17.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.video_cover_pick_frame),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            OutlinedButton(
                                onClick = onPickCoverFiles,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("video_cover_files_button"),
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(17.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.cover_editor_pick_files),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                // 3. Trim range
                if (item.durationMs > 1_000L) {
                    val safeEnd = item.trimEndMs.coerceIn(0L, item.durationMs).let {
                        if (it <= item.trimStartMs) item.durationMs else it
                    }
                    StudioCard(
                        modifier = Modifier.fillMaxWidth(),
                        cornerRadius = 22.dp,
                        contentPadding = 16.dp,
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCut,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.video_trim_title),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f),
                            )
                            if (item.isTrimmed) {
                                TextButton(
                                    onClick = onResetTrim,
                                    modifier = Modifier.testTag("video_trim_reset_button"),
                                ) {
                                    Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(stringResource(R.string.video_trim_reset))
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            RangeSlider(
                                value = item.trimStartMs.toFloat()..safeEnd.toFloat(),
                                onValueChange = { range ->
                                    onTrimChange(range.start.roundToLong(), range.endInclusive.roundToLong())
                                },
                                valueRange = 0f..item.durationMs.toFloat(),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("video_trim_range_slider"),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = if (item.trimStartMs == 0L) "00:00" else FormatUtils.formatDuration(item.trimStartMs),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    text = FormatUtils.formatDuration(item.effectiveDurationMs),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    text = FormatUtils.formatDuration(safeEnd),
                                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                // 4. Output format & extraction mode
                StudioCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    contentPadding = 16.dp,
                ) {
                    Text(
                        text = stringResource(R.string.video_format_section_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OutputAudioFormat.entries.forEach { fmt ->
                            FilterChip(
                                selected = item.outputFormat == fmt,
                                onClick = { onSelectFormat(fmt) },
                                label = { Text(fmt.label) },
                                modifier = Modifier.testTag("video_item_format_${fmt.extension}"),
                            )
                        }
                    }

                    if (item.outputFormat == OutputAudioFormat.MP3) {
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
                                        selected = item.mp3Bitrate == br,
                                        enabled = !item.willUseStreamCopy,
                                        onClick = { onSelectBitrate(br) },
                                        label = {
                                            Text(
                                                text = "${br.kbps} Kbps",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                                            )
                                        },
                                        modifier = Modifier.testTag("video_item_bitrate_${br.kbps}"),
                                    )
                                }
                            }
                        }
                    } else if (item.outputFormat == OutputAudioFormat.M4A) {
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
                                        selected = item.m4aBitrate == br,
                                        enabled = !item.willUseStreamCopy,
                                        onClick = { onSelectM4aBitrate(br) },
                                        label = {
                                            Text(
                                                text = "${br.kbps} Kbps",
                                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                                            )
                                        },
                                        modifier = Modifier.testTag("video_item_m4a_bitrate_${br.kbps}"),
                                    )
                                }
                            }
                        }
                    } else if (item.outputFormat == OutputAudioFormat.FLAC) {
                        Spacer(modifier = Modifier.height(10.dp))
                        if (item.isLossyToFlac) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("video_item_flac_lossy_warning"),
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
                                        text = stringResource(
                                            R.string.video_flac_lossy_source_warning,
                                            item.codecDisplayLabel,
                                        ),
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

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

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
                            val compatText = when {
                                !streamCopyEnabled -> stringResource(R.string.video_stream_copy_desc)
                                item.isStreamCopyCompatible -> stringResource(
                                    R.string.video_stream_copy_compatible,
                                    item.codecDisplayLabel,
                                    item.outputFormat.shortLabel,
                                )
                                else -> stringResource(
                                    R.string.video_stream_copy_incompatible_hint,
                                    item.codecDisplayLabel,
                                    item.outputFormat.shortLabel,
                                )
                            }
                            Text(
                                text = compatText,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (streamCopyEnabled && item.isStreamCopyCompatible) {
                                    MaterialTheme.colorScheme.tertiary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                        Switch(
                            checked = streamCopyEnabled,
                            onCheckedChange = onToggleStreamCopy,
                            modifier = Modifier.testTag("video_item_stream_copy_switch"),
                        )
                    }
                }

                // 4b. Dedicated live expected audio file size section
                if (item.hasAudioTrack) {
                    EstimatedAudioSizeCard(
                        estimate = estimatedSize,
                        effectiveDurationMs = item.effectiveDurationMs,
                    )
                }

                // 5. Filename & editable metadata
                StudioCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    contentPadding = 16.dp,
                ) {
                    Text(
                        text = stringResource(R.string.video_metadata_section_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = item.outputFileName,
                        onValueChange = onOutputFileNameChange,
                        label = { Text(stringResource(R.string.video_field_filename)) },
                        suffix = {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = ".${item.outputFormat.extension}",
                                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = TechMonoFamily),
                                )
                            }
                        },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("video_field_filename_input"),
                        shape = RoundedCornerShape(14.dp),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = item.metadata.title,
                        onValueChange = { onMetadataChange(item.metadata.copy(title = it)) },
                        label = { Text(stringResource(R.string.metadata_field_title)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("video_field_title_input"),
                        shape = RoundedCornerShape(14.dp),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = item.metadata.artist,
                        onValueChange = { onMetadataChange(item.metadata.copy(artist = it)) },
                        label = { Text(stringResource(R.string.metadata_field_artist)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("video_field_artist_input"),
                        shape = RoundedCornerShape(14.dp),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedTextField(
                        value = item.metadata.album,
                        onValueChange = { onMetadataChange(item.metadata.copy(album = it)) },
                        label = { Text(stringResource(R.string.metadata_field_album)) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("video_field_album_input"),
                        shape = RoundedCornerShape(14.dp),
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}
