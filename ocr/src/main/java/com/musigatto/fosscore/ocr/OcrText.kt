package com.musigatto.fosscore.ocr

/** What a line of text is expected to hold: words, or digits only (a measure number). */
enum class TextKind { LINE, DIGITS }

/** What is read, cleaned of the usual misreadings of the text of a score. */
object OcrText {
    // the languages the build ships, as tessdata names them, by their two letters
    private val SHIPPED = mapOf("en" to "eng", "fr" to "fra", "it" to "ita", "de" to "deu")

    /**
     * The languages the text is read in, as Tesseract takes them, for a device in [language] (its
     * two letters): that language and English when the build ships it, else all it ships. Each
     * language read takes its time: the four at once made reading a page's text take 15 to 30 s
     * on the Tab 3.
     */
    fun languagesFor(language: String): String = when (val code = SHIPPED[language.lowercase()]) {
        null -> SHIPPED.values.joinToString("+")
        "eng" -> "eng"
        else -> "$code+eng"
    }

    // the letters a digit is often read as, in a printed score's fonts
    private val AS_DIGIT = mapOf('O' to '0', 'o' to '0', 'D' to '0', 'l' to '1', 'I' to '1', '|' to '1', 'i' to '1', 'S' to '5', 's' to '5', 'B' to '8', 'Z' to '2', 'z' to '2')
    private val SPACES = Regex("""\s+""")
    private val PER_MINUTE = Regex("""=\s*(?:c\.?\s*)?([0-9OoDlI|iSsBZz]{2,3})\b""")

    /** [text] as read for a [kind] of line, or null when nothing is left of it. */
    fun clean(text: String, kind: TextKind): String? = when (kind) {
        TextKind.DIGITS -> text.mapNotNull { c -> if (c.isDigit()) c else AS_DIGIT[c] }.joinToString("")
        TextKind.LINE -> text.trim().replace(SPACES, " ")
    }.takeIf { it.isNotEmpty() }

    /**
     * An ending's numbers read under its bracket ("1. 2.", "1.2.", "3"), written "1, 2." as the
     * score reader takes them; null when [text] holds none, or more than an ending has (words).
     */
    fun endingNumbers(text: String): String? {
        if (text.count { it.isLetter() } > 1) return null
        val numbers = Regex("""\d+""").findAll(text).map { it.value }.toList()
        return numbers.takeIf { it.isNotEmpty() && it.size <= 4 }?.joinToString(", ", postfix = ".")
    }

    /** The beats a minute of a tempo mark read as "= 70" (the note before it is a symbol, read apart). */
    fun perMinute(text: String): Int? =
        PER_MINUTE.find(text)?.groupValues?.get(1)?.let { clean(it, TextKind.DIGITS) }?.toIntOrNull()?.takeIf { it in 20..400 }
}
