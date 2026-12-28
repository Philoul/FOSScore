package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A tie's arc the classifier names a time signature's digit is a tie (Halleluya's scan, measure
 * 72: a tie over the staff's top line, 45 x 11 pixels, named an "8", read as no tie). A digit's
 * pieces the staff lines cut it into, flat too, stay digits: the time signature is read from them.
 */
class ScanFlatDigitsTest {
    private val space = 20.0
    private val classes = listOf("timeSig8", "slur", "noteheadBlack")

    private fun names(mask: InkMask, staves: List<BitmapStaff> = emptyList()): List<String> {
        val model = Golden.model
        assumeTrue(model != null)
        val blob = Blob(1, 100, 100, 99 + mask.width, 99 + mask.height, mask)
        val rules = SymbolRules(listOf(blob), staves, space, 3.0, InkMask(800, 400), model!!)
        return rules.predict(listOf(doubleArrayOf(0.58, 0.42, 0.0)), classes).names
    }

    /** A tie's arc, 45 x 11: three pixels thick, its middle 8 rows over its ends. */
    @Test
    fun anArcNamedADigitIsATie() {
        val m = InkMask(45, 11)
        for (x in 0 until 45) {
            val top = (8 * ((x - 22) / 22.0) * ((x - 22) / 22.0)).toInt()
            for (t in 0..2) m[x, top + t] = true
        }
        assertEquals(listOf("slur"), names(m))
    }

    /**
     * The tie of measure 72 as the scan gives it: crossing the staff's top line, given back with
     * the line's stretch under it, a "π" (its top over the line, the line, its legs under it).
     */
    @Test
    fun aTieGivenBackWithTheLineUnderItIsATie() {
        val m = InkMask(45, 11)
        for (x in 9..35) m[x, 0] = true
        for (x in 3..41) m[x, 1] = true
        for (y in 2..4) for (x in 0 until 45) m[x, y] = true // the line
        for (y in 5..10) for (x in (0..6) + (38..44)) m[x, y] = true
        for (x in 7..14) m[x, 5] = true
        for (x in 30..37) m[x, 5] = true
        val staff = BitmapStaff(DoubleArray(5) { 103.0 + 20 * it }, 0, 799, 800, intArrayOf(0))
        assertEquals(listOf("slur"), names(m, listOf(staff)))
    }

    /** A "7"'s bar, cut off its stem by a staff line: straight, a digit still. */
    @Test
    fun aStraightPieceStaysADigit() {
        val m = InkMask(36, 6)
        for (x in 0 until 36) for (y in 0..4) m[x, y] = true
        assertEquals(listOf("timeSig8"), names(m))
    }

    /** An "8"'s piece between two staff lines: two strokes a column, a digit still. */
    @Test
    fun aPieceOfTwoStrokesStaysADigit() {
        val m = InkMask(32, 12)
        for (x in 0 until 32) for (y in listOf(0, 1, 2, 9, 10, 11)) m[x, y] = true
        assertEquals(listOf("timeSig8"), names(m))
    }
}
