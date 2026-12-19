package com.example.video.data

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import com.antonkarpenko.ffmpegkit.FFmpegKit
import com.antonkarpenko.ffmpegkit.FFmpegKitConfig
import com.antonkarpenko.ffmpegkit.ReturnCode
import com.example.R
import com.example.video.model.M4aBitrate
import com.example.video.model.Mp3Bitrate
import com.example.video.model.OutputAudioFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

data class ExtractionRequest(
    val sourceUriString: String,
    val sourceContainerExt: String,
    val sourceAudioMime: String,
    val sourceAudioChannels: Int,
    val sourceDurationMs: Long,
    val trimStartMs: Long,
    val trimEndMs: Long,
    val isTrimmed: Boolean,
    val outputFormat: OutputAudioFormat,
    val mp3Bitrate: Mp3Bitrate,
    val useStreamCopy: Boolean,
    val destinationFile: File,
    val m4aBitrate: M4aBitrate = M4aBitrate.K192,
) {
    val expectedDurationMs: Long
        get() {
            if (sourceDurationMs <= 0L) return 0L
            if (!isTrimmed) return sourceDurationMs
            val start = trimStartMs.coerceIn(0L, sourceDurationMs)
            val end = trimEndMs.coerceIn(start, sourceDurationMs)
            return (end - start).coerceAtLeast(100L)
        }
}

data class ExtractionResult(
    val usedStreamCopy: Boolean,
    val reportedDurationMs: Long,
)

class ExtractionCancelledException : CancellationException("Conversion cancelled")

class ExtractionFailedException(message: String) : Exception(message)

interface AudioExtractionEngine {
    suspend fun extract(
        request: ExtractionRequest,
        onProgress: (Float) -> Unit,
    ): ExtractionResult

    fun cancelCurrent()
}

/**
 * Hybrid offline audio extraction engine:
 * 1. Native MediaExtractor + MediaMuxer fast-path for lossless AAC -> M4A stream copy.
 * 2. Streaming FFmpegKit (via one-shot SAF descriptors) for MP3 (libmp3lame), M4A (aac),
 *    FLAC, and lossless stream copy across MP4, MKV, MOV, AVI, 3GP, WebM, FLV, and TS.
 */
class HybridAudioExtractionEngine(
    private val context: Context,
) : AudioExtractionEngine {

    private val cancelRequested = AtomicBoolean(false)
    private val activeSessionId = AtomicLong(NO_SESSION)

    override suspend fun extract(
        request: ExtractionRequest,
        onProgress: (Float) -> Unit,
    ): ExtractionResult = withContext(Dispatchers.IO) {
        cancelRequested.set(false)
        activeSessionId.set(NO_SESSION)

        if (request.destinationFile.exists()) {
            request.destinationFile.delete()
        }

        // Fast lossless native path for standard ISO BMFF AAC -> M4A.
        val canUseNativeFastPath = request.useStreamCopy &&
            request.outputFormat == OutputAudioFormat.M4A &&
            request.sourceContainerExt.lowercase(Locale.US) in NATIVE_M4A_CONTAINERS &&
            request.sourceAudioMime.equals("audio/mp4a-latm", ignoreCase = true)

        if (canUseNativeFastPath) {
            val nativeOutcome = runCatching {
                extractAacToM4aNative(request, onProgress)
            }
            if (nativeOutcome.isSuccess) {
                return@withContext nativeOutcome.getOrThrow()
            }
            val err = nativeOutcome.exceptionOrNull()
            if (err is ExtractionCancelledException || cancelRequested.get()) {
                request.destinationFile.delete()
                throw ExtractionCancelledException()
            }
            // Fall back cleanly to FFmpegKit if the container has unusual timing or layout.
            request.destinationFile.delete()
        }

        if (cancelRequested.get()) {
            throw ExtractionCancelledException()
        }

        extractWithFfmpeg(request, onProgress)
    }

    override fun cancelCurrent() {
        cancelRequested.set(true)
        val sessionId = activeSessionId.getAndSet(NO_SESSION)
        if (sessionId != NO_SESSION) {
            runCatching { FFmpegKit.cancel(sessionId) }
        }
    }

    private fun extractAacToM4aNative(
        request: ExtractionRequest,
        onProgress: (Float) -> Unit,
    ): ExtractionResult {
        val uri = Uri.parse(request.sourceUriString)
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrackIndex = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.equals("audio/mp4a-latm", ignoreCase = true)) {
                    audioTrackIndex = i
                    audioFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || audioFormat == null) {
                throw ExtractionFailedException(context.getString(R.string.video_error_no_audio_track))
            }

            extractor.selectTrack(audioTrackIndex)
            val startUs = if (request.isTrimmed) request.trimStartMs.coerceAtLeast(0L) * 1000L else 0L
            val endUs = if (request.isTrimmed && request.trimEndMs > request.trimStartMs) {
                request.trimEndMs * 1000L
            } else {
                Long.MAX_VALUE
            }
            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            val maxInput = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                runCatching { audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) }.getOrDefault(0)
            } else {
                0
            }
            val bufferSize = maxInput.coerceIn(256 * 1024, 2 * 1024 * 1024)
            val buffer = ByteBuffer.allocateDirect(bufferSize)
            val bufferInfo = MediaCodec.BufferInfo()

            muxer = MediaMuxer(
                request.destinationFile.absolutePath,
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4,
            )
            val muxerTrack = muxer.addTrack(audioFormat)
            muxer.start()
            muxerStarted = true

            val expectedUs = (request.expectedDurationMs.coerceAtLeast(1L)) * 1000L
            var firstPtsUs = -1L
            var lastWrittenPtsUs = -1L
            var writtenSamples = 0
            var lastProgressEmitMs = 0L

            while (true) {
                if (cancelRequested.get()) {
                    throw ExtractionCancelledException()
                }
                buffer.clear()
                val sampleSize = extractor.readSampleData(buffer, 0)
                if (sampleSize < 0) break

                val sampleTimeUs = extractor.sampleTime
                val sampleFlags = extractor.sampleFlags
                val isConfig = (sampleFlags and MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) == 0 &&
                    (sampleFlags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0

                if (sampleTimeUs >= 0L && !isConfig) {
                    if (sampleTimeUs > endUs) break
                    if (sampleTimeUs >= startUs) {
                        if (firstPtsUs < 0L) firstPtsUs = sampleTimeUs
                        var adjustedPts = (sampleTimeUs - firstPtsUs).coerceAtLeast(0L)
                        if (lastWrittenPtsUs >= 0L && adjustedPts <= lastWrittenPtsUs) {
                            adjustedPts = lastWrittenPtsUs + 1L
                        }
                        bufferInfo.offset = 0
                        bufferInfo.size = sampleSize
                        bufferInfo.presentationTimeUs = adjustedPts
                        bufferInfo.flags = if ((sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                            MediaCodec.BUFFER_FLAG_KEY_FRAME
                        } else {
                            0
                        }
                        muxer.writeSampleData(muxerTrack, buffer, bufferInfo)
                        lastWrittenPtsUs = adjustedPts
                        writtenSamples++

                        val now = System.currentTimeMillis()
                        if (now - lastProgressEmitMs >= 100L && request.expectedDurationMs > 0L) {
                            lastProgressEmitMs = now
                            onProgress((adjustedPts.toFloat() / expectedUs.toFloat()).coerceIn(0f, 0.99f))
                        }
                    }
                }
                extractor.advance()
            }

            if (writtenSamples == 0) {
                throw ExtractionFailedException(context.getString(R.string.video_error_empty_output))
            }

            muxer.stop()
            muxerStarted = false
            onProgress(1f)
            val reportedMs = if (lastWrittenPtsUs > 0L) lastWrittenPtsUs / 1000L else request.expectedDurationMs
            return ExtractionResult(usedStreamCopy = true, reportedDurationMs = reportedMs)
        } finally {
            runCatching {
                if (muxerStarted) muxer?.stop()
                muxer?.release()
            }
            runCatching { extractor.release() }
        }
    }

    private suspend fun extractWithFfmpeg(
        request: ExtractionRequest,
        onProgress: (Float) -> Unit,
    ): ExtractionResult {
        val uri = Uri.parse(request.sourceUriString)
        val safParam = FFmpegKitConfig.getSafParameterForRead(context, uri)
        if (safParam.isNullOrBlank()) {
            throw ExtractionFailedException(context.getString(R.string.video_error_open_source))
        }

        val args = buildFfmpegArguments(request, safParam)
        val expectedMs = request.expectedDurationMs
        val recentLogs = ConcurrentLinkedQueue<String>()
        var lastReportedTimeMs = 0L

        return suspendCancellableCoroutine { continuation ->
            val resumed = AtomicBoolean(false)

            val session = FFmpegKit.executeWithArgumentsAsync(
                args,
                { completedSession ->
                    activeSessionId.compareAndSet(completedSession.sessionId, NO_SESSION)
                    if (!resumed.compareAndSet(false, true)) return@executeWithArgumentsAsync

                    val returnCode = completedSession.returnCode
                    when {
                        ReturnCode.isCancel(returnCode) || cancelRequested.get() -> {
                            request.destinationFile.delete()
                            continuation.resumeWithException(ExtractionCancelledException())
                        }
                        ReturnCode.isSuccess(returnCode) &&
                            request.destinationFile.exists() &&
                            request.destinationFile.length() > 0L -> {
                            onProgress(1f)
                            val dur = if (lastReportedTimeMs > 0L) lastReportedTimeMs else expectedMs
                            continuation.resume(
                                ExtractionResult(
                                    usedStreamCopy = request.useStreamCopy,
                                    reportedDurationMs = dur,
                                ),
                            )
                        }
                        else -> {
                            request.destinationFile.delete()
                            val tail = recentLogs.joinToString("\n")
                            continuation.resumeWithException(
                                ExtractionFailedException(mapFfmpegError(tail)),
                            )
                        }
                    }
                },
                { log ->
                    val line = log?.message?.trim().orEmpty()
                    if (line.isNotEmpty()) {
                        recentLogs.add(line)
                        while (recentLogs.size > 16) {
                            recentLogs.poll()
                        }
                    }
                },
                { stats ->
                    val timeMs = stats?.time?.toLong() ?: 0L
                    if (timeMs > 0L) {
                        lastReportedTimeMs = timeMs
                        if (expectedMs > 0L) {
                            val ratio = (timeMs.toFloat() / expectedMs.toFloat()).coerceIn(0f, 0.99f)
                            onProgress(ratio)
                        }
                    }
                },
            )

            activeSessionId.set(session.sessionId)
            if (cancelRequested.get()) {
                activeSessionId.compareAndSet(session.sessionId, NO_SESSION)
                runCatching { FFmpegKit.cancel(session.sessionId) }
            }

            continuation.invokeOnCancellation {
                cancelRequested.set(true)
                activeSessionId.compareAndSet(session.sessionId, NO_SESSION)
                runCatching { FFmpegKit.cancel(session.sessionId) }
            }
        }
    }

    private fun mapFfmpegError(logTail: String): String {
        val lower = logTail.lowercase(Locale.US)
        return when {
            lower.contains("matches no streams") || lower.contains("does not contain any stream") ->
                context.getString(R.string.video_error_no_audio_track)
            lower.contains("no space left") ->
                context.getString(R.string.video_error_no_storage_space)
            lower.contains("invalid data found") || lower.contains("moov atom not found") ->
                context.getString(R.string.video_error_corrupt_source)
            lower.contains("could not find codec") || lower.contains("decoder") && lower.contains("not found") ->
                context.getString(R.string.video_error_unsupported_codec)
            lower.contains("could not find tag for codec") || lower.contains("not currently supported in container") ->
                context.getString(R.string.video_error_stream_copy_incompatible)
            else -> context.getString(R.string.video_error_extraction_failed)
        }
    }

    private companion object {
        const val NO_SESSION = -1L
        val NATIVE_M4A_CONTAINERS = setOf("mp4", "m4v", "3gp", "3g2", "mov", "m4a")
    }
}

internal fun buildFfmpegArguments(
    request: ExtractionRequest,
    safInputParam: String,
): Array<String> {
    val args = mutableListOf(
        "-y",
        "-hide_banner",
        "-loglevel", "warning",
        "-nostdin",
    )

    if (request.isTrimmed && request.trimStartMs > 0L) {
        args.add("-ss")
        args.add(formatFfmpegSeconds(request.trimStartMs))
    }

    args.add("-i")
    args.add(safInputParam)

    if (request.isTrimmed && request.trimEndMs > request.trimStartMs) {
        args.add("-t")
        args.add(formatFfmpegSeconds(request.trimEndMs - request.trimStartMs))
    }

    // Select first audio stream only; strip video, subtitles, data, chapters, and stale metadata/covers
    // so output contains strictly audio and TagLib writes clean tags and a single canonical cover picture.
    args.addAll(
        listOf(
            "-vn", "-sn", "-dn",
            "-map", "0:a:0",
            "-map_metadata", "-1",
            "-map_chapters", "-1",
        ),
    )

    if (request.useStreamCopy) {
        args.addAll(listOf("-c:a", "copy"))
        when (request.outputFormat) {
            OutputAudioFormat.MP3 -> args.addAll(listOf("-f", "mp3"))
            OutputAudioFormat.M4A -> args.addAll(listOf("-movflags", "+faststart", "-f", "ipod"))
            OutputAudioFormat.FLAC -> args.addAll(listOf("-f", "flac"))
        }
    } else {
        when (request.outputFormat) {
            OutputAudioFormat.MP3 -> {
                val channels = if (request.sourceAudioChannels in 1..2) request.sourceAudioChannels else 2
                args.addAll(
                    listOf(
                        "-c:a", "libmp3lame",
                        "-b:a", "${request.mp3Bitrate.kbps}k",
                        "-ac", channels.toString(),
                        "-write_xing", "1",
                        "-id3v2_version", "3",
                        "-f", "mp3",
                    ),
                )
            }
            OutputAudioFormat.M4A -> {
                args.addAll(
                    listOf(
                        "-c:a", "aac",
                        "-b:a", "${request.m4aBitrate.kbps}k",
                        "-movflags", "+faststart",
                        "-f", "ipod",
                    ),
                )
            }
            OutputAudioFormat.FLAC -> {
                args.addAll(
                    listOf(
                        "-c:a", "flac",
                        "-compression_level", "5",
                        "-f", "flac",
                    ),
                )
            }
        }
    }

    args.add(request.destinationFile.absolutePath)
    return args.toTypedArray()
}

private fun formatFfmpegSeconds(ms: Long): String =
    String.format(Locale.US, "%.3f", ms.coerceAtLeast(0L) / 1000.0)
