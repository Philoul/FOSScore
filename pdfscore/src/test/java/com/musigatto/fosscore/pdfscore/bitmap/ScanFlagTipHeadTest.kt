package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Halleluya, measure 97: an eighth chord's low head sits right over its stem's flag, whose curl
 * comes up to touch it; once the stem is taken out, the head and the flag are one piece, named a
 * flag. Counted on that piece, a column crossed the head and the flag: two hooks, a sixteenth, and
 * the chord lost the head. A head-wide block at a flag's tip is a head of its own, and the hooks
 * are counted on the flag without it.
 */
class ScanFlagTipHeadTest {
    private val space = 20.0

    /** A head [w] x [h] at the top, and under it a flag's stroke from its root low left up to the head's right. */
    private fun headOverFlag(w: Int, h: Int, flag: Int): InkMask {
        val m = InkMask(w, h + flag)
        val cx = (w - 1) / 2.0
        val cy = (h - 1) / 2.0
        for (y in 0 until h) for (x in 0 until w) {
            val dx = (x - cx) / (w / 2.0)
            val dy = (y - cy) / (h / 2.0)
            if (dx * dx + dy * dy <= 1.0) m[x, y] = true
        }
        for (y in h until h + flag) {
            val t = (y - h).toDouble() / (flag - 1)
            val x = ((w - 6) * (1 - t)).toInt()
            for (dx in 0 until 5 + (6 * t).toInt()) if (x + dx < w) m[x + dx, y] = true
        }
        return m
    }

    private fun rules(piece: InkMask): Pair<SymbolRules, List<BitmapSymbol>>? {
        val model = Golden.model ?: return null
        val top = InkMask(29, 22).also { m -> for (x in 0 until 29) for (y in 0 until 22) m[x, y] = true }
        val blobs = listOf(
            Blob(1, 60, 60, 88, 182, InkMask(29, 123), stems = listOf(Segment(60, 62, 70, 182, thin = true))),
            Blob(2, 60, 60, 88, 81, top, parent = 0),
            Blob(2, 60, 118, 60 + piece.width - 1, 118 + piece.height - 1, piece, parent = 0),
        )
        val staff = BitmapStaff(doubleArrayOf(100.0, 120.0, 140.0, 160.0, 180.0), 20, 380, 40, IntArray(10))
        val rules = SymbolRules(blobs, listOf(staff), space, 3.0, InkMask(400, 400), model)
        val prediction = Prediction(listOf("composite", "noteheadBlack", "flag8thDown"), doubleArrayOf(1.0, 1.0, 1.0))
        return rules to rules.symbols(prediction, rules.select(prediction))
    }

    @Test
    fun aHeadAtAFlagsTipIsAHeadAndTheFlagKeepsOneHook() {
        assumeTrue(Golden.model != null)
        val (_, symbols) = rules(headOverFlag(29, 22, 43)) ?: return
        assertEquals(listOf("flag8thDown"), symbols.filter { it.name.startsWith("flag") }.map { it.name })
        val heads = symbols.filter { it.name == "noteheadBlack" }.sortedBy { it.y0 }
        assertEquals(listOf(60, 118), heads.map { it.y0 })
        assertTrue(heads[1].y1 - heads[1].y0 + 1 in 18..23)
        assertEquals(heads[1].y1 + 1, symbols.single { it.name.startsWith("flag") }.y0)
    }

    @Test
    fun aFlagsThinTipIsNoHead() {
        assumeTrue(Golden.model != null)
        val flag = InkMask(29, 65).also { m ->
            for (y in 0 until 65) {
                val x = (23 * (1 - y / 64.0)).toInt()
                for (dx in 0 until 5) m[x + dx, y] = true
            }
        }
        val (_, symbols) = rules(flag) ?: return
        assertEquals(listOf(60), symbols.filter { it.name == "noteheadBlack" }.map { it.y0 })
        assertEquals(listOf("flag8thDown"), symbols.filter { it.name.startsWith("flag") }.map { it.name })
    }
}
