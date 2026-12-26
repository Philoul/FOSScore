package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A head on four ledger lines over the staff, its stem down into it, is a note of the staff
 * (Halleluya's scan, measures 75 and 76: the top of a run and the next measure's first note, past
 * 4.5 spaces over the staff, were left out as too far from it). A head as far out, on no stem
 * reaching the staff, stays out.
 */
class ScanHighNotesTest {
    private val space = 20.0

    // a staff 260 to 340; the head's centre, at 150, is 5.5 spaces over it
    private val staff = BitmapStaff(doubleArrayOf(260.0, 280.0, 300.0, 320.0, 340.0), 50, 390, 40, IntArray(10))
    private val head = InkMask(22, 21)

    private fun kept(parent: Blob): Boolean {
        val model = Golden.model
        assumeTrue(model != null)
        val piece = Blob(2, 100, 140, 121, 160, head, parent = 0)
        val rules = SymbolRules(listOf(parent, piece), listOf(staff), space, 2.0, InkMask(400, 400), model!!)
        val prediction = Prediction(listOf("composite", "noteheadBlack"), DoubleArray(2) { 1.0 })
        return rules.symbols(prediction, listOf(1)).any { it.blob == 1 }
    }

    @Test
    fun aHeadOnItsStemDownIntoTheStaffIsKept() {
        val parent = Blob(1, 100, 140, 121, 330, InkMask(22, 191), stems = listOf(Segment(120, 121, 150, 330, thin = true)))
        assertEquals(true, kept(parent))
    }

    @Test
    fun aHeadAsFarOutOnAStemNotReachingTheStaffIsLeftOut() {
        val parent = Blob(1, 100, 100, 121, 160, InkMask(22, 61), stems = listOf(Segment(120, 121, 100, 150, thin = true)))
        assertEquals(false, kept(parent))
    }
}
