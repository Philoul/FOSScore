package com.musigatto.fosscore.pdfscore

import com.musigatto.fosscore.pdfscore.music.Key
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Where each measure is drawn on the PDF, for the comparative view to stand every barline of its
 * music read under the PDF's (2026-12-06): from its left to its right barline, its staves from the
 * top line of the first to the bottom line of the last, the staves left out of the line aside.
 */
class MeasurePlacesTest {
    private fun staff(n: Int, left: Double, right: Double, top: Double, hidden: Boolean = false) =
        MeasureStaff(StaffBox(n, left, right, top, top + 20.0, 5.0, left + 10.0), null, Key(0), null, emptyList(), emptyList(), hidden = hidden)

    @Test
    fun eachMeasureIsWhereItsStavesAre() {
        val score = ScoreReading(
            listOf(Part(1), Part(2)),
            listOf(
                ScoreMeasure(1, 0, true, true, listOf(staff(1, 40.0, 200.0, 100.0), staff(2, 40.0, 200.0, 140.0), staff(3, 40.0, 200.0, 180.0))),
                // its voice rests on the line: left out, drawn nowhere
                ScoreMeasure(2, 1, true, true, listOf(staff(1, 0.0, 0.0, 0.0, hidden = true), staff(2, 60.0, 300.0, 140.0), staff(3, 60.0, 300.0, 180.0))),
            ),
        )
        assertEquals(
            // its music from its staves' first note or rest
            mapOf(1 to MeasurePlace(0, 40.0, 200.0, 100.0, 200.0, 50.0), 2 to MeasurePlace(1, 60.0, 300.0, 140.0, 200.0, 70.0)),
            score.measurePlaces(),
        )
    }
}
