package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A piece cut from a note's stem, beside the stem past its head, is the note's flag whatever the
 * classifier named it: a parenthesis is never joined to a stem (Halleluya's scan, measure 89: the
 * right hand's eighths, their flags named right parentheses, were read as quarters). A
 * parenthesis at its head's height stays one.
 */
class ScanFlagPieceTest {
    private val space = 20.0
    private val classes = listOf("accidentalDoubleFlat", "composite", "flag8thDown", "flag8thUp", "noteheadBlack", "noteheadParenthesisRight")
    private val composite = doubleArrayOf(0.0, 1.0, 0.0, 0.0, 0.0, 0.0)
    private val head = doubleArrayOf(0.0, 0.0, 0.0, 0.0, 1.0, 0.0)
    private val parenthesis = doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0, 1.0)

    private fun names(blobs: List<Blob>, scores: List<DoubleArray>): List<String> {
        val model = Golden.model
        assumeTrue(model != null)
        val rules = SymbolRules(blobs, emptyList(), space, 2.0, InkMask(800, 400), model!!)
        return rules.predict(scores, classes).names
    }

    @Test
    fun aPieceBesideAStemDownPastItsHeadIsItsFlag() {
        // the head at the top, the stem down its left side, the flag's piece 0.7 space right of it
        val note = Blob(1, 100, 100, 128, 184, InkMask(29, 85), stems = listOf(Segment(100, 102, 100, 184, true)))
        val noteHead = Blob(2, 100, 100, 127, 122, InkMask(28, 23), parent = 0)
        val piece = Blob(2, 115, 123, 124, 162, InkMask(10, 40), parent = 0)
        val names = names(listOf(note, noteHead, piece), listOf(composite, head, parenthesis))
        assertEquals(listOf("composite", "noteheadBlack", "flag8thDown"), names)
    }

    @Test
    fun aPieceBesideAStemUpPastItsHeadIsItsFlag() {
        // the head at the bottom, the stem up its right side, the flag's piece right of it
        val note = Blob(1, 100, 100, 140, 184, InkMask(41, 85), stems = listOf(Segment(126, 128, 100, 184, true)))
        val noteHead = Blob(2, 100, 162, 127, 184, InkMask(28, 23), parent = 0)
        val piece = Blob(2, 130, 110, 140, 150, InkMask(11, 41), parent = 0)
        val names = names(listOf(note, noteHead, piece), listOf(composite, head, parenthesis))
        assertEquals(listOf("composite", "noteheadBlack", "flag8thUp"), names)
    }

    @Test
    fun aParenthesisAtItsHeadsHeightStaysOne() {
        val note = Blob(1, 100, 100, 136, 184, InkMask(37, 85), stems = listOf(Segment(100, 102, 100, 184, true)))
        val noteHead = Blob(2, 100, 100, 127, 122, InkMask(28, 23), parent = 0)
        val piece = Blob(2, 130, 98, 136, 124, InkMask(7, 27), parent = 0)
        val names = names(listOf(note, noteHead, piece), listOf(composite, head, parenthesis))
        assertEquals(listOf("composite", "noteheadBlack", "noteheadParenthesisRight"), names)
    }
}
