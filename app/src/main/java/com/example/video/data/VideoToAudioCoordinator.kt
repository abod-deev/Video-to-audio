package com.example.video.data

import com.example.data.audio.AudioContainerInspector
import com.example.data.audio.AudioTagBackend
import com.example.data.local.ProcessedFileEntity
import com.example.domain.model.CoverOutputSize
import com.example.domain.model.EmbeddedPicture
import com.example.domain.model.OperationKind
import com.example.domain.model.SaveMode
import com.example.video.model.AudioQualityComparison
import com.example.video.model.BatchConversionState
import com.example.video.model.ConversionFailure
import com.example.video.model.ConversionItemStatus
import com.example.video.model.ConvertedAudioResult
import com.example.video.model.ExtractionMode
import com.example.video.model.M4aBitrate
import com.example.video.model.Mp3Bitrate
import com.example.video.model.OutputAudioFormat
import com.example.video.model.SaveFolderConfig
import com.example.video.model.VideoCoverSource
import com.example.video.model.VideoQueueItem
import com.example.video.model.normalizeAudioCodec
import com.example.video.model.sanitizeOutputFileBase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.abs

fun interface VideoHistoryRecorder {
    suspend fun record(entity: ProcessedFileEntity, coverBytes: ByteArray?)
}

/**
 * Process-wide coordinator for the Video-to-Audio pipeline so conversions survive screen
 * navigation and run cleanly inside VideoConversionService.
 */
class VideoToAudioCoordinator(
    private val extractionEngine: AudioExtractionEngine,
    private val tagBackend: AudioTagBackend,
    private val outputGateway: OutputStorageGateway,
    private val playabilityVerifier: AudioPlayabilityVerifier,
    private val coverEncoder: VideoCoverEncoder,
    private val strings: VideoStringProvider,
    private val historyRecorder: VideoHistoryRecorder?,
    private val workDir: File,
    private val resultsThumbDir: File,
    dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val runCounter = AtomicLong(0L)
    private val cancelRequested = AtomicBoolean(false)
    private var activeJob: Job? = null

    private val _queue = MutableStateFlow<List<VideoQueueItem>>(emptyList())
    val queue: StateFlow<List<VideoQueueItem>> = _queue.asStateFlow()

    private val _batchState = MutableStateFlow(BatchConversionState())
    val batchState: StateFlow<BatchConversionState> = _batchState.asStateFlow()

    private val _saveFolder = MutableStateFlow(SaveFolderConfig())
    val saveFolder: StateFlow<SaveFolderConfig> = _saveFolder.asStateFlow()

    fun setSaveFolderState(config: SaveFolderConfig) {
        _saveFolder.value = config
    }

    fun requiresExplicitFolderPicker(): Boolean =
        outputGateway.requiresExplicitFolderPicker(_saveFolder.value)

    fun addItems(items: List<VideoQueueItem>) {
        if (items.isEmpty()) return
        _queue.update { current ->
            val existingUris = current.map { it.sourceUriString }.toSet()
            val fresh = items.filter { it.sourceUriString !in existingUris }
            current + fresh
        }
    }

    fun removeItem(itemId: String) {
        if (_batchState.value.isRunning && _batchState.value.activeItemId == itemId) return
        _queue.update { list -> list.filterNot { it.id == itemId } }
    }

    fun clearQueue() {
        if (_batchState.value.isRunning) return
        _queue.value = emptyList()
    }

    fun updateItem(itemId: String, transform: (VideoQueueItem) -> VideoQueueItem) {
        if (_batchState.value.isRunning && _batchState.value.activeItemId == itemId) return
        _queue.update { list ->
            list.map { item -> if (item.id == itemId) transform(item) else item }
        }
    }

    fun applyGlobalFormat(format: OutputAudioFormat) {
        if (_batchState.value.isRunning) return
        _queue.update { list ->
            list.map { item ->
                if (item.status == ConversionItemStatus.COMPLETED) item
                else item.copy(outputFormat = format)
            }
        }
    }

    fun applyGlobalBitrate(bitrate: Mp3Bitrate) {
        if (_batchState.value.isRunning) return
        _queue.update { list ->
            list.map { item ->
                if (item.status == ConversionItemStatus.COMPLETED) item
                else item.copy(mp3Bitrate = bitrate)
            }
        }
    }

    fun applyGlobalM4aBitrate(bitrate: M4aBitrate) {
        if (_batchState.value.isRunning) return
        _queue.update { list ->
            list.map { item ->
                if (item.status == ConversionItemStatus.COMPLETED) item
                else item.copy(m4aBitrate = bitrate)
            }
        }
    }

    fun applyGlobalCoverDefaults(outputSize: CoverOutputSize, jpegQuality: Int) {
        if (_batchState.value.isRunning) return
        _queue.update { list ->
            list.map { item ->
                if (item.status == ConversionItemStatus.COMPLETED) item
                else item.copy(
                    coverConfig = item.coverConfig.copy(
                        outputSize = outputSize,
                        jpegQuality = jpegQuality,
                    ),
                )
            }
        }
    }

    fun applyGlobalExtractionMode(mode: ExtractionMode) {
        if (_batchState.value.isRunning) return
        _queue.update { list ->
            list.map { item ->
                if (item.status == ConversionItemStatus.COMPLETED) item
                else item.copy(extractionMode = mode)
            }
        }
    }

    fun startBatch(): Job? {
        if (_batchState.value.isRunning) return activeJob
        val snapshot = _queue.value
        val targets = snapshot.filter { it.status != ConversionItemStatus.COMPLETED }
        if (targets.isEmpty()) return null

        cancelRequested.set(false)
        val newRunId = runCounter.incrementAndGet()
        val targetIds = targets.map { it.id }.toSet()

        _queue.update { list ->
            list.map { item ->
                if (item.id in targetIds) {
                    item.copy(
                        status = ConversionItemStatus.QUEUED,
                        progress = 0f,
                        etaMs = null,
                        errorMessage = null,
                    )
                } else {
                    item
                }
            }
        }

        _batchState.value = BatchConversionState(
            isRunning = true,
            isCancelled = false,
            activeItemId = targets.first().id,
            currentIndex = 1,
            totalCount = targets.size,
            overallProgress = 0f,
            overallEtaMs = null,
            results = emptyList(),
            failures = emptyList(),
            runId = newRunId,
            finishedRunId = _batchState.value.finishedRunId,
        )

        val job = scope.launch {
            executeBatch(targetIds = targets.map { it.id }, runId = newRunId)
        }
        activeJob = job
        return job
    }

    fun cancelBatch() {
        if (!_batchState.value.isRunning) return
        cancelRequested.set(true)
        extractionEngine.cancelCurrent()
        _batchState.update { it.copy(isCancelled = true) }
    }

    private suspend fun executeBatch(targetIds: List<String>, runId: Long) {
        val batchStartMs = clock()
        val results = mutableListOf<ConvertedAudioResult>()
        val failures = mutableListOf<ConversionFailure>()
        val total = targetIds.size

        if (!workDir.exists()) workDir.mkdirs()
        if (!resultsThumbDir.exists()) resultsThumbDir.mkdirs()

        for ((index, itemId) in targetIds.withIndex()) {
            val currentItem = _queue.value.firstOrNull { it.id == itemId } ?: continue

            if (cancelRequested.get()) {
                markItemStatus(itemId, ConversionItemStatus.CANCELLED, errorMessage = strings.cancelled())
                continue
            }

            _batchState.update {
                it.copy(
                    activeItemId = itemId,
                    currentIndex = index + 1,
                    overallProgress = index.toFloat() / total.toFloat(),
                )
            }

            val itemStartMs = clock()
            val outcome = processSingleItem(
                item = currentItem,
                onItemProgress = { status, progress ->
                    val clamped = progress.coerceIn(0f, 1f)
                    val now = clock()
                    val itemElapsed = (now - itemStartMs).coerceAtLeast(0L)
                    val itemEta = computeEtaMs(itemElapsed, clamped)
                    val overall = ((index + clamped) / total.toFloat()).coerceIn(0f, 1f)
                    val batchElapsed = (now - batchStartMs).coerceAtLeast(0L)
                    val overallEta = computeEtaMs(batchElapsed, overall)

                    updateQueueProgress(itemId, status, clamped, itemEta)
                    _batchState.update {
                        it.copy(
                            overallProgress = overall,
                            overallEtaMs = overallEta,
                        )
                    }
                },
            )

            when (outcome) {
                is SingleOutcome.Success -> {
                    results.add(outcome.result)
                    updateQueueProgress(itemId, ConversionItemStatus.COMPLETED, 1f, 0L)
                }
                is SingleOutcome.Failure -> {
                    failures.add(
                        ConversionFailure(
                            itemId = itemId,
                            sourceDisplayName = currentItem.sourceDisplayName,
                            reason = outcome.reason,
                        ),
                    )
                    markItemStatus(itemId, ConversionItemStatus.FAILED, errorMessage = outcome.reason)
                }
                SingleOutcome.Cancelled -> {
                    markItemStatus(itemId, ConversionItemStatus.CANCELLED, errorMessage = strings.cancelled())
                }
            }

            _batchState.update {
                it.copy(
                    results = results.toList(),
                    failures = failures.toList(),
                )
            }
        }

        val wasCancelled = cancelRequested.get()
        _batchState.update {
            it.copy(
                isRunning = false,
                isCancelled = wasCancelled,
                activeItemId = null,
                overallProgress = if (wasCancelled) it.overallProgress else 1f,
                overallEtaMs = null,
                results = results.toList(),
                failures = failures.toList(),
                finishedRunId = runId,
            )
        }
        activeJob = null
    }

    private sealed interface SingleOutcome {
        data class Success(val result: ConvertedAudioResult) : SingleOutcome
        data class Failure(val reason: String) : SingleOutcome
        data object Cancelled : SingleOutcome
    }

    private suspend fun processSingleItem(
        item: VideoQueueItem,
        onItemProgress: (ConversionItemStatus, Float) -> Unit,
    ): SingleOutcome {
        if (!item.hasAudioTrack) {
            return SingleOutcome.Failure(strings.noAudioTrack())
        }

        val saveFolder = _saveFolder.value
        if (outputGateway.requiresExplicitFolderPicker(saveFolder)) {
            return SingleOutcome.Failure(strings.folderRequired())
        }

        val format = item.outputFormat
        val audioFormat = format.toAudioFormat()
        val token = UUID.randomUUID().toString()
        val stagedFile = File(workDir, "stage_${token}.${format.extension}")
        val verifyFile = File(workDir, "verify_${token}.${format.extension}")
        var savedOutput: SavedOutputFile? = null

        try {
            // 1. Extract audio (native stream-copy fast-path or streaming FFmpegKit).
            onItemProgress(ConversionItemStatus.EXTRACTING, 0.02f)
            val extractionResult = extractionEngine.extract(
                request = ExtractionRequest(
                    sourceUriString = item.sourceUriString,
                    sourceContainerExt = item.containerExt,
                    sourceAudioMime = item.audioMimeType,
                    sourceAudioChannels = item.audioChannels,
                    sourceDurationMs = item.durationMs,
                    trimStartMs = item.trimStartMs,
                    trimEndMs = item.trimEndMs,
                    isTrimmed = item.isTrimmed,
                    outputFormat = format,
                    mp3Bitrate = item.mp3Bitrate,
                    m4aBitrate = item.m4aBitrate,
                    useStreamCopy = item.willUseStreamCopy,
                    destinationFile = stagedFile,
                ),
                onProgress = { extractFraction ->
                    onItemProgress(
                        ConversionItemStatus.EXTRACTING,
                        0.02f + extractFraction.coerceIn(0f, 1f) * 0.76f,
                    )
                },
            )

            if (cancelRequested.get()) return SingleOutcome.Cancelled
            if (!stagedFile.exists() || stagedFile.length() <= 0L) {
                return SingleOutcome.Failure(strings.containerInvalid())
            }

            // 2. Encode cover (if selected) and embed metadata + cover inside staged audio file.
            onItemProgress(ConversionItemStatus.EMBEDDING, 0.80f)
            val wantsCover = item.coverConfig.source !is VideoCoverSource.None
            val rawSourceCoverPath = item.coverConfig.rawCoverFilePath ?: item.originalThumbnailPath
            val measuredRawCoverBytes = item.coverConfig.originalCoverSizeBytes.takeIf { it > 0L }
                ?: rawSourceCoverPath?.let { p -> runCatching { File(p).takeIf { it.exists() }?.length() ?: 0L }.getOrDefault(0L) }
                ?: 0L
            val expectedCover: EmbeddedPicture? = if (wantsCover) {
                val encoded = coverEncoder.encodeCover(item.coverConfig, item.originalThumbnailPath)
                if (encoded == null || encoded.data.isEmpty()) {
                    return SingleOutcome.Failure(strings.coverEncodeFailed())
                }
                encoded
            } else {
                null
            }

            if (cancelRequested.get()) return SingleOutcome.Cancelled

            val cleanedMetadata = item.metadata.copy(
                title = item.metadata.title.trim(),
                artist = item.metadata.artist.trim(),
                album = item.metadata.album.trim(),
            )
            if (!tagBackend.writeMetadata(stagedFile, audioFormat, cleanedMetadata)) {
                return SingleOutcome.Failure(strings.tagWriteFailed())
            }

            val picturesToWrite = if (expectedCover != null) listOf(expectedCover) else emptyList()
            if (!tagBackend.writePictures(stagedFile, audioFormat, picturesToWrite)) {
                return SingleOutcome.Failure(strings.coverWriteFailed())
            }

            if (cancelRequested.get()) return SingleOutcome.Cancelled

            // 3. Save staged file to user destination (SAF folder or MediaStore Music/Ghilaf).
            onItemProgress(ConversionItemStatus.SAVING, 0.88f)
            val safeBase = sanitizeOutputFileBase(
                item.outputFileName,
                fallback = sanitizeOutputFileBase(item.sourceDisplayName.substringBeforeLast('.')),
            )
            val desiredName = "$safeBase.${format.extension}"
            savedOutput = outputGateway.saveStagedFile(stagedFile, desiredName, format, saveFolder)
                ?: return SingleOutcome.Failure(strings.saveFailed())

            if (cancelRequested.get()) {
                outputGateway.deleteOutput(savedOutput.uriString)
                return SingleOutcome.Cancelled
            }

            // 4. Independent read-back verification from the saved URI.
            onItemProgress(ConversionItemStatus.VERIFYING, 0.94f)
            if (!outputGateway.copyFromUriForVerification(savedOutput.uriString, verifyFile)) {
                outputGateway.deleteOutput(savedOutput.uriString)
                return SingleOutcome.Failure(strings.readBackFailed())
            }

            val containerReport = AudioContainerInspector.inspect(verifyFile, audioFormat)
            if (containerReport.structuralError != null || containerReport.audioPayloadBytes <= 0L) {
                outputGateway.deleteOutput(savedOutput.uriString)
                return SingleOutcome.Failure(strings.containerInvalid())
            }

            val backendRead = tagBackend.read(verifyFile, audioFormat, readPictures = true)
            if (backendRead == null) {
                outputGateway.deleteOutput(savedOutput.uriString)
                return SingleOutcome.Failure(strings.readBackFailed())
            }

            val playability = playabilityVerifier.verify(verifyFile, savedOutput.uriString)
            if (playability.hasVideoTrack) {
                outputGateway.deleteOutput(savedOutput.uriString)
                return SingleOutcome.Failure(strings.videoTrackPresent())
            }
            if (!playability.isPlayable || !playability.hasAudioTrack) {
                outputGateway.deleteOutput(savedOutput.uriString)
                return SingleOutcome.Failure(strings.audioUnplayable())
            }

            val expectedDurMs = item.effectiveDurationMs
            val measuredDurMs = listOf(
                playability.durationMs,
                backendRead.durationMs,
                containerReport.durationMs,
                extractionResult.reportedDurationMs,
            ).firstOrNull { it > 0L } ?: 0L

            if (expectedDurMs >= 4_000L && measuredDurMs > 0L) {
                val diff = abs(expectedDurMs - measuredDurMs)
                val maxAllowedDiff = maxOf(2_500L, (expectedDurMs * 0.45).toLong())
                if (measuredDurMs < 500L || (measuredDurMs < expectedDurMs && diff > maxAllowedDiff)) {
                    outputGateway.deleteOutput(savedOutput.uriString)
                    return SingleOutcome.Failure(strings.durationMismatch())
                }
            }

            // Verify embedded picture presence, exact hash match, and zero duplicates.
            val containerPics = containerReport.pictures
            val backendPics = backendRead.pictures
            val verifiedCover: EmbeddedPicture?

            if (expectedCover != null) {
                if (containerPics.isEmpty()) {
                    outputGateway.deleteOutput(savedOutput.uriString)
                    return SingleOutcome.Failure(strings.coverMissingAfterSave())
                }
                if (containerPics.size > 1) {
                    outputGateway.deleteOutput(savedOutput.uriString)
                    return SingleOutcome.Failure(strings.duplicateCoversAfterSave(containerPics.size))
                }
                if (backendPics.size > 1) {
                    outputGateway.deleteOutput(savedOutput.uriString)
                    return SingleOutcome.Failure(strings.duplicateCoversAfterSave(backendPics.size))
                }
                val expectedSha = AudioContainerInspector.sha256Hex(expectedCover.data)
                val actualSha = AudioContainerInspector.sha256Hex(containerPics.first().data)
                if (expectedSha != actualSha) {
                    outputGateway.deleteOutput(savedOutput.uriString)
                    return SingleOutcome.Failure(strings.coverMismatchAfterSave())
                }
                verifiedCover = containerPics.first()
            } else {
                if (containerPics.isNotEmpty() || backendPics.isNotEmpty()) {
                    outputGateway.deleteOutput(savedOutput.uriString)
                    return SingleOutcome.Failure(strings.coverNotRemoved())
                }
                verifiedCover = null
            }

            // Persist the actual re-read cover bytes for the Results screen thumbnail.
            val previewPath = verifiedCover?.let { pic ->
                runCatching {
                    val ext = if (pic.mimeType == "image/png") "png" else "jpg"
                    val out = File(resultsThumbDir, "res_${token}.${ext}")
                    out.writeBytes(pic.data)
                    out.absolutePath
                }.getOrNull()
            }

            val completedAt = clock()
            val finalSize = verifyFile.length()
            val verifiedMeta = cleanedMetadata.copy(
                title = backendRead.metadata.title.ifBlank { cleanedMetadata.title },
                artist = backendRead.metadata.artist.ifBlank { cleanedMetadata.artist },
                album = backendRead.metadata.album.ifBlank { cleanedMetadata.album },
            )

            // Record into existing Room history (v1 schema, untouched).
            runCatching {
                historyRecorder?.record(
                    entity = ProcessedFileEntity(
                        fileUriString = savedOutput.uriString,
                        displayName = savedOutput.displayName,
                        title = verifiedMeta.title,
                        artist = verifiedMeta.artist,
                        album = verifiedMeta.album,
                        formatName = audioFormat.name,
                        operationKindName = if (verifiedCover != null) {
                            OperationKind.ADD_COVER.name
                        } else {
                            OperationKind.EDIT_METADATA.name
                        },
                        saveModeName = SaveMode.SAVE_COPY.name,
                        verified = true,
                        errorMessage = null,
                        originalSizeBytes = item.sizeBytes,
                        finalSizeBytes = finalSize,
                        embeddedPictureCount = if (verifiedCover != null) 1 else 0,
                        coverWidth = verifiedCover?.width ?: 0,
                        coverHeight = verifiedCover?.height ?: 0,
                        coverSizeBytes = verifiedCover?.sizeBytes ?: 0,
                        coverMimeType = verifiedCover?.mimeType.orEmpty(),
                        audioIntegrityMatched = extractionResult.usedStreamCopy,
                        thumbnailPath = null,
                        processedAtEpochMs = completedAt,
                    ),
                    coverBytes = verifiedCover?.data,
                )
            }

            val outCodec = normalizeAudioCodec(
                codec = "",
                mimeType = playability.codecMime.ifBlank { format.mimeType },
            ).ifBlank { format.extension }
            val outBitrateKbps = when {
                playability.bitrateKbps > 0 -> playability.bitrateKbps
                backendRead.bitrateKbps > 0 -> backendRead.bitrateKbps
                extractionResult.usedStreamCopy && item.audioBitrateKbps > 0 -> item.audioBitrateKbps
                else -> 0
            }
            val outSampleRateHz = when {
                playability.sampleRateHz > 0 -> playability.sampleRateHz
                backendRead.sampleRateHz > 0 -> backendRead.sampleRateHz
                else -> 0
            }
            val outChannels = if (playability.channels > 0) playability.channels else item.audioChannels
            val qualityComparison = AudioQualityComparison(
                sourceCodec = item.normalizedCodec.ifBlank { item.audioCodec },
                sourceBitrateKbps = item.audioBitrateKbps,
                sourceSampleRateHz = item.audioSampleRateHz,
                sourceChannels = item.audioChannels,
                sourceDurationMs = expectedDurMs,
                outputCodec = outCodec,
                outputBitrateKbps = outBitrateKbps,
                outputSampleRateHz = outSampleRateHz,
                outputChannels = outChannels,
                outputDurationMs = measuredDurMs,
                hasVideoTrack = playability.hasVideoTrack,
                isPlayable = playability.isPlayable,
                usedStreamCopy = extractionResult.usedStreamCopy,
                lossyReencodeOccurred = !extractionResult.usedStreamCopy && format != OutputAudioFormat.FLAC,
            )

            onItemProgress(ConversionItemStatus.VERIFYING, 1f)
            return SingleOutcome.Success(
                ConvertedAudioResult(
                    id = token,
                    queueItemId = item.id,
                    outputUriString = savedOutput.uriString,
                    parentFolderUriString = savedOutput.parentFolderUriString,
                    displayName = savedOutput.displayName,
                    format = format,
                    usedStreamCopy = extractionResult.usedStreamCopy,
                    durationMs = measuredDurMs,
                    expectedDurationMs = expectedDurMs,
                    fileSizeBytes = finalSize,
                    metadata = verifiedMeta,
                    embeddedPictureCount = if (verifiedCover != null) 1 else 0,
                    coverPreviewPath = previewPath,
                    coverWidth = verifiedCover?.width ?: 0,
                    coverHeight = verifiedCover?.height ?: 0,
                    coverSizeBytes = verifiedCover?.sizeBytes ?: 0,
                    coverMimeType = verifiedCover?.mimeType.orEmpty(),
                    isPlayableVerified = true,
                    isMetadataVerified = true,
                    completedAtEpochMs = completedAt,
                    originalCoverSizeBytes = if (verifiedCover != null) measuredRawCoverBytes else 0L,
                    qualityComparison = qualityComparison,
                ),
            )
        } catch (_: ExtractionCancelledException) {
            savedOutput?.let { outputGateway.deleteOutput(it.uriString) }
            return SingleOutcome.Cancelled
        } catch (_: CancellationException) {
            savedOutput?.let { outputGateway.deleteOutput(it.uriString) }
            return SingleOutcome.Cancelled
        } catch (e: ExtractionFailedException) {
            savedOutput?.let { outputGateway.deleteOutput(it.uriString) }
            return SingleOutcome.Failure(e.message?.takeIf { it.isNotBlank() } ?: strings.unexpected("extraction"))
        } catch (e: Throwable) {
            savedOutput?.let { outputGateway.deleteOutput(it.uriString) }
            val detail = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
            return SingleOutcome.Failure(strings.unexpected(detail))
        } finally {
            runCatching { if (stagedFile.exists()) stagedFile.delete() }
            runCatching { if (verifyFile.exists()) verifyFile.delete() }
        }
    }

    private fun updateQueueProgress(
        itemId: String,
        status: ConversionItemStatus,
        progress: Float,
        etaMs: Long?,
    ) {
        _queue.update { list ->
            list.map { item ->
                if (item.id == itemId) {
                    item.copy(status = status, progress = progress, etaMs = etaMs, errorMessage = null)
                } else {
                    item
                }
            }
        }
    }

    private fun markItemStatus(
        itemId: String,
        status: ConversionItemStatus,
        errorMessage: String?,
    ) {
        _queue.update { list ->
            list.map { item ->
                if (item.id == itemId) {
                    item.copy(status = status, etaMs = null, errorMessage = errorMessage)
                } else {
                    item
                }
            }
        }
    }

    private fun computeEtaMs(elapsedMs: Long, progress: Float): Long? {
        if (elapsedMs < 800L || progress < 0.03f || progress >= 1f) return null
        val remaining = (elapsedMs * (1f - progress) / progress).toLong()
        return remaining.coerceIn(0L, 6L * 60L * 60L * 1000L)
    }
}
