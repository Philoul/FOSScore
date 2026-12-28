package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * An octave sign stands over the highest notes, on ledger lines far over the staff (Halleluya,
 * measures 103 and 113: an "8va" and a "15ma" 6 spaces out): the scan reader left out every symbol
 * more than 4.5 spaces from a staff, and the octave was not played. Out there, an octave sign is
 * kept when its dashed line runs on from it (a lone digit far out is a measure number); and its
 * dashes, read as one line, say how far it goes.
 */
class ScanOctaveLinesTest {
    private val space = 20.0

    // a staff 260 to 340: the sign's centre, at 112, is 7.4 spaces over it
    private val staff = BitmapStaff(doubleArrayOf(260.0, 280.0, 300.0, 320.0, 340.0), 50, 390, 40, IntArray(10))
    private val sign = Blob(1, 100, 100, 117, 125, InkMask(18, 26))
    private val dashes = listOf(140, 165, 190).map { x -> Blob(1, x, 111, x + 12, 114, InkMask(13, 4)) }

    private fun rules(blobs: List<Blob>): SymbolRules? {
        val model = Golden.model
        assumeTrue(model != null)
        return model?.let { SymbolRules(blobs, listOf(staff), space, 2.0, InkMask(400, 400), it) }
    }

    @Test
    fun anOctaveSignFarOverTheStaffIsKeptWithItsDashedLine() {
        val blobs = listOf(sign) + dashes
        val rules = rules(blobs) ?: return
        val prediction = Prediction(listOf("ottava", "other", "other", "other"), DoubleArray(4) { 1.0 })
        val symbols = rules.symbols(prediction, blobs.indices.toList())
        assertTrue(symbols.any { it.blob == 0 })
        val run = rules.octaveDashes(symbols.single { it.blob == 0 }.copy(name = "ottava"))
        assertNotNull(run)
        assertEquals(140, run?.x0)
        assertEquals(202, run?.x1)
    }

    /**
     * A digit with a dashed line after it is an octave sign, never a tuplet's number: the "15" of a
     * "15ma", one blob, read as a 5 was taken for a tuplet's number, and the two octaves were lost.
     */
    @Test
    fun aDigitWithItsDashedLineIsAnOctaveSignAFifteenTwoOctaves() {
        val rules = rules(listOf(sign) + dashes) ?: return
        val digit = BitmapSymbol("ottava", 100, 100, 117, 125, 0.8, 0)
        val reads = { name: String -> { _: Blob -> Classified(name, 0.9) } }
        assertEquals("quindicesima", rules.tupletNumber(digit, reads("timeSig5")).name)
        assertEquals("quindicesima", rules.tupletNumber(digit, reads("timeSig1")).name)
        assertEquals("ottava", rules.tupletNumber(digit, reads("timeSig8")).name)
        assertEquals("ottava", rules.tupletNumber(digit, reads("timeSig3")).name)
        // without its dashes, a 5 is still a tuplet's number
        val alone = rules(listOf(sign)) ?: return
        assertEquals("tuplet5", alone.tupletNumber(digit, reads("timeSig5")).name)
    }

    @Test
    fun aDigitFarOverTheStaffWithNoDashesIsLeftOut() {
        val rules = rules(listOf(sign)) ?: return
        val symbols = rules.symbols(Prediction(listOf("ottava"), doubleArrayOf(1.0)), listOf(0))
        assertTrue(symbols.none { it.blob == 0 })
        assertNull(rules.octaveDashes(BitmapSymbol("ottava", 100, 100, 117, 125, 1.0, 0)))
    }
}
