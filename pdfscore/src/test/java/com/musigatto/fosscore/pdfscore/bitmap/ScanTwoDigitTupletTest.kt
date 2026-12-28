package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Halleluya, measure 105: a "10" over a run of ten sixteenths, by their beam, its "1" named text and
 * its "0" a time signature's 3: the run was read in no tuplet. Two digits side by side by a beam
 * are a tuplet's number; the same two far from any beam are not.
 */
class ScanTwoDigitTupletTest {
    private val space = 20.0
    private val staff = BitmapStaff(doubleArrayOf(100.0, 120.0, 140.0, 160.0, 180.0), 50, 590, 40, IntArray(16))

    // the "1" and the "0", across the staff's bottom line
    private val one = Blob(1, 300, 170, 312, 199, InkMask(13, 30))
    private val zero = Blob(1, 316, 171, 339, 198, InkMask(24, 28))

    private fun read(beamY: Int): List<String> {
        val model = Golden.model
        assumeTrue(model != null)
        val blobs = listOf(
            one, zero,
            Blob(1, 200, beamY, 400, beamY + 60, InkMask(201, 61)),
            Blob(2, 200, beamY, 400, beamY + 10, InkMask(201, 11), parent = 2),
        )
        val digits = { b: Blob -> Classified(if (b.x1 - b.x0 < 15) "timeSig1" else "timeSig0", 0.9) }
        val rules = SymbolRules(blobs, listOf(staff), space, 2.0, InkMask(600, 600), model ?: return emptyList(), digits)
        val prediction = Prediction(listOf("text", "timeSig3", "composite", "beam"), doubleArrayOf(0.8, 0.8, 1.0, 1.0))
        return rules.symbols(prediction, rules.select(prediction)).map { it.name }
    }

    @Test
    fun twoDigitsByABeamAreATupletsNumber() {
        assertEquals(listOf("tuplet10"), read(207).filter { it.startsWith("tuplet") || it.startsWith("timeSig") })
    }

    @Test
    fun twoDigitsFarFromABeamAreNoTupletsNumber() {
        assertEquals(emptyList<String>(), read(400).filter { it.startsWith("tuplet") })
    }
}
