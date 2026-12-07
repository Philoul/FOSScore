package com.musigatto.fosscore.ui.viewer

import com.musigatto.fosscore.musicxml.PageGeometry

/**
 * A measure of a PDF as it was read: its [rank] in the music (the MusicXML's), its [page], from
 * its [left] to its [right] barline, its staves from [top] to [bottom], its music from [start]
 * (after the clef, key and time at a line's start), in the page's units.
 */
internal data class PdfMeasure(val rank: Int, val page: Int, val left: Double, val right: Double, val top: Double, val bottom: Double, val start: Double = left)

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
 * [xmlWidth] px wide) is drawn under the PDF's ([pdf], [pdfScale] pixels a unit of its page), so
 * that every barline stands under the PDF's: each measure's music stretched over the PDF's
 * measure; what is before the first measure (the margin, the brace) and after the last, and the
 * start of the first measure (its clef, key and time, its number), moved but not stretched (they
 * came out deformed and blurred), at the size the picture is shown ([shown] px of the PDF's a
 * px of the picture: drawn finer, "Part 1" came out twice as wide). A measure the MusicXML lays
 * out on another line is left out.
 */
internal fun slices(
    pdf: PdfLine,
    pdfScale: Float,
    xml: List<PageGeometry.Measure>,
    xmlScale: Float,
    xmlWidth: Float,
    shown: Float = 1f,
): List<Slice> {
    val byRank = xml.filter { it.rank != null && it.staves.isNotEmpty() }.associateBy { it.rank }
    val pairs = pdf.measures.mapNotNull { m -> byRank[m.rank]?.let { m to it } }
    if (pairs.isEmpty()) return emptyList()
    val measures = pairs.map { (m, x) ->
        Slice(x.staves.minOf { it.left } * xmlScale, x.staves.maxOf { it.right } * xmlScale, (m.left * pdfScale).toFloat(), (m.right * pdfScale).toFloat())
    }
    val first = measures.first()
    val last = measures.last()
    // where the first measure's music starts, after its clef, key and time (a pickup's rest is
    // music): the MusicXML's, and the PDF's when it says (it did not before reader 5's places)
    val (pdfFirst, xmlFirst) = pairs.first()
    val start = ((xmlFirst.music ?: xmlFirst.staves.minOf { it.start }) * xmlScale).coerceIn(first.fromLeft, first.fromRight)
    val pdfStart = (pdfFirst.start * pdfScale).toFloat().takeIf { it > first.toLeft && it < first.toRight }
        ?: (first.toLeft + (start - first.fromLeft) * shown).coerceAtMost(first.toRight)
    return listOf(
        Slice(0f, first.fromLeft, first.toLeft - first.fromLeft * shown, first.toLeft),
        Slice(first.fromLeft, start, first.toLeft, pdfStart),
        Slice(start, first.fromRight, pdfStart, first.toRight),
    ) + measures.drop(1) + Slice(last.fromRight, xmlWidth, last.toRight, last.toRight + (xmlWidth - last.fromRight) * shown)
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

/**
 * How high the music's line is shown: its picture [pictureWidth] × [pictureHeight] px, drawn for
 * a layout [layoutWidth] px wide (finer, or less fine when large), keeps its own shape.
 */
internal fun musicStripHeight(pictureWidth: Int, pictureHeight: Int, layoutWidth: Int): Int =
    (pictureHeight.toLong() * layoutWidth / pictureWidth.coerceAtLeast(1)).toInt().coerceAtLeast(1)

/**
 * How wide a PDF's page [pageWidth] × [pageHeight] is drawn for a screen [width] px wide: as wide,
 * unless its pixels pass [maxPixels] (MuPdfDoc draws it smaller then). The lines are cut from the
 * page as drawn: cut as if drawn as wide as a landscape S22, they were cut short (2026-12-07).
 */
internal fun pdfDrawnWidth(width: Int, pageWidth: Float, pageHeight: Float, maxPixels: Long): Int {
    if (pageWidth <= 0f || pageHeight <= 0f) return width
    val height = width.toLong() * pageHeight / pageWidth
    return if (width * height <= maxPixels) width
    else kotlin.math.sqrt(maxPixels.toDouble() * pageWidth / pageHeight).toInt().coerceIn(1, width)
}
