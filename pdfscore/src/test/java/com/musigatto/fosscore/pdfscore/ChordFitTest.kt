package com.musigatto.fosscore.pdfscore

import com.musigatto.fosscore.pdfscore.music.Chord
import com.musigatto.fosscore.pdfscore.music.Clef
import com.musigatto.fosscore.pdfscore.music.Duration
import com.musigatto.fosscore.pdfscore.music.Fraction
import com.musigatto.fosscore.pdfscore.music.Key
import com.musigatto.fosscore.pdfscore.music.NoteType
import com.musigatto.fosscore.pdfscore.music.Pitch
import com.musigatto.fosscore.pdfscore.music.Rest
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
     * A chord symbol written over the end of a measure is played there, ahead of the barline ("Db"
     * over the last eighth of measure 24, "Cm7(b5)" over the last quarter of 25, J'ai encore rêvé
     * d'elle), even where the notes after the barline are its: it stays where it is written.
     */
    @Test
    fun aChordWrittenBeforeTheBarlineIsPlayedThere() {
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
        assertEquals(listOf(listOf("Ab7", "Db"), emptyList()), early.map { m -> m.staves[0].directions.map { (it as Harmony).chord.text() } })
        assertEquals(95.0, early[0].staves[0].directions.last().x, 0.0)
        val kept = ChordFit.fit(listOf(measure(1, 0.0, ab7, listOf(Harmony(12.0, read("Db")), Harmony(95.0, read("Ab7")))), measure(2, 100.0, db, emptyList())))
        assertEquals(listOf(listOf("Db", "Ab7"), emptyList()), kept.map { m -> m.staves[0].directions.map { (it as Harmony).chord.text() } })
    }

    /**
     * A 7 that is only a mark left by a flat read "P" ("GP?" for Gb, J'ai encore rêvé d'elle,
     * measures 34 and 63, shown Gb7) is weighed like a reading, not like a 7 read: the notes, with
     * no Fb under it, take it away. A 7 read as itself stays.
     */
    @Test
    fun aSeventhGuessedFromAMarkIsWhatTheNotesSay() {
        val gb = sounding(6 to 2.0, 10 to 1.0, 1 to 1.0, 5 to 0.25)
        assertEquals("", ChordFit.choose(read("GP?"), gb, guessedSeven = true).written)
        assertEquals("7", ChordFit.choose(read("Gb7"), gb).written)
    }

    /**
     * A chord symbol is written centred over the note it is played on: it starts on the note nearest
     * its middle, on any staff, even a little right of it ("F7" over the triplet on beat 3 of measure
     * 26 of J'ai encore rêvé d'elle, its middle just short of it, not on the piano's beat 2).
     */
    @Test
    fun aChordStartsOnTheNoteNearestItsMiddle() {
        val g = listOf(Pitch(4, 4))
        val staff = MeasureStaff(
            StaffBox(1, 90.0, 200.0, 100.0, 120.0, 5.0, 95.0), Clef(Clef.Sign.G, 2), Key(-5), TimeSignature(4, 4), emptyList(),
            listOf(0.0, 140.0, 180.0).mapIndexed { i, left ->
                val x = if (i == 0) 100.0 else left
                PlacedEvent(Chord(g, Duration(NoteType.QUARTER), Stem.UP, Fraction.of(i.toLong(), 4), 1), Box(x, 100.0, x + 6, 105.0))
            },
        )
        assertEquals(Fraction.of(1, 2), ChordFit.harmonyOnset(174.0, listOf(staff), Fraction.of(3, 4)))
        assertEquals(Fraction.of(1, 4), ChordFit.harmonyOnset(150.0, listOf(staff), Fraction.of(3, 4)))
        assertEquals(Fraction.ZERO, ChordFit.harmonyOnset(90.0, listOf(staff), Fraction.of(3, 4)))
    }

    /**
     * A chord symbol needs no note of its own: a change written over a note held through it starts
     * where it stands between the notes around it, on the beat nearest it; a measure rest, drawn
     * in the middle of its measure though it starts at its beginning, tells nothing of where a
     * chord over it starts (a chord over a silent staff was moved to the measure's start).
     */
    @Test
    fun aChordWithNoNoteUnderItStartsWhereItStandsInTheMeasure() {
        fun staff(top: Double, events: List<PlacedEvent>) = MeasureStaff(
            StaffBox(1, 90.0, 200.0, top, top + 20, 5.0, 95.0), Clef(Clef.Sign.G, 2), Key(0), TimeSignature(4, 4), emptyList(), events,
        )
        val held = staff(100.0, listOf(PlacedEvent(Chord(listOf(Pitch(4, 4)), Duration(NoteType.WHOLE), Stem.UP, Fraction.ZERO, 1), Box(100.0, 100.0, 106.0, 105.0))))
        val silent = staff(150.0, listOf(PlacedEvent(Rest(Duration(NoteType.WHOLE), Fraction.ZERO, 1, wholeMeasure = true), Box(142.0, 155.0, 150.0, 158.0))))
        // a whole note held, the piano silent: the chord in the middle of the measure is on beat 3
        assertEquals(Fraction.of(1, 2), ChordFit.harmonyOnset(150.0, listOf(held, silent), Fraction.of(1)))
        assertEquals(Fraction.ZERO, ChordFit.harmonyOnset(104.0, listOf(held, silent), Fraction.of(1)))
        // a voice singing quarters over a silent piano: the chord goes on the quarter under it
        val quarters = staff(100.0, listOf(100.0, 125.0, 150.0, 175.0).mapIndexed { i, x ->
            PlacedEvent(Chord(listOf(Pitch(4, 4)), Duration(NoteType.QUARTER), Stem.UP, Fraction.of(i.toLong(), 4), 1), Box(x, 100.0, x + 6, 105.0))
        })
        assertEquals(Fraction.of(1, 2), ChordFit.harmonyOnset(148.0, listOf(quarters, silent), Fraction.of(1)))
        assertEquals(Fraction.of(1, 4), ChordFit.harmonyOnset(127.0, listOf(quarters, silent), Fraction.of(1)))
    }

    /**
     * A chord written well between two beats, over neither, starts on the one whose notes are its
     * own: "F7" between beats 2 and 3 of measure 26 of J'ai encore rêvé d'elle, the piano still
     * playing Cm7(b5) on beat 2 and F7, with its A, from beat 3. A chord over its note stays there.
     */
    @Test
    fun aChordBetweenTwoBeatsStartsOnTheOneItsNotesAreHeard() {
        fun staff(top: Double, events: List<PlacedEvent>) = MeasureStaff(
            StaffBox(1, 90.0, 200.0, top, top + 20, 5.0, 95.0), Clef(Clef.Sign.G, 2), Key(-5), TimeSignature(4, 4), emptyList(), events,
        )
        val voice = staff(100.0, listOf(
            PlacedEvent(Chord(listOf(Pitch(4, 5, -1)), Duration(NoteType.HALF), Stem.DOWN, Fraction.ZERO, 1), Box(100.0, 100.0, 106.0, 105.0)),
            PlacedEvent(Chord(listOf(Pitch(3, 5)), Duration(NoteType.QUARTER), Stem.DOWN, Fraction.of(1, 2), 1), Box(150.0, 100.0, 156.0, 105.0)),
            PlacedEvent(Chord(listOf(Pitch(3, 5)), Duration(NoteType.QUARTER), Stem.DOWN, Fraction.of(3, 4), 1), Box(175.0, 100.0, 181.0, 105.0)),
        ))
        val cm7b5 = listOf(Pitch(0, 4), Pitch(2, 4, -1), Pitch(4, 4, -1), Pitch(6, 4, -1))
        val f7 = listOf(Pitch(3, 4), Pitch(5, 4), Pitch(0, 5), Pitch(2, 5, -1))
        val piano = staff(150.0, listOf(cm7b5, cm7b5, f7, f7).mapIndexed { i, notes ->
            val x = 100.0 + 25 * i
            PlacedEvent(Chord(notes, Duration(NoteType.QUARTER), Stem.UP, Fraction.of(i.toLong(), 4), 1), Box(x, 150.0, x + 6, 160.0))
        })
        val staves = listOf(voice, piano)
        assertEquals(Fraction.of(1, 2), ChordFit.harmonyOnset(140.0, staves, Fraction.of(1), read("F7")))
        // by where it stands alone, it is a little nearer beat 2 (as the rule before it placed it)
        assertEquals(Fraction.of(1, 4), ChordFit.harmonyOnset(140.0, staves, Fraction.of(1)))
        // over beat 2's notes, it is on beat 2 whatever they are
        assertEquals(Fraction.of(1, 4), ChordFit.harmonyOnset(129.0, staves, Fraction.of(1), read("F7")))
        // between the first two eighths of a measure, a passing D then an E of its own: still on
        // beat 1, the notes take no chord off the beat ("Cm7(b5)" moved to the second eighth)
        val eighths = staff(100.0, listOf(1, 2, 0, 4, 2, 0, 1, 2).mapIndexed { i, step ->
            val x = 100.0 + 12.5 * i
            PlacedEvent(Chord(listOf(Pitch(step, 4)), Duration(NoteType.EIGHTH), Stem.UP, Fraction.of(i.toLong(), 8), 1), Box(x, 100.0, x + 6, 105.0))
        })
        assertEquals(Fraction.ZERO, ChordFit.harmonyOnset(107.0, listOf(eighths), Fraction.of(1), read("C")))
    }

    private fun ChordSymbol.text() ="$step${if (alter == -1) "b" else ""}$written"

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
