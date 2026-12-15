package com.musigatto.fosscore.pdfscore

import com.musigatto.fosscore.pdfscore.music.Chord
import com.musigatto.fosscore.pdfscore.music.Clef
import com.musigatto.fosscore.pdfscore.music.Duration
import com.musigatto.fosscore.pdfscore.music.Fraction
import com.musigatto.fosscore.pdfscore.music.Key
import com.musigatto.fosscore.pdfscore.music.NoteType
import com.musigatto.fosscore.pdfscore.music.Pitch
import com.musigatto.fosscore.pdfscore.music.Stem
import com.musigatto.fosscore.pdfscore.music.TimeSignature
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

    /** A raised 7 the text reader did not see at all (Bbm7 read "Bbm", its 7 left unread): the Ab under it says it. */
    @Test
    fun aSeventhMissedIsPutBackByTheNotes() {
        val notes = sounding(10 to 1.0, 1 to 1.0, 5 to 1.0, 8 to 1.0)
        assertEquals("m7", ChordFit.choose(read("Bbm"), notes, unread = true).written)
    }

    /**
     * A 7 is put back only where a raised mark was left unread after the chord: an "A" read whole
     * stays an A, however much G the melody sings over it (Né en 17 à Leidenstadt, measures 29,
     * 37 and 77: "A" became "A7").
     */
    @Test
    fun noSeventhIsAddedToAChordReadWhole() {
        val notes = sounding(9 to 1.0, 1 to 1.0, 4 to 1.0, 7 to 1.5)
        assertEquals("", ChordFit.choose(read("A"), notes).written)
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

    /**
     * A raised 4 read as a sharp ("A*" for A4, Né en 17 à Leidenstadt, measure 11), its mark left
     * unread: an A with D and E under it is an A4, in D major as anywhere.
     */
    @Test
    fun aRaisedFourReadAsASharpIsTheSusItsNotesSay() {
        val notes = sounding(9 to 2.0, 2 to 1.0, 4 to 1.0)
        val dMajor = com.musigatto.fosscore.pdfscore.music.Key(2)
        val chosen = ChordFit.choose(read("A*"), notes, dMajor, unread = true)
        assertEquals("A 0 4", "${chosen.step} ${chosen.alter} ${chosen.written}")
        // a chord read with no sharp is no sus4 for a mark left unread: its 7 (a D7's raised 7
        // became a sus4 under a G sung over it)
        assertEquals("", ChordFit.choose(read("D"), sounding(2 to 2.0, 7 to 1.0, 9 to 1.0), unread = true).written)
    }

    /**
     * A raised 7 read as a flat ("G’" for G7, Né en 17 à Leidenstadt, measure 56), its mark left
     * unread: the notes say no flat, so the mark is its 7. Left with no mark, the flat just goes.
     */
    @Test
    fun aRaisedSevenReadAsAFlatIsTheSeventhItsNotesSay() {
        val notes = sounding(7 to 1.0, 11 to 0.5, 2 to 2.0, 5 to 0.5, 0 to 1.0)
        val chosen = ChordFit.choose(read("G’"), notes, unread = true)
        assertEquals("G 0 7", "${chosen.step} ${chosen.alter} ${chosen.written}")
        val plain = ChordFit.choose(read("G’"), notes)
        assertEquals("G 0 ", "${plain.step} ${plain.alter} ${plain.written}")
    }

    /**
     * A chord symbol written before the barline of the measure it belongs to ("Db" over the end of
     * measure 24, "Cm7(b5)" over that of 25, J'ai encore rêvé d'elle, 2026-12-04) goes to the
     * measure whose notes are its; one the notes before the barline are, stays.
     */
    @Test
    fun aChordWrittenBeforeItsBarlineGoesWhereItsNotesAre() {
        fun measure(rank: Int, left: Double, notes: List<Pitch>, chords: List<Harmony>) = ScoreMeasure(
            rank, 0, rank == 1, rank == 1,
            listOf(
                MeasureStaff(
                    StaffBox(1, left, left + 100, 100.0, 120.0, 5.0, left + 10), Clef(Clef.Sign.G, 2), Key(-5), TimeSignature(4, 4), emptyList(),
                    listOf(
                        PlacedEvent(Chord(notes, Duration(NoteType.HALF), Stem.UP, Fraction.ZERO, 1), Box(left + 10, 100.0, left + 16, 105.0)),
                        PlacedEvent(Chord(notes, Duration(NoteType.HALF), Stem.UP, Fraction.of(1, 2), 1), Box(left + 55, 100.0, left + 61, 105.0)),
                    ),
                    directions = chords,
                ),
            ),
        )
        // Ab7: Ab C Eb Gb; Db: Db F Ab
        val ab7 = listOf(Pitch(5, 4, -1), Pitch(0, 5), Pitch(2, 5, -1), Pitch(4, 5, -1))
        val db = listOf(Pitch(1, 4, -1), Pitch(3, 4), Pitch(5, 4, -1))
        val early = ChordFit.fit(listOf(measure(1, 0.0, ab7, listOf(Harmony(12.0, read("Ab7")), Harmony(95.0, read("Db")))), measure(2, 100.0, db, emptyList())))
        assertEquals(listOf(listOf("Ab7"), listOf("Db")), early.map { m -> m.staves[0].directions.map { (it as Harmony).chord.text() } })
        assertEquals(100.0, early[1].staves[0].directions.single().x, 0.0)
        // a chord that is the end of its measure's stays there
        val kept = ChordFit.fit(listOf(measure(1, 0.0, ab7, listOf(Harmony(12.0, read("Db")), Harmony(95.0, read("Ab7")))), measure(2, 100.0, db, emptyList())))
        assertEquals(listOf(listOf("Db", "Ab7"), emptyList()), kept.map { m -> m.staves[0].directions.map { (it as Harmony).chord.text() } })
    }

    private fun ChordSymbol.text() = "$step${if (alter == -1) "b" else ""}$written"

    /** The notes of a chord as written, a sus or an altered fifth included. */
    @Test
    fun aChordsNotesAreWhatItsTextSays() {
        assertEquals(setOf(8, 1, 3, 6), ChordFit.tones(read("Ab7sus")))
        // a sus4 written with its 4 alone (Né en 17 à Leidenstadt: "A4" sounded as an A)
        assertEquals(setOf(9, 2, 4), ChordFit.tones(read("A4")))
        assertEquals(setOf(0, 3, 6, 10), ChordFit.tones(read("Cm7(b5)")))
        assertEquals(setOf(10, 2, 6, 8), ChordFit.tones(read("Bb7#5")))
        assertEquals(setOf(6, 10, 1, 8), ChordFit.tones(read("Gb/Ab")))
    }
}
