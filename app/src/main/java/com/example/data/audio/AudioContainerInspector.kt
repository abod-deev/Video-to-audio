package com.example.data.audio

import com.example.domain.model.AudioFormat
import com.example.domain.model.EmbeddedPicture
import com.example.domain.model.TrackMetadata
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.charset.Charset
import java.security.MessageDigest
import kotlin.math.min

data class ContainerInspectionResult(
    val format: AudioFormat,
    val pictures: List<EmbeddedPicture>,
    val metadata: TrackMetadata,
    val audioPayloadSha256: String,
    val audioPayloadBytes: Long,
    val durationMs: Long,
    val sampleRateHz: Int,
    val structuralError: ContainerStructuralError? = null,
)

enum class ContainerStructuralError {
    MP4_INVALID_CHUNK_OFFSETS,
    OGG_INVALID_CRC,
    UNSUPPORTED_CONTAINER,
}

/**
 * Pure-Kotlin independent container parser and integrity verifier.
 * Reads raw MP3 (ID3v2.2/2.3/2.4), M4A (ISO BMFF), FLAC, and OGG (Vorbis/Opus) bytes
 * without relying on the tagging library used to write them.
 */
object AudioContainerInspector {

    private const val IO_BUFFER_SIZE = 64 * 1024
    private const val MAX_OGG_CRC_CHECK_BYTES = 24L * 1024L * 1024L

    fun inspect(file: File, format: AudioFormat): ContainerInspectionResult {
        return when (format) {
            AudioFormat.MP3 -> inspectMp3(file)
            AudioFormat.M4A -> inspectM4a(file)
            AudioFormat.FLAC -> inspectFlac(file)
            AudioFormat.OGG -> inspectOgg(file)
            AudioFormat.UNSUPPORTED -> ContainerInspectionResult(
                format = AudioFormat.UNSUPPORTED,
                pictures = emptyList(),
                metadata = TrackMetadata("", "", ""),
                audioPayloadSha256 = sha256OfRange(file, 0L, file.length()),
                audioPayloadBytes = file.length(),
                durationMs = 0L,
                sampleRateHz = 0,
                structuralError = ContainerStructuralError.UNSUPPORTED_CONTAINER,
            )
        }
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.toHexString()
    }

    fun detectImageMimeAndDimensions(bytes: ByteArray): Triple<String, Int, Int> {
        if (bytes.size >= 24 &&
            bytes[0] == 0x89.toByte() &&
            bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'N'.code.toByte() &&
            bytes[3] == 'G'.code.toByte()
        ) {
            val width = readU32BE(bytes, 16).toInt()
            val height = readU32BE(bytes, 20).toInt()
            return Triple("image/png", width, height)
        }
        if (bytes.size >= 4 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()) {
            var offset = 2
            while (offset + 4 <= bytes.size) {
                if (bytes[offset] != 0xFF.toByte()) {
                    offset++
                    continue
                }
                while (offset < bytes.size && bytes[offset] == 0xFF.toByte()) offset++
                if (offset >= bytes.size) break
                val marker = bytes[offset].toInt() and 0xFF
                offset++
                if (marker == 0xD9 || marker == 0xDA) break
                if (offset + 2 > bytes.size) break
                val segmentLen = readU16BE(bytes, offset)
                if (segmentLen < 2 || offset + segmentLen > bytes.size) break
                if (marker in 0xC0..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                    if (segmentLen >= 7) {
                        val height = readU16BE(bytes, offset + 3)
                        val width = readU16BE(bytes, offset + 5)
                        return Triple("image/jpeg", width, height)
                    }
                }
                offset += segmentLen
            }
            return Triple("image/jpeg", 0, 0)
        }
        if (bytes.size >= 12 &&
            String(bytes, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(bytes, 8, 4, Charsets.US_ASCII) == "WEBP"
        ) {
            return Triple("image/webp", 0, 0)
        }
        return Triple("application/octet-stream", 0, 0)
    }

    // -------------------------------------------------------------------------
    // MP3 (ID3v2.2 / ID3v2.3 / ID3v2.4 + trailing ID3v1/APEv2 exclusion)
    // -------------------------------------------------------------------------

    private fun inspectMp3(file: File): ContainerInspectionResult {
        val fileLen = file.length()
        val pictures = mutableListOf<EmbeddedPicture>()
        var title = ""
        var artist = ""
        var album = ""
        var audioStart = 0L

        RandomAccessFile(file, "r").use { raf ->
            while (audioStart + 10 <= fileLen) {
                raf.seek(audioStart)
                val header = ByteArray(10)
                if (raf.read(header) < 10) break
                if (header[0] != 'I'.code.toByte() ||
                    header[1] != 'D'.code.toByte() ||
                    header[2] != '3'.code.toByte()
                ) {
                    break
                }
                val major = header[3].toInt() and 0xFF
                if (major !in 2..4) break
                val flags = header[5].toInt() and 0xFF
                val bodySize = readSynchsafe32(header, 6)
                val hasFooter = (major == 4) && (flags and 0x10 != 0)
                val safeBodySize = min(bodySize.toLong(), fileLen - audioStart - 10).toInt().coerceAtLeast(0)
                val body = ByteArray(safeBodySize)
                raf.readFully(body)

                parseId3v2Body(
                    major = major,
                    flags = flags,
                    rawBody = body,
                    onPicture = { pictures.add(it) },
                    onTitle = { if (title.isEmpty()) title = it },
                    onArtist = { if (artist.isEmpty()) artist = it },
                    onAlbum = { if (album.isEmpty()) album = it },
                )

                audioStart += 10L + bodySize + if (hasFooter) 10L else 0L
            }

            // Skip optional zero padding bytes before the first MPEG frame sync (up to 4 KB).
            val probeLimit = min(fileLen - audioStart, 4096L).toInt().coerceAtLeast(0)
            if (probeLimit > 0) {
                raf.seek(audioStart)
                val probe = ByteArray(probeLimit)
                raf.readFully(probe)
                var skip = 0
                while (skip < probe.size && probe[skip] == 0.toByte()) skip++
                audioStart += skip
            }

            var audioEnd = fileLen
            // Exclude trailing ID3v1 (128 bytes) if present.
            if (audioEnd - audioStart >= 128L) {
                raf.seek(audioEnd - 128L)
                val tag = ByteArray(3)
                raf.readFully(tag)
                if (tag[0] == 'T'.code.toByte() && tag[1] == 'A'.code.toByte() && tag[2] == 'G'.code.toByte()) {
                    audioEnd -= 128L
                }
            }
            // Exclude trailing APEv2 footer/tag if present.
            if (audioEnd - audioStart >= 32L) {
                raf.seek(audioEnd - 32L)
                val ape = ByteArray(32)
                raf.readFully(ape)
                if (String(ape, 0, 8, Charsets.US_ASCII) == "APETAGEX") {
                    val apeSize = readU32LE(ape, 12)
                    val apeFlags = readU32LE(ape, 20)
                    val hasHeader = (apeFlags and (1L shl 31)) != 0L
                    val totalApe = apeSize + if (hasHeader) 32L else 0L
                    if (totalApe in 32L..(audioEnd - audioStart)) {
                        audioEnd -= totalApe
                    }
                }
            }

            val payloadLen = (audioEnd - audioStart).coerceAtLeast(0L)
            return ContainerInspectionResult(
                format = AudioFormat.MP3,
                pictures = pictures,
                metadata = TrackMetadata(title, artist, album),
                audioPayloadSha256 = sha256OfRange(file, audioStart, payloadLen),
                audioPayloadBytes = payloadLen,
                durationMs = 0L,
                sampleRateHz = 0,
            )
        }
    }

    private fun parseId3v2Body(
        major: Int,
        flags: Int,
        rawBody: ByteArray,
        onPicture: (EmbeddedPicture) -> Unit,
        onTitle: (String) -> Unit,
        onArtist: (String) -> Unit,
        onAlbum: (String) -> Unit,
    ) {
        val tagUnsync = (flags and 0x80) != 0
        val body = if (tagUnsync && major <= 3) removeUnsync(rawBody) else rawBody
        var pos = 0

        if ((flags and 0x40) != 0 && major >= 3 && body.size >= 4) {
            pos += if (major == 3) {
                4 + readU32BE(body, 0).toInt().coerceAtLeast(0)
            } else {
                readSynchsafe32(body, 0).coerceAtLeast(4)
            }
        }

        val headerSize = if (major == 2) 6 else 10
        while (pos + headerSize <= body.size) {
            if (body[pos] == 0.toByte()) break
            val frameId = String(body, pos, if (major == 2) 3 else 4, Charsets.ISO_8859_1)
            if (!frameId.all { it in 'A'..'Z' || it in '0'..'9' }) break

            val frameSize = when (major) {
                2 -> readU24BE(body, pos + 3)
                3 -> readU32BE(body, pos + 4).toInt()
                else -> readSynchsafe32(body, pos + 4)
            }
            val frameFlagsLow = if (major >= 3) body[pos + 9].toInt() and 0xFF else 0
            pos += headerSize
            if (frameSize <= 0 || pos + frameSize > body.size) break

            var payload = body.copyOfRange(pos, pos + frameSize)
            pos += frameSize

            if (major == 4) {
                val frameUnsync = tagUnsync || (frameFlagsLow and 0x02 != 0)
                val hasDataLengthIndicator = (frameFlagsLow and 0x01 != 0)
                if (frameUnsync) payload = removeUnsync(payload)
                if (hasDataLengthIndicator && payload.size >= 4) {
                    payload = payload.copyOfRange(4, payload.size)
                }
            }

            when (frameId) {
                "APIC" -> parseApicFrame(payload)?.let(onPicture)
                "PIC" -> parsePicV22Frame(payload)?.let(onPicture)
                "TIT2", "TT2" -> onTitle(parseId3TextFrame(payload))
                "TPE1", "TP1" -> onArtist(parseId3TextFrame(payload))
                "TALB", "TAL" -> onAlbum(parseId3TextFrame(payload))
            }
        }
    }

    private fun parseApicFrame(payload: ByteArray): EmbeddedPicture? {
        if (payload.size < 4) return null
        val encoding = payload[0].toInt() and 0xFF
        val mimeEnd = indexOfByte(payload, 0, 1)
        if (mimeEnd < 0) return null
        val rawMime = String(payload, 1, mimeEnd - 1, Charsets.ISO_8859_1).trim()
        val picTypeIndex = mimeEnd + 1
        if (picTypeIndex >= payload.size) return null
        val picTypeCode = payload[picTypeIndex].toInt() and 0xFF
        val descStart = picTypeIndex + 1
        val (desc, dataStart) = readId3String(payload, descStart, encoding)
        if (dataStart > payload.size) return null
        val data = payload.copyOfRange(dataStart, payload.size)
        if (data.isEmpty()) return null
        val (detectedMime, width, height) = detectImageMimeAndDimensions(data)
        val mime = rawMime.ifBlank { detectedMime }.lowercase()
        return EmbeddedPicture(
            data = data,
            mimeType = mime,
            width = width,
            height = height,
            pictureType = pictureTypeName(picTypeCode),
            description = desc,
        )
    }

    private fun parsePicV22Frame(payload: ByteArray): EmbeddedPicture? {
        if (payload.size < 6) return null
        val encoding = payload[0].toInt() and 0xFF
        val fmt = String(payload, 1, 3, Charsets.ISO_8859_1).uppercase()
        val picTypeCode = payload[4].toInt() and 0xFF
        val (desc, dataStart) = readId3String(payload, 5, encoding)
        if (dataStart > payload.size) return null
        val data = payload.copyOfRange(dataStart, payload.size)
        if (data.isEmpty()) return null
        val (detectedMime, width, height) = detectImageMimeAndDimensions(data)
        val mime = when (fmt) {
            "JPG" -> "image/jpeg"
            "PNG" -> "image/png"
            else -> detectedMime
        }
        return EmbeddedPicture(
            data = data,
            mimeType = mime,
            width = width,
            height = height,
            pictureType = pictureTypeName(picTypeCode),
            description = desc,
        )
    }

    private fun parseId3TextFrame(payload: ByteArray): String {
        if (payload.isEmpty()) return ""
        val encoding = payload[0].toInt() and 0xFF
        val bytes = payload.copyOfRange(1, payload.size)
        return decodeId3Bytes(bytes, encoding).trimEnd('\u0000')
    }

    private fun readId3String(data: ByteArray, start: Int, encoding: Int): Pair<String, Int> {
        if (start >= data.size) return "" to data.size
        return if (encoding == 1 || encoding == 2) {
            var i = start
            while (i + 1 < data.size) {
                if (data[i] == 0.toByte() && data[i + 1] == 0.toByte()) {
                    val str = decodeId3Bytes(data.copyOfRange(start, i), encoding)
                    return str to (i + 2)
                }
                i += 2
            }
            "" to data.size
        } else {
            val end = indexOfByte(data, 0, start)
            if (end < 0) "" to data.size
            else decodeId3Bytes(data.copyOfRange(start, end), encoding) to (end + 1)
        }
    }

    private fun decodeId3Bytes(bytes: ByteArray, encoding: Int): String {
        if (bytes.isEmpty()) return ""
        return when (encoding) {
            0 -> String(bytes, Charsets.ISO_8859_1)
            1 -> {
                if (bytes.size >= 2) {
                    val b0 = bytes[0].toInt() and 0xFF
                    val b1 = bytes[1].toInt() and 0xFF
                    when {
                        b0 == 0xFF && b1 == 0xFE -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
                        b0 == 0xFE && b1 == 0xFF -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
                        else -> String(bytes, Charsets.UTF_16)
                    }
                } else {
                    ""
                }
            }
            2 -> String(bytes, Charsets.UTF_16BE)
            3 -> String(bytes, Charsets.UTF_8)
            else -> String(bytes, Charset.forName("UTF-8"))
        }
    }

    private fun removeUnsync(input: ByteArray): ByteArray {
        val out = ByteArrayOutputStream(input.size)
        var i = 0
        while (i < input.size) {
            out.write(input[i].toInt())
            if (input[i] == 0xFF.toByte() && i + 1 < input.size && input[i + 1] == 0x00.toByte()) {
                i += 2
            } else {
                i++
            }
        }
        return out.toByteArray()
    }

    // -------------------------------------------------------------------------
    // M4A / MP4 (ISO BMFF)
    // -------------------------------------------------------------------------

    private fun inspectM4a(file: File): ContainerInspectionResult {
        val fileLen = file.length()
        val pictures = mutableListOf<EmbeddedPicture>()
        var title = ""
        var artist = ""
        var album = ""
        val mdatRanges = mutableListOf<Pair<Long, Long>>()
        var invalidOffsets = false
        val mdatDigest = MessageDigest.getInstance("SHA-256")
        var mdatTotalBytes = 0L

        RandomAccessFile(file, "r").use { raf ->
            var pos = 0L
            val header = ByteArray(16)
            while (pos + 8 <= fileLen) {
                raf.seek(pos)
                raf.readFully(header, 0, 8)
                val size32 = readU32BE(header, 0)
                val type = String(header, 4, 4, Charsets.ISO_8859_1)
                val (boxSize, headerLen) = when (size32) {
                    0L -> (fileLen - pos) to 8L
                    1L -> {
                        if (pos + 16 > fileLen) break
                        raf.readFully(header, 8, 8)
                        readU64BE(header, 8) to 16L
                    }
                    else -> size32 to 8L
                }
                if (boxSize < headerLen || pos + boxSize > fileLen) break
                val contentStart = pos + headerLen
                val contentEnd = pos + boxSize

                when (type) {
                    "mdat" -> {
                        mdatRanges.add(contentStart to contentEnd)
                        val len = contentEnd - contentStart
                        mdatTotalBytes += len
                        updateDigestFromRaf(raf, contentStart, len, mdatDigest)
                    }
                    "moov" -> {
                        walkMp4Container(
                            raf = raf,
                            start = contentStart,
                            end = contentEnd,
                            onPicture = { pictures.add(it) },
                            onTitle = { title = it },
                            onArtist = { artist = it },
                            onAlbum = { album = it },
                            onOffsets = { offsets ->
                                for (offset in offsets) {
                                    if (offset < 0 || offset >= fileLen) {
                                        invalidOffsets = true
                                        break
                                    }
                                }
                            },
                        )
                    }
                }
                pos = contentEnd
            }
        }

        // If no mdat box was found at all, mark container unsupported.
        val structuralError = when {
            invalidOffsets -> ContainerStructuralError.MP4_INVALID_CHUNK_OFFSETS
            mdatRanges.isEmpty() -> ContainerStructuralError.UNSUPPORTED_CONTAINER
            else -> null
        }

        return ContainerInspectionResult(
            format = AudioFormat.M4A,
            pictures = pictures,
            metadata = TrackMetadata(title, artist, album),
            audioPayloadSha256 = mdatDigest.digest().toHexString(),
            audioPayloadBytes = mdatTotalBytes,
            durationMs = 0L,
            sampleRateHz = 0,
            structuralError = structuralError,
        )
    }

    private fun walkMp4Container(
        raf: RandomAccessFile,
        start: Long,
        end: Long,
        onPicture: (EmbeddedPicture) -> Unit,
        onTitle: (String) -> Unit,
        onArtist: (String) -> Unit,
        onAlbum: (String) -> Unit,
        onOffsets: (List<Long>) -> Unit,
    ) {
        var pos = start
        val header = ByteArray(16)
        while (pos + 8 <= end) {
            raf.seek(pos)
            raf.readFully(header, 0, 8)
            val size32 = readU32BE(header, 0)
            val typeBytes = header.copyOfRange(4, 8)
            val type = String(typeBytes, Charsets.ISO_8859_1)
            val (boxSize, headerLen) = when (size32) {
                0L -> (end - pos) to 8L
                1L -> {
                    if (pos + 16 > end) break
                    raf.readFully(header, 8, 8)
                    readU64BE(header, 8) to 16L
                }
                else -> size32 to 8L
            }
            if (boxSize < headerLen || pos + boxSize > end) break
            val contentStart = pos + headerLen
            val contentEnd = pos + boxSize

            when (type) {
                "udta", "trak", "mdia", "minf", "stbl" -> {
                    walkMp4Container(raf, contentStart, contentEnd, onPicture, onTitle, onArtist, onAlbum, onOffsets)
                }
                "meta" -> {
                    // ISO BMFF meta is normally a FullBox (4-byte version/flags).
                    val childStart = if (contentStart + 4 <= contentEnd && isLikelyMp4MetaFullBox(raf, contentStart, contentEnd)) {
                        contentStart + 4
                    } else {
                        contentStart
                    }
                    walkMp4Container(raf, childStart, contentEnd, onPicture, onTitle, onArtist, onAlbum, onOffsets)
                }
                "ilst" -> {
                    parseMp4Ilst(raf, contentStart, contentEnd, onPicture, onTitle, onArtist, onAlbum)
                }
                "stco" -> {
                    val len = (contentEnd - contentStart).toInt()
                    if (len >= 8) {
                        val buf = ByteArray(len)
                        raf.seek(contentStart)
                        raf.readFully(buf)
                        val count = readU32BE(buf, 4).toInt().coerceAtMost((len - 8) / 4)
                        val offsets = ArrayList<Long>(count)
                        for (i in 0 until count) {
                            offsets.add(readU32BE(buf, 8 + i * 4))
                        }
                        onOffsets(offsets)
                    }
                }
                "co64" -> {
                    val len = (contentEnd - contentStart).toInt()
                    if (len >= 8) {
                        val buf = ByteArray(len)
                        raf.seek(contentStart)
                        raf.readFully(buf)
                        val count = readU32BE(buf, 4).toInt().coerceAtMost((len - 8) / 8)
                        val offsets = ArrayList<Long>(count)
                        for (i in 0 until count) {
                            offsets.add(readU64BE(buf, 8 + i * 8))
                        }
                        onOffsets(offsets)
                    }
                }
            }
            pos = contentEnd
        }
    }

    private fun isLikelyMp4MetaFullBox(raf: RandomAccessFile, start: Long, end: Long): Boolean {
        if (start + 12 > end) return false
        val probe = ByteArray(12)
        raf.seek(start)
        raf.readFully(probe)
        val directType = String(probe, 4, 4, Charsets.ISO_8859_1)
        if (directType in setOf("hdlr", "ilst", "keys", "free")) return false
        return true
    }

    private fun parseMp4Ilst(
        raf: RandomAccessFile,
        start: Long,
        end: Long,
        onPicture: (EmbeddedPicture) -> Unit,
        onTitle: (String) -> Unit,
        onArtist: (String) -> Unit,
        onAlbum: (String) -> Unit,
    ) {
        var pos = start
        val header = ByteArray(8)
        while (pos + 8 <= end) {
            raf.seek(pos)
            raf.readFully(header)
            val boxSize = readU32BE(header, 0)
            if (boxSize < 8 || pos + boxSize > end) break
            val b0 = header[4].toInt() and 0xFF
            val typeAscii = String(header, 4, 4, Charsets.ISO_8859_1)
            val itemEnd = pos + boxSize

            var subPos = pos + 8
            while (subPos + 16 <= itemEnd) {
                raf.seek(subPos)
                val dataHeader = ByteArray(16)
                raf.readFully(dataHeader)
                val dataSize = readU32BE(dataHeader, 0)
                val dataType = String(dataHeader, 4, 4, Charsets.ISO_8859_1)
                if (dataSize < 16 || subPos + dataSize > itemEnd) break
                if (dataType == "data") {
                    val valueLen = (dataSize - 16).toInt()
                    val value = ByteArray(valueLen)
                    raf.readFully(value)
                    val indicator = readU32BE(dataHeader, 8).toInt()
                    if (typeAscii == "covr" && value.isNotEmpty()) {
                        val (detectedMime, width, height) = detectImageMimeAndDimensions(value)
                        val mime = when (indicator) {
                            13 -> "image/jpeg"
                            14 -> "image/png"
                            else -> detectedMime
                        }
                        onPicture(
                            EmbeddedPicture(
                                data = value,
                                mimeType = mime,
                                width = width,
                                height = height,
                                pictureType = "Front Cover",
                            ),
                        )
                    } else if (b0 == 0xA9 && indicator == 1) {
                        val suffix = String(header, 5, 3, Charsets.US_ASCII)
                        val text = String(value, Charsets.UTF_8)
                        when (suffix) {
                            "nam" -> onTitle(text)
                            "ART" -> onArtist(text)
                            "alb" -> onAlbum(text)
                        }
                    }
                }
                subPos += dataSize
            }
            pos = itemEnd
        }
    }

    // -------------------------------------------------------------------------
    // FLAC
    // -------------------------------------------------------------------------

    private fun inspectFlac(file: File): ContainerInspectionResult {
        val fileLen = file.length()
        val pictures = mutableListOf<EmbeddedPicture>()
        var title = ""
        var artist = ""
        var album = ""
        var durationMs = 0L
        var sampleRateHz = 0
        var audioStart = 0L

        RandomAccessFile(file, "r").use { raf ->
            if (fileLen < 8) {
                return invalidResult(AudioFormat.FLAC, ContainerStructuralError.UNSUPPORTED_CONTAINER)
            }
            val magic = ByteArray(4)
            raf.readFully(magic)
            if (String(magic, Charsets.US_ASCII) != "fLaC") {
                return invalidResult(AudioFormat.FLAC, ContainerStructuralError.UNSUPPORTED_CONTAINER)
            }
            var pos = 4L
            var isLast = false
            val blockHeader = ByteArray(4)
            while (!isLast && pos + 4 <= fileLen) {
                raf.seek(pos)
                raf.readFully(blockHeader)
                val first = blockHeader[0].toInt() and 0xFF
                isLast = (first and 0x80) != 0
                val blockType = first and 0x7F
                val blockLen = readU24BE(blockHeader, 1)
                pos += 4
                if (pos + blockLen > fileLen) break
                when (blockType) {
                    0 -> if (blockLen >= 18) {
                        val buf = ByteArray(18)
                        raf.readFully(buf)
                        val sr = ((buf[10].toInt() and 0xFF) shl 12) or
                            ((buf[11].toInt() and 0xFF) shl 4) or
                            ((buf[12].toInt() and 0xF0) ushr 4)
                        val totalSamples = ((buf[13].toLong() and 0x0F) shl 32) or
                            ((buf[14].toLong() and 0xFF) shl 24) or
                            ((buf[15].toLong() and 0xFF) shl 16) or
                            ((buf[16].toLong() and 0xFF) shl 8) or
                            (buf[17].toLong() and 0xFF)
                        sampleRateHz = sr
                        if (sr > 0 && totalSamples > 0) {
                            durationMs = (totalSamples * 1000L) / sr
                        }
                    }
                    4 -> {
                        val buf = ByteArray(blockLen)
                        raf.readFully(buf)
                        parseVorbisComment(
                            data = buf,
                            startOffset = 0,
                            onTitle = { title = it },
                            onArtist = { artist = it },
                            onAlbum = { album = it },
                            onPicture = { pictures.add(it) },
                        )
                    }
                    6 -> {
                        val buf = ByteArray(blockLen)
                        raf.readFully(buf)
                        parseFlacPictureBlock(buf)?.let { pictures.add(it) }
                    }
                }
                pos += blockLen
            }
            audioStart = pos
        }

        val payloadLen = (fileLen - audioStart).coerceAtLeast(0L)
        return ContainerInspectionResult(
            format = AudioFormat.FLAC,
            pictures = pictures,
            metadata = TrackMetadata(title, artist, album),
            audioPayloadSha256 = sha256OfRange(file, audioStart, payloadLen),
            audioPayloadBytes = payloadLen,
            durationMs = durationMs,
            sampleRateHz = sampleRateHz,
        )
    }

    fun parseFlacPictureBlock(buf: ByteArray): EmbeddedPicture? {
        if (buf.size < 32) return null
        var pos = 0
        val picType = readU32BE(buf, pos).toInt(); pos += 4
        val mimeLen = readU32BE(buf, pos).toInt(); pos += 4
        if (mimeLen < 0 || pos + mimeLen > buf.size) return null
        val rawMime = String(buf, pos, mimeLen, Charsets.UTF_8); pos += mimeLen
        if (pos + 4 > buf.size) return null
        val descLen = readU32BE(buf, pos).toInt(); pos += 4
        if (descLen < 0 || pos + descLen > buf.size) return null
        val desc = String(buf, pos, descLen, Charsets.UTF_8); pos += descLen
        if (pos + 20 > buf.size) return null
        val width = readU32BE(buf, pos).toInt(); pos += 4
        val height = readU32BE(buf, pos).toInt(); pos += 4
        pos += 8 // depth + colors
        val dataLen = readU32BE(buf, pos).toInt(); pos += 4
        if (dataLen <= 0 || pos + dataLen > buf.size) return null
        val data = buf.copyOfRange(pos, pos + dataLen)
        val (detectedMime, detW, detH) = detectImageMimeAndDimensions(data)
        return EmbeddedPicture(
            data = data,
            mimeType = rawMime.ifBlank { detectedMime }.lowercase(),
            width = if (detW > 0) detW else width,
            height = if (detH > 0) detH else height,
            pictureType = pictureTypeName(picType),
            description = desc,
        )
    }

    // -------------------------------------------------------------------------
    // OGG (Vorbis / Opus)
    // -------------------------------------------------------------------------

    private fun inspectOgg(file: File): ContainerInspectionResult {
        val fileLen = file.length()
        val verifyAllCrcs = fileLen <= MAX_OGG_CRC_CHECK_BYTES
        val pictures = mutableListOf<EmbeddedPicture>()
        var title = ""
        var artist = ""
        var album = ""
        var sampleRateHz = 0
        var lastGranule = 0L
        var packetIndex = 0
        var targetSerial: Int? = null
        var crcInvalid = false
        val currentPacket = ByteArrayOutputStream()
        val audioDigest = MessageDigest.getInstance("SHA-256")
        var audioBytes = 0L

        fun finishPacket(bytes: ByteArray) {
            when (packetIndex) {
                0 -> {
                    if (bytes.size >= 16 && bytes[0] == 1.toByte() &&
                        String(bytes, 1, 6, Charsets.US_ASCII) == "vorbis"
                    ) {
                        sampleRateHz = readU32LE(bytes, 12).toInt()
                    } else if (bytes.size >= 8 && String(bytes, 0, 8, Charsets.US_ASCII) == "OpusHead") {
                        sampleRateHz = 48000
                    }
                }
                1 -> {
                    if (bytes.size >= 7 && bytes[0] == 3.toByte() &&
                        String(bytes, 1, 6, Charsets.US_ASCII) == "vorbis"
                    ) {
                        parseVorbisComment(
                            data = bytes,
                            startOffset = 7,
                            onTitle = { title = it },
                            onArtist = { artist = it },
                            onAlbum = { album = it },
                            onPicture = { pictures.add(it) },
                        )
                    } else if (bytes.size >= 8 && String(bytes, 0, 8, Charsets.US_ASCII) == "OpusTags") {
                        parseVorbisComment(
                            data = bytes,
                            startOffset = 8,
                            onTitle = { title = it },
                            onArtist = { artist = it },
                            onAlbum = { album = it },
                            onPicture = { pictures.add(it) },
                        )
                    }
                }
                else -> {
                    audioDigest.update(bytes)
                    audioBytes += bytes.size
                }
            }
            packetIndex++
        }

        RandomAccessFile(file, "r").use { raf ->
            var pos = 0L
            val pageHeader = ByteArray(27)
            var pageCount = 0
            while (pos + 27 <= fileLen) {
                raf.seek(pos)
                raf.readFully(pageHeader)
                if (pageHeader[0] != 'O'.code.toByte() ||
                    pageHeader[1] != 'g'.code.toByte() ||
                    pageHeader[2] != 'g'.code.toByte() ||
                    pageHeader[3] != 'S'.code.toByte()
                ) {
                    if (pageCount == 0) {
                        return invalidResult(AudioFormat.OGG, ContainerStructuralError.UNSUPPORTED_CONTAINER)
                    }
                    break
                }
                val headerType = pageHeader[5].toInt() and 0xFF
                val granule = readI64LE(pageHeader, 6)
                val serial = readU32LE(pageHeader, 14).toInt()
                val storedCrc = readU32LE(pageHeader, 22).toInt()
                val segCount = pageHeader[26].toInt() and 0xFF
                if (pos + 27 + segCount > fileLen) break
                val lacing = ByteArray(segCount)
                raf.readFully(lacing)
                var bodySize = 0
                for (b in lacing) bodySize += (b.toInt() and 0xFF)
                if (pos + 27 + segCount + bodySize > fileLen) break
                val body = ByteArray(bodySize)
                raf.readFully(body)

                if (verifyAllCrcs || packetIndex <= 2) {
                    val computed = computeOggCrc(pageHeader, lacing, body)
                    if (computed != storedCrc) {
                        crcInvalid = true
                    }
                }

                if (targetSerial == null) targetSerial = serial
                if (serial == targetSerial) {
                    if (granule > 0L) lastGranule = granule
                    if ((headerType and 0x01) == 0 && currentPacket.size() > 0 && packetIndex >= 2) {
                        finishPacket(currentPacket.toByteArray())
                        currentPacket.reset()
                    }
                    var bodyOffset = 0
                    for (segByte in lacing) {
                        val segLen = segByte.toInt() and 0xFF
                        if (segLen > 0) {
                            if (packetIndex <= 1) {
                                currentPacket.write(body, bodyOffset, segLen)
                            } else {
                                audioDigest.update(body, bodyOffset, segLen)
                                audioBytes += segLen
                            }
                            bodyOffset += segLen
                        }
                        if (segLen < 255) {
                            if (packetIndex <= 1) {
                                finishPacket(currentPacket.toByteArray())
                                currentPacket.reset()
                            } else {
                                packetIndex++
                            }
                        }
                    }
                }

                pos += 27L + segCount + bodySize
                pageCount++
            }
        }

        val durationMs = if (sampleRateHz > 0 && lastGranule > 0) {
            (lastGranule * 1000L) / sampleRateHz
        } else {
            0L
        }

        return ContainerInspectionResult(
            format = AudioFormat.OGG,
            pictures = pictures,
            metadata = TrackMetadata(title, artist, album),
            audioPayloadSha256 = audioDigest.digest().toHexString(),
            audioPayloadBytes = audioBytes,
            durationMs = durationMs,
            sampleRateHz = sampleRateHz,
            structuralError = if (crcInvalid) ContainerStructuralError.OGG_INVALID_CRC else null,
        )
    }

    private fun parseVorbisComment(
        data: ByteArray,
        startOffset: Int,
        onTitle: (String) -> Unit,
        onArtist: (String) -> Unit,
        onAlbum: (String) -> Unit,
        onPicture: (EmbeddedPicture) -> Unit,
    ) {
        var pos = startOffset
        if (pos + 4 > data.size) return
        val vendorLen = readU32LE(data, pos).toInt(); pos += 4
        if (vendorLen < 0 || pos + vendorLen > data.size) return
        pos += vendorLen
        if (pos + 4 > data.size) return
        val count = readU32LE(data, pos).toInt(); pos += 4
        for (i in 0 until count) {
            if (pos + 4 > data.size) break
            val entryLen = readU32LE(data, pos).toInt(); pos += 4
            if (entryLen < 0 || pos + entryLen > data.size) break
            val entry = String(data, pos, entryLen, Charsets.UTF_8)
            pos += entryLen
            val eq = entry.indexOf('=')
            if (eq <= 0) continue
            val key = entry.substring(0, eq).uppercase()
            val value = entry.substring(eq + 1)
            when (key) {
                "TITLE" -> onTitle(value)
                "ARTIST" -> onArtist(value)
                "ALBUM" -> onAlbum(value)
                "METADATA_BLOCK_PICTURE" -> {
                    val decoded = SimpleBase64.decode(value)
                    if (decoded != null) {
                        parseFlacPictureBlock(decoded)?.let(onPicture)
                    }
                }
            }
        }
    }

    private val oggCrcTable: IntArray = IntArray(256) { i ->
        var r = i shl 24
        repeat(8) {
            r = if ((r and 0x80000000.toInt()) != 0) {
                (r shl 1) xor 0x04C11DB7
            } else {
                r shl 1
            }
        }
        r
    }

    fun computeOggCrc(header: ByteArray, lacing: ByteArray, body: ByteArray): Int {
        var crc = 0
        for (i in 0 until 27) {
            val b = if (i in 22..25) 0 else (header[i].toInt() and 0xFF)
            crc = (crc shl 8) xor oggCrcTable[((crc ushr 24) and 0xFF) xor b]
        }
        for (b in lacing) {
            crc = (crc shl 8) xor oggCrcTable[((crc ushr 24) and 0xFF) xor (b.toInt() and 0xFF)]
        }
        for (b in body) {
            crc = (crc shl 8) xor oggCrcTable[((crc ushr 24) and 0xFF) xor (b.toInt() and 0xFF)]
        }
        return crc
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun invalidResult(format: AudioFormat, error: ContainerStructuralError) =
        ContainerInspectionResult(
            format = format,
            pictures = emptyList(),
            metadata = TrackMetadata("", "", ""),
            audioPayloadSha256 = "",
            audioPayloadBytes = 0L,
            durationMs = 0L,
            sampleRateHz = 0,
            structuralError = error,
        )

    private fun sha256OfRange(file: File, offset: Long, length: Long): String {
        val digest = MessageDigest.getInstance("SHA-256")
        if (length <= 0L) return digest.digest().toHexString()
        FileInputStream(file).use { fis ->
            var toSkip = offset
            while (toSkip > 0) {
                val skipped = fis.skip(toSkip)
                if (skipped <= 0) break
                toSkip -= skipped
            }
            val buf = ByteArray(IO_BUFFER_SIZE)
            var remaining = length
            while (remaining > 0) {
                val read = fis.read(buf, 0, min(buf.size.toLong(), remaining).toInt())
                if (read <= 0) break
                digest.update(buf, 0, read)
                remaining -= read
            }
        }
        return digest.digest().toHexString()
    }

    private fun updateDigestFromRaf(raf: RandomAccessFile, offset: Long, length: Long, digest: MessageDigest) {
        if (length <= 0L) return
        raf.seek(offset)
        val buf = ByteArray(IO_BUFFER_SIZE)
        var remaining = length
        while (remaining > 0) {
            val read = raf.read(buf, 0, min(buf.size.toLong(), remaining).toInt())
            if (read <= 0) break
            digest.update(buf, 0, read)
            remaining -= read
        }
    }

    private fun indexOfByte(data: ByteArray, target: Byte, start: Int): Int {
        for (i in start until data.size) {
            if (data[i] == target) return i
        }
        return -1
    }

    private fun readSynchsafe32(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0x7F) shl 21) or
            ((b[o + 1].toInt() and 0x7F) shl 14) or
            ((b[o + 2].toInt() and 0x7F) shl 7) or
            (b[o + 3].toInt() and 0x7F)

    private fun readU16BE(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 8) or (b[o + 1].toInt() and 0xFF)

    private fun readU24BE(b: ByteArray, o: Int): Int =
        ((b[o].toInt() and 0xFF) shl 16) or
            ((b[o + 1].toInt() and 0xFF) shl 8) or
            (b[o + 2].toInt() and 0xFF)

    private fun readU32BE(b: ByteArray, o: Int): Long =
        ((b[o].toLong() and 0xFF) shl 24) or
            ((b[o + 1].toLong() and 0xFF) shl 16) or
            ((b[o + 2].toLong() and 0xFF) shl 8) or
            (b[o + 3].toLong() and 0xFF)

    private fun readU64BE(b: ByteArray, o: Int): Long =
        (readU32BE(b, o) shl 32) or readU32BE(b, o + 4)

    private fun readU32LE(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xFF) or
            ((b[o + 1].toLong() and 0xFF) shl 8) or
            ((b[o + 2].toLong() and 0xFF) shl 16) or
            ((b[o + 3].toLong() and 0xFF) shl 24)

    private fun readI64LE(b: ByteArray, o: Int): Long =
        readU32LE(b, o) or (readU32LE(b, o + 4) shl 32)

    private fun pictureTypeName(code: Int): String = when (code) {
        3 -> "Front Cover"
        4 -> "Back Cover"
        else -> "Other"
    }

    private fun ByteArray.toHexString(): String {
        val chars = CharArray(size * 2)
        val hex = "0123456789abcdef"
        for (i in indices) {
            val v = this[i].toInt() and 0xFF
            chars[i * 2] = hex[v ushr 4]
            chars[i * 2 + 1] = hex[v and 0x0F]
        }
        return String(chars)
    }
}

internal object SimpleBase64 {
    private val decodeTable = IntArray(128) { -1 }.apply {
        for (i in 'A'.code..'Z'.code) this[i] = i - 'A'.code
        for (i in 'a'.code..'z'.code) this[i] = i - 'a'.code + 26
        for (i in '0'.code..'9'.code) this[i] = i - '0'.code + 52
        this['+'.code] = 62
        this['/'.code] = 63
    }

    private val encodeChars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"

    fun decode(input: String): ByteArray? {
        val out = ByteArrayOutputStream((input.length * 3) / 4)
        var buffer = 0
        var bits = 0
        for (ch in input) {
            if (ch == '=') break
            val code = ch.code
            if (ch.isWhitespace()) continue
            if (code >= 128) return null
            val v = decodeTable[code]
            if (v < 0) return null
            buffer = (buffer shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer ushr bits) and 0xFF)
            }
        }
        return out.toByteArray()
    }

    fun encode(data: ByteArray): String {
        val sb = StringBuilder(((data.size + 2) / 3) * 4)
        var i = 0
        while (i < data.size) {
            val b0 = data[i].toInt() and 0xFF
            val b1 = if (i + 1 < data.size) data[i + 1].toInt() and 0xFF else 0
            val b2 = if (i + 2 < data.size) data[i + 2].toInt() and 0xFF else 0
            sb.append(encodeChars[(b0 ushr 2) and 0x3F])
            sb.append(encodeChars[((b0 and 0x03) shl 4) or ((b1 ushr 4) and 0x0F)])
            sb.append(if (i + 1 < data.size) encodeChars[((b1 and 0x0F) shl 2) or ((b2 ushr 6) and 0x03)] else '=')
            sb.append(if (i + 2 < data.size) encodeChars[b2 and 0x3F] else '=')
            i += 3
        }
        return sb.toString()
    }
}
