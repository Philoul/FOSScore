package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * The scan classifier has no tuplet number and names a small italic digit an octave sign, as the
 * "8" of "8va" (Halleluya, measures 102 to 116: every "3" of the sixteenth triplets, the notes
 * under it then an octave off and the triplets read as sixteenths). Such a symbol is read again
 * by the digit classifier: a digit other than 8 is a tuplet's number, an 8 stays an octave sign,
 * and so does what reads as no digit.
 */
class ScanTupletNumbersTest {
    private val space = 20.0

    @Test
    fun aDigitNamedAnOctaveSignIsATupletsNumberButAnEight() {
        val model = Golden.model
        assumeTrue(model != null)
        val blob = Blob(1, 100, 100, 117, 125, InkMask(18, 26))
        val rules = SymbolRules(listOf(blob), emptyList(), space, 2.0, InkMask(400, 400), model!!)
        val sign = BitmapSymbol("ottava", 100, 100, 117, 125, 1.0, 0)
        val reads = { name: String -> { _: Blob -> Classified(name, 0.9) } }
        assertEquals("tuplet3", rules.tupletNumber(sign, reads("timeSig3")).name)
        assertEquals("tuplet5", rules.tupletNumber(sign, reads("timeSig5")).name)
        assertEquals("ottava", rules.tupletNumber(sign, reads("timeSig8")).name)
        assertEquals("ottava", rules.tupletNumber(sign, reads("other")).name)
        // other symbols are not read again
        assertEquals("noteheadBlack", rules.tupletNumber(sign.copy(name = "noteheadBlack"), reads("timeSig3")).name)
    }
}
