package com.musigatto.fosscore.ui.viewer

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingStatusTest {

    /** Read by an older reader is not read, for the user: the music is not the newest reading. */
    @Test
    fun aCompanionOfAnOlderReaderIsNotRead() {
        assertEquals(MusicMark.NotRead, musicMark(kept = true, current = false, noMusic = false, progress = null))
    }

    @Test
    fun aPdfNotReadYetIsNotRead() {
        assertEquals(MusicMark.NotRead, musicMark(kept = false, current = false, noMusic = false, progress = null))
    }

    @Test
    fun aCompanionOfThisReaderIsRead() {
        assertEquals(MusicMark.Read, musicMark(kept = true, current = true, noMusic = false, progress = null))
    }

    /** Being read, the part done shows: the pages read before the one being read, then all once recognised. */
    @Test
    fun aReadingGoingOnShowsThePartDone() {
        assertEquals(MusicMark.Reading(0.25f), musicMark(kept = true, current = false, noMusic = false, progress = Conversion.Reading(2, 4)))
        assertEquals(MusicMark.Reading(1f), musicMark(kept = false, current = false, noMusic = false, progress = Conversion.Recognising))
    }

    /** A PDF without music, read by this reader, has no mark. */
    @Test
    fun aPdfWithoutMusicHasNoMark() {
        assertNull(musicMark(kept = false, current = false, noMusic = true, progress = null))
    }

    /** The music view of an older reading asks for the newest at once: it never waits for the user to leave the tablet. */
    @Test
    fun aReadingAskedHurriedIsHurriedFromItsStart() = runTest {
        val readings = OneAtATime<String, Boolean>()
        val release = CompletableDeferred<Unit>()
        val read = readings.join(this, "pdf", hurried = true) { val hurried = readings.isHurried("pdf"); release.await(); hurried }
        release.complete(Unit)
        assertTrue(read.await())
    }

    /** A new reading of the music view waits for the music heard to stop: playback is never cut. */
    @Test
    fun theMusicViewOpensAgainOnlyOnceTheMusicStops() {
        assertEquals(false, musicViewReopens(newReading = true, state = PlayState.PLAYING))
        assertEquals(false, musicViewReopens(newReading = true, state = PlayState.PAUSED))
        assertEquals(true, musicViewReopens(newReading = true, state = PlayState.STOPPED))
        assertEquals(false, musicViewReopens(newReading = false, state = PlayState.STOPPED))
    }

    /**
     * The music view chosen on a PDF not read yet reads it at once, its pages shown as they are
     * read (2026-12-06: only one read by an older reader was, the view stayed the PDF meanwhile).
     */
    @Test
    fun theMusicViewChosenReadsTheMusicNotReadYet() {
        assertEquals(true, musicToRead(current = false, noMusic = false))
        assertEquals(false, musicToRead(current = true, noMusic = false))
        assertEquals(false, musicToRead(current = false, noMusic = true))
    }

    @Test
    fun theNoteOfAReadingShowsInTheBandOrTheEmptyCornerNeverUnderTheAnnotationBar() {
        assertEquals(MarkPlace.BAND, readingMarkPlace(barsShown = true, editing = false, loupe = false))
        assertEquals(MarkPlace.CORNER, readingMarkPlace(barsShown = false, editing = false, loupe = false))
        assertEquals(MarkPlace.NONE, readingMarkPlace(barsShown = true, editing = true, loupe = false))
        assertEquals(MarkPlace.NONE, readingMarkPlace(barsShown = false, editing = true, loupe = false))
        assertEquals(MarkPlace.NONE, readingMarkPlace(barsShown = true, editing = false, loupe = true))
    }
}
