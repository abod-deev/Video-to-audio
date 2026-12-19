package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.image.CoverImageProcessor
import com.example.data.image.CropTransform
import com.example.domain.model.CoverImageFormat
import com.example.domain.model.CoverOutputSize
import com.example.ui.CoverEditorState
import com.example.ui.components.CropConfirmationDialog
import com.example.ui.components.StudioCard
import com.example.ui.components.UnifiedImageEditorContent
import com.example.ui.components.UnifiedImageEditorMode
import com.example.ui.components.drawCornerBrackets
import com.example.ui.theme.VinylStageColor

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CoverEditorScreen(
    editorState: CoverEditorState,
    existingCoverBitmap: Bitmap?,
    trackTitle: String,
    trackArtist: String,
    trackAlbum: String,
    durationMs: Long,
    onBack: () -> Unit,
    onPickFromGallery: () -> Unit,
    onPickFromFiles: () -> Unit,
    onEditExistingCover: () -> Unit = {},
    onTransformChange: (CropTransform) -> Unit,
    onRotate: (Boolean) -> Unit,
    onResetCrop: () -> Unit,
    onSelectOutputSize: (CoverOutputSize) -> Unit,
    onSelectOutputFormat: (CoverImageFormat) -> Unit,
    onSelectJpegQuality: (Int) -> Unit = {},
    onApply: () -> Unit,
    onDiscard: (CoverEditorState) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var viewMode by remember { mutableStateOf(UnifiedImageEditorMode.EDIT) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var showCropConfirmDialog by remember { mutableStateOf(false) }
    val hasImage = editorState.displayBitmap != null

    val initialSnapshot = remember { editorState }
    val hasUnsavedChanges = hasImage && (
        editorState.displayBitmap !== initialSnapshot.displayBitmap ||
            editorState.transform != initialSnapshot.transform ||
            editorState.outputSize != initialSnapshot.outputSize ||
            editorState.outputFormat != initialSnapshot.outputFormat ||
            editorState.jpegQuality != initialSnapshot.jpegQuality
        )

    val handleBack = {
        when {
            editorState.isApplying -> Unit
            hasUnsavedChanges -> showDiscardDialog = true
            else -> onBack()
        }
    }

    val requestApply = {
        val bmp = editorState.displayBitmap
        if (bmp != null && CoverImageProcessor.willCropImage(bmp.width, bmp.height, editorState.transform)) {
            showCropConfirmDialog = true
        } else {
            onApply()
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
                        enabled = !editorState.isApplying,
                        modifier = Modifier.testTag("cover_editor_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                actions = {
                    if (hasImage) {
                        IconButton(
                            onClick = onPickFromGallery,
                            modifier = Modifier.testTag("cover_editor_replace_image_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PhotoLibrary,
                                contentDescription = stringResource(R.string.cover_editor_change_image),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background,
                ),
            )
        },
        bottomBar = {
            if (hasImage) {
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
                            enabled = !editorState.isApplying,
                            modifier = Modifier
                                .fillMaxWidth()
                                .widthIn(max = 560.dp)
                                .height(54.dp)
                                .testTag("cover_editor_apply_button"),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            if (editorState.isApplying) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(stringResource(R.string.cover_editor_applying))
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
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
            if (editorState.isLoadingImage) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            } else if (!hasImage) {
                EmptyImagePickerState(
                    existingCoverBitmap = existingCoverBitmap,
                    onPickFromGallery = onPickFromGallery,
                    onPickFromFiles = onPickFromFiles,
                    onEditExistingCover = onEditExistingCover,
                )
            } else {
                val bitmap = editorState.displayBitmap!!
                val source = editorState.sourceImage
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
                        sourceWidth = source?.originalWidth ?: bitmap.width,
                        sourceHeight = source?.originalHeight ?: bitmap.height,
                        transform = editorState.transform,
                        outputSize = editorState.outputSize,
                        outputFormat = editorState.outputFormat,
                        jpegQuality = editorState.jpegQuality,
                        hasTransparency = editorState.hasTransparency,
                        originalSizeBytes = editorState.originalImageSizeBytes,
                        mode = viewMode,
                        trackTitle = trackTitle,
                        trackArtist = trackArtist,
                        trackAlbum = trackAlbum,
                        durationMs = durationMs,
                        testTagPrefix = "cover",
                        onModeChange = { viewMode = it },
                        onTransformChange = onTransformChange,
                        onRotate = onRotate,
                        onReset = onResetCrop,
                        onPickFromFiles = onPickFromFiles,
                        onSelectOutputSize = onSelectOutputSize,
                        onSelectOutputFormat = onSelectOutputFormat,
                        onSelectJpegQuality = onSelectJpegQuality,
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    if (showCropConfirmDialog) {
        val bmp = editorState.displayBitmap
        val ratioLabel = if (bmp != null) {
            val (outW, outH) = CoverImageProcessor.resolveOutputDimensions(
                bmp.width,
                bmp.height,
                editorState.transform,
                editorState.outputSize,
            )
            CoverImageProcessor.formatAspectRatioLabel(outW, outH)
        } else {
            editorState.transform.aspectRatio.label
        }
        CropConfirmationDialog(
            ratioLabel = ratioLabel,
            onConfirm = {
                showCropConfirmDialog = false
                onApply()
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
                        onDiscard(initialSnapshot)
                        onBack()
                    },
                    modifier = Modifier.testTag("cover_editor_discard_confirm_button"),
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

@Composable
private fun EmptyImagePickerState(
    existingCoverBitmap: Bitmap?,
    onPickFromGallery: () -> Unit,
    onPickFromFiles: () -> Unit,
    onEditExistingCover: () -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    Column(
        modifier = Modifier
            .fillMaxSize()
            .widthIn(max = 520.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1.15f),
            shape = RoundedCornerShape(26.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                ) {
                    val corner = 26.dp.toPx()
                    val stroke = 2.5.dp.toPx()
                    drawCornerBrackets(accent.copy(alpha = 0.7f), corner, stroke)
                }

                Column(
                    modifier = Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AddPhotoAlternate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                    Text(
                        text = stringResource(R.string.cover_editor_empty_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                    )
                    Text(
                        text = stringResource(R.string.cover_editor_empty_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        Button(
            onClick = onPickFromGallery,
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("cover_pick_gallery_button"),
            shape = RoundedCornerShape(16.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.PhotoLibrary,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.cover_editor_pick_gallery))
        }

        Spacer(modifier = Modifier.height(10.dp))

        OutlinedButton(
            onClick = onPickFromFiles,
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("cover_pick_files_button"),
            shape = RoundedCornerShape(16.dp),
        ) {
            Icon(
                imageVector = Icons.Rounded.FolderOpen,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.cover_editor_pick_files))
        }

        if (existingCoverBitmap != null) {
            Spacer(modifier = Modifier.height(20.dp))
            StudioCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cover_edit_existing_card"),
                onClick = onEditExistingCover,
                cornerRadius = 16.dp,
                contentPadding = 12.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(VinylStageColor),
                        contentAlignment = Alignment.Center,
                    ) {
                        Image(
                            bitmap = existingCoverBitmap.asImageBitmap(),
                            contentDescription = stringResource(R.string.cd_album_cover),
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = stringResource(R.string.cover_editor_edit_existing),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.cover_editor_current_ref),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = stringResource(R.string.cover_editor_edit_existing),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
