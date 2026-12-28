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

/**
 * A tuplet of ten takes the time of eight of its notes, or of six (a dotted beat's): the number
 * does not say which, the measure does (Halleluya, measure 105: ten sixteenths over a dotted
 * quarter, read in the time of eight, the left hand an eighth too long).
 */
class TupletNormalTest {
    private val threeFour = TimeSignature(3, 4)

    private fun note(x: Double, onset: Fraction, duration: Duration) = PlacedEvent(
        Chord(listOf(Pitch(0, 4)), duration, Stem.UP, onset, 1),
        Box(x, 0.0, x + 5.0, 5.0),
    )

    private fun staff(events: List<PlacedEvent>) =
        MeasureStaff(StaffBox(1, 0.0, 400.0, 0.0, 20.0, 5.0, 10.0), Clef(Clef.Sign.F, 4), Key(0), threeFour, emptyList(), events)

    private fun measure(tuplet: Fraction): ScoreMeasure {
        val sixteenth = Duration(NoteType.SIXTEENTH, tuplet = tuplet)
        val ten = (0 until 10).map { note(100.0 + 10 * it, sixteenth.length * Fraction.of(it.toLong()), sixteenth) }
        val after = note(220.0, sixteenth.length * Fraction.of(10), Duration(NoteType.QUARTER, dots = 1))
        return ScoreMeasure(1, 0, true, true, listOf(staff(ten + after)))
    }

    @Test
    fun aTupletTakesTheTimeThatFillsItsMeasure() {
        val read = ScoreReader.tupletNormals(listOf(measure(Fraction.of(8, 10)))).single().staves[0].events
        assertEquals(List(10) { Fraction.of(6, 10) } + Fraction.of(1), read.map { it.event.duration.tuplet })
        assertEquals((0 until 10).map { Fraction.of(3L * it, 80) } + Fraction.of(3, 8), read.map { it.event.onset })
    }

    @Test
    fun aTupletThatFillsItsMeasureKeepsItsTime() {
        val filling = measure(Fraction.of(6, 10))
        assertEquals(filling, ScoreReader.tupletNormals(listOf(filling)).single())
    }
}
