package com.example.data.audio

import android.os.ParcelFileDescriptor
import com.example.domain.model.AudioFormat
import com.example.domain.model.EmbeddedPicture
import com.example.domain.model.TrackMetadata
import com.kyant.taglib.AudioPropertiesReadStyle
import com.kyant.taglib.Picture
import com.kyant.taglib.TagLib
import java.io.File

/**
 * Production audio metadata backend powered by native C++ TagLib (io.github.kyant0:taglib).
 * Always operates on local temp files with accurate extensions so TagLib reliably resolves
 * the container format and performs safe seeking without relying on SAF provider quirks.
 */
class TagLibAudioBackend : AudioTagBackend {

    override fun read(file: File, format: AudioFormat, readPictures: Boolean): BackendAudioReadResult? {
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            val props = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                TagLib.getAudioProperties(pfd.detachFd(), AudioPropertiesReadStyle.Average)
            }
            val meta = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                TagLib.getMetadata(pfd.detachFd(), readPictures)
            }
            val map = meta?.propertyMap ?: emptyMap()
            val title = firstNonBlank(map["TITLE"])
            val artist = firstNonBlank(map["ARTIST"])
            val album = firstNonBlank(map["ALBUM"])

            val pictures = meta?.pictures?.mapNotNull { pic ->
                if (pic.data.isEmpty()) return@mapNotNull null
                val (detectedMime, width, height) = AudioContainerInspector.detectImageMimeAndDimensions(pic.data)
                EmbeddedPicture(
                    data = pic.data,
                    mimeType = pic.mimeType.ifBlank { detectedMime }.lowercase(),
                    width = width,
                    height = height,
                    pictureType = pic.pictureType.ifBlank { "Front Cover" },
                    description = pic.description,
                )
            }.orEmpty()

            BackendAudioReadResult(
                durationMs = (props?.length ?: 0).toLong().coerceAtLeast(0L),
                bitrateKbps = (props?.bitrate ?: 0).coerceAtLeast(0),
                sampleRateHz = (props?.sampleRate ?: 0).coerceAtLeast(0),
                metadata = TrackMetadata(title = title, artist = artist, album = album),
                pictures = pictures,
            )
        }.getOrNull()
    }

    override fun writeMetadata(file: File, format: AudioFormat, metadata: TrackMetadata): Boolean {
        if (!file.exists() || !format.isSupportedForEditing) return false
        return runCatching {
            val existing = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                TagLib.getMetadata(pfd.detachFd(), readPictures = false)?.propertyMap
            }
            val updated = HashMap<String, Array<String>>()
            existing?.forEach { (key, values) ->
                updated[key] = values
            }
            putOrRemove(updated, "TITLE", metadata.title.trim())
            putOrRemove(updated, "ARTIST", metadata.artist.trim())
            putOrRemove(updated, "ALBUM", metadata.album.trim())

            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE).use { pfd ->
                TagLib.savePropertyMap(pfd.detachFd(), updated)
            }
        }.getOrDefault(false)
    }

    override fun writePictures(file: File, format: AudioFormat, pictures: List<EmbeddedPicture>): Boolean {
        if (!file.exists() || !format.isSupportedForEditing) return false
        return runCatching {
            // Clean legacy / ghost duplicate cover fields in Vorbis comments so containers
            // never keep a second stale cover image alongside the canonical picture block.
            if (format == AudioFormat.FLAC || format == AudioFormat.OGG) {
                stripLegacyCoverComments(file, stripMetadataBlockPicture = format == AudioFormat.FLAC)
            }

            val tagLibPictures = pictures.map { pic ->
                Picture(
                    data = pic.data,
                    description = pic.description,
                    pictureType = pic.pictureType.ifBlank { "Front Cover" },
                    mimeType = pic.mimeType,
                )
            }.toTypedArray()

            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE).use { pfd ->
                TagLib.savePictures(pfd.detachFd(), tagLibPictures)
            }
        }.getOrDefault(false)
    }

    private fun stripLegacyCoverComments(file: File, stripMetadataBlockPicture: Boolean) {
        val existing = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            TagLib.getMetadata(pfd.detachFd(), readPictures = false)?.propertyMap
        } ?: return

        val keysToRemove = mutableSetOf("COVERART", "COVERARTMIME", "COVERARTDESCRIPTION", "COVERARTTYPE")
        if (stripMetadataBlockPicture) {
            keysToRemove.add("METADATA_BLOCK_PICTURE")
        }
        val hasStale = existing.keys.any { it.uppercase() in keysToRemove }
        if (!hasStale) return

        val cleaned = HashMap<String, Array<String>>()
        existing.forEach { (key, values) ->
            if (key.uppercase() !in keysToRemove) {
                cleaned[key] = values
            }
        }
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_WRITE).use { pfd ->
            TagLib.savePropertyMap(pfd.detachFd(), cleaned)
        }
    }

    private fun putOrRemove(map: HashMap<String, Array<String>>, key: String, value: String) {
        val matchingKeys = map.keys.filter { it.equals(key, ignoreCase = true) }
        matchingKeys.forEach { map.remove(it) }
        if (value.isNotEmpty()) {
            map[key] = arrayOf(value)
        }
    }

    private fun firstNonBlank(values: Array<String>?): String =
        values?.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
}
