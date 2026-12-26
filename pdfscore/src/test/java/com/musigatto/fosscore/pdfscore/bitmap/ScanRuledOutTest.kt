package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A component the classifier names only what it cannot be (a flag, which only a piece cut from its
 * stem is) is a composite when it has pieces: its pieces are read (Halleluya's scan, measure 76: a
 * chord of two heads on its stem, named a 32nd's flag, then nothing; its heads were lost). With no
 * pieces, it stays nothing.
 */
class ScanRuledOutTest {
    private val space = 20.0
    private val classes = listOf("accidentalDoubleFlat", "composite", "flag32ndDown", "noteheadBlack")
    private val flag = doubleArrayOf(0.0, 0.0, 1.0, 0.0)
    private val head = doubleArrayOf(0.0, 0.0, 0.0, 1.0)

    private fun names(blobs: List<Blob>, scores: List<DoubleArray>): List<String> {
        val model = Golden.model
        assumeTrue(model != null)
        val rules = SymbolRules(blobs, emptyList(), space, 2.0, InkMask(800, 400), model!!)
        return rules.predict(scores, classes).names
    }

    @Test
    fun aChordNamedAFlagIsAComposite() {
        val chord = Blob(1, 100, 100, 128, 194, InkMask(29, 95))
        val upper = Blob(2, 100, 144, 125, 166, InkMask(26, 23), parent = 0)
        val lower = Blob(2, 100, 174, 125, 194, InkMask(26, 21), parent = 0)
        val names = names(listOf(chord, upper, lower), listOf(flag, head, head))
        assertEquals(listOf("composite", "noteheadBlack", "noteheadBlack"), names)
    }

    @Test
    fun aComponentNamedAFlagWithNoPiecesIsNoComposite() {
        val names = names(listOf(Blob(1, 100, 100, 128, 194, InkMask(29, 95))), listOf(flag))
        assertEquals(listOf("accidentalDoubleFlat"), names)
    }
}
