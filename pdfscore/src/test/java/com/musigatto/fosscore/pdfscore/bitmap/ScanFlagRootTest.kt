package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Halleluya, measure 95: a low eighth under three ledger lines, its stem up; erasing a ledger line
 * cut its flag, the tail apart from the root left against the stem's end, which the classifier
 * named nothing: the note was read a quarter. A piece named nothing beside a stem, starting at the
 * stem's end with the head at the other end, is the flag's root; lower down the stem it stays
 * nothing.
 */
class ScanFlagRootTest {
    private val space = 20.0
    private val classes = listOf("composite", "noteheadBlack", "other")
    private val composite = doubleArrayOf(1.0, 0.0, 0.0)
    private val head = doubleArrayOf(0.0, 1.0, 0.0)
    private val other = doubleArrayOf(0.0, 0.0, 1.0)

    /** A flag's root: from the stem's side at the top, widening right and down, [w] x [h]. */
    private fun root(w: Int, h: Int) = InkMask(w, h).also { m ->
        for (y in 0 until h) for (x in 0 until minOf(w, 3 + y * w / h)) m[x, y] = true
    }

    private fun names(pieceTop: Int): List<String> {
        val model = Golden.model
        assumeTrue(model != null)
        // the head at the bottom, the stem up its right side from 100 to 171
        val note = Blob(1, 100, 100, 138, 182, InkMask(39, 83), stems = listOf(Segment(127, 129, 100, 171, true)))
        val noteHead = Blob(2, 100, 160, 129, 182, InkMask(30, 23), parent = 0)
        val piece = Blob(2, 127, pieceTop, 138, pieceTop + 18, root(12, 19), parent = 0)
        val rules = SymbolRules(listOf(note, noteHead, piece), emptyList(), space, 3.0, InkMask(800, 400), model!!)
        return rules.predict(listOf(composite, head, other), classes).names
    }

    @Test
    fun aPieceNamedNothingAtAStemsEndIsItsFlag() {
        assertEquals(listOf("composite", "noteheadBlack", "flag8thUp"), names(108))
    }

    @Test
    fun aPieceNamedNothingDownTheStemStaysNothing() {
        assertEquals(listOf("composite", "noteheadBlack", "other"), names(125))
    }
}
