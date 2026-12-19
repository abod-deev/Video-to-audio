package com.example.data.audio

import com.example.R
import com.example.domain.model.AudioFileDetails
import com.example.domain.model.AudioFormat
import com.example.domain.model.CoverChange
import com.example.domain.model.EmbeddedPicture
import com.example.domain.model.OperationKind
import com.example.domain.model.OriginalSafetyState
import com.example.domain.model.PipelineStep
import com.example.domain.model.ProcessingOutcome
import com.example.domain.model.SaveMode
import com.example.domain.model.StepStatus
import com.example.domain.model.TrackMetadata
import com.example.domain.model.VerificationReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID

/**
 * Coordinates safe, verified, offline audio file inspection, embedding, saving,
 * backup/rollback, and independent post-save read-back verification.
 */
class SafeAudioProcessor(
    private val gateway: AudioDocumentGateway,
    private val backend: AudioTagBackend,
) {

    suspend fun inspectAudioUri(uriString: String): Result<AudioFileDetails> = withContext(Dispatchers.IO) {
        val sessionDir = createSessionDir("inspect")
        try {
            gateway.tryPersistPermissions(uriString)
            val docMeta = gateway.queryDocumentMeta(uriString)
                ?: return@withContext Result.failure(
                    IllegalStateException(gateway.string(R.string.error_open_audio_failed)),
                )

            val rawCopy = File(sessionDir, "raw_input")
            val copiedBytes = gateway.copyFromUri(uriString, rawCopy)
            if (copiedBytes <= 0L) {
                return@withContext Result.failure(
                    IllegalStateException(gateway.string(R.string.error_open_audio_failed)),
                )
            }

            val header = AudioFormatDetector.readHeader(rawCopy, 64)
            val (format, rawExt) = AudioFormatDetector.detect(header, docMeta.displayName, docMeta.mimeType)
            val workExt = AudioFormatDetector.workingExtensionFor(format, rawExt, header)
            val typedFile = File(sessionDir, "audio.$workExt")
            if (!rawCopy.renameTo(typedFile)) {
                copyFile(rawCopy, typedFile)
                rawCopy.delete()
            }

            val inspectorResult = AudioContainerInspector.inspect(typedFile, format)
            val backendResult = if (format.isSupportedForEditing) {
                backend.read(typedFile, format, readPictures = true)
            } else {
                null
            }
            val systemProbe = gateway.probeWithSystemRetriever(typedFile)

            val pictures = when {
                inspectorResult.pictures.isNotEmpty() -> inspectorResult.pictures
                !backendResult?.pictures.isNullOrEmpty() -> backendResult!!.pictures
                else -> emptyList()
            }
            val pictureCount = maxOf(
                inspectorResult.pictures.size,
                backendResult?.pictures?.size ?: 0,
            )

            val primaryCover = pictures.firstOrNull { it.pictureType.equals("Front Cover", ignoreCase = true) }
                ?: pictures.firstOrNull()

            val title = firstNonBlank(
                backendResult?.metadata?.title,
                inspectorResult.metadata.title,
                systemProbe?.title,
            )
            val artist = firstNonBlank(
                backendResult?.metadata?.artist,
                inspectorResult.metadata.artist,
                systemProbe?.artist,
            )
            val album = firstNonBlank(
                backendResult?.metadata?.album,
                inspectorResult.metadata.album,
                systemProbe?.album,
            )

            val durationMs = firstPositive(
                systemProbe?.durationMs ?: 0L,
                inspectorResult.durationMs,
                backendResult?.durationMs ?: 0L,
            )
            val bitrateKbps = firstPositive(
                (backendResult?.bitrateKbps ?: 0).toLong(),
                (systemProbe?.bitrateKbps ?: 0).toLong(),
            ).toInt()
            val sampleRateHz = firstPositive(
                (backendResult?.sampleRateHz ?: 0).toLong(),
                inspectorResult.sampleRateHz.toLong(),
            ).toInt()

            Result.success(
                AudioFileDetails(
                    uriString = uriString,
                    displayName = docMeta.displayName,
                    format = format,
                    rawExtension = rawExt,
                    fileSizeBytes = if (docMeta.sizeBytes > 0L) docMeta.sizeBytes else copiedBytes,
                    durationMs = durationMs,
                    bitrateKbps = bitrateKbps,
                    sampleRateHz = sampleRateHz,
                    metadata = TrackMetadata(title = title, artist = artist, album = album),
                    existingCover = primaryCover,
                    existingCoverCount = pictureCount,
                    canOverwriteOriginal = docMeta.supportsWrite,
                ),
            )
        } catch (t: Throwable) {
            Result.failure(
                IllegalStateException(
                    t.message?.takeIf { it.isNotBlank() }
                        ?: gateway.string(R.string.error_open_audio_failed),
                    t,
                ),
            )
        } finally {
            sessionDir.deleteRecursively()
        }
    }

    fun processAndVerify(
        source: AudioFileDetails,
        targetMetadata: TrackMetadata,
        coverChange: CoverChange,
        saveMode: SaveMode,
        destinationUriString: String,
        destinationDisplayName: String,
    ): Flow<ProcessingOutcome> = flow {
        val steps = LinkedHashMap<PipelineStep, StepStatus>().apply {
            PipelineStep.entries.forEach { put(it, StepStatus.PENDING) }
        }
        fun snapshot() = LinkedHashMap(steps)

        var currentStep = PipelineStep.BACKUP_ORIGINAL
        var destinationTouched = false
        val sessionDir = createSessionDir("process")
        val backupFile = File(sessionDir, "original_backup.bin")

        suspend fun fail(
            message: String,
            safetyState: OriginalSafetyState,
        ): ProcessingOutcome.Failure {
            steps[currentStep] = StepStatus.FAILED
            return ProcessingOutcome.Failure(
                steps = snapshot(),
                message = message,
                safetyState = safetyState,
            )
        }

        fun attemptRestoreIfNeeded(): OriginalSafetyState {
            if (!destinationTouched || saveMode != SaveMode.OVERWRITE_ORIGINAL) {
                return OriginalSafetyState.UNTOUCHED
            }
            return runCatching {
                val restored = gateway.copyToUri(backupFile, source.uriString)
                if (restored == backupFile.length()) {
                    OriginalSafetyState.RESTORED_FROM_BACKUP
                } else {
                    OriginalSafetyState.RESTORE_FAILED
                }
            }.getOrDefault(OriginalSafetyState.RESTORE_FAILED)
        }

        try {
            if (!source.format.isSupportedForEditing) {
                emit(
                    fail(
                        gateway.string(R.string.error_unsupported_format, source.rawExtension.uppercase()),
                        OriginalSafetyState.UNTOUCHED,
                    ),
                )
                return@flow
            }

            // 1. Safe backup of original file.
            currentStep = PipelineStep.BACKUP_ORIGINAL
            steps[currentStep] = StepStatus.RUNNING
            emit(ProcessingOutcome.InProgress(snapshot()))

            val originalCopiedBytes = gateway.copyFromUri(source.uriString, backupFile)
            if (originalCopiedBytes <= 0L) {
                emit(fail(gateway.string(R.string.error_open_audio_failed), OriginalSafetyState.UNTOUCHED))
                return@flow
            }
            val header = AudioFormatDetector.readHeader(backupFile, 64)
            val workExt = AudioFormatDetector.workingExtensionFor(source.format, source.rawExtension, header)
            val workingFile = File(sessionDir, "working.$workExt")
            copyFile(backupFile, workingFile)

            steps[currentStep] = StepStatus.DONE

            // 2. Fingerprint audio payload before modifying metadata.
            currentStep = PipelineStep.FINGERPRINT_AUDIO
            steps[currentStep] = StepStatus.RUNNING
            emit(ProcessingOutcome.InProgress(snapshot()))

            val preInspection = AudioContainerInspector.inspect(workingFile, source.format)
            if (preInspection.structuralError == ContainerStructuralError.UNSUPPORTED_CONTAINER) {
                emit(
                    fail(
                        gateway.string(R.string.error_unsupported_format, source.format.label),
                        OriginalSafetyState.UNTOUCHED,
                    ),
                )
                return@flow
            }
            steps[currentStep] = StepStatus.DONE

            // 3. Embed metadata and cover art into the isolated working file.
            currentStep = PipelineStep.EMBED_TAGS_AND_COVER
            steps[currentStep] = StepStatus.RUNNING
            emit(ProcessingOutcome.InProgress(snapshot()))

            val normalizedTarget = TrackMetadata(
                title = targetMetadata.title.trim(),
                artist = targetMetadata.artist.trim(),
                album = targetMetadata.album.trim(),
            )
            val metadataChanged = normalizedTarget != TrackMetadata(
                title = source.metadata.title.trim(),
                artist = source.metadata.artist.trim(),
                album = source.metadata.album.trim(),
            )
            if (metadataChanged) {
                val ok = backend.writeMetadata(workingFile, source.format, normalizedTarget)
                if (!ok) {
                    emit(fail(gateway.string(R.string.error_taglib_write_failed), OriginalSafetyState.UNTOUCHED))
                    return@flow
                }
            }

            when (coverChange) {
                CoverChange.Unchanged -> Unit
                CoverChange.Remove -> {
                    val ok = backend.writePictures(workingFile, source.format, emptyList())
                    if (!ok) {
                        emit(fail(gateway.string(R.string.error_taglib_picture_failed), OriginalSafetyState.UNTOUCHED))
                        return@flow
                    }
                }
                is CoverChange.Replace -> {
                    val ok = backend.writePictures(workingFile, source.format, listOf(coverChange.picture))
                    if (!ok) {
                        emit(fail(gateway.string(R.string.error_taglib_picture_failed), OriginalSafetyState.UNTOUCHED))
                        return@flow
                    }
                }
            }

            // Pre-flight verification on the isolated working file BEFORE touching destination.
            val stagedCheck = verifyWrittenFile(
                file = workingFile,
                format = source.format,
                expectedAudioSha256 = preInspection.audioPayloadSha256,
                coverChange = coverChange,
                metadataChanged = metadataChanged,
                expectedMetadata = normalizedTarget,
            )
            if (stagedCheck is VerificationResult.Invalid) {
                emit(fail(stagedCheck.errorMessage, OriginalSafetyState.UNTOUCHED))
                return@flow
            }
            val expectedFinalSize = workingFile.length()
            steps[currentStep] = StepStatus.DONE

            // 4. Write verified working file to the user's destination URI.
            currentStep = PipelineStep.WRITE_DESTINATION
            steps[currentStep] = StepStatus.RUNNING
            emit(ProcessingOutcome.InProgress(snapshot()))

            if (saveMode == SaveMode.OVERWRITE_ORIGINAL) {
                destinationTouched = true
            }
            val writtenBytes = gateway.copyToUri(workingFile, destinationUriString)
            if (writtenBytes != expectedFinalSize) {
                emit(fail(gateway.string(R.string.error_write_size_mismatch), attemptRestoreIfNeeded()))
                return@flow
            }
            if (saveMode == SaveMode.SAVE_COPY) {
                gateway.tryPersistPermissions(destinationUriString)
            }
            steps[currentStep] = StepStatus.DONE

            // 5. Re-read the ACTUAL saved destination URI from storage and verify embedded cover.
            currentStep = PipelineStep.VERIFY_COVER_READBACK
            steps[currentStep] = StepStatus.RUNNING
            emit(ProcessingOutcome.InProgress(snapshot()))

            val readbackFile = File(sessionDir, "readback.$workExt")
            val readbackBytes = gateway.copyFromUri(destinationUriString, readbackFile)
            if (readbackBytes != expectedFinalSize) {
                emit(fail(gateway.string(R.string.error_write_size_mismatch), attemptRestoreIfNeeded()))
                return@flow
            }

            val finalCheck = verifyWrittenFile(
                file = readbackFile,
                format = source.format,
                expectedAudioSha256 = preInspection.audioPayloadSha256,
                coverChange = coverChange,
                metadataChanged = metadataChanged,
                expectedMetadata = normalizedTarget,
            )
            if (finalCheck is VerificationResult.Invalid) {
                if (finalCheck.isIntegrityStep) {
                    steps[PipelineStep.VERIFY_COVER_READBACK] = StepStatus.DONE
                    currentStep = PipelineStep.VERIFY_INTEGRITY
                }
                emit(fail(finalCheck.errorMessage, attemptRestoreIfNeeded()))
                return@flow
            }
            val valid = finalCheck as VerificationResult.Valid
            steps[PipelineStep.VERIFY_COVER_READBACK] = StepStatus.DONE

            // 6. Final integrity & system MediaMetadataRetriever confirmation.
            currentStep = PipelineStep.VERIFY_INTEGRITY
            steps[currentStep] = StepStatus.RUNNING
            emit(ProcessingOutcome.InProgress(snapshot()))

            val systemProbe = gateway.probeWithSystemRetriever(readbackFile)
            val systemDetected = if (coverChange is CoverChange.Replace) {
                systemProbe?.embeddedPictureBytes?.contentEquals(coverChange.picture.data)
            } else {
                null
            }
            steps[currentStep] = StepStatus.DONE

            val resolvedDestName = gateway.queryDocumentMeta(destinationUriString)?.displayName
                ?.takeIf { it.isNotBlank() }
                ?: destinationDisplayName

            val operationKind = determineOperationKind(source.existingCoverCount > 0, coverChange)

            emit(
                ProcessingOutcome.Success(
                    steps = snapshot(),
                    report = VerificationReport(
                        format = source.format,
                        saveMode = saveMode,
                        operationKind = operationKind,
                        destinationUriString = destinationUriString,
                        destinationDisplayName = resolvedDestName,
                        originalSizeBytes = originalCopiedBytes,
                        finalSizeBytes = readbackBytes,
                        embeddedPictureCount = valid.pictureCount,
                        verifiedCover = valid.verifiedCover,
                        verifiedMetadata = valid.verifiedMetadata,
                        audioPayloadSha256 = valid.audioPayloadSha256,
                        audioPayloadMatched = true,
                        systemRetrieverDetectedCover = systemDetected,
                        processedAtEpochMs = System.currentTimeMillis(),
                    ),
                ),
            )
        } catch (t: Throwable) {
            val detail = t.message?.takeIf { it.isNotBlank() }
                ?: t::class.java.simpleName
            emit(fail(gateway.string(R.string.error_unexpected, detail), attemptRestoreIfNeeded()))
        } finally {
            sessionDir.deleteRecursively()
        }
    }.flowOn(Dispatchers.IO)

    private sealed interface VerificationResult {
        data class Valid(
            val pictureCount: Int,
            val verifiedCover: EmbeddedPicture?,
            val verifiedMetadata: TrackMetadata,
            val audioPayloadSha256: String,
        ) : VerificationResult

        data class Invalid(
            val errorMessage: String,
            val isIntegrityStep: Boolean,
        ) : VerificationResult
    }

    private fun verifyWrittenFile(
        file: File,
        format: AudioFormat,
        expectedAudioSha256: String,
        coverChange: CoverChange,
        metadataChanged: Boolean,
        expectedMetadata: TrackMetadata,
    ): VerificationResult {
        val inspected = AudioContainerInspector.inspect(file, format)
        val backendRead = backend.read(file, format, readPictures = true)

        when (inspected.structuralError) {
            ContainerStructuralError.MP4_INVALID_CHUNK_OFFSETS -> {
                return VerificationResult.Invalid(
                    gateway.string(R.string.error_verify_offsets_invalid),
                    isIntegrityStep = true,
                )
            }
            ContainerStructuralError.OGG_INVALID_CRC -> {
                return VerificationResult.Invalid(
                    gateway.string(R.string.error_verify_crc_invalid),
                    isIntegrityStep = true,
                )
            }
            ContainerStructuralError.UNSUPPORTED_CONTAINER -> {
                return VerificationResult.Invalid(
                    gateway.string(R.string.error_unsupported_format, format.label),
                    isIntegrityStep = false,
                )
            }
            null -> Unit
        }

        val inspectedCount = inspected.pictures.size
        val backendCount = backendRead?.pictures?.size
        val maxCount = maxOf(inspectedCount, backendCount ?: 0)

        var verifiedCover: EmbeddedPicture? = inspected.pictures.firstOrNull()
            ?: backendRead?.pictures?.firstOrNull()

        when (coverChange) {
            is CoverChange.Replace -> {
                val expectedHash = AudioContainerInspector.sha256Hex(coverChange.picture.data)
                if (inspectedCount == 0 && (backendCount == null || backendCount == 0)) {
                    return VerificationResult.Invalid(
                        gateway.string(R.string.error_verify_cover_missing),
                        isIntegrityStep = false,
                    )
                }
                if (inspectedCount == 0) {
                    return VerificationResult.Invalid(
                        gateway.string(R.string.error_verify_cover_missing),
                        isIntegrityStep = false,
                    )
                }
                if (maxCount > 1) {
                    return VerificationResult.Invalid(
                        gateway.string(R.string.error_verify_duplicate_covers, maxCount),
                        isIntegrityStep = true,
                    )
                }
                val readPic = inspected.pictures.first()
                val actualHash = AudioContainerInspector.sha256Hex(readPic.data)
                if (actualHash != expectedHash) {
                    return VerificationResult.Invalid(
                        gateway.string(R.string.error_verify_cover_mismatch),
                        isIntegrityStep = false,
                    )
                }
                if (backendRead != null) {
                    if (backendRead.pictures.size != 1 ||
                        AudioContainerInspector.sha256Hex(backendRead.pictures.first().data) != expectedHash
                    ) {
                        return VerificationResult.Invalid(
                            gateway.string(R.string.error_verify_cover_mismatch),
                            isIntegrityStep = false,
                        )
                    }
                }
                verifiedCover = readPic.copy(
                    width = if (readPic.width > 0) readPic.width else coverChange.picture.width,
                    height = if (readPic.height > 0) readPic.height else coverChange.picture.height,
                )
            }
            CoverChange.Remove -> {
                if (inspectedCount > 0 || (backendCount != null && backendCount > 0)) {
                    return VerificationResult.Invalid(
                        gateway.string(R.string.error_verify_cover_not_removed),
                        isIntegrityStep = false,
                    )
                }
                verifiedCover = null
            }
            CoverChange.Unchanged -> Unit
        }

        if (inspected.audioPayloadSha256 != expectedAudioSha256) {
            return VerificationResult.Invalid(
                gateway.string(R.string.error_verify_audio_changed),
                isIntegrityStep = true,
            )
        }

        val readMetadata = backendRead?.metadata ?: inspected.metadata
        if (metadataChanged) {
            val titleOk = readMetadata.title.trim() == expectedMetadata.title
            val artistOk = readMetadata.artist.trim() == expectedMetadata.artist
            val albumOk = readMetadata.album.trim() == expectedMetadata.album
            if (!titleOk || !artistOk || !albumOk) {
                return VerificationResult.Invalid(
                    gateway.string(R.string.error_verify_metadata_mismatch),
                    isIntegrityStep = true,
                )
            }
        }

        return VerificationResult.Valid(
            pictureCount = maxCount,
            verifiedCover = verifiedCover,
            verifiedMetadata = readMetadata,
            audioPayloadSha256 = inspected.audioPayloadSha256,
        )
    }

    private fun determineOperationKind(hadExistingCover: Boolean, coverChange: CoverChange): OperationKind =
        when (coverChange) {
            is CoverChange.Replace -> if (hadExistingCover) OperationKind.REPLACE_COVER else OperationKind.ADD_COVER
            CoverChange.Remove -> OperationKind.REMOVE_COVER
            CoverChange.Unchanged -> OperationKind.EDIT_METADATA
        }

    private fun createSessionDir(prefix: String): File {
        val dir = File(gateway.workRootDir, "${prefix}_${UUID.randomUUID()}")
        dir.mkdirs()
        return dir
    }

    private fun copyFile(src: File, dst: File) {
        FileInputStream(src).use { input ->
            FileOutputStream(dst).use { output ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    output.write(buf, 0, read)
                }
                output.flush()
            }
        }
    }

    private fun firstNonBlank(vararg values: String?): String =
        values.firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()

    private fun firstPositive(vararg values: Long): Long =
        values.firstOrNull { it > 0L } ?: 0L
}
