package com.example.video.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Point
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Size
import com.antonkarpenko.ffmpegkit.FFmpegKit
import com.antonkarpenko.ffmpegkit.FFmpegKitConfig
import com.antonkarpenko.ffmpegkit.FFprobeKit
import com.antonkarpenko.ffmpegkit.ReturnCode
import com.example.data.image.CoverImageProcessor
import com.example.domain.model.TrackMetadata
import com.example.video.model.ExtractionMode
import com.example.video.model.Mp3Bitrate
import com.example.video.model.OriginalArtworkOrigin
import com.example.video.model.OutputAudioFormat
import com.example.video.model.VideoCoverConfig
import com.example.video.model.VideoCoverSource
import com.example.video.model.VideoQueueItem
import com.example.video.model.sanitizeOutputFileBase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import kotlin.math.max
import kotlin.math.roundToInt

data class FilmstripFrame(
    val timestampMs: Long,
    val filePath: String,
)

internal data class AttachedPicStreamCandidate(
    val index: Int,
    val type: String,
    val codec: String,
    val isAttachedPic: Boolean,
)

internal fun findAttachedPictureStream(
    streams: List<AttachedPicStreamCandidate>,
): AttachedPicStreamCandidate? = streams.firstOrNull { candidate ->
    candidate.isAttachedPic && candidate.type.equals("video", ignoreCase = true)
}

internal fun detectEmbeddedArtworkExtension(bytes: ByteArray): String? {
    if (bytes.size >= 3 &&
        bytes[0] == 0xFF.toByte() &&
        bytes[1] == 0xD8.toByte() &&
        bytes[2] == 0xFF.toByte()
    ) {
        return "jpg"
    }
    if (bytes.size >= 8 &&
        bytes[0] == 0x89.toByte() &&
        bytes[1] == 0x50.toByte() &&
        bytes[2] == 0x4E.toByte() &&
        bytes[3] == 0x47.toByte() &&
        bytes[4] == 0x0D.toByte() &&
        bytes[5] == 0x0A.toByte() &&
        bytes[6] == 0x1A.toByte() &&
        bytes[7] == 0x0A.toByte()
    ) {
        return "png"
    }
    if (bytes.size >= 12 &&
        bytes[0] == 'R'.code.toByte() &&
        bytes[1] == 'I'.code.toByte() &&
        bytes[2] == 'F'.code.toByte() &&
        bytes[3] == 'F'.code.toByte() &&
        bytes[8] == 'W'.code.toByte() &&
        bytes[9] == 'E'.code.toByte() &&
        bytes[10] == 'B'.code.toByte() &&
        bytes[11] == 'P'.code.toByte()
    ) {
        return "webp"
    }
    return null
}

internal fun resolveInitialArtworkSelection(
    embeddedPath: String?,
    systemThumbnailPath: String?,
): Pair<String?, OriginalArtworkOrigin> = when {
    !embeddedPath.isNullOrBlank() -> embeddedPath to OriginalArtworkOrigin.EMBEDDED
    !systemThumbnailPath.isNullOrBlank() -> systemThumbnailPath to OriginalArtworkOrigin.SYSTEM
    else -> null to OriginalArtworkOrigin.NONE
}

interface VideoProbeGateway {
    suspend fun probeVideo(
        uriString: String,
        defaultFormat: OutputAudioFormat,
        defaultBitrate: Mp3Bitrate,
        defaultMode: ExtractionMode,
    ): VideoQueueItem?

    suspend fun extractFrameAt(uriString: String, timestampMs: Long): String?

    suspend fun extractFilmstrip(
        uriString: String,
        durationMs: Long,
        count: Int = 8,
    ): List<FilmstripFrame>

    suspend fun copyImageUriToCache(uriString: String): String?

    fun deleteTempCoverIfOwned(path: String?)
}

class AndroidVideoProbeGateway(
    private val context: Context,
) : VideoProbeGateway {

    private val thumbsDir: File
        get() = File(context.cacheDir, "video_thumbs").apply { if (!exists()) mkdirs() }

    private val framesDir: File
        get() = File(context.cacheDir, "video_frames").apply { if (!exists()) mkdirs() }

    private val galleryCoversDir: File
        get() = File(context.cacheDir, "video_gallery_covers").apply { if (!exists()) mkdirs() }

    private val filmstripDir: File
        get() = File(context.cacheDir, "video_filmstrip").apply { if (!exists()) mkdirs() }

    override suspend fun probeVideo(
        uriString: String,
        defaultFormat: OutputAudioFormat,
        defaultBitrate: Mp3Bitrate,
        defaultMode: ExtractionMode,
    ): VideoQueueItem? = withContext(Dispatchers.IO) {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return@withContext null
        val (displayName, sizeBytes) = queryDocumentInfo(uri) ?: return@withContext null
        val ext = displayName.substringAfterLast('.', "").lowercase(Locale.US)
        val baseName = sanitizeOutputFileBase(
            if ('.' in displayName) displayName.substringBeforeLast('.') else displayName,
            fallback = "audio",
        )

        var durationMs = 0L
        var width = 0
        var height = 0
        var audioMime = ""
        var audioCodec = ""
        var sampleRate = 0
        var channels = 0
        var audioBitrateKbps = 0
        var hasAudio = false
        var metaTitle = ""
        var metaArtist = ""
        var metaAlbum = ""
        var embeddedArtworkPath: String? = null
        var attachedPicCandidate: AttachedPicStreamCandidate? = null

        // 1. Native MediaExtractor for accurate track codecs / sample rate / channels / bitrate.
        runCatching {
            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(context, uri, null)
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("audio/") && !hasAudio) {
                        hasAudio = true
                        audioMime = mime
                        sampleRate = format.getIntOrZero(MediaFormat.KEY_SAMPLE_RATE)
                        channels = format.getIntOrZero(MediaFormat.KEY_CHANNEL_COUNT)
                        val bitrateBps = format.getIntOrZero(MediaFormat.KEY_BIT_RATE)
                        if (bitrateBps > 0) {
                            audioBitrateKbps = (bitrateBps / 1000.0).roundToInt()
                        }
                        val durUs = format.getLongOrZero(MediaFormat.KEY_DURATION)
                        if (durUs > 0L && durationMs <= 0L) {
                            durationMs = durUs / 1000L
                        }
                    } else if (mime.startsWith("video/") && (width == 0 || height == 0)) {
                        width = format.getIntOrZero(MediaFormat.KEY_WIDTH)
                        height = format.getIntOrZero(MediaFormat.KEY_HEIGHT)
                        val durUs = format.getLongOrZero(MediaFormat.KEY_DURATION)
                        if (durUs > 0L && durationMs <= 0L) {
                            durationMs = durUs / 1000L
                        }
                    }
                }
            } finally {
                extractor.release()
            }
        }

        // 2. Native MediaMetadataRetriever for metadata, rotation, and genuinely embedded artwork ONLY.
        //    Never grab a video frame here as if it were an original cover.
        runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                val durStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                val parsedDur = durStr?.toLongOrNull() ?: 0L
                if (parsedDur > 0L) durationMs = parsedDur

                val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 0
                val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 0
                val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.toIntOrNull() ?: 0
                if (w > 0 && h > 0) {
                    if (rotation == 90 || rotation == 270) {
                        width = h
                        height = w
                    } else {
                        width = w
                        height = h
                    }
                }

                if (!hasAudio) {
                    val hasAudioMeta = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO)
                    if (hasAudioMeta.equals("yes", ignoreCase = true) || hasAudioMeta == "1") {
                        hasAudio = true
                    }
                }

                metaTitle = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.trim().orEmpty()
                metaArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                    ?.trim().orEmpty()
                metaAlbum = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                    ?.trim().orEmpty()

                val embeddedBytes = retriever.embeddedPicture
                if (embeddedBytes != null && embeddedBytes.isNotEmpty()) {
                    embeddedArtworkPath = saveEmbeddedPictureBytes(embeddedBytes, thumbsDir, "embedded")
                }
            } finally {
                retriever.release()
            }
        }

        // 3. FFprobe for missing stream metadata/bitrate AND attached_pic embedded artwork streams.
        val needsProbe = durationMs <= 0L ||
            !hasAudio ||
            audioCodec.isBlank() ||
            audioBitrateKbps <= 0 ||
            (width == 0 && height == 0) ||
            embeddedArtworkPath == null

        if (needsProbe) {
            runCatching {
                val safParam = FFmpegKitConfig.getSafParameterForRead(context, uri)
                if (!safParam.isNullOrBlank()) {
                    val session = FFprobeKit.getMediaInformation(safParam)
                    val info = session.mediaInformation
                    if (info != null) {
                        val probeDurSec = info.duration?.toDoubleOrNull() ?: 0.0
                        if (probeDurSec > 0.0 && durationMs <= 0L) {
                            durationMs = (probeDurSec * 1000.0).roundToInt().toLong()
                        }
                        val tags = info.tags
                        if (tags != null) {
                            if (metaTitle.isBlank()) metaTitle = tags.optString("title", "").trim()
                            if (metaArtist.isBlank()) metaArtist = tags.optString("artist", "").trim()
                            if (metaAlbum.isBlank()) metaAlbum = tags.optString("album", "").trim()
                        }
                        val streams = info.streams.orEmpty()
                        val picCandidates = mutableListOf<AttachedPicStreamCandidate>()
                        for (stream in streams) {
                            val type = stream.type.orEmpty()
                            val props = stream.allProperties
                            val disposition = props?.optJSONObject("disposition")
                            val isAttachedPic = disposition?.optInt("attached_pic", 0) == 1
                            if (isAttachedPic && type.equals("video", ignoreCase = true)) {
                                picCandidates.add(
                                    AttachedPicStreamCandidate(
                                        index = stream.index?.toInt() ?: props.optInt("index", -1),
                                        type = type,
                                        codec = stream.codec.orEmpty(),
                                        isAttachedPic = true,
                                    ),
                                )
                            } else if (type == "audio" && (audioCodec.isBlank() || !hasAudio || audioBitrateKbps <= 0)) {
                                hasAudio = true
                                if (audioCodec.isBlank()) audioCodec = stream.codec.orEmpty()
                                val sr = stream.sampleRate?.toIntOrNull() ?: 0
                                if (sr > 0 && sampleRate <= 0) sampleRate = sr
                                val ch = props?.optInt("channels", 0) ?: 0
                                if (ch > 0 && channels <= 0) channels = ch
                                val brStr = stream.bitrate?.takeIf { it.isNotBlank() }
                                    ?: props?.optString("bit_rate", "")
                                val brBps = brStr?.toLongOrNull() ?: 0L
                                if (brBps > 0L && audioBitrateKbps <= 0) {
                                    audioBitrateKbps = (brBps / 1000.0).roundToInt()
                                }
                            } else if (type == "video" && !isAttachedPic && (width == 0 || height == 0)) {
                                val sw = stream.width?.toInt() ?: 0
                                val sh = stream.height?.toInt() ?: 0
                                if (sw > 0 && sh > 0) {
                                    width = sw
                                    height = sh
                                }
                            }
                        }
                        attachedPicCandidate = findAttachedPictureStream(picCandidates)
                    }
                }
            }
        }

        // Priority 1b: If FFprobe detected an attached_pic stream that MediaMetadataRetriever missed,
        // extract that exact stream directly without touching regular video frames.
        if (embeddedArtworkPath == null && attachedPicCandidate != null && attachedPicCandidate!!.index >= 0) {
            embeddedArtworkPath = extractAttachedPictureViaFfmpeg(uri, attachedPicCandidate!!, thumbsDir)
        }

        // Priority 2: Source / system-provided thumbnail ONLY (never decode a random video frame).
        val systemThumbPath = if (embeddedArtworkPath == null) {
            loadSystemProvidedThumbnail(uri, thumbsDir)
        } else {
            null
        }

        // Priority 3: None — let the user explicitly pick a frame or gallery image.
        val (originalThumbPath, artworkOrigin) = resolveInitialArtworkSelection(
            embeddedPath = embeddedArtworkPath,
            systemThumbnailPath = systemThumbPath,
        )

        val initialCoverSource = if (originalThumbPath != null) {
            VideoCoverSource.OriginalThumbnail
        } else {
            VideoCoverSource.None
        }

        VideoQueueItem(
            id = UUID.randomUUID().toString(),
            sourceUriString = uriString,
            sourceDisplayName = displayName,
            containerExt = ext,
            sizeBytes = sizeBytes,
            durationMs = durationMs,
            width = width,
            height = height,
            audioCodec = audioCodec,
            audioMimeType = audioMime,
            audioSampleRateHz = sampleRate,
            audioChannels = channels,
            hasAudioTrack = hasAudio,
            originalThumbnailPath = originalThumbPath,
            outputFileName = baseName,
            metadata = TrackMetadata(
                title = metaTitle.ifBlank { baseName },
                artist = metaArtist,
                album = metaAlbum,
            ),
            outputFormat = defaultFormat,
            mp3Bitrate = defaultBitrate,
            extractionMode = defaultMode,
            trimStartMs = 0L,
            trimEndMs = durationMs,
            coverConfig = VideoCoverConfig(
                source = initialCoverSource,
                rawCoverFilePath = originalThumbPath,
                originalCoverSizeBytes = originalThumbPath?.let { p ->
                    runCatching { File(p).takeIf { it.exists() }?.length() ?: 0L }.getOrDefault(0L)
                } ?: 0L,
                coverRevision = System.nanoTime(),
            ),
            originalArtworkOrigin = artworkOrigin,
            audioBitrateKbps = audioBitrateKbps,
        )
    }

    override suspend fun extractFrameAt(uriString: String, timestampMs: Long): String? =
        withContext(Dispatchers.IO) {
            val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return@withContext null
            val safeMs = timestampMs.coerceAtLeast(0L)
            val safeUs = safeMs * 1000L

            val nativePath = runCatching {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, uri)
                    val bitmap = retriever.getFrameAtTime(safeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                        ?: retriever.getFrameAtTime(safeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    bitmap?.let {
                        val saved = saveBitmapToJpeg(it, framesDir, "frame", MAX_THUMB_DIMENSION)
                        it.recycle()
                        saved
                    }
                } finally {
                    retriever.release()
                }
            }.getOrNull()

            nativePath ?: extractFrameViaFfmpeg(uri, safeMs, framesDir, "frame")
        }

    override suspend fun extractFilmstrip(
        uriString: String,
        durationMs: Long,
        count: Int,
    ): List<FilmstripFrame> = withContext(Dispatchers.IO) {
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return@withContext emptyList()
        val safeCount = count.coerceIn(1, 12)
        val safeDuration = durationMs.coerceAtLeast(0L)
        val timestamps = List(safeCount) { index ->
            if (safeDuration <= 0L || safeCount == 1) {
                0L
            } else {
                val fraction = (index + 0.5) / safeCount.toDouble()
                (safeDuration * fraction).toLong().coerceIn(0L, safeDuration)
            }
        }

        val results = mutableListOf<FilmstripFrame>()
        runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                for (tsMs in timestamps) {
                    val tsUs = tsMs * 1000L
                    val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        retriever.getScaledFrameAtTime(
                            tsUs,
                            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                            FILMSTRIP_THUMB_PX,
                            FILMSTRIP_THUMB_PX,
                        )
                    } else {
                        retriever.getFrameAtTime(tsUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }
                    if (bmp != null) {
                        val saved = saveBitmapToJpeg(bmp, filmstripDir, "strip", FILMSTRIP_THUMB_PX, quality = 76)
                        bmp.recycle()
                        if (saved != null) {
                            results.add(FilmstripFrame(timestampMs = tsMs, filePath = saved))
                        }
                    }
                }
            } finally {
                retriever.release()
            }
        }
        results
    }

    override suspend fun copyImageUriToCache(uriString: String): String? =
        withContext(Dispatchers.IO) {
            val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return@withContext null
            val loaded = runCatching {
                CoverImageProcessor.loadSourceImage(context.contentResolver, uri)
            }.getOrNull() ?: return@withContext null
            val saved = saveBitmapPreservingQuality(
                bitmap = loaded.previewBitmap,
                dir = galleryCoversDir,
                prefix = "gallery",
                maxDimension = MAX_GALLERY_DIMENSION,
            )
            loaded.previewBitmap.recycle()
            saved
        }

    override fun deleteTempCoverIfOwned(path: String?) {
        if (path.isNullOrBlank()) return
        runCatching {
            val file = File(path).canonicalFile
            val cacheRoot = context.cacheDir.canonicalFile
            if (file.path.startsWith(cacheRoot.path + File.separator) && file.exists() && file.isFile) {
                file.delete()
            }
        }
    }

    private fun extractFrameViaFfmpeg(
        uri: Uri,
        timestampMs: Long,
        targetDir: File,
        prefix: String,
    ): String? {
        return runCatching {
            val safParam = FFmpegKitConfig.getSafParameterForRead(context, uri)
            if (safParam.isNullOrBlank()) return null
            val outFile = File(targetDir, "${prefix}_${UUID.randomUUID()}.jpg")
            val seconds = String.format(Locale.US, "%.3f", timestampMs / 1000.0)
            val args = arrayOf(
                "-y",
                "-ss", seconds,
                "-i", safParam,
                "-frames:v", "1",
                "-q:v", "3",
                "-f", "image2",
                outFile.absolutePath,
            )
            val session = FFmpegKit.executeWithArguments(args)
            if (ReturnCode.isSuccess(session.returnCode) && outFile.exists() && outFile.length() > 0L) {
                // Verify it's a decodable image and clamp dimensions if oversized.
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(outFile.absolutePath, bounds)
                if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    if (max(bounds.outWidth, bounds.outHeight) > MAX_THUMB_DIMENSION) {
                        val decoded = BitmapFactory.decodeFile(outFile.absolutePath)
                        if (decoded != null) {
                            val resized = saveBitmapToJpeg(decoded, targetDir, prefix, MAX_THUMB_DIMENSION)
                            decoded.recycle()
                            outFile.delete()
                            return resized
                        }
                    }
                    outFile.absolutePath
                } else {
                    outFile.delete()
                    null
                }
            } else {
                outFile.delete()
                null
            }
        }.getOrNull()
    }

    private fun saveEmbeddedPictureBytes(
        bytes: ByteArray,
        dir: File,
        prefix: String,
    ): String? {
        if (bytes.isEmpty()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

            val detectedExt = detectEmbeddedArtworkExtension(bytes)
            if (detectedExt != null) {
                val outFile = File(dir, "${prefix}_${UUID.randomUUID()}.$detectedExt")
                outFile.writeBytes(bytes)
                if (outFile.exists() && outFile.length() > 0L) outFile.absolutePath else {
                    outFile.delete()
                    null
                }
            } else {
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
                val outFile = File(dir, "${prefix}_${UUID.randomUUID()}.png")
                FileOutputStream(outFile).use { out ->
                    decoded.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                decoded.recycle()
                if (outFile.exists() && outFile.length() > 0L) outFile.absolutePath else {
                    outFile.delete()
                    null
                }
            }
        }.getOrNull()
    }

    private fun extractAttachedPictureViaFfmpeg(
        uri: Uri,
        candidate: AttachedPicStreamCandidate,
        targetDir: File,
    ): String? {
        return runCatching {
            val safParam = FFmpegKitConfig.getSafParameterForRead(context, uri)
            if (safParam.isNullOrBlank()) return null
            val codecLower = candidate.codec.lowercase(Locale.US)
            val canStreamCopy = codecLower in setOf("mjpeg", "jpg", "jpeg", "png", "webp")
            val ext = when (codecLower) {
                "png" -> "png"
                "webp" -> "webp"
                else -> "jpg"
            }
            val outFile = File(targetDir, "embedded_${UUID.randomUUID()}.$ext")
            val args = if (canStreamCopy) {
                arrayOf(
                    "-y", "-hide_banner", "-loglevel", "warning", "-nostdin",
                    "-i", safParam,
                    "-map", "0:${candidate.index}",
                    "-frames:v", "1",
                    "-c:v", "copy",
                    outFile.absolutePath,
                )
            } else {
                arrayOf(
                    "-y", "-hide_banner", "-loglevel", "warning", "-nostdin",
                    "-i", safParam,
                    "-map", "0:${candidate.index}",
                    "-frames:v", "1",
                    "-f", "image2",
                    outFile.absolutePath,
                )
            }
            val session = FFmpegKit.executeWithArguments(args)
            if (ReturnCode.isSuccess(session.returnCode) && outFile.exists() && outFile.length() > 0L) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(outFile.absolutePath, bounds)
                if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                    outFile.absolutePath
                } else {
                    outFile.delete()
                    null
                }
            } else {
                outFile.delete()
                null
            }
        }.getOrNull()
    }

    private fun loadSystemProvidedThumbnail(uri: Uri, targetDir: File): String? {
        val resolver = context.contentResolver
        val bitmap: Bitmap? = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolver.loadThumbnail(uri, Size(MAX_SYSTEM_THUMB_DIMENSION, MAX_SYSTEM_THUMB_DIMENSION), null)
            } else if (DocumentsContract.isDocumentUri(context, uri)) {
                val flags = resolver.query(
                    uri,
                    arrayOf(DocumentsContract.Document.COLUMN_FLAGS),
                    null,
                    null,
                    null,
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
                        if (idx >= 0 && !cursor.isNull(idx)) cursor.getInt(idx) else 0
                    } else {
                        0
                    }
                } ?: 0
                if ((flags and DocumentsContract.Document.FLAG_SUPPORTS_THUMBNAIL) != 0) {
                    DocumentsContract.getDocumentThumbnail(
                        resolver,
                        uri,
                        Point(MAX_SYSTEM_THUMB_DIMENSION, MAX_SYSTEM_THUMB_DIMENSION),
                        null,
                    )
                } else {
                    null
                }
            } else {
                null
            }
        }.getOrNull()

        return bitmap?.let {
            val saved = saveBitmapPreservingQuality(
                bitmap = it,
                dir = targetDir,
                prefix = "sys_thumb",
                maxDimension = MAX_SYSTEM_THUMB_DIMENSION,
            )
            it.recycle()
            saved
        }
    }

    private fun saveBitmapPreservingQuality(
        bitmap: Bitmap,
        dir: File,
        prefix: String,
        maxDimension: Int,
    ): String? {
        if (bitmap.hasAlpha()) {
            return runCatching {
                val longest = max(bitmap.width, bitmap.height)
                val toSave = if (longest > maxDimension) {
                    val ratio = maxDimension.toFloat() / longest
                    val w = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
                    val h = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
                    Bitmap.createScaledBitmap(bitmap, w, h, true)
                } else {
                    bitmap
                }
                val file = File(dir, "${prefix}_${UUID.randomUUID()}.png")
                FileOutputStream(file).use { out ->
                    toSave.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                if (toSave !== bitmap) toSave.recycle()
                if (file.exists() && file.length() > 0L) file.absolutePath else {
                    file.delete()
                    null
                }
            }.getOrNull()
        }
        return saveBitmapToJpeg(bitmap, dir, prefix, maxDimension, quality = 95)
    }

    private fun saveBitmapToJpeg(
        bitmap: Bitmap,
        dir: File,
        prefix: String,
        maxDimension: Int,
        quality: Int = 95,
    ): String? {
        return runCatching {
            val longest = max(bitmap.width, bitmap.height)
            val toSave = if (longest > maxDimension) {
                val ratio = maxDimension.toFloat() / longest
                val w = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
                val h = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(bitmap, w, h, true)
            } else {
                bitmap
            }
            val file = File(dir, "${prefix}_${UUID.randomUUID()}.jpg")
            FileOutputStream(file).use { out ->
                toSave.compress(Bitmap.CompressFormat.JPEG, quality, out)
            }
            if (toSave !== bitmap) toSave.recycle()
            if (file.exists() && file.length() > 0L) file.absolutePath else {
                file.delete()
                null
            }
        }.getOrNull()
    }

    private fun queryDocumentInfo(uri: Uri): Pair<String, Long>? {
        val resolver = context.contentResolver
        return runCatching {
            var name: String? = null
            var size = 0L
            resolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        name = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        size = cursor.getLong(sizeIdx).coerceAtLeast(0L)
                    }
                }
            }
            if (size <= 0L) {
                resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                    if (afd.length > 0L) size = afd.length
                }
            }
            val resolvedName = name?.takeIf { it.isNotBlank() }
                ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                ?: "video.mp4"
            resolvedName to size
        }.getOrNull()
    }

    private fun MediaFormat.getIntOrZero(key: String): Int =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrDefault(0) else 0

    private fun MediaFormat.getLongOrZero(key: String): Long =
        if (containsKey(key)) runCatching { getLong(key) }.getOrDefault(0L) else 0L

    private companion object {
        const val MAX_THUMB_DIMENSION = 2048
        const val MAX_SYSTEM_THUMB_DIMENSION = 1280
        const val MAX_GALLERY_DIMENSION = 2048
        const val FILMSTRIP_THUMB_PX = 180
    }
}
