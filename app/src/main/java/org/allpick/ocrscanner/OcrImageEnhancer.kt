package org.allpick.ocrscanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import androidx.exifinterface.media.ExifInterface
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Fast native Canvas/ColorMatrix image pre-processor for high-precision OCR.
 * - Fixes EXIF camera rotation
 * - Normalizes resolution (upscales tiny screenshots, caps huge photos to 2200px for speed)
 * - Optional high-contrast grayscale sharpening for receipts, books, and dim lighting
 */
object OcrImageEnhancer {

    private const val MIN_OPTIMAL_DIM = 1400
    private const val MAX_OPTIMAL_DIM = 2200

    fun loadNormalizedBitmap(
        context: Context,
        uri: Uri,
        enhanceDocumentContrast: Boolean
    ): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, bounds)
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        val maxSide = max(bounds.outWidth, bounds.outHeight)
        var sampleSize = 1
        while (maxSide / sampleSize > MAX_OPTIMAL_DIM * 2) {
            sampleSize *= 2
        }

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }

        val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
            BitmapFactory.decodeStream(stream, null, decodeOpts)
        } ?: return null

        val rotationDegrees = readExifRotation(context, uri)
        val oriented = if (rotationDegrees != 0) {
            rotateBitmap(decoded, rotationDegrees).also {
                if (it != decoded) decoded.recycle()
            }
        } else {
            decoded
        }

        return prepareBitmapForOcr(oriented, enhanceDocumentContrast, recycleSource = true)
    }

    fun prepareBitmapForOcr(
        source: Bitmap,
        enhanceDocumentContrast: Boolean,
        recycleSource: Boolean = false
    ): Bitmap {
        val srcW = source.width
        val srcH = source.height
        val maxDim = max(srcW, srcH)

        val scale = when {
            maxDim > MAX_OPTIMAL_DIM -> MAX_OPTIMAL_DIM.toFloat() / maxDim.toFloat()
            enhanceDocumentContrast && maxDim < MIN_OPTIMAL_DIM ->
                (MIN_OPTIMAL_DIM.toFloat() / max(1, maxDim).toFloat()).coerceAtMost(2.2f)
            else -> 1f
        }

        val targetW = max(1, (srcW * scale).roundToInt())
        val targetH = max(1, (srcH * scale).roundToInt())
        val pad = 20

        val out = Bitmap.createBitmap(targetW + pad * 2, targetH + pad * 2, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (enhanceDocumentContrast) {
            // Grayscale + crisp contrast boost (1.42x) + slight brightness lift to clear paper shadows
            val grayMatrix = ColorMatrix().apply { setSaturation(0f) }
            val contrast = 1.42f
            val translate = (-0.5f * contrast + 0.5f) * 255f + 10f
            val contrastMatrix = ColorMatrix(
                floatArrayOf(
                    contrast, 0f, 0f, 0f, translate,
                    0f, contrast, 0f, 0f, translate,
                    0f, 0f, contrast, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
            grayMatrix.postConcat(contrastMatrix)
            paint.colorFilter = ColorMatrixColorFilter(grayMatrix)
        }

        val matrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate(pad.toFloat(), pad.toFloat())
        }
        canvas.drawBitmap(source, matrix, paint)

        if (recycleSource && !source.isRecycled) {
            source.recycle()
        }
        return out
    }

    private fun readExifRotation(context: Context, uri: Uri): Int {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270
                    else -> 0
                }
            } ?: 0
        } catch (_: Exception) {
            0
        }
    }

    private fun rotateBitmap(bitmap: Bitmap, degrees: Int): Bitmap {
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
    }
}
