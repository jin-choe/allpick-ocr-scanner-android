package org.allpick.ocrscanner

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.graphics.Insets
import androidx.core.os.LocaleListCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ApplicationProvider
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.Purchase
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

        val btnLanguage = activity.findViewById<Button>(R.id.btnLanguage)
        val btnRemoveAds = activity.findViewById<Button>(R.id.btnRemoveAds)
        val btnScan = activity.findViewById<Button>(R.id.btnScanCamera)
        val btnGallery = activity.findViewById<Button>(R.id.btnPickGallery)
        val btnPdf = activity.findViewById<Button>(R.id.btnPickPdf)
        val btnCopy = activity.findViewById<Button>(R.id.btnCopyText)
        val btnTranslate = activity.findViewById<Button>(R.id.btnTranslateText)

        assertTrue(btnLanguage.visibility == View.VISIBLE)
        assertTrue(btnRemoveAds.visibility == View.VISIBLE)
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
        assertTrue("Remove Ads button height must be >= 36px", btnRemoveAds.measuredHeight >= 36)
        assertTrue("Remove Ads button width must be > 0", btnRemoveAds.measuredWidth > 0)
        assertTrue("Camera scan button height must be >= 48px", btnScan.measuredHeight >= 48)
    }

    @Test
    fun allTenUiLocales_loadCleanlyAndLaunchMainActivity() {
        val expectedByLocale = listOf(
            Triple("en", "OCR Scanner", "🌐 EN"),
            Triple("ko", "OCR 스캐너", "🌐 KO"),
            Triple("zh", "OCR 扫描仪", "🌐 中文"),
            Triple("ja", "OCR スキャナー", "🌐 日本語"),
            Triple("hi", "OCR स्कैनर", "🌐 हिन्दी"),
            Triple("ru", "OCR Сканер", "🌐 RU"),
            Triple("es", "Escáner OCR", "🌐 ES"),
            Triple("pt", "Scanner OCR", "🌐 PT"),
            Triple("vi", "Máy quét OCR", "🌐 VI"),
            Triple("th", "สแกนเนอร์ OCR", "🌐 ไทย")
        )

        assertEquals(10, LocaleHelper.SUPPORTED_LANGUAGES.size)
        for ((tag, _, _) in expectedByLocale) {
            assertEquals(tag, LocaleHelper.normalizeTag(tag))
            assertEquals(tag, LocaleHelper.normalizeTag("${tag.uppercase()}-XX"))
        }
        assertEquals("en", LocaleHelper.normalizeTag("fr-FR"))
        assertEquals("en", LocaleHelper.normalizeTag(null))

        AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
        try {
            for ((tag, expectedAppName, expectedLangBtn) in expectedByLocale) {
                RuntimeEnvironment.setQualifiers("+$tag")
                val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

                assertEquals("app_name mismatch for locale $tag", expectedAppName, activity.getString(R.string.app_name))

                val btnLanguage = activity.findViewById<Button>(R.id.btnLanguage)
                assertEquals("Language button label mismatch for locale $tag", expectedLangBtn, btnLanguage.text.toString())

                val tvHeaderTitle = activity.findViewById<TextView>(R.id.tvHeaderTitle)
                assertEquals(activity.getString(R.string.header_title), tvHeaderTitle.text.toString())

                // Verify multi-argument formatted strings resolve cleanly in every locale
                assertTrue(activity.getString(R.string.progress_extracting_multi, "English", 1, 3).isNotBlank())
                assertTrue(activity.getString(R.string.progress_extracting_pdf, "English", 2, 5).isNotBlank())
                assertTrue(activity.getString(R.string.meta_ocr_done, "English", 120, "0.42").isNotBlank())
                assertTrue(activity.getString(R.string.meta_translate_done, "English", 95).isNotBlank())
                assertTrue(activity.getString(R.string.meta_history_picked, "English", "Scan", 80).isNotBlank())
                assertTrue(activity.getString(R.string.cross_promo_title).isNotBlank())
                assertTrue(activity.getString(R.string.btn_remove_ads).isNotBlank())
                assertTrue(activity.getString(R.string.ad_free_dialog_title).isNotBlank())
                assertTrue(activity.getString(R.string.ad_free_price_monthly_fallback).isNotBlank())
                assertTrue(activity.getString(R.string.ad_free_price_yearly_fallback).isNotBlank())
                assertTrue(activity.getString(R.string.ad_free_price_monthly_dynamic, "₩5,000").isNotBlank())
                assertTrue(activity.getString(R.string.ad_free_price_yearly_dynamic, "₩30,000").isNotBlank())
                assertTrue(activity.getString(R.string.billing_not_ready).isNotBlank())
                assertTrue(activity.getString(R.string.billing_purchase_pending).isNotBlank())
                assertTrue(activity.getString(R.string.billing_purchase_failed).isNotBlank())
                assertTrue(activity.getString(R.string.btn_manage_subscription).isNotBlank())
                assertTrue(activity.getString(R.string.btn_bug_report).isNotBlank())
                assertTrue(
                    activity.getString(R.string.bug_report_no_email_app, AppFeedbackHelper.SUPPORT_EMAIL)
                        .contains(AppFeedbackHelper.SUPPORT_EMAIL)
                )
            }
        } finally {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())
            RuntimeEnvironment.setQualifiers("+en")
        }
    }

    @Test
    fun windowInsets_applyEdgeToEdgePaddingWithoutCompounding() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

        val rootContainer = activity.findViewById<View>(R.id.rootContainer)
        val topHeader = activity.findViewById<View>(R.id.topHeader)
        val mainScrollView = activity.findViewById<View>(R.id.mainScrollView)
        val adContainer = activity.findViewById<View>(R.id.adContainer)

        val initialHeaderTop = topHeader.paddingTop
        val initialHeaderLeft = topHeader.paddingLeft
        val initialHeaderRight = topHeader.paddingRight
        val initialScrollLeft = mainScrollView.paddingLeft
        val initialScrollRight = mainScrollView.paddingRight
        val initialAdBottom = adContainer.paddingBottom
        val initialAdLeft = adContainer.paddingLeft
        val initialAdRight = adContainer.paddingRight

        val statusBarTop = 84
        val navBarBottom = 126
        val sideCutoutLeft = 24
        val sideCutoutRight = 16

        val insets = WindowInsetsCompat.Builder()
            .setInsets(
                WindowInsetsCompat.Type.systemBars(),
                Insets.of(sideCutoutLeft, statusBarTop, sideCutoutRight, navBarBottom)
            )
            .build()

        // First dispatch
        ViewCompat.dispatchApplyWindowInsets(rootContainer, insets)
        assertEquals(initialHeaderTop + statusBarTop, topHeader.paddingTop)
        assertEquals(initialHeaderLeft + sideCutoutLeft, topHeader.paddingLeft)
        assertEquals(initialHeaderRight + sideCutoutRight, topHeader.paddingRight)
        assertEquals(initialScrollLeft + sideCutoutLeft, mainScrollView.paddingLeft)
        assertEquals(initialScrollRight + sideCutoutRight, mainScrollView.paddingRight)
        assertEquals(initialAdBottom + navBarBottom, adContainer.paddingBottom)
        assertEquals(initialAdLeft + sideCutoutLeft, adContainer.paddingLeft)
        assertEquals(initialAdRight + sideCutoutRight, adContainer.paddingRight)

        // Repeated dispatches must NOT compound padding
        ViewCompat.dispatchApplyWindowInsets(rootContainer, insets)
        ViewCompat.dispatchApplyWindowInsets(rootContainer, insets)
        assertEquals(initialHeaderTop + statusBarTop, topHeader.paddingTop)
        assertEquals(initialHeaderLeft + sideCutoutLeft, topHeader.paddingLeft)
        assertEquals(initialHeaderRight + sideCutoutRight, topHeader.paddingRight)
        assertEquals(initialAdBottom + navBarBottom, adContainer.paddingBottom)

        // Updated insets replace previous insets cleanly (still relative to initial padding)
        val updatedInsets = WindowInsetsCompat.Builder()
            .setInsets(
                WindowInsetsCompat.Type.systemBars(),
                Insets.of(0, 96, 0, 48)
            )
            .build()
        ViewCompat.dispatchApplyWindowInsets(rootContainer, updatedInsets)
        assertEquals(initialHeaderTop + 96, topHeader.paddingTop)
        assertEquals(initialHeaderLeft, topHeader.paddingLeft)
        assertEquals(initialHeaderRight, topHeader.paddingRight)
        assertEquals(initialAdBottom + 48, adContainer.paddingBottom)
    }

    @Test
    fun languageCatalog_addsAndPersistsExtraLanguage() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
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
        val ctx = ApplicationProvider.getApplicationContext<Context>()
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

    @Test
    fun adFreeBillingManager_constantsPersistenceAndBannerHideWork() {
        assertEquals("allpick_ad_free", AdFreeBillingManager.PRODUCT_ID_AD_FREE)
        assertEquals("monthly", AdFreeBillingManager.BASE_PLAN_MONTHLY)
        assertEquals("yearly", AdFreeBillingManager.BASE_PLAN_YEARLY)

        val ctx = ApplicationProvider.getApplicationContext<Context>()
        try {
            AdFreeBillingManager.setAdFree(ctx, false)
            assertFalse(AdFreeBillingManager.isAdFree(ctx))

            val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
            val btnRemoveAds = activity.findViewById<Button>(R.id.btnRemoveAds)
            val adContainer = activity.findViewById<View>(R.id.adContainer)

            assertEquals(View.VISIBLE, adContainer.visibility)
            assertEquals(activity.getString(R.string.btn_remove_ads), btnRemoveAds.text.toString())

            // Activating Ad-Free persists in SharedPreferences and immediately updates UI
            AdFreeBillingManager.setAdFree(ctx, true)
            assertTrue(AdFreeBillingManager.isAdFree(ctx))
            val prefs = ctx.getSharedPreferences("allpick_billing_prefs", Context.MODE_PRIVATE)
            assertTrue(prefs.getBoolean("is_ad_free", false))
            assertEquals(View.GONE, adContainer.visibility)
            assertEquals(activity.getString(R.string.btn_ad_free_active), btnRemoveAds.text.toString())

            // AdManager pre-use gate proceeds immediately without hanging in Robolectric
            var proceededCount = 0
            AdManager.showBeforeAction(activity) {
                proceededCount++
            }
            assertEquals(1, proceededCount)
        } finally {
            AdFreeBillingManager.setAdFree(ctx, false)
        }
    }

    @Test
    fun appFeedbackHelper_enforcesReviewCooldownAndBuildsDiagnosticMailIntent() {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        try {
            AppFeedbackHelper.resetForTest(activity)
            val tvBug = activity.findViewById<TextView>(R.id.tvBugReportLink)
            assertNotNull(tvBug)
            assertEquals(View.VISIBLE, tvBug.visibility)

            val t0 = 1_700_000_000_000L
            assertFalse(AppFeedbackHelper.recordSuccessAndMaybePrompt(activity, t0))
            assertTrue(AppFeedbackHelper.recordSuccessAndMaybePrompt(activity, t0 + 1_000L))
            assertFalse(AppFeedbackHelper.recordSuccessAndMaybePrompt(activity, t0 + 10L * 24L * 60L * 60L * 1000L))
            assertTrue(AppFeedbackHelper.recordSuccessAndMaybePrompt(activity, t0 + AppFeedbackHelper.REVIEW_COOLDOWN_MS + 5_000L))

            val intent = AppFeedbackHelper.buildBugReportIntent(activity)
            assertEquals(android.content.Intent.ACTION_SENDTO, intent.action)
            assertEquals("mailto:", intent.dataString)
            assertEquals(AppFeedbackHelper.SUPPORT_EMAIL, intent.getStringArrayExtra(android.content.Intent.EXTRA_EMAIL)?.first())
            assertTrue(intent.getStringExtra(android.content.Intent.EXTRA_SUBJECT).orEmpty().contains(BuildConfig.VERSION_NAME))
            assertTrue(intent.getStringExtra(android.content.Intent.EXTRA_TEXT).orEmpty().contains(activity.packageName))
        } finally {
            AppFeedbackHelper.resetForTest(activity)
        }
    }

    @Test
    fun billing8_endToEndPurchasePendingErrorsRevokeOfflineAndDialogFlow() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        AdFreeBillingManager.resetForTest(ctx)

        val samplePromoJson = """
            {
              "apps": [
                {"packageId": "org.allpick.pdfconverter", "name": "PDF Converter", "subtitle": "Offline PDF", "badge": "PDF", "accent": "#EA580C", "live": true}
              ]
            }
        """.trimIndent()
        ctx.getSharedPreferences("allpick_cross_promo", Context.MODE_PRIVATE)
            .edit()
            .putString("catalog_json_v1", samplePromoJson)
            .commit()

        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val adContainer = activity.findViewById<View>(R.id.adContainer)
            val crossPromo = activity.findViewById<LinearLayout>(R.id.crossPromoContainer)
            assertEquals(View.VISIBLE, adContainer.visibility)
            assertEquals(View.VISIBLE, crossPromo.visibility)

            // 1. Real Purchase JSON (purchaseState = 4 -> PENDING) must keep isAdFree false
            val pendingJson = """
                {
                  "orderId": "GPA.1111-1111-1111-00001",
                  "packageName": "${ctx.packageName}",
                  "productIds": ["${AdFreeBillingManager.PRODUCT_ID_AD_FREE}"],
                  "purchaseTime": 1700000000000,
                  "purchaseState": 4,
                  "purchaseToken": "tok_ocr_pending",
                  "acknowledged": false
                }
            """.trimIndent()
            val pendingPurchase = Purchase(pendingJson, "sig_pending")
            assertEquals(Purchase.PurchaseState.PENDING, pendingPurchase.purchaseState)

            var pendingMsg: String? = null
            AdFreeBillingManager.handlePurchasesUpdatedForTest(
                ctx,
                BillingClient.BillingResponseCode.OK,
                listOf(pendingPurchase)
            ) { pendingMsg = it }
            assertFalse("PENDING purchase must NOT unlock Ad-Free", AdFreeBillingManager.isAdFree(ctx))
            assertEquals(ctx.getString(R.string.billing_purchase_pending), pendingMsg)
            assertEquals(View.VISIBLE, adContainer.visibility)

            // 2. ITEM_ALREADY_OWNED & ERROR deliver localized messages; USER_CANCELED stays silent
            var alreadyOwnedMsg: String? = null
            AdFreeBillingManager.handlePurchasesUpdatedForTest(
                ctx,
                BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED,
                null
            ) { alreadyOwnedMsg = it }
            assertEquals(ctx.getString(R.string.billing_already_subscribed), alreadyOwnedMsg)

            var errorMsg: String? = null
            AdFreeBillingManager.handlePurchasesUpdatedForTest(
                ctx,
                BillingClient.BillingResponseCode.ERROR,
                null
            ) { errorMsg = it }
            assertEquals(ctx.getString(R.string.billing_purchase_failed), errorMsg)

            var cancelCallbackCalled = false
            AdFreeBillingManager.handlePurchasesUpdatedForTest(
                ctx,
                BillingClient.BillingResponseCode.USER_CANCELED,
                null
            ) { cancelCallbackCalled = true }
            assertFalse("USER_CANCELED must stay silent", cancelCallbackCalled)

            // 3. Offer selection prefers base plan (offerId == null)
            val bestOffer = AdFreeBillingManager.selectOfferForBasePlanForTest(
                listOf(
                    AdFreeBillingManager.OfferCandidate("yearly", "intro_discount", "tok_intro"),
                    AdFreeBillingManager.OfferCandidate("yearly", null, "tok_base_yearly")
                ),
                AdFreeBillingManager.BASE_PLAN_YEARLY
            )
            assertEquals("tok_base_yearly", bestOffer?.offerToken)

            // 4. Open AdFreeDialog while unpaid, test live price updates & auto-dismiss on purchase
            val unpaidDialog = AdFreeDialog.show(activity)
            assertNotNull(unpaidDialog)
            assertTrue(unpaidDialog!!.isShowing)
            val unpaidDecor = unpaidDialog.window!!.decorView
            val cardMonthly = unpaidDecor.findViewWithTag<View>("card_monthly")
            val cardYearly = unpaidDecor.findViewWithTag<View>("card_yearly")
            val priceMonthly = unpaidDecor.findViewWithTag<TextView>("price_monthly")
            val priceYearly = unpaidDecor.findViewWithTag<TextView>("price_yearly")
            val manageBtnUnpaid = unpaidDecor.findViewWithTag<View>("btn_manage_subscription")
            assertTrue(cardMonthly.isEnabled)
            assertTrue(cardYearly.isEnabled)
            assertEquals(View.GONE, manageBtnUnpaid.visibility)

            AdFreeBillingManager.setCachedPricesForTest("$4.99", "$29.99")
            assertEquals(activity.getString(R.string.ad_free_price_monthly_dynamic, "$4.99"), priceMonthly.text.toString())
            assertEquals(activity.getString(R.string.ad_free_price_yearly_dynamic, "$29.99"), priceYearly.text.toString())

            // 5. Real Purchase JSON (purchaseState = 0 -> PURCHASED) unlocks Ad-Free & hides banner + cross-promo
            val purchasedJson = """
                {
                  "orderId": "GPA.1111-1111-1111-00002",
                  "packageName": "${ctx.packageName}",
                  "productIds": ["${AdFreeBillingManager.PRODUCT_ID_AD_FREE}"],
                  "purchaseTime": 1700000001000,
                  "purchaseState": 0,
                  "purchaseToken": "tok_ocr_purchased",
                  "acknowledged": true
                }
            """.trimIndent()
            val purchased = Purchase(purchasedJson, "sig_purchased")
            assertEquals(Purchase.PurchaseState.PURCHASED, purchased.purchaseState)

            var successMsg: String? = null
            AdFreeBillingManager.handlePurchasesUpdatedForTest(
                ctx,
                BillingClient.BillingResponseCode.OK,
                listOf(purchased)
            ) { successMsg = it }
            assertTrue(AdFreeBillingManager.isAdFree(ctx))
            assertEquals(ctx.getString(R.string.billing_purchase_success), successMsg)
            assertEquals(View.GONE, adContainer.visibility)
            assertEquals(View.GONE, crossPromo.visibility)
            assertFalse("Dialog must auto-dismiss after purchase", unpaidDialog.isShowing)

            // Pre-use and post-use interstitial gates run immediately when Ad-Free
            var preRan = false
            var postRan = false
            AdManager.showBeforeAction(activity) { preRan = true }
            AdManager.showAfterAction(activity) { postRan = true }
            assertTrue(preRan)
            assertTrue(postRan)

            // PENDING must not revoke an already active subscription
            AdFreeBillingManager.handlePurchasesUpdatedForTest(
                ctx,
                BillingClient.BillingResponseCode.OK,
                listOf(pendingPurchase)
            )
            assertTrue(AdFreeBillingManager.isAdFree(ctx))

            // 6. Subscribed AdFreeDialog disables cards and displays Manage Subscription button
            val subDialog = AdFreeDialog.show(activity)
            assertNotNull(subDialog)
            val subDecor = subDialog!!.window!!.decorView
            val subMonthly = subDecor.findViewWithTag<View>("card_monthly")
            val subYearly = subDecor.findViewWithTag<View>("card_yearly")
            val subActiveBadge = subDecor.findViewWithTag<View>("active_badge")
            val subManageBtn = subDecor.findViewWithTag<View>("btn_manage_subscription")
            assertFalse(subMonthly.isEnabled)
            assertFalse(subYearly.isEnabled)
            assertEquals(View.VISIBLE, subActiveBadge.visibility)
            assertEquals(View.VISIBLE, subManageBtn.visibility)

            // 7. SERVICE_UNAVAILABLE preserves cached true state (offline safe)
            AdFreeBillingManager.applyQueriedPurchasesForTest(
                ctx,
                BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE,
                emptyList()
            )
            assertTrue(AdFreeBillingManager.isAdFree(ctx))
            assertEquals(View.GONE, adContainer.visibility)

            // 8. OK with empty list revokes true -> false, restores banner, and re-enables cards in open dialog
            AdFreeBillingManager.applyQueriedPurchasesForTest(
                ctx,
                BillingClient.BillingResponseCode.OK,
                emptyList()
            )
            assertFalse(AdFreeBillingManager.isAdFree(ctx))
            assertEquals(View.VISIBLE, adContainer.visibility)
            assertTrue(subMonthly.isEnabled)
            assertEquals(View.GONE, subManageBtn.visibility)
            subDialog.dismiss()
        } finally {
            AdFreeBillingManager.resetForTest(ctx)
            ctx.getSharedPreferences("allpick_cross_promo", Context.MODE_PRIVATE).edit().clear().commit()
            controller.destroy()
        }
    }

    @Test
    fun windowInsets_routeBottomAndImePaddingToScrollViewWhenAdContainerGone() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        AdFreeBillingManager.resetForTest(ctx)
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        try {
            val activity = controller.get()
            val rootContainer = activity.findViewById<View>(R.id.rootContainer)
            val scrollView = activity.findViewById<ScrollView>(R.id.mainScrollView)
            val adContainer = activity.findViewById<View>(R.id.adContainer)

            val baseScrollBottom = scrollView.paddingBottom
            val baseAdBottom = adContainer.paddingBottom

            val navAndImeInsets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(0, 84, 0, 126))
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, 320))
                .build()

            // Unpaid: adContainer VISIBLE -> bottom inset applies to adContainer, scrollView stays at base
            ViewCompat.dispatchApplyWindowInsets(rootContainer, navAndImeInsets)
            assertEquals(baseAdBottom + 320, adContainer.paddingBottom)
            assertEquals(baseScrollBottom, scrollView.paddingBottom)

            // Paid (Ad-Free): adContainer GONE -> bottom inset routes to scrollView, adContainer bottom resets to 0
            AdFreeBillingManager.setAdFree(ctx, true)
            assertEquals(View.GONE, adContainer.visibility)
            ViewCompat.dispatchApplyWindowInsets(rootContainer, navAndImeInsets)
            assertEquals(0, adContainer.paddingBottom)
            assertEquals(baseScrollBottom + 320, scrollView.paddingBottom)

            // Nav bar only (no IME) while Ad-Free
            val navOnlyInsets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.systemBars(), Insets.of(0, 84, 0, 126))
                .build()
            ViewCompat.dispatchApplyWindowInsets(rootContainer, navOnlyInsets)
            assertEquals(baseScrollBottom + 126, scrollView.paddingBottom)
        } finally {
            AdFreeBillingManager.resetForTest(ctx)
            controller.destroy()
        }
    }
}
