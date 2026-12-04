package org.allpick.ocrscanner

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.AdSize
import com.google.android.gms.ads.AdView
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.MobileAds
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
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
    private lateinit var adContainer: FrameLayout

    // State
    private var selectedLang: OcrLanguageOption = OcrLanguageCatalog.DEFAULT_LANGUAGES.first()
    private var rawExtractedText: String = ""
    private var lastSourceUris: List<Uri> = emptyList()
    private var lastWasPdf: Boolean = false
    private var isProcessing: Boolean = false

    // AdMob state
    private var adView: AdView? = null
    private var interstitialAd: InterstitialAd? = null
    private var scanCountSinceInterstitial: Int = 0
    private var lastInterstitialShownAt: Long = 0L

    // 1. Google ML Kit Document Scanner launcher (auto perspective deskew, zero CAMERA permission!)
    private val documentScannerLauncher =
        registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
                val uris = scanResult?.pages?.map { it.imageUri } ?: emptyList()
                if (uris.isNotEmpty()) {
                    lastSourceUris = uris
                    lastWasPdf = false
                    runImageOcr(uris, sourceLabel = "카메라 문서 스캔 (${uris.size}장)")
                }
            }
        }

    // 2. Android Photo Picker launcher (single or batch up to 10 photos, zero storage permission!)
    private val galleryPickerLauncher =
        registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(10)) { uris ->
            if (uris.isNotEmpty()) {
                lastSourceUris = uris
                lastWasPdf = false
                runImageOcr(uris, sourceLabel = "사진 선택 (${uris.size}장)")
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
        setContentView(R.layout.activity_main)

        ocrEngine = OcrEngine(applicationContext)
        selectedLang = OcrLanguageCatalog.getSelectedLanguage(this)

        bindViews()
        renderLanguageBar()
        bindActions()
        initAds()
        AllpickCrossPromo.attach(this, findViewById(R.id.crossPromoContainer))
        handleIncomingShareIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingShareIntent(intent)
    }

    private fun bindViews() {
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
        adContainer = findViewById(R.id.adContainer)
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
                showProgress("${lang.shortLabel} 언어 모델 확인·다운로드 중...")
                ocrEngine.ensureScriptModuleInstalled(lang.script)
                hideProgress()
                Toast.makeText(
                    this@MainActivity,
                    "${lang.shortLabel} 인식 준비 완료!",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        // If the user already scanned a document, offer instant re-extract with the newly chosen language
        if (lastSourceUris.isNotEmpty() && !isProcessing) {
            if (lastWasPdf) {
                runPdfOcr(lastSourceUris.first())
            } else {
                runImageOcr(lastSourceUris, sourceLabel = "언어 변경 재추출 (${lang.shortLabel})")
            }
        }
    }

    private fun showAddLanguageDialog() {
        val extras = OcrLanguageCatalog.EXTRA_LANGUAGES
        val labels = extras.map { it.fullLabel }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("추가 언어 다운로드 · 선택")
            .setItems(labels) { _, which ->
                val chosen = extras[which]
                OcrLanguageCatalog.addExtraLanguage(this, chosen.id)
                selectLanguage(chosen)
            }
            .setNegativeButton("닫기", null)
            .show()
    }

    private fun bindActions() {
        btnAddLanguage.setOnClickListener { showAddLanguageDialog() }

        btnScanCamera.setOnClickListener { startDocumentScanner() }

        btnPickGallery.setOnClickListener {
            galleryPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            )
        }

        btnPickPdf.setOnClickListener {
            pdfPickerLauncher.launch(arrayOf("application/pdf"))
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
                    tvResultMeta.text = "${content.length}자"
                }
            }
        })

        btnCopyText.setOnClickListener {
            val txt = etExtractedText.text?.toString()?.trim().orEmpty()
            if (txt.isEmpty()) {
                Toast.makeText(this, "복사할 텍스트가 없습니다.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            copyToClipboard("OCR 텍스트", txt)
            Toast.makeText(this, "클립보드에 복사되었습니다.", Toast.LENGTH_SHORT).show()
        }

        btnTranslateText.setOnClickListener { showTranslateDialog() }

        btnSaveTxt.setOnClickListener {
            val txt = etExtractedText.text?.toString()?.trim().orEmpty()
            if (txt.isEmpty()) {
                Toast.makeText(this, "저장할 텍스트가 없습니다.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            try {
                val fileName = OcrPdfExporter.saveTxtToDownloads(this, txt)
                Toast.makeText(this, "Downloads/AllpickOCR/$fileName 저장 완료!", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(this, "TXT 저장 실패: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }

        btnSavePdf.setOnClickListener {
            val txt = etExtractedText.text?.toString()?.trim().orEmpty()
            if (txt.isEmpty()) {
                Toast.makeText(this, "저장할 텍스트가 없습니다.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            try {
                val title = "Allpick OCR 추출 문서 (${selectedLang.shortLabel})"
                val fileName = OcrPdfExporter.savePdfToDownloads(this, title, txt)
                Toast.makeText(this, "Downloads/AllpickOCR/$fileName 저장 완료!", Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                Toast.makeText(this, "PDF 저장 실패: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }

        btnShareText.setOnClickListener {
            val txt = etExtractedText.text?.toString()?.trim().orEmpty()
            if (txt.isEmpty()) {
                Toast.makeText(this, "공유할 텍스트가 없습니다.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, txt)
            }
            startActivity(Intent.createChooser(sendIntent, "추출된 텍스트 공유"))
        }

        btnHistory.setOnClickListener { showHistoryDialog() }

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
                    "문서 스캐너를 시작할 수 없습니다. '사진 선택'을 이용해 주세요.",
                    Toast.LENGTH_LONG
                ).show()
            }
    }

    private fun runImageOcr(uris: List<Uri>, sourceLabel: String) {
        if (isProcessing) return
        isProcessing = true
        showProgress("${selectedLang.shortLabel} 초정밀 분석 준비 중...")

        scope.launch {
            try {
                val res = ocrEngine.recognizeImages(
                    uris = uris,
                    script = selectedLang.script,
                    enhanceDocumentContrast = switchEnhance.isChecked
                ) { cur, total ->
                    tvProgressStatus.text = if (total > 1) {
                        "${selectedLang.shortLabel} 정밀 추출 중 ($cur / $total 장)..."
                    } else {
                        "${selectedLang.shortLabel} 정밀 텍스트 추출 중..."
                    }
                }
                applyOcrResult(res, sourceLabel)
            } catch (e: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    "텍스트 추출 오류: ${e.localizedMessage ?: "다시 시도해 주세요."}",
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
        showProgress("PDF 페이지 고해상도 변환 중...")

        scope.launch {
            try {
                val res = ocrEngine.recognizePdf(
                    pdfUri = pdfUri,
                    script = selectedLang.script,
                    enhanceDocumentContrast = switchEnhance.isChecked
                ) { cur, total ->
                    tvProgressStatus.text = "PDF ${selectedLang.shortLabel} 추출 중 ($cur / $total 페이지)..."
                }
                applyOcrResult(res, sourceLabel = "PDF 문서 (${res.pageCount}p)")
            } catch (e: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    "PDF 추출 실패: 암호가 걸린 PDF인지 확인해 주세요.",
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
            tvResultMeta.text = "인식된 글자 없음 · ${sec}초"
            Toast.makeText(this, "인식된 텍스트가 없습니다. 언어나 선명화 옵션을 확인해 주세요.", Toast.LENGTH_LONG).show()
        } else {
            tvResultMeta.text = "${selectedLang.shortLabel} · ${formatted.length}자 · ${sec}초 완료"
            OcrHistoryStore.saveNew(this, selectedLang.shortLabel, sourceLabel, formatted)
            maybeShowPoliteInterstitial()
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
                    copyToClipboard("이메일", email)
                    Toast.makeText(this@MainActivity, "이메일 복사됨: $email", Toast.LENGTH_SHORT).show()
                }
            }
            chipGroupEntities.addView(chip)
        }
        entities.phones.forEach { phone ->
            val chip = Chip(this).apply {
                this.text = "📞 $phone"
                setOnClickListener {
                    copyToClipboard("전화번호", phone)
                    Toast.makeText(this@MainActivity, "전화번호 복사됨: $phone", Toast.LENGTH_SHORT).show()
                }
            }
            chipGroupEntities.addView(chip)
        }
    }

    private fun showTranslateDialog() {
        val currentText = etExtractedText.text?.toString()?.trim().orEmpty()
        if (currentText.isEmpty()) {
            Toast.makeText(this, "먼저 사진이나 문서에서 텍스트를 추출해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }

        val targets = listOf(
            "한국어 (Korean)" to TranslateLanguage.KOREAN,
            "English (영어)" to TranslateLanguage.ENGLISH,
            "日本語 (일본어)" to TranslateLanguage.JAPANESE,
            "中文 (중국어)" to TranslateLanguage.CHINESE,
            "Español (스페인어)" to TranslateLanguage.SPANISH,
            "Français (프랑스어)" to TranslateLanguage.FRENCH,
            "Deutsch (독일어)" to TranslateLanguage.GERMAN,
            "Tiếng Việt (베트남어)" to TranslateLanguage.VIETNAMESE
        )

        AlertDialog.Builder(this)
            .setTitle("오프라인 즉시 번역 (대상 언어 선택)")
            .setItems(targets.map { it.first }.toTypedArray()) { _, idx ->
                val (label, targetCode) = targets[idx]
                runOfflineTranslation(currentText, selectedLang.translateLangCode, targetCode, label)
            }
            .setNegativeButton("취소", null)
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
        showProgress("$targetLabel 오프라인 번역 모델 준비 및 번역 중...")
        scope.launch {
            try {
                val translated = ocrEngine.translateOffline(text, sourceCode, targetCode)
                etExtractedText.setText(translated)
                tvResultMeta.text = "번역 완료 → $targetLabel · ${translated.length}자"
                Toast.makeText(this@MainActivity, "$targetLabel 번역 완료!", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    "번역 실패 (최초 1회 언어팩 다운로드에 인터넷 필요): ${e.localizedMessage}",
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
            Toast.makeText(this, "아직 저장된 추출 기록이 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }

        val fmt = SimpleDateFormat("MM/dd HH:mm", Locale.KOREA)
        val labels = items.map { item ->
            val preview = item.text.replace("\n", " ").take(36)
            "[${item.languageLabel}] ${fmt.format(Date(item.timestampMs))}\n$preview"
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle("최근 추출 보관함 (${items.size}건)")
            .setItems(labels) { _, which ->
                val picked = items[which]
                rawExtractedText = picked.text
                etExtractedText.setText(picked.text)
                tvResultMeta.text = "${picked.languageLabel} · ${picked.sourceLabel} · ${picked.text.length}자"
                updateEntityChips(picked.text)
            }
            .setNeutralButton("전체 삭제") { _, _ ->
                OcrHistoryStore.clearAll(this)
                Toast.makeText(this, "보관함이 비워졌습니다.", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("닫기", null)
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
                runImageOcr(listOf(uri), sourceLabel = "공유된 사진")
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

    private fun initAds() {
        try {
            MobileAds.initialize(this) {}
            val banner = AdView(this).apply {
                adUnitId = BuildConfig.ADMOB_BANNER_ID
                setAdSize(AdSize.BANNER)
            }
            adContainer.removeAllViews()
            adContainer.addView(banner)
            banner.loadAd(AdRequest.Builder().build())
            adView = banner
            preloadInterstitial()
        } catch (_: Throwable) {
            // Safely ignored under Robolectric unit tests
        }
    }

    private fun preloadInterstitial() {
        try {
            InterstitialAd.load(
                this,
                BuildConfig.ADMOB_INTERSTITIAL_ID,
                AdRequest.Builder().build(),
                object : InterstitialAdLoadCallback() {
                    override fun onAdLoaded(ad: InterstitialAd) {
                        interstitialAd = ad
                    }
                    override fun onAdFailedToLoad(error: LoadAdError) {
                        interstitialAd = null
                    }
                }
            )
        } catch (_: Throwable) {
            interstitialAd = null
        }
    }

    private fun maybeShowPoliteInterstitial() {
        scanCountSinceInterstitial++
        val now = System.currentTimeMillis()
        if (scanCountSinceInterstitial >= 3 && now - lastInterstitialShownAt > 90_000L) {
            interstitialAd?.let { ad ->
                scanCountSinceInterstitial = 0
                lastInterstitialShownAt = now
                interstitialAd = null
                ad.show(this)
                preloadInterstitial()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        adView?.resume()
    }

    override fun onPause() {
        adView?.pause()
        super.onPause()
    }

    override fun onDestroy() {
        adView?.destroy()
        ocrEngine.close()
        scope.cancel()
        super.onDestroy()
    }
}
