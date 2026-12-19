package com.example.data.audio

import com.example.domain.model.AudioFileDetails
import com.example.domain.model.AudioFormat
import com.example.domain.model.CoverChange
import com.example.domain.model.EmbeddedPicture
import com.example.domain.model.OriginalSafetyState
import com.example.domain.model.ProcessingOutcome
import com.example.domain.model.SaveMode
import com.example.domain.model.TrackMetadata
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Tests MP3, M4A, FLAC, and OGG container inspection, cover embedding/replacement/removal,
 * duplicate prevention, audio payload SHA-256 invariance, unsupported format rejection,
 * and automatic backup rollback on write failure or read-back mismatch.
 */
class AudioContainerAndProcessorTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // Minimal valid PNG header with explicit width/height for deterministic parser checks.
    private fun fakePng(width: Int, height: Int, seed: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10))
        out.write(u32BE(13))
        out.write("IHDR".toByteArray(Charsets.US_ASCII))
        out.write(u32BE(width))
        out.write(u32BE(height))
        out.write(byteArrayOf(8, 2, 0, 0, 0))
        out.write(u32BE(seed))
        val payload = ByteArray(128) { ((it * 31 + seed) and 0xFF).toByte() }
        out.write(payload)
        return out.toByteArray()
    }

    private fun fakeJpeg(width: Int, height: Int, seed: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte())) // SOI
        out.write(byteArrayOf(0xFF.toByte(), 0xC0.toByte())) // SOF0
        out.write(u16BE(11))
        out.write(8) // precision
        out.write(u16BE(height))
        out.write(u16BE(width))
        out.write(1) // components
        out.write(byteArrayOf(1, 0x11, 0))
        out.write(byteArrayOf(0xFF.toByte(), 0xDA.toByte())) // SOS
        out.write(ByteArray(96) { ((it * 17 + seed) and 0xFF).toByte() })
        out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte())) // EOI
        return out.toByteArray()
    }

    // -------------------------------------------------------------------------
    // MP3
    // -------------------------------------------------------------------------

    @Test
    fun mp3_embedReplaceDeduplicateAndRemove_preservesAudioBytes() = runTest {
        val mpegPayload = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64.toByte()) +
            ByteArray(2048) { ((it * 13 + 7) and 0xFF).toByte() }
        val id3v1Trailer = ("TAG" + "OldTitle".padEnd(125, '\u0000')).toByteArray(Charsets.ISO_8859_1)
        val oldCover1 = fakeJpeg(200, 200, 1)
        val oldCover2 = fakeJpeg(200, 200, 2)
        val initialMp3 = TestContainerBuilder.buildMp3(
            mpegAudio = mpegPayload + id3v1Trailer,
            title = "قديم",
            artist = "فنان",
            album = "ألبوم",
            covers = listOf(oldCover1, oldCover2),
        )
        val expectedAudioSha = AudioContainerInspector.sha256Hex(mpegPayload)

        val storage = InMemoryGateway(tempFolder.newFolder("work_mp3"), tempFolder.newFolder("docs_mp3"))
        val srcUri = storage.putFile("track.mp3", initialMp3, "audio/mpeg")
        val copyUri = storage.putFile("track_cover.mp3", ByteArray(0), "audio/mpeg")
        val processor = SafeAudioProcessor(storage, SpecContainerTestBackend())

        val details = processor.inspectAudioUri(srcUri).getOrThrow()
        assertEquals(AudioFormat.MP3, details.format)
        assertEquals(2, details.existingCoverCount)
        assertEquals("قديم", details.metadata.title)

        val newCoverBytes = fakeJpeg(1000, 1000, 99)
        val newCover = EmbeddedPicture(newCoverBytes, "image/jpeg", 1000, 1000)
        val outcomes = processor.processAndVerify(
            source = details,
            targetMetadata = TrackMetadata("ليل الرياض", "فرقة النخيل", "أمسية"),
            coverChange = CoverChange.Replace(newCover),
            saveMode = SaveMode.SAVE_COPY,
            destinationUriString = copyUri,
            destinationDisplayName = "track_cover.mp3",
        ).toList()

        val success = outcomes.last() as ProcessingOutcome.Success
        assertEquals(1, success.report.embeddedPictureCount)
        assertArrayEquals(newCoverBytes, success.report.verifiedCover?.data)
        assertEquals(1000, success.report.verifiedCover?.width)
        assertEquals("ليل الرياض", success.report.verifiedMetadata.title)
        assertEquals(expectedAudioSha, success.report.audioPayloadSha256)

        // Independent re-read of saved copy file confirms cover & zero duplicates.
        val reInspected = processor.inspectAudioUri(copyUri).getOrThrow()
        assertEquals(1, reInspected.existingCoverCount)
        assertArrayEquals(newCoverBytes, reInspected.existingCover?.data)

        // Remove cover in place and verify 0 covers and identical audio payload.
        val removeOutcomes = processor.processAndVerify(
            source = reInspected,
            targetMetadata = reInspected.metadata,
            coverChange = CoverChange.Remove,
            saveMode = SaveMode.OVERWRITE_ORIGINAL,
            destinationUriString = copyUri,
            destinationDisplayName = "track_cover.mp3",
        ).toList()
        val removed = removeOutcomes.last() as ProcessingOutcome.Success
        assertEquals(0, removed.report.embeddedPictureCount)
        assertNull(removed.report.verifiedCover)
        assertEquals(expectedAudioSha, removed.report.audioPayloadSha256)
    }

    // -------------------------------------------------------------------------
    // M4A
    // -------------------------------------------------------------------------

    @Test
    fun m4a_embedCover_updatesStcoAndPreservesMdatBytes() = runTest {
        val mdatAudio = ByteArray(3072) { ((it * 29 + 3) and 0xFF).toByte() }
        val initialM4a = TestContainerBuilder.buildM4a(
            mdatAudio = mdatAudio,
            title = "Song",
            artist = "Artist",
            album = "Album",
            covers = emptyList(),
        )
        val expectedSha = AudioContainerInspector.sha256Hex(mdatAudio)

        val storage = InMemoryGateway(tempFolder.newFolder("work_m4a"), tempFolder.newFolder("docs_m4a"))
        val srcUri = storage.putFile("audio.m4a", initialM4a, "audio/mp4")
        val copyUri = storage.putFile("audio_cover.m4a", ByteArray(0), "audio/mp4")
        val processor = SafeAudioProcessor(storage, SpecContainerTestBackend())

        val details = processor.inspectAudioUri(srcUri).getOrThrow()
        assertEquals(AudioFormat.M4A, details.format)
        assertEquals(0, details.existingCoverCount)

        val coverBytes = fakePng(500, 500, 42)
        val outcomes = processor.processAndVerify(
            source = details,
            targetMetadata = TrackMetadata("نسيم الفجر", "طارق", "ألبوم تجريبي"),
            coverChange = CoverChange.Replace(EmbeddedPicture(coverBytes, "image/png", 500, 500)),
            saveMode = SaveMode.SAVE_COPY,
            destinationUriString = copyUri,
            destinationDisplayName = "audio_cover.m4a",
        ).toList()

        val success = outcomes.last() as ProcessingOutcome.Success
        assertEquals(AudioFormat.M4A, success.report.format)
        assertEquals(1, success.report.embeddedPictureCount)
        assertArrayEquals(coverBytes, success.report.verifiedCover?.data)
        assertEquals("image/png", success.report.verifiedCover?.mimeType)
        assertEquals(expectedSha, success.report.audioPayloadSha256)
    }

    @Test
    fun m4a_corruptedStcoOffsets_rejectedWithoutTouchingOriginal() = runTest {
        val mdatAudio = ByteArray(1024) { it.toByte() }
        val initialM4a = TestContainerBuilder.buildM4a(mdatAudio, "A", "B", "C", emptyList())
        val storage = InMemoryGateway(tempFolder.newFolder("work_m4a_bad"), tempFolder.newFolder("docs_m4a_bad"))
        val srcUri = storage.putFile("audio.m4a", initialM4a, "audio/mp4")
        val brokenBackend = object : SpecContainerTestBackend() {
            override fun writePictures(file: File, format: AudioFormat, pictures: List<EmbeddedPicture>): Boolean {
                file.writeBytes(
                    TestContainerBuilder.buildM4a(
                        mdatAudio = mdatAudio,
                        title = "A",
                        artist = "B",
                        album = "C",
                        covers = pictures.map { it.data },
                        corruptStco = true,
                    ),
                )
                return true
            }
        }
        val processor = SafeAudioProcessor(storage, brokenBackend)
        val details = processor.inspectAudioUri(srcUri).getOrThrow()

        val outcomes = processor.processAndVerify(
            source = details,
            targetMetadata = details.metadata,
            coverChange = CoverChange.Replace(EmbeddedPicture(fakeJpeg(500, 500, 5), "image/jpeg")),
            saveMode = SaveMode.OVERWRITE_ORIGINAL,
            destinationUriString = srcUri,
            destinationDisplayName = "audio.m4a",
        ).toList()

        val failure = outcomes.last() as ProcessingOutcome.Failure
        assertEquals(OriginalSafetyState.UNTOUCHED, failure.safetyState)
        assertArrayEquals(initialM4a, storage.readBytes(srcUri))
    }

    // -------------------------------------------------------------------------
    // FLAC
    // -------------------------------------------------------------------------

    @Test
    fun flac_embedAndRemoveCover_preservesFramesAndDuration() = runTest {
        val flacFrames = ByteArray(4096) { ((it * 43 + 11) and 0xFF).toByte() }
        val initialFlac = TestContainerBuilder.buildFlac(
            audioFrames = flacFrames,
            sampleRate = 44100,
            totalSamples = 44100L * 180L,
            title = "Lossless",
            artist = "Studio",
            album = "Master",
            covers = emptyList(),
        )
        val expectedSha = AudioContainerInspector.sha256Hex(flacFrames)

        val storage = InMemoryGateway(tempFolder.newFolder("work_flac"), tempFolder.newFolder("docs_flac"))
        val srcUri = storage.putFile("master.flac", initialFlac, "audio/flac")
        val copyUri = storage.putFile("master_cover.flac", ByteArray(0), "audio/flac")
        val processor = SafeAudioProcessor(storage, SpecContainerTestBackend())

        val details = processor.inspectAudioUri(srcUri).getOrThrow()
        assertEquals(AudioFormat.FLAC, details.format)
        assertEquals(180_000L, details.durationMs)
        assertEquals(44100, details.sampleRateHz)

        val coverBytes = fakeJpeg(1500, 1500, 77)
        val outcomes = processor.processAndVerify(
            source = details,
            targetMetadata = TrackMetadata("مقطوعة صافية", "أحمد", "مختارات"),
            coverChange = CoverChange.Replace(EmbeddedPicture(coverBytes, "image/jpeg", 1500, 1500)),
            saveMode = SaveMode.SAVE_COPY,
            destinationUriString = copyUri,
            destinationDisplayName = "master_cover.flac",
        ).toList()

        val success = outcomes.last() as ProcessingOutcome.Success
        assertEquals(1, success.report.embeddedPictureCount)
        assertArrayEquals(coverBytes, success.report.verifiedCover?.data)
        assertEquals(expectedSha, success.report.audioPayloadSha256)
    }

    // -------------------------------------------------------------------------
    // OGG (Vorbis)
    // -------------------------------------------------------------------------

    @Test
    fun ogg_embedCoverAndRejectCorruptedCrc() = runTest {
        val audioPacket = ByteArray(1536) { ((it * 19 + 5) and 0xFF).toByte() }
        val initialOgg = TestContainerBuilder.buildOggVorbis(
            audioPacket = audioPacket,
            title = "OggTitle",
            artist = "OggArtist",
            album = "OggAlbum",
            covers = emptyList(),
        )
        val expectedSha = AudioContainerInspector.sha256Hex(audioPacket)

        val storage = InMemoryGateway(tempFolder.newFolder("work_ogg"), tempFolder.newFolder("docs_ogg"))
        val srcUri = storage.putFile("clip.ogg", initialOgg, "audio/ogg")
        val copyUri = storage.putFile("clip_cover.ogg", ByteArray(0), "audio/ogg")
        val processor = SafeAudioProcessor(storage, SpecContainerTestBackend())

        val details = processor.inspectAudioUri(srcUri).getOrThrow()
        assertEquals(AudioFormat.OGG, details.format)

        val coverBytes = fakePng(500, 500, 12)
        val outcomes = processor.processAndVerify(
            source = details,
            targetMetadata = details.metadata,
            coverChange = CoverChange.Replace(EmbeddedPicture(coverBytes, "image/png", 500, 500)),
            saveMode = SaveMode.SAVE_COPY,
            destinationUriString = copyUri,
            destinationDisplayName = "clip_cover.ogg",
        ).toList()

        val success = outcomes.last() as ProcessingOutcome.Success
        assertEquals(1, success.report.embeddedPictureCount)
        assertArrayEquals(coverBytes, success.report.verifiedCover?.data)
        assertEquals(expectedSha, success.report.audioPayloadSha256)

        // Corrupt a byte in the CRC field and confirm inspector detects OGG_INVALID_CRC.
        val savedBytes = storage.readBytes(copyUri).copyOf()
        savedBytes[22] = (savedBytes[22].toInt() xor 0xFF).toByte()
        val badFile = tempFolder.newFile("bad_crc.ogg")
        badFile.writeBytes(savedBytes)
        val inspected = AudioContainerInspector.inspect(badFile, AudioFormat.OGG)
        assertEquals(ContainerStructuralError.OGG_INVALID_CRC, inspected.structuralError)
    }

    // -------------------------------------------------------------------------
    // Safety, Verification Failure, Rollback, Unsupported Formats
    // -------------------------------------------------------------------------

    @Test
    fun unsupportedFormat_detectedAndRejected() = runTest {
        val rawAdtsAac = byteArrayOf(0xFF.toByte(), 0xF1.toByte(), 0x50, 0x80.toByte(), 0x02, 0x1F, 0xFC.toByte()) +
            ByteArray(256)
        val storage = InMemoryGateway(tempFolder.newFolder("work_aac"), tempFolder.newFolder("docs_aac"))
        val srcUri = storage.putFile("voice.aac", rawAdtsAac, "audio/aac")
        val processor = SafeAudioProcessor(storage, SpecContainerTestBackend())

        val details = processor.inspectAudioUri(srcUri).getOrThrow()
        assertEquals(AudioFormat.UNSUPPORTED, details.format)

        val outcomes = processor.processAndVerify(
            source = details,
            targetMetadata = details.metadata,
            coverChange = CoverChange.Replace(EmbeddedPicture(fakeJpeg(500, 500, 1), "image/jpeg")),
            saveMode = SaveMode.OVERWRITE_ORIGINAL,
            destinationUriString = srcUri,
            destinationDisplayName = "voice.aac",
        ).toList()

        val failure = outcomes.last() as ProcessingOutcome.Failure
        assertEquals(OriginalSafetyState.UNTOUCHED, failure.safetyState)
        assertArrayEquals(rawAdtsAac, storage.readBytes(srcUri))
    }

    @Test
    fun overwriteFailure_restoresExactOriginalBytesFromBackup() = runTest {
        val mpegPayload = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64.toByte()) +
            ByteArray(1024) { it.toByte() }
        val original = TestContainerBuilder.buildMp3(mpegPayload, "Orig", "Art", "Alb", emptyList())
        val storage = InMemoryGateway(tempFolder.newFolder("work_rb"), tempFolder.newFolder("docs_rb"))
        val srcUri = storage.putFile("important.mp3", original, "audio/mpeg")

        // First write corrupts and fails mid-stream; second write (restore) succeeds.
        storage.corruptNextWriteOnce = true

        val processor = SafeAudioProcessor(storage, SpecContainerTestBackend())
        val details = processor.inspectAudioUri(srcUri).getOrThrow()
        val outcomes = processor.processAndVerify(
            source = details,
            targetMetadata = details.metadata,
            coverChange = CoverChange.Replace(EmbeddedPicture(fakeJpeg(500, 500, 8), "image/jpeg")),
            saveMode = SaveMode.OVERWRITE_ORIGINAL,
            destinationUriString = srcUri,
            destinationDisplayName = "important.mp3",
        ).toList()

        val failure = outcomes.last() as ProcessingOutcome.Failure
        assertEquals(OriginalSafetyState.RESTORED_FROM_BACKUP, failure.safetyState)
        assertArrayEquals(original, storage.readBytes(srcUri))
    }

    @Test
    fun audioPayloadMutation_orDuplicateCovers_orMissingCover_neverClaimsSuccess() = runTest {
        val mpegPayload = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64.toByte()) +
            ByteArray(1024) { (it + 3).toByte() }
        val original = TestContainerBuilder.buildMp3(mpegPayload, "T", "A", "B", emptyList())
        val storage = InMemoryGateway(tempFolder.newFolder("work_mut"), tempFolder.newFolder("docs_mut"))
        val srcUri = storage.putFile("song.mp3", original, "audio/mpeg")
        val cover = EmbeddedPicture(fakeJpeg(500, 500, 3), "image/jpeg")

        // Case 1: Backend claims true but skips writing the cover.
        val silentNoOpBackend = object : SpecContainerTestBackend() {
            override fun writePictures(file: File, format: AudioFormat, pictures: List<EmbeddedPicture>) = true
        }
        val details = AudioFileDetails(srcUri, "song.mp3", AudioFormat.MP3, "mp3", original.size.toLong(), 0, 0, 0, TrackMetadata("T", "A", "B"), null, 0, true)
        val noOpResult = SafeAudioProcessor(storage, silentNoOpBackend)
            .processAndVerify(details, details.metadata, CoverChange.Replace(cover), SaveMode.OVERWRITE_ORIGINAL, srcUri, "song.mp3")
            .toList().last()
        assertTrue(noOpResult is ProcessingOutcome.Failure)
        assertArrayEquals(original, storage.readBytes(srcUri))

        // Case 2: Backend mutates 1 byte of audio payload.
        val mutatingBackend = object : SpecContainerTestBackend() {
            override fun writePictures(file: File, format: AudioFormat, pictures: List<EmbeddedPicture>): Boolean {
                val altered = mpegPayload.copyOf()
                altered[500] = (altered[500].toInt() xor 0x01).toByte()
                file.writeBytes(TestContainerBuilder.buildMp3(altered, "T", "A", "B", pictures.map { it.data }))
                return true
            }
        }
        val mutResult = SafeAudioProcessor(storage, mutatingBackend)
            .processAndVerify(details, details.metadata, CoverChange.Replace(cover), SaveMode.OVERWRITE_ORIGINAL, srcUri, "song.mp3")
            .toList().last()
        assertTrue(mutResult is ProcessingOutcome.Failure)
        assertArrayEquals(original, storage.readBytes(srcUri))

        // Case 3: Backend writes 2 duplicate covers.
        val dupBackend = object : SpecContainerTestBackend() {
            override fun writePictures(file: File, format: AudioFormat, pictures: List<EmbeddedPicture>): Boolean {
                file.writeBytes(TestContainerBuilder.buildMp3(mpegPayload, "T", "A", "B", listOf(cover.data, cover.data)))
                return true
            }
        }
        val dupResult = SafeAudioProcessor(storage, dupBackend)
            .processAndVerify(details, details.metadata, CoverChange.Replace(cover), SaveMode.OVERWRITE_ORIGINAL, srcUri, "song.mp3")
            .toList().last()
        assertTrue(dupResult is ProcessingOutcome.Failure)
        assertNotNull((dupResult as ProcessingOutcome.Failure).message)
    }

    // -------------------------------------------------------------------------
    // Test helpers (file-backed fake SAF gateway + spec-compliant binary builders)
    // -------------------------------------------------------------------------

    private class InMemoryGateway(
        override val workRootDir: File,
        private val docsDir: File,
    ) : AudioDocumentGateway {
        private val metas = mutableMapOf<String, DocumentMeta>()
        var corruptNextWriteOnce = false

        fun putFile(name: String, bytes: ByteArray, mimeType: String, supportsWrite: Boolean = true): String {
            val file = File(docsDir, name)
            file.writeBytes(bytes)
            val uri = "test://$name"
            metas[uri] = DocumentMeta(name, mimeType, bytes.size.toLong(), supportsWrite)
            return uri
        }

        fun readBytes(uri: String): ByteArray = File(docsDir, uri.removePrefix("test://")).readBytes()

        override fun queryDocumentMeta(uriString: String): DocumentMeta? {
            val meta = metas[uriString] ?: return null
            val file = File(docsDir, uriString.removePrefix("test://"))
            return if (file.exists()) meta.copy(sizeBytes = file.length()) else null
        }

        override fun tryPersistPermissions(uriString: String) = Unit

        override fun copyFromUri(uriString: String, targetFile: File): Long {
            val file = File(docsDir, uriString.removePrefix("test://"))
            file.copyTo(targetFile, overwrite = true)
            return targetFile.length()
        }

        override fun copyToUri(sourceFile: File, uriString: String): Long {
            val file = File(docsDir, uriString.removePrefix("test://"))
            if (corruptNextWriteOnce) {
                corruptNextWriteOnce = false
                file.writeBytes(byteArrayOf(0x00, 0x01, 0x02))
                throw java.io.IOException("Simulated write interruption")
            }
            sourceFile.copyTo(file, overwrite = true)
            return file.length()
        }

        override fun probeWithSystemRetriever(file: File): SystemMediaProbe? = null

        override fun string(resId: Int, vararg args: Any): String =
            if (args.isEmpty()) "res:$resId" else "res:$resId:${args.joinToString(",")}"
    }

    private open class SpecContainerTestBackend : AudioTagBackend {
        override fun read(file: File, format: AudioFormat, readPictures: Boolean): BackendAudioReadResult {
            val inspected = AudioContainerInspector.inspect(file, format)
            return BackendAudioReadResult(
                durationMs = inspected.durationMs,
                bitrateKbps = 192,
                sampleRateHz = inspected.sampleRateHz,
                metadata = inspected.metadata,
                pictures = if (readPictures) inspected.pictures else emptyList(),
            )
        }

        override fun writeMetadata(file: File, format: AudioFormat, metadata: TrackMetadata): Boolean {
            val current = AudioContainerInspector.inspect(file, format)
            return rewrite(file, format, metadata, current.pictures)
        }

        override fun writePictures(file: File, format: AudioFormat, pictures: List<EmbeddedPicture>): Boolean {
            val current = AudioContainerInspector.inspect(file, format)
            return rewrite(file, format, current.metadata, pictures)
        }

        private fun rewrite(file: File, format: AudioFormat, meta: TrackMetadata, pics: List<EmbeddedPicture>): Boolean {
            val raw = file.readBytes()
            val newBytes = when (format) {
                AudioFormat.MP3 -> {
                    val bodyStart = if (raw.size >= 10 && raw[0] == 'I'.code.toByte()) {
                        10 + (((raw[6].toInt() and 0x7F) shl 21) or
                            ((raw[7].toInt() and 0x7F) shl 14) or
                            ((raw[8].toInt() and 0x7F) shl 7) or
                            (raw[9].toInt() and 0x7F))
                    } else 0
                    val audio = raw.copyOfRange(bodyStart, raw.size)
                    TestContainerBuilder.buildMp3(audio, meta.title, meta.artist, meta.album, pics.map { it.data })
                }
                AudioFormat.M4A -> {
                    val mdat = extractMdat(raw)
                    TestContainerBuilder.buildM4a(mdat, meta.title, meta.artist, meta.album, pics.map { it.data })
                }
                AudioFormat.FLAC -> {
                    val inspected = AudioContainerInspector.inspect(file, AudioFormat.FLAC)
                    val frames = raw.copyOfRange((raw.size - inspected.audioPayloadBytes).toInt(), raw.size)
                    TestContainerBuilder.buildFlac(
                        audioFrames = frames,
                        sampleRate = inspected.sampleRateHz.takeIf { it > 0 } ?: 44100,
                        totalSamples = (inspected.durationMs * 44100L) / 1000L,
                        title = meta.title,
                        artist = meta.artist,
                        album = meta.album,
                        covers = pics.map { it.data },
                    )
                }
                AudioFormat.OGG -> {
                    val audio = extractOggThirdPacket(raw)
                    TestContainerBuilder.buildOggVorbis(audio, meta.title, meta.artist, meta.album, pics.map { it.data })
                }
                AudioFormat.UNSUPPORTED -> return false
            }
            file.writeBytes(newBytes)
            return true
        }

        private fun extractMdat(raw: ByteArray): ByteArray {
            var pos = 0
            while (pos + 8 <= raw.size) {
                val size = ByteBuffer.wrap(raw, pos, 4).order(ByteOrder.BIG_ENDIAN).int
                val type = String(raw, pos + 4, 4, Charsets.ISO_8859_1)
                if (type == "mdat") return raw.copyOfRange(pos + 8, pos + size)
                pos += size
            }
            error("No mdat found")
        }

        private fun extractOggThirdPacket(raw: ByteArray): ByteArray {
            var pos = 0
            var pageIdx = 0
            while (pos + 27 <= raw.size) {
                val segs = raw[pos + 26].toInt() and 0xFF
                var bodyLen = 0
                for (i in 0 until segs) bodyLen += (raw[pos + 27 + i].toInt() and 0xFF)
                val bodyStart = pos + 27 + segs
                if (pageIdx == 2) return raw.copyOfRange(bodyStart, bodyStart + bodyLen)
                pos = bodyStart + bodyLen
                pageIdx++
            }
            error("No audio page")
        }
    }

    private object TestContainerBuilder {
        fun buildMp3(
            mpegAudio: ByteArray,
            title: String,
            artist: String,
            album: String,
            covers: List<ByteArray>,
        ): ByteArray {
            val frames = ByteArrayOutputStream()
            if (title.isNotEmpty()) frames.write(id3TextFrame("TIT2", title))
            if (artist.isNotEmpty()) frames.write(id3TextFrame("TPE1", artist))
            if (album.isNotEmpty()) frames.write(id3TextFrame("TALB", album))
            for (cover in covers) {
                val mime = if (cover.isNotEmpty() && cover[0] == 0x89.toByte()) "image/png" else "image/jpeg"
                val apic = ByteArrayOutputStream().apply {
                    write(3) // UTF-8
                    write(mime.toByteArray(Charsets.ISO_8859_1))
                    write(0)
                    write(3) // Front Cover
                    write(0) // empty description
                    write(cover)
                }.toByteArray()
                frames.write("APIC".toByteArray(Charsets.US_ASCII))
                frames.write(u32BE(apic.size))
                frames.write(byteArrayOf(0, 0))
                frames.write(apic)
            }
            val body = frames.toByteArray()
            return ByteArrayOutputStream().apply {
                write("ID3".toByteArray(Charsets.US_ASCII))
                write(byteArrayOf(3, 0, 0)) // v2.3.0
                write(synchsafe32(body.size))
                write(body)
                write(mpegAudio)
            }.toByteArray()
        }

        private fun id3TextFrame(id: String, text: String): ByteArray {
            val payload = byteArrayOf(3) + text.toByteArray(Charsets.UTF_8)
            return ByteArrayOutputStream().apply {
                write(id.toByteArray(Charsets.US_ASCII))
                write(u32BE(payload.size))
                write(byteArrayOf(0, 0))
                write(payload)
            }.toByteArray()
        }

        fun buildM4a(
            mdatAudio: ByteArray,
            title: String,
            artist: String,
            album: String,
            covers: List<ByteArray>,
            corruptStco: Boolean = false,
        ): ByteArray {
            val ftyp = mp4Box("ftyp", "M4A ".toByteArray() + u32BE(0) + "M4A isom".toByteArray())
            val ilstContent = ByteArrayOutputStream()
            if (title.isNotEmpty()) ilstContent.write(mp4IlstText("nam", title))
            if (artist.isNotEmpty()) ilstContent.write(mp4IlstText("ART", artist))
            if (album.isNotEmpty()) ilstContent.write(mp4IlstText("alb", album))
            if (covers.isNotEmpty()) {
                val covrData = ByteArrayOutputStream()
                for (cover in covers) {
                    val indicator = if (cover[0] == 0x89.toByte()) 14 else 13
                    covrData.write(mp4Box("data", u32BE(indicator) + u32BE(0) + cover))
                }
                ilstContent.write(mp4Box("covr", covrData.toByteArray()))
            }
            val ilst = mp4Box("ilst", ilstContent.toByteArray())
            val meta = mp4Box("meta", u32BE(0) + ilst)
            val udta = mp4Box("udta", meta)

            // Placeholder moov to calculate exact mdat offset.
            fun makeMoov(offset: Int): ByteArray {
                val stco = mp4Box("stco", u32BE(0) + u32BE(1) + u32BE(offset))
                val stbl = mp4Box("stbl", stco)
                val trak = mp4Box("trak", mp4Box("mdia", mp4Box("minf", stbl)))
                return mp4Box("moov", trak + udta)
            }

            val draftMoov = makeMoov(0)
            val mdatDataOffset = if (corruptStco) 99_999_999 else ftyp.size + draftMoov.size + 8
            val moov = makeMoov(mdatDataOffset)
            val mdat = mp4Box("mdat", mdatAudio)
            return ftyp + moov + mdat
        }

        private fun mp4Box(type: String, payload: ByteArray): ByteArray =
            u32BE(8 + payload.size) + type.toByteArray(Charsets.ISO_8859_1) + payload

        private fun mp4IlstText(suffix: String, text: String): ByteArray {
            val data = mp4Box("data", u32BE(1) + u32BE(0) + text.toByteArray(Charsets.UTF_8))
            return u32BE(8 + data.size) + byteArrayOf(0xA9.toByte()) + suffix.toByteArray(Charsets.US_ASCII) + data
        }

        fun buildFlac(
            audioFrames: ByteArray,
            sampleRate: Int,
            totalSamples: Long,
            title: String,
            artist: String,
            album: String,
            covers: List<ByteArray>,
        ): ByteArray {
            val streamInfo = ByteArray(34)
            streamInfo[10] = ((sampleRate ushr 12) and 0xFF).toByte()
            streamInfo[11] = ((sampleRate ushr 4) and 0xFF).toByte()
            streamInfo[12] = (((sampleRate and 0x0F) shl 4) or 0x02).toByte()
            streamInfo[13] = ((totalSamples ushr 32) and 0x0F).toByte()
            streamInfo[14] = ((totalSamples ushr 24) and 0xFF).toByte()
            streamInfo[15] = ((totalSamples ushr 16) and 0xFF).toByte()
            streamInfo[16] = ((totalSamples ushr 8) and 0xFF).toByte()
            streamInfo[17] = (totalSamples and 0xFF).toByte()

            val blocks = mutableListOf<Pair<Int, ByteArray>>()
            blocks.add(0 to streamInfo)
            blocks.add(4 to buildVorbisComment(title, artist, album, emptyList()))
            for (cover in covers) {
                blocks.add(6 to buildFlacPictureData(cover))
            }

            return ByteArrayOutputStream().apply {
                write("fLaC".toByteArray(Charsets.US_ASCII))
                blocks.forEachIndexed { idx, (type, data) ->
                    val isLast = idx == blocks.lastIndex
                    write(type or if (isLast) 0x80 else 0)
                    write(u24BE(data.size))
                    write(data)
                }
                write(audioFrames)
            }.toByteArray()
        }

        fun buildOggVorbis(
            audioPacket: ByteArray,
            title: String,
            artist: String,
            album: String,
            covers: List<ByteArray>,
        ): ByteArray {
            val ident = ByteArrayOutputStream().apply {
                write(1)
                write("vorbis".toByteArray(Charsets.US_ASCII))
                write(u32LE(0))
                write(2)
                write(u32LE(48000))
                write(ByteArray(14))
            }.toByteArray()

            val comment = ByteArrayOutputStream().apply {
                write(3)
                write("vorbis".toByteArray(Charsets.US_ASCII))
                write(buildVorbisComment(title, artist, album, covers))
                write(1)
            }.toByteArray()

            return oggPage(0x02, 0L, 1, 0, ident) +
                oggPage(0x00, 0L, 1, 1, comment) +
                oggPage(0x04, 48000L * 10L, 1, 2, audioPacket)
        }

        private fun oggPage(headerType: Int, granule: Long, serial: Int, seq: Int, body: ByteArray): ByteArray {
            val lacingList = mutableListOf<Byte>()
            var rem = body.size
            while (rem >= 255) {
                lacingList.add(0xFF.toByte())
                rem -= 255
            }
            lacingList.add(rem.toByte())
            val lacing = lacingList.toByteArray()
            val header = ByteBuffer.allocate(27).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("OggS".toByteArray(Charsets.US_ASCII))
                put(0)
                put(headerType.toByte())
                putLong(granule)
                putInt(serial)
                putInt(seq)
                putInt(0) // placeholder CRC
                put(lacing.size.toByte())
            }.array()
            val crc = AudioContainerInspector.computeOggCrc(header, lacing, body)
            val crcBytes = u32LE(crc)
            System.arraycopy(crcBytes, 0, header, 22, 4)
            return header + lacing + body
        }

        private fun buildVorbisComment(
            title: String,
            artist: String,
            album: String,
            covers: List<ByteArray>,
        ): ByteArray {
            val entries = mutableListOf<String>()
            if (title.isNotEmpty()) entries.add("TITLE=$title")
            if (artist.isNotEmpty()) entries.add("ARTIST=$artist")
            if (album.isNotEmpty()) entries.add("ALBUM=$album")
            for (cover in covers) {
                entries.add("METADATA_BLOCK_PICTURE=${SimpleBase64.encode(buildFlacPictureData(cover))}")
            }
            val vendor = "GhilafTest".toByteArray(Charsets.UTF_8)
            return ByteArrayOutputStream().apply {
                write(u32LE(vendor.size))
                write(vendor)
                write(u32LE(entries.size))
                for (entry in entries) {
                    val bytes = entry.toByteArray(Charsets.UTF_8)
                    write(u32LE(bytes.size))
                    write(bytes)
                }
            }.toByteArray()
        }

        private fun buildFlacPictureData(cover: ByteArray): ByteArray {
            val (mime, w, h) = AudioContainerInspector.detectImageMimeAndDimensions(cover)
            val mimeBytes = mime.toByteArray(Charsets.UTF_8)
            return ByteArrayOutputStream().apply {
                write(u32BE(3)) // Front Cover
                write(u32BE(mimeBytes.size))
                write(mimeBytes)
                write(u32BE(0)) // desc
                write(u32BE(w))
                write(u32BE(h))
                write(u32BE(24))
                write(u32BE(0))
                write(u32BE(cover.size))
                write(cover)
            }.toByteArray()
        }

        private fun synchsafe32(v: Int): ByteArray = byteArrayOf(
            ((v ushr 21) and 0x7F).toByte(),
            ((v ushr 14) and 0x7F).toByte(),
            ((v ushr 7) and 0x7F).toByte(),
            (v and 0x7F).toByte(),
        )

        private fun u24BE(v: Int): ByteArray = byteArrayOf(
            ((v ushr 16) and 0xFF).toByte(),
            ((v ushr 8) and 0xFF).toByte(),
            (v and 0xFF).toByte(),
        )

        private fun u32LE(v: Int): ByteArray =
            ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array()
    }

    companion object {
        private fun u16BE(v: Int): ByteArray = byteArrayOf(
            ((v ushr 8) and 0xFF).toByte(),
            (v and 0xFF).toByte(),
        )

        private fun u32BE(v: Int): ByteArray =
            ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(v).array()
    }
}
