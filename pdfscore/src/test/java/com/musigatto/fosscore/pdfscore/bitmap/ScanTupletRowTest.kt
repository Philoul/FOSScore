package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A run on ledger lines carries its tuplets' numbers out with it, far from the staff (Halleluya's
 * scan, measures 102 and 103: "3"s between the staves and under the lower one were left out, and
 * the triplets read as sixteenths). A number is kept by its beamed group; and numbers set level
 * along a sloping beam, the far ones further from it, are kept with the row. A "3" as far out with
 * no group by it is left out.
 */
class ScanTupletRowTest {
    private val space = 20.0

    // a staff 260 to 340; the group under it, 400 to 480: its beam rises from 480 at its left to 440
    private val staff = BitmapStaff(doubleArrayOf(260.0, 280.0, 300.0, 320.0, 340.0), 50, 390, 40, IntArray(10))
    private val group = Blob(1, 100, 400, 299, 480, InkMask(200, 81).also { m ->
        for (x in 0 until 200) {
            val bottom = 80 - x / 5
            for (y in bottom - 9..bottom) m[x, y] = true
        }
    }, stems = (0 until 9).map { k -> Segment(110 + 22 * k, 111 + 22 * k, 300, 470, thin = true) })

    private fun number(cx: Int, y0: Int) = Blob(1, cx - 6, y0, cx + 5, y0 + 17, InkMask(12, 18))

    private fun kept(numbers: List<Blob>, withGroup: Boolean = true): List<Boolean> {
        val model = Golden.model
        assumeTrue(model != null)
        val blobs = (if (withGroup) listOf(group) else emptyList()) + numbers
        val first = if (withGroup) 1 else 0
        val rules = SymbolRules(blobs, listOf(staff), space, 2.0, InkMask(400, 600), model!!, readDigit = { Classified("timeSig3", 0.9) })
        val names = blobs.indices.map { if (it < first) "composite" else "ottava" }
        val symbols = rules.symbols(Prediction(names, DoubleArray(blobs.size) { 1.0 }), (first until blobs.size).toList())
        return (first until blobs.size).map { i -> symbols.any { it.blob == i && it.name == "tuplet3" } }
    }

    @Test
    fun threesInARowUnderASlopingBeamAreKept() {
        // under the beam's left end 7 pixels; at 200, 26; at 270, 40: past a space and a half
        assertEquals(listOf(true, true, true), kept(listOf(number(130, 486), number(200, 486), number(270, 486))))
    }

    @Test
    fun aThreeOutOfTheRowFarFromTheBeamIsLeftOut() {
        assertEquals(listOf(true, false), kept(listOf(number(130, 486), number(270, 520))))
    }

    @Test
    fun aThreeAsFarOutWithNoGroupIsLeftOut() {
        assertEquals(listOf(false), kept(listOf(number(130, 486)), withGroup = false))
    }
}
