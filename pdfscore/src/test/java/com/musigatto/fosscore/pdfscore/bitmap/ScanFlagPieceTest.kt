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
    private val classes = listOf("accidentalDoubleFlat", "composite", "flag8thDown", "flag8thUp", "noteheadBlack", "noteheadHalf", "noteheadParenthesisRight")
    private val composite = doubleArrayOf(0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 0.0)
    private val head = doubleArrayOf(0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0)
    private val half = doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0)
    private val parenthesis = doubleArrayOf(0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 1.0)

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

    /** A stroke [thick] pixels wide from the top right corner of a [w] x [h] mask to its bottom left. */
    private fun stroke(w: Int, h: Int, thick: Int) = InkMask(w, h).also { m ->
        for (y in 0 until h) {
            val x = (w - thick) * (h - 1 - y) / (h - 1)
            for (dx in 0 until thick) m[x + dx, y] = true
        }
    }

    /** An oval ring, a half head, [w] x [h]. */
    private fun ring(w: Int, h: Int) = InkMask(w, h).also { m ->
        for (y in 0 until h) for (x in 0 until w) {
            val u = (x - (w - 1) / 2.0) / (w / 2.0)
            val v = (y - (h - 1) / 2.0) / (h / 2.0)
            val r = u * u + v * v
            m[x, y] = r <= 1.0 && r >= 0.45
        }
    }

    /**
     * A flag's piece a staff line cut, named a half head: no hole, it is a stroke (Halleluya's scan,
     * measure 98: the right hand's second chord, its flag a half note under it, played a quarter).
     */
    @Test
    fun aSolidPieceNamedAHalfHeadBesideAStemIsItsFlag() {
        val note = Blob(1, 100, 100, 128, 184, InkMask(29, 85), stems = listOf(Segment(100, 102, 100, 184, true)))
        val noteHead = Blob(2, 100, 100, 127, 122, InkMask(28, 23), parent = 0)
        val piece = Blob(2, 109, 140, 125, 158, stroke(17, 19, 5), parent = 0)
        val names = names(listOf(note, noteHead, piece), listOf(composite, head, half))
        assertEquals(listOf("composite", "noteheadBlack", "flag8thDown"), names)
    }

    @Test
    fun aHollowHalfHeadOnAStemStaysAHead() {
        val note = Blob(1, 100, 100, 128, 184, InkMask(29, 85), stems = listOf(Segment(100, 102, 100, 184, true)))
        val noteHead = Blob(2, 100, 100, 127, 122, InkMask(28, 23), parent = 0)
        val piece = Blob(2, 102, 124, 127, 144, ring(26, 21), parent = 0)
        val names = names(listOf(note, noteHead, piece), listOf(composite, head, half))
        assertEquals(listOf("composite", "noteheadBlack", "noteheadHalf"), names)
    }

    /**
     * A chord's half heads stacked at the top of a stem down its left side: the top one, its outline
     * cut open by a staff line, has no hole but is no flag, a flag being at the stem's free end
     * (Mistral gagnant's scan, measures 28, 48 and 77: arpeggiated half chords read as one head).
     */
    @Test
    fun anOpenHalfHeadOverAChordOnAStemDownStaysAHead() {
        val chord = Blob(1, 100, 100, 128, 200, InkMask(29, 101), stems = listOf(Segment(100, 102, 100, 200, true)))
        val open = ring(28, 21).also { m -> for (y in 0 until 4) for (x in 0 until 28) m[x, y] = false }
        val top = Blob(2, 100, 100, 127, 120, open, parent = 0)
        val middle = Blob(2, 100, 121, 127, 141, ring(28, 21), parent = 0)
        val bottom = Blob(2, 100, 142, 127, 162, ring(28, 21), parent = 0)
        val names = names(listOf(chord, top, middle, bottom), listOf(composite, half, half, half))
        assertEquals(listOf("composite", "noteheadHalf", "noteheadHalf", "noteheadHalf"), names)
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
