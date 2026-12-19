package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.SaveAs
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.domain.model.AudioFileDetails
import com.example.domain.model.CoverChange
import com.example.domain.model.TrackMetadata
import com.example.ui.StudioUiState
import com.example.ui.components.FormatBadgePill
import com.example.ui.components.StudioCard
import com.example.ui.theme.TechMonoFamily
import com.example.ui.theme.VinylStageForeground
import com.example.ui.theme.VinylStageScrim
import com.example.ui.util.FormatUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileDetailsScreen(
    uiState: StudioUiState,
    onBack: () -> Unit,
    onPickAnotherFile: () -> Unit,
    onOpenCoverEditor: () -> Unit,
    onRemoveCover: () -> Unit,
    onUndoCoverChange: () -> Unit,
    onOpenMetadataEdit: () -> Unit,
    onSaveAsCopy: () -> Unit,
    onConfirmOverwrite: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val file = uiState.currentFile ?: return
    var showOverwriteDialog by remember { mutableStateOf(false) }
    var showDiscardDialog by remember { mutableStateOf(false) }
    var showOriginalCompare by remember(uiState.coverChange) { mutableStateOf(false) }

    val handleBack = {
        if (uiState.hasPendingChanges) {
            showDiscardDialog = true
        } else {
            onBack()
        }
    }

    BackHandler(enabled = true) {
        handleBack()
    }

    val targetTint = uiState.ambientTintArgb?.let { Color(it) } ?: MaterialTheme.colorScheme.primary
    val animatedTint by animateColorAsState(
        targetValue = targetTint,
        animationSpec = tween(420),
        label = "ambient_tint",
    )

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(animatedTint.copy(alpha = 0.22f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.18f),
                        radius = size.maxDimension * 0.5f,
                    ),
                    radius = size.maxDimension * 0.5f,
                    center = Offset(size.width * 0.5f, size.height * 0.18f),
                )
            },
        containerColor = Color.Transparent,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.details_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = handleBack,
                        modifier = Modifier.testTag("details_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onPickAnotherFile,
                        modifier = Modifier.testTag("details_change_file_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = stringResource(R.string.details_change_file),
                        )
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = Color.Transparent,
                ),
            )
        },
        bottomBar = {
            SaveActionBar(
                file = file,
                canSave = uiState.canSave,
                hasPendingChanges = uiState.hasPendingChanges,
                onSaveAsCopy = onSaveAsCopy,
                onRequestOverwrite = { showOverwriteDialog = true },
            )
        },
    ) { innerPadding ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            val isWide = maxWidth >= 720.dp
            if (isWide) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 1040.dp)
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(28.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .weight(0.95f)
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        CoverShowcaseSection(
                            file = file,
                            coverChange = uiState.coverChange,
                            existingBitmap = uiState.existingCoverBitmap,
                            stagedBitmap = uiState.stagedCoverBitmap,
                            showOriginalCompare = showOriginalCompare,
                            onToggleCompare = { showOriginalCompare = !showOriginalCompare },
                            onOpenCoverEditor = onOpenCoverEditor,
                            onRemoveCover = onRemoveCover,
                            onUndoCoverChange = onUndoCoverChange,
                        )
                    }
                    Column(
                        modifier = Modifier
                            .weight(1.05f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        FileInfoColumn(
                            file = file,
                            metadata = uiState.editedMetadata,
                            hasMetadataChanges = uiState.hasMetadataChanges,
                            onOpenMetadataEdit = onOpenMetadataEdit,
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 600.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                ) {
                    CoverShowcaseSection(
                        file = file,
                        coverChange = uiState.coverChange,
                        existingBitmap = uiState.existingCoverBitmap,
                        stagedBitmap = uiState.stagedCoverBitmap,
                        showOriginalCompare = showOriginalCompare,
                        onToggleCompare = { showOriginalCompare = !showOriginalCompare },
                        onOpenCoverEditor = onOpenCoverEditor,
                        onRemoveCover = onRemoveCover,
                        onUndoCoverChange = onUndoCoverChange,
                    )
                    FileInfoColumn(
                        file = file,
                        metadata = uiState.editedMetadata,
                        hasMetadataChanges = uiState.hasMetadataChanges,
                        onOpenMetadataEdit = onOpenMetadataEdit,
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
        }
    }

    if (showOverwriteDialog) {
        AlertDialog(
            onDismissRequest = { showOverwriteDialog = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            title = {
                Text(
                    text = stringResource(R.string.overwrite_dialog_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.overwrite_dialog_body, file.displayName),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showOverwriteDialog = false
                        onConfirmOverwrite()
                    },
                    modifier = Modifier.testTag("overwrite_confirm_button"),
                ) {
                    Text(stringResource(R.string.overwrite_dialog_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { showOverwriteDialog = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showDiscardDialog) {
        AlertDialog(
            onDismissRequest = { showDiscardDialog = false },
            title = {
                Text(
                    text = stringResource(R.string.discard_dialog_title),
                    style = MaterialTheme.typography.headlineSmall,
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.discard_dialog_body),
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
                    modifier = Modifier.testTag("discard_confirm_button"),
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
private fun CoverShowcaseSection(
    file: AudioFileDetails,
    coverChange: CoverChange,
    existingBitmap: Bitmap?,
    stagedBitmap: Bitmap?,
    showOriginalCompare: Boolean,
    onToggleCompare: () -> Unit,
    onOpenCoverEditor: () -> Unit,
    onRemoveCover: () -> Unit,
    onUndoCoverChange: () -> Unit,
) {
    val displayedBitmap: Bitmap? = when {
        showOriginalCompare -> existingBitmap
        coverChange is CoverChange.Replace -> stagedBitmap
        coverChange is CoverChange.Remove -> null
        else -> existingBitmap
    }

    val statusText: String? = when {
        showOriginalCompare -> stringResource(R.string.cover_editor_current_ref)
        coverChange is CoverChange.Replace -> stringResource(R.string.details_pending_new_cover)
        coverChange is CoverChange.Remove -> stringResource(R.string.details_pending_remove_cover)
        existingBitmap == null -> stringResource(R.string.details_no_cover)
        else -> null
    }

    val statusBg = when {
        showOriginalCompare -> VinylStageScrim
        coverChange is CoverChange.Replace -> MaterialTheme.colorScheme.primary
        coverChange is CoverChange.Remove -> MaterialTheme.colorScheme.error
        else -> VinylStageScrim
    }
    val statusFg = when {
        showOriginalCompare -> VinylStageForeground
        coverChange is CoverChange.Replace -> MaterialTheme.colorScheme.onPrimary
        coverChange is CoverChange.Remove -> MaterialTheme.colorScheme.onError
        else -> VinylStageForeground
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val coverAspect = displayedBitmap?.let { bmp ->
            (bmp.width.toFloat() / bmp.height.coerceAtLeast(1).toFloat()).coerceIn(0.55f, 1.9f)
        } ?: 1f
        Box(
            modifier = Modifier
                .fillMaxWidth(0.84f)
                .widthIn(max = 320.dp)
                .heightIn(max = 320.dp)
                .aspectRatio(coverAspect)
                .shadow(
                    elevation = 20.dp,
                    shape = RoundedCornerShape(24.dp),
                    ambientColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f),
                )
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(
                targetState = displayedBitmap,
                animationSpec = tween(240),
                label = "cover_crossfade",
            ) { bmp ->
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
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

            if (statusText != null) {
                Surface(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(12.dp),
                    shape = RoundedCornerShape(999.dp),
                    color = statusBg,
                ) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.labelMedium,
                        color = statusFg,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    )
                }
            }
        }

        val activePicture = when (coverChange) {
            is CoverChange.Replace -> if (showOriginalCompare) file.existingCover else coverChange.picture
            CoverChange.Remove -> null
            CoverChange.Unchanged -> file.existingCover
        }
        if (activePicture != null) {
            val mime = FormatUtils.shortMimeLabel(activePicture.mimeType)
            val size = FormatUtils.formatFileSize(activePicture.sizeBytes.toLong())
            val specs = if (activePicture.width > 0 && activePicture.height > 0) {
                stringResource(R.string.details_cover_specs_format, activePicture.width, activePicture.height, mime, size)
            } else {
                stringResource(R.string.details_cover_specs_simple, mime, size)
            }
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = specs,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        AnimatedVisibility(visible = coverChange is CoverChange.Replace && existingBitmap != null) {
            TextButton(
                onClick = onToggleCompare,
                modifier = Modifier.testTag("details_compare_cover_button"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Compare,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(
                        if (showOriginalCompare) R.string.details_compare_after else R.string.details_compare_before,
                    ),
                )
            }
        }

        if (file.format.isSupportedForEditing) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val primaryLabel = when {
                    coverChange is CoverChange.Replace -> R.string.details_edit_crop
                    file.existingCover != null && coverChange !is CoverChange.Remove -> R.string.details_replace_cover
                    else -> R.string.details_choose_cover
                }
                val primaryIcon = if (coverChange is CoverChange.Replace) {
                    Icons.Rounded.Crop
                } else {
                    Icons.Rounded.AddPhotoAlternate
                }

                FilledTonalButton(
                    onClick = onOpenCoverEditor,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("details_choose_cover_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(
                        imageVector = primaryIcon,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(primaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                when {
                    coverChange !is CoverChange.Unchanged -> {
                        OutlinedButton(
                            onClick = onUndoCoverChange,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("details_undo_cover_button"),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.Undo,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.details_undo))
                        }
                    }
                    file.existingCover != null -> {
                        OutlinedButton(
                            onClick = onRemoveCover,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("details_remove_cover_button"),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.details_remove_cover),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FileInfoColumn(
    file: AudioFileDetails,
    metadata: TrackMetadata,
    hasMetadataChanges: Boolean,
    onOpenMetadataEdit: () -> Unit,
) {
    if (!file.format.isSupportedForEditing) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("details_unsupported_banner"),
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.errorContainer,
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(22.dp),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.details_unsupported_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Text(
                        text = stringResource(R.string.details_unsupported_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
    }

    if (file.existingCoverCount > 1) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = stringResource(R.string.details_duplicate_covers_warning, file.existingCoverCount),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }

    StudioCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        contentPadding = 16.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.details_metadata_section),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            if (hasMetadataChanges) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.padding(end = 6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.details_metadata_modified),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            if (file.format.isSupportedForEditing) {
                TextButton(
                    onClick = onOpenMetadataEdit,
                    modifier = Modifier.testTag("details_edit_metadata_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.details_edit_metadata))
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))
        MetadataFieldRow(
            icon = Icons.Rounded.MusicNote,
            label = stringResource(R.string.details_label_title),
            value = metadata.title,
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
        MetadataFieldRow(
            icon = Icons.Rounded.Person,
            label = stringResource(R.string.details_label_artist),
            value = metadata.artist,
        )
        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.outlineVariant)
        MetadataFieldRow(
            icon = Icons.Rounded.Album,
            label = stringResource(R.string.details_label_album),
            value = metadata.album,
        )
    }

    StudioCard(
        modifier = Modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        contentPadding = 16.dp,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SpecTile(
                label = stringResource(R.string.details_label_duration),
                value = FormatUtils.formatDuration(file.durationMs),
                modifier = Modifier.weight(1f),
            )
            SpecTile(
                label = stringResource(R.string.details_label_size),
                value = FormatUtils.formatFileSize(file.fileSizeBytes),
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = stringResource(R.string.details_label_format),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    FormatBadgePill(
                        label = if (file.format.isSupportedForEditing) file.format.label else file.rawExtension,
                        supported = file.format.isSupportedForEditing,
                    )
                }
            }
            SpecTile(
                label = stringResource(R.string.details_label_standard),
                value = file.format.tagStandard,
                modifier = Modifier.weight(1f),
            )
        }

        val audioSpecs = FormatUtils.formatAudioSpecs(file.bitrateKbps, file.sampleRateHz)
        if (audioSpecs.isNotBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            SpecTile(
                label = stringResource(R.string.details_label_audio_specs),
                value = audioSpecs,
                modifier = Modifier.fillMaxWidth(),
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = stringResource(R.string.details_label_filename),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(modifier = Modifier.height(2.dp))
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text = file.displayName,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun MetadataFieldRow(
    icon: ImageVector,
    label: String,
    value: String,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(19.dp),
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = value.ifBlank { stringResource(R.string.details_unknown_value) },
                style = MaterialTheme.typography.bodyLarge,
                color = if (value.isBlank()) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SpecTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Text(
                    text = value,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = TechMonoFamily,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun SaveActionBar(
    file: AudioFileDetails,
    canSave: Boolean,
    hasPendingChanges: Boolean,
    onSaveAsCopy: () -> Unit,
    onRequestOverwrite: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (file.format.isSupportedForEditing && !hasPendingChanges) {
                Text(
                    text = stringResource(R.string.details_no_changes_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else if (file.format.isSupportedForEditing && !file.canOverwriteOriginal) {
                Text(
                    text = stringResource(R.string.details_readonly_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onSaveAsCopy,
                    enabled = canSave,
                    modifier = Modifier
                        .weight(1.15f)
                        .height(52.dp)
                        .testTag("details_save_copy_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SaveAs,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.details_save_copy),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                OutlinedButton(
                    onClick = onRequestOverwrite,
                    enabled = canSave && file.canOverwriteOriginal,
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("details_overwrite_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Save,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.details_overwrite),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
