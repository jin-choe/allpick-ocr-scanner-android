package org.allpick.ocrscanner

import com.google.mlkit.vision.text.Text

data class DetectedOcrEntities(
    val urls: List<String>,
    val emails: List<String>,
    val phones: List<String>
) {
    val isEmpty: Boolean get() = urls.isEmpty() && emails.isEmpty() && phones.isEmpty()
}

object OcrTextProcessor {

    private val URL_REGEX = Regex("""https?://[^\s"'<>)\]]+""", RegexOption.IGNORE_CASE)
    private val EMAIL_REGEX = Regex("""[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}""")
    private val PHONE_REGEX =
        Regex("""(?:\+?82[-\s]?|0)(?:10|11|16|17|18|19|2|3[1-3]|4[1-4]|5[1-5]|6[1-4]|70)[-\s.]?\d{3,4}[-\s.]?\d{4}""")
    private val LIST_ITEM_PREFIX = Regex("""^([-•*▪▸●▶]|\d+[.)]|[가-힣][.)]|[①-⑮])""")

    /**
     * Extracts ML Kit TextBlocks in clean top-to-bottom, left-to-right reading order.
     */
    fun extractOrderedText(visionText: Text): String {
        if (visionText.textBlocks.isEmpty()) {
            return visionText.text.trim()
        }

        // Group blocks roughly by vertical bands (within 24px treated as same row)
        val sortedBlocks = visionText.textBlocks.sortedWith(
            compareBy<Text.TextBlock> { (it.boundingBox?.top ?: 0) / 24 }
                .thenBy { it.boundingBox?.left ?: 0 }
        )

        val paragraphs = sortedBlocks.mapNotNull { block ->
            val sortedLines = block.lines.sortedWith(
                compareBy<Text.Line> { it.boundingBox?.top ?: 0 }
                    .thenBy { it.boundingBox?.left ?: 0 }
            )
            val blockText = sortedLines.joinToString("\n") { it.text.trim() }.trim()
            blockText.takeIf { it.isNotEmpty() }
        }

        return paragraphs.joinToString("\n\n").trim()
    }

    /**
     * Formats extracted text: cleans trailing spaces, collapses excessive blank lines,
     * and optionally merges broken line wraps into smooth paragraphs.
     */
    fun formatText(raw: String, mergeLineBreaks: Boolean): String {
        val normalized = raw
            .replace("\r\n", "\n")
            .replace(Regex("""[ \t]+\n"""), "\n")
            .trim()

        if (!mergeLineBreaks) {
            return normalized.replace(Regex("""\n{3,}"""), "\n\n")
        }

        val paragraphs = normalized.split(Regex("""\n{2,}"""))
        val merged = paragraphs.mapNotNull { para ->
            val lines = para.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            if (lines.isEmpty()) return@mapNotNull null

            val out = mutableListOf<String>()
            for (line in lines) {
                if (out.isEmpty() || LIST_ITEM_PREFIX.containsMatchIn(line)) {
                    out.add(line)
                } else {
                    out[out.lastIndex] = "${out.last()} $line"
                }
            }
            out.joinToString("\n")
        }

        return merged.joinToString("\n\n").trim()
    }

    fun extractEntities(text: String): DetectedOcrEntities {
        val urls = URL_REGEX.findAll(text).map { it.value.trimEnd('.', ',', ';') }.distinct().take(6).toList()
        val emails = EMAIL_REGEX.findAll(text).map { it.value }.distinct().take(6).toList()
        val phones = PHONE_REGEX.findAll(text).map { it.value }.distinct().take(6).toList()
        return DetectedOcrEntities(urls = urls, emails = emails, phones = phones)
    }
}
