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

    /** The piece over five stems a flat beam is, scored 0.81 a slur and 0.19 a beam. */
    private fun namedSlur(mask: InkMask): String {
        val model = Golden.model
        assumeTrue(model != null)
        val stems = (0 until 5).map { k -> 100 + 90 * k }.map { x -> Segment(x, x + 1, 30, 100, thin = true) }
        val parent = Blob(1, 90, 30, 109 + mask.width, 109 + mask.height, InkMask(mask.width + 20, mask.height + 80), stems = stems)
        val piece = Blob(2, 100, 100, 99 + mask.width, 99 + mask.height, mask, parent = 0)
        val rules = SymbolRules(listOf(parent, piece), emptyList(), space, 2.0, InkMask(800, 400), model!!)
        val classes = listOf("slur", "composite", "beam", "noteheadBlack")
        return rules.predict(listOf(doubleArrayOf(0.0, 1.0, 0.0, 0.0), doubleArrayOf(0.81, 0.0, 0.19, 0.0)), classes).names[1]
    }

    /**
     * A beam under five chords with a triplet's bracket hooks touching it under its middle, named a
     * slur (Halleluya's scan, 117: the main beam of an eighth, three sixteenths and an eighth, 33
     * pixels tall with the hooks, named a slur: the first and last chords read quarters, the three
     * eighths).
     */
    @Test
    fun aBeamWithABracketsHooksNamedASlurIsABeam() {
        val m = InkMask(362, 33)
        for (x in 0 until 362) for (y in 0 until 10) m[x, y] = true
        for (x in listOf(90, 270)) for (y in 10 until 33) for (dx in 0 until 2) m[x + dx, y] = true
        assertEquals("beam", namedSlur(m))
    }

    /** A slur's thin arc over those stems stays a slur. */
    @Test
    fun aSlursArcStaysASlur() {
        val m = InkMask(362, 33)
        for (x in 0 until 362) {
            val y = (30 - 120.0 * (x / 361.0) * (1 - x / 361.0)).toInt()
            for (t in 0 until 3) m[x, (y + t).coerceAtMost(32)] = true
        }
        assertEquals("slur", namedSlur(m))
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
