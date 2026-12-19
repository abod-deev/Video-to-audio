package com.example.video

import com.example.domain.model.CoverImageFormat
import com.example.domain.model.CoverJpegQuality
import com.example.domain.model.CoverOutputSize
import com.example.domain.model.TrackMetadata
import com.example.video.data.AttachedPicStreamCandidate
import com.example.video.data.ExtractionRequest
import com.example.video.data.buildFfmpegArguments
import com.example.video.data.detectEmbeddedArtworkExtension
import com.example.video.data.findAttachedPictureStream
import com.example.video.data.resolveInitialArtworkSelection
import com.example.video.model.AudioSizeEstimator
import com.example.video.model.ConversionItemStatus
import com.example.video.model.EstimatedAudioSize
import com.example.video.model.ExtractionMode
import com.example.video.model.M4A_TARGET_BITRATE_KBPS
import com.example.video.model.M4aBitrate
import com.example.video.model.Mp3Bitrate
import com.example.video.model.OriginalArtworkOrigin
import com.example.video.model.OutputAudioFormat
import com.example.video.model.VideoCoverConfig
import com.example.video.model.VideoCoverSource
import com.example.video.model.VideoQueueItem
import com.example.video.model.isLossyAudioCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class VideoFixesUnitTest {

    @Test
    fun findAttachedPictureStream_ignoresRegularVideoAndReturnsAttachedPicOnly() {
        val streams = listOf(
            AttachedPicStreamCandidate(index = 0, type = "video", codec = "h264", isAttachedPic = false),
            AttachedPicStreamCandidate(index = 1, type = "audio", codec = "aac", isAttachedPic = false),
            AttachedPicStreamCandidate(index = 2, type = "audio", codec = "mp3", isAttachedPic = true),
            AttachedPicStreamCandidate(index = 3, type = "video", codec = "mjpeg", isAttachedPic = true),
        )
        val found = findAttachedPictureStream(streams)
        assertNotNull(found)
        assertEquals(3, found!!.index)
        assertEquals("mjpeg", found.codec)

        val noCover = listOf(
            AttachedPicStreamCandidate(index = 0, type = "video", codec = "h264", isAttachedPic = false),
            AttachedPicStreamCandidate(index = 1, type = "audio", codec = "aac", isAttachedPic = false),
        )
        assertNull(findAttachedPictureStream(noCover))
    }

    @Test
    fun detectEmbeddedArtworkExtension_identifiesJpegPngWebpAndRejectsUnknown() {
        assertEquals("jpg", detectEmbeddedArtworkExtension(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        assertEquals(
            "png",
            detectEmbeddedArtworkExtension(
                byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A),
            ),
        )
        assertEquals(
            "webp",
            detectEmbeddedArtworkExtension("RIFF1234WEBP".toByteArray(Charsets.US_ASCII)),
        )
        assertNull(detectEmbeddedArtworkExtension("NOT_AN_IMAGE".toByteArray(Charsets.US_ASCII)))
        assertNull(detectEmbeddedArtworkExtension(byteArrayOf()))
    }

    @Test
    fun resolveInitialArtworkSelection_enforcesStrictThreeTierPriority() {
        assertEquals(
            "/tmp/embedded.png" to OriginalArtworkOrigin.EMBEDDED,
            resolveInitialArtworkSelection("/tmp/embedded.png", "/tmp/sys.jpg"),
        )
        assertEquals(
            "/tmp/sys.jpg" to OriginalArtworkOrigin.SYSTEM,
            resolveInitialArtworkSelection(null, "/tmp/sys.jpg"),
        )
        assertEquals(
            null to OriginalArtworkOrigin.NONE,
            resolveInitialArtworkSelection(null, null),
        )
        assertEquals(
            null to OriginalArtworkOrigin.NONE,
            resolveInitialArtworkSelection("   ", ""),
        )
    }

    @Test
    fun activePreviewPath_returnsNullWhenOriginalThumbnailMissing() {
        val item = sampleItem(
            originalThumbnailPath = null,
            artworkOrigin = OriginalArtworkOrigin.NONE,
            coverConfig = VideoCoverConfig(source = VideoCoverSource.OriginalThumbnail),
        )
        assertNull(item.activePreviewPath)
    }

    @Test
    fun buildFfmpegArguments_mp3_stripsVideoAndUsesStrictAudioMapping() {
        val req128 = sampleRequest(OutputAudioFormat.MP3, Mp3Bitrate.K128, useStreamCopy = false)
        val args128 = buildFfmpegArguments(req128, "saf://123").toList()
        assertStrictAudioOnlyArgs(args128)
        assertOptionValue(args128, "-c:a", "libmp3lame")
        assertOptionValue(args128, "-b:a", "128k")
        assertOptionValue(args128, "-write_xing", "1")
        assertOptionValue(args128, "-f", "mp3")

        val req320 = sampleRequest(OutputAudioFormat.MP3, Mp3Bitrate.K320, useStreamCopy = false)
        val args320 = buildFfmpegArguments(req320, "saf://123").toList()
        assertOptionValue(args320, "-b:a", "320k")
        assertOptionValue(args320, "-f", "mp3")
    }

    @Test
    fun buildFfmpegArguments_m4a_flac_streamCopy_andTrimmed() {
        val m4aArgs = buildFfmpegArguments(
            sampleRequest(OutputAudioFormat.M4A, useStreamCopy = false),
            "saf://m4a",
        ).toList()
        assertStrictAudioOnlyArgs(m4aArgs)
        assertOptionValue(m4aArgs, "-c:a", "aac")
        assertOptionValue(m4aArgs, "-b:a", "${M4A_TARGET_BITRATE_KBPS}k")
        assertOptionValue(m4aArgs, "-f", "ipod")

        val flacArgs = buildFfmpegArguments(
            sampleRequest(OutputAudioFormat.FLAC, useStreamCopy = false),
            "saf://flac",
        ).toList()
        assertStrictAudioOnlyArgs(flacArgs)
        assertOptionValue(flacArgs, "-c:a", "flac")
        assertOptionValue(flacArgs, "-f", "flac")

        val copyArgs = buildFfmpegArguments(
            sampleRequest(OutputAudioFormat.M4A, useStreamCopy = true, isTrimmed = true, trimStartMs = 5_000L, trimEndMs = 20_000L),
            "saf://copy",
        ).toList()
        assertStrictAudioOnlyArgs(copyArgs)
        assertOptionValue(copyArgs, "-c:a", "copy")
        assertOptionValue(copyArgs, "-f", "ipod")
        assertOptionValue(copyArgs, "-ss", "5.000")
        assertOptionValue(copyArgs, "-t", "15.000")
    }

    @Test
    fun audioSizeEstimator_mp3ScalesMonotonicallyWithBitrate() {
        val sizes = Mp3Bitrate.entries.map { br ->
            val est = AudioSizeEstimator.estimate(
                durationMs = 180_000L,
                outputFormat = OutputAudioFormat.MP3,
                mp3Bitrate = br,
                useStreamCopy = false,
                sourceAudioBitrateKbps = 128,
                sampleRateHz = 44_100,
                channels = 2,
                coverConfig = VideoCoverConfig(source = VideoCoverSource.None),
                originalThumbnailPath = null,
            ) as EstimatedAudioSize.ExactEstimate
            assertFalse(est.isStreamCopy)
            assertEquals(br.kbps, est.targetBitrateKbps)
            est.estimatedBytes
        }
        assertTrue(sizes[0] < sizes[1])
        assertTrue(sizes[1] < sizes[2])
        assertTrue(sizes[2] < sizes[3])
    }

    @Test
    fun audioSizeEstimator_m4aUsesSharedTargetBitrateAndFlacReturnsRange() {
        val m4a = AudioSizeEstimator.estimate(
            durationMs = 120_000L,
            outputFormat = OutputAudioFormat.M4A,
            mp3Bitrate = Mp3Bitrate.K128,
            useStreamCopy = false,
            sourceAudioBitrateKbps = 64,
            sampleRateHz = 48_000,
            channels = 2,
            coverConfig = VideoCoverConfig(source = VideoCoverSource.None),
            originalThumbnailPath = null,
        ) as EstimatedAudioSize.ExactEstimate
        assertEquals(M4A_TARGET_BITRATE_KBPS, m4a.targetBitrateKbps)

        val flac = AudioSizeEstimator.estimate(
            durationMs = 120_000L,
            outputFormat = OutputAudioFormat.FLAC,
            mp3Bitrate = Mp3Bitrate.K192,
            useStreamCopy = false,
            sourceAudioBitrateKbps = 128,
            sampleRateHz = 44_100,
            channels = 2,
            coverConfig = VideoCoverConfig(source = VideoCoverSource.None),
            originalThumbnailPath = null,
        ) as EstimatedAudioSize.VariableRange
        assertTrue(flac.minBytes > 0L)
        assertTrue(flac.maxBytes > flac.minBytes)
    }

    @Test
    fun audioSizeEstimator_trimmingAndCoverAndStreamCopyAndUnknownWorkAccurately() {
        val full = AudioSizeEstimator.estimate(
            durationMs = 100_000L,
            outputFormat = OutputAudioFormat.MP3,
            mp3Bitrate = Mp3Bitrate.K192,
            useStreamCopy = false,
            sourceAudioBitrateKbps = 192,
            sampleRateHz = 44_100,
            channels = 2,
            coverConfig = VideoCoverConfig(source = VideoCoverSource.None),
            originalThumbnailPath = null,
        ) as EstimatedAudioSize.ExactEstimate
        val half = AudioSizeEstimator.estimate(
            durationMs = 50_000L,
            outputFormat = OutputAudioFormat.MP3,
            mp3Bitrate = Mp3Bitrate.K192,
            useStreamCopy = false,
            sourceAudioBitrateKbps = 192,
            sampleRateHz = 44_100,
            channels = 2,
            coverConfig = VideoCoverConfig(source = VideoCoverSource.None),
            originalThumbnailPath = null,
        ) as EstimatedAudioSize.ExactEstimate
        assertTrue(half.audioBytes < full.audioBytes)

        val withCover = AudioSizeEstimator.estimate(
            durationMs = 50_000L,
            outputFormat = OutputAudioFormat.MP3,
            mp3Bitrate = Mp3Bitrate.K192,
            useStreamCopy = false,
            sourceAudioBitrateKbps = 192,
            sampleRateHz = 44_100,
            channels = 2,
            coverConfig = VideoCoverConfig(
                source = VideoCoverSource.OriginalThumbnail,
                rawCoverFilePath = "/fake/cover.jpg",
                croppedSizeBytes = 150_000,
                outputFormat = CoverImageFormat.JPEG,
            ),
            originalThumbnailPath = "/fake/cover.jpg",
        ) as EstimatedAudioSize.ExactEstimate
        assertEquals(150_000L, withCover.coverBytes)
        assertEquals(half.audioBytes + 150_000L, withCover.estimatedBytes)

        // Stream copy relies strictly on audio bitrate, NOT video file size.
        val hugeVideoItem = sampleItem(
            sizeBytes = 500_000_000L,
            durationMs = 60_000L,
            audioBitrateKbps = 128,
            outputFormat = OutputAudioFormat.M4A,
            extractionMode = ExtractionMode.STREAM_COPY,
        )
        val copyEst = AudioSizeEstimator.estimate(hugeVideoItem) as EstimatedAudioSize.ExactEstimate
        assertTrue(copyEst.isStreamCopy)
        assertEquals(128, copyEst.targetBitrateKbps)
        assertTrue(copyEst.estimatedBytes < 2_000_000L) // ~1 MB, nowhere near 500 MB video!

        // Unknown when stream copy has no probed bitrate or duration <= 0.
        val unknownBitrate = AudioSizeEstimator.estimate(
            sampleItem(
                audioBitrateKbps = 0,
                outputFormat = OutputAudioFormat.M4A,
                extractionMode = ExtractionMode.STREAM_COPY,
            ),
        )
        assertTrue(unknownBitrate is EstimatedAudioSize.Unknown)

        val zeroDuration = AudioSizeEstimator.estimate(
            sampleItem(durationMs = 0L),
        )
        assertTrue(zeroDuration is EstimatedAudioSize.Unknown)
    }

    @Test
    fun audioSizeEstimator_estimateBatchExcludesCompletedAndNoAudioItems() {
        val activeMp3 = sampleItem(id = "a", durationMs = 60_000L, outputFormat = OutputAudioFormat.MP3)
        val completedItem = sampleItem(id = "b", durationMs = 60_000L, status = ConversionItemStatus.COMPLETED)
        val silentItem = sampleItem(id = "c", durationMs = 60_000L, hasAudioTrack = false)

        val single = AudioSizeEstimator.estimate(activeMp3) as EstimatedAudioSize.ExactEstimate
        val batch = AudioSizeEstimator.estimateBatch(listOf(activeMp3, completedItem, silentItem))
        assertEquals(single.estimatedBytes, batch.minTotalBytes)
        assertEquals(single.estimatedBytes, batch.maxTotalBytes)
        assertFalse(batch.hasVariableOrUnknown)

        val flac = sampleItem(id = "d", durationMs = 60_000L, outputFormat = OutputAudioFormat.FLAC)
        val mixed = AudioSizeEstimator.estimateBatch(listOf(activeMp3, flac))
        assertTrue(mixed.hasVariableOrUnknown)
        assertTrue(mixed.maxTotalBytes > mixed.minTotalBytes)
    }

    @Test
    fun m4aBitrates_driveFfmpegArgsAndSizeEstimatorMonotonically() {
        val sizes = M4aBitrate.entries.map { br ->
            val args = buildFfmpegArguments(
                sampleRequest(OutputAudioFormat.M4A, m4aBitrate = br, useStreamCopy = false),
                "saf://m4a",
            ).toList()
            assertOptionValue(args, "-c:a", "aac")
            assertOptionValue(args, "-b:a", "${br.kbps}k")
            val est = AudioSizeEstimator.estimate(
                durationMs = 120_000L,
                outputFormat = OutputAudioFormat.M4A,
                mp3Bitrate = Mp3Bitrate.K192,
                m4aBitrate = br,
                useStreamCopy = false,
                sourceAudioBitrateKbps = 128,
                sampleRateHz = 48_000,
                channels = 2,
                coverConfig = VideoCoverConfig(source = VideoCoverSource.None),
                originalThumbnailPath = null,
            ) as EstimatedAudioSize.ExactEstimate
            assertEquals(br.kbps, est.targetBitrateKbps)
            est.estimatedBytes
        }
        assertTrue(sizes[0] < sizes[1])
        assertTrue(sizes[1] < sizes[2])
    }

    @Test
    fun lossyToFlacAndQualityDefaults_areAccurate() {
        assertEquals(CoverOutputSize.ORIGINAL, CoverOutputSize.DEFAULT)
        assertEquals(85, CoverJpegQuality.DEFAULT.percent)
        assertEquals(CoverOutputSize.ORIGINAL, VideoCoverConfig().outputSize)
        assertEquals(85, VideoCoverConfig().jpegQuality)

        assertTrue(isLossyAudioCodec("aac"))
        assertTrue(isLossyAudioCodec("mp3"))
        assertFalse(isLossyAudioCodec("flac"))
        assertFalse(isLossyAudioCodec("pcm"))

        val aacToFlac = sampleItem(outputFormat = OutputAudioFormat.FLAC, extractionMode = ExtractionMode.STREAM_COPY)
        assertTrue(aacToFlac.isLossyToFlac)

        val flacCopy = sampleItem(
            outputFormat = OutputAudioFormat.FLAC,
            extractionMode = ExtractionMode.STREAM_COPY,
        ).copy(audioCodec = "flac", audioMimeType = "audio/flac")
        assertFalse(flacCopy.isLossyToFlac)

        val defaultModeItem = VideoQueueItem(
            id = "def",
            sourceUriString = "content://def",
            sourceDisplayName = "def.mp4",
            containerExt = "mp4",
            sizeBytes = 1000L,
            durationMs = 1000L,
            width = 1280,
            height = 720,
            audioCodec = "aac",
            audioMimeType = "audio/mp4a-latm",
            audioSampleRateHz = 44_100,
            audioChannels = 2,
            hasAudioTrack = true,
            originalThumbnailPath = null,
            outputFileName = "def",
            metadata = TrackMetadata("", "", ""),
        )
        assertEquals(ExtractionMode.STREAM_COPY, defaultModeItem.extractionMode)
    }

    private fun assertStrictAudioOnlyArgs(args: List<String>) {
        assertTrue("Expected -vn in $args", args.contains("-vn"))
        assertTrue("Expected -sn in $args", args.contains("-sn"))
        assertTrue("Expected -dn in $args", args.contains("-dn"))
        assertOptionValue(args, "-map", "0:a:0")
        assertOptionValue(args, "-map_metadata", "-1")
        assertOptionValue(args, "-map_chapters", "-1")
    }

    private fun assertOptionValue(args: List<String>, flag: String, expected: String) {
        val idx = args.indexOf(flag)
        assertTrue("Missing flag $flag in $args", idx >= 0 && idx + 1 < args.size)
        assertEquals("Unexpected value for $flag in $args", expected, args[idx + 1])
    }

    private fun sampleRequest(
        format: OutputAudioFormat,
        bitrate: Mp3Bitrate = Mp3Bitrate.K192,
        m4aBitrate: M4aBitrate = M4aBitrate.K192,
        useStreamCopy: Boolean = false,
        isTrimmed: Boolean = false,
        trimStartMs: Long = 0L,
        trimEndMs: Long = 60_000L,
    ) = ExtractionRequest(
        sourceUriString = "content://example/video.mp4",
        sourceContainerExt = "mp4",
        sourceAudioMime = "audio/mp4a-latm",
        sourceAudioChannels = 2,
        sourceDurationMs = 60_000L,
        trimStartMs = trimStartMs,
        trimEndMs = trimEndMs,
        isTrimmed = isTrimmed,
        outputFormat = format,
        mp3Bitrate = bitrate,
        m4aBitrate = m4aBitrate,
        useStreamCopy = useStreamCopy,
        destinationFile = File("/tmp/out.${format.extension}"),
    )

    private fun sampleItem(
        id: String = "v1",
        sizeBytes: Long = 50_000_000L,
        durationMs: Long = 60_000L,
        hasAudioTrack: Boolean = true,
        originalThumbnailPath: String? = null,
        artworkOrigin: OriginalArtworkOrigin = OriginalArtworkOrigin.NONE,
        audioBitrateKbps: Int = 192,
        outputFormat: OutputAudioFormat = OutputAudioFormat.MP3,
        mp3Bitrate: Mp3Bitrate = Mp3Bitrate.K192,
        extractionMode: ExtractionMode = ExtractionMode.RE_ENCODE,
        coverConfig: VideoCoverConfig = VideoCoverConfig(source = VideoCoverSource.None),
        status: ConversionItemStatus = ConversionItemStatus.QUEUED,
    ) = VideoQueueItem(
        id = id,
        sourceUriString = "content://example/$id.mp4",
        sourceDisplayName = "$id.mp4",
        containerExt = "mp4",
        sizeBytes = sizeBytes,
        durationMs = durationMs,
        width = 1920,
        height = 1080,
        audioCodec = "aac",
        audioMimeType = "audio/mp4a-latm",
        audioSampleRateHz = 44_100,
        audioChannels = 2,
        hasAudioTrack = hasAudioTrack,
        originalThumbnailPath = originalThumbnailPath,
        outputFileName = id,
        metadata = TrackMetadata("Title", "Artist", "Album"),
        outputFormat = outputFormat,
        mp3Bitrate = mp3Bitrate,
        extractionMode = extractionMode,
        coverConfig = coverConfig,
        status = status,
        originalArtworkOrigin = artworkOrigin,
        audioBitrateKbps = audioBitrateKbps,
    )
}
