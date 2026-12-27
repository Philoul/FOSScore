package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Halleluya, measure 94: the chord after an arpeggio (a head on a ledger line over a second, all
 * on one stem) was named a treble clef with an "8" under it, and the notes after it read an octave
 * and more off. A clef's straight strokes are short: a component named a clef with a stem over
 * most of its height and a head among its pieces is a chord, read by its pieces.
 */
class ScanStemmedClefTest {
    private val space = 20.0
    private val classes = listOf("composite", "gClef", "gClef8vb", "noteheadBlack")
    private val clef8vb = doubleArrayOf(0.0, 0.0, 1.0, 0.0)
    private val clef = doubleArrayOf(0.0, 1.0, 0.0, 0.0)
    private val head = doubleArrayOf(0.0, 0.0, 0.0, 1.0)

    private fun names(blobs: List<Blob>, scores: List<DoubleArray>): List<String> {
        val model = Golden.model
        assumeTrue(model != null)
        val rules = SymbolRules(blobs, emptyList(), space, 3.0, InkMask(400, 400), model!!)
        return rules.predict(scores, classes).names
    }

    @Test
    fun aClefOnAStemAsTallAsItWithAHeadIsAChord() {
        val chord = Blob(1, 100, 100, 152, 231, InkMask(53, 132), stems = listOf(Segment(125, 127, 109, 231, thin = true)))
        val top = Blob(2, 125, 100, 152, 120, InkMask(28, 21), parent = 0)
        assertEquals(listOf("composite", "noteheadBlack"), names(listOf(chord, top), listOf(clef8vb, head)))
    }

    @Test
    fun aClefWithShortStrokesStaysAClef() {
        val stems = listOf(Segment(107, 107, 169, 208, thin = true), Segment(127, 128, 116, 165, thin = true))
        val gClef = Blob(1, 100, 100, 158, 251, InkMask(59, 152), stems = stems)
        val whole = Blob(2, 100, 100, 158, 251, InkMask(59, 152), parent = 0)
        assertEquals(listOf("gClef", "gClef"), names(listOf(gClef, whole), listOf(clef, clef)))
    }

    @Test
    fun aClefOnATallStemWithNoHeadStaysAClef() {
        val stems = listOf(Segment(125, 127, 109, 231, thin = true))
        val gClef = Blob(1, 100, 100, 152, 231, InkMask(53, 132), stems = stems)
        val whole = Blob(2, 100, 100, 152, 231, InkMask(53, 132), parent = 0)
        assertEquals(listOf("gClef8vb", "gClef8vb"), names(listOf(gClef, whole), listOf(clef8vb, clef8vb)))
    }
}
