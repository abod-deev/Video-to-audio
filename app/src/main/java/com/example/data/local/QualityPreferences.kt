package com.example.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.example.domain.model.CoverAspectRatio
import com.example.domain.model.CoverFitMode
import com.example.domain.model.CoverJpegQuality
import com.example.domain.model.CoverOutputSize
import com.example.video.model.ExtractionMode
import com.example.video.model.M4aBitrate
import com.example.video.model.Mp3Bitrate
import com.example.video.model.OutputAudioFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class QualityStorageSettings(
    val defaultOutputFormat: OutputAudioFormat = OutputAudioFormat.MP3,
    val defaultMp3Bitrate: Mp3Bitrate = Mp3Bitrate.K192,
    val defaultM4aBitrate: M4aBitrate = M4aBitrate.K192,
    val preserveOriginalCodec: Boolean = true,
    val defaultAspectRatio: CoverAspectRatio = CoverAspectRatio.ORIGINAL,
    val defaultFitMode: CoverFitMode = CoverFitMode.FIT,
    val defaultCoverSize: CoverOutputSize = CoverOutputSize.ORIGINAL,
    val jpegQualityPercent: Int = CoverJpegQuality.DEFAULT.percent,
    val createCompressedCopy: Boolean = false,
) {
    val defaultExtractionMode: ExtractionMode
        get() = if (preserveOriginalCodec) ExtractionMode.STREAM_COPY else ExtractionMode.RE_ENCODE
}

/**
 * Shared DataStore-backed preferences for audio quality, image aspect/resolution, and storage behavior.
 * Reuses [Context.settingsDataStore] so only one DataStore delegate exists for `ghilaf_settings`.
 */
class QualityPreferences(private val context: Context) {

    private val defaultFormatKey = stringPreferencesKey("default_output_format")
    private val defaultMp3BitrateKey = intPreferencesKey("default_mp3_bitrate_kbps")
    private val defaultM4aBitrateKey = intPreferencesKey("default_m4a_bitrate_kbps")
    private val preserveOriginalCodecKey = booleanPreferencesKey("preserve_original_codec")
    private val defaultAspectRatioKey = stringPreferencesKey("default_cover_aspect_ratio")
    private val defaultFitModeKey = stringPreferencesKey("default_cover_fit_mode")
    private val defaultCoverSizeKey = stringPreferencesKey("default_cover_size")
    private val jpegQualityKey = intPreferencesKey("cover_jpeg_quality")
    private val createCompressedCopyKey = booleanPreferencesKey("create_compressed_cover_copy")

    val settings: Flow<QualityStorageSettings> = context.settingsDataStore.data.map { prefs ->
        val fmt = runCatching {
            prefs[defaultFormatKey]?.let { OutputAudioFormat.valueOf(it) }
        }.getOrNull() ?: OutputAudioFormat.MP3

        val mp3Br = prefs[defaultMp3BitrateKey]?.let { kbps ->
            Mp3Bitrate.entries.firstOrNull { it.kbps == kbps }
        } ?: Mp3Bitrate.K192

        val m4aBr = prefs[defaultM4aBitrateKey]?.let { kbps ->
            M4aBitrate.entries.firstOrNull { it.kbps == kbps }
        } ?: M4aBitrate.K192

        val aspectRatio = runCatching {
            prefs[defaultAspectRatioKey]?.let { CoverAspectRatio.valueOf(it) }
        }.getOrNull() ?: CoverAspectRatio.ORIGINAL

        val fitMode = runCatching {
            prefs[defaultFitModeKey]?.let { CoverFitMode.valueOf(it) }
        }.getOrNull() ?: CoverFitMode.FIT

        val coverSize = runCatching {
            prefs[defaultCoverSizeKey]?.let { CoverOutputSize.valueOf(it) }
        }.getOrNull() ?: CoverOutputSize.ORIGINAL

        val jpegQ = prefs[jpegQualityKey]?.coerceIn(50, 100) ?: CoverJpegQuality.DEFAULT.percent

        QualityStorageSettings(
            defaultOutputFormat = fmt,
            defaultMp3Bitrate = mp3Br,
            defaultM4aBitrate = m4aBr,
            preserveOriginalCodec = prefs[preserveOriginalCodecKey] ?: true,
            defaultAspectRatio = aspectRatio,
            defaultFitMode = fitMode,
            defaultCoverSize = coverSize,
            jpegQualityPercent = jpegQ,
            createCompressedCopy = prefs[createCompressedCopyKey] ?: false,
        )
    }

    suspend fun setDefaultOutputFormat(format: OutputAudioFormat) {
        context.settingsDataStore.edit { it[defaultFormatKey] = format.name }
    }

    suspend fun setDefaultMp3Bitrate(bitrate: Mp3Bitrate) {
        context.settingsDataStore.edit { it[defaultMp3BitrateKey] = bitrate.kbps }
    }

    suspend fun setDefaultM4aBitrate(bitrate: M4aBitrate) {
        context.settingsDataStore.edit { it[defaultM4aBitrateKey] = bitrate.kbps }
    }

    suspend fun setPreserveOriginalCodec(preserve: Boolean) {
        context.settingsDataStore.edit { it[preserveOriginalCodecKey] = preserve }
    }

    suspend fun setDefaultAspectRatio(ratio: CoverAspectRatio) {
        context.settingsDataStore.edit { it[defaultAspectRatioKey] = ratio.name }
    }

    suspend fun setDefaultFitMode(mode: CoverFitMode) {
        context.settingsDataStore.edit { it[defaultFitModeKey] = mode.name }
    }

    suspend fun setDefaultCoverSize(size: CoverOutputSize) {
        context.settingsDataStore.edit { it[defaultCoverSizeKey] = size.name }
    }

    suspend fun setJpegQuality(percent: Int) {
        context.settingsDataStore.edit { it[jpegQualityKey] = percent.coerceIn(50, 100) }
    }

    suspend fun setCreateCompressedCopy(compressed: Boolean) {
        context.settingsDataStore.edit { it[createCompressedCopyKey] = compressed }
    }
}
