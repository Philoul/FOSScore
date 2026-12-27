package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A chord's heads stacked on its stem, cut into head-sized pieces, are heads whatever the
 * classifier named them: a rest is never joined to a stem, and a flag is taller than a head
 * (Halleluya's scan, measure 102: a chord's two low heads named a whole rest and a 32nd's flag;
 * the chord lost them and its flag, and the measure ran over into a second voice). A flag under
 * the heads stays a flag.
 */
class ScanStackedHeadsTest {
    private val space = 20.0
    private val classes = listOf("accidentalDoubleFlat", "composite", "flag32ndUp", "flag8thDown", "noteheadBlack", "restWhole")
    private val composite = doubleArrayOf(0.0, 1.0, 0.0, 0.0, 0.0, 0.0)
    private val flag32nd = doubleArrayOf(0.0, 0.0, 1.0, 0.0, 0.0, 0.0)
    private val flag8th = doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0)
    private val head = doubleArrayOf(0.0, 0.0, 0.0, 0.0, 1.0, 0.0)
    private val rest = doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0, 1.0)

    private fun names(blobs: List<Blob>, scores: List<DoubleArray>): List<String> {
        val model = Golden.model
        assumeTrue(model != null)
        val rules = SymbolRules(blobs, emptyList(), space, 2.0, InkMask(800, 400), model!!)
        return rules.predict(scores, classes).names
    }

    /** A head-sized piece of component 0, its top at [y]. */
    private fun piece(y: Int) = Blob(2, 100, y, 127, y + 18, InkMask(28, 19), parent = 0)

    @Test
    fun headSizedPiecesStackedUnderAHeadAreHeads() {
        // a stem down the heads' left side, three heads stacked, then the flag
        val chord = Blob(1, 100, 100, 128, 220, InkMask(29, 121), stems = listOf(Segment(100, 102, 100, 220, true)))
        val flag = Blob(2, 108, 160, 124, 205, InkMask(17, 46), parent = 0)
        val names = names(listOf(chord, piece(100), piece(119), piece(138), flag), listOf(composite, head, rest, flag32nd, flag8th))
        assertEquals(listOf("composite", "noteheadBlack", "noteheadBlack", "noteheadBlack", "flag8thDown"), names)
    }

    @Test
    fun aHeadSizedPieceAwayFromTheHeadsKeepsItsName() {
        val chord = Blob(1, 100, 100, 128, 220, InkMask(29, 121), stems = listOf(Segment(100, 102, 100, 220, true)))
        val names = names(listOf(chord, piece(100), piece(160)), listOf(composite, head, rest))
        assertEquals(listOf("composite", "noteheadBlack", "restWhole"), names)
    }
}
