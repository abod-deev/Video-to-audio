package com.example.video.ui

import android.app.Application
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.image.CoverImageProcessor
import com.example.data.image.CropTransform
import com.example.data.local.QualityPreferences
import com.example.di.AppContainer
import com.example.domain.model.CoverImageFormat
import com.example.domain.model.CoverJpegQuality
import com.example.domain.model.CoverOutputSize
import com.example.domain.model.TrackMetadata
import com.example.video.data.AndroidOutputStorageGateway
import com.example.video.data.FilmstripFrame
import com.example.video.data.VideoPreferences
import com.example.video.data.VideoProbeGateway
import com.example.video.data.VideoToAudioCoordinator
import com.example.video.model.BatchConversionState
import com.example.video.model.ConversionItemStatus
import com.example.video.model.ExtractionMode
import com.example.video.model.M4aBitrate
import com.example.video.model.Mp3Bitrate
import com.example.video.model.OutputAudioFormat
import com.example.video.model.SaveFolderConfig
import com.example.video.model.VideoCoverSource
import com.example.video.model.VideoQueueItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

data class FramePickerState(
    val isOpen: Boolean = false,
    val itemId: String? = null,
    val selectedTimestampMs: Long = 0L,
    val previewFilePath: String? = null,
    val previewRevision: Long = 0L,
    val isLoadingFrame: Boolean = false,
    val filmstrip: List<FilmstripFrame> = emptyList(),
    val isLoadingFilmstrip: Boolean = false,
)

data class VideoUiState(
    val isProbing: Boolean = false,
    val probingCount: Int = 0,
    val defaultFormat: OutputAudioFormat = OutputAudioFormat.MP3,
    val defaultBitrate: Mp3Bitrate = Mp3Bitrate.K192,
    val defaultM4aBitrate: M4aBitrate = M4aBitrate.K192,
    val defaultExtractionMode: ExtractionMode = ExtractionMode.STREAM_COPY,
    val defaultAspectRatio: com.example.domain.model.CoverAspectRatio = com.example.domain.model.CoverAspectRatio.ORIGINAL,
    val defaultFitMode: com.example.domain.model.CoverFitMode = com.example.domain.model.CoverFitMode.FIT,
    val defaultCoverSize: CoverOutputSize = CoverOutputSize.ORIGINAL,
    val defaultJpegQuality: Int = CoverJpegQuality.DEFAULT.percent,
    val isApplyingCover: Boolean = false,
    val framePicker: FramePickerState = FramePickerState(),
)

class VideoConverterViewModel(
    application: Application,
    private val coordinator: VideoToAudioCoordinator,
    private val probeGateway: VideoProbeGateway,
    private val preferences: VideoPreferences,
    private val qualityPreferences: QualityPreferences,
) : AndroidViewModel(application) {

    val queue: StateFlow<List<VideoQueueItem>> = coordinator.queue
    val batchState: StateFlow<BatchConversionState> = coordinator.batchState
    val saveFolder: StateFlow<SaveFolderConfig> = coordinator.saveFolder

    private val _uiState = MutableStateFlow(VideoUiState())
    val uiState: StateFlow<VideoUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 6)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private var frameExtractJob: Job? = null
    private var filmstripJob: Job? = null

    private val croppedCoversDir: File
        get() = File(getApplication<Application>().cacheDir, "video_cropped_covers").apply {
            if (!exists()) mkdirs()
        }

    init {
        viewModelScope.launch {
            preferences.saveFolder.collect { config ->
                coordinator.setSaveFolderState(config)
            }
        }
        viewModelScope.launch {
            qualityPreferences.settings.collect { qs ->
                val effectiveSize = if (qs.createCompressedCopy) qs.defaultCoverSize else CoverOutputSize.ORIGINAL
                _uiState.update { state ->
                    state.copy(
                        defaultFormat = qs.defaultOutputFormat,
                        defaultBitrate = qs.defaultMp3Bitrate,
                        defaultM4aBitrate = qs.defaultM4aBitrate,
                        defaultExtractionMode = qs.defaultExtractionMode,
                        defaultAspectRatio = qs.defaultAspectRatio,
                        defaultFitMode = qs.defaultFitMode,
                        defaultCoverSize = effectiveSize,
                        defaultJpegQuality = qs.jpegQualityPercent,
                    )
                }
            }
        }
    }

    fun addVideoUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val app = getApplication<Application>()
        val resolver = app.contentResolver
        val defaults = _uiState.value

        viewModelScope.launch {
            _uiState.update { it.copy(isProbing = true, probingCount = uris.size) }
            val loaded = mutableListOf<VideoQueueItem>()
            var failedCount = 0

            for (uri in uris) {
                runCatching {
                    resolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                val item = probeGateway.probeVideo(
                    uriString = uri.toString(),
                    defaultFormat = defaults.defaultFormat,
                    defaultBitrate = defaults.defaultBitrate,
                    defaultMode = defaults.defaultExtractionMode,
                )
                if (item != null) {
                    val configured = item.copy(
                        m4aBitrate = defaults.defaultM4aBitrate,
                        coverConfig = item.coverConfig.copy(
                            transform = CropTransform(
                                aspectRatio = defaults.defaultAspectRatio,
                                fitMode = defaults.defaultFitMode,
                            ),
                            outputSize = defaults.defaultCoverSize,
                            jpegQuality = defaults.defaultJpegQuality,
                        ),
                    )
                    loaded.add(configured)
                } else {
                    failedCount++
                }
            }

            coordinator.addItems(loaded)
            _uiState.update { it.copy(isProbing = false, probingCount = 0) }

            if (failedCount > 0) {
                _messages.tryEmit(app.getString(R.string.video_error_some_probe_failed, failedCount))
            } else if (loaded.any { !it.hasAudioTrack }) {
                _messages.tryEmit(app.getString(R.string.video_warn_no_audio_in_selection))
            }
        }
    }

    fun removeItem(itemId: String) {
        val target = queue.value.firstOrNull { it.id == itemId }
        coordinator.removeItem(itemId)
        if (target != null) {
            cleanupItemTempCovers(target)
        }
    }

    fun clearQueue() {
        val items = queue.value
        coordinator.clearQueue()
        items.forEach { cleanupItemTempCovers(it) }
    }

    fun setGlobalFormat(format: OutputAudioFormat) {
        _uiState.update { it.copy(defaultFormat = format) }
        coordinator.applyGlobalFormat(format)
    }

    fun setGlobalBitrate(bitrate: Mp3Bitrate) {
        _uiState.update { it.copy(defaultBitrate = bitrate) }
        coordinator.applyGlobalBitrate(bitrate)
    }

    fun setGlobalM4aBitrate(bitrate: M4aBitrate) {
        _uiState.update { it.copy(defaultM4aBitrate = bitrate) }
        coordinator.applyGlobalM4aBitrate(bitrate)
    }

    fun setGlobalExtractionMode(mode: ExtractionMode) {
        _uiState.update { it.copy(defaultExtractionMode = mode) }
        coordinator.applyGlobalExtractionMode(mode)
    }

    fun setSaveFolder(treeUri: Uri) {
        val app = getApplication<Application>()
        runCatching {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            app.contentResolver.takePersistableUriPermission(treeUri, flags)
        }
        val displayName = AndroidOutputStorageGateway.resolveTreeDisplayName(app, treeUri)
        coordinator.setSaveFolderState(SaveFolderConfig(treeUri.toString(), displayName))
        viewModelScope.launch {
            preferences.setSaveFolder(treeUri.toString(), displayName)
        }
    }

    fun clearSaveFolder() {
        viewModelScope.launch {
            preferences.setSaveFolder(null, null)
        }
    }

    fun requiresExplicitFolderPicker(): Boolean = coordinator.requiresExplicitFolderPicker()

    fun hasConvertiblePendingItems(): Boolean =
        queue.value.any { it.status != ConversionItemStatus.COMPLETED && it.hasAudioTrack }

    fun updateItemOutputFileName(itemId: String, name: String) {
        coordinator.updateItem(itemId) { it.copy(outputFileName = name) }
    }

    fun updateItemMetadata(itemId: String, metadata: TrackMetadata) {
        coordinator.updateItem(itemId) { it.copy(metadata = metadata) }
    }

    fun updateItemFormat(itemId: String, format: OutputAudioFormat) {
        coordinator.updateItem(itemId) { it.copy(outputFormat = format) }
    }

    fun updateItemBitrate(itemId: String, bitrate: Mp3Bitrate) {
        coordinator.updateItem(itemId) { it.copy(mp3Bitrate = bitrate) }
    }

    fun updateItemM4aBitrate(itemId: String, bitrate: M4aBitrate) {
        coordinator.updateItem(itemId) { it.copy(m4aBitrate = bitrate) }
    }

    fun updateItemExtractionMode(itemId: String, mode: ExtractionMode) {
        coordinator.updateItem(itemId) { it.copy(extractionMode = mode) }
    }

    fun updateItemTrim(itemId: String, startMs: Long, endMs: Long) {
        coordinator.updateItem(itemId) { item ->
            val maxDur = item.durationMs.coerceAtLeast(0L)
            val safeStart = startMs.coerceIn(0L, maxDur)
            val safeEnd = endMs.coerceIn((safeStart + 500L).coerceAtMost(maxDur), maxDur)
            item.copy(trimStartMs = safeStart, trimEndMs = safeEnd)
        }
    }

    fun resetItemTrim(itemId: String) {
        coordinator.updateItem(itemId) { it.copy(trimStartMs = 0L, trimEndMs = it.durationMs) }
    }

    fun setCoverUseOriginalThumbnail(itemId: String) {
        val item = queue.value.firstOrNull { it.id == itemId } ?: return
        val orig = item.originalThumbnailPath
        if (orig.isNullOrBlank()) {
            _messages.tryEmit(getApplication<Application>().getString(R.string.video_error_no_thumbnail))
            return
        }
        val oldCropped = item.coverConfig.croppedCoverFilePath
        coordinator.updateItem(itemId) { current ->
            current.copy(
                coverConfig = current.coverConfig.copy(
                    source = VideoCoverSource.OriginalThumbnail,
                    rawCoverFilePath = orig,
                    croppedCoverFilePath = null,
                    croppedWidth = 0,
                    croppedHeight = 0,
                    croppedSizeBytes = 0,
                    transform = CropTransform(),
                    rotationDegrees = 0,
                    coverRevision = System.nanoTime(),
                ),
            )
        }
        probeGateway.deleteTempCoverIfOwned(oldCropped)
    }

    fun setCoverNone(itemId: String) {
        coordinator.updateItem(itemId) { current ->
            current.copy(
                coverConfig = current.coverConfig.copy(
                    source = VideoCoverSource.None,
                    coverRevision = System.nanoTime(),
                ),
            )
        }
    }

    fun captureCurrentFrameAsCover(itemId: String, timestampMs: Long) {
        val item = queue.value.firstOrNull { it.id == itemId } ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(isApplyingCover = true) }
            val path = probeGateway.extractFrameAt(item.sourceUriString, timestampMs)
            _uiState.update { it.copy(isApplyingCover = false) }
            if (path == null) {
                _messages.tryEmit(getApplication<Application>().getString(R.string.video_error_frame_extract_failed))
                return@launch
            }
            applyRawFramePath(itemId, timestampMs, path)
            _messages.tryEmit(getApplication<Application>().getString(R.string.video_frame_captured))
        }
    }

    fun openFramePicker(itemId: String, initialTimestampMs: Long? = null) {
        val item = queue.value.firstOrNull { it.id == itemId } ?: return
        val startMs = (initialTimestampMs ?: (item.durationMs * 0.2).toLong())
            .coerceIn(0L, item.durationMs.coerceAtLeast(0L))

        frameExtractJob?.cancel()
        filmstripJob?.cancel()
        _uiState.update {
            it.copy(
                framePicker = FramePickerState(
                    isOpen = true,
                    itemId = itemId,
                    selectedTimestampMs = startMs,
                    previewFilePath = item.originalThumbnailPath,
                    previewRevision = System.nanoTime(),
                    isLoadingFrame = true,
                    filmstrip = emptyList(),
                    isLoadingFilmstrip = true,
                ),
            )
        }

        requestFramePickerPreview(startMs)
        filmstripJob = viewModelScope.launch {
            val strip = probeGateway.extractFilmstrip(item.sourceUriString, item.durationMs, count = 8)
            _uiState.update { state ->
                if (state.framePicker.isOpen && state.framePicker.itemId == itemId) {
                    state.copy(
                        framePicker = state.framePicker.copy(
                            filmstrip = strip,
                            isLoadingFilmstrip = false,
                        ),
                    )
                } else {
                    strip.forEach { probeGateway.deleteTempCoverIfOwned(it.filePath) }
                    state
                }
            }
        }
    }

    fun updateFramePickerTimestamp(timestampMs: Long) {
        _uiState.update { state ->
            state.copy(framePicker = state.framePicker.copy(selectedTimestampMs = timestampMs.coerceAtLeast(0L)))
        }
    }

    fun requestFramePickerPreview(timestampMs: Long) {
        val picker = _uiState.value.framePicker
        val itemId = picker.itemId ?: return
        val item = queue.value.firstOrNull { it.id == itemId } ?: return
        val safeMs = timestampMs.coerceIn(0L, item.durationMs.coerceAtLeast(0L))

        frameExtractJob?.cancel()
        _uiState.update {
            it.copy(
                framePicker = it.framePicker.copy(
                    selectedTimestampMs = safeMs,
                    isLoadingFrame = true,
                ),
            )
        }
        frameExtractJob = viewModelScope.launch {
            val path = probeGateway.extractFrameAt(item.sourceUriString, safeMs)
            _uiState.update { state ->
                if (state.framePicker.isOpen && state.framePicker.itemId == itemId) {
                    val old = state.framePicker.previewFilePath
                    if (old != null && old != item.originalThumbnailPath && old != path &&
                        old != item.coverConfig.rawCoverFilePath
                    ) {
                        probeGateway.deleteTempCoverIfOwned(old)
                    }
                    state.copy(
                        framePicker = state.framePicker.copy(
                            previewFilePath = path ?: state.framePicker.previewFilePath,
                            previewRevision = System.nanoTime(),
                            isLoadingFrame = false,
                        ),
                    )
                } else {
                    probeGateway.deleteTempCoverIfOwned(path)
                    state
                }
            }
        }
    }

    fun confirmFramePickerSelection() {
        val picker = _uiState.value.framePicker
        val itemId = picker.itemId
        val path = picker.previewFilePath
        val ts = picker.selectedTimestampMs
        if (itemId != null && !path.isNullOrBlank()) {
            applyRawFramePath(itemId, ts, path)
            _messages.tryEmit(getApplication<Application>().getString(R.string.video_frame_captured))
        } else {
            _messages.tryEmit(getApplication<Application>().getString(R.string.video_error_frame_extract_failed))
        }
        closeFramePicker(keepPreviewPath = path)
    }

    fun closeFramePicker(keepPreviewPath: String? = null) {
        frameExtractJob?.cancel()
        filmstripJob?.cancel()
        val picker = _uiState.value.framePicker
        val item = picker.itemId?.let { id -> queue.value.firstOrNull { it.id == id } }
        picker.filmstrip.forEach { probeGateway.deleteTempCoverIfOwned(it.filePath) }
        val preview = picker.previewFilePath
        if (preview != null && preview != keepPreviewPath &&
            preview != item?.originalThumbnailPath &&
            preview != item?.coverConfig?.rawCoverFilePath
        ) {
            probeGateway.deleteTempCoverIfOwned(preview)
        }
        _uiState.update { it.copy(framePicker = FramePickerState()) }
    }

    fun setCoverFromGalleryUri(itemId: String, imageUri: Uri) {
        viewModelScope.launch {
            _uiState.update { it.copy(isApplyingCover = true) }
            val cachedPath = probeGateway.copyImageUriToCache(imageUri.toString())
            _uiState.update { it.copy(isApplyingCover = false) }
            if (cachedPath == null) {
                _messages.tryEmit(getApplication<Application>().getString(R.string.error_open_image_failed))
                return@launch
            }
            val current = queue.value.firstOrNull { it.id == itemId }
            val oldRaw = current?.coverConfig?.rawCoverFilePath
            val oldCropped = current?.coverConfig?.croppedCoverFilePath
            val orig = current?.originalThumbnailPath
            val rawFileBytes = runCatching { File(cachedPath).takeIf { it.exists() }?.length() ?: 0L }.getOrDefault(0L)
            coordinator.updateItem(itemId) { item ->
                item.copy(
                    coverConfig = item.coverConfig.copy(
                        source = VideoCoverSource.GalleryImage(imageUri.toString()),
                        rawCoverFilePath = cachedPath,
                        originalCoverSizeBytes = rawFileBytes,
                        croppedCoverFilePath = null,
                        croppedWidth = 0,
                        croppedHeight = 0,
                        croppedSizeBytes = 0,
                        transform = CropTransform(),
                        rotationDegrees = 0,
                        coverRevision = System.nanoTime(),
                    ),
                )
            }
            if (oldRaw != orig && oldRaw != cachedPath) probeGateway.deleteTempCoverIfOwned(oldRaw)
            probeGateway.deleteTempCoverIfOwned(oldCropped)
        }
    }

    fun applyCoverCrop(
        itemId: String,
        transform: CropTransform,
        rotationDegrees: Int,
        outputSize: CoverOutputSize,
        outputFormat: CoverImageFormat,
        jpegQuality: Int = CoverJpegQuality.DEFAULT.percent,
        onApplied: () -> Unit,
    ) {
        val item = queue.value.firstOrNull { it.id == itemId } ?: return
        val rawPath = item.coverConfig.rawCoverFilePath ?: item.originalThumbnailPath ?: return
        if (_uiState.value.isApplyingCover) return

        viewModelScope.launch {
            _uiState.update { it.copy(isApplyingCover = true) }
            val outcome = withContext(Dispatchers.Default) {
                runCatching {
                    val loaded = CoverImageProcessor.loadSourceImageFromFile(File(rawPath))
                        ?: error("Decode failed")
                    val bmp = loaded.previewBitmap
                    val rawBytes = runCatching { File(rawPath).takeIf { it.exists() }?.length() ?: 0L }.getOrDefault(0L)
                    try {
                        val normalizedRot = ((rotationDegrees % 360) + 360) % 360
                        val encoded = CoverImageProcessor.cropAndEncode(
                            source = bmp,
                            transform = transform.copy(rotationDegrees = normalizedRot),
                            outputSize = outputSize,
                            format = outputFormat,
                            jpegQuality = jpegQuality,
                            preserveTransparency = true,
                        )
                        val ext = if (encoded.mimeType == "image/png") "png" else "jpg"
                        val outFile = File(croppedCoversDir, "crop_${UUID.randomUUID()}.$ext")
                        outFile.writeBytes(encoded.data)
                        Triple(outFile.absolutePath, encoded, rawBytes)
                    } finally {
                        bmp.recycle()
                    }
                }
            }

            outcome.fold(
                onSuccess = { (croppedPath, encoded, rawBytes) ->
                    val oldCropped = item.coverConfig.croppedCoverFilePath
                    val nextSource = if (item.coverConfig.source is VideoCoverSource.None) {
                        VideoCoverSource.OriginalThumbnail
                    } else {
                        item.coverConfig.source
                    }
                    val actualFmt = if (encoded.mimeType == "image/png") CoverImageFormat.PNG else CoverImageFormat.JPEG
                    coordinator.updateItem(itemId) { current ->
                        current.copy(
                            coverConfig = current.coverConfig.copy(
                                source = nextSource,
                                rawCoverFilePath = rawPath,
                                originalCoverSizeBytes = rawBytes,
                                croppedCoverFilePath = croppedPath,
                                croppedWidth = encoded.width,
                                croppedHeight = encoded.height,
                                croppedSizeBytes = encoded.sizeBytes,
                                transform = transform.copy(rotationDegrees = 0),
                                rotationDegrees = ((rotationDegrees % 360) + 360) % 360,
                                outputSize = outputSize,
                                outputFormat = actualFmt,
                                jpegQuality = jpegQuality,
                                coverRevision = System.nanoTime(),
                            ),
                        )
                    }
                    if (oldCropped != croppedPath) probeGateway.deleteTempCoverIfOwned(oldCropped)
                    _uiState.update { it.copy(isApplyingCover = false) }
                    onApplied()
                },
                onFailure = {
                    _uiState.update { it.copy(isApplyingCover = false) }
                    _messages.tryEmit(getApplication<Application>().getString(R.string.error_crop_image_failed))
                },
            )
        }
    }

    fun emitMessage(message: String) {
        _messages.tryEmit(message)
    }

    private fun applyRawFramePath(itemId: String, timestampMs: Long, path: String) {
        val current = queue.value.firstOrNull { it.id == itemId }
        val oldRaw = current?.coverConfig?.rawCoverFilePath
        val oldCropped = current?.coverConfig?.croppedCoverFilePath
        val orig = current?.originalThumbnailPath
        coordinator.updateItem(itemId) { item ->
            item.copy(
                coverConfig = item.coverConfig.copy(
                    source = VideoCoverSource.VideoFrame(timestampMs),
                    rawCoverFilePath = path,
                    croppedCoverFilePath = null,
                    croppedWidth = 0,
                    croppedHeight = 0,
                    croppedSizeBytes = 0,
                    transform = CropTransform(),
                    rotationDegrees = 0,
                    coverRevision = System.nanoTime(),
                ),
            )
        }
        if (oldRaw != orig && oldRaw != path) probeGateway.deleteTempCoverIfOwned(oldRaw)
        probeGateway.deleteTempCoverIfOwned(oldCropped)
    }

    private fun cleanupItemTempCovers(item: VideoQueueItem) {
        probeGateway.deleteTempCoverIfOwned(item.originalThumbnailPath)
        probeGateway.deleteTempCoverIfOwned(item.coverConfig.rawCoverFilePath)
        probeGateway.deleteTempCoverIfOwned(item.coverConfig.croppedCoverFilePath)
    }

    class Factory(
        private val application: Application,
        private val container: AppContainer,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return VideoConverterViewModel(
                application = application,
                coordinator = container.videoCoordinator,
                probeGateway = container.videoProbeGateway,
                preferences = container.videoPreferences,
                qualityPreferences = container.qualityPreferences,
            ) as T
        }
    }
}
