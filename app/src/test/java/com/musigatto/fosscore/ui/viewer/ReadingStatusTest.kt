package com.musigatto.fosscore.ui.viewer

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingStatusTest {

    /** A companion of an older reader is said to be one: the music shown is not the newest reading. */
    @Test
    fun aCompanionOfAnOlderReaderIsSaidOlder() {
        assertEquals(ReadingStatus.Older, readingStatus(kept = true, current = false, noMusic = false, progress = null))
    }

    /** Being read again, the page read is said, whatever was kept before. */
    @Test
    fun aReadingGoingOnSaysItsPage() {
        assertEquals(ReadingStatus.Reading(3, 7), readingStatus(kept = true, current = false, noMusic = false, progress = Conversion.Reading(3, 7)))
        assertEquals(ReadingStatus.Recognising, readingStatus(kept = false, current = false, noMusic = false, progress = Conversion.Recognising))
    }

    @Test
    fun aCompanionOfThisReaderIsSaidCurrent() {
        assertEquals(ReadingStatus.Current, readingStatus(kept = true, current = true, noMusic = false, progress = null))
    }

    @Test
    fun aPdfNotReadYetIsSaidSo() {
        assertEquals(ReadingStatus.NotRead, readingStatus(kept = false, current = false, noMusic = false, progress = null))
    }

    /** A PDF without music, read by this reader, has nothing to say. */
    @Test
    fun aPdfWithoutMusicSaysNothing() {
        assertNull(readingStatus(kept = false, current = false, noMusic = true, progress = null))
    }

    /** Only an older reading, or one going on, stays on screen; the others are said a moment. */
    @Test
    fun onlyOlderAndReadingStay() {
        assertTrue(ReadingStatus.Older.stays)
        assertTrue(ReadingStatus.Reading(1, 2).stays)
        assertTrue(ReadingStatus.Recognising.stays)
        assertEquals(false, ReadingStatus.Current.stays)
        assertEquals(false, ReadingStatus.NotRead.stays)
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
}
