package com.musigatto.fosscore.ui.viewer

import java.util.Locale

/**
 * The text of a PDF as its recognition read it, raw, in a development build only: one line per
 * piece of text (its page, its kind, its box in points, what the recognition gave, what the music
 * kept of it), tab separated. Kept beside the companion ([PdfCompanion.OCR_EXTENSION]), it tells a
 * misreading of the tablet's recognition from one of the reader that follows it.
 */
internal class OcrTrace {
    private val lines = mutableListOf<String>()

    @Synchronized
    fun add(page: Int, kind: String, left: Double, top: Double, right: Double, bottom: Double, raw: String?, kept: String?) {
        val box = listOf(left, top, right, bottom).joinToString("\t") { String.format(Locale.ROOT, "%.1f", it) }
        lines += listOf(page.toString(), kind, box, cell(raw), cell(kept)).joinToString("\t")
    }

    @Synchronized
    fun text(): String = (listOf(HEADER) + lines).joinToString("") { it + "\n" }

    // a cell on one line: the tabs and line ends a reading may hold made spaces
    private fun cell(text: String?) = text.orEmpty().replace(Regex("[\t\r\n]+"), " ")

    private companion object {
        const val HEADER = "page\tkind\tleft\ttop\tright\tbottom\tread\tkept"
    }
}
