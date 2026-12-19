package com.example.ui

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.audio.AudioFormatDetector
import com.example.data.audio.SafeAudioProcessor
import com.example.data.image.CoverImageProcessor
import com.example.data.image.CropTransform
import com.example.data.image.LoadedSourceImage
import com.example.data.local.HistoryRepository
import com.example.data.local.ProcessedFileEntity
import com.example.data.local.QualityPreferences
import com.example.data.local.QualityStorageSettings
import com.example.data.local.ThemePreferences
import com.example.di.AppContainer
import com.example.domain.model.AudioFileDetails
import com.example.domain.model.CoverChange
import com.example.domain.model.CoverImageFormat
import com.example.domain.model.CoverJpegQuality
import com.example.domain.model.CoverOutputSize
import com.example.domain.model.HistoryItem
import com.example.domain.model.OperationKind
import com.example.domain.model.ProcessingOutcome
import com.example.domain.model.SaveMode
import com.example.domain.model.ThemeMode
import com.example.domain.model.TrackMetadata
import com.example.video.model.M4aBitrate
import com.example.video.model.Mp3Bitrate
import com.example.video.model.OutputAudioFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class CoverEditorState(
    val sourceImage: LoadedSourceImage? = null,
    val displayBitmap: Bitmap? = null,
    val transform: CropTransform = CropTransform(),
    val outputSize: CoverOutputSize = CoverOutputSize.ORIGINAL,
    val outputFormat: CoverImageFormat = CoverImageFormat.JPEG,
    val jpegQuality: Int = CoverJpegQuality.DEFAULT.percent,
    val hasTransparency: Boolean = false,
    val originalImageSizeBytes: Long = 0L,
    val isLoadingImage: Boolean = false,
    val isApplying: Boolean = false,
)

data class StudioUiState(
    val isLoadingAudio: Boolean = false,
    val currentFile: AudioFileDetails? = null,
    val existingCoverBitmap: Bitmap? = null,
    val stagedCoverBitmap: Bitmap? = null,
    val ambientTintArgb: Int? = null,
    val coverChange: CoverChange = CoverChange.Unchanged,
    val editedMetadata: TrackMetadata = TrackMetadata("", "", ""),
    val coverEditor: CoverEditorState = CoverEditorState(),
    val processingOutcome: ProcessingOutcome? = null,
    val lastSaveMode: SaveMode? = null,
    val lastDestinationUri: String? = null,
    val lastDestinationName: String? = null,
) {
    val hasMetadataChanges: Boolean
        get() {
            val file = currentFile ?: return false
            return editedMetadata.title.trim() != file.metadata.title.trim() ||
                editedMetadata.artist.trim() != file.metadata.artist.trim() ||
                editedMetadata.album.trim() != file.metadata.album.trim()
        }

    val hasPendingChanges: Boolean
        get() = coverChange !is CoverChange.Unchanged || hasMetadataChanges

    val canSave: Boolean
        get() = currentFile?.format?.isSupportedForEditing == true && hasPendingChanges

    val isProcessingActive: Boolean
        get() = processingOutcome is ProcessingOutcome.InProgress
}

class StudioViewModel(
    application: Application,
    private val processor: SafeAudioProcessor,
    private val historyRepository: HistoryRepository,
    private val themePreferences: ThemePreferences,
    private val qualityPreferences: QualityPreferences,
) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(StudioUiState())
    val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val themeMode: StateFlow<ThemeMode> = themePreferences.themeMode.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = ThemeMode.DARK,
    )

    val qualitySettings: StateFlow<QualityStorageSettings> = qualityPreferences.settings.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = QualityStorageSettings(),
    )

    val allHistory: StateFlow<List<HistoryItem>> = historyRepository.allItems.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    val recentHistory: StateFlow<List<HistoryItem>> = historyRepository.recentItems(3).stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList(),
    )

    private var processingJob: Job? = null

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch {
            themePreferences.setThemeMode(mode)
        }
    }

    fun setDefaultOutputFormat(format: OutputAudioFormat) {
        viewModelScope.launch { qualityPreferences.setDefaultOutputFormat(format) }
    }

    fun setDefaultMp3Bitrate(bitrate: Mp3Bitrate) {
        viewModelScope.launch { qualityPreferences.setDefaultMp3Bitrate(bitrate) }
    }

    fun setDefaultM4aBitrate(bitrate: M4aBitrate) {
        viewModelScope.launch { qualityPreferences.setDefaultM4aBitrate(bitrate) }
    }

    fun setPreserveOriginalCodec(preserve: Boolean) {
        viewModelScope.launch { qualityPreferences.setPreserveOriginalCodec(preserve) }
    }

    fun setDefaultAspectRatio(ratio: com.example.domain.model.CoverAspectRatio) {
        viewModelScope.launch { qualityPreferences.setDefaultAspectRatio(ratio) }
    }

    fun setDefaultFitMode(mode: com.example.domain.model.CoverFitMode) {
        viewModelScope.launch { qualityPreferences.setDefaultFitMode(mode) }
    }

    fun setDefaultCoverSize(size: CoverOutputSize) {
        viewModelScope.launch { qualityPreferences.setDefaultCoverSize(size) }
    }

    fun setDefaultJpegQuality(percent: Int) {
        viewModelScope.launch { qualityPreferences.setJpegQuality(percent) }
    }

    fun setCreateCompressedCopy(compressed: Boolean) {
        viewModelScope.launch { qualityPreferences.setCreateCompressedCopy(compressed) }
    }

    private fun defaultCoverEditorState(): CoverEditorState {
        val qs = qualitySettings.value
        val size = if (qs.createCompressedCopy) qs.defaultCoverSize else CoverOutputSize.ORIGINAL
        return CoverEditorState(
            transform = CropTransform(
                aspectRatio = qs.defaultAspectRatio,
                fitMode = qs.defaultFitMode,
            ),
            outputSize = size,
            jpegQuality = qs.jpegQualityPercent,
        )
    }

    fun loadExistingCoverIntoEditor() {
        val state = _uiState.value
        val bmp = when (state.coverChange) {
            is CoverChange.Replace -> state.stagedCoverBitmap ?: state.existingCoverBitmap
            else -> state.existingCoverBitmap
        } ?: return
        val pic = when (val ch = state.coverChange) {
            is CoverChange.Replace -> ch.picture
            else -> state.currentFile?.existingCover
        }
        val origBytes = pic?.sizeBytes?.toLong() ?: 0L
        val qs = qualitySettings.value
        viewModelScope.launch {
            val hasAlpha = withContext(Dispatchers.Default) {
                CoverImageProcessor.hasVisibleTransparency(bmp)
            }
            val fmt = if (hasAlpha || pic?.mimeType == CoverImageFormat.PNG.mimeType) {
                CoverImageFormat.PNG
            } else {
                CoverImageFormat.JPEG
            }
            _uiState.update {
                it.copy(
                    coverEditor = it.coverEditor.copy(
                        sourceImage = LoadedSourceImage(
                            uriString = state.currentFile?.uriString.orEmpty(),
                            previewBitmap = bmp,
                            originalWidth = bmp.width,
                            originalHeight = bmp.height,
                        ),
                        displayBitmap = bmp,
                        transform = CropTransform(
                            aspectRatio = qs.defaultAspectRatio,
                            fitMode = qs.defaultFitMode,
                        ),
                        outputSize = if (qs.createCompressedCopy) qs.defaultCoverSize else CoverOutputSize.ORIGINAL,
                        outputFormat = fmt,
                        hasTransparency = hasAlpha,
                        originalImageSizeBytes = origBytes,
                        isLoadingImage = false,
                    ),
                )
            }
        }
    }

    fun openAudioUri(uri: Uri, onLoaded: () -> Unit) {
        if (_uiState.value.isLoadingAudio) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingAudio = true) }
            val result = processor.inspectAudioUri(uri.toString())
            result.fold(
                onSuccess = { details ->
                    val existingBitmap = details.existingCover?.let { pic ->
                        withContext(Dispatchers.Default) {
                            CoverImageProcessor.decodeDisplayBitmap(pic.data, 1024)
                        }
                    }
                    val tint = existingBitmap?.let { bmp ->
                        withContext(Dispatchers.Default) {
                            CoverImageProcessor.extractAmbientTintArgb(bmp)
                        }
                    }
                    _uiState.update {
                        it.copy(
                            isLoadingAudio = false,
                            currentFile = details,
                            existingCoverBitmap = existingBitmap,
                            stagedCoverBitmap = null,
                            ambientTintArgb = tint,
                            coverChange = CoverChange.Unchanged,
                            editedMetadata = details.metadata,
                            coverEditor = defaultCoverEditorState(),
                            processingOutcome = null,
                        )
                    }
                    onLoaded()
                },
                onFailure = { error ->
                    _uiState.update { it.copy(isLoadingAudio = false) }
                    val msg = error.message?.takeIf { it.isNotBlank() }
                        ?: getApplication<Application>().getString(R.string.error_open_audio_failed)
                    _messages.tryEmit(msg)
                },
            )
        }
    }

    fun reopenHistoryItem(item: HistoryItem, onLoaded: () -> Unit) {
        if (_uiState.value.isLoadingAudio) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingAudio = true) }
            val result = processor.inspectAudioUri(item.fileUriString)
            result.fold(
                onSuccess = { details ->
                    val existingBitmap = details.existingCover?.let { pic ->
                        withContext(Dispatchers.Default) {
                            CoverImageProcessor.decodeDisplayBitmap(pic.data, 1024)
                        }
                    }
                    val tint = existingBitmap?.let { bmp ->
                        withContext(Dispatchers.Default) {
                            CoverImageProcessor.extractAmbientTintArgb(bmp)
                        }
                    }
                    _uiState.update {
                        it.copy(
                            isLoadingAudio = false,
                            currentFile = details,
                            existingCoverBitmap = existingBitmap,
                            stagedCoverBitmap = null,
                            ambientTintArgb = tint,
                            coverChange = CoverChange.Unchanged,
                            editedMetadata = details.metadata,
                            coverEditor = defaultCoverEditorState(),
                            processingOutcome = null,
                        )
                    }
                    onLoaded()
                },
                onFailure = {
                    _uiState.update { it.copy(isLoadingAudio = false) }
                    _messages.tryEmit(
                        getApplication<Application>().getString(R.string.error_reopen_expired),
                    )
                },
            )
        }
    }

    fun loadCoverImageUri(uri: Uri) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(coverEditor = it.coverEditor.copy(isLoadingImage = true))
            }
            val loadedWithMeta = withContext(Dispatchers.IO) {
                runCatching {
                    val resolver = getApplication<Application>().contentResolver
                    val origBytes = resolver.openAssetFileDescriptor(uri, "r")?.use { afd ->
                        afd.length.takeIf { it > 0L } ?: 0L
                    } ?: 0L
                    val src = CoverImageProcessor.loadSourceImage(resolver, uri)
                        ?: return@runCatching null
                    val hasAlpha = CoverImageProcessor.hasVisibleTransparency(src.previewBitmap)
                    Triple(src, hasAlpha, origBytes)
                }.getOrNull()
            }
            if (loadedWithMeta == null) {
                _uiState.update {
                    it.copy(coverEditor = it.coverEditor.copy(isLoadingImage = false))
                }
                _messages.tryEmit(
                    getApplication<Application>().getString(R.string.error_open_image_failed),
                )
            } else {
                val (loaded, hasAlpha, origBytes) = loadedWithMeta
                val suggestedFmt = if (hasAlpha) CoverImageFormat.PNG else CoverImageFormat.JPEG
                val qs = qualitySettings.value
                _uiState.update {
                    it.copy(
                        coverEditor = it.coverEditor.copy(
                            sourceImage = loaded,
                            displayBitmap = loaded.previewBitmap,
                            transform = CropTransform(
                                aspectRatio = qs.defaultAspectRatio,
                                fitMode = qs.defaultFitMode,
                            ),
                            outputFormat = suggestedFmt,
                            hasTransparency = hasAlpha,
                            originalImageSizeBytes = origBytes,
                            isLoadingImage = false,
                        ),
                    )
                }
            }
        }
    }

    fun updateCropTransform(transform: CropTransform) {
        _uiState.update {
            it.copy(coverEditor = it.coverEditor.copy(transform = transform))
        }
    }

    fun rotateCoverImage(clockwise: Boolean) {
        val current = _uiState.value.coverEditor.displayBitmap ?: return
        viewModelScope.launch {
            val rotated = withContext(Dispatchers.Default) {
                CoverImageProcessor.rotateBitmap90(current, clockwise)
            }
            _uiState.update {
                it.copy(
                    coverEditor = it.coverEditor.copy(
                        displayBitmap = rotated,
                        transform = it.coverEditor.transform.copy(
                            scale = 1f,
                            offsetXFraction = 0f,
                            offsetYFraction = 0f,
                        ),
                    ),
                )
            }
        }
    }

    fun resetCropTransform() {
        _uiState.update {
            val orig = it.coverEditor.sourceImage?.previewBitmap ?: it.coverEditor.displayBitmap
            it.copy(
                coverEditor = it.coverEditor.copy(
                    displayBitmap = orig,
                    transform = CropTransform(),
                    outputSize = CoverOutputSize.ORIGINAL,
                ),
            )
        }
    }

    fun setOutputSize(size: CoverOutputSize) {
        _uiState.update {
            it.copy(coverEditor = it.coverEditor.copy(outputSize = size))
        }
    }

    fun setOutputFormat(format: CoverImageFormat) {
        _uiState.update {
            it.copy(coverEditor = it.coverEditor.copy(outputFormat = format))
        }
    }

    fun setJpegQuality(percent: Int) {
        _uiState.update {
            it.copy(coverEditor = it.coverEditor.copy(jpegQuality = percent.coerceIn(50, 100)))
        }
    }

    fun restoreCoverEditor(snapshot: CoverEditorState) {
        _uiState.update {
            it.copy(
                coverEditor = snapshot.copy(
                    isLoadingImage = false,
                    isApplying = false,
                ),
            )
        }
    }

    fun applyCroppedCover(onApplied: () -> Unit) {
        val editor = _uiState.value.coverEditor
        val bitmap = editor.displayBitmap ?: return
        if (editor.isApplying) return

        viewModelScope.launch {
            _uiState.update { it.copy(coverEditor = it.coverEditor.copy(isApplying = true)) }
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    val encoded = CoverImageProcessor.cropAndEncode(
                        source = bitmap,
                        transform = editor.transform,
                        outputSize = editor.outputSize,
                        format = editor.outputFormat,
                        jpegQuality = editor.jpegQuality,
                        preserveTransparency = true,
                    )
                    val preview = CoverImageProcessor.decodeDisplayBitmap(encoded.data, 1024)
                    val tint = preview?.let { CoverImageProcessor.extractAmbientTintArgb(it) }
                    Triple(encoded, preview, tint)
                }
            }
            result.fold(
                onSuccess = { (picture, preview, tint) ->
                    _uiState.update {
                        it.copy(
                            coverChange = CoverChange.Replace(picture),
                            stagedCoverBitmap = preview,
                            ambientTintArgb = tint,
                            coverEditor = it.coverEditor.copy(isApplying = false),
                        )
                    }
                    onApplied()
                },
                onFailure = {
                    _uiState.update { it.copy(coverEditor = it.coverEditor.copy(isApplying = false)) }
                    _messages.tryEmit(
                        getApplication<Application>().getString(R.string.error_crop_image_failed),
                    )
                },
            )
        }
    }

    fun stageRemoveCover() {
        _uiState.update {
            it.copy(
                coverChange = CoverChange.Remove,
                stagedCoverBitmap = null,
                ambientTintArgb = null,
            )
        }
    }

    fun undoCoverChange() {
        val existingBmp = _uiState.value.existingCoverBitmap
        viewModelScope.launch {
            val tint = existingBmp?.let {
                withContext(Dispatchers.Default) { CoverImageProcessor.extractAmbientTintArgb(it) }
            }
            _uiState.update {
                it.copy(
                    coverChange = CoverChange.Unchanged,
                    stagedCoverBitmap = null,
                    ambientTintArgb = tint,
                )
            }
        }
    }

    fun applyMetadataEdits(metadata: TrackMetadata) {
        _uiState.update { it.copy(editedMetadata = metadata) }
    }

    fun suggestedCopyName(): String {
        val file = _uiState.value.currentFile ?: return "audio_cover.mp3"
        return AudioFormatDetector.suggestCopyFileName(file.displayName, file.format)
    }

    fun currentFileMimeType(): String =
        _uiState.value.currentFile?.format?.mimeType ?: "audio/mpeg"

    fun startSaveCopy(destinationUri: Uri, onStarted: () -> Unit) {
        val name = suggestedCopyName()
        launchProcessing(
            saveMode = SaveMode.SAVE_COPY,
            destinationUriString = destinationUri.toString(),
            destinationDisplayName = name,
            onStarted = onStarted,
        )
    }

    fun startOverwriteOriginal(onStarted: () -> Unit) {
        val file = _uiState.value.currentFile ?: return
        launchProcessing(
            saveMode = SaveMode.OVERWRITE_ORIGINAL,
            destinationUriString = file.uriString,
            destinationDisplayName = file.displayName,
            onStarted = onStarted,
        )
    }

    fun retryLastSave() {
        val state = _uiState.value
        val mode = state.lastSaveMode ?: return
        val destUri = state.lastDestinationUri ?: return
        val destName = state.lastDestinationName ?: return
        launchProcessing(mode, destUri, destName, onStarted = {})
    }

    private fun launchProcessing(
        saveMode: SaveMode,
        destinationUriString: String,
        destinationDisplayName: String,
        onStarted: () -> Unit,
    ) {
        val state = _uiState.value
        val source = state.currentFile ?: return
        if (state.isProcessingActive) return

        processingJob?.cancel()
        _uiState.update {
            it.copy(
                lastSaveMode = saveMode,
                lastDestinationUri = destinationUriString,
                lastDestinationName = destinationDisplayName,
            )
        }
        onStarted()

        processingJob = viewModelScope.launch {
            processor.processAndVerify(
                source = source,
                targetMetadata = state.editedMetadata,
                coverChange = state.coverChange,
                saveMode = saveMode,
                destinationUriString = destinationUriString,
                destinationDisplayName = destinationDisplayName,
            ).collect { outcome ->
                _uiState.update { it.copy(processingOutcome = outcome) }
                when (outcome) {
                    is ProcessingOutcome.Success -> {
                        val report = outcome.report
                        historyRepository.record(
                            item = ProcessedFileEntity(
                                fileUriString = report.destinationUriString,
                                displayName = report.destinationDisplayName,
                                title = report.verifiedMetadata.title,
                                artist = report.verifiedMetadata.artist,
                                album = report.verifiedMetadata.album,
                                formatName = report.format.name,
                                operationKindName = report.operationKind.name,
                                saveModeName = report.saveMode.name,
                                verified = true,
                                errorMessage = null,
                                originalSizeBytes = report.originalSizeBytes,
                                finalSizeBytes = report.finalSizeBytes,
                                embeddedPictureCount = report.embeddedPictureCount,
                                coverWidth = report.verifiedCover?.width ?: 0,
                                coverHeight = report.verifiedCover?.height ?: 0,
                                coverSizeBytes = report.verifiedCover?.sizeBytes ?: 0,
                                coverMimeType = report.verifiedCover?.mimeType.orEmpty(),
                                audioIntegrityMatched = report.audioPayloadMatched,
                                thumbnailPath = null,
                                processedAtEpochMs = report.processedAtEpochMs,
                            ),
                            coverImageBytes = report.verifiedCover?.data,
                        )
                    }
                    is ProcessingOutcome.Failure -> {
                        val opKind = when (state.coverChange) {
                            is CoverChange.Replace -> if (source.existingCoverCount > 0) {
                                OperationKind.REPLACE_COVER
                            } else {
                                OperationKind.ADD_COVER
                            }
                            CoverChange.Remove -> OperationKind.REMOVE_COVER
                            CoverChange.Unchanged -> OperationKind.EDIT_METADATA
                        }
                        historyRepository.record(
                            item = ProcessedFileEntity(
                                fileUriString = source.uriString,
                                displayName = destinationDisplayName,
                                title = state.editedMetadata.title.trim(),
                                artist = state.editedMetadata.artist.trim(),
                                album = state.editedMetadata.album.trim(),
                                formatName = source.format.name,
                                operationKindName = opKind.name,
                                saveModeName = saveMode.name,
                                verified = false,
                                errorMessage = outcome.message,
                                originalSizeBytes = source.fileSizeBytes,
                                finalSizeBytes = source.fileSizeBytes,
                                embeddedPictureCount = source.existingCoverCount,
                                coverWidth = 0,
                                coverHeight = 0,
                                coverSizeBytes = 0,
                                coverMimeType = "",
                                audioIntegrityMatched = false,
                                thumbnailPath = null,
                                processedAtEpochMs = System.currentTimeMillis(),
                            ),
                            coverImageBytes = source.existingCover?.data,
                        )
                    }
                    is ProcessingOutcome.InProgress -> Unit
                }
            }
        }
    }

    fun reloadVerifiedFileIntoDetails(onLoaded: () -> Unit) {
        val success = _uiState.value.processingOutcome as? ProcessingOutcome.Success ?: return
        openAudioUri(Uri.parse(success.report.destinationUriString), onLoaded)
    }

    fun clearSession() {
        _uiState.update { StudioUiState() }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch {
            historyRepository.deleteById(id)
        }
    }

    fun clearAllHistory() {
        viewModelScope.launch {
            historyRepository.clearAll()
        }
    }

    fun emitMessage(message: String) {
        _messages.tryEmit(message)
    }

    class Factory(
        private val application: Application,
        private val container: AppContainer,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return StudioViewModel(
                application = application,
                processor = container.audioProcessor,
                historyRepository = container.historyRepository,
                themePreferences = container.themePreferences,
                qualityPreferences = container.qualityPreferences,
            ) as T
        }
    }
}
