package com.musigatto.fosscore.musicxml

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackAndOptionsTest {

    // Verovio's timemap: onsets with their time in ms and in quarter notes, notes starting and ending.
    private val timemap = """[
        {"tstamp": 0, "qstamp": 0, "on": ["n1", "n2"], "tempo": 120},
        {"tstamp": 500, "qstamp": 1, "on": ["n3"], "off": ["n1"]},
        {"tstamp": 1000, "qstamp": 2, "off": ["n2", "n3"]},
        {"tstamp": 2000, "qstamp": 3, "on": ["n4"]}
    ]"""

    @Test
    fun onsetsKeepOnlyEntriesWhereNotesStart() {
        val p = Playback.from(ByteArray(0), timemap, timemap)
        assertEquals(listOf(0.0, 1.0, 3.0), p.onsets.map { it.quarters })
        assertEquals(listOf("n1", "n2"), p.onsets[0].notes)
    }

    @Test
    fun audioTimeAndScorePositionMapBothWays() {
        val p = Playback.from(ByteArray(0), timemap, timemap)
        assertEquals(0.0, p.quartersAt(0), 1e-9)
        assertEquals(0.5, p.quartersAt(250), 1e-9)
        // The tempo halves after the second quarter: 1000 ms per quarter.
        assertEquals(2.5, p.quartersAt(1500), 1e-9)
        assertEquals(3.0, p.quartersAt(9000), 1e-9)
        assertEquals(500L, p.msAt(1.0))
        assertEquals(1000L, p.msAt(2.4))
    }

    @Test
    fun onsetIndexIsTheLastOneStarted() {
        val p = Playback.from(ByteArray(0), timemap, timemap)
        assertEquals(-1, p.onsetIndexAt(-0.5))
        assertEquals(0, p.onsetIndexAt(0.0))
        assertEquals(1, p.onsetIndexAt(2.9))
        assertEquals(2, p.onsetIndexAt(3.0))
    }

    @Test
    fun theCursorFollowsTheShownScoreWhileSoundComesFromOtherParts() {
        val shown = """[{"tstamp": 0, "qstamp": 0, "on": ["v1"]}, {"tstamp": 900, "qstamp": 2, "on": ["v2"]}]"""
        val p = Playback.from(ByteArray(0), shown, timemap)
        assertEquals(listOf("v1", "v2"), p.onsets.flatMap { it.notes })
        assertEquals(0.5, p.quartersAt(250), 1e-9)
    }

    @Test
    fun emptyTimemapIsHarmless() {
        val p = Playback.from(ByteArray(0), "[]", "[]")
        assertEquals(0.0, p.quartersAt(100), 0.0)
        assertEquals(0L, p.msAt(1.0))
        assertEquals(-1, p.onsetIndexAt(1.0))
    }

    @Test
    fun transpositionIntervals() {
        assertEquals("", VerovioOptions.interval(0))
        assertEquals("M2", VerovioOptions.interval(2))
        assertEquals("-m3", VerovioOptions.interval(-3))
        assertEquals("P8", VerovioOptions.interval(12))
    }

    @Test
    fun layoutOptionsMapOnePageToTheViewport() {
        val o = VerovioOptions.layout(LayoutSpec(width = 1200, height = 1800, scale = 50, semitones = -2))
        assertEquals(2400, o.getInt("pageWidth"))
        assertEquals(3600, o.getInt("pageHeight"))
        assertEquals(50, o.getInt("scale"))
        assertEquals("-M2", o.getString("transpose"))
        assertEquals(true, o.getBoolean("svgViewBox"))
        assertFalse(o.getBoolean("adjustPageHeight"))
    }

    /**
     * The MusicXML view of a PDF keeps the PDF's lines and pages (maintainer, 2026-11-20), where a
     * score of its own is broken to fit the screen: at 100 %, its music is no larger than its
     * fullest page fits the screen ([LayoutSpec.fitted]).
     */
    @Test
    fun aScoreCanKeepTheBreaksItsFileWrites() {
        val spec = LayoutSpec(width = 1200, height = 1800)
        assertEquals("auto", VerovioOptions.layout(spec).getString("breaks"))
        assertEquals("encoded", VerovioOptions.layout(spec.copy(fileBreaks = true)).getString("breaks"))
    }

    /**
     * The comparative view shows each line of a PDF with the same line of its music read under it
     * (2026-12-06): the music laid out on the PDF's lines, each on a page of its own as high as
     * it, without the title over the first.
     */
    @Test
    fun theLinesOfTheFileCanBeLaidOutOneAPage() {
        val options = VerovioOptions.layout(LayoutSpec(width = 800, height = 1280, scale = 45, fileBreaks = true, lineByLine = true))
        assertEquals("line", options.getString("breaks"))
        assertEquals(100, options.getInt("pageHeight"))
        assertTrue(options.getBoolean("adjustPageHeight"))
        assertEquals("none", options.getString("header"))
        assertFalse(options.getBoolean("justifyVertically"))
        // as wide as the screen
        assertEquals(800 * 100 / 45, options.getInt("pageWidth"))
    }

    /**
     * Verovio keeps the options it was given until given others: every option a layout may set is
     * set every time, Verovio's own when it does not apply. The layouts measuring a PDF's music
     * (laid out like the PDF, its lines spread over its pages) left their spreading to the music
     * laid out after them at any size (the S22, 2026-12-07: the lines a screen apart).
     */
    @Test
    fun everyOptionALayoutMaySetIsSetEveryTime() {
        val pdf = VerovioOptions.layout(LayoutSpec(width = 1080, height = 2200, fileBreaks = true, fromPdf = true, annotating = true), staffDistance = 7.6)
        val plain = VerovioOptions.layout(LayoutSpec(width = 1080, height = 2200))
        val keys = pdf.keys().asSequence().toSet()
        assertEquals(keys, plain.keys().asSequence().toSet())
        assertFalse(plain.getBoolean("justifyVertically"))
        assertEquals(0.2, plain.getDouble("justificationMaxVertical"), 0.0)
        assertEquals(1.0, plain.getDouble("justificationStaff"), 0.0)
    }

    /**
     * Music read from a PDF is no larger than its fullest page fits the screen, measured as
     * Verovio lays it out (2026-12-06: J'ai encore rêvé d'elle at the size filling its lines,
     * 45, made three lines of a page of four on the Tab 3; at 90 % they fitted). The pages are
     * laid out as the file breaks them, each as high as its music, measured at [LayoutSpec.linesAt].
     */
    @Test
    fun musicReadFromAPdfIsNoLargerThanItsFullestPageFits() {
        val spec = LayoutSpec(width = 800, height = 1180, scale = 34, linesAt = 34, marginTop = 88, marginBottom = 112)
        val heights = VerovioOptions.pageHeights(spec, staffDistance = 7.6)
        assertEquals("encoded", heights.getString("breaks"))
        assertTrue(heights.getBoolean("adjustPageHeight"))
        assertEquals(34, heights.getInt("scale"))
        assertEquals(15, heights.getInt("spacingStaff"))
        assertEquals(40, heights.getInt("pageMarginTop"))
        // its lines not spread over the page: a page so spread is as high as it is let be (the
        // S22 and the Tab 3, 2026-12-07: pages 27000 px high, the music made as small as can be)
        assertFalse(heights.getBoolean("justifyVertically"))
        // its fullest page 1251 px high at 45, 980 px between the bars: 35
        assertEquals(35, fitScale(listOf(926, 1251, 1207), at = 45, room = 980))
        // the lines filled at 45, the pages fitting at 39: 39, and the music size on it
        assertEquals(39, spec.fitted(fileLines = 20, verovioLines = 15, fitScale = 39).scale)
        assertEquals(42, spec.copy(scale = 37).fitted(fileLines = 20, verovioLines = 15, fitScale = 39).scale)
        // the pages fitting at a larger size than the lines fill: the lines' size
        assertEquals(45, spec.fitted(fileLines = 20, verovioLines = 15, fitScale = 60).scale)
    }

    /**
     * Music read from a PDF is as large as fills as many lines as its PDF (2026-12-06): at the
     * PDF's own size, Verovio packed five measures a line where the PDF has three or four, so 105 %
     * showed more measures a line than 100 % (the PDF's lines), and 125 % to 130 % looked like the
     * PDF. Its lines are counted laid out at that size on pages too short for two.
     */
    @Test
    fun musicReadFromAPdfFillsAsManyLinesAsItsPdf() {
        val spec = LayoutSpec(width = 800, height = 1180, scale = 34, linesAt = 34, marginTop = 88, marginBottom = 112)
        val count = VerovioOptions.linesCount(spec)
        assertEquals("auto", count.getString("breaks"))
        assertEquals(34, count.getInt("scale"))
        assertTrue(count.getInt("pageHeight") < 200)
        // 20 lines in the PDF, 15 in Verovio at its size: a third larger, and the music size on it
        assertEquals(45, spec.fitted(fileLines = 20, verovioLines = 15).scale)
        assertEquals(0, spec.fitted(fileLines = 20, verovioLines = 15).linesAt)
        assertEquals(54, spec.copy(scale = 41).fitted(fileLines = 20, verovioLines = 15).scale)
        // nothing to go by: as it is
        assertEquals(34, spec.fitted(fileLines = null, verovioLines = 15).scale)
        val score = MusicXmlScore.parse(
            ("""<score-partwise version="4.0"><part-list><score-part id="P1"><part-name>A</part-name></score-part>""" +
                """<score-part id="P2"><part-name>B</part-name></score-part></part-list>""" +
                """<part id="P1"><measure number="1"/><measure number="2"><print new-system="yes"/></measure>""" +
                """<measure number="3"><print new-page="yes"/></measure><measure number="4"/></part>""" +
                """<part id="P2"><measure number="1"/><measure number="2"><print new-system="yes"/></measure>""" +
                """<measure number="3"><print new-page="yes"/></measure><measure number="4"/></part></score-partwise>""").toByteArray()
        )
        assertEquals(3, score.lines)
        assertEquals(listOf(2, 1), score.pageLines)
    }

    /**
     * A page laid out like its PDF fills the screen as the PDF does (maintainer, 2026-11-21): Verovio
     * packs the lines of music at the top, two thirds of the screen for a page the PDF fills, with
     * its staves as large. Its lines are spread over the whole page.
     */
    @Test
    fun aScoreKeepingItsBreaksFillsThePageLikeItsPdf() {
        val spec = LayoutSpec(width = 1200, height = 1800)
        assertFalse(VerovioOptions.layout(spec).optBoolean("justifyVertically"))
        val pdf = VerovioOptions.layout(spec.copy(fileBreaks = true))
        assertEquals(true, pdf.getBoolean("justifyVertically"))
        assertEquals(1.0, pdf.getDouble("justificationMaxVertical"), 0.0)
        // the lines spread, not a piano's two staves (51 px apart for the PDF's 35, measured on the Tab 3)
        assertEquals(0.0, pdf.getDouble("justificationBraceGroup"), 0.0)
        // nor the staves of one line of music (a voice 182 px over its piano, Pas de boogie woogie)
        assertEquals(0.0, pdf.getDouble("justificationStaff"), 0.0)
        assertEquals(0.0, pdf.getDouble("justificationBracketGroup"), 0.0)
    }

    /**
     * The last line of a page laid out like its PDF goes across the page as the PDF's does: Verovio
     * stretched it only when it took 80 % of the width already, and the last line of Savoir aimer
     * took half the screen (maintainer, 2026-11-21).
     */
    @Test
    fun theLastLineOfAPdfGoesAcrossThePage() {
        val spec = LayoutSpec(width = 1200, height = 1800)
        assertEquals(0.8, VerovioOptions.layout(spec).getDouble("minLastJustification"), 0.0)
        assertEquals(0.0, VerovioOptions.layout(spec.copy(fileBreaks = true)).getDouble("minLastJustification"), 0.0)
    }

    /**
     * A PDF hiding the empty staves of its lines hides them on its first page too: laid out like
     * it, its music view did not, and showed five staves a line for its three (J'ai encore rêvé
     * d'elle, 2026-12-03). Verovio leaves the first page whole unless told to.
     */
    @Test
    fun aPdfsEmptyStavesAreHiddenOnItsFirstPageToo() {
        val spec = LayoutSpec(width = 1200, height = 1800)
        assertFalse(VerovioOptions.layout(spec).getBoolean("condenseFirstPage"))
        assertTrue(VerovioOptions.layout(spec.copy(fileBreaks = true)).getBoolean("condenseFirstPage"))
    }

    /**
     * Music read from a PDF hides its empty staves on its first line even laid out to fit the
     * screen (notes larger than the PDF's): its first line showed all five staves, the voice's
     * chord symbols between two empty ones, the lines after it three (J'ai encore rêvé d'elle at
     * 130 %, 2026-12-04).
     */
    @Test
    fun musicReadFromAPdfHidesItsEmptyStavesOnItsFirstLineToo() {
        val spec = LayoutSpec(width = 1200, height = 1800, fromPdf = true)
        assertEquals("auto", VerovioOptions.layout(spec).getString("breaks"))
        assertTrue(VerovioOptions.layout(spec).getBoolean("condenseFirstPage"))
    }

    /**
     * A score laid out like its PDF keeps the room the PDF leaves between the staves of a line (its
     * staff distance, 7.6 spaces): Verovio's 6 packed them closer (J'ai encore rêvé d'elle,
     * 2026-12-04). Verovio counts it in half spaces. A score of its own keeps Verovio's.
     */
    @Test
    fun aPdfsRoomBetweenStavesIsKept() {
        val spec = LayoutSpec(width = 1200, height = 1800)
        assertEquals(15, VerovioOptions.layout(spec.copy(fileBreaks = true), staffDistance = 7.6).getInt("spacingStaff"))
        assertEquals(12, VerovioOptions.layout(spec, staffDistance = 7.6).getInt("spacingStaff"))
        assertEquals(12, VerovioOptions.layout(spec.copy(fileBreaks = true)).getInt("spacingStaff"))
        val score = MusicXmlScore.parse(
            ("""<score-partwise version="4.0"><defaults><staff-layout><staff-distance>76</staff-distance></staff-layout></defaults>""" +
                """<part-list><score-part id="P1"><part-name>A</part-name></score-part></part-list><part id="P1"/></score-partwise>""").toByteArray()
        )
        assertEquals(7.6, score.staffDistance ?: 0.0, 1e-9)
    }

    /** Lines hiding staves have no "//" between them: the PDF draws none (2026-12-04). */
    @Test
    fun linesHidingStavesHaveNoDividers() {
        assertEquals("none", VerovioOptions.layout(LayoutSpec(width = 1200, height = 1800)).getString("systemDivider"))
    }

    @Test
    fun annotatingSpacesTheLinesOfMusicOut() {
        val spec = LayoutSpec(width = 1200, height = 1800)
        // Verovio's own spacing for reading
        assertEquals(4, VerovioOptions.layout(spec).getInt("spacingSystem"))
        // room to write between two lines of music while annotating
        assertEquals(16, VerovioOptions.layout(spec.copy(annotating = true)).getInt("spacingSystem"))
    }

    // a header and three tracks: the tempo (500000 µs per quarter), then a note on each staff,
    // the second one in running status
    private fun midi(): ByteArray {
        fun track(vararg events: Int) = byteArrayOf(0x4D, 0x54, 0x72, 0x6B, 0, 0, 0, events.size.toByte()) +
            ByteArray(events.size) { events[it].toByte() }
        val header = byteArrayOf(0x4D, 0x54, 0x68, 0x64, 0, 0, 0, 6, 0, 1, 0, 3, 0x01, 0xE0.toByte())
        return header +
            track(0, 0xFF, 0x51, 3, 0x07, 0xA1, 0x20, 0, 0xFF, 0x2F, 0) +
            track(0, 0x90, 60, 100, 0x81, 0x70, 62, 90, 0, 0xFF, 0x2F, 0) +
            track(0, 0x91, 48, 80, 0, 0xFF, 0x2F, 0)
    }

    @Test
    fun theTempoAndThePartsHeardAreRewrittenInTheMidi() {
        val original = midi()
        val out = MidiEdit.edit(original, 2.0, setOf(1))
        assertEquals(original.size, out.size)
        // 500000 / 2 = 250000 = 0x03D090
        assertEquals(listOf(0x03, 0xD0, 0x90), (26..28).map { out[it].toInt() and 0xFF })
        // track 1 muted, in running status too: velocity 0 is a note off
        assertEquals(0, out[44].toInt())
        assertEquals(0, out[48].toInt())
        // track 2 untouched
        assertEquals(80, out[out.size - 5].toInt())
    }

    @Test
    fun theTimingComesFromTheMidiAndFollowsItsTempo() {
        // 240 ticks at 480 per quarter, ♩ = 120: half a quarter, 250 ms; twice as fast, 125 ms
        val (ms, quarters) = MidiEdit.timing(midi())
        assertEquals(listOf(0L, 250L), ms.toList())
        assertEquals(listOf(0.0, 0.5), quarters.toList())
        val faster = Playback.of(MidiEdit.edit(midi(), 2.0), emptyList())
        assertEquals(0.5, faster.quartersAt(125), 1e-9)
    }

    @Test
    fun theMeasuresStartWhereTheTimemapSays() {
        val timemap = """[{"qstamp":0,"tstamp":0,"measureOn":"m1","on":["n1"]},{"qstamp":1,"tstamp":500,"on":["n2"]},""" +
            """{"qstamp":4,"tstamp":2000,"measureOn":"m2"}]"""
        assertEquals(listOf(0.0, 4.0), Playback.barsOf(timemap))
        assertEquals(2, Playback.onsetsOf(timemap).size)
    }

    @Test
    fun aRepeatPlaysTheNotesOnThePageAgain() {
        // Verovio names the notes of a repeat after the notes written once on the page
        val timemap = """[{"qstamp":0,"tstamp":0,"on":["n1"]},{"qstamp":2,"tstamp":1000,"on":["n1-rend2","n2-rend2"]}]"""
        assertEquals(listOf(listOf("n1"), listOf("n1", "n2")), Playback.onsetsOf(timemap).map { it.notes })
    }

    /**
     * A note with no pitch (a snare drum's x heads over a piano, J'ai encore rêvé d'elle measure
     * 41) is not played: Verovio gives it the MIDI key 0, which a piano would sound.
     */
    @Test
    fun aNoteWithNoPitchIsNotPlayed() {
        val unpitched = midi().also { it[43] = 0 }
        val out = MidiEdit.edit(unpitched, 1.0, semitones = 2)
        assertEquals(0, out[43].toInt())
        assertEquals(0, out[44].toInt())
        // the other notes play, moved
        assertEquals(64, out[47].toInt())
        assertEquals(90, out[48].toInt())
    }

    @Test
    fun aTranspositionMovesTheNotes() {
        val out = MidiEdit.edit(midi(), 1.0, semitones = 2)
        assertEquals(62, out[43].toInt())
        assertEquals(64, out[47].toInt())
        assertEquals(50, out[out.size - 6].toInt())
    }

    @Test
    fun defaultScaleGivesSevenMillimetreStavesOnTabletsAndLessOnPhones() {
        // Galaxy Tab 3 10.1: 1280 × 800, 160 dpi → 7 mm = 44 px.
        assertEquals(61, LayoutSpec.defaultScale(1280, 800, 160))
        // Phone 1080 × 2340 at 420 dpi: 7 mm would be 116 px, capped at 1080 / 14 = 77 px.
        assertEquals(107, LayoutSpec.defaultScale(1080, 2340, 420))
    }

    @Test
    fun barsOverThePageBecomeVerovioMarginsAtTheScale() {
        // at scale 50 one pixel is 2 Verovio units: 120 px at the top, 140 at the bottom
        val o = VerovioOptions.layout(LayoutSpec(width = 1200, height = 1800, scale = 50, marginTop = 120, marginBottom = 140))
        assertEquals(3600, o.getInt("pageHeight"))
        assertEquals(VerovioOptions.layout(LayoutSpec(1200, 1800, 50)).getInt("pageMarginTop") + 240, o.getInt("pageMarginTop"))
        assertEquals(VerovioOptions.layout(LayoutSpec(1200, 1800, 50)).getInt("pageMarginBottom") + 280, o.getInt("pageMarginBottom"))
    }

    @Test(expected = IllegalArgumentException::class)
    fun marginsLargerThanThePageAreRefused() {
        LayoutSpec(width = 800, height = 600, marginTop = 300, marginBottom = 300)
    }

    @Test(expected = IllegalArgumentException::class)
    fun emptyViewportIsRefused() {
        LayoutSpec(width = 0, height = 100)
    }
}
