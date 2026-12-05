package org.allpick.ocrscanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.google.mlkit.vision.text.devanagari.DevanagariTextRecognizerOptions
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import com.google.mlkit.vision.text.korean.KoreanTextRecognizerOptions
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlin.math.min

data class OcrBatchResult(
    val text: String,
    val pageCount: Int,
    val elapsedMs: Long
)

class OcrEngine(private val context: Context) {

    private val recognizers = mutableMapOf<OcrScript, TextRecognizer>()

    private fun getRecognizer(script: OcrScript): TextRecognizer {
        return recognizers.getOrPut(script) {
            when (script) {
                OcrScript.KOREAN ->
                    TextRecognition.getClient(KoreanTextRecognizerOptions.Builder().build())
                OcrScript.LATIN ->
                    TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                OcrScript.CHINESE ->
                    TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                OcrScript.JAPANESE ->
                    TextRecognition.getClient(JapaneseTextRecognizerOptions.Builder().build())
                OcrScript.DEVANAGARI ->
                    TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
            }
        }
    }

    /**
     * Triggers Google Play Services on-demand download for an optional script module
     * so base APK stays lightweight while ensuring instant offline recognition afterward.
     */
    suspend fun ensureScriptModuleInstalled(script: OcrScript): Boolean {
        return withContext(Dispatchers.IO) {
            try {
                val recognizer = getRecognizer(script)
                val client = ModuleInstall.getClient(context.applicationContext)
                val availability = client.areModulesAvailable(recognizer).await()
                if (availability.areModulesAvailable()) {
                    true
                } else {
                    val req = ModuleInstallRequest.newBuilder()
                        .addApi(recognizer)
                        .build()
                    client.installModules(req).await()
                    true
                }
            } catch (_: Exception) {
                // Play Services will also auto-fetch on first process() call if needed
                false
            }
        }
    }

    suspend fun recognizeImages(
        uris: List<Uri>,
        script: OcrScript,
        enhanceDocumentContrast: Boolean,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): OcrBatchResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val recognizer = getRecognizer(script)
        val outputs = mutableListOf<String>()

        uris.forEachIndexed { idx, uri ->
            withContext(Dispatchers.Main) { onProgress(idx + 1, uris.size) }
            val bmp = OcrImageEnhancer.loadNormalizedBitmap(context, uri, enhanceDocumentContrast)
                ?: return@forEachIndexed
            try {
                val image = InputImage.fromBitmap(bmp, 0)
                val result = recognizer.process(image).await()
                val text = OcrTextProcessor.extractOrderedText(result)
                if (text.isNotEmpty()) {
                    if (uris.size > 1) {
                        val header = context.getString(R.string.ocr_page_header, idx + 1)
                        outputs.add("$header\n$text")
                    } else {
                        outputs.add(text)
                    }
                }
            } finally {
                if (!bmp.isRecycled) bmp.recycle()
            }
        }

        OcrBatchResult(
            text = outputs.joinToString("\n\n").trim(),
            pageCount = uris.size,
            elapsedMs = System.currentTimeMillis() - start
        )
    }

    suspend fun recognizePdf(
        pdfUri: Uri,
        script: OcrScript,
        enhanceDocumentContrast: Boolean,
        maxPages: Int = 20,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): OcrBatchResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        val recognizer = getRecognizer(script)
        val outputs = mutableListOf<String>()
        var processedPages = 0

        val pfd = context.contentResolver.openFileDescriptor(pdfUri, "r")
            ?: throw IllegalStateException(context.getString(R.string.error_cannot_open_pdf))

        pfd.use { descriptor ->
            PdfRenderer(descriptor).use { renderer ->
                val total = min(renderer.pageCount, maxPages)
                processedPages = total
                for (i in 0 until total) {
                    withContext(Dispatchers.Main) { onProgress(i + 1, total) }
                    renderer.openPage(i).use { page ->
                        val scale = 2.4f
                        val w = (page.width * scale).toInt().coerceIn(800, 2200)
                        val h = (page.height * scale).toInt().coerceIn(800, 3000)
                        val rawBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                        Canvas(rawBmp).drawColor(Color.WHITE)
                        page.render(rawBmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)

                        val prepared = OcrImageEnhancer.prepareBitmapForOcr(
                            rawBmp,
                            enhanceDocumentContrast,
                            recycleSource = true
                        )
                        try {
                            val visionText = recognizer.process(InputImage.fromBitmap(prepared, 0)).await()
                            val extracted = OcrTextProcessor.extractOrderedText(visionText)
                            if (extracted.isNotEmpty()) {
                                if (total > 1) {
                                    val header = context.getString(R.string.ocr_pdf_page_header, i + 1)
                                    outputs.add("$header\n$extracted")
                                } else {
                                    outputs.add(extracted)
                                }
                            }
                        } finally {
                            if (!prepared.isRecycled) prepared.recycle()
                        }
                    }
                }
            }
        }

        OcrBatchResult(
            text = outputs.joinToString("\n\n").trim(),
            pageCount = processedPages,
            elapsedMs = System.currentTimeMillis() - start
        )
    }

    /**
     * On-device offline translation via Google ML Kit (downloads model strictly on demand).
     */
    suspend fun translateOffline(
        text: String,
        sourceLangCode: String,
        targetLangCode: String
    ): String = withContext(Dispatchers.IO) {
        if (sourceLangCode == targetLangCode) return@withContext text
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(sourceLangCode)
            .setTargetLanguage(targetLangCode)
            .build()
        val translator = Translation.getClient(options)
        try {
            val conditions = DownloadConditions.Builder().build()
            translator.downloadModelIfNeeded(conditions).await()
            translator.translate(text).await()
        } finally {
            translator.close()
        }
    }

    fun close() {
        recognizers.values.forEach {
            try {
                it.close()
            } catch (_: Exception) {
            }
        }
        recognizers.clear()
    }
}
