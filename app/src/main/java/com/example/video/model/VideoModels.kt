package com.example.video.model

import com.example.data.image.CropTransform
import com.example.domain.model.AudioFormat
import com.example.domain.model.CoverImageFormat
import com.example.domain.model.CoverJpegQuality
import com.example.domain.model.CoverOutputSize
import com.example.domain.model.TrackMetadata
import java.io.File
import java.util.Locale
import kotlin.math.roundToLong

const val M4A_TARGET_BITRATE_KBPS = 192

enum class OriginalArtworkOrigin {
    EMBEDDED,
    SYSTEM,
    NONE,
}

enum class OutputAudioFormat(
    val label: String,
    val shortLabel: String,
    val extension: String,
    val mimeType: String,
    val tagStandard: String,
) {
    MP3(
        label = "MP3",
        shortLabel = "MP3",
        extension = "mp3",
        mimeType = "audio/mpeg",
        tagStandard = "ID3v2 APIC",
    ),
    M4A(
        label = "M4A / AAC",
        shortLabel = "M4A",
        extension = "m4a",
        mimeType = "audio/mp4",
        tagStandard = "MP4 covr",
    ),
    FLAC(
        label = "FLAC",
        shortLabel = "FLAC",
        extension = "flac",
        mimeType = "audio/flac",
        tagStandard = "FLAC PICTURE",
    );

    fun toAudioFormat(): AudioFormat = when (this) {
        MP3 -> AudioFormat.MP3
        M4A -> AudioFormat.M4A
        FLAC -> AudioFormat.FLAC
    }
}

enum class Mp3Bitrate(val kbps: Int) {
    K128(128),
    K192(192),
    K256(256),
    K320(320),
}

enum class M4aBitrate(val kbps: Int) {
    K128(128),
    K192(192),
    K256(256),
}

enum class ExtractionMode {
    STREAM_COPY,
    RE_ENCODE,
}

sealed interface VideoCoverSource {
    data object OriginalThumbnail : VideoCoverSource
    data class VideoFrame(val timestampMs: Long) : VideoCoverSource
    data class GalleryImage(val uriString: String) : VideoCoverSource
    data object None : VideoCoverSource
}

data class VideoCoverConfig(
    val source: VideoCoverSource = VideoCoverSource.OriginalThumbnail,
    val transform: CropTransform = CropTransform(),
    val rotationDegrees: Int = 0,
    val outputSize: CoverOutputSize = CoverOutputSize.ORIGINAL,
    val outputFormat: CoverImageFormat = CoverImageFormat.JPEG,
    val jpegQuality: Int = CoverJpegQuality.DEFAULT.percent,
    val rawCoverFilePath: String? = null,
    val croppedCoverFilePath: String? = null,
    val originalCoverSizeBytes: Long = 0L,
    val croppedWidth: Int = 0,
    val croppedHeight: Int = 0,
    val croppedSizeBytes: Int = 0,
    val coverRevision: Long = 0L,
)

enum class ConversionItemStatus {
    QUEUED,
    EXTRACTING,
    EMBEDDING,
    SAVING,
    VERIFYING,
    COMPLETED,
    FAILED,
    CANCELLED,
}

data class VideoQueueItem(
    val id: String,
    val sourceUriString: String,
    val sourceDisplayName: String,
    val containerExt: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val audioCodec: String,
    val audioMimeType: String,
    val audioSampleRateHz: Int,
    val audioChannels: Int,
    val hasAudioTrack: Boolean,
    val originalThumbnailPath: String?,
    val outputFileName: String,
    val metadata: TrackMetadata,
    val outputFormat: OutputAudioFormat = OutputAudioFormat.MP3,
    val mp3Bitrate: Mp3Bitrate = Mp3Bitrate.K192,
    val m4aBitrate: M4aBitrate = M4aBitrate.K192,
    val extractionMode: ExtractionMode = ExtractionMode.STREAM_COPY,
    val trimStartMs: Long = 0L,
    val trimEndMs: Long = durationMs,
    val coverConfig: VideoCoverConfig = VideoCoverConfig(),
    val status: ConversionItemStatus = ConversionItemStatus.QUEUED,
    val progress: Float = 0f,
    val etaMs: Long? = null,
    val errorMessage: String? = null,
    val originalArtworkOrigin: OriginalArtworkOrigin = if (originalThumbnailPath != null) {
        OriginalArtworkOrigin.EMBEDDED
    } else {
        OriginalArtworkOrigin.NONE
    },
    val audioBitrateKbps: Int = 0,
) {
    val normalizedCodec: String
        get() = normalizeAudioCodec(audioCodec, audioMimeType)

    val isStreamCopyCompatible: Boolean
        get() = isCodecCompatibleForStreamCopy(normalizedCodec, outputFormat)

    val willUseStreamCopy: Boolean
        get() = extractionMode == ExtractionMode.STREAM_COPY && isStreamCopyCompatible

    val isLossyToFlac: Boolean
        get() = outputFormat == OutputAudioFormat.FLAC && !willUseStreamCopy && isLossyAudioCodec(normalizedCodec)

    val isTrimmed: Boolean
        get() = durationMs > 0L && (trimStartMs > 250L || (trimEndMs in 1L until (durationMs - 250L)))

    val effectiveDurationMs: Long
        get() {
            if (durationMs <= 0L) return 0L
            val start = trimStartMs.coerceIn(0L, durationMs)
            val end = trimEndMs.coerceIn(start, durationMs)
            return (end - start).coerceAtLeast(100L)
        }

    val resolutionLabel: String
        get() = if (width > 0 && height > 0) "${width}×${height}" else "—"

    val codecDisplayLabel: String
        get() = normalizedCodec.ifBlank { "—" }.uppercase(Locale.US)

    val activePreviewPath: String?
        get() = when (coverConfig.source) {
            VideoCoverSource.None -> null
            VideoCoverSource.OriginalThumbnail -> if (originalThumbnailPath != null) {
                coverConfig.croppedCoverFilePath ?: coverConfig.rawCoverFilePath ?: originalThumbnailPath
            } else {
                null
            }
            else -> coverConfig.croppedCoverFilePath
                ?: coverConfig.rawCoverFilePath
                ?: originalThumbnailPath
        }
}

sealed interface EstimatedAudioSize {
    val coverBytes: Long

    data class ExactEstimate(
        val estimatedBytes: Long,
        val audioBytes: Long,
        override val coverBytes: Long,
        val targetBitrateKbps: Int,
        val isStreamCopy: Boolean,
    ) : EstimatedAudioSize

    data class VariableRange(
        val minBytes: Long,
        val maxBytes: Long,
        override val coverBytes: Long,
        val sampleRateHz: Int,
        val channels: Int,
    ) : EstimatedAudioSize

    data class Unknown(
        override val coverBytes: Long,
    ) : EstimatedAudioSize
}

data class BatchEstimatedAudioSize(
    val minTotalBytes: Long,
    val maxTotalBytes: Long,
    val hasVariableOrUnknown: Boolean,
)

object AudioSizeEstimator {
    private const val MP3_HEADER_OVERHEAD_BYTES = 16_384L
    private const val M4A_HEADER_OVERHEAD_BYTES = 24_576L
    private const val FLAC_HEADER_OVERHEAD_BYTES = 8_192L
    private const val DEFAULT_JPEG_COVER_FALLBACK_BYTES = 120_000L
    private const val MAX_ESTIMATED_JPEG_COVER_BYTES = 250_000L
    private const val MIN_ESTIMATED_PNG_COVER_BYTES = 300_000L
    private const val MAX_ESTIMATED_PNG_COVER_BYTES = 1_500_000L

    fun estimate(
        item: VideoQueueItem,
        fileSizeLookup: (String) -> Long = ::defaultFileSizeLookup,
    ): EstimatedAudioSize = estimate(
        durationMs = item.effectiveDurationMs,
        outputFormat = item.outputFormat,
        mp3Bitrate = item.mp3Bitrate,
        m4aBitrate = item.m4aBitrate,
        useStreamCopy = item.willUseStreamCopy,
        sourceAudioBitrateKbps = item.audioBitrateKbps,
        sampleRateHz = item.audioSampleRateHz,
        channels = item.audioChannels,
        coverConfig = item.coverConfig,
        originalThumbnailPath = item.originalThumbnailPath,
        fileSizeLookup = fileSizeLookup,
    )

    fun estimate(
        durationMs: Long,
        outputFormat: OutputAudioFormat,
        mp3Bitrate: Mp3Bitrate,
        m4aBitrate: M4aBitrate = M4aBitrate.K192,
        useStreamCopy: Boolean,
        sourceAudioBitrateKbps: Int,
        sampleRateHz: Int,
        channels: Int,
        coverConfig: VideoCoverConfig,
        originalThumbnailPath: String?,
        fileSizeLookup: (String) -> Long = ::defaultFileSizeLookup,
    ): EstimatedAudioSize {
        val coverBytes = estimateCoverBytes(coverConfig, originalThumbnailPath, fileSizeLookup)
        if (durationMs <= 0L) {
            return EstimatedAudioSize.Unknown(coverBytes = coverBytes)
        }

        if (useStreamCopy) {
            if (sourceAudioBitrateKbps <= 0) {
                return EstimatedAudioSize.Unknown(coverBytes = coverBytes)
            }
            val rawAudioBytes = bitrateToBytes(sourceAudioBitrateKbps, durationMs)
            val overhead = when (outputFormat) {
                OutputAudioFormat.MP3 -> MP3_HEADER_OVERHEAD_BYTES + (rawAudioBytes * 0.01).roundToLong()
                OutputAudioFormat.M4A -> M4A_HEADER_OVERHEAD_BYTES + (rawAudioBytes * 0.015).roundToLong()
                OutputAudioFormat.FLAC -> FLAC_HEADER_OVERHEAD_BYTES + (rawAudioBytes * 0.01).roundToLong()
            }
            val total = rawAudioBytes + overhead + coverBytes
            return EstimatedAudioSize.ExactEstimate(
                estimatedBytes = total,
                audioBytes = rawAudioBytes + overhead,
                coverBytes = coverBytes,
                targetBitrateKbps = sourceAudioBitrateKbps,
                isStreamCopy = true,
            )
        }

        return when (outputFormat) {
            OutputAudioFormat.MP3 -> {
                val kbps = mp3Bitrate.kbps
                val rawAudioBytes = bitrateToBytes(kbps, durationMs)
                val overhead = MP3_HEADER_OVERHEAD_BYTES + (rawAudioBytes * 0.01).roundToLong()
                EstimatedAudioSize.ExactEstimate(
                    estimatedBytes = rawAudioBytes + overhead + coverBytes,
                    audioBytes = rawAudioBytes + overhead,
                    coverBytes = coverBytes,
                    targetBitrateKbps = kbps,
                    isStreamCopy = false,
                )
            }
            OutputAudioFormat.M4A -> {
                val kbps = m4aBitrate.kbps
                val rawAudioBytes = bitrateToBytes(kbps, durationMs)
                val overhead = M4A_HEADER_OVERHEAD_BYTES + (rawAudioBytes * 0.015).roundToLong()
                EstimatedAudioSize.ExactEstimate(
                    estimatedBytes = rawAudioBytes + overhead + coverBytes,
                    audioBytes = rawAudioBytes + overhead,
                    coverBytes = coverBytes,
                    targetBitrateKbps = kbps,
                    isStreamCopy = false,
                )
            }
            OutputAudioFormat.FLAC -> {
                val effectiveSr = if (sampleRateHz > 0) sampleRateHz else 44_100
                val effectiveCh = if (channels in 1..8) channels else 2
                val scale = ((effectiveSr / 44_100.0) * (effectiveCh / 2.0)).coerceIn(0.4, 4.0)
                val minKbps = (500.0 * scale).roundToLong().toInt().coerceAtLeast(180)
                val maxKbps = (1_050.0 * scale).roundToLong().toInt().coerceAtLeast(minKbps + 120)
                val minBytes = bitrateToBytes(minKbps, durationMs) + FLAC_HEADER_OVERHEAD_BYTES + coverBytes
                val maxBytes = bitrateToBytes(maxKbps, durationMs) + FLAC_HEADER_OVERHEAD_BYTES + coverBytes
                EstimatedAudioSize.VariableRange(
                    minBytes = minBytes,
                    maxBytes = maxBytes,
                    coverBytes = coverBytes,
                    sampleRateHz = effectiveSr,
                    channels = effectiveCh,
                )
            }
        }
    }

    fun estimateBatch(
        items: List<VideoQueueItem>,
        fileSizeLookup: (String) -> Long = ::defaultFileSizeLookup,
    ): BatchEstimatedAudioSize {
        var minTotal = 0L
        var maxTotal = 0L
        var hasVariable = false
        for (item in items) {
            if (!item.hasAudioTrack || item.status == ConversionItemStatus.COMPLETED) continue
            when (val est = estimate(item, fileSizeLookup)) {
                is EstimatedAudioSize.ExactEstimate -> {
                    minTotal += est.estimatedBytes
                    maxTotal += est.estimatedBytes
                }
                is EstimatedAudioSize.VariableRange -> {
                    minTotal += est.minBytes
                    maxTotal += est.maxBytes
                    hasVariable = true
                }
                is EstimatedAudioSize.Unknown -> {
                    minTotal += est.coverBytes
                    maxTotal += est.coverBytes
                    hasVariable = true
                }
            }
        }
        return BatchEstimatedAudioSize(
            minTotalBytes = minTotal,
            maxTotalBytes = maxTotal,
            hasVariableOrUnknown = hasVariable,
        )
    }

    fun estimateCoverBytes(
        coverConfig: VideoCoverConfig,
        originalThumbnailPath: String?,
        fileSizeLookup: (String) -> Long = ::defaultFileSizeLookup,
    ): Long {
        if (coverConfig.source is VideoCoverSource.None) return 0L
        if (coverConfig.source is VideoCoverSource.OriginalThumbnail &&
            coverConfig.rawCoverFilePath.isNullOrBlank() &&
            coverConfig.croppedCoverFilePath.isNullOrBlank() &&
            originalThumbnailPath.isNullOrBlank()
        ) {
            return 0L
        }
        if (coverConfig.croppedSizeBytes > 0) return coverConfig.croppedSizeBytes.toLong()
        val path = coverConfig.rawCoverFilePath ?: originalThumbnailPath
        val rawBytes = if (!path.isNullOrBlank()) fileSizeLookup(path).coerceAtLeast(0L) else 0L
        val qualityFactor = (coverConfig.jpegQuality.coerceIn(50, 100) / 85.0)
        val sizeScale = when (coverConfig.outputSize) {
            CoverOutputSize.SMALL_256 -> 0.42
            CoverOutputSize.MEDIUM_512 -> 1.0
            CoverOutputSize.HIGH_800 -> 1.85
            CoverOutputSize.ORIGINAL -> 2.4
        }
        return when (coverConfig.outputFormat) {
            CoverImageFormat.PNG -> rawBytes.coerceIn(
                (MIN_ESTIMATED_PNG_COVER_BYTES * sizeScale * 0.35).roundToLong().coerceAtLeast(32_000L),
                MAX_ESTIMATED_PNG_COVER_BYTES,
            )
            CoverImageFormat.JPEG -> {
                val baseline = (55_000L * sizeScale * qualityFactor).roundToLong().coerceIn(12_000L, MAX_ESTIMATED_JPEG_COVER_BYTES)
                if (rawBytes > 0L) minOf(rawBytes, baseline).coerceAtLeast(8_000L)
                else baseline
            }
        }
    }

    private fun bitrateToBytes(bitrateKbps: Int, durationMs: Long): Long {
        if (bitrateKbps <= 0 || durationMs <= 0L) return 0L
        return ((bitrateKbps.toLong() * 1000L * durationMs) / 8_000L).coerceAtLeast(0L)
    }

    private fun defaultFileSizeLookup(path: String): Long =
        runCatching { File(path).takeIf { it.exists() && it.isFile }?.length() ?: 0L }.getOrDefault(0L)
}

data class SaveFolderConfig(
    val treeUriString: String? = null,
    val displayName: String? = null,
)

data class AudioQualityComparison(
    val sourceCodec: String,
    val sourceBitrateKbps: Int,
    val sourceSampleRateHz: Int,
    val sourceChannels: Int,
    val sourceDurationMs: Long,
    val outputCodec: String,
    val outputBitrateKbps: Int,
    val outputSampleRateHz: Int,
    val outputChannels: Int,
    val outputDurationMs: Long,
    val hasVideoTrack: Boolean,
    val isPlayable: Boolean,
    val usedStreamCopy: Boolean,
    val lossyReencodeOccurred: Boolean,
)

data class ConvertedAudioResult(
    val id: String,
    val queueItemId: String,
    val outputUriString: String,
    val parentFolderUriString: String?,
    val displayName: String,
    val format: OutputAudioFormat,
    val usedStreamCopy: Boolean,
    val durationMs: Long,
    val expectedDurationMs: Long,
    val fileSizeBytes: Long,
    val metadata: TrackMetadata,
    val embeddedPictureCount: Int,
    val coverPreviewPath: String?,
    val coverWidth: Int,
    val coverHeight: Int,
    val coverSizeBytes: Int,
    val coverMimeType: String,
    val isPlayableVerified: Boolean,
    val isMetadataVerified: Boolean,
    val completedAtEpochMs: Long,
    val originalCoverSizeBytes: Long = 0L,
    val qualityComparison: AudioQualityComparison? = null,
)

data class ConversionFailure(
    val itemId: String,
    val sourceDisplayName: String,
    val reason: String,
)

data class BatchConversionState(
    val isRunning: Boolean = false,
    val isCancelled: Boolean = false,
    val activeItemId: String? = null,
    val currentIndex: Int = 0,
    val totalCount: Int = 0,
    val overallProgress: Float = 0f,
    val overallEtaMs: Long? = null,
    val results: List<ConvertedAudioResult> = emptyList(),
    val failures: List<ConversionFailure> = emptyList(),
    val runId: Long = 0L,
    val finishedRunId: Long = 0L,
)

fun normalizeAudioCodec(codec: String, mimeType: String): String {
    val c = codec.trim().lowercase(Locale.US)
    val m = mimeType.trim().lowercase(Locale.US)
    return when {
        c.startsWith("aac") || c == "mp4a" || m.contains("mp4a") || m.contains("aac") -> "aac"
        c == "mp3" || c == "mp3float" || m == "audio/mpeg" -> "mp3"
        c == "flac" || m == "audio/flac" -> "flac"
        c == "alac" || m == "audio/alac" -> "alac"
        c == "opus" || m == "audio/opus" -> "opus"
        c == "vorbis" || m == "audio/vorbis" -> "vorbis"
        c == "ac3" || m == "audio/ac3" -> "ac3"
        c == "eac3" || m == "audio/eac3" -> "eac3"
        c.startsWith("pcm") || m == "audio/raw" -> "pcm"
        c.isNotBlank() -> c
        else -> m.substringAfter('/').ifBlank { "" }
    }
}

fun isCodecCompatibleForStreamCopy(normalizedCodec: String, outputFormat: OutputAudioFormat): Boolean {
    return when (outputFormat) {
        OutputAudioFormat.M4A -> normalizedCodec in setOf("aac", "alac")
        OutputAudioFormat.MP3 -> normalizedCodec == "mp3"
        OutputAudioFormat.FLAC -> normalizedCodec == "flac"
    }
}

fun isLossyAudioCodec(normalizedCodec: String): Boolean =
    normalizedCodec in setOf("aac", "mp3", "opus", "vorbis", "ac3", "eac3", "wma", "amr", "amr_nb", "amr_wb", "speex")

fun sanitizeOutputFileBase(rawName: String, fallback: String = "audio"): String {
    val cleaned = rawName
        .trim()
        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .replace(Regex("\\s+"), " ")
        .trim('.')
        .take(120)
    return cleaned.ifBlank { fallback }
}
