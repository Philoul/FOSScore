package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Halleluya, measure 105: an eighth rest on a staff line, cut in two where the line was taken out,
 * its blob and its slanting stroke; the stroke, alone, named a half head. The two joined across the
 * line are a rest, surely; the stroke, a half head with no hole, kept them apart and the rest was
 * read a half note. A piece named a half head with no hole does not keep its join out; a half head
 * with its hole does.
 */
class ScanRestJoinTest {
    private val space = 20.0

    /** The rest's blob: a filled ellipse, 20 by 12. */
    private val blob = InkMask(20, 12).also { m ->
        for (x in 0 until 20) for (y in 0 until 12) {
            val dx = (x - 9.5) / 10.0
            val dy = (y - 5.5) / 6.0
            if (dx * dx + dy * dy <= 1.0) m[x, y] = true
        }
    }

    /** Its stroke: three pixels wide, slanting down left across 7 columns and 24 rows. */
    private val stroke = InkMask(7, 24).also { m ->
        for (y in 0 until 24) {
            val left = 6 - (y * 6) / 23
            for (x in maxOf(0, left - 2)..left) m[x, y] = true
        }
    }

    /** A half head: an elliptic ring, its hole in the middle. */
    private val halfHead = InkMask(7, 24).also { m ->
        for (x in 0 until 7) for (y in 0 until 24) {
            val dx = (x - 3.0) / 3.5
            val dy = (y - 11.5) / 12.0
            val r = dx * dx + dy * dy
            if (r <= 1.0 && r >= 0.35) m[x, y] = true
        }
    }

    private fun selected(lower: InkMask): List<Int> {
        val model = Golden.model
        assumeTrue(model != null)
        val blobs = listOf(
            Blob(1, 100, 100, 119, 111, blob),
            Blob(1, 106, 116, 112, 139, lower),
            Blob(3, 100, 100, 119, 139, InkMask(20, 40), parts = 0 to 1),
        )
        val staff = BitmapStaff(doubleArrayOf(73.0, 93.0, 113.0, 133.0, 153.0), 20, 380, 40, IntArray(10))
        val rules = SymbolRules(blobs, listOf(staff), space, 3.0, InkMask(400, 400), model ?: return emptyList())
        return rules.select(Prediction(listOf("other", "noteheadHalf", "rest8th"), doubleArrayOf(0.41, 1.0, 1.0)))
    }

    @Test
    fun aStrokeNamedAHalfHeadWithNoHoleKeepsNoRestApart() {
        assertEquals(listOf(2), selected(stroke))
    }

    @Test
    fun aHalfHeadWithItsHoleKeepsItsJoinOut() {
        assertEquals(listOf(0, 1), selected(halfHead))
    }
}
