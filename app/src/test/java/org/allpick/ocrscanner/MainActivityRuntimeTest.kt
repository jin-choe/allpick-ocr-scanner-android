package org.allpick.ocrscanner

import android.graphics.Bitmap
import android.graphics.Color
import android.view.View
import android.widget.Button
import androidx.test.core.app.ApplicationProvider
import com.google.android.material.chip.ChipGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MainActivityRuntimeTest {

    @Test
    fun mainActivity_launchesWithDefaultFourLanguages_andNoClippingAt130PercentFont() {
        RuntimeEnvironment.setFontScale(1.3f)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val chipGroup = activity.findViewById<ChipGroup>(R.id.chipGroupLanguages)
        assertNotNull(chipGroup)
        assertEquals("Default top bar must have 4 languages (KO, EN, ZH, JA)", 4, chipGroup.childCount)

        val btnScan = activity.findViewById<Button>(R.id.btnScanCamera)
        val btnGallery = activity.findViewById<Button>(R.id.btnPickGallery)
        val btnPdf = activity.findViewById<Button>(R.id.btnPickPdf)
        val btnCopy = activity.findViewById<Button>(R.id.btnCopyText)
        val btnTranslate = activity.findViewById<Button>(R.id.btnTranslateText)

        assertTrue(btnScan.visibility == View.VISIBLE)
        assertTrue(btnGallery.visibility == View.VISIBLE)
        assertTrue(btnPdf.visibility == View.VISIBLE)
        assertTrue(btnCopy.visibility == View.VISIBLE)
        assertTrue(btnTranslate.visibility == View.VISIBLE)

        // Verify generous layout measurement without zero-height collapse
        val root = activity.window.decorView.findViewById<View>(android.R.id.content)
        val widthSpec = View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY)
        val heightSpec = View.MeasureSpec.makeMeasureSpec(2200, View.MeasureSpec.EXACTLY)
        root.measure(widthSpec, heightSpec)
        root.layout(0, 0, 1080, 2200)
        assertTrue("Camera scan button height must be >= 48px", btnScan.measuredHeight >= 48)
    }

    @Test
    fun languageCatalog_addsAndPersistsExtraLanguage() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        OcrLanguageCatalog.addExtraLanguage(ctx, "hi")
        OcrLanguageCatalog.setSelectedLanguage(ctx, "hi")

        assertEquals("hi", OcrLanguageCatalog.getSelectedLanguage(ctx).id)
        val visibleIds = OcrLanguageCatalog.getVisibleLanguages(ctx).map { it.id }
        assertTrue(visibleIds.containsAll(listOf("ko", "en", "zh", "ja", "hi")))
    }

    @Test
    fun textProcessor_formatsParagraphsAndExtractsEntities() {
        val raw = "안녕하세요\n올픽 OCR 스캐너입니다.\n\n1. 첫 번째 항목\n2. 두 번째 항목\n홈페이지: https://allpick.org/ocr\n이메일: test@allpick.org\n전화: 010-1234-5678"
        val merged = OcrTextProcessor.formatText(raw, mergeLineBreaks = true)
        assertTrue(merged.contains("안녕하세요 올픽 OCR 스캐너입니다."))
        assertTrue(merged.contains("1. 첫 번째 항목\n2. 두 번째 항목"))

        val entities = OcrTextProcessor.extractEntities(raw)
        assertFalse(entities.isEmpty)
        assertTrue(entities.urls.contains("https://allpick.org/ocr"))
        assertTrue(entities.emails.contains("test@allpick.org"))
        assertTrue(entities.phones.contains("010-1234-5678"))
    }

    @Test
    fun imageEnhancer_normalizesSmallScreenshotWithPadding() {
        val tiny = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        tiny.eraseColor(Color.WHITE)

        val enhanced = OcrImageEnhancer.prepareBitmapForOcr(tiny, enhanceDocumentContrast = true, recycleSource = true)
        assertTrue("Small image should be upscaled for higher OCR precision", enhanced.width > 800)
        assertFalse(enhanced.isRecycled)
        enhanced.recycle()
    }

    @Test
    fun historyStore_savesAndDeletesEntries() {
        val ctx = ApplicationProvider.getApplicationContext<android.content.Context>()
        OcrHistoryStore.clearAll(ctx)
        val saved = OcrHistoryStore.saveNew(ctx, "한국어", "사진 선택", "추출된 샘플 텍스트")
        val loaded = OcrHistoryStore.load(ctx)
        assertEquals(1, loaded.size)
        assertEquals("추출된 샘플 텍스트", loaded.first().text)

        OcrHistoryStore.delete(ctx, saved.id)
        assertTrue(OcrHistoryStore.load(ctx).isEmpty())
    }

    @Test
    fun pdfExporter_wrapsMultilineKoreanAndEnglishTextCleanly() {
        val sample = "한국어와 English가 포함된 OCR 결과 테스트입니다.\n둘째 줄 내용.\n" + "가".repeat(120)
        val lines = OcrPdfExporter.wrapTextForExport(sample, maxCharsPerLine = 50)
        assertTrue("Long line should wrap across multiple lines", lines.size >= 5)
        assertEquals("둘째 줄 내용.", lines[1])
    }
}
