package org.allpick.ocrscanner

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object OcrPdfExporter {

    private const val PAGE_WIDTH = 595   // A4 at 72 DPI
    private const val PAGE_HEIGHT = 842
    private const val MARGIN_X = 48
    private const val MARGIN_TOP = 56
    private const val MARGIN_BOTTOM = 56

    /**
     * Pure-Kotlin line wrapper for deterministic pagination verification in unit tests.
     */
    fun wrapTextForExport(bodyText: String, maxCharsPerLine: Int = 52): List<String> {
        val result = mutableListOf<String>()
        for (rawLine in bodyText.replace("\r\n", "\n").split("\n")) {
            if (rawLine.isEmpty()) {
                result.add("")
                continue
            }
            var idx = 0
            while (idx < rawLine.length) {
                val end = (idx + maxCharsPerLine).coerceAtMost(rawLine.length)
                result.add(rawLine.substring(idx, end))
                idx = end
            }
        }
        return result
    }

    /**
     * Generates a clean multi-page A4 PDF containing the extracted OCR text.
     */
    fun buildPdfBytes(
        title: String,
        bodyText: String,
        footerAppName: String = "Allpick AI OCR Scanner"
    ): ByteArray {
        val doc = PdfDocument()
        val contentWidth = PAGE_WIDTH - MARGIN_X * 2
        val maxContentHeight = PAGE_HEIGHT - MARGIN_TOP - MARGIN_BOTTOM

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 11f
            typeface = Typeface.DEFAULT
        }
        val footerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 9f
        }

        val fullLayout = StaticLayout.Builder
            .obtain(bodyText, 0, bodyText.length, bodyPaint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(4f, 1.15f)
            .setIncludePad(false)
            .build()

        var lineIndex = 0
        var pageNum = 1
        val totalLines = fullLayout.lineCount.coerceAtLeast(1)

        while (lineIndex < totalLines) {
            val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNum).create()
            val page = doc.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)

            var currentY = MARGIN_TOP.toFloat()
            if (pageNum == 1) {
                canvas.drawText(title, MARGIN_X.toFloat(), currentY + 12f, titlePaint)
                currentY += 30f
            }

            val availableBottom = (PAGE_HEIGHT - MARGIN_BOTTOM).toFloat()
            while (lineIndex < fullLayout.lineCount) {
                val lineHeight = (fullLayout.getLineBottom(lineIndex) - fullLayout.getLineTop(lineIndex)).toFloat()
                if (currentY + lineHeight > availableBottom && currentY > MARGIN_TOP + 36f) {
                    break
                }
                val start = fullLayout.getLineStart(lineIndex)
                val end = fullLayout.getLineEnd(lineIndex)
                val lineStr = bodyText.substring(start, end).replace("\n", "")
                val baselineOffset = (fullLayout.getLineBaseline(lineIndex) - fullLayout.getLineTop(lineIndex)).toFloat()
                canvas.drawText(lineStr, MARGIN_X.toFloat(), currentY + baselineOffset, bodyPaint)
                currentY += lineHeight
                lineIndex++
            }

            canvas.drawText(
                "$footerAppName · Page $pageNum",
                MARGIN_X.toFloat(),
                (PAGE_HEIGHT - 24).toFloat(),
                footerPaint
            )
            doc.finishPage(page)
            pageNum++

            if (fullLayout.lineCount == 0) break
        }

        val baos = ByteArrayOutputStream()
        doc.writeTo(baos)
        doc.close()
        return baos.toByteArray()
    }

    fun saveTxtToDownloads(context: Context, text: String): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val filename = "Allpick_OCR_$stamp.txt"
        val bytes = ("\uFEFF" + text).toByteArray(Charsets.UTF_8)
        saveBytesToDownloads(context, filename, "text/plain", bytes)
        return filename
    }

    fun savePdfToDownloads(context: Context, title: String, text: String): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val filename = "Allpick_OCR_$stamp.pdf"
        val bytes = buildPdfBytes(title, text, context.getString(R.string.header_title))
        saveBytesToDownloads(context, filename, "application/pdf", bytes)
        return filename
    }

    fun createShareablePdfUri(context: Context, title: String, text: String): Uri {
        val dir = File(context.cacheDir, "shared_ocr").apply { mkdirs() }
        val file = File(dir, "Allpick_OCR_Result.pdf")
        FileOutputStream(file).use {
            it.write(buildPdfBytes(title, text, context.getString(R.string.header_title)))
        }
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }

    private fun saveBytesToDownloads(
        context: Context,
        filename: String,
        mimeType: String,
        bytes: ByteArray
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, filename)
                put(MediaStore.Downloads.MIME_TYPE, mimeType)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/AllpickOCR")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException(context.getString(R.string.error_create_download_file))
            resolver.openOutputStream(uri)?.use { it.write(bytes) }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "AllpickOCR").apply {
                mkdirs()
            }
            FileOutputStream(File(dir, filename)).use { it.write(bytes) }
        }
    }
}
