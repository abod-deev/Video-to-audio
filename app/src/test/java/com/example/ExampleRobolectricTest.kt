package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.image.CoverImageProcessor
import com.example.data.image.CropTransform
import com.example.data.local.AppDatabase
import com.example.data.local.HistoryRepository
import com.example.data.local.ProcessedFileEntity
import com.example.domain.model.AudioFormat
import com.example.domain.model.CoverAspectRatio
import com.example.domain.model.CoverFillBackground
import com.example.domain.model.CoverFitMode
import com.example.domain.model.CoverImageFormat
import com.example.domain.model.CoverOutputSize
import com.example.domain.model.OperationKind
import com.example.domain.model.SaveMode
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun appName_isArabicGhilaf() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("غلاف", context.getString(R.string.app_name))
    }

    @Test
    fun coverProcessor_preservesOriginalAspectRatioByDefaultAndSupportsDecoupledScaling() {
        val landscape = Bitmap.createBitmap(1600, 900, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(40, 80, 120))
        }
        val portrait = Bitmap.createBitmap(900, 1600, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(120, 60, 80))
        }

        // Default transform preserves exact original dimensions and does NOT crop.
        val defaultTransform = CropTransform()
        assertEquals(CoverAspectRatio.ORIGINAL, defaultTransform.aspectRatio)
        assertEquals(CoverFitMode.FIT, defaultTransform.fitMode)
        assertFalse(CoverImageProcessor.willCropImage(1600, 900, defaultTransform))

        val origEncoded = CoverImageProcessor.cropAndEncode(
            source = landscape,
            transform = defaultTransform,
            outputSize = CoverOutputSize.ORIGINAL,
            format = CoverImageFormat.JPEG,
        )
        assertEquals(1600, origEncoded.width)
        assertEquals(900, origEncoded.height)
        assertEquals("image/jpeg", origEncoded.mimeType)

        val portraitOrig = CoverImageProcessor.cropAndEncode(
            source = portrait,
            transform = defaultTransform,
            outputSize = CoverOutputSize.ORIGINAL,
            format = CoverImageFormat.JPEG,
        )
        assertEquals(900, portraitOrig.width)
        assertEquals(1600, portraitOrig.height)

        // Longest-side limit preserves aspect ratio (1600x900 -> 512x288).
        val scaled = CoverImageProcessor.cropAndEncode(
            source = landscape,
            transform = defaultTransform,
            outputSize = CoverOutputSize.MEDIUM_512,
            format = CoverImageFormat.JPEG,
        )
        assertEquals(512, scaled.width)
        assertEquals(288, scaled.height)

        // Aspect ratio selection in FIT mode never crops and does NOT reduce resolution automatically.
        val fitSquareTransform = CropTransform(
            aspectRatio = CoverAspectRatio.SQUARE,
            fitMode = CoverFitMode.FIT,
            fillBackground = CoverFillBackground.DARK,
        )
        assertFalse(CoverImageProcessor.willCropImage(1600, 900, fitSquareTransform))
        val fitSquare = CoverImageProcessor.cropAndEncode(
            source = landscape,
            transform = fitSquareTransform,
            outputSize = CoverOutputSize.ORIGINAL,
            format = CoverImageFormat.JPEG,
        )
        assertEquals(1600, fitSquare.width)
        assertEquals(1600, fitSquare.height)

        // Transparent Fit background forces PNG output.
        val transparentBg = CoverImageProcessor.cropAndEncode(
            source = landscape,
            transform = CropTransform(
                aspectRatio = CoverAspectRatio.PORTRAIT_9_16,
                fitMode = CoverFitMode.FIT,
                fillBackground = CoverFillBackground.TRANSPARENT,
            ),
            outputSize = CoverOutputSize.MEDIUM_512,
            format = CoverImageFormat.JPEG,
        )
        assertEquals("image/png", transparentBg.mimeType)
        assertEquals(512, transparentBg.height)
        assertTrue(transparentBg.width < transparentBg.height)

        // Explicit FILL mode on mismatched ratio marks willCropImage = true and supports panning.
        val fillTransform = CropTransform(
            aspectRatio = CoverAspectRatio.SQUARE,
            fitMode = CoverFitMode.FILL,
            scale = 1.5f,
            offsetXFraction = 0.2f,
        )
        assertTrue(CoverImageProcessor.willCropImage(1600, 900, fillTransform))
        val (maxX, maxY) = CoverImageProcessor.maxOffsetFractions(
            bitmapWidth = 1600,
            bitmapHeight = 900,
            targetAspectRatio = 1f,
            scale = 1f,
            fitMode = CoverFitMode.FILL,
        )
        assertTrue(maxX > 0.3f)
        assertEquals(0f, maxY, 0.001f)

        val fillEncoded = CoverImageProcessor.cropAndEncode(
            source = landscape,
            transform = fillTransform,
            outputSize = CoverOutputSize.HIGH_800,
            format = CoverImageFormat.JPEG,
        )
        assertEquals(800, fillEncoded.width)
        assertEquals(800, fillEncoded.height)

        // Free manual ratio works without cropping in FIT mode.
        val freeTransform = CropTransform(
            aspectRatio = CoverAspectRatio.FREE,
            freeAspectRatio = 2.0f,
            fitMode = CoverFitMode.FILL,
        )
        val (freeW, freeH) = CoverImageProcessor.resolveOutputDimensions(1600, 900, freeTransform, CoverOutputSize.HIGH_800)
        assertEquals(800, freeW)
        assertEquals(400, freeH)

        // History thumbnail preserves aspect ratio instead of forcing square crop.
        val thumbBytes = CoverImageProcessor.createThumbnailJpeg(origEncoded.data)
        assertNotNull(thumbBytes)
        val decodedThumb = BitmapFactory.decodeByteArray(thumbBytes!!, 0, thumbBytes.size)
        assertNotNull(decodedThumb)
        assertTrue(decodedThumb!!.width > decodedThumb.height)

        landscape.recycle()
        portrait.recycle()
    }

    @Test
    fun historyRepository_recordsAndCleansUpThumbnails() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val thumbDir = File(context.cacheDir, "test_thumbs_${System.nanoTime()}")
        val repo = HistoryRepository(db.processedFileDao(), thumbDir)

        val bmp = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(200, 140, 60))
        }
        val encoded = CoverImageProcessor.cropAndEncode(
            source = bmp,
            transform = CropTransform(),
            outputSize = CoverOutputSize.MEDIUM_512,
            format = CoverImageFormat.JPEG,
        )
        bmp.recycle()

        val id = repo.record(
            item = ProcessedFileEntity(
                fileUriString = "content://example/song.mp3",
                displayName = "song.mp3",
                title = "عنوان",
                artist = "فنان",
                album = "ألبوم",
                formatName = AudioFormat.MP3.name,
                operationKindName = OperationKind.ADD_COVER.name,
                saveModeName = SaveMode.SAVE_COPY.name,
                verified = true,
                errorMessage = null,
                originalSizeBytes = 1000L,
                finalSizeBytes = 2000L,
                embeddedPictureCount = 1,
                coverWidth = 512,
                coverHeight = 512,
                coverSizeBytes = encoded.sizeBytes,
                coverMimeType = "image/jpeg",
                audioIntegrityMatched = true,
                thumbnailPath = null,
                processedAtEpochMs = System.currentTimeMillis(),
            ),
            coverImageBytes = encoded.data,
        )

        val list = repo.allItems.first()
        assertEquals(1, list.size)
        val saved = list.first()
        assertEquals("عنوان", saved.title)
        assertNotNull(saved.thumbnailPath)
        val thumbFile = File(saved.thumbnailPath!!)
        assertTrue(thumbFile.exists())

        repo.deleteById(id)
        assertTrue(repo.allItems.first().isEmpty())
        assertFalse(thumbFile.exists())

        db.close()
        thumbDir.deleteRecursively()
    }
}
