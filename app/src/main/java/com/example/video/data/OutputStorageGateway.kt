package com.example.video.data

import android.content.ContentValues
import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.R
import com.example.data.audio.AudioContainerInspector
import com.example.data.image.CoverImageProcessor
import com.example.domain.model.EmbeddedPicture
import com.example.video.model.OutputAudioFormat
import com.example.video.model.SaveFolderConfig
import com.example.video.model.VideoCoverConfig
import com.example.video.model.VideoCoverSource
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer

data class SavedOutputFile(
    val uriString: String,
    val displayName: String,
    val parentFolderUriString: String?,
    val sizeBytes: Long,
)

data class PlayabilityCheckResult(
    val isPlayable: Boolean,
    val hasAudioTrack: Boolean,
    val durationMs: Long,
    val hasVideoTrack: Boolean = false,
    val codecMime: String = "",
    val bitrateKbps: Int = 0,
    val sampleRateHz: Int = 0,
    val channels: Int = 0,
)

interface OutputStorageGateway {
    fun requiresExplicitFolderPicker(saveFolder: SaveFolderConfig): Boolean

    fun saveStagedFile(
        stagedFile: File,
        desiredFileName: String,
        format: OutputAudioFormat,
        saveFolder: SaveFolderConfig,
    ): SavedOutputFile?

    fun copyFromUriForVerification(uriString: String, destinationFile: File): Boolean

    fun deleteOutput(uriString: String)
}

interface AudioPlayabilityVerifier {
    fun verify(localFile: File, uriString: String): PlayabilityCheckResult
}

interface VideoCoverEncoder {
    fun encodeCover(
        coverConfig: VideoCoverConfig,
        originalThumbnailPath: String?,
    ): EmbeddedPicture?
}

interface VideoStringProvider {
    fun noAudioTrack(): String
    fun coverEncodeFailed(): String
    fun tagWriteFailed(): String
    fun coverWriteFailed(): String
    fun saveFailed(): String
    fun folderRequired(): String
    fun readBackFailed(): String
    fun containerInvalid(): String
    fun coverMissingAfterSave(): String
    fun coverMismatchAfterSave(): String
    fun duplicateCoversAfterSave(count: Int): String
    fun coverNotRemoved(): String
    fun audioUnplayable(): String
    fun videoTrackPresent(): String = audioUnplayable()
    fun durationMismatch(): String
    fun cancelled(): String
    fun unexpected(detail: String): String
}

class AndroidVideoStringProvider(private val context: Context) : VideoStringProvider {
    override fun noAudioTrack() = context.getString(R.string.video_error_no_audio_track)
    override fun coverEncodeFailed() = context.getString(R.string.video_error_cover_encode)
    override fun tagWriteFailed() = context.getString(R.string.error_taglib_write_failed)
    override fun coverWriteFailed() = context.getString(R.string.error_taglib_picture_failed)
    override fun saveFailed() = context.getString(R.string.video_error_save_failed)
    override fun folderRequired() = context.getString(R.string.video_error_folder_required)
    override fun readBackFailed() = context.getString(R.string.video_error_readback_failed)
    override fun containerInvalid() = context.getString(R.string.video_error_container_invalid)
    override fun coverMissingAfterSave() = context.getString(R.string.error_verify_cover_missing)
    override fun coverMismatchAfterSave() = context.getString(R.string.error_verify_cover_mismatch)
    override fun duplicateCoversAfterSave(count: Int) =
        context.getString(R.string.error_verify_duplicate_covers, count)
    override fun coverNotRemoved() = context.getString(R.string.error_verify_cover_not_removed)
    override fun audioUnplayable() = context.getString(R.string.video_error_unplayable)
    override fun videoTrackPresent() = context.getString(R.string.video_error_video_track_present)
    override fun durationMismatch() = context.getString(R.string.video_error_duration_mismatch)
    override fun cancelled() = context.getString(R.string.video_error_cancelled)
    override fun unexpected(detail: String) = context.getString(R.string.error_unexpected, detail)
}

class AndroidVideoCoverEncoder : VideoCoverEncoder {
    override fun encodeCover(
        coverConfig: VideoCoverConfig,
        originalThumbnailPath: String?,
    ): EmbeddedPicture? {
        if (coverConfig.source is VideoCoverSource.None) return null

        val croppedPath = coverConfig.croppedCoverFilePath
        if (!croppedPath.isNullOrBlank()) {
            val croppedFile = File(croppedPath)
            if (croppedFile.exists() && croppedFile.length() > 0L) {
                val bytes = runCatching { croppedFile.readBytes() }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) {
                    val (mime, w, h) = AudioContainerInspector.detectImageMimeAndDimensions(bytes)
                    if (mime == "image/jpeg" || mime == "image/png") {
                        return EmbeddedPicture(
                            data = bytes,
                            mimeType = mime,
                            width = if (w > 0) w else coverConfig.croppedWidth,
                            height = if (h > 0) h else coverConfig.croppedHeight,
                            pictureType = "Front Cover",
                            description = "",
                        )
                    }
                }
            }
        }

        val rawPath = coverConfig.rawCoverFilePath ?: originalThumbnailPath ?: return null
        val rawFile = File(rawPath)
        if (!rawFile.exists() || rawFile.length() <= 0L) return null

        val effectiveTransform = coverConfig.transform.copy(
            rotationDegrees = coverConfig.rotationDegrees,
        )
        if (coverConfig.outputSize == com.example.domain.model.CoverOutputSize.ORIGINAL &&
            CoverImageProcessor.isTransformUnmodified(effectiveTransform)
        ) {
            val rawBytes = runCatching { rawFile.readBytes() }.getOrNull()
            if (rawBytes != null && rawBytes.isNotEmpty()) {
                val (mime, w, h) = AudioContainerInspector.detectImageMimeAndDimensions(rawBytes)
                if (mime == "image/jpeg" || mime == "image/png") {
                    return EmbeddedPicture(
                        data = rawBytes,
                        mimeType = mime,
                        width = w,
                        height = h,
                        pictureType = "Front Cover",
                        description = "",
                    )
                }
            }
        }

        val loaded = CoverImageProcessor.loadSourceImageFromFile(rawFile) ?: return null
        return try {
            CoverImageProcessor.cropAndEncode(
                source = loaded.previewBitmap,
                transform = effectiveTransform,
                outputSize = coverConfig.outputSize,
                format = coverConfig.outputFormat,
                jpegQuality = coverConfig.jpegQuality,
                preserveTransparency = true,
            )
        } finally {
            loaded.previewBitmap.recycle()
        }
    }
}

class AndroidOutputStorageGateway(
    private val context: Context,
) : OutputStorageGateway {

    override fun requiresExplicitFolderPicker(saveFolder: SaveFolderConfig): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.Q && saveFolder.treeUriString.isNullOrBlank()
    }

    override fun saveStagedFile(
        stagedFile: File,
        desiredFileName: String,
        format: OutputAudioFormat,
        saveFolder: SaveFolderConfig,
    ): SavedOutputFile? {
        if (!stagedFile.exists() || stagedFile.length() <= 0L) return null
        val fullName = if (desiredFileName.endsWith(".${format.extension}", ignoreCase = true)) {
            desiredFileName
        } else {
            "$desiredFileName.${format.extension}"
        }

        val treeUriStr = saveFolder.treeUriString
        return if (!treeUriStr.isNullOrBlank()) {
            saveToSafTree(stagedFile, fullName, format, treeUriStr)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            saveToMediaStore(stagedFile, fullName, format)
        } else {
            null
        }
    }

    private fun saveToSafTree(
        stagedFile: File,
        fullName: String,
        format: OutputAudioFormat,
        treeUriString: String,
    ): SavedOutputFile? {
        val resolver = context.contentResolver
        var createdUri: Uri? = null
        return runCatching {
            val treeUri = Uri.parse(treeUriString)
            val parentDocId = DocumentsContract.getTreeDocumentId(treeUri)
            val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
            createdUri = DocumentsContract.createDocument(resolver, parentDocUri, format.mimeType, fullName)
                ?: return null
            val target = createdUri!!
            resolver.openOutputStream(target, "w")?.use { out ->
                FileInputStream(stagedFile).use { input ->
                    input.copyTo(out, IO_BUFFER_SIZE)
                }
                out.flush()
            } ?: return null.also { deleteOutput(target.toString()) }

            val actualName = queryDisplayName(target) ?: fullName
            SavedOutputFile(
                uriString = target.toString(),
                displayName = actualName,
                parentFolderUriString = treeUriString,
                sizeBytes = stagedFile.length(),
            )
        }.getOrElse {
            createdUri?.let { deleteOutput(it.toString()) }
            null
        }
    }

    private fun saveToMediaStore(
        stagedFile: File,
        fullName: String,
        format: OutputAudioFormat,
    ): SavedOutputFile? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val resolver = context.contentResolver
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, fullName)
            put(MediaStore.Audio.Media.MIME_TYPE, format.mimeType)
            put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/Ghilaf")
            put(MediaStore.Audio.Media.IS_MUSIC, 1)
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        var insertedUri: Uri? = null
        return runCatching {
            insertedUri = resolver.insert(collection, values) ?: return null
            val target = insertedUri!!
            resolver.openOutputStream(target, "w")?.use { out ->
                FileInputStream(stagedFile).use { input ->
                    input.copyTo(out, IO_BUFFER_SIZE)
                }
                out.flush()
            } ?: return null.also { deleteOutput(target.toString()) }

            val publishValues = ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }
            resolver.update(target, publishValues, null, null)

            val actualName = queryDisplayName(target) ?: fullName
            SavedOutputFile(
                uriString = target.toString(),
                displayName = actualName,
                parentFolderUriString = null,
                sizeBytes = stagedFile.length(),
            )
        }.getOrElse {
            insertedUri?.let { deleteOutput(it.toString()) }
            null
        }
    }

    override fun copyFromUriForVerification(uriString: String, destinationFile: File): Boolean {
        return runCatching {
            val uri = Uri.parse(uriString)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(destinationFile).use { output ->
                    input.copyTo(output, IO_BUFFER_SIZE)
                }
            } ?: return false
            destinationFile.exists() && destinationFile.length() > 0L
        }.getOrDefault(false)
    }

    override fun deleteOutput(uriString: String) {
        runCatching {
            val uri = Uri.parse(uriString)
            if (DocumentsContract.isDocumentUri(context, uri)) {
                DocumentsContract.deleteDocument(context.contentResolver, uri)
            } else {
                context.contentResolver.delete(uri, null, null)
            }
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
                } else {
                    null
                }
            }
        }.getOrNull()
    }

    companion object {
        private const val IO_BUFFER_SIZE = 64 * 1024

        fun resolveTreeDisplayName(context: Context, treeUri: Uri): String {
            val queried = runCatching {
                val docId = DocumentsContract.getTreeDocumentId(treeUri)
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                context.contentResolver.query(
                    docUri,
                    arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                        if (idx >= 0 && !cursor.isNull(idx)) cursor.getString(idx) else null
                    } else {
                        null
                    }
                }
            }.getOrNull()
            if (!queried.isNullOrBlank()) return queried
            val rawId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull().orEmpty()
            return rawId.substringAfter(':').ifBlank { rawId }.ifBlank { "مجلد مخصص" }
        }
    }
}

class AndroidAudioPlayabilityVerifier : AudioPlayabilityVerifier {
    override fun verify(localFile: File, uriString: String): PlayabilityCheckResult {
        if (!localFile.exists() || localFile.length() <= 0L) {
            return PlayabilityCheckResult(
                isPlayable = false,
                hasAudioTrack = false,
                durationMs = 0L,
                hasVideoTrack = false,
            )
        }
        var hasAudio = false
        var hasVideo = false
        var readableSample = false
        var durationMs = 0L
        var codecMime = ""
        var bitrateKbps = 0
        var sampleRateHz = 0
        var channels = 0

        runCatching {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(localFile.absolutePath)
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/")) {
                        hasVideo = true
                    } else if (mime.startsWith("audio/") && !hasAudio) {
                        hasAudio = true
                        codecMime = mime
                        if (format.containsKey(MediaFormat.KEY_DURATION)) {
                            durationMs = (format.getLong(MediaFormat.KEY_DURATION) / 1000L).coerceAtLeast(0L)
                        }
                        if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRateHz = runCatching { format.getInteger(MediaFormat.KEY_SAMPLE_RATE) }.getOrDefault(0)
                        }
                        if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = runCatching { format.getInteger(MediaFormat.KEY_CHANNEL_COUNT) }.getOrDefault(0)
                        }
                        if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                            val bps = runCatching { format.getInteger(MediaFormat.KEY_BIT_RATE) }.getOrDefault(0)
                            if (bps > 0) bitrateKbps = bps / 1000
                        }
                        extractor.selectTrack(i)
                        val probeBuf = ByteBuffer.allocate(64 * 1024)
                        readableSample = extractor.readSampleData(probeBuf, 0) > 0
                    }
                }
            } finally {
                extractor.release()
            }
        }

        if (durationMs <= 0L || !hasAudio || !hasVideo || bitrateKbps <= 0) {
            runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(localFile.absolutePath)
                    val dur = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L
                    if (dur > 0L && durationMs <= 0L) durationMs = dur
                    if (bitrateKbps <= 0) {
                        val bps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                            ?.toLongOrNull() ?: 0L
                        if (bps > 0L) bitrateKbps = (bps / 1000L).toInt()
                    }
                    if (sampleRateHz <= 0) {
                        val sr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
                            ?.toIntOrNull() ?: 0
                        if (sr > 0) sampleRateHz = sr
                    }
                    val audioFlag = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                    if (audioFlag.equals("yes", ignoreCase = true) || audioFlag == "1") {
                        hasAudio = true
                    }
                    val videoFlag = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO)
                    if (videoFlag.equals("yes", ignoreCase = true) || videoFlag == "1") {
                        hasVideo = true
                    }
                } finally {
                    retriever.release()
                }
            }
        }

        return PlayabilityCheckResult(
            isPlayable = hasAudio && !hasVideo && (readableSample || durationMs > 0L),
            hasAudioTrack = hasAudio,
            durationMs = durationMs,
            hasVideoTrack = hasVideo,
            codecMime = codecMime,
            bitrateKbps = bitrateKbps,
            sampleRateHz = sampleRateHz,
            channels = channels,
        )
    }
}
