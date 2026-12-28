package com.musigatto.fosscore.musicxml

import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Adapts Verovio's SVG to MuPDF's SVG reader, which ignores CSS, needs explicit sizes and has
 * no SMuFL music font.
 */
internal object SvgForMuPdf {
    private val STYLE = Regex("<style.*?</style>", RegexOption.DOT_MATCHES_ALL)
    private val UNSTROKED = Regex("<(path|rect|polygon|polyline|ellipse)(?![^>]*\\bstroke=)")
    private val HIDDEN = Regex("""<([a-zA-Z]+)\b[^>]*\bvisibility="hidden"[^>]*>""")
    private val VERSE = Regex("""<g\b[^>]*\bclass="verse"[^>]*>""")

    /**
     * - the nested `definition-scale` <svg> gets width/height 100% (otherwise nothing is drawn);
     * - the CSS rule `path, rect... {stroke: currentColor}` becomes an attribute (otherwise staff
     *   lines, stems and bar lines are missing);
     * - the <style> blocks (including the embedded web font) are dropped;
     * - what Verovio marks `visibility="hidden"` (invisible notes) is dropped, but for its lyrics:
     *   MuPDF would draw it.
     */
    fun fix(svg: String): String = dropHidden(svg)
        .replace(STYLE, "")
        .replace("<svg class=\"definition-scale\"", "<svg class=\"definition-scale\" width=\"100%\" height=\"100%\"")
        .replace(UNSTROKED) { "<${it.groupValues[1]} stroke=\"currentColor\"" }

    /**
     * [svg] without the elements marked `visibility="hidden"`, except their lyrics: Verovio
     * writes a note's verses inside the note, and an invisible note carrying lyrics (a hidden
     * vocal line) must still show its words.
     */
    fun dropHidden(svg: String): String {
        val out = StringBuilder(svg.length)
        var from = 0
        while (true) {
            val hidden = HIDDEN.find(svg, from) ?: break
            out.append(svg, from, hidden.range.first)
            if (hidden.value.endsWith("/>")) {
                from = hidden.range.last + 1
                continue
            }
            from = endOf(svg, hidden.groupValues[1], hidden.range.last + 1)
            // the verses it holds stay, the rest of it goes
            var at = hidden.range.last + 1
            while (true) {
                val verse = VERSE.find(svg, at)?.takeIf { it.range.first < from } ?: break
                val end = endOf(svg, "g", verse.range.last + 1)
                out.append(svg, verse.range.first, end)
                at = end
            }
        }
        return out.append(svg, from, svg.length).toString()
    }

    // the opening tag of each element name, compiled once: a page can hide hundreds of notes
    private val OPENS = ConcurrentHashMap<String, Regex>()

    // where the element opened just before [start] closes, counting the same tags nested in it
    private fun endOf(svg: String, tag: String, start: Int): Int {
        val open = OPENS.getOrPut(tag) { Regex("<$tag\\b[^>]*>") }
        val close = "</$tag>"
        var depth = 1
        var at = start
        while (depth > 0) {
            val c = svg.indexOf(close, at)
            if (c < 0) return svg.length
            val o = open.find(svg, at)
            if (o != null && o.range.first < c) {
                if (!o.value.endsWith("/>")) depth++
                at = o.range.last + 1
            } else {
                depth--
                at = c + close.length
            }
        }
        return at
    }
}

/**
 * Verovio writes some music symbols as text in the SMuFL font (the note of a tempo mark,
 * "♩ = 96"). MuPDF has no such font, so the symbol would be missing. This draws those glyphs as
 * paths instead, taken from Verovio's own font data, and moves the rest of the text after them.
 *
 * Only glyphs at the start of a text element are handled, which covers tempo marks.
 */
internal class SmuflGlyphs(private val dataDir: File) {
    private class Glyph(val path: String, val advance: Float)

    private val glyphs = mutableMapOf<String, Glyph?>()
    private val advances = mutableMapOf<String, Map<String, Float>>()

    fun inline(svg: String): String {
        if (!svg.contains("font-family=\"")) return svg
        return LEADING_GLYPHS.replace(lettered(svg)) { m ->
            val (x, y, rest, wrappers, font, size, text) = m.destructured
            // a space between glyphs (a dotted note's: note, space, dot) is a gap, no glyph
            val parts = codePoints(text).map { code -> if (code == ' '.code) SPACE else glyph(font, "%04X".format(code)) }
            if (parts.any { it == null } || parts.all { it === SPACE }) return@replace m.value
            val scale = size.toFloat() / 1000f
            var cursor = x.toFloat()
            val paths = StringBuilder()
            for (g in parts.filterNotNull()) {
                if (g !== SPACE) {
                    paths.append("<g transform=\"translate($cursor, $y) scale($scale, $scale)\">")
                        .append("<path transform=\"scale(1,-1)\" d=\"").append(g.path).append("\"/></g>")
                }
                cursor += g.advance * scale
            }
            "$paths<text x=\"$cursor\" y=\"$y\"$rest>$wrappers"
        }
    }

    // The flats and sharps in the middle of a text (a chord symbol's, View::DrawHarmString) drawn
    // in the music font: the text cut where each stands, what comes before it measured with the
    // Times metrics MuPDF draws Verovio's text with. Without the font's data, or in a text not
    // made of plain pieces, they are the letters chord charts write, the size of the text around.
    private fun lettered(svg: String): String {
        if (ACCIDENTAL.find(svg) == null) return svg
        return TEXT.replace(svg) { text ->
            val element = text.value
            if (ACCIDENTAL.find(element) == null) return@replace element
            drawn(element)?.let { return@replace it }
            val sizes = TEXT_SIZE.findAll(element).map { it.range.first to it.groupValues[1] }.toList()
            ACCIDENTAL.replace(element) { glyph ->
                val size = sizes.lastOrNull { it.first < glyph.range.first }?.second ?: sizes.firstOrNull()?.second
                    ?: return@replace glyph.value
                "<tspan font-size=\"${size}px\">${LETTERS[glyph.groupValues[1]]}</tspan>"
            }
        }
    }

    /** [element] (a text with music-font glyphs among its pieces) as texts and glyph paths; null if it cannot be. */
    private fun drawn(element: String): String? {
        val open = TEXT_OPEN.find(element) ?: return null
        val (x, y, rest) = open.destructured
        val inner = element.substring(open.range.last + 1, element.length - "</text>".length)
            .let { WRAPPER.matchEntire(it)?.groupValues?.get(1) ?: it }
        val pieces = PIECE.findAll(inner).toList()
        if (pieces.joinToString("") { it.value } != inner) return null
        var cursor = x.toDouble()
        val out = StringBuilder()
        for (piece in pieces) {
            val (font, size, content) = piece.destructured
            val px = size.toDouble()
            if (font.isEmpty()) {
                out.append("<text x=\"${rounded(cursor)}\" y=\"$y\"$rest><tspan font-size=\"${size}px\">$content</tspan></text>")
                cursor += TimesWidths.of(content) * px / 1000
            } else {
                for (code in codePoints(content)) {
                    val g = glyph(font, "%04X".format(code)) ?: return null
                    val scale = rounded(px / 1000)
                    out.append("<g transform=\"translate(${rounded(cursor)}, $y) scale($scale, $scale)\">")
                        .append("<path transform=\"scale(1,-1)\" d=\"").append(g.path).append("\"/></g>")
                    cursor += g.advance * px / 1000
                }
            }
        }
        return out.toString()
    }

    private fun rounded(v: Double): String = (Math.round(v * 100) / 100.0).toString()

    // String.codePoints() needs Android 7.
    private fun codePoints(text: String): List<Int> {
        val out = mutableListOf<Int>()
        var i = 0
        while (i < text.length) {
            val code = text.codePointAt(i)
            out += code
            i += Character.charCount(code)
        }
        return out
    }

    private fun glyph(font: String, code: String): Glyph? = glyphs.getOrPut("$font/$code") {
        val file = File(dataDir, "$font/$code.xml")
        if (!file.isFile) return@getOrPut null
        val path = PATH_D.find(file.readText())?.groupValues?.get(1) ?: return@getOrPut null
        Glyph(path, advances(font)[code] ?: DEFAULT_ADVANCE)
    }

    private fun advances(font: String): Map<String, Float> = advances.getOrPut(font) {
        val file = File(dataDir, "$font.xml")
        if (!file.isFile) return@getOrPut emptyMap()
        ADVANCE.findAll(file.readText()).associate { it.groupValues[1] to it.groupValues[2].toFloat() }
    }

    companion object {
        // In font units (1000 per em): about the width of a notehead.
        private const val DEFAULT_ADVANCE = 300f

        /** A space among the glyphs: a quarter of the font's size wide, nothing drawn. */
        private val SPACE = Glyph("", 250f)

        // <text x y ...> then wrapper tspans, then the glyph tspan as the first content.
        private val LEADING_GLYPHS = Regex(
            """<text x="(-?[\d.]+)" y="(-?[\d.]+)"([^>]*)>((?:<tspan[^>]*>)*)<tspan font-family="([A-Za-z]+)" font-size="([\d.]+)px">([^<]+)</tspan>"""
        )
        private val PATH_D = Regex(""" d="([^"]+)"""")

        // a text element (Verovio writes each on one line)
        private val TEXT = Regex("""<text[^>]*>.*?</text>""")

        // a flat, natural or sharp drawn in a music font in a text: the figured bass ones Verovio
        // draws a chord symbol's with, and SMuFL's own
        private val ACCIDENTAL = Regex(
            """<tspan font-family="[A-Za-z]+" font-size="[\d.]+px"(?: font-style="normal")?>([--])</tspan>"""
        )

        // a text's opening tag, its one wrapper (Verovio's class="text") and its plain pieces
        private val TEXT_OPEN = Regex("""^<text x="(-?[\d.]+)" y="(-?[\d.]+)"([^>]*)>""")
        private val WRAPPER = Regex("""<tspan id="[^"]*" class="text">(.*)</tspan>""")
        private val PIECE = Regex("""<tspan(?: font-family="([A-Za-z]+)")? font-size="([\d.]+)px"(?: font-style="normal")?>([^<]*)</tspan>""")

        // the size of a piece of text, not of a music font's glyph
        private val TEXT_SIZE = Regex("""<tspan (?!font-family="(?:Leipzig|Bravura|Leland|Petaluma|Gootville)")[^>]*?font-size="([\d.]+)px"[^>]*>[^<-]""")

        private val LETTERS = mapOf(
            "" to "bb", "" to "b", "" to "♮", "" to "#", "" to "x",
            "" to "bb", "" to "b", "" to "♮", "" to "#", "" to "x",
        )
        private val ADVANCE = Regex("""<g c="([0-9A-F]{4})"[^>]*h-a-x="([\d.]+)"""")
    }
}
