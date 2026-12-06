package com.musigatto.fosscore.ui.viewer

import com.musigatto.fosscore.musicxml.Part
import com.musigatto.fosscore.pdfscore.FollowPlace
import com.musigatto.fosscore.score.MusicXmlScreen
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The MusicXML view of a PDF is laid out like the PDF (maintainer, 2026-11-20): the same lines and
 * pages, the music as large as fills them (2026-12-06) while its pages fit the screen.
 */
class PdfLookTest {

    // an A4 page (595 × 842 pt), staff spaces of 7 pt: two systems of two staves, 60 pt apart
    private fun note(page: Int, top: Double, bottom: Double) = FollowPlace(page, 100.0, top + 7.0, top, bottom, 7.0, 540.0)

    private val places = CompanionPlaces.read(
        CompanionPlaces.write(
            mapOf(0 to PageSize(595.0, 842.0), 1 to PageSize(595.0, 842.0)),
            mapOf(
                "a" to note(0, 100.0, 188.0), "b" to note(0, 400.0, 488.0),
                "c" to note(1, 80.0, 168.0), "d" to note(1, 300.0, 388.0), "e" to note(1, 640.0, 728.0),
            ),
        )
    )

    @Test
    fun aPdfsLookIsMeasuredInStaffSpaces() {
        val look = places.look() ?: error("no look")
        assertEquals(85.0, look.width, 0.01)
        assertEquals(842 / 7.0, look.height, 0.01)
        // the fullest page: from the first system's top line (80) to the last one's bottom line (728)
        assertEquals(648 / 7.0, look.music, 0.01)
    }

    @Test
    fun aPdfWithoutMusicHasNoLook() {
        assertNull(CompanionPlaces.read(CompanionPlaces.write(mapOf(0 to PageSize(595.0, 842.0)), emptyMap())).look())
    }

    private val tablet = MusicXmlScreen(800, 1280, 800, 44, 88, 112, twoUp = false)
    private val parts = listOf(Part("P1", "Piano"))

    @Test
    fun theMusicXmlViewOfAPdfKeepsItsLinesAndPagesAndItsSize() {
        val look = PdfLook(width = 85.0, height = 120.3, music = 70.0)
        val spec = tablet.spec(ScoreLayout(), parts, look = look)
        assertTrue(spec.fileBreaks)
        // the PDF shown on the whole screen: 800 px for 85 spaces, a space of 9.4 px; Verovio's is
        // 18 px at a scale of 100. Laid out, as large as fills the PDF's lines from there
        assertEquals(52, spec.scale)
        assertEquals(52, spec.linesAt)
        // a score of its own is broken to fit the screen, at the screen's own size
        val own = tablet.spec(ScoreLayout(), parts)
        assertEquals(false, own.fileBreaks)
        assertEquals(44, own.scale)
    }

    /**
     * The size laid out from is the PDF's own, not shrunk by an estimate of its pages' height
     * (J'ai encore rêvé d'elle on the Tab 3, 2026-12-06): the pages are measured as Verovio lays
     * them out ([com.musigatto.fosscore.musicxml.LayoutSpec.fitted]).
     */
    @Test
    fun theSizeOfAPdfFullOfMusicIsNotShrunk() {
        // a page full of music, the screen shorter than the PDF's page shape
        val look = PdfLook(width = 85.0, height = 120.3, music = 110.0)
        val wide = MusicXmlScreen(1280, 800, 1280, 44, 88, 112, twoUp = false)
        // shown whole: 800 px for 120.3 spaces
        assertEquals(36, wide.spec(ScoreLayout(), parts, look = look).scale)
    }

    /**
     * The music size goes on from 100 % both ways: larger, fewer measures on a line, smaller, more
     * (2026-12-06: 105 % showed more measures a line than 100 %, the PDF's lines kept down to the
     * smallest size). Only 100 % keeps the PDF's lines, and annotating spaces them out.
     */
    @Test
    fun theMusicSizeGoesOnFromThePdfsLinesBothWays() {
        val look = PdfLook(width = 85.0, height = 120.3, music = 70.0)
        val larger = tablet.spec(ScoreLayout(musicSize = 105), parts, look = look)
        assertEquals(false, larger.fileBreaks)
        assertEquals(52 * 105 / 100, larger.scale)
        assertEquals(52, larger.linesAt)
        val smaller = tablet.spec(ScoreLayout(musicSize = 95), parts, look = look)
        assertEquals(false, smaller.fileBreaks)
        assertEquals(52 * 95 / 100, smaller.scale)
        assertEquals(52, smaller.linesAt)
        assertEquals(false, tablet.spec(ScoreLayout(), parts, annotating = true, look = look).fileBreaks)
        // a score of its own has no lines to fill
        assertEquals(0, tablet.spec(ScoreLayout(), parts).linesAt)
    }
}
