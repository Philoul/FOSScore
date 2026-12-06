package com.musigatto.fosscore.ui.viewer

import com.musigatto.fosscore.musicxml.PageGeometry

/**
 * A measure of a PDF as it was read: its [rank] in the music (the MusicXML's), its [page], from
 * its [left] to its [right] barline, its staves from [top] to [bottom], in the page's units.
 */
internal data class PdfMeasure(val rank: Int, val page: Int, val left: Double, val right: Double, val top: Double, val bottom: Double)

/** A line of music of a PDF: its [measures] in order, on one page. */
internal data class PdfLine(val measures: List<PdfMeasure>) {
    val page: Int get() = measures.first().page
    val left: Double get() = measures.minOf { it.left }
    val right: Double get() = measures.maxOf { it.right }
    val top: Double get() = measures.minOf { it.top }
    val bottom: Double get() = measures.maxOf { it.bottom }
}

/**
 * The lines of a PDF, from its [measures]: in the music's order, a new line where the page
 * changes or the next measure starts back on the left.
 */
internal fun pdfLines(measures: Collection<PdfMeasure>): List<PdfLine> {
    val lines = mutableListOf<MutableList<PdfMeasure>>()
    for (m in measures.sortedBy { it.rank }) {
        val last = lines.lastOrNull()?.last()
        if (last == null || m.page != last.page || m.left < last.right - (last.right - last.left) / 2) lines += mutableListOf(m)
        else lines.last() += m
    }
    return lines.map { PdfLine(it) }
}

/**
 * A piece of a line of the MusicXML, from [fromLeft] to [fromRight] (its picture's pixels), drawn
 * stretched from [toLeft] to [toRight] (the PDF's pixels).
 */
internal data class Slice(val fromLeft: Float, val fromRight: Float, val toLeft: Float, val toRight: Float)

/**
 * How the MusicXML's line ([xml], its measures in SVG units, [xmlScale] pixels a unit, the picture
 * [xmlWidth] px wide) is drawn under the PDF's ([pdf], [pdfScale] pixels a unit of its page,
 * [pdfWidth] px wide), so that every barline stands under the PDF's: each measure stretched over
 * the PDF's, what is before the first measure and after the last over the PDF's margins. A measure
 * the MusicXML lays out on another line is left out.
 */
internal fun slices(
    pdf: PdfLine,
    pdfScale: Float,
    pdfWidth: Float,
    xml: List<PageGeometry.Measure>,
    xmlScale: Float,
    xmlWidth: Float,
): List<Slice> {
    val byRank = xml.filter { it.rank != null && it.staves.isNotEmpty() }.associateBy { it.rank }
    val measures = pdf.measures.mapNotNull { m ->
        byRank[m.rank]?.let { x ->
            Slice(
                x.staves.minOf { it.left } * xmlScale, x.staves.maxOf { it.right } * xmlScale,
                (m.left * pdfScale).toFloat(), (m.right * pdfScale).toFloat(),
            )
        }
    }
    if (measures.isEmpty()) return emptyList()
    val first = measures.first()
    val last = measures.last()
    return listOf(Slice(0f, first.fromLeft, 0f, first.toLeft)) + measures + Slice(last.fromRight, xmlWidth, last.toRight, pdfWidth)
}

// the id a reading gives a note: measure (its rank), staff, event, pitch (ScoreReading.noteId)
private val NOTE_ID = Regex("""fosscore-note-(\d+)-\d+-\d+-\d+""")

/**
 * Where the playback bar stands among [lines] while the notes [playing] sound: the line of the
 * first of them the reading placed ([placeOf]: its page and x, in the page's units), and its x
 * there; null when none was placed.
 */
internal fun barAt(lines: List<PdfLine>, playing: List<String>, placeOf: (String) -> Pair<Int, Double>?): Pair<Int, Double>? {
    for (id in playing) {
        val rank = NOTE_ID.matchEntire(id)?.groupValues?.get(1)?.toIntOrNull() ?: continue
        val line = lines.indexOfFirst { l -> l.measures.any { it.rank == rank } }.takeIf { it >= 0 } ?: continue
        val (page, x) = placeOf(id) ?: continue
        if (page == lines[line].page) return line to x
    }
    return null
}
