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

    /**
     * At 100 % the music read from a PDF is as large as the PDF shown on the screen, its staves and
     * notes the PDF's size, and Verovio breaks it into lines (maintainer, 2026-12-07: the PDF's
     * lines and pages kept at 100 % made three lines on a page where 115 % made four; comparing
     * the two is the comparative view's). Larger or smaller, the music goes on from there.
     */
    @Test
    fun theMusicReadFromAPdfIsThePdfsSizeAt100() {
        val look = PdfLook(width = 85.0, height = 120.3, music = 70.0)
        val spec = tablet.spec(ScoreLayout(), parts, look = look)
        // the PDF shown on the whole screen: 800 px for 85 spaces, a space of 9.4 px; Verovio's is
        // 18 px at a scale of 100
        assertEquals(52, spec.scale)
        assertEquals(false, spec.fileBreaks)
        assertEquals(52 * 115 / 100, tablet.spec(ScoreLayout(musicSize = 115), parts, look = look).scale)
        assertEquals(52 * 90 / 100, tablet.spec(ScoreLayout(musicSize = 90), parts, look = look).scale)
        // a score of its own: the screen's own size
        assertEquals(44, tablet.spec(ScoreLayout(), parts).scale)
    }

    /** A PDF's page shorter than the screen's shape: its size as shown whole (by its height). */
    @Test
    fun theSizeOfAPdfShownWholeIsBestFitted() {
        val look = PdfLook(width = 85.0, height = 120.3, music = 110.0)
        val wide = MusicXmlScreen(1280, 800, 1280, 44, 88, 112, twoUp = false)
        // shown whole: 800 px for 120.3 spaces
        assertEquals(36, wide.spec(ScoreLayout(), parts, look = look).scale)
    }
}
