package com.example.video.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.SurfaceTexture
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VideocamOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ui.components.StudioCard
import com.example.ui.theme.TechMonoFamily
import com.example.ui.theme.VinylStageColor
import com.example.ui.theme.VinylStageForeground
import com.example.ui.theme.VinylStageScrim
import com.example.ui.util.FormatUtils
import com.example.video.model.BatchEstimatedAudioSize
import com.example.video.model.ConvertedAudioResult
import com.example.video.model.EstimatedAudioSize
import com.example.video.model.OriginalArtworkOrigin
import com.example.video.model.VideoCoverSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToLong

@Composable
fun rememberVersionedBitmap(
    path: String?,
    revision: Long = 0L,
    maxDimension: Int = 1024,
): Bitmap? {
    val bitmap by produceState<Bitmap?>(initialValue = null, path, revision, maxDimension) {
        value = if (path.isNullOrBlank()) {
            null
        } else {
            withContext(Dispatchers.IO) {
                decodeDownsampledFile(path, maxDimension)
            }
        }
    }
    return bitmap
}

internal fun decodeDownsampledFile(path: String, maxDimension: Int): Bitmap? {
    return runCatching {
        val file = File(path)
        if (!file.exists() || !file.isFile) return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return@runCatching null
        val longest = max(w, h)
        val sample = if (longest > maxDimension) {
            max(1, Integer.highestOneBit(ceil(longest.toDouble() / maxDimension).toInt()))
        } else {
            1
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        BitmapFactory.decodeFile(file.absolutePath, opts)
    }.getOrNull()
}

@Composable
fun videoCoverOriginLabel(
    source: VideoCoverSource,
    origin: OriginalArtworkOrigin,
): String = when (source) {
    VideoCoverSource.OriginalThumbnail -> when (origin) {
        OriginalArtworkOrigin.EMBEDDED -> stringResource(R.string.video_cover_origin_embedded)
        OriginalArtworkOrigin.SYSTEM -> stringResource(R.string.video_cover_origin_system)
        OriginalArtworkOrigin.NONE -> stringResource(R.string.video_cover_origin_none)
    }
    is VideoCoverSource.VideoFrame -> stringResource(R.string.video_cover_origin_frame)
    is VideoCoverSource.GalleryImage -> stringResource(R.string.video_cover_origin_gallery)
    VideoCoverSource.None -> stringResource(R.string.video_cover_origin_none)
}

@Composable
fun videoCoverSourceLabel(source: VideoCoverSource): String =
    videoCoverOriginLabel(source, OriginalArtworkOrigin.NONE)

@Composable
fun formatEstimatedAudioSizeText(estimate: EstimatedAudioSize): String = when (estimate) {
    is EstimatedAudioSize.ExactEstimate -> stringResource(
        R.string.video_estimated_size_approx,
        FormatUtils.formatFileSize(estimate.estimatedBytes),
    )
    is EstimatedAudioSize.VariableRange -> stringResource(
        R.string.video_estimated_size_range,
        FormatUtils.formatFileSize(estimate.minBytes),
        FormatUtils.formatFileSize(estimate.maxBytes),
    )
    is EstimatedAudioSize.Unknown -> stringResource(R.string.video_estimated_size_unknown)
}

@Composable
fun formatBatchEstimatedAudioSizeText(batch: BatchEstimatedAudioSize): String = when {
    batch.maxTotalBytes <= 0L -> stringResource(R.string.video_estimated_size_unknown)
    batch.minTotalBytes == batch.maxTotalBytes && !batch.hasVariableOrUnknown -> stringResource(
        R.string.video_estimated_size_approx,
        FormatUtils.formatFileSize(batch.minTotalBytes),
    )
    batch.minTotalBytes < batch.maxTotalBytes -> stringResource(
        R.string.video_estimated_size_range,
        FormatUtils.formatFileSize(batch.minTotalBytes),
        FormatUtils.formatFileSize(batch.maxTotalBytes),
    )
    else -> stringResource(
        R.string.video_estimated_size_approx,
        FormatUtils.formatFileSize(batch.maxTotalBytes),
    )
}

@Composable
fun EstimatedAudioSizeCard(
    estimate: EstimatedAudioSize,
    effectiveDurationMs: Long,
    modifier: Modifier = Modifier,
) {
    val sizeText = formatEstimatedAudioSizeText(estimate)
    val durationLabel = if (effectiveDurationMs > 0L) {
        FormatUtils.formatDuration(effectiveDurationMs)
    } else {
        "—"
    }
    val detailNote = when (estimate) {
        is EstimatedAudioSize.ExactEstimate -> if (estimate.isStreamCopy) {
            stringResource(
                R.string.video_estimated_size_copy_note,
                estimate.targetBitrateKbps,
                durationLabel,
            )
        } else {
            stringResource(
                R.string.video_estimated_size_bitrate_note,
                estimate.targetBitrateKbps,
                durationLabel,
            )
        }
        is EstimatedAudioSize.VariableRange -> {
            val srKhz = String.format(Locale.US, "%.1f kHz", estimate.sampleRateHz / 1000.0)
            stringResource(
                R.string.video_estimated_size_flac_note,
                "$srKhz · ${estimate.channels}ch",
            )
        }
        is EstimatedAudioSize.Unknown -> stringResource(R.string.video_estimated_size_copy_unknown_note)
    }
    val coverNote = if (estimate.coverBytes > 0L) {
        stringResource(
            R.string.video_estimated_size_cover_note,
            FormatUtils.formatFileSize(estimate.coverBytes),
        )
    } else {
        stringResource(R.string.video_estimated_size_no_cover_note)
    }

    StudioCard(
        modifier = modifier
            .fillMaxWidth()
            .testTag("video_estimated_size_card"),
        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f),
        borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
        cornerRadius = 22.dp,
        contentPadding = 16.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.DataUsage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = stringResource(R.string.video_estimated_size_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Text(
                        text = sizeText,
                        style = MaterialTheme.typography.titleLarge.copy(fontFamily = TechMonoFamily),
                        color = MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = detailNote,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.9f),
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = coverNote,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.78f),
        )
    }
}

fun formatEtaDuration(etaMs: Long?): String {
    if (etaMs == null || etaMs <= 0L) return "—"
    val totalSeconds = ((etaMs + 999L) / 1000L).coerceAtLeast(1L)
    val mins = totalSeconds / 60L
    val secs = totalSeconds % 60L
    return String.format(Locale.US, "%02d:%02d", mins, secs)
}

/**
 * Compact TextureView-backed native video preview player that clips cleanly inside
 * scrollable Compose layouts and gracefully falls back to the extracted thumbnail
 * if the container/codec is unsupported by MediaPlayer (e.g. legacy AVI).
 */
@Composable
fun CompactVideoPreviewPlayer(
    videoUriString: String,
    fallbackThumbnailPath: String?,
    videoDurationMs: Long,
    onCaptureFrame: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val fallbackBitmap = rememberVersionedBitmap(fallbackThumbnailPath, maxDimension = 900)

    var player by remember(videoUriString) { mutableStateOf<MediaPlayer?>(null) }
    var isPrepared by remember(videoUriString) { mutableStateOf(false) }
    var isPlaying by remember(videoUriString) { mutableStateOf(false) }
    var isMuted by remember(videoUriString) { mutableStateOf(false) }
    var hasError by remember(videoUriString) { mutableStateOf(false) }
    var positionMs by remember(videoUriString) { mutableLongStateOf(0L) }
    var durationMs by remember(videoUriString) { mutableLongStateOf(videoDurationMs.coerceAtLeast(0L)) }
    var isSeeking by remember(videoUriString) { mutableStateOf(false) }
    var surfaceRef by remember(videoUriString) { mutableStateOf<Surface?>(null) }

    LaunchedEffect(isPlaying, isPrepared, isSeeking, player) {
        while (isPlaying && isPrepared && !isSeeking) {
            val mp = player ?: break
            runCatching {
                positionMs = mp.currentPosition.toLong().coerceAtLeast(0L)
            }
            delay(200L)
        }
    }

    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                runCatching {
                    val mp = player
                    if (mp != null && mp.isPlaying) {
                        mp.pause()
                        isPlaying = false
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(videoUriString) {
        onDispose {
            runCatching { player?.stop() }
            runCatching { player?.release() }
            player = null
            runCatching { surfaceRef?.release() }
            surfaceRef = null
        }
    }

    val totalForSlider = max(durationMs, videoDurationMs).coerceAtLeast(1L)

    Column(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 560.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(20.dp))
                .background(VinylStageColor),
            contentAlignment = Alignment.Center,
        ) {
            if (!hasError) {
                AndroidView(
                    factory = { ctx ->
                        TextureView(ctx).apply {
                            surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int) {
                                    val newSurface = Surface(st)
                                    surfaceRef?.release()
                                    surfaceRef = newSurface
                                    runCatching {
                                        val mp = MediaPlayer().apply {
                                            setAudioAttributes(
                                                AudioAttributes.Builder()
                                                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                                    .build(),
                                            )
                                            setDataSource(ctx, Uri.parse(videoUriString))
                                            setSurface(newSurface)
                                            setOnPreparedListener { prepared ->
                                                isPrepared = true
                                                if (prepared.duration > 0) {
                                                    durationMs = prepared.duration.toLong()
                                                }
                                                prepared.seekTo(1)
                                            }
                                            setOnCompletionListener {
                                                isPlaying = false
                                                positionMs = durationMs
                                            }
                                            setOnErrorListener { _, _, _ ->
                                                hasError = true
                                                isPrepared = false
                                                isPlaying = false
                                                true
                                            }
                                            prepareAsync()
                                        }
                                        player = mp
                                    }.onFailure {
                                        hasError = true
                                    }
                                }

                                override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) = Unit

                                override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                    runCatching { player?.setSurface(null) }
                                    runCatching { player?.release() }
                                    player = null
                                    runCatching { surfaceRef?.release() }
                                    surfaceRef = null
                                    isPrepared = false
                                    isPlaying = false
                                    return true
                                }

                                override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                            }
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }

            if (hasError || !isPrepared) {
                if (fallbackBitmap != null) {
                    Image(
                        bitmap = fallbackBitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.video_cd_preview),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (hasError) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = VinylStageScrim,
                        modifier = Modifier.padding(16.dp),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VideocamOff,
                                contentDescription = null,
                                tint = VinylStageForeground,
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                text = stringResource(R.string.video_preview_unsupported),
                                style = MaterialTheme.typography.bodySmall,
                                color = VinylStageForeground,
                            )
                        }
                    }
                }
            }

            if (!hasError && isPrepared) {
                IconButton(
                    onClick = {
                        val mp = player ?: return@IconButton
                        runCatching {
                            if (mp.isPlaying) {
                                mp.pause()
                                isPlaying = false
                            } else {
                                if (positionMs >= totalForSlider - 150L) {
                                    mp.seekTo(0)
                                    positionMs = 0L
                                }
                                mp.start()
                                isPlaying = true
                            }
                        }
                    },
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(VinylStageScrim)
                        .testTag("video_player_toggle_button"),
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(
                            if (isPlaying) R.string.video_cd_pause else R.string.video_cd_play,
                        ),
                        tint = VinylStageForeground,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
        }

        if (!hasError && isPrepared) {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = FormatUtils.formatDuration(positionMs),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = positionMs.coerceIn(0L, totalForSlider).toFloat(),
                        onValueChange = { value ->
                            isSeeking = true
                            positionMs = value.roundToLong()
                        },
                        onValueChangeFinished = {
                            isSeeking = false
                            runCatching { player?.seekTo(positionMs.toInt()) }
                        },
                        valueRange = 0f..totalForSlider.toFloat(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("video_player_seek_slider"),
                    )
                    Text(
                        text = FormatUtils.formatDuration(totalForSlider),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    IconButton(
                        onClick = {
                            isMuted = !isMuted
                            val vol = if (isMuted) 0f else 1f
                            runCatching { player?.setVolume(vol, vol) }
                        },
                        modifier = Modifier.testTag("video_player_mute_button"),
                    ) {
                        Icon(
                            imageVector = if (isMuted) {
                                Icons.AutoMirrored.Rounded.VolumeOff
                            } else {
                                Icons.AutoMirrored.Rounded.VolumeUp
                            },
                            contentDescription = stringResource(R.string.video_cd_mute),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }

            FilledTonalButton(
                onClick = {
                    runCatching {
                        val mp = player
                        if (mp != null && mp.isPlaying) {
                            mp.pause()
                            isPlaying = false
                        }
                    }
                    onCaptureFrame(positionMs)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("video_capture_frame_button"),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.CameraAlt,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.video_capture_current_frame))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoFramePickerSheet(
    state: FramePickerState,
    durationMs: Long,
    onTimestampDrag: (Long) -> Unit,
    onRequestFrame: (Long) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val previewBitmap = rememberVersionedBitmap(state.previewFilePath, state.previewRevision, maxDimension = 1024)
    val safeDuration = durationMs.coerceAtLeast(1L)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.video_frame_picker_title),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("frame_picker_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.action_close),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(RoundedCornerShape(18.dp))
                    .background(VinylStageColor),
                contentAlignment = Alignment.Center,
            ) {
                if (previewBitmap != null) {
                    Image(
                        bitmap = previewBitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.video_cd_preview),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else if (!state.isLoadingFrame) {
                    Text(
                        text = stringResource(R.string.video_frame_picker_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = VinylStageForeground.copy(alpha = 0.7f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(16.dp),
                    )
                }

                if (state.isLoadingFrame) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(VinylStageScrim),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.2.dp,
                            color = VinylStageForeground,
                        )
                    }
                }

                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp),
                    shape = RoundedCornerShape(8.dp),
                    color = VinylStageScrim,
                ) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = if (state.selectedTimestampMs == 0L) {
                                "00:00"
                            } else {
                                FormatUtils.formatDuration(state.selectedTimestampMs)
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                            color = VinylStageForeground,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            if (state.filmstrip.isNotEmpty()) {
                val nearest = state.filmstrip.minByOrNull { abs(it.timestampMs - state.selectedTimestampMs) }
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        state.filmstrip.forEachIndexed { index, frame ->
                            val bmp = rememberVersionedBitmap(frame.filePath, maxDimension = 200)
                            val selected = nearest?.timestampMs == frame.timestampMs
                            Box(
                                modifier = Modifier
                                    .size(width = 72.dp, height = 52.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(VinylStageColor)
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                    )
                                    .clickable { onRequestFrame(frame.timestampMs) }
                                    .testTag("frame_picker_thumb_$index"),
                            ) {
                                bmp?.let {
                                    Image(
                                        bitmap = it.asImageBitmap(),
                                        contentDescription = stringResource(R.string.video_cd_filmstrip_frame),
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (state.isLoadingFilmstrip) {
                Text(
                    text = stringResource(R.string.video_frame_picker_loading_strip),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "00:00",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = state.selectedTimestampMs.coerceIn(0L, safeDuration).toFloat(),
                        onValueChange = { onTimestampDrag(it.roundToLong()) },
                        onValueChangeFinished = { onRequestFrame(state.selectedTimestampMs) },
                        valueRange = 0f..safeDuration.toFloat(),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("frame_picker_slider"),
                    )
                    Text(
                        text = FormatUtils.formatDuration(safeDuration),
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Button(
                onClick = onConfirm,
                enabled = !state.isLoadingFrame && !state.previewFilePath.isNullOrBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("frame_picker_confirm_button"),
                shape = RoundedCornerShape(14.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.video_frame_picker_confirm))
            }
        }
    }
}

@Composable
fun InlineAudioPreviewBar(
    result: ConvertedAudioResult,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val thumb = rememberVersionedBitmap(result.coverPreviewPath, maxDimension = 180)
    val safeDuration = max(durationMs, result.durationMs).coerceAtLeast(1L)
    val title = result.metadata.title.ifBlank { result.displayName.substringBeforeLast('.') }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(VinylStageColor),
                ) {
                    if (thumb != null) {
                        Image(
                            bitmap = thumb.asImageBitmap(),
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

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = "${if (positionMs == 0L) "00:00" else FormatUtils.formatDuration(positionMs)} / ${FormatUtils.formatDuration(safeDuration)}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                FilledTonalIconButton(
                    onClick = onTogglePlay,
                    modifier = Modifier.testTag("audio_preview_toggle_button"),
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = stringResource(
                            if (isPlaying) R.string.video_cd_pause else R.string.video_cd_play,
                        ),
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier.testTag("audio_preview_close_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.action_close),
                    )
                }
            }

            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Slider(
                    value = positionMs.coerceIn(0L, safeDuration).toFloat(),
                    onValueChange = { onSeek(it.roundToLong()) },
                    valueRange = 0f..safeDuration.toFloat(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("audio_preview_slider"),
                )
            }
        }
    }
}
