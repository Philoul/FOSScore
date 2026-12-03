package com.musigatto.fosscore.ui.viewer

import com.musigatto.fosscore.musicxml.Onset
import org.junit.Assert.assertEquals
import org.junit.Test

class MusicSwapTest {

    private fun note(measure: Int, event: Int = 0) = "fosscore-note-$measure-0-$event-0"

    // a bar of four quarters per measure written, played in [order] (a repeat plays one again)
    private fun played(order: List<Int>, quarters: Double = 4.0): PlayedBars {
        val starts = order.indices.map { it * quarters }
        val onsets = order.flatMapIndexed { i, m -> listOf(Onset(i * quarters, listOf(note(m, 0))), Onset(i * quarters + 2, listOf(note(m, 1)))) }
        return PlayedBars.of(starts, onsets, order.size * quarters)
    }

    @Test
    fun theSameMusicReadAgainGoesOnWhereItIs() {
        val bars = played(listOf(0, 1, 2, 3))
        assertEquals(9.5, swappedPosition(9.5, bars, bars), 1e-9)
    }

    @Test
    fun aMeasureReadMoreBeforeMovesTheMusicByIt() {
        // the new reading found a measure the old one missed (a pickup): the music stays in its measure
        val old = played(listOf(0, 1, 2))
        val new = played(listOf(0, 1, 2, 3)).let { b -> b.copy(ranks = listOf(9, 0, 1, 2)) }
        assertEquals(9.5, swappedPosition(5.5, old, new), 1e-9)
    }

    @Test
    fun aRepeatReadNowPlaysTheSameMeasureTheSameTime() {
        // old: 0 1 2 3; new: 0 1 0 1 2 3 (a repeat read). In measure 2 of the old: measure 2 of the new
        val old = played(listOf(0, 1, 2, 3))
        val new = played(listOf(0, 1, 0, 1, 2, 3))
        assertEquals(17.0, swappedPosition(9.0, old, new), 1e-9)
        // the second time through measure 1 of the old (none): its last time in the new
        val repeated = played(listOf(0, 1, 0, 1, 2))
        assertEquals(4.5, swappedPosition(12.5, repeated, played(listOf(0, 1, 2))), 1e-9)
    }

    @Test
    fun aMeasureShorterNowKeepsTheMusicInIt() {
        val old = played(listOf(0, 1, 2), quarters = 4.0)
        val new = played(listOf(0, 1, 2), quarters = 3.0)
        // three quarters and a half into measure 1: the end of measure 1 of the new, not measure 2
        val at = swappedPosition(7.5, old, new)
        assert(at >= 3.0 && at < 6.0) { "at $at" }
    }

    @Test
    fun aBarWithoutNotesTakesTheMeasureAfterTheOneBefore() {
        val onsets = listOf(Onset(0.0, listOf(note(0))), Onset(8.0, listOf(note(2))))
        val bars = PlayedBars.of(listOf(0.0, 4.0, 8.0), onsets, 12.0)
        assertEquals(listOf(0, 1, 2), bars.ranks)
    }

    @Test
    fun whereTheNewReadingEndsIsWhereItsMusicIsPlayedTo() {
        val partial = played(listOf(0, 1))
        // in its last measure, or past it: not covered ahead
        assertEquals(true, partial.coversAhead(2.0, margin = 4.0))
        assertEquals(false, partial.coversAhead(5.0, margin = 4.0))
    }
}

class PartStepTest {
    @Test
    fun aPartReadIsPlayedUpToNearItsEndThenTheWholeOneOrTheMusicWaits() {
        assertEquals(PartStep.GO_ON, partStep(10.0, partEnd = null, whole = false))
        assertEquals(PartStep.GO_ON, partStep(10.0, partEnd = 20.0, whole = true))
        // near the end of the pages read: back to the whole older reading, never silence
        assertEquals(PartStep.BACK_TO_WHOLE, partStep(17.0, partEnd = 20.0, whole = true))
        // no older reading: the music waits for the next pages
        assertEquals(PartStep.WAIT, partStep(17.0, partEnd = 20.0, whole = false))
        assertEquals(PartStep.WAIT, partStep(25.0, partEnd = 20.0, whole = false))
    }
}
