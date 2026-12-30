package org.allpick.ocrscanner

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.MobileAds
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var ocrEngine: OcrEngine

    // UI references
    private lateinit var topHeader: LinearLayout
    private lateinit var mainScrollView: ScrollView
    private lateinit var btnLanguage: Button
    private lateinit var btnRemoveAds: MaterialButton
    private lateinit var chipGroupLanguages: ChipGroup
    private lateinit var btnAddLanguage: Button
    private lateinit var btnScanCamera: Button
    private lateinit var btnPickGallery: Button
    private lateinit var btnPickPdf: Button
    private lateinit var switchEnhance: SwitchMaterial
    private lateinit var switchMergeLines: SwitchMaterial
    private lateinit var progressContainer: LinearLayout
    private lateinit var progressBar: ProgressBar
    private lateinit var tvProgressStatus: TextView
    private lateinit var tvResultMeta: TextView
    private lateinit var etExtractedText: EditText
    private lateinit var entitySection: LinearLayout
    private lateinit var chipGroupEntities: ChipGroup
    private lateinit var btnCopyText: Button
    private lateinit var btnTranslateText: Button
    private lateinit var btnSaveTxt: Button
    private lateinit var btnSavePdf: Button
    private lateinit var btnShareText: Button
    private lateinit var btnHistory: Button
    private lateinit var tvPrivacyLink: TextView
    private lateinit var crossPromoContainer: LinearLayout
    private lateinit var adContainer: FrameLayout

    // State
    private var selectedLang: OcrLanguageOption = OcrLanguageCatalog.DEFAULT_LANGUAGES.first()
    private var rawExtractedText: String = ""
    private var lastSourceUris: List<Uri> = emptyList()
    private var lastWasPdf: Boolean = false
    private var isProcessing: Boolean = false
    private var isWaitingForActionAd: Boolean = false

    // AdMob & Billing state
    private var adView: AdView? = null
    private var adsInitialized: Boolean = false
    private val billingStateListener: (Boolean) -> Unit = { isAdFree ->
        if (!isFinishing && !isDestroyed) {
            applyAdFreeState(isAdFree)
        }
    }

    // 1. Google ML Kit Document Scanner launcher (auto perspective deskew, zero CAMERA permission!)
    private val documentScannerLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
                val uris = scanResult?.pages?.map { it.imageUri } ?: emptyList()
                if (uris.isNotEmpty()) {
                    lastSourceUris = uris
                    lastWasPdf = false
                    runImageOcr(
                        uris,
                        sourceLabel = getString(R.string.source_camera_scan, uris.size)
                    )
                }
            }
        }

    // 2. Android Photo Picker launcher (single or batch up to 10 photos, zero storage permission!)
    private val galleryPickerLauncher =
        registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
            if (uris.isNotEmpty()) {
                lastSourceUris = uris
                lastWasPdf = false
                runImageOcr(
                    uris,
                    sourceLabel = getString(R.string.source_gallery_pick, uris.size)
                )
            }
        }

    // 3. SAF PDF Document Picker launcher
    private val pdfPickerLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                lastSourceUris = listOf(uri)
                lastWasPdf = true
                runPdfOcr(uri)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SystemBarsHelper.enableEdgeToEdge(
            window = window,
            isLightStatusBar = false,
            isLightNavigationBar = true
        )
        setContentView(R.layout.activity_main)

        ocrEngine = OcrEngine(this)
        selectedLang = OcrLanguageCatalog.getSelectedLanguage(this)

        bindViews()
        applySystemBarInsets()
        updateLanguageButton()
        renderLanguageBar()
        bindActions()
        AdFreeBillingManager.init(this)
        AdFreeBillingManager.addListener(billingStateListener)
        applyAdFreeState(AdFreeBillingManager.isAdFree(this))
        handleIncomingShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun bindViews() {
        topHeader = findViewById(R.id.topHeader)
        mainScrollView = findViewById(R.id.mainScrollView)
        btnLanguage = findViewById(R.id.btnLanguage)
        btnRemoveAds = findViewById(R.id.btnRemoveAds)
        chipGroupLanguages = findViewById(R.id.chipGroupLanguages)
        btnAddLanguage = findViewById(R.id.btnAddLanguage)
        btnScanCamera = findViewById(R.id.btnScanCamera)
        btnPickGallery = findViewById(R.id.btnPickGallery)
        btnPickPdf = findViewById(R.id.btnPickPdf)
        switchEnhance = findViewById(R.id.switchEnhance)
        switchMergeLines = findViewById(R.id.switchMergeLines)
        progressContainer = findViewById(R.id.progressContainer)
        progressBar = findViewById(R.id.progressBar)
        tvProgressStatus = findViewById(R.id.tvProgressStatus)
        tvResultMeta = findViewById(R.id.tvResultMeta)
        etExtractedText = findViewById(R.id.etExtractedText)
        entitySection = findViewById(R.id.entitySection)
        chipGroupEntities = findViewById(R.id.chipGroupEntities)
        btnCopyText = findViewById(R.id.btnCopyText)
        btnTranslateText = findViewById(R.id.btnTranslateText)
        btnSaveTxt = findViewById(R.id.btnSaveTxt)
        btnSavePdf = findViewById(R.id.btnSavePdf)
        btnShareText = findViewById(R.id.btnShareText)
        btnHistory = findViewById(R.id.btnHistory)
        tvPrivacyLink = findViewById(R.id.tvPrivacyLink)
        crossPromoContainer = findViewById(R.id.crossPromoContainer)
        adContainer = findViewById(R.id.adContainer)
    }

    private fun applySystemBarInsets() {
        SystemBarsHelper.applyLayoutInsets(
            rootView = findViewById(R.id.rootContainer),
            topView = topHeader,
            scrollView = mainScrollView,
            bottomBar = adContainer
        )
    }

    private fun updateLanguageButton() {
        btnLanguage.text = LocaleHelper.getButtonLabel(this)
    }

    private fun renderLanguageBar() {
        chipGroupLanguages.removeAllViews()
        val langs = OcrLanguageCatalog.getVisibleLanguages(this)

        for (lang in langs) {
            val isSelected = lang.id == selectedLang.id
            val chip = Chip(this).apply {
                text = lang.shortLabel
                isCheckable = true
                isChecked = isSelected
                isCheckedIconVisible = false
                setEnsureMinTouchTargetSize(false)
                setChipBackgroundColorResource(
                    if (isSelected) R.color.chip_selected_bg else R.color.chip_unselected_bg
                )
                setTextColor(
                    ContextCompat.getColor(
                        this@MainActivity,
                        if (isSelected) R.color.white else R.color.text_primary
                    )
                )
                setChipStrokeWidthResource(R.dimen.chip_stroke)
                setChipStrokeColorResource(
                    if (isSelected) R.color.brand_primary else R.color.border_subtle
                )
                setOnClickListener {
                    selectLanguage(lang)
                }
            }
            chipGroupLanguages.addView(chip)
        }
    }

    private fun selectLanguage(lang: OcrLanguageOption) {
        selectedLang = lang
        OcrLanguageCatalog.setSelectedLanguage(this, lang.id)
        renderLanguageBar()

        if (lang.requiresExtraModule) {
            scope.launch {
                showProgress(getString(R.string.progress_downloading_lang_model, lang.shortLabel))
                ocrEngine.ensureScriptModuleInstalled(lang.script)
                hideProgress()
                Toast.makeText(
                    this@MainActivity,
                    getString(R.string.toast_lang_ready, lang.shortLabel),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        // If the user already scanned a document, offer instant re-extract with the newly chosen language
        if (lastSourceUris.isNotEmpty() && !isProcessing) {
            if (lastWasPdf) {
                runPdfOcr(lastSourceUris.first())
            } else {
                runImageOcr(
                    lastSourceUris,
                    sourceLabel = getString(R.string.source_reextract_lang, lang.shortLabel)
                )
            }
        }
    }

    private fun showAddLanguageDialog() {
        val extras = OcrLanguageCatalog.EXTRA_LANGUAGES
        val labels = extras.map { it.getLocalizedFullLabel(this) }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_add_language_title)
            .setItems(labels) { _, which ->
                val chosen = extras[which]
                OcrLanguageCatalog.addExtraLanguage(this, chosen.id)
                selectLanguage(chosen)
            }
            .setNegativeButton(R.string.action_close, null)
            .show()
    }

    private fun bindActions() {
        btnLanguage.setOnClickListener { LocaleHelper.showLanguagePicker(this) }

        btnRemoveAds.setOnClickListener { AdFreeDialog.show(this) }

        btnAddLanguage.setOnClickListener { showAddLanguageDialog() }

        btnScanCamera.setOnClickListener {
            runWithPreUseAd {
                startDocumentScanner()
            }
        }

        btnPickGallery.setOnClickListener {
            runWithPreUseAd {
                galleryPickerLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                )
            }
        }

        btnPickPdf.setOnClickListener {
            runWithPreUseAd {
                pdfPickerLauncher.launch(arrayOf("application/pdf"))
            }
        }

        switchMergeLines.setOnCheckedChangeListener { _, isChecked ->
            if (rawExtractedText.isNotEmpty()) {
                val formatted = OcrTextProcessor.formatText(rawExtractedText, isChecked)
                etExtractedText.setText(formatted)
                updateEntityChips(formatted)
            }
        }

        etExtractedText.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val content = s?.toString().orEmpty()
                if (rawExtractedText.isEmpty() && content.isNotEmpty()) {
                    tvResultMeta.text = getString(R.string.meta_char_count, content.length)
                }
            }
        })

        btnCopyText.setOnClickListener {
            val txt = etExtractedText.text?.toString()?.trim().orEmpty()
            if (txt.isEmpty()) {
                Toast.makeText(this, R.string.toast_no_text_to_copy, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            copyToClipboard(getString(R.string.clipboard_label_ocr), txt)
            Toast.makeText(this, R.string.toast_copied, Toast.LENGTH_SHORT).show()
        }

        btnTranslateText.setOnClickListener { showTranslateDialog() }

        btnSaveTxt.setOnClickListener {
            val txt = etExtractedText.text?.toString()?.trim().orEmpty()
            if (txt.isEmpty()) {
                Toast.makeText(this, R.string.toast_no_text_to_save, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            try {
                val fileName = OcrPdfExporter.saveTxtToDownloads(this, txt)
                Toast.makeText(
                    this,
                    getString(R.string.toast_saved_to_downloads, fileName),
                    Toast.LENGTH_LONG
                ).show()
                AdManager.showAfterAction(this)
            } catch (e: Exception) {
                Toast.makeText(
                    this,
                    getString(R.string.toast_save_txt_failed, e.message ?: ""),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        btnSavePdf.setOnClickListener {
            val txt = etExtractedText.text?.toString()?.trim().orEmpty()
            if (txt.isEmpty()) {
                Toast.makeText(this, R.string.toast_no_text_to_save, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            try {
                val title = getString(R.string.pdf_export_title, selectedLang.shortLabel)
                val fileName = OcrPdfExporter.savePdfToDownloads(this, title, txt)
                Toast.makeText(
                    this,
                    getString(R.string.toast_saved_to_downloads, fileName),
                    Toast.LENGTH_LONG
                ).show()
                AdManager.showAfterAction(this)
            } catch (e: Exception) {
                Toast.makeText(
                    this,
                    getString(R.string.toast_save_pdf_failed, e.message ?: ""),
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        btnShareText.setOnClickListener {
            val txt = etExtractedText.text?.toString()?.trim().orEmpty()
            if (txt.isEmpty()) {
                Toast.makeText(this, R.string.toast_no_text_to_share, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, txt)
            }
            startActivity(Intent.createChooser(sendIntent, getString(R.string.chooser_share_text)))
        }

        btnHistory.setOnClickListener { showHistoryDialog() }

        findViewById<TextView>(R.id.tvBugReportLink).setOnClickListener {
            AppFeedbackHelper.openBugReportEmail(this)
        }

        tvPrivacyLink.setOnClickListener {
            val url = "https://allpick.org/allpick-ocr-scanner-privacy-policy/"
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        }
    }

    private fun startDocumentScanner() {
        val options = GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(10)
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()

        val scanner = GmsDocumentScanning.getClient(options)
        scanner.getStartScanIntent(this)
            .addOnSuccessListener { intentSender ->
                documentScannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
            }
            .addOnFailureListener {
                Toast.makeText(
                    this,
                    R.string.toast_scanner_unavailable,
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    private fun runImageOcr(uris: List<Uri>, sourceLabel: String) {
        if (isProcessing) return
        isProcessing = true
        showProgress(getString(R.string.progress_preparing_ocr, selectedLang.shortLabel))

        scope.launch {
            try {
                val res = ocrEngine.recognizeImages(
                    uris = uris,
                    script = selectedLang.script,
                    enhanceDocumentContrast = switchEnhance.isChecked
                ) { cur, total ->
                    tvProgressStatus.text = if (total > 1) {
                        getString(R.string.progress_extracting_multi, selectedLang.shortLabel, cur, total)
                    } else {
                        getString(R.string.progress_extracting_single, selectedLang.shortLabel)
                    }
                }
                applyOcrResult(res, sourceLabel)
            } catch (e: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    getString(
                        R.string.toast_ocr_error,
                        e.localizedMessage ?: getString(R.string.error_try_again)
                    ),
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                isProcessing = false
                hideProgress()
            }
        }
    }

    private fun runPdfOcr(pdfUri: Uri) {
        if (isProcessing) return
        isProcessing = true
        showProgress(getString(R.string.progress_converting_pdf))

        scope.launch {
            try {
                val res = ocrEngine.recognizePdf(
                    pdfUri = pdfUri,
                    script = selectedLang.script,
                    enhanceDocumentContrast = switchEnhance.isChecked
                ) { cur, total ->
                    tvProgressStatus.text = getString(
                        R.string.progress_extracting_pdf,
                        selectedLang.shortLabel,
                        cur,
                        total
                    )
                }
                applyOcrResult(res, sourceLabel = getString(R.string.source_pdf_doc, res.pageCount))
            } catch (e: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    R.string.toast_pdf_error,
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                isProcessing = false
                hideProgress()
            }
        }
    }

    private fun applyOcrResult(res: OcrBatchResult, sourceLabel: String) {
        rawExtractedText = res.text
        val formatted = OcrTextProcessor.formatText(rawExtractedText, switchMergeLines.isChecked)
        etExtractedText.setText(formatted)

        val sec = String.format(Locale.US, "%.2f", res.elapsedMs / 1000.0)
        if (formatted.isEmpty()) {
            tvResultMeta.text = getString(R.string.meta_no_text_found, sec)
            Toast.makeText(this, R.string.toast_no_text_detected, Toast.LENGTH_LONG).show()
        } else {
            tvResultMeta.text = getString(
                R.string.meta_ocr_done,
                selectedLang.shortLabel,
                formatted.length,
                sec
            )
            OcrHistoryStore.saveNew(this, selectedLang.shortLabel, sourceLabel, formatted)
            AdManager.showAfterAction(this) {
                AppFeedbackHelper.recordSuccessAndMaybePrompt(this)
            }
        }
        updateEntityChips(formatted)
    }

    private fun updateEntityChips(text: String) {
        chipGroupEntities.removeAllViews()
        val entities = OcrTextProcessor.extractEntities(text)
        if (entities.isEmpty) {
            entitySection.visibility = View.GONE
            return
        }
        entitySection.visibility = View.VISIBLE

        entities.urls.forEach { url ->
            val chip = Chip(this).apply {
                this.text = "🔗 $url"
                setOnClickListener {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
            }
            chipGroupEntities.addView(chip)
        }
        entities.emails.forEach { email ->
            val chip = Chip(this).apply {
                this.text = "✉️ $email"
                setOnClickListener {
                    copyToClipboard(getString(R.string.clipboard_label_email), email)
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.toast_email_copied, email),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            chipGroupEntities.addView(chip)
        }
        entities.phones.forEach { phone ->
            val chip = Chip(this).apply {
                this.text = "📞 $phone"
                setOnClickListener {
                    copyToClipboard(getString(R.string.clipboard_label_phone), phone)
                    Toast.makeText(
                        this@MainActivity,
                        getString(R.string.toast_phone_copied, phone),
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            chipGroupEntities.addView(chip)
        }
    }

    private fun showTranslateDialog() {
        val currentText = etExtractedText.text?.toString()?.trim().orEmpty()
        if (currentText.isEmpty()) {
            Toast.makeText(this, R.string.toast_extract_first, Toast.LENGTH_SHORT).show()
            return
        }

        val targets = listOf(
            getString(R.string.translate_target_en) to TranslateLanguage.ENGLISH,
            getString(R.string.translate_target_ko) to TranslateLanguage.KOREAN,
            getString(R.string.translate_target_zh) to TranslateLanguage.CHINESE,
            getString(R.string.translate_target_ja) to TranslateLanguage.JAPANESE,
            getString(R.string.translate_target_hi) to TranslateLanguage.HINDI,
            getString(R.string.translate_target_es) to TranslateLanguage.SPANISH,
            getString(R.string.translate_target_fr) to TranslateLanguage.FRENCH,
            getString(R.string.translate_target_de) to TranslateLanguage.GERMAN,
            getString(R.string.translate_target_vi) to TranslateLanguage.VIETNAMESE
        )

        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_translate_title)
            .setItems(targets.map { it.first }.toTypedArray()) { _, idx ->
                val (label, targetCode) = targets[idx]
                runOfflineTranslation(currentText, selectedLang.translateLangCode, targetCode, label)
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun runOfflineTranslation(
        text: String,
        sourceCode: String,
        targetCode: String,
        targetLabel: String
    ) {
        if (isProcessing) return
        isProcessing = true
        showProgress(getString(R.string.progress_translating, targetLabel))
        scope.launch {
            try {
                val translated = ocrEngine.translateOffline(text, sourceCode, targetCode)
                etExtractedText.setText(translated)
                tvResultMeta.text = getString(
                    R.string.meta_translate_done,
                    targetLabel,
                    translated.length
                )
                Toast.makeText(
                    this@MainActivity,
                    getString(R.string.toast_translate_done, targetLabel),
                    Toast.LENGTH_SHORT
                ).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    getString(
                        R.string.toast_translate_failed,
                        e.localizedMessage ?: getString(R.string.error_try_again)
                    ),
                    Toast.LENGTH_LONG
                ).show()
            } finally {
                isProcessing = false
                hideProgress()
            }
        }
    }

    private fun showHistoryDialog() {
        val items = OcrHistoryStore.load(this)
        if (items.isEmpty()) {
            Toast.makeText(this, R.string.toast_history_empty, Toast.LENGTH_SHORT).show()
            return
        }

        val fmt = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault())
        val labels = items.map { item ->
            val preview = item.text.replace("\n", " ").take(36)
            "[${item.languageLabel}] ${fmt.format(Date(item.timestampMs))}\n$preview"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(getString(R.string.dialog_history_title, items.size))
            .setItems(labels) { _, which ->
                val picked = items[which]
                rawExtractedText = picked.text
                etExtractedText.setText(picked.text)
                tvResultMeta.text = getString(
                    R.string.meta_history_picked,
                    picked.languageLabel,
                    picked.sourceLabel,
                    picked.text.length
                )
                updateEntityChips(picked.text)
            }
            .setNeutralButton(R.string.action_clear_all) { _, _ ->
                OcrHistoryStore.clearAll(this)
                Toast.makeText(this, R.string.toast_history_cleared, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(R.string.action_close, null)
            .show()
    }

    private fun handleIncomingShareIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_SEND && intent.type?.startsWith("image/") == true) {
            val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_STREAM)
            }
            if (uri != null) {
                lastSourceUris = listOf(uri)
                lastWasPdf = false
                runImageOcr(
                    listOf(uri),
                    sourceLabel = getString(R.string.source_shared_image)
                )
            }
        }
    }

    private fun copyToClipboard(label: String, text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun showProgress(msg: String) {
        tvProgressStatus.text = msg
        progressContainer.visibility = View.VISIBLE
    }

    private fun hideProgress() {
        progressContainer.visibility = View.GONE
    }

    private fun runWithPreUseAd(action: () -> Unit) {
        if (isProcessing || isWaitingForActionAd) return
        isWaitingForActionAd = true
        setPrimaryActionButtonsEnabled(false)
        AdManager.showBeforeAction(this) {
            isWaitingForActionAd = false
            setPrimaryActionButtonsEnabled(true)
            if (!isFinishing && !isDestroyed) {
                action()
            }
        }
    }

    private fun setPrimaryActionButtonsEnabled(enabled: Boolean) {
        btnScanCamera.isEnabled = enabled
        btnPickGallery.isEnabled = enabled
        btnPickPdf.isEnabled = enabled
    }

    private fun applyAdFreeState(adFree: Boolean) {
        if (adFree) {
            btnRemoveAds.text = getString(R.string.btn_ad_free_active)
            btnRemoveAds.setTextColor(Color.parseColor("#A7F3D0"))
            btnRemoveAds.strokeColor = ColorStateList.valueOf(Color.parseColor("#34D399"))
            btnRemoveAds.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#065F46"))

            AdManager.clearCachedAds()
            adView?.destroy()
            adView = null
            adContainer.removeAllViews()
            adContainer.visibility = View.GONE
            crossPromoContainer.removeAllViews()
            crossPromoContainer.visibility = View.GONE
        } else {
            btnRemoveAds.text = getString(R.string.btn_remove_ads)
            btnRemoveAds.setTextColor(Color.parseColor("#FEF08A"))
            btnRemoveAds.strokeColor = ColorStateList.valueOf(Color.parseColor("#FACC15"))
            btnRemoveAds.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#1E40AF"))

            adContainer.visibility = View.VISIBLE
            initAds()
            if (crossPromoContainer.childCount == 0) {
                AllpickCrossPromo.attach(this, crossPromoContainer)
            }
        }
        ViewCompat.requestApplyInsets(window.decorView)
    }

    private fun initAds() {
        if (AdFreeBillingManager.isAdFree(this)) return
        if ((Build.FINGERPRINT ?: "").contains("robolectric", ignoreCase = true)) return
        try {
            if (!adsInitialized) {
                MobileAds.initialize(this) {}
                adsInitialized = true
            }
            if (adView == null) {
                val banner = AdView(this).apply {
                    adUnitId = BuildConfig.ADMOB_BANNER_ID
                    setAdSize(AdSize.BANNER)
                }
                adContainer.removeAllViews()
                adContainer.addView(banner)
                banner.loadAd(AdRequest.Builder().build())
                adView = banner
            }
            AdManager.preloadInterstitial(this)
        } catch (_: Throwable) {
            // Safely ignored under Robolectric unit tests
        }
    }

    override fun onResume() {
        super.onResume()
        updateLanguageButton()
        AdFreeBillingManager.refreshPurchases(this)
        val isAdFree = AdFreeBillingManager.isAdFree(this)
        applyAdFreeState(isAdFree)
        if (!isAdFree) {
            adView?.resume()
        }
    }

    override fun onPause() {
        adView?.pause()
        super.onPause()
    }

    override fun onDestroy() {
        AdFreeBillingManager.removeListener(billingStateListener)
        adView?.destroy()
        adView = null
        ocrEngine.close()
        scope.cancel()
        super.onDestroy()
    }
}
