package com.musigatto.fosscore.ui.viewer

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * A PDF whose music is read can be shown as that music, laid out as a MusicXML score
 * (maintainer, 2026-11-20): the viewer then opens its companion.
 */
class ScoreViewTest {
    @get:Rule
    val folder = TemporaryFolder()

    @Test
    fun theMusicXmlViewOfAPdfOpensItsMusicRead() {
        val companion = folder.newFile("abc.musicxml")
        assertEquals(companion, viewedFile("/scores/song.pdf", musicView = true, companion = companion))
        assertEquals(File("/scores/song.pdf"), viewedFile("/scores/song.pdf", musicView = false, companion = companion))
    }

    @Test
    fun withoutItsMusicReadAPdfIsShownAsItself() {
        val missing = File(folder.root, "none.musicxml")
        assertEquals(File("/scores/song.pdf"), viewedFile("/scores/song.pdf", musicView = true, companion = missing))
    }

    @Test
    fun aMusicXmlScoreIsAlwaysItself() {
        val companion = folder.newFile("abc.musicxml")
        assertEquals(File("/scores/song.musicxml"), viewedFile("/scores/song.musicxml", musicView = true, companion = companion))
    }

    /**
     * From the PDF to its MusicXML view (or back), the page shown is the one with the first measure
     * of the page left (maintainer, 2026-12-03): its first note, by measure, staff and place.
     */
    @Test
    fun theViewSwitchedKeepsTheFirstMeasureOfThePage() {
        val ids = listOf("fosscore-note-13-0-0-0", "fosscore-note-12-1-3-0", "fosscore-note-12-0-2-1", "fosscore-note-12-0-2-0", "fosscore-note-9-0-0-0x")
        assertEquals("fosscore-note-12-0-2-0", anchorNote(ids))
    }

    /** Notes of a MusicXML file of its own carry other ids: nothing to keep, the page stays as remembered. */
    @Test
    fun withoutTheIdsOfAReadingNothingIsKept() {
        assertEquals(null, anchorNote(listOf("n1", "note-2")))
        assertEquals(null, anchorNote(emptyList()))
    }
}
