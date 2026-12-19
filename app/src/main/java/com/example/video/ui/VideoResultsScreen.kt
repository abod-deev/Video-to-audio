package com.example.video.ui

import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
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
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ui.components.FormatBadgePill
import com.example.ui.components.StudioCard
import com.example.ui.components.VerificationBadge
import com.example.ui.theme.TechMonoFamily
import com.example.ui.theme.VinylStageColor
import com.example.ui.util.FormatUtils
import com.example.video.model.AudioQualityComparison
import com.example.video.model.BatchConversionState
import com.example.video.model.ConversionFailure
import com.example.video.model.ConvertedAudioResult
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VideoResultsScreen(
    batchState: BatchConversionState,
    onBack: () -> Unit,
    onShare: (ConvertedAudioResult) -> Unit,
    onOpenLocation: (ConvertedAudioResult) -> Unit,
    onEditCover: (ConvertedAudioResult) -> Unit,
    onPlaybackError: (String) -> Unit,
    onConvertMore: () -> Unit,
    onGoHome: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var activeResultId by remember { mutableStateOf<String?>(null) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    fun releasePlayer() {
        runCatching { mediaPlayer?.stop() }
        runCatching { mediaPlayer?.release() }
        mediaPlayer = null
        isPlaying = false
        positionMs = 0L
        durationMs = 0L
        activeResultId = null
    }

    fun togglePlay(result: ConvertedAudioResult) {
        if (activeResultId == result.id && mediaPlayer != null) {
            runCatching {
                val mp = mediaPlayer!!
                if (mp.isPlaying) {
                    mp.pause()
                    isPlaying = false
                } else {
                    mp.start()
                    isPlaying = true
                }
            }
            return
        }
        releasePlayer()
        activeResultId = result.id
        durationMs = result.durationMs
        val playbackErr = context.getString(R.string.video_error_playback_failed)
        runCatching {
            val mp = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .build(),
                )
                setDataSource(context, Uri.parse(result.outputUriString))
                setOnPreparedListener { prepared ->
                    if (prepared.duration > 0) durationMs = prepared.duration.toLong()
                    prepared.start()
                    isPlaying = true
                }
                setOnCompletionListener {
                    isPlaying = false
                    positionMs = durationMs
                }
                setOnErrorListener { _, _, _ ->
                    releasePlayer()
                    onPlaybackError(playbackErr)
                    true
                }
                prepareAsync()
            }
            mediaPlayer = mp
        }.onFailure {
            releasePlayer()
            onPlaybackError(playbackErr)
        }
    }

    LaunchedEffect(isPlaying, mediaPlayer) {
        while (isPlaying) {
            val mp = mediaPlayer ?: break
            runCatching { positionMs = mp.currentPosition.toLong().coerceAtLeast(0L) }
            delay(200L)
        }
    }

    DisposableEffect(lifecycleOwner, mediaPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                runCatching {
                    val mp = mediaPlayer
                    if (mp != null && mp.isPlaying) {
                        mp.pause()
                        isPlaying = false
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(Unit) {
        onDispose { releasePlayer() }
    }

    BackHandler(enabled = true) {
        releasePlayer()
        onBack()
    }

    val activeResult = batchState.results.firstOrNull { it.id == activeResultId }
    val okCount = batchState.results.size
    val failCount = batchState.failures.size

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.video_results_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = {
                            releasePlayer()
                            onBack()
                        },
                        modifier = Modifier.testTag("video_results_back_button"),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back))
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (activeResult != null) {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                        InlineAudioPreviewBar(
                            result = activeResult,
                            isPlaying = isPlaying,
                            positionMs = positionMs,
                            durationMs = durationMs,
                            onTogglePlay = { togglePlay(activeResult) },
                            onSeek = { target ->
                                positionMs = target
                                runCatching { mediaPlayer?.seekTo(target.toInt()) }
                            },
                            onClose = { releasePlayer() },
                        )
                    }
                }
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
                        OutlinedButton(
                            onClick = {
                                releasePlayer()
                                onGoHome()
                            },
                            modifier = Modifier
                                .height(52.dp)
                                .testTag("video_results_home_button"),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.nav_home),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Button(
                            onClick = {
                                releasePlayer()
                                onConvertMore()
                            },
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("video_results_more_button"),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.video_action_convert_more),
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
                    .widthIn(max = 640.dp),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                item(key = "summary") {
                    val (bg, fg, iconTint, icon, heading) = when {
                        batchState.isCancelled -> SummaryStyle(
                            MaterialTheme.colorScheme.surfaceContainerHigh,
                            MaterialTheme.colorScheme.onSurface,
                            MaterialTheme.colorScheme.primary,
                            Icons.Rounded.WarningAmber,
                            stringResource(R.string.video_notif_cancelled_title),
                        )
                        failCount == 0 && okCount > 0 -> SummaryStyle(
                            MaterialTheme.colorScheme.tertiaryContainer,
                            MaterialTheme.colorScheme.onTertiaryContainer,
                            MaterialTheme.colorScheme.tertiary,
                            Icons.Rounded.CheckCircle,
                            stringResource(R.string.video_results_all_ok_title),
                        )
                        okCount == 0 && failCount > 0 -> SummaryStyle(
                            MaterialTheme.colorScheme.errorContainer,
                            MaterialTheme.colorScheme.onErrorContainer,
                            MaterialTheme.colorScheme.error,
                            Icons.Rounded.ErrorOutline,
                            stringResource(R.string.video_notif_failed_title),
                        )
                        else -> SummaryStyle(
                            MaterialTheme.colorScheme.primaryContainer,
                            MaterialTheme.colorScheme.onPrimaryContainer,
                            MaterialTheme.colorScheme.primary,
                            Icons.Rounded.WarningAmber,
                            stringResource(R.string.video_notif_partial_title),
                        )
                    }

                    StudioCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("video_results_summary_card"),
                        containerColor = bg,
                        borderColor = iconTint.copy(alpha = 0.35f),
                        cornerRadius = 22.dp,
                        contentPadding = 16.dp,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(fg.copy(alpha = 0.1f)),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(icon, null, tint = iconTint, modifier = Modifier.size(24.dp))
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(text = heading, style = MaterialTheme.typography.titleMedium, color = fg)
                                Text(
                                    text = stringResource(R.string.video_results_summary_counts, okCount, failCount),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = fg.copy(alpha = 0.85f),
                                )
                            }
                        }
                    }
                }

                items(items = batchState.results, key = { it.id }) { result ->
                    ConvertedResultCard(
                        result = result,
                        isCurrentlyPlaying = activeResultId == result.id && isPlaying,
                        onTogglePlay = { togglePlay(result) },
                        onShare = { onShare(result) },
                        onOpenLocation = { onOpenLocation(result) },
                        onEditCover = {
                            releasePlayer()
                            onEditCover(result)
                        },
                    )
                }

                items(items = batchState.failures, key = { "fail_${it.itemId}" }) { failure ->
                    FailureResultCard(failure = failure)
                }

                item(key = "bottom_space") {
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }
}

private data class SummaryStyle(
    val bg: androidx.compose.ui.graphics.Color,
    val fg: androidx.compose.ui.graphics.Color,
    val iconTint: androidx.compose.ui.graphics.Color,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val heading: String,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConvertedResultCard(
    result: ConvertedAudioResult,
    isCurrentlyPlaying: Boolean,
    onTogglePlay: () -> Unit,
    onShare: () -> Unit,
    onOpenLocation: () -> Unit,
    onEditCover: () -> Unit,
) {
    val coverBitmap = rememberVersionedBitmap(result.coverPreviewPath, maxDimension = 300)
    val coverSummary = if (result.embeddedPictureCount > 0) {
        val dims = if (result.coverWidth > 0 && result.coverHeight > 0) {
            "${result.coverWidth}×${result.coverHeight} · "
        } else {
            ""
        }
        "${dims}${FormatUtils.shortMimeLabel(result.coverMimeType)} · ${FormatUtils.formatFileSize(result.coverSizeBytes.toLong())}"
    } else {
        stringResource(R.string.video_cover_src_none)
    }

    StudioCard(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("video_result_card_${result.id}"),
        cornerRadius = 20.dp,
        contentPadding = 14.dp,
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

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = result.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (result.metadata.artist.isNotBlank() || result.metadata.title.isNotBlank()) {
                    val line = listOf(result.metadata.title, result.metadata.artist)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FormatBadgePill(label = result.format.shortLabel)
                    VerificationBadge(verified = result.isMetadataVerified && result.isPlayableVerified)
                    if (result.usedStreamCopy) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(Icons.Rounded.Bolt, null, tint = MaterialTheme.colorScheme.secondary, modifier = Modifier.size(12.dp))
                                Text(
                                    text = stringResource(R.string.video_mode_copy_short),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                            }
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                ResultSpecRow(
                    label = stringResource(R.string.video_result_actual_size_label),
                    value = FormatUtils.formatFileSize(result.fileSizeBytes),
                    highlight = true,
                )
                ResultSpecRow(
                    label = stringResource(R.string.video_result_duration_label),
                    value = FormatUtils.formatDuration(result.durationMs),
                )
                ResultSpecRow(
                    label = stringResource(R.string.video_result_cover_label),
                    value = coverSummary,
                    ltrValue = result.embeddedPictureCount > 0,
                )
                if (result.embeddedPictureCount > 0 && result.originalCoverSizeBytes > 0L && result.coverSizeBytes > 0) {
                    val origB = result.originalCoverSizeBytes
                    val outB = result.coverSizeBytes.toLong()
                    val deltaPct = (((origB - outB).toDouble() / origB.toDouble()) * 100.0).roundToInt()
                    val deltaLabel = when {
                        deltaPct > 0 -> stringResource(R.string.cover_editor_saved_percent, deltaPct)
                        deltaPct < 0 -> stringResource(R.string.cover_editor_size_increased_percent, -deltaPct)
                        else -> stringResource(R.string.cover_editor_size_same)
                    }
                    ResultSpecRow(
                        label = stringResource(R.string.video_result_cover_compression),
                        value = stringResource(
                            R.string.cover_editor_size_before_after,
                            FormatUtils.formatFileSize(origB),
                            FormatUtils.formatFileSize(outB),
                            deltaLabel,
                        ),
                        highlight = deltaPct > 0,
                        ltrValue = false,
                    )
                }
                Text(
                    text = if (result.usedStreamCopy) {
                        stringResource(R.string.video_result_mode_copy)
                    } else {
                        stringResource(R.string.video_result_mode_reencode, result.format.shortLabel)
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                result.qualityComparison?.let { cmp ->
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 6.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    QualityComparisonSection(
                        cmp = cmp,
                        modifier = Modifier.testTag("video_result_quality_cmp_${result.id}"),
                    )
                }
            }
        }
        if (result.embeddedPictureCount > 0) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.video_result_cover_verified_note, result.format.tagStandard),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(
                onClick = onTogglePlay,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("video_result_play_${result.id}"),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp),
            ) {
                Icon(
                    imageVector = if (isCurrentlyPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(
                        if (isCurrentlyPlaying) R.string.video_action_pause else R.string.video_action_play,
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            OutlinedButton(
                onClick = onShare,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("video_result_share_${result.id}"),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp),
            ) {
                Icon(Icons.Rounded.Share, null, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.video_action_share), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = onOpenLocation,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("video_result_folder_${result.id}"),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp),
            ) {
                Icon(Icons.Rounded.FolderOpen, null, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.video_action_open_location), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            OutlinedButton(
                onClick = onEditCover,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("video_result_edit_cover_${result.id}"),
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 10.dp),
            ) {
                Icon(Icons.Rounded.Album, null, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.video_action_edit_cover), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun ResultSpecRow(
    label: String,
    value: String,
    highlight: Boolean = false,
    ltrValue: Boolean = true,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.width(8.dp))
        val valueText = @Composable {
            Text(
                text = value,
                style = if (ltrValue) {
                    MaterialTheme.typography.labelMedium.copy(fontFamily = TechMonoFamily)
                } else {
                    MaterialTheme.typography.labelMedium
                },
                color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (ltrValue) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                valueText()
            }
        } else {
            valueText()
        }
    }
}

@Composable
private fun QualityComparisonSection(
    cmp: AudioQualityComparison,
    modifier: Modifier = Modifier,
) {
    val srcCodec = cmp.sourceCodec.ifBlank { "—" }.uppercase(Locale.US)
    val outCodec = cmp.outputCodec.ifBlank { "—" }.uppercase(Locale.US)
    val srcBitrate = if (cmp.sourceBitrateKbps > 0) "${cmp.sourceBitrateKbps} kbps" else "—"
    val outBitrate = if (cmp.outputBitrateKbps > 0) "${cmp.outputBitrateKbps} kbps" else "—"
    val srcSr = if (cmp.sourceSampleRateHz > 0) String.format(Locale.US, "%.1f kHz", cmp.sourceSampleRateHz / 1000.0) else "—"
    val outSr = if (cmp.outputSampleRateHz > 0) String.format(Locale.US, "%.1f kHz", cmp.outputSampleRateHz / 1000.0) else "—"
    val srcCh = if (cmp.sourceChannels > 0) "${cmp.sourceChannels}ch" else "—"
    val outCh = if (cmp.outputChannels > 0) "${cmp.outputChannels}ch" else "—"
    val srcDur = if (cmp.sourceDurationMs > 0L) FormatUtils.formatDuration(cmp.sourceDurationMs) else "—"
    val outDur = if (cmp.outputDurationMs > 0L) FormatUtils.formatDuration(cmp.outputDurationMs) else "—"

    val modeBannerText = when {
        cmp.usedStreamCopy -> stringResource(R.string.video_quality_cmp_stream_copy)
        cmp.lossyReencodeOccurred -> stringResource(R.string.video_quality_cmp_lossy_reencode)
        else -> stringResource(R.string.video_quality_cmp_lossless_encode)
    }
    val modeBannerColor = when {
        cmp.usedStreamCopy -> MaterialTheme.colorScheme.tertiary
        cmp.lossyReencodeOccurred -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.secondary
    }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(
            text = stringResource(R.string.video_quality_cmp_title),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            text = modeBannerText,
            style = MaterialTheme.typography.labelSmall,
            color = modeBannerColor,
        )
        ResultSpecRow(
            label = stringResource(R.string.video_quality_cmp_codec),
            value = "$srcCodec → $outCodec",
        )
        ResultSpecRow(
            label = stringResource(R.string.video_quality_cmp_bitrate),
            value = "$srcBitrate → $outBitrate",
        )
        ResultSpecRow(
            label = stringResource(R.string.video_quality_cmp_sample_rate),
            value = "$srcSr → $outSr",
        )
        ResultSpecRow(
            label = stringResource(R.string.video_quality_cmp_channels),
            value = "$srcCh → $outCh",
        )
        ResultSpecRow(
            label = stringResource(R.string.video_quality_cmp_duration),
            value = "$srcDur → $outDur",
        )
        ResultSpecRow(
            label = stringResource(R.string.video_quality_cmp_video_track),
            value = stringResource(
                if (!cmp.hasVideoTrack) R.string.video_quality_cmp_no_video
                else R.string.video_quality_cmp_has_video,
            ),
            ltrValue = false,
            highlight = !cmp.hasVideoTrack,
        )
        ResultSpecRow(
            label = stringResource(R.string.video_quality_cmp_playable),
            value = stringResource(
                if (cmp.isPlayable) R.string.video_quality_cmp_yes
                else R.string.video_quality_cmp_no,
            ),
            ltrValue = false,
            highlight = cmp.isPlayable,
        )
    }
}

@Composable
private fun FailureResultCard(failure: ConversionFailure) {
    StudioCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MaterialTheme.colorScheme.errorContainer,
        borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
        cornerRadius = 18.dp,
        contentPadding = 14.dp,
    ) {
        Row(
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = failure.sourceDisplayName,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = failure.reason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f),
                )
            }
        }
    }
}
