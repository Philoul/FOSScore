package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Halleluya, measure 94: a chord with a second, one head each side of the stem a step apart; the
 * two heads touch across the stem, and once it is taken out they are one piece two heads wide,
 * which the classifier (heads one by one) named a beam. A beam joins two stems: on the only stem
 * of its component, such a piece is the second's two heads.
 */
class ScanSecondHeadsTest {
    private val space = 20.0
    private val classes = listOf("beam", "composite", "noteheadBlack")

    /** An ellipse [w] x [h] drawn into [m] with its box's corner at [x0], [y0]. */
    private fun ellipse(m: InkMask, x0: Int, y0: Int, w: Int, h: Int) {
        for (y in 0 until h) for (x in 0 until w) {
            val dx = (x - (w - 1) / 2.0) / (w / 2.0)
            val dy = (y - (h - 1) / 2.0) / (h / 2.0)
            if (dx * dx + dy * dy <= 1.0 && x0 + x < m.width && y0 + y < m.height) m[x0 + x, y0 + y] = true
        }
    }

    /** A second: a head left of the stem (at columns 25..27) a step under a head right of it. */
    private fun second(): InkMask = InkMask(53, 32).also { m ->
        ellipse(m, 0, 10, 28, 22)
        ellipse(m, 25, 0, 28, 22)
    }

    private fun read(pieceName: String, stems: List<Segment>): Pair<List<String>, List<BitmapSymbol>>? {
        val model = Golden.model ?: return null
        val blobs = listOf(
            Blob(1, 100, 100, 152, 231, InkMask(53, 132), stems = stems),
            Blob(2, 100, 140, 152, 171, second(), parent = 0),
        )
        val staff = BitmapStaff(doubleArrayOf(140.0, 160.0, 180.0, 200.0, 220.0), 20, 380, 40, IntArray(10))
        val rules = SymbolRules(blobs, listOf(staff), space, 3.0, InkMask(400, 400), model)
        val scores = listOf(doubleArrayOf(0.0, 1.0, 0.0), if (pieceName == "beam") doubleArrayOf(1.0, 0.0, 0.0) else doubleArrayOf(0.0, 0.0, 1.0))
        val prediction = rules.predict(scores, classes)
        return prediction.names to rules.symbols(prediction, rules.select(prediction))
    }

    @Test
    fun aSecondOnItsComponentsOnlyStemIsTwoHeads() {
        assumeTrue(Golden.model != null)
        val (names, symbols) = read("beam", listOf(Segment(125, 127, 109, 231, thin = true))) ?: return
        assertEquals("other", names[1])
        val heads = symbols.filter { it.name == "noteheadBlack" }.sortedBy { it.x0 }
        assertEquals(2, heads.size)
        assertEquals(listOf(100, 128), heads.map { it.x0 })
        assertEquals(listOf(true), listOf(heads[0].centerY > heads[1].centerY))
    }

    @Test
    fun aBeamJoiningTwoStemsStaysABeam() {
        assumeTrue(Golden.model != null)
        val stems = listOf(Segment(125, 127, 109, 231, thin = true), Segment(150, 152, 109, 231, thin = true))
        val (names, _) = read("beam", stems) ?: return
        assertEquals("beam", names[1])
    }
}
