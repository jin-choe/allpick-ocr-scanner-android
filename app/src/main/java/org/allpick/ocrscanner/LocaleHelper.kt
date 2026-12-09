package org.allpick.ocrscanner

import android.app.Activity
import android.content.Context
import android.os.Build
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import java.util.Locale

data class AppLanguageOption(
    val tag: String,
    val shortLabel: String,
    val nativeLabel: String
)

/**
 * Manages live in-app UI language switching across 10 supported languages
 * (English default, Korean, Simplified Chinese, Japanese, Hindi, Russian,
 * Spanish, Portuguese, Vietnamese, Thai) using AndroidX AppCompat per-app locales.
 */
object LocaleHelper {

    val SUPPORTED_LANGUAGES: List<AppLanguageOption> = listOf(
        AppLanguageOption(tag = "en", shortLabel = "EN", nativeLabel = "English"),
        AppLanguageOption(tag = "ko", shortLabel = "KO", nativeLabel = "한국어"),
        AppLanguageOption(tag = "zh", shortLabel = "中文", nativeLabel = "中文 (简体)"),
        AppLanguageOption(tag = "ja", shortLabel = "日本語", nativeLabel = "日本語"),
        AppLanguageOption(tag = "hi", shortLabel = "हिन्दी", nativeLabel = "हिन्दी"),
        AppLanguageOption(tag = "ru", shortLabel = "RU", nativeLabel = "Русский"),
        AppLanguageOption(tag = "es", shortLabel = "ES", nativeLabel = "Español"),
        AppLanguageOption(tag = "pt", shortLabel = "PT", nativeLabel = "Português"),
        AppLanguageOption(tag = "vi", shortLabel = "VI", nativeLabel = "Tiếng Việt"),
        AppLanguageOption(tag = "th", shortLabel = "ไทย", nativeLabel = "ไทย")
    )

    fun normalizeTag(rawTag: String?): String {
        if (rawTag.isNullOrBlank()) return "en"
        val lower = rawTag.trim().lowercase(Locale.US)
        return when {
            lower.startsWith("ko") -> "ko"
            lower.startsWith("zh") -> "zh"
            lower.startsWith("ja") -> "ja"
            lower.startsWith("hi") -> "hi"
            lower.startsWith("ru") -> "ru"
            lower.startsWith("es") -> "es"
            lower.startsWith("pt") -> "pt"
            lower.startsWith("vi") -> "vi"
            lower.startsWith("th") -> "th"
            else -> "en"
        }
    }

    fun getCurrentLanguageTag(context: Context): String {
        val appLocales = AppCompatDelegate.getApplicationLocales()
        if (!appLocales.isEmpty) {
            val first = appLocales[0]
            if (first != null) {
                return normalizeTag(first.toLanguageTag())
            }
        }
        val configLocale: Locale? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val locales = context.resources.configuration.locales
            if (!locales.isEmpty) locales[0] else null
        } else {
            @Suppress("DEPRECATION")
            context.resources.configuration.locale
        }
        return normalizeTag(configLocale?.language ?: Locale.getDefault().language)
    }

    fun getCurrentOption(context: Context): AppLanguageOption {
        val tag = getCurrentLanguageTag(context)
        return SUPPORTED_LANGUAGES.firstOrNull { it.tag == tag } ?: SUPPORTED_LANGUAGES.first()
    }

    fun getButtonLabel(context: Context): String {
        return "🌐 ${getCurrentOption(context).shortLabel}"
    }

    fun setLanguage(tag: String) {
        val normalized = normalizeTag(tag)
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(normalized))
    }

    fun showLanguagePicker(activity: Activity) {
        val currentTag = getCurrentLanguageTag(activity)
        val currentIndex = SUPPORTED_LANGUAGES.indexOfFirst { it.tag == currentTag }.coerceAtLeast(0)
        val labels = SUPPORTED_LANGUAGES.map { it.nativeLabel }.toTypedArray()

        AlertDialog.Builder(activity)
            .setTitle(R.string.dialog_app_language_title)
            .setSingleChoiceItems(labels, currentIndex) { dialog, which ->
                val chosen = SUPPORTED_LANGUAGES[which]
                dialog.dismiss()
                if (chosen.tag != currentTag) {
                    setLanguage(chosen.tag)
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }
}
