package com.musigatto.fosscore.pdfscore

import org.junit.Assert.assertEquals
import org.junit.Test

class ChordFitTest {
    // pitch classes: C 0, Db 1, D 2, Eb 3, E 4, F 5, Gb 6, G 7, Ab 8, A 9, Bb 10, B 11
    private fun sounding(vararg notes: Pair<Int, Double>) = notes.toList()

    private fun read(text: String) = ChordSymbols.parse(text)!!

    /** A flat the text reader missed (Ebm7 read "Em7"): the notes under it are Eb minor's. */
    @Test
    fun aFlatMissedIsPutBackByTheNotes() {
        val notes = sounding(3 to 1.0, 6 to 1.0, 10 to 1.0, 1 to 0.5, 3 to 0.5)
        assertEquals("Ebm7", ChordFit.choose(read("Em7"), notes).let { "${it.step}${if (it.alter == -1) "b" else ""}${it.written}" })
    }

    /** A raised 7 the text reader did not see at all (Bbm7 read "Bbm"): the Ab under it says it. */
    @Test
    fun aSeventhMissedIsPutBackByTheNotes() {
        val notes = sounding(10 to 1.0, 1 to 1.0, 5 to 1.0, 8 to 1.0)
        assertEquals("m7", ChordFit.choose(read("Bbm"), notes).written)
    }

    /** A chord read right stays as read: a passing note of the melody changes nothing. */
    @Test
    fun aChordReadRightStays() {
        val notes = sounding(1 to 2.0, 5 to 2.0, 8 to 2.0, 3 to 0.25)
        assertEquals(read("Db"), ChordFit.choose(read("Db"), notes))
        // with no notes to tell, it stays as read too
        assertEquals(read("Em7"), ChordFit.choose(read("Em7"), emptyList()))
    }

    /**
     * A flat is put back only where the key has one (in Db major, E may be Eb, C is never Cb:
     * Cm7(b5) became "Cbm7b5"), and a 7 only when it is clearly heard (an Ab with a Gb passing
     * by became "Ab7"; J'ai encore rêvé d'elle, 2026-12-04).
     */
    @Test
    fun aFlatComesFromTheKeyAndASeventhFromWhatIsClearlyHeard() {
        val dbMajor = com.musigatto.fosscore.pdfscore.music.Key(-5)
        val halfDiminished = sounding(0 to 1.0, 3 to 1.0, 6 to 1.0, 10 to 1.0, 11 to 0.6)
        assertEquals(read("Cm7b5"), ChordFit.choose(read("Cm7b5"), halfDiminished, dbMajor))
        val ab = sounding(8 to 2.0, 0 to 2.0, 3 to 2.0, 6 to 0.5)
        assertEquals(read("Ab"), ChordFit.choose(read("Ab"), ab, dbMajor))
        // in that key, the E read is an Eb
        assertEquals(-1, ChordFit.choose(read("Em7"), sounding(3 to 1.0, 6 to 1.0, 10 to 1.0, 1 to 1.0), dbMajor).alter)
    }

    /** A sus whose raised number was not read ("Gsus" for Gsus2, Né en 17 à Leidenstadt): the notes say which. */
    @Test
    fun aSusIsTheOneItsNotesSay() {
        assertEquals("sus2", ChordFit.choose(read("Gsus"), sounding(7 to 2.0, 9 to 1.0, 2 to 1.0)).written)
        assertEquals("sus", ChordFit.choose(read("Gsus"), sounding(7 to 2.0, 0 to 1.0, 2 to 1.0)).written)
    }

    /** The notes of a chord as written, a sus or an altered fifth included. */
    @Test
    fun aChordsNotesAreWhatItsTextSays() {
        assertEquals(setOf(8, 1, 3, 6), ChordFit.tones(read("Ab7sus")))
        assertEquals(setOf(0, 3, 6, 10), ChordFit.tones(read("Cm7(b5)")))
        assertEquals(setOf(10, 2, 6, 8), ChordFit.tones(read("Bb7#5")))
        assertEquals(setOf(6, 10, 1, 8), ChordFit.tones(read("Gb/Ab")))
    }
}
