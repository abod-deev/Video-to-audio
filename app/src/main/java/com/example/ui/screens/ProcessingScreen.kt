package com.example.ui.screens

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.image.CoverImageProcessor
import com.example.domain.model.OperationKind
import com.example.domain.model.OriginalSafetyState
import com.example.domain.model.PipelineStep
import com.example.domain.model.ProcessingOutcome
import com.example.domain.model.SaveMode
import com.example.domain.model.StepStatus
import com.example.domain.model.VerificationReport
import com.example.ui.components.FormatBadgePill
import com.example.ui.components.ReportKeyValueRow
import com.example.ui.components.StudioCard
import com.example.ui.util.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProcessingScreen(
    outcome: ProcessingOutcome?,
    onBackToDetails: () -> Unit,
    onRetry: () -> Unit,
    onShareFile: (String, String) -> Unit,
    onViewUpdatedDetails: () -> Unit,
    onPickAnotherFile: () -> Unit,
    onGoHome: () -> Unit,
    modifier: Modifier = Modifier,
    onBackAfterSuccess: () -> Unit = onGoHome,
) {
    val isRunning = outcome == null || outcome is ProcessingOutcome.InProgress
    val handleBack = {
        when {
            isRunning -> Unit /* Block accidental back press during active file write. */
            outcome is ProcessingOutcome.Success -> onBackAfterSuccess()
            else -> onBackToDetails()
        }
    }
    BackHandler(enabled = true) { handleBack() }

    val steps = when (outcome) {
        is ProcessingOutcome.InProgress -> outcome.steps
        is ProcessingOutcome.Success -> outcome.steps
        is ProcessingOutcome.Failure -> outcome.steps
        null -> PipelineStep.entries.associateWith { StepStatus.PENDING }
    }
    val completedCount = steps.values.count { it == StepStatus.DONE }
    val targetProgress = when (outcome) {
        is ProcessingOutcome.Success -> 1f
        is ProcessingOutcome.Failure -> (completedCount.toFloat() / PipelineStep.entries.size).coerceIn(0.08f, 0.95f)
        else -> ((completedCount + 0.35f) / PipelineStep.entries.size).coerceIn(0.08f, 0.92f)
    }
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(260),
        label = "pipeline_progress",
    )

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.processing_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                navigationIcon = {
                    if (!isRunning) {
                        IconButton(
                            onClick = handleBack,
                            modifier = Modifier.testTag("processing_back_button"),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.cd_back),
                            )
                        }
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 600.dp)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                when (outcome) {
                    is ProcessingOutcome.Success -> {
                        SuccessSummarySection(report = outcome.report)
                    }
                    is ProcessingOutcome.Failure -> {
                        FailureSummarySection(
                            message = outcome.message,
                            safetyState = outcome.safetyState,
                        )
                    }
                    else -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(30.dp),
                                    strokeWidth = 3.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Text(
                                text = stringResource(R.string.processing_running_subtitle),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center,
                            )
                            LinearProgressIndicator(
                                progress = { animatedProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape),
                                strokeCap = StrokeCap.Round,
                            )
                        }
                    }
                }

                StudioCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 20.dp,
                    contentPadding = 16.dp,
                ) {
                    PipelineStep.entries.forEachIndexed { index, step ->
                        val status = steps[step] ?: StepStatus.PENDING
                        PipelineStepRow(step = step, status = status)
                        if (index < PipelineStep.entries.lastIndex) {
                            Box(
                                modifier = Modifier
                                    .padding(start = 13.dp, top = 2.dp, bottom = 2.dp)
                                    .width(2.dp)
                                    .height(14.dp)
                                    .background(
                                        when (status) {
                                            StepStatus.DONE -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
                                            StepStatus.FAILED -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                                            else -> MaterialTheme.colorScheme.outlineVariant
                                        },
                                    ),
                            )
                        }
                    }
                }

                AnimatedVisibility(visible = outcome is ProcessingOutcome.Success) {
                    val report = (outcome as? ProcessingOutcome.Success)?.report
                    if (report != null) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Button(
                                    onClick = onPickAnotherFile,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(52.dp)
                                        .testTag("processing_pick_another_button"),
                                    shape = RoundedCornerShape(14.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AudioFile,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.processing_action_open_another))
                                }
                                FilledTonalButton(
                                    onClick = { onShareFile(report.destinationUriString, report.format.mimeType) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(52.dp)
                                        .testTag("processing_share_button"),
                                    shape = RoundedCornerShape(14.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Share,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.processing_action_share))
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                OutlinedButton(
                                    onClick = onViewUpdatedDetails,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("processing_view_details_button"),
                                    shape = RoundedCornerShape(14.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Info,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.processing_action_view_details))
                                }
                                OutlinedButton(
                                    onClick = onGoHome,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("processing_home_button"),
                                    shape = RoundedCornerShape(14.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Home,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.processing_action_home))
                                }
                            }
                        }
                    }
                }

                AnimatedVisibility(visible = outcome is ProcessingOutcome.Failure) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = onRetry,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("processing_retry_button"),
                            shape = RoundedCornerShape(14.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.processing_action_retry))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                        ) {
                            TextButton(
                                onClick = onBackToDetails,
                                modifier = Modifier.testTag("processing_return_details_button"),
                            ) {
                                Text(stringResource(R.string.processing_action_view_details))
                            }
                            TextButton(
                                onClick = onGoHome,
                                modifier = Modifier.testTag("processing_fail_home_button"),
                            ) {
                                Text(stringResource(R.string.processing_action_home))
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun SuccessSummarySection(report: VerificationReport) {
    val coverBytes = report.verifiedCover?.data
    val verifiedBitmap by produceState<Bitmap?>(initialValue = null, coverBytes) {
        value = if (coverBytes != null) {
            withContext(Dispatchers.Default) {
                CoverImageProcessor.decodeDisplayBitmap(coverBytes, 768)
            }
        } else {
            null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("processing_success_card"),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            modifier = Modifier
                .size(164.dp)
                .aspectRatio(1f),
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(2.5.dp, MaterialTheme.colorScheme.tertiary),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                if (verifiedBitmap != null) {
                    Image(
                        bitmap = verifiedBitmap!!.asImageBitmap(),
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
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .size(30.dp),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.tertiary,
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Verified,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }

        if (verifiedBitmap != null) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
            ) {
                Text(
                    text = stringResource(R.string.processing_verified_cover_badge),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
        }

        Text(
            text = stringResource(R.string.processing_success_title),
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onBackground,
            textAlign = TextAlign.Center,
        )
        Text(
            text = stringResource(
                if (report.operationKind == OperationKind.REMOVE_COVER) {
                    R.string.processing_success_removed_subtitle
                } else {
                    R.string.processing_success_subtitle
                },
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )

        StudioCard(
            modifier = Modifier.fillMaxWidth(),
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            cornerRadius = 20.dp,
            contentPadding = 16.dp,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.processing_report_title),
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                FormatBadgePill(label = report.format.label)
            }
            Spacer(modifier = Modifier.height(10.dp))

            ReportKeyValueRow(
                label = stringResource(R.string.details_label_filename),
                value = report.destinationDisplayName,
                isLtrMono = true,
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            ReportKeyValueRow(
                label = stringResource(R.string.processing_report_mode),
                value = stringResource(
                    if (report.saveMode == SaveMode.SAVE_COPY) {
                        R.string.processing_report_mode_copy
                    } else {
                        R.string.processing_report_mode_overwrite
                    },
                ),
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            ReportKeyValueRow(
                label = stringResource(R.string.processing_report_standard),
                value = report.format.tagStandard,
                isLtrMono = true,
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            ReportKeyValueRow(
                label = stringResource(R.string.processing_report_pictures),
                value = report.embeddedPictureCount.toString(),
                isLtrMono = true,
                valueColor = MaterialTheme.colorScheme.tertiary,
            )
            report.verifiedCover?.let { pic ->
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                val coverInfo = if (pic.width > 0 && pic.height > 0) {
                    "${pic.width}×${pic.height} · ${FormatUtils.shortMimeLabel(pic.mimeType)} · ${FormatUtils.formatFileSize(pic.sizeBytes.toLong())}"
                } else {
                    "${FormatUtils.shortMimeLabel(pic.mimeType)} · ${FormatUtils.formatFileSize(pic.sizeBytes.toLong())}"
                }
                ReportKeyValueRow(
                    label = stringResource(R.string.processing_report_cover_size),
                    value = coverInfo,
                    isLtrMono = true,
                )
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            ReportKeyValueRow(
                label = stringResource(R.string.processing_report_file_size),
                value = FormatUtils.formatFileSize(report.finalSizeBytes),
                isLtrMono = true,
            )
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
            ReportKeyValueRow(
                label = stringResource(R.string.processing_report_audio_match),
                value = "${stringResource(R.string.processing_report_audio_identical)} · ${FormatUtils.shortHash(report.audioPayloadSha256)}",
                valueColor = MaterialTheme.colorScheme.tertiary,
            )
            if (report.systemRetrieverDetectedCover != null) {
                HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.outlineVariant)
                ReportKeyValueRow(
                    label = stringResource(R.string.processing_report_system_reader),
                    value = if (report.systemRetrieverDetectedCover) {
                        stringResource(R.string.processing_report_system_ok)
                    } else {
                        stringResource(R.string.processing_report_system_note, report.format.label)
                    },
                    valueColor = if (report.systemRetrieverDetectedCover) {
                        MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

@Composable
private fun FailureSummarySection(
    message: String,
    safetyState: OriginalSafetyState,
) {
    val safetyText = when (safetyState) {
        OriginalSafetyState.UNTOUCHED -> stringResource(R.string.processing_fail_original_safe)
        OriginalSafetyState.RESTORED_FROM_BACKUP -> stringResource(R.string.processing_fail_restored)
        OriginalSafetyState.RESTORE_FAILED -> stringResource(R.string.processing_fail_restore_error)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("processing_failure_card"),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.errorContainer,
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.error),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onError,
                    modifier = Modifier.size(28.dp),
                )
            }
            Text(
                text = stringResource(R.string.processing_fail_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                textAlign = TextAlign.Center,
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                textAlign = TextAlign.Center,
            )
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.2f),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = safetyText,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                }
            }
        }
    }
}

@Composable
private fun PipelineStepRow(
    step: PipelineStep,
    status: StepStatus,
) {
    val labelRes = when (step) {
        PipelineStep.BACKUP_ORIGINAL -> R.string.processing_step_backup
        PipelineStep.FINGERPRINT_AUDIO -> R.string.processing_step_fingerprint
        PipelineStep.EMBED_TAGS_AND_COVER -> R.string.processing_step_embed
        PipelineStep.WRITE_DESTINATION -> R.string.processing_step_write
        PipelineStep.VERIFY_COVER_READBACK -> R.string.processing_step_verify_cover
        PipelineStep.VERIFY_INTEGRITY -> R.string.processing_step_verify_integrity
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier.size(28.dp),
            contentAlignment = Alignment.Center,
        ) {
            when (status) {
                StepStatus.PENDING -> {
                    Surface(
                        modifier = Modifier.size(20.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline),
                    ) {}
                }
                StepStatus.RUNNING -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.4.dp,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                StepStatus.DONE -> {
                    Surface(
                        modifier = Modifier.size(24.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.tertiary,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onTertiary,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
                StepStatus.FAILED -> {
                    Surface(
                        modifier = Modifier.size(24.dp),
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.error,
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onError,
                                modifier = Modifier.size(15.dp),
                            )
                        }
                    }
                }
            }
        }

        Text(
            text = stringResource(labelRes),
            style = if (status == StepStatus.RUNNING) {
                MaterialTheme.typography.titleSmall
            } else {
                MaterialTheme.typography.bodyMedium
            },
            color = when (status) {
                StepStatus.PENDING -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                StepStatus.RUNNING -> MaterialTheme.colorScheme.onSurface
                StepStatus.DONE -> MaterialTheme.colorScheme.onSurface
                StepStatus.FAILED -> MaterialTheme.colorScheme.error
            },
            modifier = Modifier.weight(1f),
        )
    }
}
