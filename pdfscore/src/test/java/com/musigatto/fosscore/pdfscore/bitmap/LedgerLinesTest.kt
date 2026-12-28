package com.musigatto.fosscore.pdfscore.bitmap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Ledger lines taken out of a scan, and what is no ledger line. */
class LedgerLinesTest {
    // a staff with lines every 20 rows from row 100, columns 0..299
    private val staff = BitmapStaff(doubleArrayOf(100.0, 120.0, 140.0, 160.0, 180.0), 0, 299, 300, intArrayOf(0))

    private fun page(): InkMask {
        val m = InkMask(300, 300)
        for (k in 0 until 5) for (x in 0..299) for (y in 100 + 20 * k..101 + 20 * k) m[x, y] = true
        return m
    }

    /**
     * A tie over the staff whose flat top lies where the first ledger line would: it was erased as
     * one, the tie cut in pieces nothing read (Mistral gagnant, measure 3).
     */
    @Test
    fun aTieAtALedgerLinesHeightIsKept() {
        val m = page()
        for (x in 40..160) {
            val y = (80 + 0.0012 * (x - 100) * (x - 100)).toInt() // flat top at row 80, a space over the staff
            for (t in 0..2) m[x, y + t] = true
        }
        val free = LineRemoval.remove(m, listOf(staff), 2.0)
        assertTrue((40..160).all { x -> (60..99).any { free[x, it] } })
    }

    /** A head on the first ledger line over the staff: the line is erased, the head kept. */
    @Test
    fun aLedgerLineHoldingAHeadIsErased() {
        val m = page()
        for (x in 190..225) for (y in 80..81) m[x, y] = true // the ledger line
        for (x in 196..219) for (y in 71..89) m[x, y] = true // its head
        val found = mutableListOf<LineRemoval.Ledger>()
        val free = LineRemoval.remove(m, listOf(staff), 2.0, found)
        assertEquals(1, found.size)
        assertFalse(free[192, 80])
        assertTrue(free[205, 80])
    }

    /** A note two ledger lines over the staff: the inner line, with no head, leads to it. */
    @Test
    fun anInnerLedgerLineLeadingToAHeadIsErased() {
        val m = page()
        for (x in 190..225) for (y in 80..81) m[x, y] = true
        for (x in 190..225) for (y in 60..61) m[x, y] = true
        for (x in 196..219) for (y in 51..69) m[x, y] = true // the head on the second line
        val found = mutableListOf<LineRemoval.Ledger>()
        LineRemoval.remove(m, listOf(staff), 2.0, found)
        assertEquals(2, found.size)
    }

    /**
     * An eighth rest's slanted stroke across a staff line (Hallelujah's scan, measure 3): each
     * column was kept only where the stroke touched the line from above or from below, the line
     * erased between them, the rest cut in two pieces the model did not know.
     */
    @Test
    fun aSlantedStrokeAcrossALineStaysWhole() {
        val m = InkMask(300, 300)
        for (k in 0 until 5) for (x in 0..299) for (y in 100 + 20 * k..103 + 20 * k) m[x, y] = true
        // the rest as the scan has it, its stroke over and under the line at rows 120..123
        val rest = listOf(
            106 to ".....####..............",
            107 to "...########............",
            108 to "..#########............",
            109 to ".###########...........",
            110 to ".###########........##.",
            111 to ".###########......####.",
            112 to "..#########.....######.",
            113 to "..#########..########..",
            114 to "...##################..",
            115 to ".....#########....###..",
            116 to ".................###...",
            117 to ".................###...",
            118 to "................###....",
            119 to "...............####....",
            124 to "..............###......",
            125 to ".............####......",
            126 to ".............###.......",
            127 to ".............###.......",
            128 to "............####.......",
            129 to "............###........",
            130 to "...........####........",
            131 to "..........####.........",
            132 to "..........###..........",
            133 to ".........####..........",
            134 to ".........####..........",
            135 to "........####...........",
            136 to "........####...........",
            137 to ".......#####...........",
            138 to ".......####............",
        )
        for ((y, row) in rest) row.forEachIndexed { x, c -> if (c == '#') m[150 + x, y] = true }
        val staff = BitmapStaff(doubleArrayOf(101.5, 121.5, 141.5, 161.5, 181.5), 0, 299, 300, intArrayOf(0))
        val free = LineRemoval.remove(m, listOf(staff), 4.0)
        val window = InkMask(30, 36)
        for (y in 0 until 36) for (x in 0 until 30) window[x, y] = free[147 + x, 104 + y]
        assertEquals(1, Components.of(window).count)
    }

    /**
     * A tie under the staff between two heads in the space under its last line, its flat bottom
     * where the first ledger line would be: the heads over it need no ledger line, and the tie was
     * erased as one (Mistral gagnant, the left hand's ties of measures 14, 17 and 21).
     */
    @Test
    fun aTieUnderHeadsNeedingNoLedgerLineIsKept() {
        val m = page()
        for (x0 in intArrayOf(50, 90)) for (x in x0..x0 + 23) for (y in 182..194) m[x, y] = true // the heads
        for (x in 52..112) {
            val y = (200 - 0.006 * (x - 82) * (x - 82)).toInt() // flat bottom at row 200, under the heads
            for (t in 0..2) m[x, y + t] = true
        }
        val free = LineRemoval.remove(m, listOf(staff), 2.0)
        assertTrue((56..108).all { x -> (195..215).any { free[x, it] } })
    }

    /**
     * A note three ledger lines over a staff close under another one (Hallelujah's left hand,
     * measure 62): the staff over erased the outer ledger lines first, from its side, and the inner
     * one, no longer led to from the head, stayed and the note was lost.
     */
    @Test
    fun anInnerLedgerLineTheStaffOverErasedLeadsToTheHead() {
        val m = InkMask(300, 400)
        for (top in intArrayOf(100, 280)) for (k in 0 until 5) for (x in 0..299) for (y in top + 20 * k..top + 1 + 20 * k) m[x, y] = true
        for (y in intArrayOf(220, 240, 260)) for (x in 190..225) for (t in 0..1) m[x, y + t] = true // the ledger lines
        for (x in 196..219) for (y in 211..229) m[x, y] = true // the head on the outer one
        val over = BitmapStaff(doubleArrayOf(100.0, 120.0, 140.0, 160.0, 180.0), 0, 299, 300, intArrayOf(0))
        val under = BitmapStaff(doubleArrayOf(280.0, 300.0, 320.0, 340.0, 360.0), 0, 299, 300, intArrayOf(0))
        val free = LineRemoval.remove(m, listOf(over, under), 2.0)
        assertFalse((190..195).any { x -> free[x, 260] || free[x, 240] || free[x, 220] })
    }

    /**
     * Two ties one over the other between the staves of a system, their flat bottoms where the
     * staff under has its fourth and fifth ledger lines (Mistral gagnant, after the fermata of
     * measure 80): together they spanned a head's height over the line, and both were erased.
     */
    @Test
    fun twoTiesOneOverTheOtherAreNoLedgerLines() {
        val m = InkMask(300, 420)
        for (top in intArrayOf(100, 316)) for (k in 0 until 5) for (x in 0..299) for (y in top + 20 * k..top + 1 + 20 * k) m[x, y] = true
        for (bottom in intArrayOf(218, 238)) for (x in 110..190) {
            val y = (bottom - 0.006 * (x - 150) * (x - 150)).toInt() // flat bottom at the next staff's ledger lines
            for (t in 0..2) m[x, y - t] = true
        }
        val over = BitmapStaff(doubleArrayOf(100.0, 120.0, 140.0, 160.0, 180.0), 0, 299, 300, intArrayOf(0))
        val under = BitmapStaff(doubleArrayOf(316.0, 336.0, 356.0, 376.0, 396.0), 0, 299, 300, intArrayOf(0))
        val free = LineRemoval.remove(m, listOf(over, under), 2.0)
        assertTrue((112..188).all { x -> (200..220).any { free[x, it] } && (221..240).any { free[x, it] } })
    }

    /**
     * A tie whose flat top lies on a staff line (Mistral gagnant, the chord after the fermata of
     * measure 80): stroke and line together were short enough to erase, and the tie was cut in
     * two at its legs, read as no tie.
     */
    @Test
    fun aTieAlongAStaffLineStaysWhole() {
        val m = InkMask(300, 300)
        for (k in 0 until 5) for (x in 0..299) for (y in 100 + 20 * k..101 + 20 * k) m[x, y] = true
        // the tie as the scan has it (each character two columns), the line at rows 120..121
        val tie = listOf(
            119 to "......................#####.........................",
            122 to "..........#############################.............",
            123 to ".......##################################...........",
            124 to "......####################################..........",
            125 to "....########........................########........",
            126 to "..#########...........................########......",
            127 to ".#######................................######......",
            128 to "######....................................######....",
            129 to "#####.......................................####....",
            130 to "#####.........................................###...",
            131 to "#####..........................................###..",
            132 to "#####...........................................###.",
            133 to "#####...........................................###.",
        )
        for ((y, row) in tie) row.forEachIndexed { i, c -> if (c == '#') for (d in 0..1) m[100 + 2 * i + d, y] = true }
        val free = LineRemoval.remove(m, listOf(staff), 2.2)
        val window = InkMask(110, 20)
        for (y in 0 until 20) for (x in 0 until 110) window[x, y] = free[98 + x, 117 + y]
        assertEquals(1, Components.of(window).count)
    }

    /**
     * A filled head, an ellipse centred at ([cx], [cy]) with half axes [rx] and [ry]; or its rim only,
     * [rim] pixels thick, when [rim] is positive.
     */
    private fun head(m: InkMask, cx: Double, cy: Double, rx: Double, ry: Double, rim: Double = 0.0) {
        for (y in (cy - ry).toInt()..(cy + ry).toInt() + 1) for (x in (cx - rx).toInt()..(cx + rx).toInt() + 1) {
            val outer = ((x - cx) / rx).let { it * it } + ((y - cy) / ry).let { it * it }
            val inner = ((x - cx) / (rx - rim)).let { it * it } + ((y - cy) / (ry - rim)).let { it * it }
            if (outer <= 1.0 && (rim <= 0.0 || inner >= 1.0)) m[x, y] = true
        }
    }

    /**
     * A tie [thick] pixels thick over columns [x0]..[x1], curving away from row [edge] by
     * [curve] times the square of the distance to its middle: up from it when [up] (its bottom
     * row at [edge] in the middle), else down (its top row at [edge] in the middle).
     */
    private fun tie(m: InkMask, x0: Int, x1: Int, edge: Int, up: Boolean, curve: Double, thick: Int = 3) {
        val middle = (x0 + x1) / 2.0
        for (x in x0..x1) {
            val lift = (curve * (x - middle) * (x - middle)).toInt()
            for (t in 0 until thick) if (up) m[x, edge - lift - t] = true else m[x, edge + lift + t] = true
        }
    }

    /** A staff of lines four pixels thick, every 20 rows from row 100 (a scan's, 3.64 thick on average). */
    private val thickStaff = BitmapStaff(DoubleArray(5) { 101.5 + 20 * it }, 0, 299, 300, intArrayOf(0))

    private fun thickPage(): InkMask {
        val m = InkMask(300, 300)
        for (k in 0 until 5) for (x in 0..299) for (y in 100 + 20 * k..103 + 20 * k) m[x, y] = true
        return m
    }

    /**
     * A tie over two heads on the first ledger line over a staff, between the staves of a system
     * (Hallelujah's scan, left hand of measure 28): the ledger lines are sought from the farthest
     * in; the heads, a run of ink at the staff over's fourth ledger line, a column or two erased at
     * their thin edges, led on to its third, where the tie's flat top lay, and the tie was erased
     * as a ledger line, cut in two pieces read as no tie. Only a ledger line leads on.
     */
    @Test
    fun headsLeadToNoLedgerLineOverThem() {
        val m = InkMask(200, 400)
        for (top in intArrayOf(100, 290)) for (k in 0 until 5) for (x in 0..199) for (y in top + 20 * k..top + 1 + 20 * k) m[x, y] = true
        // the staff under's first ledger line over it, and a head on it under each end of the tie
        for (x0 in intArrayOf(50, 100)) for (x in x0..x0 + 40) for (y in 270..271) m[x, y] = true
        for (cx in doubleArrayOf(69.5, 119.5)) head(m, cx, 264.0, 14.0, 9.5)
        // the tie, its flat top at the staff over's third ledger line (row 240), over both heads' edges
        tie(m, 78, 111, 240, up = false, curve = 0.008)
        val over = BitmapStaff(DoubleArray(5) { 100.0 + 20 * it }, 0, 199, 200, intArrayOf(0))
        val under = BitmapStaff(DoubleArray(5) { 290.0 + 20 * it }, 0, 199, 200, intArrayOf(0))
        val free = LineRemoval.remove(m, listOf(over, under), 2.0)
        assertTrue((85..104).all { x -> (238..246).any { free[x, it] } })
    }

    /**
     * A tie under two heads, its flat bottom on the staff's last line without crossing it
     * (Hallelujah's scan, measure 9): its middle and the line made a run short enough to erase,
     * and the tie, never kept on the line, was cut in two halves, the rule for strokes across or
     * along a line looking for ink kept on the line either side. Thin strokes kept against the
     * erased ink either side of it, each a small piece, not joined, are one stroke along the line.
     */
    @Test
    fun aTieTouchingALineFromOverItStaysWhole() {
        val m = thickPage()
        tie(m, 40, 120, 179, up = true, curve = 0.006) // the last line at rows 180..183
        val free = LineRemoval.remove(m, listOf(thickStaff), 3.64)
        val window = InkMask(101, 20)
        for (y in 0 until 20) for (x in 0 until 101) window[x, y] = free[30 + x, 165 + y]
        assertEquals(1, Components.of(window).count)
    }

    /**
     * A short tie over two heads, its top under a staff line without crossing it (Hallelujah's
     * scan, measure 15): as above, under the line, and narrower than a space where it touches.
     */
    @Test
    fun aShortTieTouchingALineFromUnderItStaysWhole() {
        val m = thickPage()
        tie(m, 40, 76, 124, up = false, curve = 0.02) // the second line at rows 120..123
        val free = LineRemoval.remove(m, listOf(thickStaff), 3.64)
        val window = InkMask(61, 18)
        for (y in 0 until 18) for (x in 0 until 61) window[x, y] = free[30 + x, 118 + y]
        assertEquals(1, Components.of(window).count)
    }

    /**
     * A bowl in the spaces under a line, its round top touching the line (a clef's side, a
     * hollow "0"): thin where it meets the line, but no small piece, it goes on far from it; the
     * line over it is not given back (the golden page's bass clef, cut along its top line,
     * read no better with the line in it).
     */
    @Test
    fun aBowlTouchingALineGetsNoLine() {
        val m = thickPage()
        head(m, 150.0, 136.0, 13.0, 12.0, rim = 3.0) // its top at row 124, under the line at 120..123
        val free = LineRemoval.remove(m, listOf(thickStaff), 3.64)
        assertFalse((140..160).any { x -> (120..123).any { free[x, it] } })
    }
}
