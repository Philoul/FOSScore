package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The flag of a chord on ledger lines over the staff, its stem up, stands further out than its
 * heads: it is kept with them (Halleluya's scan, 118: an eighth's flag 4.8 spaces over the staff
 * was left out as too far from it, the chord read a quarter and the measure's voices shuffled). A
 * flag as far out with no head of its own kept stays out.
 */
class ScanFlagOverLedgersTest {
    private val space = 20.0

    // a staff 260 to 340; the head's centre, at 200, is 3 spaces over it; the flag's, at 141, 6
    private val staff = BitmapStaff(doubleArrayOf(260.0, 280.0, 300.0, 320.0, 340.0), 50, 390, 40, IntArray(10))
    private val head = InkMask(22, 21).also { m -> for (x in 0 until 22) for (y in 0 until 21) m[x, y] = true }

    /** A flag hanging from the stem's top, a stroke 5 pixels thick going right and down. */
    private val flag = InkMask(18, 44).also { m ->
        for (y in 0 until 44) for (t in 0 until 5) (y * 13 / 44 + t).takeIf { it < 18 }?.let { m[it, y] = true }
    }

    private fun flags(headY: Int): List<String> {
        val model = Golden.model
        assumeTrue(model != null)
        val parent = Blob(1, 100, 120, 139, headY + 20, InkMask(40, headY - 99), stems = listOf(Segment(120, 121, 120, headY + 10, thin = true)))
        val noteHead = Blob(2, 100, headY, 121, headY + 20, head, parent = 0)
        val piece = Blob(2, 122, 120, 139, 163, flag, parent = 0)
        val rules = SymbolRules(listOf(parent, noteHead, piece), listOf(staff), space, 2.0, InkMask(400, 400), model!!)
        val prediction = Prediction(listOf("composite", "noteheadBlack", "flag8thUp"), DoubleArray(3) { 1.0 })
        return rules.symbols(prediction, listOf(1, 2)).map { it.name }.filter { it.startsWith("flag") }
    }

    @Test
    fun aFlagOverItsHeadsOnLedgersIsKept() {
        assertEquals(listOf("flag8thUp"), flags(190))
    }

    @Test
    fun aFlagWhoseHeadIsLeftOutStaysOut() {
        // the head's centre at 140, 6 spaces over the staff, its stem not reaching it
        assertEquals(emptyList<String>(), flags(130))
    }
}
