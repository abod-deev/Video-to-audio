package com.example.data.audio

import com.example.domain.model.AudioFormat
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

object AudioFormatDetector {

    fun detect(
        headerBytes: ByteArray,
        displayName: String?,
        mimeType: String?,
    ): Pair<AudioFormat, String> {
        val ext = extractExtension(displayName)
        val byMagic = detectFromMagic(headerBytes, ext)
        if (byMagic != null) {
            return byMagic to (ext.ifBlank { byMagic.extension })
        }

        val byExt = when (ext.lowercase()) {
            "mp3" -> AudioFormat.MP3
            "m4a", "mp4", "m4b", "m4p", "alac" -> AudioFormat.M4A
            "flac", "fla" -> AudioFormat.FLAC
            "ogg", "oga", "opus" -> AudioFormat.OGG
            else -> null
        }
        if (byExt != null) {
            return byExt to ext.lowercase()
        }

        val byMime = when (mimeType?.lowercase()?.substringBefore(';')?.trim()) {
            "audio/mpeg", "audio/mp3", "audio/x-mpeg" -> AudioFormat.MP3
            "audio/mp4", "audio/x-m4a", "audio/m4a", "audio/mp4a-latm" -> AudioFormat.M4A
            "audio/flac", "audio/x-flac" -> AudioFormat.FLAC
            "audio/ogg", "application/ogg", "audio/opus", "audio/vorbis" -> AudioFormat.OGG
            else -> null
        }
        if (byMime != null) {
            return byMime to (ext.ifBlank { byMime.extension })
        }

        val fallbackLabel = ext.uppercase().ifBlank {
            mimeType?.substringAfter('/')?.uppercase().orEmpty().ifBlank { "UNKNOWN" }
        }
        return AudioFormat.UNSUPPORTED to fallbackLabel
    }

    fun readHeader(file: File, maxBytes: Int = 64): ByteArray =
        FileInputStream(file).use { readHeader(it, maxBytes) }

    fun readHeader(stream: InputStream, maxBytes: Int = 64): ByteArray {
        val buffer = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(buffer, total, maxBytes - total)
            if (read <= 0) break
            total += read
        }
        return if (total == maxBytes) buffer else buffer.copyOf(total)
    }

    fun extractExtension(displayName: String?): String {
        val clean = displayName?.trim().orEmpty()
        val dot = clean.lastIndexOf('.')
        if (dot <= 0 || dot == clean.lastIndex) return ""
        return clean.substring(dot + 1).lowercase()
    }

    fun workingExtensionFor(format: AudioFormat, rawExtension: String, headerBytes: ByteArray): String {
        if (format == AudioFormat.OGG && isOpusHeader(headerBytes)) {
            return "opus"
        }
        return when (format) {
            AudioFormat.MP3 -> "mp3"
            AudioFormat.M4A -> "m4a"
            AudioFormat.FLAC -> "flac"
            AudioFormat.OGG -> if (rawExtension.equals("opus", ignoreCase = true)) "opus" else "ogg"
            AudioFormat.UNSUPPORTED -> rawExtension.lowercase().ifBlank { "bin" }
        }
    }

    fun suggestCopyFileName(originalDisplayName: String, format: AudioFormat): String {
        val base = originalDisplayName
            .substringBeforeLast('.')
            .ifBlank { "audio" }
        val ext = extractExtension(originalDisplayName).ifBlank { format.extension }
        val safeExt = if (ext in setOf("mp3", "m4a", "mp4", "m4b", "flac", "ogg", "oga", "opus")) {
            ext
        } else {
            format.extension
        }
        return "${base}_cover.$safeExt"
    }

    private fun detectFromMagic(header: ByteArray, ext: String): AudioFormat? {
        if (header.size >= 4 &&
            header[0] == 0x66.toByte() &&
            header[1] == 0x4C.toByte() &&
            header[2] == 0x61.toByte() &&
            header[3] == 0x43.toByte()
        ) {
            return AudioFormat.FLAC
        }

        if (header.size >= 4 &&
            header[0] == 0x4F.toByte() &&
            header[1] == 0x67.toByte() &&
            header[2] == 0x67.toByte() &&
            header[3] == 0x53.toByte()
        ) {
            return AudioFormat.OGG
        }

        if (header.size >= 12 &&
            header[4] == 'f'.code.toByte() &&
            header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() &&
            header[7] == 'p'.code.toByte()
        ) {
            val brand = String(header, 8, 4, Charsets.US_ASCII)
            if (brand.startsWith("M4A") ||
                brand.startsWith("M4B") ||
                brand.startsWith("M4P") ||
                brand.startsWith("mp4") ||
                brand.startsWith("isom") ||
                brand.startsWith("iso2") ||
                brand.startsWith("dash") ||
                brand == "qt  "
            ) {
                return if (ext in setOf("3gp", "mov", "m4v")) null else AudioFormat.M4A
            }
        }

        if (header.size >= 10 &&
            header[0] == 'I'.code.toByte() &&
            header[1] == 'D'.code.toByte() &&
            header[2] == '3'.code.toByte() &&
            (header[3].toInt() and 0xFF) in 2..4
        ) {
            return if (ext in setOf("aac", "aiff", "aif", "wav")) null else AudioFormat.MP3
        }

        if (header.size >= 2 && isMpegFrameSync(header[0], header[1])) {
            return if (ext == "aac") null else AudioFormat.MP3
        }

        return null
    }

    private fun isMpegFrameSync(b0: Byte, b1: Byte): Boolean {
        val v0 = b0.toInt() and 0xFF
        val v1 = b1.toInt() and 0xFF
        if (v0 != 0xFF || (v1 and 0xE0) != 0xE0) return false
        val layer = (v1 shr 1) and 0x03
        // layer == 0 is reserved (and used by raw ADTS AAC)
        return layer != 0
    }

    private fun isOpusHeader(header: ByteArray): Boolean {
        if (header.size < 36) return false
        if (header[0] != 'O'.code.toByte() || header[1] != 'g'.code.toByte()) return false
        val segCount = header[26].toInt() and 0xFF
        val payloadOffset = 27 + segCount
        if (payloadOffset + 8 > header.size) return false
        return String(header, payloadOffset, 8, Charsets.US_ASCII) == "OpusHead"
    }
}
