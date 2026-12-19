package com.example.data.audio

import com.example.domain.model.AudioFormat
import com.example.domain.model.EmbeddedPicture
import com.example.domain.model.TrackMetadata
import java.io.File

data class BackendAudioReadResult(
    val durationMs: Long,
    val bitrateKbps: Int,
    val sampleRateHz: Int,
    val metadata: TrackMetadata,
    val pictures: List<EmbeddedPicture>,
)

interface AudioTagBackend {
    fun read(file: File, format: AudioFormat, readPictures: Boolean = true): BackendAudioReadResult?
    fun writeMetadata(file: File, format: AudioFormat, metadata: TrackMetadata): Boolean
    fun writePictures(file: File, format: AudioFormat, pictures: List<EmbeddedPicture>): Boolean
}
