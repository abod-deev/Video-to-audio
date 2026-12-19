package com.example.domain.model

enum class AudioFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
    val tagStandard: String,
    val isSupportedForEditing: Boolean,
) {
    MP3(
        label = "MP3",
        extension = "mp3",
        mimeType = "audio/mpeg",
        tagStandard = "ID3v2 APIC",
        isSupportedForEditing = true,
    ),
    M4A(
        label = "M4A",
        extension = "m4a",
        mimeType = "audio/mp4",
        tagStandard = "MP4 covr",
        isSupportedForEditing = true,
    ),
    FLAC(
        label = "FLAC",
        extension = "flac",
        mimeType = "audio/flac",
        tagStandard = "FLAC PICTURE",
        isSupportedForEditing = true,
    ),
    OGG(
        label = "OGG",
        extension = "ogg",
        mimeType = "audio/ogg",
        tagStandard = "Vorbis / Opus PICTURE",
        isSupportedForEditing = true,
    ),
    UNSUPPORTED(
        label = "غير مدعومة",
        extension = "bin",
        mimeType = "audio/*",
        tagStandard = "—",
        isSupportedForEditing = false,
    ),
}

enum class CoverImageFormat(
    val label: String,
    val mimeType: String,
) {
    JPEG("JPEG", "image/jpeg"),
    PNG("PNG", "image/png"),
}

enum class CoverAspectRatio(
    val ratio: Float?,
    val label: String,
) {
    ORIGINAL(null, "الأصلية"),
    SQUARE(1f, "1:1"),
    LANDSCAPE_16_9(16f / 9f, "16:9"),
    PORTRAIT_9_16(9f / 16f, "9:16"),
    RATIO_4_3(4f / 3f, "4:3"),
    RATIO_3_4(3f / 4f, "3:4"),
    RATIO_3_2(3f / 2f, "3:2"),
    RATIO_2_3(2f / 3f, "2:3"),
    FREE(null, "حر"),
    ;

    companion object {
        val DEFAULT = ORIGINAL
    }
}

enum class CoverFitMode {
    FIT,
    FILL,
    ;

    companion object {
        val DEFAULT = FIT
    }
}

enum class CoverFillBackground {
    BLUR,
    DARK,
    LIGHT,
    AMBIENT,
    TRANSPARENT,
    ;

    companion object {
        val DEFAULT = BLUR
    }
}

/**
 * Optional maximum longest-side resolution limit, completely decoupled from aspect ratio.
 * Selecting an aspect ratio never reduces image resolution on its own.
 */
enum class CoverOutputSize(val pixels: Int?) {
    ORIGINAL(null),
    HIGH_800(800),
    MEDIUM_512(512),
    SMALL_256(256),
    ;

    companion object {
        val DEFAULT = ORIGINAL
    }
}

enum class CoverJpegQuality(val percent: Int) {
    Q70(70),
    Q80(80),
    Q85(85),
    Q90(90),
    Q95(95),
    ;

    companion object {
        val DEFAULT = Q85
        val USER_PRESETS = listOf(Q70, Q80, Q90, Q95)
    }
}

data class EmbeddedPicture(
    val data: ByteArray,
    val mimeType: String,
    val width: Int = 0,
    val height: Int = 0,
    val pictureType: String = "Front Cover",
    val description: String = "",
) {
    val sizeBytes: Int get() = data.size

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is EmbeddedPicture) return false
        return data.contentEquals(other.data) &&
            mimeType == other.mimeType &&
            width == other.width &&
            height == other.height &&
            pictureType == other.pictureType &&
            description == other.description
    }

    override fun hashCode(): Int {
        var result = data.contentHashCode()
        result = 31 * result + mimeType.hashCode()
        result = 31 * result + width
        result = 31 * result + height
        result = 31 * result + pictureType.hashCode()
        result = 31 * result + description.hashCode()
        return result
    }
}

data class TrackMetadata(
    val title: String,
    val artist: String,
    val album: String,
)

data class AudioFileDetails(
    val uriString: String,
    val displayName: String,
    val format: AudioFormat,
    val rawExtension: String,
    val fileSizeBytes: Long,
    val durationMs: Long,
    val bitrateKbps: Int,
    val sampleRateHz: Int,
    val metadata: TrackMetadata,
    val existingCover: EmbeddedPicture?,
    val existingCoverCount: Int,
    val canOverwriteOriginal: Boolean,
)

sealed interface CoverChange {
    data object Unchanged : CoverChange
    data class Replace(val picture: EmbeddedPicture) : CoverChange
    data object Remove : CoverChange
}

enum class SaveMode {
    SAVE_COPY,
    OVERWRITE_ORIGINAL,
}

enum class OperationKind {
    ADD_COVER,
    REPLACE_COVER,
    REMOVE_COVER,
    EDIT_METADATA,
}

enum class PipelineStep {
    BACKUP_ORIGINAL,
    FINGERPRINT_AUDIO,
    EMBED_TAGS_AND_COVER,
    WRITE_DESTINATION,
    VERIFY_COVER_READBACK,
    VERIFY_INTEGRITY,
}

enum class StepStatus {
    PENDING,
    RUNNING,
    DONE,
    FAILED,
}

enum class OriginalSafetyState {
    UNTOUCHED,
    RESTORED_FROM_BACKUP,
    RESTORE_FAILED,
}

data class VerificationReport(
    val format: AudioFormat,
    val saveMode: SaveMode,
    val operationKind: OperationKind,
    val destinationUriString: String,
    val destinationDisplayName: String,
    val originalSizeBytes: Long,
    val finalSizeBytes: Long,
    val embeddedPictureCount: Int,
    val verifiedCover: EmbeddedPicture?,
    val verifiedMetadata: TrackMetadata,
    val audioPayloadSha256: String,
    val audioPayloadMatched: Boolean,
    val systemRetrieverDetectedCover: Boolean?,
    val processedAtEpochMs: Long,
)

sealed interface ProcessingOutcome {
    data class InProgress(
        val steps: Map<PipelineStep, StepStatus>,
    ) : ProcessingOutcome

    data class Success(
        val steps: Map<PipelineStep, StepStatus>,
        val report: VerificationReport,
    ) : ProcessingOutcome

    data class Failure(
        val steps: Map<PipelineStep, StepStatus>,
        val message: String,
        val safetyState: OriginalSafetyState,
    ) : ProcessingOutcome
}

data class HistoryItem(
    val id: Long,
    val fileUriString: String,
    val displayName: String,
    val title: String,
    val artist: String,
    val album: String,
    val format: AudioFormat,
    val operationKind: OperationKind,
    val saveMode: SaveMode,
    val verified: Boolean,
    val errorMessage: String?,
    val originalSizeBytes: Long,
    val finalSizeBytes: Long,
    val embeddedPictureCount: Int,
    val coverWidth: Int,
    val coverHeight: Int,
    val coverSizeBytes: Int,
    val coverMimeType: String,
    val audioIntegrityMatched: Boolean,
    val thumbnailPath: String?,
    val processedAtEpochMs: Long,
)

enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM,
}
