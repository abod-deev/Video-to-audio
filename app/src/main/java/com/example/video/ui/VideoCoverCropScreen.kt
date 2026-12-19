package com.example.video.ui

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.image.CoverImageProcessor
import com.example.data.image.CropTransform
import com.example.data.image.LoadedSourceImage
import com.example.domain.model.CoverImageFormat
import com.example.domain.model.CoverOutputSize
import com.example.ui.components.CropConfirmationDialog
import com.example.ui.components.UnifiedImageEditorContent
import com.example.ui.components.UnifiedImageEditorMode
import com.example.video.model.VideoQueueItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoCoverCropScreen(
    item: VideoQueueItem,
    startInPreview: Boolean,
    isApplying: Boolean,
    onBack: () -> Unit,
    onPickFromGallery: () -> Unit,
    onPickFromFiles: () -> Unit,
    onApply: (CropTransform, Int, CoverOutputSize, CoverImageFormat, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val rawPath = item.coverConfig.rawCoverFilePath ?: item.originalThumbnailPath
    val revision = item.coverConfig.coverRevision
    val initialRotation = ((item.coverConfig.rotationDegrees % 360) + 360) % 360
    val initialTransform = remember(rawPath, revision) {
        item.coverConfig.transform.copy(rotationDegrees = 0)
    }
    val initialOutputSize = item.coverConfig.outputSize
    val initialOutputFormat = item.coverConfig.outputFormat
    val initialJpegQuality = item.coverConfig.jpegQuality

    var mode by remember(item.id, startInPreview) {
        mutableStateOf(
            if (startInPreview) UnifiedImageEditorMode.PREVIEW else UnifiedImageEditorMode.EDIT,
        )
    }
    var rotationDegrees by remember(rawPath, revision) {
        mutableIntStateOf(initialRotation)
    }
    var transform by remember(rawPath, revision) {
        mutableStateOf(initialTransform)
    }
    var outputSize by remember(rawPath, revision) {
        mutableStateOf(initialOutputSize)
    }
    var outputFormat by remember(rawPath, revision) {
        mutableStateOf(initialOutputFormat)
    }
    var jpegQuality by remember(rawPath, revision) {
        mutableIntStateOf(initialJpegQuality)
    }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var showCropConfirmDialog by remember { mutableStateOf(false) }

    val hasUnsavedChanges = rotationDegrees != initialRotation ||
        transform != initialTransform ||
        outputSize != initialOutputSize ||
        outputFormat != initialOutputFormat ||
        jpegQuality != initialJpegQuality

    val handleBack = {
        when {
            isApplying -> Unit
            hasUnsavedChanges -> showDiscardDialog = true
            else -> onBack()
        }
    }

    val loadedSource by produceState<LoadedSourceImage?>(initialValue = null, rawPath, revision) {
        value = if (rawPath.isNullOrBlank()) null else withContext(Dispatchers.IO) {
            CoverImageProcessor.loadSourceImageFromFile(File(rawPath), 1600)
        }
    }
    val rawBitmap = loadedSource?.previewBitmap

    val displayBitmap by produceState<Bitmap?>(initialValue = null, rawBitmap, rotationDegrees) {
        val src = rawBitmap
        value = if (src == null) {
            null
        } else if (rotationDegrees % 360 == 0) {
            src
        } else {
            withContext(Dispatchers.Default) {
                val matrix = Matrix().apply { postRotate(rotationDegrees.toFloat()) }
                Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
            }
        }
    }

    val hasTransparency by produceState(initialValue = false, rawBitmap) {
        val src = rawBitmap
        value = if (src != null) {
            withContext(Dispatchers.Default) {
                CoverImageProcessor.hasVisibleTransparency(src)
            }
        } else {
            false
        }
    }

    val requestApply = {
        val bmp = displayBitmap
        if (bmp != null && CoverImageProcessor.willCropImage(bmp.width, bmp.height, transform)) {
            showCropConfirmDialog = true
        } else {
            onApply(transform, rotationDegrees, outputSize, outputFormat, jpegQuality)
        }
    }

    BackHandler(enabled = true) { handleBack() }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.cover_editor_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = handleBack,
                        enabled = !isApplying,
                        modifier = Modifier.testTag("video_crop_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onPickFromGallery,
                        modifier = Modifier.testTag("video_crop_gallery_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = stringResource(R.string.cover_editor_change_image),
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            if (displayBitmap != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 20.dp, vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Button(
                            onClick = requestApply,
                            enabled = !isApplying,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 560.dp)
                                .height(54.dp)
                                .testTag("video_crop_apply_button"),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            if (isApplying) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(stringResource(R.string.cover_editor_applying))
                            } else {
                                Icon(Icons.Rounded.Check, null, modifier = Modifier.size(20.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.cover_editor_apply))
                            }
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
            val bitmap = displayBitmap
            if (bitmap == null) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 600.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    UnifiedImageEditorContent(
                        bitmap = bitmap,
                        sourceWidth = loadedSource?.originalWidth ?: bitmap.width,
                        sourceHeight = loadedSource?.originalHeight ?: bitmap.height,
                        transform = transform,
                        outputSize = outputSize,
                        outputFormat = outputFormat,
                        jpegQuality = jpegQuality,
                        hasTransparency = hasTransparency,
                        originalSizeBytes = item.coverConfig.originalCoverSizeBytes,
                        mode = mode,
                        trackTitle = item.metadata.title.ifBlank { item.outputFileName },
                        trackArtist = item.metadata.artist,
                        trackAlbum = item.metadata.album,
                        durationMs = item.effectiveDurationMs,
                        testTagPrefix = "video_crop",
                        onModeChange = { mode = it },
                        onTransformChange = { transform = it },
                        onRotate = { clockwise ->
                            rotationDegrees = if (clockwise) {
                                (rotationDegrees + 90) % 360
                            } else {
                                (rotationDegrees - 90 + 360) % 360
                            }
                            transform = transform.copy(
                                scale = 1f,
                                offsetXFraction = 0f,
                                offsetYFraction = 0f,
                                rotationDegrees = 0,
                            )
                        },
                        onReset = {
                            rotationDegrees = 0
                            transform = CropTransform()
                            outputSize = CoverOutputSize.ORIGINAL
                        },
                        onPickFromFiles = onPickFromFiles,
                        onSelectOutputSize = { outputSize = it },
                        onSelectOutputFormat = { outputFormat = it },
                        onSelectJpegQuality = { jpegQuality = it },
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    if (showCropConfirmDialog) {
        val bmp = displayBitmap
        val ratioLabel = if (bmp != null) {
            val (outW, outH) = CoverImageProcessor.resolveOutputDimensions(
                bmp.width,
                bmp.height,
                transform,
                outputSize,
            )
            CoverImageProcessor.formatAspectRatioLabel(outW, outH)
        } else {
            transform.aspectRatio.label
        }
        CropConfirmationDialog(
            ratioLabel = ratioLabel,
            onConfirm = {
                showCropConfirmDialog = false
                onApply(transform, rotationDegrees, outputSize, outputFormat, jpegQuality)
            },
            onDismiss = { showCropConfirmDialog = false },
        )
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.discard_editor_dialog_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.discard_editor_dialog_body),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDiscardDialog = false
                        onBack()
                    },
                    modifier = Modifier.testTag("video_crop_discard_confirm_button"),
                ) {
                    Text(stringResource(R.string.discard_dialog_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDiscardDialog = false }) {
                    Text(stringResource(R.string.discard_dialog_stay))
                }
            },
        )
    }
}
