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

    /**
     * While a PDF is read again, its music view shows the pages read so far, newer than the music
     * kept (2026-12-06: nothing changed in the music view until the whole PDF was read).
     */
    @Test
    fun theMusicViewShowsThePagesReadSoFar() {
        val companion = folder.newFile("abc.musicxml")
        val part = folder.newFile("abc.part-2.musicxml")
        assertEquals(part, viewedFile("/scores/song.pdf", musicView = true, companion = companion, part = part))
        assertEquals(part, viewedFile("/scores/song.pdf", musicView = true, companion = File(folder.root, "none.musicxml"), part = part))
        assertEquals(File("/scores/song.pdf"), viewedFile("/scores/song.pdf", musicView = false, companion = companion, part = part))
        // the part gone (the whole reading kept): its whole music
        assertEquals(companion, viewedFile("/scores/song.pdf", musicView = true, companion = companion, part = File(folder.root, "abc.part-3.musicxml")))
    }

    /** The pages read so far stand for the whole reading: its page is remembered, its places beside it. */
    @Test
    fun thePagesReadSoFarAreOfTheWholeReading() {
        assertEquals(File("/c/abc.musicxml"), wholeReadingOf(File("/c/abc.part-3.musicxml")))
        assertEquals(File("/c/abc.musicxml"), wholeReadingOf(File("/c/abc.musicxml")))
        assertEquals(File("/c/abc.part-3.places"), placesBeside(File("/c/abc.part-3.musicxml")))
        assertEquals(File("/c/abc.places"), placesBeside(File("/c/abc.musicxml")))
    }

    /**
     * The music view opened again on the pages read so far keeps its top bar as it was left: it
     * hid at each page read, and the layout panel could not be reached (Tab 3, 2026-12-06).
     */
    @Test
    fun theTopBarStaysAsLeftWhenTheScoreOpensAgain() {
        assertEquals(true, chromeOnOpen(asked = false, shownBefore = true))
        assertEquals(false, chromeOnOpen(asked = true, shownBefore = false))
        // opened for the first time: as asked
        assertEquals(true, chromeOnOpen(asked = true, shownBefore = null))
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
