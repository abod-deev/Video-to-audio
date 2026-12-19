package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PhotoSizeSelectLarge
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.QualityStorageSettings
import com.example.domain.model.CoverAspectRatio
import com.example.domain.model.CoverFitMode
import com.example.domain.model.CoverJpegQuality
import com.example.domain.model.CoverOutputSize
import com.example.ui.components.StudioCard
import com.example.ui.theme.TechMonoFamily
import com.example.ui.util.FormatUtils
import com.example.video.model.M4aBitrate
import com.example.video.model.Mp3Bitrate
import com.example.video.model.OutputAudioFormat
import kotlin.math.roundToLong

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun QualitySettingsScreen(
    settings: QualityStorageSettings,
    onBack: () -> Unit,
    onSelectFormat: (OutputAudioFormat) -> Unit,
    onTogglePreserveOriginalCodec: (Boolean) -> Unit,
    onSelectMp3Bitrate: (Mp3Bitrate) -> Unit,
    onSelectM4aBitrate: (M4aBitrate) -> Unit,
    onSelectCoverSize: (CoverOutputSize) -> Unit,
    onSelectJpegQuality: (Int) -> Unit,
    onToggleCreateCompressedCopy: (Boolean) -> Unit,
    onSelectAspectRatio: (CoverAspectRatio) -> Unit = {},
    onSelectFitMode: (CoverFitMode) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    BackHandler(enabled = true) { onBack() }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.settings_quality_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("quality_settings_back_button"),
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 620.dp)
                    .verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    text = stringResource(R.string.settings_quality_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                // 1. Audio defaults card
                StudioCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    contentPadding = 16.dp,
                ) {
                    SectionHeading(
                        icon = Icons.Rounded.HighQuality,
                        title = stringResource(R.string.settings_audio_section_title),
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = stringResource(R.string.settings_audio_format_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = stringResource(R.string.settings_audio_format_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        OutputAudioFormat.entries.forEach { format ->
                            FilterChip(
                                selected = settings.defaultOutputFormat == format,
                                onClick = { onSelectFormat(format) },
                                label = { Text(format.label) },
                                modifier = Modifier.testTag("settings_format_${format.extension}"),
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
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.settings_preserve_codec_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = stringResource(R.string.settings_preserve_codec_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.preserveOriginalCodec,
                            onCheckedChange = onTogglePreserveOriginalCodec,
                            modifier = Modifier.testTag("settings_preserve_codec_switch"),
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

                    Text(
                        text = stringResource(R.string.settings_mp3_bitrate_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = stringResource(R.string.settings_mp3_bitrate_desc),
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
                            Mp3Bitrate.entries.forEach { br ->
                                FilterChip(
                                    selected = settings.defaultMp3Bitrate == br,
                                    onClick = { onSelectMp3Bitrate(br) },
                                    label = {
                                        Text(
                                            text = "${br.kbps} Kbps",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                                        )
                                    },
                                    modifier = Modifier.testTag("settings_mp3_bitrate_${br.kbps}"),
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.settings_m4a_bitrate_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = stringResource(R.string.settings_m4a_bitrate_desc),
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
                                    selected = settings.defaultM4aBitrate == br,
                                    onClick = { onSelectM4aBitrate(br) },
                                    label = {
                                        Text(
                                            text = "${br.kbps} Kbps",
                                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = TechMonoFamily),
                                        )
                                    },
                                    modifier = Modifier.testTag("settings_m4a_bitrate_${br.kbps}"),
                                )
                            }
                        }
                    }
                }

                // 2. Cover compression & size defaults card
                StudioCard(
                    modifier = Modifier.fillMaxWidth(),
                    cornerRadius = 22.dp,
                    contentPadding = 16.dp,
                ) {
                    SectionHeading(
                        icon = Icons.Rounded.PhotoSizeSelectLarge,
                        title = stringResource(R.string.settings_cover_section_title),
                    )
                    Spacer(modifier = Modifier.height(14.dp))

                    Text(
                        text = stringResource(R.string.settings_cover_aspect_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = stringResource(R.string.settings_cover_aspect_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        CoverAspectRatio.entries.filter { it != CoverAspectRatio.FREE }.forEach { ratio ->
                            val label = if (ratio == CoverAspectRatio.ORIGINAL) {
                                stringResource(R.string.cover_editor_ratio_original)
                            } else {
                                ratio.label
                            }
                            FilterChip(
                                selected = settings.defaultAspectRatio == ratio,
                                onClick = { onSelectAspectRatio(ratio) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("settings_aspect_${ratio.name.lowercase()}"),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.settings_cover_fit_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = stringResource(R.string.settings_cover_fit_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        FilterChip(
                            selected = settings.defaultFitMode == CoverFitMode.FIT,
                            onClick = { onSelectFitMode(CoverFitMode.FIT) },
                            label = { Text(stringResource(R.string.cover_editor_fit_contain)) },
                            modifier = Modifier.testTag("settings_fit_contain"),
                        )
                        FilterChip(
                            selected = settings.defaultFitMode == CoverFitMode.FILL,
                            onClick = { onSelectFitMode(CoverFitMode.FILL) },
                            label = { Text(stringResource(R.string.cover_editor_fit_fill)) },
                            modifier = Modifier.testTag("settings_fit_fill"),
                        )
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
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = stringResource(R.string.settings_compressed_copy_title),
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Text(
                                text = stringResource(R.string.settings_compressed_copy_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = settings.createCompressedCopy,
                            onCheckedChange = onToggleCreateCompressedCopy,
                            modifier = Modifier.testTag("settings_compressed_copy_switch"),
                        )
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )

                    Text(
                        text = stringResource(R.string.settings_cover_size_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = stringResource(R.string.settings_cover_size_desc),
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
                                selected = settings.defaultCoverSize == sizeOption,
                                enabled = settings.createCompressedCopy || sizeOption == CoverOutputSize.ORIGINAL,
                                onClick = { onSelectCoverSize(sizeOption) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("settings_cover_size_${sizeOption.name.lowercase()}"),
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.settings_jpeg_quality_title),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Text(
                        text = stringResource(R.string.settings_jpeg_quality_desc),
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
                                selected = settings.jpegQualityPercent == preset.percent,
                                onClick = { onSelectJpegQuality(preset.percent) },
                                label = { Text(label) },
                                modifier = Modifier.testTag("settings_jpeg_quality_${preset.percent}"),
                            )
                        }
                    }
                }

                // 3. Output file size summary card
                val mp3BytesPerMin = (settings.defaultMp3Bitrate.kbps.toLong() * 1000L * 60L) / 8L
                val m4aBytesPerMin = (settings.defaultM4aBitrate.kbps.toLong() * 1000L * 60L) / 8L
                val approxCoverBytes = estimateApproxCoverBytes(
                    size = if (settings.createCompressedCopy) settings.defaultCoverSize else CoverOutputSize.ORIGINAL,
                    jpegQuality = settings.jpegQualityPercent,
                )

                StudioCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_storage_summary_card"),
                    containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
                    borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.3f),
                    cornerRadius = 22.dp,
                    contentPadding = 16.dp,
                ) {
                    SectionHeading(
                        icon = Icons.Rounded.DataUsage,
                        title = stringResource(R.string.settings_storage_summary_title),
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.settings_storage_summary_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    SummaryBulletLine(
                        stringResource(
                            R.string.settings_storage_mp3_line,
                            settings.defaultMp3Bitrate.kbps,
                            FormatUtils.formatFileSize(mp3BytesPerMin),
                        ),
                    )
                    SummaryBulletLine(
                        stringResource(
                            R.string.settings_storage_m4a_line,
                            settings.defaultM4aBitrate.kbps,
                            FormatUtils.formatFileSize(m4aBytesPerMin),
                        ),
                    )
                    SummaryBulletLine(stringResource(R.string.settings_storage_flac_line))
                    val effectiveSize = if (settings.createCompressedCopy) settings.defaultCoverSize else CoverOutputSize.ORIGINAL
                    val coverSizeLine = if (effectiveSize.pixels != null && approxCoverBytes > 0L) {
                        stringResource(
                            R.string.settings_storage_cover_line,
                            "${effectiveSize.pixels}px",
                            settings.jpegQualityPercent,
                            FormatUtils.formatFileSize(approxCoverBytes),
                        )
                    } else {
                        stringResource(R.string.settings_storage_cover_original_line)
                    }
                    SummaryBulletLine(coverSizeLine)

                    Spacer(modifier = Modifier.height(10.dp))
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.7f),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = stringResource(R.string.settings_storage_flac_honest_note),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
            }
        }
    }
}

@Composable
private fun SectionHeading(
    icon: ImageVector,
    title: String,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(19.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun SummaryBulletLine(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondary),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

private fun estimateApproxCoverBytes(size: CoverOutputSize, jpegQuality: Int): Long {
    val px = size.pixels ?: return 0L
    val base = when (px) {
        256 -> 18_000.0
        512 -> 52_000.0
        800 -> 115_000.0
        else -> 120_000.0
    }
    val factor = (jpegQuality.coerceIn(50, 100) / 85.0).let { it * it }
    return (base * factor).roundToLong().coerceAtLeast(8_000L)
}
