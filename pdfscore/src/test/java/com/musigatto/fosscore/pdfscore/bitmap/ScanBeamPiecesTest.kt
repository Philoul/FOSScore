package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A beamed group's piece the classifier names a composite is a beam when it is one (Halleluya's
 * scan, measure 75: the main beam of a run of twelve 32nds, cut from its stems, 753 pixels long,
 * named a composite, which no piece can be, then nothing: the run lost its main beam). A piece
 * named a composite that is no beam stays nothing.
 */
class ScanBeamPiecesTest {
    private val space = 20.0
    private val classes = listOf("accidentalDoubleFlat", "composite", "beam", "noteheadBlack")

    private fun names(mask: InkMask, stems: List<Segment>): List<String> {
        val model = Golden.model
        assumeTrue(model != null)
        val parent = Blob(1, 90, 90, 109 + mask.width, 109 + mask.height, InkMask(mask.width + 20, mask.height + 20), stems = stems)
        val piece = Blob(2, 100, 100, 99 + mask.width, 99 + mask.height, mask, parent = 0)
        val rules = SymbolRules(listOf(parent, piece), emptyList(), space, 2.0, InkMask(800, 400), model!!)
        val composite = doubleArrayOf(0.0, 1.0, 0.0, 0.0)
        return rules.predict(listOf(composite, composite), classes).names
    }

    /**
     * A beam rising across twelve notes, a parallelogram 10 pixels thick, 300 long, 60 up, the
     * stems of its group rising from under it to its top edge, every 25 pixels.
     */
    @Test
    fun aLongBeamNamedACompositeIsABeam() {
        val m = InkMask(300, 70)
        for (x in 0 until 300) {
            val top = 60 - x / 5
            for (t in 0 until 10) m[x, top + t] = true
        }
        val stems = (0 until 12).map { k -> 100 + 12 + 25 * k }.map { x -> Segment(x, x + 1, 100 + 60 - (x - 100) / 5, 260, thin = true) }
        assertEquals("beam", names(m, stems)[1])
    }

    /** A blot, round and filled, named a composite, between two stems it does not reach: no beam. */
    @Test
    fun aBlotNamedACompositeIsNoBeam() {
        val m = InkMask(40, 40)
        for (x in 0 until 40) for (y in 0 until 40) if ((x - 19.5) * (x - 19.5) + (y - 19.5) * (y - 19.5) <= 400) m[x, y] = true
        val stems = listOf(Segment(110, 111, 160, 220, thin = true), Segment(128, 129, 160, 220, thin = true))
        assertEquals("accidentalDoubleFlat", names(m, stems)[1])
    }
}
