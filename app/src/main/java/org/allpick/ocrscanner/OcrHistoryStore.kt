package org.allpick.ocrscanner

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class OcrHistoryItem(
    val id: Long,
    val timestampMs: Long,
    val languageLabel: String,
    val sourceLabel: String,
    val text: String
)

object OcrHistoryStore {
    private const val PREF_NAME = "allpick_ocr_history"
    private const val KEY_ITEMS = "items_json"
    private const val MAX_ITEMS = 30

    fun load(context: Context): List<OcrHistoryItem> {
        val raw = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getString(KEY_ITEMS, "[]") ?: "[]"
        return try {
            val arr = JSONArray(raw)
            val list = mutableListOf<OcrHistoryItem>()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                list.add(
                    OcrHistoryItem(
                        id = obj.optLong("id", i.toLong()),
                        timestampMs = obj.optLong("timestampMs", 0L),
                        languageLabel = obj.optString(
                            "languageLabel",
                            context.getString(R.string.history_default_language)
                        ),
                        sourceLabel = obj.optString(
                            "sourceLabel",
                            context.getString(R.string.history_default_source)
                        ),
                        text = obj.optString("text", "")
                    )
                )
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveNew(
        context: Context,
        languageLabel: String,
        sourceLabel: String,
        text: String
    ): OcrHistoryItem {
        val now = System.currentTimeMillis()
        val item = OcrHistoryItem(
            id = now,
            timestampMs = now,
            languageLabel = languageLabel,
            sourceLabel = sourceLabel,
            text = text
        )
        val current = load(context).toMutableList()
        current.add(0, item)
        val trimmed = current.take(MAX_ITEMS)
        persist(context, trimmed)
        return item
    }

    fun delete(context: Context, id: Long) {
        val filtered = load(context).filterNot { it.id == id }
        persist(context, filtered)
    }

    fun clearAll(context: Context) {
        persist(context, emptyList())
    }

    private fun persist(context: Context, items: List<OcrHistoryItem>) {
        val arr = JSONArray()
        for (it in items) {
            arr.put(
                JSONObject().apply {
                    put("id", it.id)
                    put("timestampMs", it.timestampMs)
                    put("languageLabel", it.languageLabel)
                    put("sourceLabel", it.sourceLabel)
                    put("text", it.text)
                }
            )
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ITEMS, arr.toString())
            .apply()
    }
}
