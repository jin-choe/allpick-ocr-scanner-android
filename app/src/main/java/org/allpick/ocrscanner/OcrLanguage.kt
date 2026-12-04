package org.allpick.ocrscanner

import android.content.Context
import com.google.mlkit.nl.translate.TranslateLanguage
import org.json.JSONArray

enum class OcrScript {
    KOREAN,
    LATIN,
    CHINESE,
    JAPANESE,
    DEVANAGARI
}

data class OcrLanguageOption(
    val id: String,
    val shortLabel: String,
    val fullLabel: String,
    val script: OcrScript,
    val translateLangCode: String,
    val isDefault: Boolean = false,
    val requiresExtraModule: Boolean = false
)

object OcrLanguageCatalog {
    val DEFAULT_LANGUAGES: List<OcrLanguageOption> = listOf(
        OcrLanguageOption(
            id = "ko",
            shortLabel = "한국어",
            fullLabel = "한국어 + 영어 (기본)",
            script = OcrScript.KOREAN,
            translateLangCode = TranslateLanguage.KOREAN,
            isDefault = true
        ),
        OcrLanguageOption(
            id = "en",
            shortLabel = "English",
            fullLabel = "English · 라틴 기본",
            script = OcrScript.LATIN,
            translateLangCode = TranslateLanguage.ENGLISH,
            isDefault = true
        ),
        OcrLanguageOption(
            id = "zh",
            shortLabel = "中文",
            fullLabel = "中文 (간체·번체)",
            script = OcrScript.CHINESE,
            translateLangCode = TranslateLanguage.CHINESE,
            isDefault = true
        ),
        OcrLanguageOption(
            id = "ja",
            shortLabel = "日本語",
            fullLabel = "日本語 (일본어)",
            script = OcrScript.JAPANESE,
            translateLangCode = TranslateLanguage.JAPANESE,
            isDefault = true
        )
    )

    val EXTRA_LANGUAGES: List<OcrLanguageOption> = listOf(
        OcrLanguageOption(
            id = "hi",
            shortLabel = "हिन्दी",
            fullLabel = "हिन्दी (힌디어 · 데바나가리 다운로드)",
            script = OcrScript.DEVANAGARI,
            translateLangCode = TranslateLanguage.HINDI,
            requiresExtraModule = true
        ),
        OcrLanguageOption(
            id = "vi",
            shortLabel = "Tiếng Việt",
            fullLabel = "Tiếng Việt (베트남어)",
            script = OcrScript.LATIN,
            translateLangCode = TranslateLanguage.VIETNAMESE
        ),
        OcrLanguageOption(
            id = "es",
            shortLabel = "Español",
            fullLabel = "Español (스페인어)",
            script = OcrScript.LATIN,
            translateLangCode = TranslateLanguage.SPANISH
        ),
        OcrLanguageOption(
            id = "fr",
            shortLabel = "Français",
            fullLabel = "Français (프랑스어)",
            script = OcrScript.LATIN,
            translateLangCode = TranslateLanguage.FRENCH
        ),
        OcrLanguageOption(
            id = "de",
            shortLabel = "Deutsch",
            fullLabel = "Deutsch (독일어)",
            script = OcrScript.LATIN,
            translateLangCode = TranslateLanguage.GERMAN
        ),
        OcrLanguageOption(
            id = "it",
            shortLabel = "Italiano",
            fullLabel = "Italiano (이탈리아어)",
            script = OcrScript.LATIN,
            translateLangCode = TranslateLanguage.ITALIAN
        ),
        OcrLanguageOption(
            id = "pt",
            shortLabel = "Português",
            fullLabel = "Português (포르투갈어)",
            script = OcrScript.LATIN,
            translateLangCode = TranslateLanguage.PORTUGUESE
        ),
        OcrLanguageOption(
            id = "id",
            shortLabel = "Indonesia",
            fullLabel = "Bahasa Indonesia (인도네시아어)",
            script = OcrScript.LATIN,
            translateLangCode = TranslateLanguage.INDONESIAN
        ),
        OcrLanguageOption(
            id = "tr",
            shortLabel = "Türkçe",
            fullLabel = "Türkçe (튀르키예어)",
            script = OcrScript.LATIN,
            translateLangCode = TranslateLanguage.TURKISH
        )
    )

    val ALL_LANGUAGES: List<OcrLanguageOption> = DEFAULT_LANGUAGES + EXTRA_LANGUAGES

    private const val PREF_NAME = "allpick_ocr_prefs"
    private const val KEY_SELECTED_LANG = "selected_lang_id"
    private const val KEY_ADDED_EXTRA_IDS = "added_extra_ids"

    fun findById(id: String): OcrLanguageOption {
        return ALL_LANGUAGES.firstOrNull { it.id == id } ?: DEFAULT_LANGUAGES.first()
    }

    fun getSelectedLanguage(context: Context): OcrLanguageOption {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val saved = prefs.getString(KEY_SELECTED_LANG, "ko") ?: "ko"
        return findById(saved)
    }

    fun setSelectedLanguage(context: Context, id: String) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SELECTED_LANG, id)
            .apply()
    }

    fun getAddedExtraIds(context: Context): List<String> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ADDED_EXTRA_IDS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { idx -> arr.getString(idx) }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addExtraLanguage(context: Context, id: String) {
        val current = getAddedExtraIds(context).toMutableList()
        if (!current.contains(id)) {
            current.add(id)
            val arr = JSONArray()
            current.forEach { arr.put(it) }
            context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ADDED_EXTRA_IDS, arr.toString())
                .apply()
        }
    }

    fun getVisibleLanguages(context: Context): List<OcrLanguageOption> {
        val addedIds = getAddedExtraIds(context).toSet()
        val extras = EXTRA_LANGUAGES.filter { it.id in addedIds }
        return DEFAULT_LANGUAGES + extras
    }
}
