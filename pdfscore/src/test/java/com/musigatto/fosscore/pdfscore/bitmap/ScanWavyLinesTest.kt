package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * An arpeggio's wavy line, on a scan, is a tall narrow blob the classifier has no class for: it
 * named Halleluya's (measures 6, 9, 11...) "other" or "composite", not a quarter rest as Mistral
 * gagnant's, and no chord was rolled. A blob that is one stroke per row swaying left and right
 * again and again is the wavy line; a quarter rest, a zigzag too, turns only two or three times.
 */
class ScanWavyLinesTest {
    private val space = 20.0

    /** A blob [height] rows tall whose row [y] is inked from [centre] (y) - 2 to + 2. */
    private fun blob(height: Int, width: Int, centre: (Int) -> Double): Blob {
        val mask = InkMask(width, height)
        for (y in 0 until height) {
            val c = centre(y).roundToInt()
            for (x in c - 2..c + 2) if (x in 0 until width) mask[x, y] = true
        }
        return Blob(1, 300, 400, 300 + width - 1, 400 + height - 1, mask)
    }

    // swaying 3 pixels each way, a wave every 18 rows (Halleluya's, at 300 dpi)
    private val wave = blob(75, 10) { y -> 5 + 3 * sin(y * 2 * Math.PI / 18) }
    // Halleluya's own: from the middle of a sway, 2 pixels each way (a tenth of a space)
    private val shallow = blob(75, 10) { y -> 5 + 2 * sin(y * 2 * Math.PI / 18) }
    private val bar = blob(75, 10) { 5.0 }
    // a quarter rest: right, left, right, then its hook
    private val rest = blob(60, 16) { y -> listOf(4.0, 11.0, 4.0, 11.0, 6.0)[minOf(y / 13, 4)] + (y % 13) * 0.0 }

    private fun rules(blobs: List<Blob>): SymbolRules? {
        val model = Golden.model
        assumeTrue(model != null)
        // a staff from 400 to 480, the blobs on it
        val staff = BitmapStaff(doubleArrayOf(400.0, 420.0, 440.0, 460.0, 480.0), 100, 700, 40, IntArray(16))
        return model?.let { SymbolRules(blobs, listOf(staff), space, 2.0, InkMask(800, 800), it) }
    }

    @Test
    fun aStrokeSwayingAgainAndAgainIsAWavyLine() {
        val rules = rules(listOf(wave, bar, rest)) ?: return
        assertTrue(rules.isWavyLine(wave))
        assertTrue(rules.isWavyLine(shallow))
        assertFalse(rules.isWavyLine(bar))
        assertFalse(rules.isWavyLine(rest))
    }

    @Test
    fun aWavyLineIsAnArpeggioWhateverItIsNamed() {
        val rules = rules(listOf(wave)) ?: return
        for (name in listOf("other", "composite")) {
            val symbols = rules.symbols(Prediction(listOf(name), doubleArrayOf(0.4)), if (name == "composite") emptyList() else listOf(0))
            assertEquals(listOf("wiggleArpeggiatoUp"), symbols.map { it.name })
        }
    }
}
