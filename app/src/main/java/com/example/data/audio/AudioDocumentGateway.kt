package com.example.data.audio

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import com.example.R
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

data class DocumentMeta(
    val displayName: String,
    val mimeType: String?,
    val sizeBytes: Long,
    val supportsWrite: Boolean,
)

data class SystemMediaProbe(
    val durationMs: Long,
    val bitrateKbps: Int,
    val title: String,
    val artist: String,
    val album: String,
    val embeddedPictureBytes: ByteArray?,
)

interface AudioDocumentGateway {
    val workRootDir: File
    fun queryDocumentMeta(uriString: String): DocumentMeta?
    fun tryPersistPermissions(uriString: String)
    fun copyFromUri(uriString: String, targetFile: File): Long
    fun copyToUri(sourceFile: File, uriString: String): Long
    fun probeWithSystemRetriever(file: File): SystemMediaProbe?
    fun string(resId: Int, vararg args: Any): String
}

class AndroidAudioDocumentGateway(
    private val context: Context,
) : AudioDocumentGateway {

    private val resolver: ContentResolver = context.contentResolver

    override val workRootDir: File = File(context.cacheDir, "audio_work")

    override fun queryDocumentMeta(uriString: String): DocumentMeta? {
        return runCatching {
            val uri = Uri.parse(uriString)
            var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "audio"
            var sizeBytes = -1L
            var supportsWrite = false

            resolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx)
                    }
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                    val flagsIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_FLAGS)
                    if (flagsIdx >= 0 && !cursor.isNull(flagsIdx)) {
                        val flags = cursor.getInt(flagsIdx)
                        supportsWrite = (flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE) != 0
                    }
                }
            }

            if (sizeBytes < 0L) {
                runCatching {
                    resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                        if (afd.length >= 0) sizeBytes = afd.length
                    }
                }
            }

            val mimeType = resolver.getType(uri)
            DocumentMeta(
                displayName = displayName,
                mimeType = mimeType,
                sizeBytes = sizeBytes.coerceAtLeast(0L),
                supportsWrite = supportsWrite,
            )
        }.getOrNull()
    }

    override fun tryPersistPermissions(uriString: String) {
        val uri = Uri.parse(uriString)
        val bothFlags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val persistedBoth = runCatching {
            resolver.takePersistableUriPermission(uri, bothFlags)
        }.isSuccess
        if (!persistedBoth) {
            runCatching {
                resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }

    override fun copyFromUri(uriString: String, targetFile: File): Long {
        val uri = Uri.parse(uriString)
        targetFile.parentFile?.mkdirs()
        val input = resolver.openInputStream(uri)
            ?: throw IllegalStateException(context.getString(R.string.error_open_audio_failed))
        input.use { src ->
            FileOutputStream(targetFile).use { dst ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = src.read(buf)
                    if (read <= 0) break
                    dst.write(buf, 0, read)
                    total += read
                }
                dst.flush()
                return total
            }
        }
    }

    override fun copyToUri(sourceFile: File, uriString: String): Long {
        val uri = Uri.parse(uriString)
        val pfd = runCatching { resolver.openFileDescriptor(uri, "rwt") }.getOrNull()
            ?: runCatching { resolver.openFileDescriptor(uri, "wt") }.getOrNull()
            ?: runCatching { resolver.openFileDescriptor(uri, "w") }.getOrNull()

        if (pfd != null) {
            pfd.use { descriptor ->
                FileOutputStream(descriptor.fileDescriptor).use { out ->
                    runCatching { out.channel.truncate(0L) }
                    FileInputStream(sourceFile).use { src ->
                        val buf = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val read = src.read(buf)
                            if (read <= 0) break
                            out.write(buf, 0, read)
                            total += read
                        }
                        out.flush()
                        runCatching { descriptor.fileDescriptor.sync() }
                        return total
                    }
                }
            }
        }

        val stream = runCatching { resolver.openOutputStream(uri, "wt") }.getOrNull()
            ?: runCatching { resolver.openOutputStream(uri, "rwt") }.getOrNull()
            ?: runCatching { resolver.openOutputStream(uri, "w") }.getOrNull()
            ?: throw IllegalStateException(context.getString(R.string.error_destination_open_failed))

        stream.use { out ->
            FileInputStream(sourceFile).use { src ->
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    val read = src.read(buf)
                    if (read <= 0) break
                    out.write(buf, 0, read)
                    total += read
                }
                out.flush()
                return total
            }
        }
    }

    override fun probeWithSystemRetriever(file: File): SystemMediaProbe? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.absolutePath)
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val bitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty().trim()
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty().trim()
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty().trim()
            val embedded = retriever.embeddedPicture
            SystemMediaProbe(
                durationMs = durationMs,
                bitrateKbps = (bitrateBps / 1000L).toInt(),
                title = title,
                artist = artist,
                album = album,
                embeddedPictureBytes = embedded,
            )
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    override fun string(resId: Int, vararg args: Any): String =
        if (args.isEmpty()) context.getString(resId) else context.getString(resId, *args)
}
