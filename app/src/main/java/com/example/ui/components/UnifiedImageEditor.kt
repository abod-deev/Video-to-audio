package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.image.CoverImageProcessor
import com.example.data.image.CropTransform
import com.example.domain.model.CoverAspectRatio
import com.example.domain.model.CoverFillBackground
import com.example.domain.model.CoverFitMode
import com.example.domain.model.CoverImageFormat
import com.example.domain.model.CoverJpegQuality
import com.example.domain.model.CoverOutputSize
import com.example.ui.theme.CropGridLine
import com.example.ui.theme.TechMonoFamily
import com.example.ui.theme.VinylStageColor
import com.example.ui.util.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class UnifiedImageEditorMode {
    EDIT,
    PREVIEW,
}

/**
 * Displays a bitmap preserving its exact original aspect ratio without cropping or distortion.
 */
@Composable
fun AspectPreservingCoverImage(
    bitmap: Bitmap,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = contentDescription,
        contentScale = ContentScale.Fit,
        modifier = modifier,
    )
}

/**
 * Shared image editor body used by both the Audio Cover Editor and Video-to-Audio cover flows.
 * Separates aspect ratio / framing controls from optional resolution & compression controls.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UnifiedImageEditorContent(
    bitmap: Bitmap,
    sourceWidth: Int,
    sourceHeight: Int,
    transform: CropTransform,
    outputSize: CoverOutputSize,
    outputFormat: CoverImageFormat,
    jpegQuality: Int,
    hasTransparency: Boolean,
    originalSizeBytes: Long,
    mode: UnifiedImageEditorMode,
    trackTitle: String,
    trackArtist: String,
    trackAlbum: String,
    durationMs: Long,
    testTagPrefix: String,
    onModeChange: (UnifiedImageEditorMode) -> Unit,
    onTransformChange: (CropTransform) -> Unit,
    onRotate: (Boolean) -> Unit,
    onReset: () -> Unit,
    onPickFromFiles: () -> Unit,
    onSelectOutputSize: (CoverOutputSize) -> Unit,
    onSelectOutputFormat: (CoverImageFormat) -> Unit,
    onSelectJpegQuality: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val targetAspect = remember(bitmap.width, bitmap.height, transform) {
        CoverImageProcessor.resolveTargetAspectRatio(bitmap.width, bitmap.height, transform)
    }
    val sameAsOriginal = remember(bitmap.width, bitmap.height, transform) {
        CoverImageProcessor.isSameAspectAsOriginal(bitmap.width, bitmap.height, transform)
    }
    val willCrop = remember(bitmap.width, bitmap.height, transform) {
        CoverImageProcessor.willCropImage(bitmap.width, bitmap.height, transform)
    }
    val (outW, outH) = remember(bitmap.width, bitmap.height, transform, outputSize) {
        CoverImageProcessor.resolveOutputDimensions(
            sourceWidth = bitmap.width,
            sourceHeight = bitmap.height,
            transform = transform,
            outputSize = outputSize,
        )
    }
    val srcRatioLabel = remember(bitmap.width, bitmap.height) {
        CoverImageProcessor.formatAspectRatioLabel(bitmap.width, bitmap.height)
    }
    val outRatioLabel = remember(outW, outH) {
        CoverImageProcessor.formatAspectRatioLabel(outW, outH)
    }
    val isTransparentOutput = hasTransparency || (
        transform.fitMode == CoverFitMode.FIT &&
            !sameAsOriginal &&
            transform.fillBackground == CoverFillBackground.TRANSPARENT
        )

    val previewData by produceState<Pair<Bitmap, Int>?>(
        initialValue = null,
        bitmap,
        transform,
        outputSize,
        outputFormat,
        jpegQuality,
    ) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val encoded = CoverImageProcessor.cropAndEncode(
                    source = bitmap,
                    transform = transform,
                    outputSize = outputSize,
                    format = outputFormat,
                    jpegQuality = jpegQuality,
                    preserveTransparency = true,
                )
                val decoded = CoverImageProcessor.decodeDisplayBitmap(encoded.data, 768)
                    ?: CoverImageProcessor.renderProcessedBitmap(
                        bitmap,
                        transform.copy(rotationDegrees = 0),
                        outW.coerceAtMost(768),
                        outH.coerceAtMost(768),
                    )
                decoded to encoded.data.size
            }.getOrNull()
        }
    }
    val previewBitmap = previewData?.first
    val estimatedEncodedBytes = previewData?.second?.toLong() ?: 0L

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
                selected = mode == UnifiedImageEditorMode.EDIT,
                onClick = { onModeChange(UnifiedImageEditorMode.EDIT) },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.AspectRatio,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                modifier = Modifier.testTag("${testTagPrefix}_mode_crop"),
            ) {
                Text(stringResource(R.string.cover_editor_mode_crop))
            }
            SegmentedButton(
                selected = mode == UnifiedImageEditorMode.PREVIEW,
                onClick = { onModeChange(UnifiedImageEditorMode.PREVIEW) },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                icon = {
                    Icon(
                        imageVector = Icons.Rounded.Visibility,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                },
                modifier = Modifier.testTag("${testTagPrefix}_mode_preview"),
            ) {
                Text(stringResource(R.string.cover_editor_mode_preview))
            }
        }

        if (mode == UnifiedImageEditorMode.EDIT) {
            UnifiedInteractiveViewport(
                bitmap = bitmap,
                transform = transform,
                targetAspectRatio = targetAspect,
                showGrid = willCrop || !sameAsOriginal,
                testTag = "${testTagPrefix}_viewport",
                onTransformChange = onTransformChange,
            )

            Text(
                text = if (transform.fitMode == CoverFitMode.FIT && !willCrop) {
                    stringResource(R.string.cover_editor_gesture_fit_hint)
                } else {
                    stringResource(R.string.cover_editor_gesture_hint)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            if (willCrop) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Crop,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = stringResource(R.string.cover_editor_crop_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(
                    onClick = { onRotate(false) },
                    modifier = Modifier.testTag("${testTagPrefix}_rotate_left"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.RotateLeft,
                        contentDescription = stringResource(R.string.cd_rotate_left),
                    )
                }
                FilledTonalIconButton(
                    onClick = { onRotate(true) },
                    modifier = Modifier.testTag("${testTagPrefix}_rotate_right"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.RotateRight,
                        contentDescription = stringResource(R.string.cd_rotate_right),
                    )
                }
                FilledTonalIconButton(
                    onClick = onReset,
                    modifier = Modifier.testTag("${testTagPrefix}_reset"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.cd_reset_crop),
                    )
                }
                FilledTonalIconButton(
                    onClick = onPickFromFiles,
                    modifier = Modifier.testTag("${testTagPrefix}_files"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = stringResource(R.string.cover_editor_pick_files),
                    )
                }
            }
        } else {
            UnifiedPreviewStage(
                originalBitmap = bitmap,
                processedBitmap = previewBitmap,
                originalWidth = bitmap.width,
                originalHeight = bitmap.height,
                outputWidth = outW,
                outputHeight = outH,
                originalSizeBytes = originalSizeBytes,
                encodedBytes = estimatedEncodedBytes,
                trackTitle = trackTitle,
                trackArtist = trackArtist,
                trackAlbum = trackAlbum,
                durationMs = durationMs,
            )
        }

        if (min(sourceWidth, sourceHeight) in 1..299) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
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
                            R.string.cover_editor_low_res_warning,
                            sourceWidth,
                            sourceHeight,
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
        }

        // Card 1: Aspect Ratio & Fit/Fill controls (decoupled from resolution!)
        StudioCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 20.dp,
            contentPadding = 16.dp,
        ) {
            Text(
                text = stringResource(R.string.cover_editor_aspect_ratio_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.cover_editor_aspect_ratio_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(8.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CoverAspectRatio.entries.forEach { ratio ->
                    val label = when (ratio) {
                        CoverAspectRatio.ORIGINAL -> stringResource(R.string.cover_editor_ratio_original)
                        CoverAspectRatio.FREE -> stringResource(R.string.cover_editor_ratio_free)
                        else -> ratio.label
                    }
                    FilterChip(
                        selected = transform.aspectRatio == ratio,
                        onClick = {
                            val nextFree = if (ratio == CoverAspectRatio.FREE) {
                                (bitmap.width.toFloat() / bitmap.height.toFloat().coerceAtLeast(1f))
                                    .coerceIn(
                                        CoverImageProcessor.MIN_FREE_ASPECT_RATIO,
                                        CoverImageProcessor.MAX_FREE_ASPECT_RATIO,
                                    )
                            } else {
                                transform.freeAspectRatio
                            }
                            onTransformChange(
                                transform.copy(
                                    aspectRatio = ratio,
                                    freeAspectRatio = nextFree,
                                    scale = 1f,
                                    offsetXFraction = 0f,
                                    offsetYFraction = 0f,
                                ),
                            )
                        },
                        label = { Text(label) },
                        modifier = Modifier.testTag("${testTagPrefix}_ratio_${ratio.name.lowercase()}"),
                    )
                }
            }

            if (transform.aspectRatio == CoverAspectRatio.FREE) {
                Spacer(modifier = Modifier.height(10.dp))
                val ratioFormatted = remember(transform.freeAspectRatio) {
                    val r = transform.freeAspectRatio
                    if (r >= 1f) String.format(Locale.US, "%.2f:1", r)
                    else String.format(Locale.US, "1:%.2f", 1f / r)
                }
                Text(
                    text = stringResource(R.string.cover_editor_free_ratio_label, ratioFormatted),
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = TechMonoFamily),
                    color = MaterialTheme.colorScheme.primary,
                )
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Slider(
                        value = transform.freeAspectRatio,
                        onValueChange = { nextRatio ->
                            onTransformChange(
                                transform.copy(
                                    freeAspectRatio = nextRatio.coerceIn(
                                        CoverImageProcessor.MIN_FREE_ASPECT_RATIO,
                                        CoverImageProcessor.MAX_FREE_ASPECT_RATIO,
                                    ),
                                    offsetXFraction = 0f,
                                    offsetYFraction = 0f,
                                ),
                            )
                        },
                        valueRange = 0.4f..2.5f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("${testTagPrefix}_free_ratio_slider"),
                    )
                }
            }

            if (!sameAsOriginal) {
                HorizontalDivider(
                    modifier = Modifier.padding(vertical = 12.dp),
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                Text(
                    text = stringResource(R.string.cover_editor_fit_mode_title),
                    style = MaterialTheme.typography.titleSmall,
                )
                Spacer(modifier = Modifier.height(6.dp))
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = transform.fitMode == CoverFitMode.FIT,
                        onClick = {
                            onTransformChange(
                                transform.copy(
                                    fitMode = CoverFitMode.FIT,
                                    scale = 1f,
                                    offsetXFraction = 0f,
                                    offsetYFraction = 0f,
                                ),
                            )
                        },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                        icon = { Icon(Icons.Rounded.FitScreen, null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("${testTagPrefix}_fit_contain"),
                    ) {
                        Text(
                            text = stringResource(R.string.cover_editor_fit_contain),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    SegmentedButton(
                        selected = transform.fitMode == CoverFitMode.FILL,
                        onClick = {
                            onTransformChange(
                                transform.copy(
                                    fitMode = CoverFitMode.FILL,
                                    scale = 1f,
                                    offsetXFraction = 0f,
                                    offsetYFraction = 0f,
                                ),
                            )
                        },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                        icon = { Icon(Icons.Rounded.Crop, null, modifier = Modifier.size(16.dp)) },
                        modifier = Modifier.testTag("${testTagPrefix}_fit_fill"),
                    ) {
                        Text(
                            text = stringResource(R.string.cover_editor_fit_fill),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(
                        if (transform.fitMode == CoverFitMode.FIT) {
                            R.string.cover_editor_fit_contain_hint
                        } else {
                            R.string.cover_editor_fit_fill_hint
                        },
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                if (transform.fitMode == CoverFitMode.FIT) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = stringResource(R.string.cover_editor_fill_bg_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        CoverFillBackground.entries.forEach { bg ->
                            val bgLabel = when (bg) {
                                CoverFillBackground.BLUR -> stringResource(R.string.cover_editor_bg_blur)
                                CoverFillBackground.DARK -> stringResource(R.string.cover_editor_bg_dark)
                                CoverFillBackground.LIGHT -> stringResource(R.string.cover_editor_bg_light)
                                CoverFillBackground.AMBIENT -> stringResource(R.string.cover_editor_bg_ambient)
                                CoverFillBackground.TRANSPARENT -> stringResource(R.string.cover_editor_bg_transparent)
                            }
                            FilterChip(
                                selected = transform.fillBackground == bg,
                                onClick = {
                                    onTransformChange(transform.copy(fillBackground = bg))
                                    if (bg == CoverFillBackground.TRANSPARENT) {
                                        onSelectOutputFormat(CoverImageFormat.PNG)
                                    }
                                },
                                label = { Text(bgLabel) },
                                modifier = Modifier.testTag("${testTagPrefix}_bg_${bg.name.lowercase()}"),
                            )
                        }
                    }
                }
            }
        }

        // Card 2: Independent Resolution & Compression controls
        StudioCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 20.dp,
            contentPadding = 16.dp,
        ) {
            Text(
                text = stringResource(
                    R.string.cover_editor_source_info,
                    bitmap.width,
                    bitmap.height,
                    srcRatioLabel,
                    outW,
                    outH,
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.testTag("${testTagPrefix}_dims_readout"),
            )
            if (originalSizeBytes > 0L && estimatedEncodedBytes > 0L) {
                Spacer(modifier = Modifier.height(4.dp))
                val deltaPct = (((originalSizeBytes - estimatedEncodedBytes).toDouble() / originalSizeBytes.toDouble()) * 100.0).roundToInt()
                val deltaLabel = when {
                    deltaPct > 0 -> stringResource(R.string.cover_editor_saved_percent, deltaPct)
                    deltaPct < 0 -> stringResource(R.string.cover_editor_size_increased_percent, -deltaPct)
                    else -> stringResource(R.string.cover_editor_size_same)
                }
                Text(
                    text = stringResource(
                        R.string.cover_editor_size_before_after,
                        FormatUtils.formatFileSize(originalSizeBytes),
                        FormatUtils.formatFileSize(estimatedEncodedBytes),
                        deltaLabel,
                    ),
                    style = MaterialTheme.typography.labelMedium.copy(fontFamily = TechMonoFamily),
                    color = if (deltaPct > 0) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("${testTagPrefix}_size_comparison"),
                )
            } else if (estimatedEncodedBytes > 0L) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(
                        R.string.cover_editor_estimated_output_size,
                        FormatUtils.formatFileSize(estimatedEncodedBytes),
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.cover_editor_output_size),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = stringResource(R.string.cover_editor_output_size_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CoverOutputSize.entries.forEach { sizeOption ->
                    val label = sizeOption.pixels?.let { "${it}px" }
                        ?: stringResource(R.string.cover_editor_size_original)
                    FilterChip(
                        selected = outputSize == sizeOption,
                        onClick = { onSelectOutputSize(sizeOption) },
                        label = { Text(label) },
                        modifier = Modifier.testTag("${testTagPrefix}_size_${sizeOption.name.lowercase()}"),
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.cover_editor_output_format),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(modifier = Modifier.height(6.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                CoverImageFormat.entries.forEach { fmt ->
                    FilterChip(
                        selected = outputFormat == fmt,
                        onClick = { onSelectOutputFormat(fmt) },
                        label = { Text(fmt.label) },
                        modifier = Modifier.testTag("${testTagPrefix}_fmt_${fmt.name.lowercase()}"),
                    )
                }
            }

            if (isTransparentOutput) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = stringResource(R.string.cover_editor_transparency_preserved),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            } else if (outputFormat == CoverImageFormat.JPEG) {
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.cover_editor_jpeg_quality),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = stringResource(R.string.cover_editor_jpeg_quality_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(modifier = Modifier.height(6.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    CoverJpegQuality.entries.forEach { preset ->
                        val label = if (preset == CoverJpegQuality.DEFAULT) {
                            stringResource(R.string.cover_editor_jpeg_default_chip)
                        } else {
                            "${preset.percent}%"
                        }
                        FilterChip(
                            selected = jpegQuality == preset.percent,
                            onClick = { onSelectJpegQuality(preset.percent) },
                            label = { Text(label) },
                            modifier = Modifier.testTag("${testTagPrefix}_jpeg_quality_${preset.percent}"),
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.cover_editor_exif_stripped_note),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (outRatioLabel != srcRatioLabel) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${srcRatioLabel} → ${outRatioLabel}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
        }
    }
}

@Composable
fun CropConfirmationDialog(
    ratioLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Crop,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
            )
        },
        title = {
            Text(
                text = stringResource(R.string.cover_editor_crop_confirm_title),
                style = MaterialTheme.typography.headlineSmall,
            )
        },
        text = {
            Text(
                text = stringResource(R.string.cover_editor_crop_confirm_body, ratioLabel),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.testTag("crop_confirm_yes_button"),
            ) {
                Text(stringResource(R.string.cover_editor_crop_confirm_yes))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        },
    )
}

@Composable
private fun UnifiedInteractiveViewport(
    bitmap: Bitmap,
    transform: CropTransform,
    targetAspectRatio: Float,
    showGrid: Boolean,
    testTag: String,
    onTransformChange: (CropTransform) -> Unit,
) {
    val imageBitmap = remember(bitmap) { bitmap.asImageBitmap() }
    val ambientBgColor = remember(bitmap, transform.fillBackground) {
        if (transform.fillBackground == CoverFillBackground.BLUR ||
            transform.fillBackground == CoverFillBackground.TRANSPARENT
        ) {
            null
        } else {
            Color(CoverImageProcessor.resolveFillBackgroundArgb(bitmap, transform.fillBackground))
        }
    }
    val blurBitmap = remember(bitmap, transform.fillBackground) {
        if (transform.fillBackground == CoverFillBackground.BLUR) {
            val tinyW = 28
            val tinyH = max(12, (28f * bitmap.height / bitmap.width.coerceAtLeast(1)).roundToInt().coerceAtMost(48))
            runCatching { Bitmap.createScaledBitmap(bitmap, tinyW, tinyH, true).asImageBitmap() }.getOrNull()
        } else {
            null
        }
    }
    val accent = MaterialTheme.colorScheme.primary
    val latestTransform by rememberUpdatedState(transform)
    val latestCallback by rememberUpdatedState(onTransformChange)
    val density = LocalDensity.current

    val clampedAspect = targetAspectRatio.coerceIn(0.4f, 2.5f)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 360.dp),
        contentAlignment = Alignment.Center,
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .widthIn(max = 360.dp)
                .aspectRatio(clampedAspect)
                .clip(RoundedCornerShape(22.dp))
                .background(VinylStageColor)
                .testTag(testTag),
        ) {
            val vpW = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val vpH = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(bitmap, vpW, vpH, targetAspectRatio, transform.fitMode) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val current = latestTransform
                            val newScale = (current.scale * zoom).coerceIn(1f, 6f)
                            val (maxX, maxY) = CoverImageProcessor.maxOffsetFractions(
                                bitmapWidth = bitmap.width,
                                bitmapHeight = bitmap.height,
                                targetAspectRatio = targetAspectRatio,
                                scale = newScale,
                                fitMode = current.fitMode,
                            )
                            val newX = (current.offsetXFraction + pan.x / vpW).coerceIn(-maxX, maxX)
                            val newY = (current.offsetYFraction + pan.y / vpH).coerceIn(-maxY, maxY)
                            latestCallback(
                                current.copy(
                                    scale = newScale,
                                    offsetXFraction = newX,
                                    offsetYFraction = newY,
                                ),
                            )
                        }
                    },
            ) {
                val outW = size.width
                val outH = size.height
                val bw = bitmap.width.toFloat().coerceAtLeast(1f)
                val bh = bitmap.height.toFloat().coerceAtLeast(1f)
                val sameAspect = CoverImageProcessor.isSameAspectAsOriginal(
                    bitmap.width,
                    bitmap.height,
                    transform,
                )

                if (transform.fitMode == CoverFitMode.FIT && !sameAspect) {
                    when (transform.fillBackground) {
                        CoverFillBackground.TRANSPARENT -> {
                            drawCheckerboard()
                        }
                        CoverFillBackground.BLUR -> {
                            if (blurBitmap != null) {
                                val bgScale = max(outW / blurBitmap.width.toFloat(), outH / blurBitmap.height.toFloat())
                                val dx = (outW - blurBitmap.width * bgScale) / 2f
                                val dy = (outH - blurBitmap.height * bgScale) / 2f
                                withTransform({
                                    translate(dx, dy)
                                    scale(bgScale, bgScale, Offset.Zero)
                                }) {
                                    drawImage(blurBitmap)
                                }
                                drawRect(Color(0x55000000))
                            }
                        }
                        else -> {
                            drawRect(ambientBgColor ?: VinylStageColor)
                        }
                    }
                }

                val baseScale = if (transform.fitMode == CoverFitMode.FILL) {
                    max(outW / bw, outH / bh)
                } else {
                    min(outW / bw, outH / bh)
                }
                val scale = transform.scale.coerceIn(1f, 6f)
                val drawScale = baseScale * scale
                val (maxX, maxY) = CoverImageProcessor.maxOffsetFractions(
                    bitmap.width,
                    bitmap.height,
                    targetAspectRatio,
                    scale,
                    transform.fitMode,
                )
                val clampedX = transform.offsetXFraction.coerceIn(-maxX, maxX)
                val clampedY = transform.offsetYFraction.coerceIn(-maxY, maxY)
                val dx = (outW - bw * drawScale) / 2f + clampedX * outW
                val dy = (outH - bh * drawScale) / 2f + clampedY * outH

                withTransform({
                    translate(left = dx, top = dy)
                    scale(scaleX = drawScale, scaleY = drawScale, pivot = Offset.Zero)
                }) {
                    drawImage(
                        image = imageBitmap,
                        srcOffset = IntOffset.Zero,
                        srcSize = IntSize(bitmap.width, bitmap.height),
                        dstOffset = IntOffset.Zero,
                        dstSize = IntSize(bitmap.width, bitmap.height),
                    )
                }

                if (showGrid) {
                    val gridStroke = 1.dp.toPx()
                    drawLine(CropGridLine, Offset(outW / 3f, 0f), Offset(outW / 3f, outH), gridStroke)
                    drawLine(CropGridLine, Offset(outW * 2f / 3f, 0f), Offset(outW * 2f / 3f, outH), gridStroke)
                    drawLine(CropGridLine, Offset(0f, outH / 3f), Offset(outW, outH / 3f), gridStroke)
                    drawLine(CropGridLine, Offset(0f, outH * 2f / 3f), Offset(outW, outH * 2f / 3f), gridStroke)
                }

                val pad = 10.dp.toPx()
                withTransform({ translate(pad, pad) }) {
                    drawCornerBrackets(
                        color = accent,
                        length = min(22.dp.toPx(), min(outW, outH) / 4f),
                        strokeWidth = 3.dp.toPx(),
                        width = (outW - pad * 2f).coerceAtLeast(1f),
                        height = (outH - pad * 2f).coerceAtLeast(1f),
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawCheckerboard() {
    val tile = 14.dp.toPx()
    val cols = (size.width / tile).toInt() + 1
    val rows = (size.height / tile).toInt() + 1
    for (r in 0..rows) {
        for (c in 0..cols) {
            val isDark = (r + c) % 2 == 0
            drawRect(
                color = if (isDark) Color(0xFF2B2B30) else Color(0xFF3E3E46),
                topLeft = Offset(c * tile, r * tile),
                size = androidx.compose.ui.geometry.Size(tile, tile),
            )
        }
    }
}

fun DrawScope.drawCornerBrackets(
    color: Color,
    length: Float,
    strokeWidth: Float,
    width: Float = size.width,
    height: Float = size.height,
) {
    val cap = StrokeCap.Round
    drawLine(color, Offset(0f, 0f), Offset(length, 0f), strokeWidth, cap)
    drawLine(color, Offset(0f, 0f), Offset(0f, length), strokeWidth, cap)
    drawLine(color, Offset(width, 0f), Offset(width - length, 0f), strokeWidth, cap)
    drawLine(color, Offset(width, 0f), Offset(width, length), strokeWidth, cap)
    drawLine(color, Offset(0f, height), Offset(length, height), strokeWidth, cap)
    drawLine(color, Offset(0f, height), Offset(0f, height - length), strokeWidth, cap)
    drawLine(color, Offset(width, height), Offset(width - length, height), strokeWidth, cap)
    drawLine(color, Offset(width, height), Offset(width, height - length), strokeWidth, cap)
}

@Composable
private fun UnifiedPreviewStage(
    originalBitmap: Bitmap,
    processedBitmap: Bitmap?,
    originalWidth: Int,
    originalHeight: Int,
    outputWidth: Int,
    outputHeight: Int,
    originalSizeBytes: Long,
    encodedBytes: Long,
    trackTitle: String,
    trackArtist: String,
    trackAlbum: String,
    durationMs: Long,
) {
    val displayTitle = trackTitle.ifBlank { stringResource(R.string.details_unknown_value) }
    val displayArtist = trackArtist.ifBlank { stringResource(R.string.details_unknown_value) }
    val totalStr = FormatUtils.formatDuration(durationMs)
    val elapsedStr = if (durationMs > 0L) FormatUtils.formatDuration((durationMs * 0.34).roundToInt().toLong()) else "—"
    val origAspect = (originalWidth.toFloat() / originalHeight.coerceAtLeast(1).toFloat()).coerceIn(0.45f, 2.2f)
    val outAspect = (outputWidth.toFloat() / outputHeight.coerceAtLeast(1).toFloat()).coerceIn(0.45f, 2.2f)

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            StudioCard(
                modifier = Modifier.weight(1f),
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                cornerRadius = 16.dp,
                contentPadding = 10.dp,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(VinylStageColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(
                        bitmap = originalBitmap.asImageBitmap(),
                        contentDescription = stringResource(R.string.cover_editor_compare_original),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .aspectRatio(origAspect)
                            .fillMaxSize(),
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.cover_editor_compare_original),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${originalWidth}×${originalHeight}" + if (originalSizeBytes > 0L) " · ${FormatUtils.formatFileSize(originalSizeBytes)}" else "",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            StudioCard(
                modifier = Modifier.weight(1f),
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                cornerRadius = 16.dp,
                contentPadding = 10.dp,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(VinylStageColor),
                    contentAlignment = Alignment.Center,
                ) {
                    processedBitmap?.let {
                        Image(
                            bitmap = it.asImageBitmap(),
                            contentDescription = stringResource(R.string.cover_editor_compare_processed),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .aspectRatio(outAspect)
                                .fillMaxSize(),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = stringResource(R.string.cover_editor_compare_processed),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${outputWidth}×${outputHeight}" + if (encodedBytes > 0L) " · ${FormatUtils.formatFileSize(encodedBytes)}" else "",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Text(
            text = stringResource(R.string.cover_editor_preview_now_playing),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        StudioCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            cornerRadius = 24.dp,
            contentPadding = 18.dp,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 260.dp)
                    .align(Alignment.CenterHorizontally),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .aspectRatio(outAspect)
                        .clip(RoundedCornerShape(18.dp))
                        .background(VinylStageColor),
                ) {
                    processedBitmap?.let {
                        Image(
                            bitmap = it.asImageBitmap(),
                            contentDescription = stringResource(R.string.cd_album_cover),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(text = displayTitle, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = if (trackAlbum.isNotBlank()) "$displayArtist · $trackAlbum" else displayArtist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.height(12.dp))
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.34f)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(elapsedStr, style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(totalStr, style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily), color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        Text(
            text = stringResource(R.string.cover_editor_preview_list_item),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        StudioCard(
            modifier = Modifier.fillMaxWidth(),
            cornerRadius = 16.dp,
            contentPadding = 10.dp,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(VinylStageColor),
                    contentAlignment = Alignment.Center,
                ) {
                    processedBitmap?.let {
                        Image(
                            bitmap = it.asImageBitmap(),
                            contentDescription = stringResource(R.string.cd_album_cover),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(displayTitle, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(displayArtist, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.PlayArrow, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
