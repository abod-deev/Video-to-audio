package com.example.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.R
import com.example.data.image.CoverImageProcessor
import com.example.data.image.CropTransform
import com.example.data.local.AppDatabase
import com.example.data.local.HistoryRepository
import com.example.data.local.QualityPreferences
import com.example.domain.model.AudioFileDetails
import com.example.domain.model.AudioFormat
import com.example.domain.model.CoverAspectRatio
import com.example.domain.model.CoverChange
import com.example.domain.model.CoverFitMode
import com.example.domain.model.CoverImageFormat
import com.example.domain.model.CoverJpegQuality
import com.example.domain.model.CoverOutputSize
import com.example.domain.model.TrackMetadata
import com.example.ui.StudioUiState
import com.example.video.data.AndroidVideoCoverEncoder
import com.example.video.model.M4aBitrate
import com.example.video.model.Mp3Bitrate
import com.example.video.model.OutputAudioFormat
import com.example.video.model.VideoCoverConfig
import com.example.video.model.VideoCoverSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VideoConverterRobolectricTest {

    @Test
    fun videoSectionTitle_matchesRequiredArabicLabel() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("تحويل الفيديو إلى صوت", context.getString(R.string.video_section_title))
        assertEquals("غلاف", context.getString(R.string.app_name))
    }

    @Test
    fun androidVideoCoverEncoder_preserves16x9RatioAndSupportsExplicitSquareCrop() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val thumbFile = File(context.cacheDir, "vthumb_${UUID.randomUUID()}.jpg")
        val bmp = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(220, 150, 70))
        }
        FileOutputStream(thumbFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bmp.recycle()

        val encoder = AndroidVideoCoverEncoder()
        // Default config preserves original aspect ratio and dimensions untouched.
        val untouched = encoder.encodeCover(
            coverConfig = VideoCoverConfig(
                source = VideoCoverSource.OriginalThumbnail,
                rawCoverFilePath = thumbFile.absolutePath,
            ),
            originalThumbnailPath = thumbFile.absolutePath,
        )
        assertNotNull(untouched)
        assertEquals(1280, untouched!!.width)
        assertEquals(720, untouched.height)

        // Longest-side limit MEDIUM_512 preserves 16:9 ratio (512x288).
        val scaled = encoder.encodeCover(
            coverConfig = VideoCoverConfig(
                source = VideoCoverSource.OriginalThumbnail,
                rawCoverFilePath = thumbFile.absolutePath,
                outputSize = CoverOutputSize.MEDIUM_512,
                outputFormat = CoverImageFormat.JPEG,
            ),
            originalThumbnailPath = thumbFile.absolutePath,
        )
        assertNotNull(scaled)
        assertEquals(512, scaled!!.width)
        assertEquals(288, scaled.height)
        assertEquals("image/jpeg", scaled.mimeType)

        // Explicit 1:1 Fill produces exact square 512x512.
        val square = encoder.encodeCover(
            coverConfig = VideoCoverConfig(
                source = VideoCoverSource.OriginalThumbnail,
                rawCoverFilePath = thumbFile.absolutePath,
                transform = CropTransform(
                    aspectRatio = CoverAspectRatio.SQUARE,
                    fitMode = CoverFitMode.FILL,
                ),
                outputSize = CoverOutputSize.MEDIUM_512,
                outputFormat = CoverImageFormat.JPEG,
            ),
            originalThumbnailPath = thumbFile.absolutePath,
        )
        assertNotNull(square)
        assertEquals(512, square!!.width)
        assertEquals(512, square.height)

        assertNull(
            encoder.encodeCover(
                coverConfig = VideoCoverConfig(source = VideoCoverSource.None),
                originalThumbnailPath = thumbFile.absolutePath,
            ),
        )
        thumbFile.delete()
    }

    @Test
    fun androidVideoCoverEncoder_usesPreCroppedFileDirectly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val croppedFile = File(context.cacheDir, "vcrop_${UUID.randomUUID()}.png")
        val src = Bitmap.createBitmap(400, 400, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(60, 140, 130))
        }
        val expected = CoverImageProcessor.cropAndEncode(
            source = src,
            transform = CropTransform(),
            outputSize = CoverOutputSize.MEDIUM_512,
            format = CoverImageFormat.PNG,
        )
        src.recycle()
        croppedFile.writeBytes(expected.data)

        val encoder = AndroidVideoCoverEncoder()
        val encoded = encoder.encodeCover(
            coverConfig = VideoCoverConfig(
                source = VideoCoverSource.GalleryImage("content://media/1"),
                croppedCoverFilePath = croppedFile.absolutePath,
                outputFormat = CoverImageFormat.PNG,
            ),
            originalThumbnailPath = null,
        )

        assertNotNull(encoded)
        assertEquals("image/png", encoded!!.mimeType)
        assertTrue(expected.data.contentEquals(encoded.data))
        croppedFile.delete()
    }

    @Test
    fun appDatabase_remainsVersionOneAndBuildsCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val repo = HistoryRepository(context, db.processedFileDao())
        assertEquals(1, db.openHelper.readableDatabase.version)
        assertNotNull(repo)
        db.close()
    }

    @Test
    fun newArabicOriginAndSizeStrings_resolveCleanly() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("غلاف مضمّن", context.getString(R.string.video_cover_origin_embedded))
        assertEquals("صورة معاينة", context.getString(R.string.video_cover_origin_system))
        assertEquals("لقطة مستخرجة", context.getString(R.string.video_cover_origin_frame))
        assertEquals("من المعرض", context.getString(R.string.video_cover_origin_gallery))
        assertEquals("بدون غلاف", context.getString(R.string.video_cover_origin_none))
        assertEquals("حجم الملف الصوتي المتوقع", context.getString(R.string.video_estimated_size_title))
        assertEquals("الحجم الفعلي", context.getString(R.string.video_result_actual_size_label))
        assertTrue(context.getString(R.string.video_error_video_track_present).isNotBlank())
        assertTrue(context.getString(R.string.discard_editor_dialog_title).isNotBlank())
    }

    @Test
    fun studioUiState_tracksPendingChangesAndCanSaveCorrectly() {
        val file = AudioFileDetails(
            uriString = "content://audio/1.mp3",
            displayName = "track.mp3",
            format = AudioFormat.MP3,
            rawExtension = "mp3",
            fileSizeBytes = 3_000_000L,
            durationMs = 180_000L,
            bitrateKbps = 192,
            sampleRateHz = 44_100,
            metadata = TrackMetadata("Original", "Artist", "Album"),
            existingCover = null,
            existingCoverCount = 0,
            canOverwriteOriginal = true,
        )
        val clean = StudioUiState(currentFile = file, editedMetadata = file.metadata)
        assertFalse(clean.hasPendingChanges)
        assertFalse(clean.canSave)

        val metaDirty = clean.copy(editedMetadata = file.metadata.copy(title = "Edited"))
        assertTrue(metaDirty.hasMetadataChanges)
        assertTrue(metaDirty.hasPendingChanges)
        assertTrue(metaDirty.canSave)

        val coverDirty = clean.copy(coverChange = CoverChange.Remove)
        assertFalse(coverDirty.hasMetadataChanges)
        assertTrue(coverDirty.hasPendingChanges)
        assertTrue(coverDirty.canSave)
    }

    @Test
    fun coverImageProcessor_respectsQualityPresetsAndPreservesTransparencyAsPng() {
        val noisy = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        for (y in 0 until 512) {
            for (x in 0 until 512) {
                val r = ((x * 37 + y * 17) xor (x * y)) and 0xFF
                val g = ((x * 13 + y * 53) xor (x + y * 3)) and 0xFF
                val b = ((x * 29 + y * 11) xor (x - y)) and 0xFF
                noisy.setPixel(x, y, Color.argb(255, r, g, b))
            }
        }
        assertFalse(CoverImageProcessor.hasVisibleTransparency(noisy))

        val q70 = CoverImageProcessor.cropAndEncode(
            source = noisy,
            transform = CropTransform(),
            outputSize = CoverOutputSize.MEDIUM_512,
            format = CoverImageFormat.JPEG,
            jpegQuality = CoverJpegQuality.Q70.percent,
        )
        val q85 = CoverImageProcessor.cropAndEncode(
            source = noisy,
            transform = CropTransform(),
            outputSize = CoverOutputSize.MEDIUM_512,
            format = CoverImageFormat.JPEG,
            jpegQuality = CoverJpegQuality.Q85.percent,
        )
        val q95 = CoverImageProcessor.cropAndEncode(
            source = noisy,
            transform = CropTransform(),
            outputSize = CoverOutputSize.MEDIUM_512,
            format = CoverImageFormat.JPEG,
            jpegQuality = CoverJpegQuality.Q95.percent,
        )
        assertEquals("image/jpeg", q85.mimeType)
        assertEquals(512, q85.width)
        assertEquals(512, q85.height)
        assertTrue("Expected q70 (${q70.sizeBytes}) <= q85 (${q85.sizeBytes})", q70.sizeBytes <= q85.sizeBytes)
        assertTrue("Expected q85 (${q85.sizeBytes}) <= q95 (${q95.sizeBytes})", q85.sizeBytes <= q95.sizeBytes)
        noisy.recycle()

        val transparent = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
            setPixel(128, 128, Color.argb(255, 220, 90, 40))
        }
        assertTrue(CoverImageProcessor.hasVisibleTransparency(transparent))
        val preserved = CoverImageProcessor.cropAndEncode(
            source = transparent,
            transform = CropTransform(),
            outputSize = CoverOutputSize.SMALL_256,
            format = CoverImageFormat.JPEG,
            jpegQuality = 85,
            preserveTransparency = true,
        )
        assertEquals("image/png", preserved.mimeType)
        assertEquals(256, preserved.width)
        assertEquals(256, preserved.height)
        transparent.recycle()
    }

    @Test
    fun qualityPreferences_persistsAllDefaultsInDataStore() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = QualityPreferences(context)

        val initial = prefs.settings.first()
        assertEquals(CoverAspectRatio.ORIGINAL, initial.defaultAspectRatio)
        assertEquals(CoverFitMode.FIT, initial.defaultFitMode)
        assertEquals(CoverOutputSize.ORIGINAL, initial.defaultCoverSize)
        assertFalse(initial.createCompressedCopy)

        prefs.setDefaultOutputFormat(OutputAudioFormat.M4A)
        prefs.setDefaultMp3Bitrate(Mp3Bitrate.K320)
        prefs.setDefaultM4aBitrate(M4aBitrate.K256)
        prefs.setPreserveOriginalCodec(false)
        prefs.setDefaultAspectRatio(CoverAspectRatio.LANDSCAPE_16_9)
        prefs.setDefaultFitMode(CoverFitMode.FILL)
        prefs.setDefaultCoverSize(CoverOutputSize.HIGH_800)
        prefs.setJpegQuality(90)
        prefs.setCreateCompressedCopy(true)

        val saved = prefs.settings.first()
        assertEquals(OutputAudioFormat.M4A, saved.defaultOutputFormat)
        assertEquals(Mp3Bitrate.K320, saved.defaultMp3Bitrate)
        assertEquals(M4aBitrate.K256, saved.defaultM4aBitrate)
        assertFalse(saved.preserveOriginalCodec)
        assertEquals(CoverAspectRatio.LANDSCAPE_16_9, saved.defaultAspectRatio)
        assertEquals(CoverFitMode.FILL, saved.defaultFitMode)
        assertEquals(CoverOutputSize.HIGH_800, saved.defaultCoverSize)
        assertEquals(90, saved.jpegQualityPercent)
        assertTrue(saved.createCompressedCopy)
    }

    @Test
    fun optimizationArabicStrings_matchRequiredLabels() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("الجودة والتخزين", context.getString(R.string.settings_quality_title))
        assertEquals("استخراج الصوت دون إعادة ترميز", context.getString(R.string.video_stream_copy_title))
        assertEquals("استخراج الصوت دون إعادة ترميز", context.getString(R.string.settings_preserve_codec_title))
        assertTrue(context.getString(R.string.video_flac_lossy_source_warning, "AAC").contains("FLAC"))
        assertTrue(context.getString(R.string.cover_editor_transparency_preserved).contains("PNG"))
    }
}
