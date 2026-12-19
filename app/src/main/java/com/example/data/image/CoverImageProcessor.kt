package com.example.data.image

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.media.ExifInterface
import android.net.Uri
import com.example.domain.model.CoverAspectRatio
import com.example.domain.model.CoverFillBackground
import com.example.domain.model.CoverFitMode
import com.example.domain.model.CoverImageFormat
import com.example.domain.model.CoverOutputSize
import com.example.domain.model.EmbeddedPicture
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class LoadedSourceImage(
    val uriString: String,
    val previewBitmap: Bitmap,
    val originalWidth: Int,
    val originalHeight: Int,
)

data class CropTransform(
    val scale: Float = 1f,
    val offsetXFraction: Float = 0f,
    val offsetYFraction: Float = 0f,
    val rotationDegrees: Int = 0,
    val aspectRatio: CoverAspectRatio = CoverAspectRatio.ORIGINAL,
    val freeAspectRatio: Float = 1f,
    val fitMode: CoverFitMode = CoverFitMode.FIT,
    val fillBackground: CoverFillBackground = CoverFillBackground.BLUR,
)

object CoverImageProcessor {

    const val MAX_DECODE_DIMENSION = 2048
    const val DEFAULT_JPEG_QUALITY = 85
    const val MIN_FREE_ASPECT_RATIO = 0.25f
    const val MAX_FREE_ASPECT_RATIO = 4.0f
    private const val THUMBNAIL_MAX_PX = 224
    private const val THUMBNAIL_JPEG_QUALITY = 84

    fun loadSourceImage(contentResolver: ContentResolver, uri: Uri): LoadedSourceImage? {
        val orientation = runCatching {
            contentResolver.openInputStream(uri)?.use { stream ->
                ExifInterface(stream).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            } ?: ExifInterface.ORIENTATION_NORMAL
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sampleSize = 1
        while (max(rawW / sampleSize, rawH / sampleSize) > MAX_DECODE_DIMENSION * 2) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOptions)
        } ?: return null

        return finalizeLoadedBitmap(uri.toString(), decoded, rawW, rawH, orientation)
    }

    fun loadSourceImageFromFile(file: File, maxDimension: Int = MAX_DECODE_DIMENSION): LoadedSourceImage? {
        if (!file.exists() || !file.isFile || file.length() <= 0L) return null
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL,
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        val rawW = bounds.outWidth
        val rawH = bounds.outHeight
        if (rawW <= 0 || rawH <= 0) return null

        var sampleSize = 1
        while (max(rawW / sampleSize, rawH / sampleSize) > maxDimension * 2) {
            sampleSize *= 2
        }

        val decodeOptions = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOptions) ?: return null
        return finalizeLoadedBitmap(file.absolutePath, decoded, rawW, rawH, orientation, maxDimension)
    }

    private fun finalizeLoadedBitmap(
        uriString: String,
        decoded: Bitmap,
        rawW: Int,
        rawH: Int,
        orientation: Int,
        maxDimension: Int = MAX_DECODE_DIMENSION,
    ): LoadedSourceImage {
        val oriented = applyExifOrientation(decoded, orientation)
        if (oriented !== decoded) decoded.recycle()

        val finalBitmap = if (max(oriented.width, oriented.height) > maxDimension) {
            val ratio = maxDimension.toFloat() / max(oriented.width, oriented.height)
            val scaledW = (oriented.width * ratio).roundToInt().coerceAtLeast(1)
            val scaledH = (oriented.height * ratio).roundToInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(oriented, scaledW, scaledH, true)
            if (scaled !== oriented) oriented.recycle()
            scaled
        } else {
            oriented
        }

        val swapped = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
            orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
            orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
            orientation == ExifInterface.ORIENTATION_TRANSVERSE

        return LoadedSourceImage(
            uriString = uriString,
            previewBitmap = finalBitmap,
            originalWidth = if (swapped) rawH else rawW,
            originalHeight = if (swapped) rawW else rawH,
        )
    }

    fun hasVisibleTransparency(bitmap: Bitmap): Boolean {
        if (!bitmap.hasAlpha()) return false
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return false
        val stepX = max(1, w / 32)
        val stepY = max(1, h / 32)
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                if ((bitmap.getPixel(x, y) ushr 24) < 250) return true
                x += stepX
            }
            y += stepY
        }
        return false
    }

    fun suggestFormat(bitmap: Bitmap): CoverImageFormat =
        if (hasVisibleTransparency(bitmap)) CoverImageFormat.PNG else CoverImageFormat.JPEG

    fun rotateBitmap90(source: Bitmap, clockwise: Boolean): Bitmap {
        val matrix = Matrix().apply { postRotate(if (clockwise) 90f else -90f) }
        return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
    }

    fun resolveTargetAspectRatio(
        sourceWidth: Int,
        sourceHeight: Int,
        transform: CropTransform,
    ): Float {
        val safeW = sourceWidth.coerceAtLeast(1).toFloat()
        val safeH = sourceHeight.coerceAtLeast(1).toFloat()
        val originalRatio = (safeW / safeH).coerceIn(MIN_FREE_ASPECT_RATIO, MAX_FREE_ASPECT_RATIO)
        return when (transform.aspectRatio) {
            CoverAspectRatio.ORIGINAL -> originalRatio
            CoverAspectRatio.FREE -> transform.freeAspectRatio.coerceIn(MIN_FREE_ASPECT_RATIO, MAX_FREE_ASPECT_RATIO)
            else -> (transform.aspectRatio.ratio ?: originalRatio).coerceIn(MIN_FREE_ASPECT_RATIO, MAX_FREE_ASPECT_RATIO)
        }
    }

    fun isSameAspectAsOriginal(
        sourceWidth: Int,
        sourceHeight: Int,
        transform: CropTransform,
    ): Boolean {
        if (transform.aspectRatio == CoverAspectRatio.ORIGINAL) return true
        val safeW = sourceWidth.coerceAtLeast(1).toFloat()
        val safeH = sourceHeight.coerceAtLeast(1).toFloat()
        val orig = safeW / safeH
        val target = resolveTargetAspectRatio(sourceWidth, sourceHeight, transform)
        return abs(orig - target) <= 0.01f
    }

    /**
     * True when the current transform will discard part of the source image outside the frame.
     */
    fun willCropImage(
        sourceWidth: Int,
        sourceHeight: Int,
        transform: CropTransform,
    ): Boolean {
        if (transform.scale > 1.02f) return true
        if (transform.fitMode == CoverFitMode.FILL && !isSameAspectAsOriginal(sourceWidth, sourceHeight, transform)) {
            return true
        }
        return false
    }

    fun isTransformUnmodified(transform: CropTransform): Boolean =
        transform.aspectRatio == CoverAspectRatio.ORIGINAL &&
            transform.rotationDegrees % 360 == 0 &&
            transform.scale <= 1.01f &&
            abs(transform.offsetXFraction) <= 0.005f &&
            abs(transform.offsetYFraction) <= 0.005f

    /**
     * Computes maximum allowable translation offset (as fractions of viewport width/height)
     * for both Fit and Fill modes.
     * - Fill mode: prevents exposing empty borders around the image.
     * - Fit mode: keeps the whole image centered at scale 1f, allowing panning only when zoomed in.
     */
    fun maxOffsetFractions(
        bitmapWidth: Int,
        bitmapHeight: Int,
        targetAspectRatio: Float,
        scale: Float,
        fitMode: CoverFitMode,
    ): Pair<Float, Float> {
        if (bitmapWidth <= 0 || bitmapHeight <= 0) return 0f to 0f
        val safeAspect = targetAspectRatio.coerceIn(MIN_FREE_ASPECT_RATIO, MAX_FREE_ASPECT_RATIO)
        val vpW = safeAspect
        val vpH = 1f
        val imgRatio = bitmapWidth.toFloat() / bitmapHeight.toFloat()
        val safeScale = scale.coerceIn(1f, 6f)

        val baseScale = if (fitMode == CoverFitMode.FILL) {
            max(vpW / bitmapWidth.toFloat(), vpH / bitmapHeight.toFloat())
        } else {
            min(vpW / bitmapWidth.toFloat(), vpH / bitmapHeight.toFloat())
        }
        val drawnW = bitmapWidth * baseScale * safeScale
        val drawnH = bitmapHeight * baseScale * safeScale

        val maxX = (((drawnW - vpW) / 2f) / vpW).coerceAtLeast(0f)
        val maxY = (((drawnH - vpH) / 2f) / vpH).coerceAtLeast(0f)
        return maxX to maxY
    }

    /**
     * Computes final output width & height while keeping aspect ratio and resolution decoupled:
     * - [CoverOutputSize.ORIGINAL] preserves full source resolution (capped at [MAX_DECODE_DIMENSION]).
     * - Selecting a smaller [CoverOutputSize] limits only the longest side without distorting aspect ratio.
     */
    fun resolveOutputDimensions(
        sourceWidth: Int,
        sourceHeight: Int,
        transform: CropTransform,
        outputSize: CoverOutputSize,
    ): Pair<Int, Int> {
        val safeW = sourceWidth.coerceAtLeast(1)
        val safeH = sourceHeight.coerceAtLeast(1)
        val srcRatio = safeW.toFloat() / safeH.toFloat()
        val targetRatio = resolveTargetAspectRatio(safeW, safeH, transform)

        val naturalW: Int
        val naturalH: Int
        if (isSameAspectAsOriginal(safeW, safeH, transform)) {
            naturalW = safeW
            naturalH = safeH
        } else if (transform.fitMode == CoverFitMode.FIT) {
            if (srcRatio >= targetRatio) {
                naturalW = safeW
                naturalH = (safeW / targetRatio).roundToInt().coerceAtLeast(1)
            } else {
                naturalH = safeH
                naturalW = (safeH * targetRatio).roundToInt().coerceAtLeast(1)
            }
        } else {
            if (srcRatio >= targetRatio) {
                naturalH = safeH
                naturalW = (safeH * targetRatio).roundToInt().coerceAtLeast(1)
            } else {
                naturalW = safeW
                naturalH = (safeW / targetRatio).roundToInt().coerceAtLeast(1)
            }
        }

        val maxEdge = min(outputSize.pixels ?: MAX_DECODE_DIMENSION, MAX_DECODE_DIMENSION)
        val longest = max(naturalW, naturalH)
        return if (longest > maxEdge) {
            val scale = maxEdge.toFloat() / longest.toFloat()
            val outW = (naturalW * scale).roundToInt().coerceAtLeast(1)
            val outH = (naturalH * scale).roundToInt().coerceAtLeast(1)
            outW to outH
        } else {
            naturalW to naturalH
        }
    }

    fun formatAspectRatioLabel(width: Int, height: Int): String {
        if (width <= 0 || height <= 0) return "—"
        val gcd = gcd(width, height)
        val rw = width / gcd
        val rh = height / gcd
        return if (rw <= 21 && rh <= 21) {
            "$rw:$rh"
        } else {
            val ratio = width.toFloat() / height.toFloat()
            if (ratio >= 1f) {
                String.format(Locale.US, "%.2f:1", ratio)
            } else {
                String.format(Locale.US, "1:%.2f", 1f / ratio)
            }
        }
    }

    private fun gcd(a: Int, b: Int): Int {
        var x = abs(a)
        var y = abs(b)
        while (y != 0) {
            val t = x % y
            x = y
            y = t
        }
        return x.coerceAtLeast(1)
    }

    fun resolveFillBackgroundArgb(
        bitmap: Bitmap,
        background: CoverFillBackground,
    ): Int = when (background) {
        CoverFillBackground.DARK -> 0xFF121214.toInt()
        CoverFillBackground.LIGHT -> 0xFFF5F3EE.toInt()
        CoverFillBackground.AMBIENT -> darkenArgb(extractAmbientTintArgb(bitmap), 0.36f)
        CoverFillBackground.BLUR -> 0xFF141418.toInt()
        CoverFillBackground.TRANSPARENT -> Color.TRANSPARENT
    }

    private fun darkenArgb(color: Int, factor: Float): Int {
        val r = (((color shr 16) and 0xFF) * factor).roundToInt().coerceIn(0, 255)
        val g = (((color shr 8) and 0xFF) * factor).roundToInt().coerceIn(0, 255)
        val b = ((color and 0xFF) * factor).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    fun cropAndEncode(
        source: Bitmap,
        transform: CropTransform,
        outputSize: CoverOutputSize,
        format: CoverImageFormat,
        jpegQuality: Int = DEFAULT_JPEG_QUALITY,
        preserveTransparency: Boolean = true,
    ): EmbeddedPicture {
        val rotated = if (transform.rotationDegrees % 360 != 0) {
            val matrix = Matrix().apply { postRotate((transform.rotationDegrees % 360).toFloat()) }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
        } else {
            source
        }

        val sourceHasTransparency = hasVisibleTransparency(rotated)
        val normalizedTransform = transform.copy(rotationDegrees = 0)
        val needsTransparentBg = normalizedTransform.fitMode == CoverFitMode.FIT &&
            !isSameAspectAsOriginal(rotated.width, rotated.height, normalizedTransform) &&
            normalizedTransform.fillBackground == CoverFillBackground.TRANSPARENT

        val (targetW, targetH) = resolveOutputDimensions(
            sourceWidth = rotated.width,
            sourceHeight = rotated.height,
            transform = normalizedTransform,
            outputSize = outputSize,
        )
        val rendered = renderProcessedBitmap(rotated, normalizedTransform, targetW, targetH)
        if (rotated !== source) rotated.recycle()

        val effectiveFormat = if (
            needsTransparentBg ||
            (preserveTransparency && format == CoverImageFormat.JPEG && sourceHasTransparency)
        ) {
            CoverImageFormat.PNG
        } else {
            format
        }

        val clampedQuality = jpegQuality.coerceIn(50, 100)
        // Re-encoding via Bitmap.compress produces a fresh image stream without extraneous EXIF metadata.
        val bytes = ByteArrayOutputStream().use { out ->
            val compressFormat = when (effectiveFormat) {
                CoverImageFormat.JPEG -> Bitmap.CompressFormat.JPEG
                CoverImageFormat.PNG -> Bitmap.CompressFormat.PNG
            }
            val quality = if (effectiveFormat == CoverImageFormat.JPEG) clampedQuality else 100
            rendered.compress(compressFormat, quality, out)
            out.toByteArray()
        }
        val width = rendered.width
        val height = rendered.height
        rendered.recycle()

        return EmbeddedPicture(
            data = bytes,
            mimeType = effectiveFormat.mimeType,
            width = width,
            height = height,
            pictureType = "Front Cover",
            description = "",
        )
    }

    fun renderProcessedBitmap(
        bitmap: Bitmap,
        transform: CropTransform,
        targetWidthPx: Int,
        targetHeightPx: Int,
    ): Bitmap {
        val outW = targetWidthPx.coerceAtLeast(1)
        val outH = targetHeightPx.coerceAtLeast(1)
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val bw = bitmap.width.toFloat().coerceAtLeast(1f)
        val bh = bitmap.height.toFloat().coerceAtLeast(1f)
        val targetAspect = outW.toFloat() / outH.toFloat()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)

        val sameAspect = abs((bw / bh) - targetAspect) <= 0.01f
        val showBackground = transform.fitMode == CoverFitMode.FIT && !sameAspect
        if (showBackground) {
            when (transform.fillBackground) {
                CoverFillBackground.TRANSPARENT -> {
                    // Canvas starts fully transparent.
                }
                CoverFillBackground.BLUR -> {
                    drawSoftBlurredBackground(canvas, bitmap, outW, outH, paint)
                }
                else -> {
                    canvas.drawColor(resolveFillBackgroundArgb(bitmap, transform.fillBackground))
                }
            }
        }

        val scale = transform.scale.coerceIn(1f, 6f)
        val baseScale = if (transform.fitMode == CoverFitMode.FILL) {
            max(outW / bw, outH / bh)
        } else {
            min(outW / bw, outH / bh)
        }
        val (maxX, maxY) = maxOffsetFractions(
            bitmapWidth = bitmap.width,
            bitmapHeight = bitmap.height,
            targetAspectRatio = targetAspect,
            scale = scale,
            fitMode = transform.fitMode,
        )
        val clampedX = transform.offsetXFraction.coerceIn(-maxX, maxX)
        val clampedY = transform.offsetYFraction.coerceIn(-maxY, maxY)

        val drawScale = baseScale * scale
        val dx = (outW - bw * drawScale) / 2f + clampedX * outW
        val dy = (outH - bh * drawScale) / 2f + clampedY * outH

        val matrix = Matrix().apply {
            postScale(drawScale, drawScale)
            postTranslate(dx, dy)
        }
        canvas.drawBitmap(bitmap, matrix, paint)
        return out
    }

    private fun drawSoftBlurredBackground(
        canvas: Canvas,
        source: Bitmap,
        outW: Int,
        outH: Int,
        paint: Paint,
    ) {
        val tinyW = max(12, min(40, outW / 18))
        val tinyH = max(12, min(40, outH / 18))
        val bgScale = max(outW.toFloat() / source.width.toFloat(), outH.toFloat() / source.height.toFloat())
        val cropW = (outW / bgScale).roundToInt().coerceIn(1, source.width)
        val cropH = (outH / bgScale).roundToInt().coerceIn(1, source.height)
        val startX = ((source.width - cropW) / 2).coerceAtLeast(0)
        val startY = ((source.height - cropH) / 2).coerceAtLeast(0)
        val cropped = runCatching {
            Bitmap.createBitmap(source, startX, startY, cropW, cropH)
        }.getOrNull() ?: return
        val downsampled = Bitmap.createScaledBitmap(cropped, tinyW, tinyH, true)
        if (cropped !== source) cropped.recycle()
        val matrix = Matrix().apply {
            postScale(outW.toFloat() / downsampled.width.toFloat(), outH.toFloat() / downsampled.height.toFloat())
        }
        canvas.drawBitmap(downsampled, matrix, paint)
        downsampled.recycle()
        canvas.drawColor(0x55000000)
    }

    fun decodeDisplayBitmap(data: ByteArray, maxDimension: Int = 1024): Bitmap? {
        if (data.isEmpty()) return null
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return@runCatching null
            var sample = 1
            val longest = max(w, h)
            if (longest > maxDimension) {
                sample = max(1, Integer.highestOneBit(ceil(longest.toDouble() / maxDimension).toInt()))
            }
            val opts = BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            BitmapFactory.decodeByteArray(data, 0, data.size, opts)
        }.getOrNull()
    }

    /**
     * Generates a lightweight history thumbnail while preserving the original aspect ratio.
     */
    fun createThumbnailJpeg(data: ByteArray): ByteArray? {
        val decoded = decodeDisplayBitmap(data, THUMBNAIL_MAX_PX * 2) ?: return null
        val longest = max(decoded.width, decoded.height).coerceAtLeast(1)
        val thumb = if (longest > THUMBNAIL_MAX_PX) {
            val ratio = THUMBNAIL_MAX_PX.toFloat() / longest.toFloat()
            val w = (decoded.width * ratio).roundToInt().coerceAtLeast(1)
            val h = (decoded.height * ratio).roundToInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(decoded, w, h, true).also {
                if (it !== decoded) decoded.recycle()
            }
        } else {
            decoded
        }
        val out = ByteArrayOutputStream().use {
            thumb.compress(Bitmap.CompressFormat.JPEG, THUMBNAIL_JPEG_QUALITY, it)
            it.toByteArray()
        }
        thumb.recycle()
        return out
    }

    fun extractAmbientTintArgb(bitmap: Bitmap): Int {
        return runCatching {
            val small = Bitmap.createScaledBitmap(bitmap, 16, 16, true)
            var rSum = 0L
            var gSum = 0L
            var bSum = 0L
            var weightSum = 0L
            for (y in 0 until small.height) {
                for (x in 0 until small.width) {
                    val c = small.getPixel(x, y)
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    val maxC = max(r, max(g, b))
                    val minC = min(r, min(g, b))
                    val satWeight = (maxC - minC) + 16
                    val lumOk = if (maxC in 28..245) satWeight else 4
                    rSum += r * lumOk
                    gSum += g * lumOk
                    bSum += b * lumOk
                    weightSum += lumOk
                }
            }
            if (small !== bitmap) small.recycle()
            if (weightSum <= 0L) return@runCatching 0xFFE8A85A.toInt()
            val r = (rSum / weightSum).toInt().coerceIn(0, 255)
            val g = (gSum / weightSum).toInt().coerceIn(0, 255)
            val b = (bSum / weightSum).toInt().coerceIn(0, 255)
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }.getOrDefault(0xFFE8A85A.toInt())
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
