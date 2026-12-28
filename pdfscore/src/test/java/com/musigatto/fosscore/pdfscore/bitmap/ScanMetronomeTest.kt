package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * A metronome mark on a scan ("♩. = 56"): a small head on a stem up, out of the staves, then "="
 * and digits. The classifier has no class for it: the note was a head over the staff, the "=" two
 * tenutos, the digits text left out, and the music was played at the default tempo (Halleluya,
 * scan: "♩. = 56" over the first system, "♩. = 50" at measure 102). The note is named a metronome
 * note, its dot a metronome dot, and the digits are read by the digit classifier.
 */
class ScanMetronomeTest {
    private val space = 20.0

    /** The page's ink: a dot of [dotSize] pixels at ([dotX], [dotY]) when it has one. */
    private fun ink(dotX: Int, dotY: Int, dotSize: Int) = InkMask(400, 200).apply {
        for (x in dotX until dotX + dotSize) for (y in dotY until dotY + dotSize) ink[y * width + x] = true
    }

    /** A "0" 22 x 34: an oval ring, its hole from near its top to near its bottom. */
    private fun zero() = InkMask(22, 34).apply {
        for (x in 0 until width) for (y in 0 until height) {
            val outer = sq((x - 10.5) / 10.5) + sq((y - 16.5) / 16.5)
            val inner = sq((x - 10.5) / 6.0) + sq((y - 16.5) / 12.0)
            ink[y * width + x] = outer <= 1.0 && inner > 1.0
        }
    }

    /** A "6" 22 x 34: a round ring in its lower half, a stroke up its left side and over its top. */
    private fun six() = InkMask(22, 34).apply {
        for (x in 0 until width) for (y in 0 until height) {
            val d = sq((x - 10.5) / 10.5) + sq((y - 23.0) / 10.5)
            val ring = d <= 1.0 && sq((x - 10.5) / 5.5) + sq((y - 23.0) / 5.5) > 1.0
            ink[y * width + x] = ring || (x < 5 && y in 2..23) || (y < 4 && x < 18)
        }
    }

    private fun sq(v: Double) = v * v

    /**
     * A mark: the note (a stem up from x 117 to y 40, a head [headHeight] tall at 100..117 x 82..),
     * "=" from x 142, two digits from x 183. The pieces are, in order: the note's component, its
     * head, the two strokes of "=", the two digits, the second one [second].
     */
    private fun mark(headHeight: Int, equals: Boolean = true, second: InkMask = InkMask(21, 35)): List<Blob> {
        val headTop = 96 - headHeight
        val note = Blob(1, 100, 40, 117, 96, InkMask(18, 57), stems = listOf(Segment(116, 117, 40, 96, true)))
        val head = Blob(2, 100, headTop, 117, 96, InkMask(18, headHeight + 1), parent = 0)
        val strokes = if (equals) listOf(Blob(1, 142, 79, 168, 80, InkMask(27, 2)), Blob(1, 143, 86, 167, 88, InkMask(25, 3))) else emptyList()
        val digits = listOf(Blob(1, 183, 63, 201, 96, InkMask(19, 34)), Blob(1, 207, 62, 207 + second.width - 1, 62 + second.height - 1, second))
        return listOf(note, head) + strokes + digits
    }

    /** The digits as the classifier reads them, left to right: "56". */
    private val fiftySix = { b: Blob -> Classified(if (b.x0 < 200) "timeSig5" else "timeSig6", 0.9) }

    private fun marks(
        blobs: List<Blob>,
        db: InkMask,
        read: (Blob) -> Classified = fiftySix,
        readText: ((InkMask) -> String?)? = null,
    ): List<SymbolRules.MetronomeMark> {
        val model = Golden.model
        assumeTrue(model != null)
        val rules = SymbolRules(blobs, emptyList(), space, 2.0, db, model!!)
        val head = blobs[1]
        val symbols = listOf(BitmapSymbol("noteheadBlack", head.x0, head.y0, head.x1, head.y1, 0.6, 1))
        return rules.metronomeMarks(symbols, read, readText)
    }

    /**
     * A tempo's digits are text, and the digit classifier, made for time signatures, reads them
     * badly (Halleluya m121, "♩. = 42": its 4 read as no digit, the mark lost). Given a reader of
     * text, the digits' picture is read by it; the classifier reads them when it reads no number.
     */
    @Test
    fun aMarksDigitsAreReadAsTextWhenAReaderIsGiven() {
        val noDigit = { _: Blob -> Classified("timeSigCommon", 0.9) }
        val pictures = mutableListOf<InkMask>()
        val mark = marks(mark(headHeight = 14), InkMask(400, 200), noDigit) { pictures += it; "42" }.single()
        assertEquals(42, mark.perMinute)
        // the picture holds both digits (x 183 to 227) and a margin around them
        assertTrue(pictures.single().width in 45..70)
        // without a reader, no digit: no mark
        assertEquals(0, marks(mark(headHeight = 14), InkMask(400, 200), noDigit).size)
        // the reader reading no number: the classifier's digits
        assertEquals(56, marks(mark(headHeight = 14), InkMask(400, 200)) { "" }.single().perMinute)
    }

    @Test
    fun aSmallNoteThenEqualsAndDigitsIsAMetronomeMark() {
        val mark = marks(mark(headHeight = 14), ink(121, 92, 4)).single()
        assertEquals("metNoteQuarterUp", mark.note.name)
        assertEquals(56, mark.perMinute)
        assertEquals("metAugmentationDot", mark.dot?.name)
        assertEquals(142, mark.x)
        assertEquals(96, mark.y)
        // with no dot after it, the note is not dotted
        assertEquals(null, marks(mark(headHeight = 14), InkMask(400, 200)).single().dot)
    }

    /** The digit classifier, made for time signatures, has no 0 and reads one a 6: a 6 whose hole spans its height is a 0. */
    @Test
    fun aSixWhoseHoleSpansItsHeightIsAZero() {
        assertEquals(50, marks(mark(headHeight = 14, second = zero()), InkMask(400, 200)).single().perMinute)
        assertEquals(56, marks(mark(headHeight = 14, second = six()), InkMask(400, 200)).single().perMinute)
    }

    @Test
    fun aStaffSizedHeadOrNoEqualsIsNoMark() {
        // a head as tall as a staff's
        assertEquals(0, marks(mark(headHeight = 21), InkMask(400, 200)).size)
        // no "=" after it
        assertEquals(0, marks(mark(headHeight = 14, equals = false), InkMask(400, 200)).size)
    }
}
