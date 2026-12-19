package com.example.video

import com.example.data.audio.AudioContainerInspector
import com.example.data.audio.AudioTagBackend
import com.example.data.audio.BackendAudioReadResult
import com.example.data.local.ProcessedFileEntity
import com.example.domain.model.AudioFormat
import com.example.domain.model.EmbeddedPicture
import com.example.domain.model.TrackMetadata
import com.example.video.data.AudioExtractionEngine
import com.example.video.data.AudioPlayabilityVerifier
import com.example.video.data.ExtractionCancelledException
import com.example.video.data.ExtractionRequest
import com.example.video.data.ExtractionResult
import com.example.video.data.OutputStorageGateway
import com.example.video.data.PlayabilityCheckResult
import com.example.video.data.SavedOutputFile
import com.example.video.data.VideoCoverEncoder
import com.example.video.data.VideoStringProvider
import com.example.video.data.VideoToAudioCoordinator
import com.example.video.model.ConversionItemStatus
import com.example.video.model.ExtractionMode
import com.example.video.model.Mp3Bitrate
import com.example.video.model.OutputAudioFormat
import com.example.video.model.SaveFolderConfig
import com.example.video.model.VideoCoverConfig
import com.example.video.model.VideoCoverSource
import com.example.video.model.VideoQueueItem
import com.example.video.model.isCodecCompatibleForStreamCopy
import com.example.video.model.sanitizeOutputFileBase
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

class VideoToAudioCoordinatorTest {

    private lateinit var tempRoot: File
    private lateinit var workDir: File
    private lateinit var resultsThumbDir: File
    private lateinit var savedDir: File

    private val originalThumbJpeg = fakeJpegBytes(width = 640, height = 360, seed = 0x11)
    private val galleryImagePng = fakePngBytes(width = 1000, height = 1000, seed = 0x22)
    private val alternateFrameJpeg = fakeJpegBytes(width = 1280, height = 720, seed = 0x33)

    @Before
    fun setUp() {
        tempRoot = File(System.getProperty("java.io.tmpdir"), "ghilaf_v2a_${UUID.randomUUID()}")
        workDir = File(tempRoot, "work").apply { mkdirs() }
        resultsThumbDir = File(tempRoot, "results").apply { mkdirs() }
        savedDir = File(tempRoot, "saved").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        tempRoot.deleteRecursively()
    }

    @Test
    fun mp4WithOriginalThumbnail_convertsToMp3_embedsAndVerifiesApicCover() = runBlocking {
        val thumbFile = File(tempRoot, "orig_thumb.jpg").apply { writeBytes(originalThumbJpeg) }
        val storage = DiskOutputStorageGateway(savedDir)
        val backend = BinaryContainerTagBackend()
        val recorded = mutableListOf<ProcessedFileEntity>()
        val engine = FakeExtractionEngine()

        val coordinator = createCoordinator(
            engine = engine,
            backend = backend,
            storage = storage,
            coverEncoder = FilePassThroughCoverEncoder(),
            onRecord = { entity, _ -> recorded.add(entity) },
        )

        val item = sampleMp4Item(
            id = "v1",
            displayName = "concert_clip.mp4",
            outputFileName = "concert_clip",
            originalThumbnailPath = thumbFile.absolutePath,
            coverConfig = VideoCoverConfig(
                source = VideoCoverSource.OriginalThumbnail,
                rawCoverFilePath = thumbFile.absolutePath,
            ),
            outputFormat = OutputAudioFormat.MP3,
            mp3Bitrate = Mp3Bitrate.K192,
        )
        coordinator.addItems(listOf(item))
        coordinator.startBatch()!!.join()

        val state = coordinator.batchState.value
        assertFalse(state.isRunning)
        assertTrue(state.failures.isEmpty())
        assertEquals(1, state.results.size)

        val result = state.results.first()
        assertEquals("concert_clip.mp3", result.displayName)
        assertEquals(OutputAudioFormat.MP3, result.format)
        assertFalse(result.usedStreamCopy)
        assertTrue(result.isPlayableVerified)
        assertTrue(result.isMetadataVerified)
        assertEquals(1, result.embeddedPictureCount)
        assertEquals(12_000L, result.durationMs)
        assertNotNull(result.coverPreviewPath)
        assertTrue(File(result.coverPreviewPath!!).exists())
        val cmp = requireNotNull(result.qualityComparison)
        assertFalse(cmp.usedStreamCopy)
        assertTrue(cmp.lossyReencodeOccurred)
        assertFalse(cmp.hasVideoTrack)
        assertTrue(cmp.isPlayable)
        assertEquals("aac", cmp.sourceCodec)
        assertEquals("mp3", cmp.outputCodec)

        // Independently re-read the saved MP3 file via AudioContainerInspector.
        val savedFile = storage.fileFor(result.outputUriString)!!
        assertTrue(savedFile.exists())
        val inspected = AudioContainerInspector.inspect(savedFile, AudioFormat.MP3)
        assertNull(inspected.structuralError)
        assertEquals(1, inspected.pictures.size)
        assertArrayEquals(originalThumbJpeg, inspected.pictures.first().data)
        assertEquals("حفلة مباشرة", inspected.metadata.title)
        assertEquals("الفنان التجريبي", inspected.metadata.artist)
        assertEquals("ألبوم الاختبار", inspected.metadata.album)

        // Recorded in existing Room history schema.
        assertEquals(1, recorded.size)
        assertTrue(recorded.first().verified)
        assertEquals(1, recorded.first().embeddedPictureCount)

        // Temporary working files cleaned up.
        assertTrue(workDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun mp4WithGalleryImage_embedsGalleryBytesInsteadOfThumbnail() = runBlocking {
        val thumbFile = File(tempRoot, "orig_thumb.jpg").apply { writeBytes(originalThumbJpeg) }
        val galleryFile = File(tempRoot, "gallery.png").apply { writeBytes(galleryImagePng) }
        val storage = DiskOutputStorageGateway(savedDir)
        val coordinator = createCoordinator(
            engine = FakeExtractionEngine(),
            backend = BinaryContainerTagBackend(),
            storage = storage,
            coverEncoder = FilePassThroughCoverEncoder(),
        )

        coordinator.addItems(
            listOf(
                sampleMp4Item(
                    id = "v_gallery",
                    originalThumbnailPath = thumbFile.absolutePath,
                    coverConfig = VideoCoverConfig(
                        source = VideoCoverSource.GalleryImage("content://media/picker/1"),
                        rawCoverFilePath = galleryFile.absolutePath,
                    ),
                ),
            ),
        )
        coordinator.startBatch()!!.join()

        val result = coordinator.batchState.value.results.single()
        val inspected = AudioContainerInspector.inspect(storage.fileFor(result.outputUriString)!!, AudioFormat.MP3)
        assertEquals(1, inspected.pictures.size)
        assertEquals("image/png", inspected.pictures.first().mimeType)
        assertArrayEquals(galleryImagePng, inspected.pictures.first().data)
    }

    @Test
    fun mp4WithDifferentVideoFrame_embedsPickedFrameBytes() = runBlocking {
        val thumbFile = File(tempRoot, "orig_thumb.jpg").apply { writeBytes(originalThumbJpeg) }
        val frameFile = File(tempRoot, "frame_4500.jpg").apply { writeBytes(alternateFrameJpeg) }
        val storage = DiskOutputStorageGateway(savedDir)
        val coordinator = createCoordinator(
            engine = FakeExtractionEngine(),
            backend = BinaryContainerTagBackend(),
            storage = storage,
            coverEncoder = FilePassThroughCoverEncoder(),
        )

        coordinator.addItems(
            listOf(
                sampleMp4Item(
                    id = "v_frame",
                    originalThumbnailPath = thumbFile.absolutePath,
                    coverConfig = VideoCoverConfig(
                        source = VideoCoverSource.VideoFrame(timestampMs = 4_500L),
                        rawCoverFilePath = frameFile.absolutePath,
                    ),
                ),
            ),
        )
        coordinator.startBatch()!!.join()

        val result = coordinator.batchState.value.results.single()
        val inspected = AudioContainerInspector.inspect(storage.fileFor(result.outputUriString)!!, AudioFormat.MP3)
        assertEquals(1, inspected.pictures.size)
        assertArrayEquals(alternateFrameJpeg, inspected.pictures.first().data)
    }

    @Test
    fun mp4WithNoCover_embedsZeroPictures() = runBlocking {
        val thumbFile = File(tempRoot, "orig_thumb.jpg").apply { writeBytes(originalThumbJpeg) }
        val storage = DiskOutputStorageGateway(savedDir)
        val coordinator = createCoordinator(
            engine = FakeExtractionEngine(),
            backend = BinaryContainerTagBackend(),
            storage = storage,
            coverEncoder = FilePassThroughCoverEncoder(),
        )

        coordinator.addItems(
            listOf(
                sampleMp4Item(
                    id = "v_none",
                    originalThumbnailPath = thumbFile.absolutePath,
                    coverConfig = VideoCoverConfig(source = VideoCoverSource.None),
                ),
            ),
        )
        coordinator.startBatch()!!.join()

        val result = coordinator.batchState.value.results.single()
        assertEquals(0, result.embeddedPictureCount)
        assertNull(result.coverPreviewPath)
        val inspected = AudioContainerInspector.inspect(storage.fileFor(result.outputUriString)!!, AudioFormat.MP3)
        assertTrue(inspected.pictures.isEmpty())
    }

    @Test
    fun mp4AacToM4aStreamCopy_usesStreamCopyAndVerifiesCovr() = runBlocking {
        val thumbFile = File(tempRoot, "orig_thumb.jpg").apply { writeBytes(originalThumbJpeg) }
        val storage = DiskOutputStorageGateway(savedDir)
        val recorded = mutableListOf<ProcessedFileEntity>()
        val coordinator = createCoordinator(
            engine = FakeExtractionEngine(),
            backend = BinaryContainerTagBackend(),
            storage = storage,
            coverEncoder = FilePassThroughCoverEncoder(),
            onRecord = { entity, _ -> recorded.add(entity) },
        )

        coordinator.addItems(
            listOf(
                sampleMp4Item(
                    id = "v_m4a",
                    originalThumbnailPath = thumbFile.absolutePath,
                    coverConfig = VideoCoverConfig(
                        source = VideoCoverSource.OriginalThumbnail,
                        rawCoverFilePath = thumbFile.absolutePath,
                    ),
                    outputFormat = OutputAudioFormat.M4A,
                    extractionMode = ExtractionMode.STREAM_COPY,
                ),
            ),
        )
        coordinator.startBatch()!!.join()

        val result = coordinator.batchState.value.results.single()
        assertTrue(result.usedStreamCopy)
        assertEquals(OutputAudioFormat.M4A, result.format)
        assertTrue(result.displayName.endsWith(".m4a"))
        val inspected = AudioContainerInspector.inspect(storage.fileFor(result.outputUriString)!!, AudioFormat.M4A)
        assertNull(inspected.structuralError)
        assertEquals(1, inspected.pictures.size)
        assertArrayEquals(originalThumbJpeg, inspected.pictures.first().data)
        assertTrue(recorded.single().audioIntegrityMatched)
        val cmp = requireNotNull(result.qualityComparison)
        assertTrue(cmp.usedStreamCopy)
        assertFalse(cmp.lossyReencodeOccurred)
        assertFalse(cmp.hasVideoTrack)
        assertTrue(cmp.isPlayable)
    }

    @Test
    fun mp4ToFlac_embedsCanonicalFlacPicture() = runBlocking {
        val thumbFile = File(tempRoot, "orig_thumb.jpg").apply { writeBytes(originalThumbJpeg) }
        val storage = DiskOutputStorageGateway(savedDir)
        val coordinator = createCoordinator(
            engine = FakeExtractionEngine(),
            backend = BinaryContainerTagBackend(),
            storage = storage,
            coverEncoder = FilePassThroughCoverEncoder(),
        )

        coordinator.addItems(
            listOf(
                sampleMp4Item(
                    id = "v_flac",
                    originalThumbnailPath = thumbFile.absolutePath,
                    coverConfig = VideoCoverConfig(
                        source = VideoCoverSource.OriginalThumbnail,
                        rawCoverFilePath = thumbFile.absolutePath,
                    ),
                    outputFormat = OutputAudioFormat.FLAC,
                ),
            ),
        )
        coordinator.startBatch()!!.join()

        val result = coordinator.batchState.value.results.single()
        assertEquals(OutputAudioFormat.FLAC, result.format)
        val inspected = AudioContainerInspector.inspect(storage.fileFor(result.outputUriString)!!, AudioFormat.FLAC)
        assertNull(inspected.structuralError)
        assertEquals(1, inspected.pictures.size)
        assertArrayEquals(originalThumbJpeg, inspected.pictures.first().data)
    }

    @Test
    fun verificationFailure_missingCover_deletesSavedOutputAndReportsFailure() = runBlocking {
        val thumbFile = File(tempRoot, "orig_thumb.jpg").apply { writeBytes(originalThumbJpeg) }
        val storage = DiskOutputStorageGateway(savedDir)
        val backend = BinaryContainerTagBackend(dropPicturesOnWrite = true)
        val coordinator = createCoordinator(
            engine = FakeExtractionEngine(),
            backend = backend,
            storage = storage,
            coverEncoder = FilePassThroughCoverEncoder(),
        )

        coordinator.addItems(
            listOf(
                sampleMp4Item(
                    id = "v_missing",
                    originalThumbnailPath = thumbFile.absolutePath,
                    coverConfig = VideoCoverConfig(
                        source = VideoCoverSource.OriginalThumbnail,
                        rawCoverFilePath = thumbFile.absolutePath,
                    ),
                ),
            ),
        )
        coordinator.startBatch()!!.join()

        val state = coordinator.batchState.value
        assertTrue(state.results.isEmpty())
        assertEquals(1, state.failures.size)
        assertEquals("COVER_MISSING", state.failures.first().reason)
        assertTrue(savedDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun verificationFailure_duplicateCovers_deletesSavedOutputAndReportsFailure() = runBlocking {
        val thumbFile = File(tempRoot, "orig_thumb.jpg").apply { writeBytes(originalThumbJpeg) }
        val storage = DiskOutputStorageGateway(savedDir)
        val backend = BinaryContainerTagBackend(duplicatePicturesOnWrite = true)
        val coordinator = createCoordinator(
            engine = FakeExtractionEngine(),
            backend = backend,
            storage = storage,
            coverEncoder = FilePassThroughCoverEncoder(),
        )

        coordinator.addItems(
            listOf(
                sampleMp4Item(
                    id = "v_dup",
                    originalThumbnailPath = thumbFile.absolutePath,
                    coverConfig = VideoCoverConfig(
                        source = VideoCoverSource.OriginalThumbnail,
                        rawCoverFilePath = thumbFile.absolutePath,
                    ),
                ),
            ),
        )
        coordinator.startBatch()!!.join()

        val state = coordinator.batchState.value
        assertTrue(state.results.isEmpty())
        assertEquals("DUP_COVERS:2", state.failures.single().reason)
        assertTrue(savedDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun verificationFailure_unplayableOutput_deletesSavedOutputAndReportsFailure() = runBlocking {
        val thumbFile = File(tempRoot, "orig_thumb.jpg").apply { writeBytes(originalThumbJpeg) }
        val storage = DiskOutputStorageGateway(savedDir)
        val coordinator = createCoordinator(
            engine = FakeExtractionEngine(),
            backend = BinaryContainerTagBackend(),
            storage = storage,
            playabilityVerifier = object : AudioPlayabilityVerifier {
                override fun verify(localFile: File, uriString: String) =
                    PlayabilityCheckResult(isPlayable = false, hasAudioTrack = false, durationMs = 0L)
            },
            coverEncoder = FilePassThroughCoverEncoder(),
        )

        coordinator.addItems(
            listOf(
                sampleMp4Item(
                    id = "v_bad_audio",
                    originalThumbnailPath = thumbFile.absolutePath,
                    coverConfig = VideoCoverConfig(
                        source = VideoCoverSource.OriginalThumbnail,
                        rawCoverFilePath = thumbFile.absolutePath,
                    ),
                ),
            ),
        )
        coordinator.startBatch()!!.join()

        val state = coordinator.batchState.value
        assertTrue(state.results.isEmpty())
        assertEquals("UNPLAYABLE", state.failures.single().reason)
        assertTrue(savedDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun verificationFailure_videoTrackPresent_deletesSavedOutputAndReportsFailure() = runBlocking {
        val thumbFile = File(tempRoot, "orig_thumb.jpg").apply { writeBytes(originalThumbJpeg) }
        val storage = DiskOutputStorageGateway(savedDir)
        val coordinator = createCoordinator(
            engine = FakeExtractionEngine(),
            backend = BinaryContainerTagBackend(),
            storage = storage,
            playabilityVerifier = object : AudioPlayabilityVerifier {
                override fun verify(localFile: File, uriString: String) = PlayabilityCheckResult(
                    isPlayable = false,
                    hasAudioTrack = true,
                    durationMs = 12_000L,
                    hasVideoTrack = true,
                )
            },
            coverEncoder = FilePassThroughCoverEncoder(),
        )

        coordinator.addItems(
            listOf(
                sampleMp4Item(
                    id = "v_has_video_track",
                    originalThumbnailPath = thumbFile.absolutePath,
                    coverConfig = VideoCoverConfig(
                        source = VideoCoverSource.OriginalThumbnail,
                        rawCoverFilePath = thumbFile.absolutePath,
                    ),
                ),
            ),
        )
        coordinator.startBatch()!!.join()

        val state = coordinator.batchState.value
        assertTrue(state.results.isEmpty())
        assertEquals("VIDEO_TRACK_PRESENT", state.failures.single().reason)
        assertTrue(savedDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun videoWithoutAudioTrack_failsImmediatelyWithoutExtracting() = runBlocking {
        val engine = FakeExtractionEngine()
        val storage = DiskOutputStorageGateway(savedDir)
        val coordinator = createCoordinator(
            engine = engine,
            backend = BinaryContainerTagBackend(),
            storage = storage,
            coverEncoder = FilePassThroughCoverEncoder(),
        )

        coordinator.addItems(
            listOf(sampleMp4Item(id = "v_silent", hasAudioTrack = false)),
        )
        coordinator.startBatch()!!.join()

        assertEquals(0, engine.invocationCount)
        assertEquals("NO_AUDIO", coordinator.batchState.value.failures.single().reason)
        assertTrue(savedDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun batchConversion_andCancellation_cancelsRemainingCleanly() = runBlocking {
        val startedGate = CompletableDeferred<Unit>()
        val cancelGate = CompletableDeferred<Unit>()
        val engine = FakeExtractionEngine(
            onStart = {
                startedGate.complete(Unit)
                cancelGate.await()
            },
            onCancel = { cancelGate.complete(Unit) },
        )
        val storage = DiskOutputStorageGateway(savedDir)
        val coordinator = createCoordinator(
            engine = engine,
            backend = BinaryContainerTagBackend(),
            storage = storage,
            coverEncoder = FilePassThroughCoverEncoder(),
        )

        coordinator.addItems(
            listOf(
                sampleMp4Item(id = "b1", sourceUri = "content://v/1"),
                sampleMp4Item(id = "b2", sourceUri = "content://v/2"),
                sampleMp4Item(id = "b3", sourceUri = "content://v/3"),
            ),
        )
        val job = coordinator.startBatch()!!
        startedGate.await()
        coordinator.cancelBatch()
        job.join()

        val state = coordinator.batchState.value
        assertFalse(state.isRunning)
        assertTrue(state.isCancelled)
        assertTrue(state.results.isEmpty())
        assertTrue(savedDir.listFiles().orEmpty().isEmpty())
        assertTrue(coordinator.queue.value.all { it.status == ConversionItemStatus.CANCELLED })
    }

    @Test
    fun codecCompatibilityAndFilenameSanitization_rulesHold() {
        assertTrue(isCodecCompatibleForStreamCopy("aac", OutputAudioFormat.M4A))
        assertTrue(isCodecCompatibleForStreamCopy("alac", OutputAudioFormat.M4A))
        assertFalse(isCodecCompatibleForStreamCopy("aac", OutputAudioFormat.MP3))
        assertTrue(isCodecCompatibleForStreamCopy("mp3", OutputAudioFormat.MP3))
        assertTrue(isCodecCompatibleForStreamCopy("flac", OutputAudioFormat.FLAC))
        assertFalse(isCodecCompatibleForStreamCopy("opus", OutputAudioFormat.M4A))
        assertEquals("clip_2026_test", sanitizeOutputFileBase("  clip/2026:test..  "))
        assertEquals("audio", sanitizeOutputFileBase("   ...   "))
    }

    // -------------------------------------------------------------------------
    // Helpers & Binary Container Builders
    // -------------------------------------------------------------------------

    private fun createCoordinator(
        engine: AudioExtractionEngine,
        backend: AudioTagBackend,
        storage: OutputStorageGateway,
        coverEncoder: VideoCoverEncoder,
        playabilityVerifier: AudioPlayabilityVerifier = object : AudioPlayabilityVerifier {
            override fun verify(localFile: File, uriString: String) =
                PlayabilityCheckResult(isPlayable = true, hasAudioTrack = true, durationMs = 12_000L)
        },
        onRecord: (ProcessedFileEntity, ByteArray?) -> Unit = { _, _ -> },
    ) = VideoToAudioCoordinator(
        extractionEngine = engine,
        tagBackend = backend,
        outputGateway = storage,
        playabilityVerifier = playabilityVerifier,
        coverEncoder = coverEncoder,
        strings = TestStrings,
        historyRecorder = { entity, bytes -> onRecord(entity, bytes) },
        workDir = workDir,
        resultsThumbDir = resultsThumbDir,
        dispatcher = Dispatchers.IO,
    )

    private fun sampleMp4Item(
        id: String,
        sourceUri: String = "content://example/video/$id.mp4",
        displayName: String = "sample_$id.mp4",
        outputFileName: String = "sample_$id",
        hasAudioTrack: Boolean = true,
        originalThumbnailPath: String? = null,
        coverConfig: VideoCoverConfig = VideoCoverConfig(source = VideoCoverSource.None),
        outputFormat: OutputAudioFormat = OutputAudioFormat.MP3,
        mp3Bitrate: Mp3Bitrate = Mp3Bitrate.K192,
        extractionMode: ExtractionMode = ExtractionMode.RE_ENCODE,
    ) = VideoQueueItem(
        id = id,
        sourceUriString = sourceUri,
        sourceDisplayName = displayName,
        containerExt = "mp4",
        sizeBytes = 5_000_000L,
        durationMs = 12_000L,
        width = 1920,
        height = 1080,
        audioCodec = "aac",
        audioMimeType = "audio/mp4a-latm",
        audioSampleRateHz = 44_100,
        audioChannels = 2,
        hasAudioTrack = hasAudioTrack,
        originalThumbnailPath = originalThumbnailPath,
        outputFileName = outputFileName,
        metadata = TrackMetadata(
            title = "حفلة مباشرة",
            artist = "الفنان التجريبي",
            album = "ألبوم الاختبار",
        ),
        outputFormat = outputFormat,
        mp3Bitrate = mp3Bitrate,
        extractionMode = extractionMode,
        coverConfig = coverConfig,
    )

    private class FakeExtractionEngine(
        private val onStart: (suspend () -> Unit)? = null,
        private val onCancel: (() -> Unit)? = null,
    ) : AudioExtractionEngine {
        var invocationCount = 0
        @Volatile private var cancelled = false

        override suspend fun extract(
            request: ExtractionRequest,
            onProgress: (Float) -> Unit,
        ): ExtractionResult {
            invocationCount++
            cancelled = false
            onProgress(0.25f)
            onStart?.invoke()
            if (cancelled) throw ExtractionCancelledException()
            val bytes = when (request.outputFormat) {
                OutputAudioFormat.MP3 -> buildMp3(TrackMetadata("", "", ""), emptyList())
                OutputAudioFormat.M4A -> buildM4a(TrackMetadata("", "", ""), emptyList())
                OutputAudioFormat.FLAC -> buildFlac(emptyList())
            }
            request.destinationFile.writeBytes(bytes)
            onProgress(1f)
            return ExtractionResult(
                usedStreamCopy = request.useStreamCopy,
                reportedDurationMs = request.expectedDurationMs.takeIf { it > 0L } ?: 12_000L,
            )
        }

        override fun cancelCurrent() {
            cancelled = true
            onCancel?.invoke()
        }
    }

    private class FilePassThroughCoverEncoder : VideoCoverEncoder {
        override fun encodeCover(
            coverConfig: VideoCoverConfig,
            originalThumbnailPath: String?,
        ): EmbeddedPicture? {
            if (coverConfig.source is VideoCoverSource.None) return null
            val path = coverConfig.croppedCoverFilePath
                ?: coverConfig.rawCoverFilePath
                ?: originalThumbnailPath
                ?: return null
            val bytes = File(path).readBytes()
            val (mime, w, h) = AudioContainerInspector.detectImageMimeAndDimensions(bytes)
            return EmbeddedPicture(bytes, mime, w, h)
        }
    }

    private class DiskOutputStorageGateway(private val root: File) : OutputStorageGateway {
        private val map = mutableMapOf<String, File>()

        override fun requiresExplicitFolderPicker(saveFolder: SaveFolderConfig) = false

        override fun saveStagedFile(
            stagedFile: File,
            desiredFileName: String,
            format: OutputAudioFormat,
            saveFolder: SaveFolderConfig,
        ): SavedOutputFile {
            val out = File(root, desiredFileName)
            stagedFile.copyTo(out, overwrite = true)
            val uri = out.toURI().toString()
            map[uri] = out
            return SavedOutputFile(uri, desiredFileName, null, out.length())
        }

        override fun copyFromUriForVerification(uriString: String, destinationFile: File): Boolean {
            val src = map[uriString] ?: return false
            if (!src.exists()) return false
            src.copyTo(destinationFile, overwrite = true)
            return true
        }

        override fun deleteOutput(uriString: String) {
            map.remove(uriString)?.delete()
        }

        fun fileFor(uriString: String): File? = map[uriString]
    }

    /**
     * Writes real binary ID3v2.3 / ISO BMFF MP4 / FLAC containers so AudioContainerInspector
     * independently parses and SHA-256 verifies the actual serialized bytes on disk.
     */
    private class BinaryContainerTagBackend(
        private val dropPicturesOnWrite: Boolean = false,
        private val duplicatePicturesOnWrite: Boolean = false,
    ) : AudioTagBackend {
        private val metaStore = mutableMapOf<String, TrackMetadata>()
        private val picStore = mutableMapOf<String, List<EmbeddedPicture>>()

        override fun read(file: File, format: AudioFormat, readPictures: Boolean): BackendAudioReadResult? {
            if (!file.exists()) return null
            val inspected = AudioContainerInspector.inspect(file, format)
            if (inspected.structuralError != null) return null
            return BackendAudioReadResult(
                durationMs = if (inspected.durationMs > 0L) inspected.durationMs else 12_000L,
                bitrateKbps = 192,
                sampleRateHz = if (inspected.sampleRateHz > 0) inspected.sampleRateHz else 44_100,
                metadata = inspected.metadata,
                pictures = if (readPictures) inspected.pictures else emptyList(),
            )
        }

        override fun writeMetadata(file: File, format: AudioFormat, metadata: TrackMetadata): Boolean {
            metaStore[file.absolutePath] = metadata
            rewrite(file, format)
            return true
        }

        override fun writePictures(file: File, format: AudioFormat, pictures: List<EmbeddedPicture>): Boolean {
            val actual = when {
                dropPicturesOnWrite -> emptyList()
                duplicatePicturesOnWrite && pictures.isNotEmpty() -> listOf(pictures.first(), pictures.first())
                else -> pictures
            }
            picStore[file.absolutePath] = actual
            rewrite(file, format)
            return true
        }

        private fun rewrite(file: File, format: AudioFormat) {
            val meta = metaStore[file.absolutePath] ?: TrackMetadata("", "", "")
            val pics = picStore[file.absolutePath].orEmpty()
            val bytes = when (format) {
                AudioFormat.MP3 -> buildMp3(meta, pics)
                AudioFormat.M4A -> buildM4a(meta, pics)
                AudioFormat.FLAC -> buildFlac(pics)
                else -> error("Unsupported format in test: $format")
            }
            file.writeBytes(bytes)
        }
    }

    private object TestStrings : VideoStringProvider {
        override fun noAudioTrack() = "NO_AUDIO"
        override fun coverEncodeFailed() = "COVER_ENCODE_FAILED"
        override fun tagWriteFailed() = "TAG_WRITE_FAILED"
        override fun coverWriteFailed() = "COVER_WRITE_FAILED"
        override fun saveFailed() = "SAVE_FAILED"
        override fun folderRequired() = "FOLDER_REQUIRED"
        override fun readBackFailed() = "READBACK_FAILED"
        override fun containerInvalid() = "CONTAINER_INVALID"
        override fun coverMissingAfterSave() = "COVER_MISSING"
        override fun coverMismatchAfterSave() = "COVER_MISMATCH"
        override fun duplicateCoversAfterSave(count: Int) = "DUP_COVERS:$count"
        override fun coverNotRemoved() = "COVER_NOT_REMOVED"
        override fun audioUnplayable() = "UNPLAYABLE"
        override fun videoTrackPresent() = "VIDEO_TRACK_PRESENT"
        override fun durationMismatch() = "DURATION_MISMATCH"
        override fun cancelled() = "CANCELLED"
        override fun unexpected(detail: String) = "UNEXPECTED:$detail"
    }

    companion object {
        private fun fakeJpegBytes(width: Int, height: Int, seed: Int): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte())) // SOI
            // SOF0 marker (width & height)
            out.write(byteArrayOf(0xFF.toByte(), 0xC0.toByte(), 0x00, 0x0B, 0x08))
            out.write(shortBE(height))
            out.write(shortBE(width))
            out.write(byteArrayOf(0x01, 0x01, 0x11, 0x00))
            // Unique payload
            out.write(ByteArray(32) { i -> ((seed + i) and 0x7F).toByte() })
            out.write(byteArrayOf(0xFF.toByte(), 0xD9.toByte())) // EOI
            return out.toByteArray()
        }

        private fun fakePngBytes(width: Int, height: Int, seed: Int): ByteArray {
            val out = ByteArrayOutputStream()
            out.write(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A))
            out.write(intBE(13))
            out.write("IHDR".toByteArray(Charsets.US_ASCII))
            out.write(intBE(width))
            out.write(intBE(height))
            out.write(byteArrayOf(8, 2, 0, 0, 0))
            out.write(ByteArray(16) { i -> ((seed + i) and 0xFF).toByte() })
            return out.toByteArray()
        }

        private fun buildMp3(meta: TrackMetadata, pictures: List<EmbeddedPicture>): ByteArray {
            val body = ByteArrayOutputStream()
            if (meta.title.isNotEmpty()) body.write(id3v23TextFrame("TIT2", meta.title))
            if (meta.artist.isNotEmpty()) body.write(id3v23TextFrame("TPE1", meta.artist))
            if (meta.album.isNotEmpty()) body.write(id3v23TextFrame("TALB", meta.album))
            for (pic in pictures) {
                body.write(id3v23ApicFrame(pic))
            }
            val bodyBytes = body.toByteArray()
            val out = ByteArrayOutputStream()
            if (bodyBytes.isNotEmpty()) {
                out.write("ID3".toByteArray(Charsets.US_ASCII))
                out.write(byteArrayOf(3, 0, 0)) // ID3v2.3.0
                out.write(synchsafe32(bodyBytes.size))
                out.write(bodyBytes)
            }
            // Minimal valid MPEG audio sync frame payload
            out.write(byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x00))
            out.write(ByteArray(256) { 0x42 })
            return out.toByteArray()
        }

        private fun id3v23TextFrame(id: String, value: String): ByteArray {
            val text = value.toByteArray(Charsets.UTF_8)
            val payload = ByteArray(1 + text.size)
            payload[0] = 3 // UTF-8
            System.arraycopy(text, 0, payload, 1, text.size)
            return id.toByteArray(Charsets.ISO_8859_1) + intBE(payload.size) + byteArrayOf(0, 0) + payload
        }

        private fun id3v23ApicFrame(pic: EmbeddedPicture): ByteArray {
            val payload = ByteArrayOutputStream()
            payload.write(0) // ISO-8859-1
            payload.write(pic.mimeType.toByteArray(Charsets.ISO_8859_1))
            payload.write(0)
            payload.write(3) // Front Cover
            payload.write(0) // empty description
            payload.write(pic.data)
            val bytes = payload.toByteArray()
            return "APIC".toByteArray(Charsets.ISO_8859_1) + intBE(bytes.size) + byteArrayOf(0, 0) + bytes
        }

        private fun buildM4a(meta: TrackMetadata, pictures: List<EmbeddedPicture>): ByteArray {
            val ftyp = mp4Box("ftyp", "M4A ".toByteArray() + intBE(0) + "M4A isom".toByteArray())
            val ilstItems = ByteArrayOutputStream()
            if (meta.title.isNotEmpty()) ilstItems.write(mp4TextIlst("nam", meta.title))
            if (meta.artist.isNotEmpty()) ilstItems.write(mp4TextIlst("ART", meta.artist))
            if (meta.album.isNotEmpty()) ilstItems.write(mp4TextIlst("alb", meta.album))
            for (pic in pictures) {
                val indicator = if (pic.mimeType == "image/png") 14 else 13
                val dataBox = mp4Box("data", intBE(indicator) + intBE(0) + pic.data)
                ilstItems.write(mp4Box("covr", dataBox))
            }
            val ilst = mp4Box("ilst", ilstItems.toByteArray())
            val metaBox = mp4Box("meta", byteArrayOf(0, 0, 0, 0) + ilst)
            val udta = mp4Box("udta", metaBox)

            fun makeMoov(chunkOffset: Int): ByteArray {
                val stco = mp4Box("stco", intBE(0) + intBE(1) + intBE(chunkOffset))
                val stbl = mp4Box("stbl", stco)
                val minf = mp4Box("minf", stbl)
                val mdia = mp4Box("mdia", minf)
                val trak = mp4Box("trak", mdia)
                return mp4Box("moov", trak + udta)
            }

            val draftMoov = makeMoov(0)
            val mdatContentOffset = ftyp.size + draftMoov.size + 8
            val moov = makeMoov(mdatContentOffset)
            val mdat = mp4Box("mdat", ByteArray(256) { 0x2A })
            return ftyp + moov + mdat
        }

        private fun mp4TextIlst(suffix: String, text: String): ByteArray {
            val type = byteArrayOf(0xA9.toByte()) + suffix.toByteArray(Charsets.US_ASCII)
            val data = mp4Box("data", intBE(1) + intBE(0) + text.toByteArray(Charsets.UTF_8))
            return intBE(8 + data.size) + type + data
        }

        private fun mp4Box(type: String, content: ByteArray): ByteArray =
            intBE(8 + content.size) + type.toByteArray(Charsets.ISO_8859_1) + content

        private fun buildFlac(pictures: List<EmbeddedPicture>): ByteArray {
            val out = ByteArrayOutputStream()
            out.write("fLaC".toByteArray(Charsets.US_ASCII))
            val streamInfo = ByteArray(34)
            val sr = 44_100
            val totalSamples = 44_100L * 12L
            streamInfo[10] = ((sr ushr 12) and 0xFF).toByte()
            streamInfo[11] = ((sr ushr 4) and 0xFF).toByte()
            streamInfo[12] = ((sr and 0x0F) shl 4).toByte()
            streamInfo[13] = ((totalSamples ushr 32) and 0x0F).toByte()
            streamInfo[14] = ((totalSamples ushr 24) and 0xFF).toByte()
            streamInfo[15] = ((totalSamples ushr 16) and 0xFF).toByte()
            streamInfo[16] = ((totalSamples ushr 8) and 0xFF).toByte()
            streamInfo[17] = (totalSamples and 0xFF).toByte()

            val streamHeader = byteArrayOf(if (pictures.isEmpty()) 0x80.toByte() else 0x00) + int24BE(streamInfo.size)
            out.write(streamHeader)
            out.write(streamInfo)

            pictures.forEachIndexed { index, pic ->
                val isLast = index == pictures.lastIndex
                val block = ByteArrayOutputStream()
                val mimeBytes = pic.mimeType.toByteArray(Charsets.UTF_8)
                block.write(intBE(3)) // Front Cover
                block.write(intBE(mimeBytes.size))
                block.write(mimeBytes)
                block.write(intBE(0)) // desc
                block.write(intBE(pic.width))
                block.write(intBE(pic.height))
                block.write(intBE(24))
                block.write(intBE(0))
                block.write(intBE(pic.data.size))
                block.write(pic.data)
                val blockBytes = block.toByteArray()
                val headerByte = (6 or if (isLast) 0x80 else 0).toByte()
                out.write(byteArrayOf(headerByte) + int24BE(blockBytes.size))
                out.write(blockBytes)
            }
            out.write(ByteArray(256) { 0x55 })
            return out.toByteArray()
        }

        private fun shortBE(v: Int): ByteArray =
            byteArrayOf(((v ushr 8) and 0xFF).toByte(), (v and 0xFF).toByte())

        private fun int24BE(v: Int): ByteArray =
            byteArrayOf(((v ushr 16) and 0xFF).toByte(), ((v ushr 8) and 0xFF).toByte(), (v and 0xFF).toByte())

        private fun intBE(v: Int): ByteArray =
            ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(v).array()

        private fun synchsafe32(v: Int): ByteArray = byteArrayOf(
            ((v ushr 21) and 0x7F).toByte(),
            ((v ushr 14) and 0x7F).toByte(),
            ((v ushr 7) and 0x7F).toByte(),
            (v and 0x7F).toByte(),
        )
    }
}
