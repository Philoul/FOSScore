package com.musigatto.fosscore.ui.viewer

import com.musigatto.fosscore.musicxml.PageGeometry
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The comparative view shows each line of a PDF with the same line of its music read just under
 * it, every barline under the PDF's (maintainer, 2026-12-06): the reading's errors seen measure by
 * measure.
 */
class CompareLinesTest {
    private fun m(rank: Int, page: Int, left: Double, right: Double, top: Double = 100.0) = PdfMeasure(rank, page, left, right, top, top + 60.0)

    @Test
    fun aPdfsMeasuresMakeItsLines() {
        val measures = listOf(
            m(1, 0, 40.0, 200.0), m(2, 0, 200.0, 380.0), m(3, 0, 380.0, 550.0),
            m(4, 0, 40.0, 300.0, top = 250.0), m(5, 0, 300.0, 550.0, top = 250.0),
            m(6, 1, 40.0, 300.0), m(7, 1, 300.0, 550.0),
        )
        assertEquals(listOf(listOf(1, 2, 3), listOf(4, 5), listOf(6, 7)), pdfLines(measures.shuffled()).map { line -> line.measures.map { it.rank } })
        val second = pdfLines(measures)[1]
        assertEquals(250.0, second.top, 0.0)
        assertEquals(310.0, second.bottom, 0.0)
    }

    private fun xml(rank: Int, left: Float, right: Float, music: Float? = null) =
        PageGeometry.Measure(rank.toString(), listOf(PageGeometry.StaffBox(1, left, right, 0f, 40f, 10f)), rank, music)

    /**
     * Each measure of the MusicXML stretched over the PDF's; what is before its first measure (its
     * margin, the brace) and after its last, and the start of its first measure (the clef, key and
     * time, the measure's number), moved, not stretched: stretched, they came out deformed and
     * blurred (2026-12-07).
     */
    @Test
    fun eachMeasureIsDrawnUnderThePdfs() {
        val line = PdfLine(listOf(m(4, 0, 40.0, 300.0), m(5, 0, 300.0, 550.0)))
        // the PDF 595 units wide drawn 1190 px wide; the MusicXML 2000 units wide drawn 1000 px
        // wide, the music of its first measure starting 100 units after its clef
        val cut = slices(line, 2f, listOf(xml(4, 100f, 1200f, music = 300f), xml(5, 1200f, 1900f)), 0.5f, 1000f)
        assertEquals(
            listOf(
                Slice(0f, 50f, 30f, 80f),
                Slice(50f, 150f, 80f, 180f),
                Slice(150f, 600f, 180f, 600f),
                Slice(600f, 950f, 600f, 1100f),
                Slice(950f, 1000f, 1100f, 1150f),
            ),
            cut,
        )
    }

    /**
     * Where the PDF says its first measure's music starts, the start of the MusicXML's (its clef,
     * key and time, a pickup's rest) is drawn over the PDF's: a pickup begun by a rest and the time
     * were lost, taken for the clef (Né en 17 à Leidenstadt, 2026-12-07).
     */
    @Test
    fun theStartOfALineIsDrawnOverThePdfs() {
        val line = PdfLine(listOf(PdfMeasure(4, 0, 40.0, 300.0, 100.0, 160.0, start = 80.0), m(5, 0, 300.0, 550.0)))
        val cut = slices(line, 2f, listOf(xml(4, 100f, 1200f, music = 300f), xml(5, 1200f, 1900f)), 0.5f, 1000f)
        // the clef, key and time: 100 px over 80
        assertEquals(Slice(50f, 150f, 80f, 160f), cut[1])
        assertEquals(Slice(150f, 600f, 160f, 600f), cut[2])
    }

    /** A measure the MusicXML puts on another line is left out; none at all, nothing is drawn. */
    @Test
    fun aMeasureNotOnTheLineIsLeftOut() {
        val line = PdfLine(listOf(m(4, 0, 40.0, 300.0), m(5, 0, 300.0, 550.0)))
        assertEquals(4, slices(line, 2f, listOf(xml(4, 100f, 1200f)), 0.5f, 1000f).size)
        assertEquals(emptyList<Slice>(), slices(line, 2f, listOf(xml(9, 100f, 1200f)), 0.5f, 1000f))
    }

    /**
     * Played, the bar stands across both strips of the line of the notes heard, where the PDF
     * draws them (step 2: the music heard as read).
     */
    @Test
    fun theBarStandsOnTheLineOfTheNotesHeard() {
        val lines = listOf(PdfLine(listOf(m(1, 0, 40.0, 200.0), m(2, 0, 200.0, 550.0))), PdfLine(listOf(m(3, 0, 40.0, 550.0, top = 250.0))))
        val places = mapOf("fosscore-note-3-1-0-0" to (0 to 120.0), "fosscore-note-1-2-1-0" to (0 to 90.0))
        assertEquals(1 to 120.0, barAt(lines, listOf("fosscore-note-3-1-0-0"), places::get))
        // a note not placed (a hidden one) is passed over for the next
        assertEquals(0 to 90.0, barAt(lines, listOf("fosscore-note-2-1-0-0", "fosscore-note-1-2-1-0"), places::get))
        assertEquals(null, barAt(lines, listOf("n1"), places::get))
    }

    /**
     * The music's line keeps its own shape, however fine its picture was drawn: halved blindly,
     * a picture drawn as wide as the screen (its pixels capped) came out half as high (2026-12-07).
     */
    @Test
    fun theMusicsLineKeepsItsShape() {
        // drawn twice as fine as the 800 px layout
        assertEquals(300, musicStripHeight(1600, 600, 800))
        // drawn only as fine as the layout
        assertEquals(300, musicStripHeight(800, 300, 800))
    }

    /** A page drawn smaller than the screen when its pixels would be too many: the lines are cut from it as drawn. */
    @Test
    fun aPageTooLargeIsDrawnSmaller() {
        // an A4 page on the Tab 3: drawn as wide
        assertEquals(800, pdfDrawnWidth(800, 595f, 842f, 4_000_000L))
        // on a landscape S22: 2340 × 3311 px are too many
        assertEquals(1681, pdfDrawnWidth(2340, 595f, 842f, 4_000_000L))
    }

    /**
     * The picture of the music drawn twice as fine as shown: its margin (the parts' names) and its
     * line's start moved at the size shown, not twice as wide ("Part 1" stretched, 2026-12-07).
     */
    @Test
    fun theMarginIsMovedAtTheSizeShown() {
        val line = PdfLine(listOf(m(4, 0, 40.0, 300.0), m(5, 0, 300.0, 550.0)))
        val cut = slices(line, 2f, listOf(xml(4, 100f, 1200f, music = 300f), xml(5, 1200f, 1900f)), 0.5f, 1000f, shown = 0.5f)
        assertEquals(Slice(0f, 50f, 55f, 80f), cut[0])
        assertEquals(Slice(50f, 150f, 80f, 130f), cut[1])
        assertEquals(Slice(950f, 1000f, 1100f, 1125f), cut.last())
    }
}
