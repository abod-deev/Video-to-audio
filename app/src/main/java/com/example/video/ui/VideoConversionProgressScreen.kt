package com.example.video.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.components.FormatBadgePill
import com.example.ui.components.StudioCard
import com.example.ui.theme.TechMonoFamily
import com.example.ui.theme.VinylStageColor
import com.example.video.model.BatchConversionState
import com.example.video.model.ConversionItemStatus
import com.example.video.model.VideoQueueItem
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoConversionProgressScreen(
    queue: List<VideoQueueItem>,
    batchState: BatchConversionState,
    onBack: () -> Unit,
    onCancel: () -> Unit,
    onOpenResults: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = true) { onBack() }

    var sawRunning by remember { mutableStateOf(batchState.isRunning) }
    var autoNavigatedRunId by rememberSaveable { mutableLongStateOf(0L) }

    LaunchedEffect(batchState.isRunning, batchState.finishedRunId) {
        if (batchState.isRunning) {
            sawRunning = true
        } else if (
            sawRunning &&
            batchState.finishedRunId > 0L &&
            batchState.finishedRunId != autoNavigatedRunId &&
            (batchState.results.isNotEmpty() || batchState.failures.isNotEmpty())
        ) {
            autoNavigatedRunId = batchState.finishedRunId
            onOpenResults()
        }
    }

    val activeItem = queue.firstOrNull { it.id == batchState.activeItemId }
        ?: queue.firstOrNull { it.status in ACTIVE_STATUSES }
    val animatedOverall by animateFloatAsState(
        targetValue = batchState.overallProgress.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 220),
        label = "batch_overall_progress",
    )
    val overallPct = (batchState.overallProgress * 100f).roundToInt().coerceIn(0, 100)

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.video_progress_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("video_progress_back_button"),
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
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (batchState.isRunning) {
                    item(key = "bg_note") {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Info,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = stringResource(R.string.video_progress_bg_note),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    item(key = "spotlight") {
                        val videoThumb = rememberVersionedBitmap(activeItem?.originalThumbnailPath, maxDimension = 320)
                        val coverThumb = rememberVersionedBitmap(
                            activeItem?.activePreviewPath,
                            activeItem?.coverConfig?.coverRevision ?: 0L,
                            maxDimension = 320,
                        )
                        val itemPct = ((activeItem?.progress ?: 0f) * 100f).roundToInt().coerceIn(0, 100)
                        val animatedItem by animateFloatAsState(
                            targetValue = (activeItem?.progress ?: 0f).coerceIn(0f, 1f),
                            animationSpec = tween(durationMillis = 180),
                            label = "active_item_progress",
                        )

                        StudioCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 24.dp,
                            contentPadding = 20.dp,
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .widthIn(max = 128.dp)
                                        .aspectRatio(16f / 10f)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(VinylStageColor),
                                ) {
                                    if (videoThumb != null) {
                                        Image(
                                            bitmap = videoThumb.asImageBitmap(),
                                            contentDescription = stringResource(R.string.video_cd_preview),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Box(
                                    modifier = Modifier
                                        .size(68.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(VinylStageColor),
                                ) {
                                    if (coverThumb != null) {
                                        Image(
                                            bitmap = coverThumb.asImageBitmap(),
                                            contentDescription = stringResource(R.string.cd_album_cover),
                                            contentScale = ContentScale.Crop,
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
                            }

                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = activeItem?.outputFileName.orEmpty().ifBlank {
                                    stringResource(R.string.video_notif_progress_title)
                                },
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (activeItem != null) {
                                    FormatBadgePill(label = activeItem.outputFormat.shortLabel)
                                    Text(
                                        text = statusLabel(activeItem.status),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))
                            LinearProgressIndicator(
                                progress = { if (batchState.totalCount > 1) animatedItem else animatedOverall },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(CircleShape),
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = "${if (batchState.totalCount > 1) itemPct else overallPct}%",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontFamily = TechMonoFamily,
                                            fontWeight = FontWeight.Bold,
                                        ),
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }
                                Text(
                                    text = stringResource(
                                        R.string.video_progress_eta,
                                        formatEtaDuration(batchState.overallEtaMs ?: activeItem?.etaMs),
                                    ),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }

                            if (batchState.totalCount > 1) {
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = stringResource(
                                        R.string.video_progress_batch_counter,
                                        batchState.currentIndex.coerceAtLeast(1),
                                        batchState.totalCount,
                                        overallPct,
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                LinearProgressIndicator(
                                    progress = { animatedOverall },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(CircleShape),
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                            }

                            Spacer(modifier = Modifier.height(16.dp))
                            FilledTonalButton(
                                onClick = onCancel,
                                enabled = !batchState.isCancelled,
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("video_progress_cancel_button"),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Icon(Icons.Rounded.StopCircle, null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (batchState.isCancelled) {
                                        stringResource(R.string.video_notif_cancelling)
                                    } else {
                                        stringResource(R.string.video_action_cancel_conversion)
                                    },
                                )
                            }
                        }
                    }
                } else {
                    item(key = "finished_banner") {
                        StudioCard(
                            modifier = Modifier.fillMaxWidth(),
                            cornerRadius = 22.dp,
                            contentPadding = 18.dp,
                        ) {
                            Text(
                                text = if (batchState.isCancelled) {
                                    stringResource(R.string.video_notif_cancelled_title)
                                } else {
                                    stringResource(R.string.video_notif_done_title)
                                },
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = stringResource(
                                    R.string.video_results_summary_counts,
                                    batchState.results.size,
                                    batchState.failures.size,
                                ),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Button(
                                onClick = onOpenResults,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("video_progress_view_results_button"),
                                shape = RoundedCornerShape(14.dp),
                            ) {
                                Text(stringResource(R.string.video_action_view_results))
                            }
                        }
                    }
                }

                items(items = queue, key = { it.id }) { item ->
                    QueueProgressRow(item = item)
                }

                item(key = "bottom_space") {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

@Composable
private fun QueueProgressRow(item: VideoQueueItem) {
    val pct = (item.progress * 100f).roundToInt().coerceIn(0, 100)
    StudioCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 16.dp,
        contentPadding = 12.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (item.status) {
                ConversionItemStatus.QUEUED -> Icon(
                    Icons.Rounded.Schedule,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                ConversionItemStatus.EXTRACTING,
                ConversionItemStatus.EMBEDDING,
                ConversionItemStatus.SAVING,
                ConversionItemStatus.VERIFYING,
                -> CircularProgressIndicator(
                    modifier = Modifier.size(22.dp),
                    strokeWidth = 2.4.dp,
                )
                ConversionItemStatus.COMPLETED -> Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(22.dp),
                )
                ConversionItemStatus.FAILED -> Icon(
                    Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(22.dp),
                )
                ConversionItemStatus.CANCELLED -> Icon(
                    Icons.Rounded.Cancel,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.outputFileName.ifBlank { item.sourceDisplayName },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = item.errorMessage?.takeIf { item.status == ConversionItemStatus.FAILED }
                        ?: statusLabel(item.status),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (item.status == ConversionItemStatus.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (item.status in ACTIVE_STATUSES) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = "$pct%",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                FormatBadgePill(label = item.outputFormat.shortLabel)
            }
        }
    }
}

@Composable
private fun statusLabel(status: ConversionItemStatus): String = when (status) {
    ConversionItemStatus.QUEUED -> stringResource(R.string.video_status_queued)
    ConversionItemStatus.EXTRACTING -> stringResource(R.string.video_status_extracting)
    ConversionItemStatus.EMBEDDING -> stringResource(R.string.video_status_embedding)
    ConversionItemStatus.SAVING -> stringResource(R.string.video_status_saving)
    ConversionItemStatus.VERIFYING -> stringResource(R.string.video_status_verifying)
    ConversionItemStatus.COMPLETED -> stringResource(R.string.video_status_completed)
    ConversionItemStatus.FAILED -> stringResource(R.string.video_status_failed)
    ConversionItemStatus.CANCELLED -> stringResource(R.string.video_status_cancelled)
}

private val ACTIVE_STATUSES = setOf(
    ConversionItemStatus.EXTRACTING,
    ConversionItemStatus.EMBEDDING,
    ConversionItemStatus.SAVING,
    ConversionItemStatus.VERIFYING,
)
