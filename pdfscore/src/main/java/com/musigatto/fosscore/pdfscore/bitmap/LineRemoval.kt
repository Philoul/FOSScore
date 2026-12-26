package com.musigatto.fosscore.pdfscore.bitmap

/**
 * Staff and ledger lines taken out of the deskewed image (SPEC 6), leaving the symbols: in each
 * column under a line, the ink run at the line is erased when it is no taller than a line can be.
 * A symbol's stroke crossing the line makes the run longer, so the line is kept there.
 */
object LineRemoval {
    /**
     * A ledger line taken out: columns [x0]..[x1] around row [row] (deskewed pixels). Not part of
     * the reference (SPEC 6 only erases them); the reader needs them to read notes far off a staff.
     */
    data class Ledger(val x0: Int, val x1: Int, val row: Int)

    /**
     * The line-free image of [db]: the staves' lines, then the ledger lines above and below them.
     * The ledger lines erased are added to [found] (a run of ledger columns where at least one
     * column was erased: a head alone in the band, never erased, is no ledger line).
     */
    fun remove(db: InkMask, staves: List<BitmapStaff>, thickness: Double, found: MutableList<Ledger>? = null, ledgers: Int = 6): InkMask {
        val img = db.copy()
        val maxLength = rnd(1.6 * thickness + 2)
        for (staff in staves) {
            for (k in 0 until 5) {
                for (x in staff.left..staff.right) erase(img, x, staff.lineRow(k, x), maxLength)
            }
            for (k in 0 until 5) bridgeSlants(db, img, staff, k, thickness, maxLength)
        }
        for (staff in staves) {
            val d = staff.space
            val x0 = maxOf(staff.left - floorInt(d), 0)
            val x1 = minOf(staff.right + floorInt(d), img.width - 1)
            val length = floorInt(1.1 * d)
            // from the farthest ledger line in: a ledger line holds a head, or leads to one farther out
            for (side in intArrayOf(-1, 1)) {
                var outer = emptyList<IntRange>()
                for (k in ledgers downTo 1) {
                    val y = if (side < 0) staff.top - k * d else staff.bottom + k * d
                    if (y < 0 || y >= img.height) {
                        outer = emptyList()
                        continue
                    }
                    fun leads(run: IntRange) = outer.any { it.first <= run.last && run.first <= it.last }
                    val left = runs(ledgerColumns(img, floorInt(y), x0, x1, length))
                    val runs = left.filter { run -> leads(run) || holdsHead(img, run, rnd(y) + staff.off((run.first + run.last) / 2), d, side) }
                    // only a ledger line leads on, erased over [STUB] of a space at least (its ends
                    // past its head): heads at a ledger line's height, a column or two erased at their
                    // thin edges, led on to a tie's flat top over them (Hallelujah's scan, 28)
                    val erasedRuns = runs.filter { run ->
                        val erased = run.filter { x -> erase(img, x, rnd(y) + staff.off(x), maxLength) }
                        if (erased.isNotEmpty()) found?.add(Ledger(run.first, run.last, rnd(y) + staff.off((run.first + run.last) / 2)))
                        runs(erased).any { it.last - it.first + 1 >= STUB * d }
                    }
                    // a ledger line the staff over or under erased already, from its side, still leads to the head
                    val gone = runs(ledgerColumns(db, floorInt(y), x0, x1, length)).filter { run ->
                        leads(run) && left.none { it.first <= run.last && run.first <= it.last }
                    }
                    outer = erasedRuns + gone
                }
            }
        }
        return img
    }

    /**
     * The columns [x0]..[x1] where a horizontal run at least [length] long lies within 2 rows of
     * row [yf] (cut at [x0]..[x1]): where a ledger line may be.
     */
    private fun ledgerColumns(img: InkMask, yf: Int, x0: Int, x1: Int, length: Int): List<Int> {
        val hit = BooleanArray(x1 - x0 + 1)
        for (y in maxOf(yf - 2, 0)..minOf(yf + 2, img.height - 1)) {
            var x = x0
            while (x <= x1) {
                if (!img[x, y]) {
                    x++
                    continue
                }
                var end = x
                while (end + 1 <= x1 && img[end + 1, y]) end++
                if (end - x + 1 >= length) for (i in x..end) hit[i - x0] = true
                x = end + 1
            }
        }
        return (x0..x1).filter { hit[it - x0] }
    }

    /**
     * In column [x]: the first ink pixel among rows [row], row - 1, row + 1; its vertical run
     * (counted up to [maxLength] + 1 each way) is erased when at most [maxLength] long.
     */
    internal fun erase(img: InkMask, x: Int, row: Int, maxLength: Int): Boolean {
        val y = intArrayOf(row, row - 1, row + 1).firstOrNull { it >= 0 && it < img.height && img[x, it] } ?: return false
        var up = 0
        while (up < maxLength + 1 && y - up - 1 >= 0 && img[x, y - up - 1]) up++
        var down = 0
        while (down < maxLength + 1 && y + down + 1 < img.height && img[x, y + down + 1]) down++
        if (up + down + 1 > maxLength) return false
        for (i in y - up..y + down) img[x, i] = false
        return true
    }

    /**
     * A thin stroke slanting across line [k] of [staff] (an eighth rest's, a flag's): in each
     * column it meets the line from one side only, so where it crosses, a few columns hold a run
     * short enough to erase, stroke and line together, between a column kept for the stroke over
     * the line and one kept for the stroke under it; the symbol was cut in two. A tie or a slur
     * lying along the line is cut the same way, over a few spaces, between the columns its legs
     * are kept in (Mistral gagnant, a tie whose flat top lay on a line). Such a gap between kept
     * columns, each of its columns erased of more ink than the line's own, is given its ink back
     * ([db] into [img]) when it is a slant's (at most a line's thickness wide) or a stroke's along
     * the line (a space to [GAP_SPACES] wide, the ink erased reaching a line's thickness past the
     * line in each column: a thicker stretch of the line itself joined a barline to a stem; a whole
     * note's rim, cut over less than a space, read worse whole), and the ink either side of it is
     * no longer joined within two spaces: inside one symbol (a sharp's bars, a half note's rims
     * across the line) nothing is cut, and the line stays out of it. A tie touching the line from
     * one side, never crossing it, is kept over or under it only (Hallelujah's scan, measures 9,
     * 15, 34): such a gap, at most [GAP_SPACES] wide, between two thin strokes kept against its
     * erased ink ([stroke]: no head, stem or barline), each a small piece ([halfTie]: no clef's or
     * bowl's side) and not joined, is given its ink back too.
     */
    private fun bridgeSlants(db: InkMask, img: InkMask, staff: BitmapStaff, k: Int, thickness: Double, maxLength: Int) {
        val reach = maxLength + 1
        fun rows(x: Int) = (staff.lineRow(k, x) - reach..staff.lineRow(k, x) + reach).filter { it >= 0 && it < img.height }
        fun kept(x: Int) = intArrayOf(0, -1, 1).any { val y = staff.lineRow(k, x) + it; y >= 0 && y < img.height && img[x, y] }
        fun lost(x: Int) = rows(x).count { db[x, it] && !img[x, it] }
        // the erased ink's height: a stroke along the line reaches past it, a thick stretch of line does not
        fun span(x: Int) = rows(x).filter { db[x, it] && !img[x, it] }.let { if (it.isEmpty()) 0 else it.max() - it.min() + 1 }
        val line = rnd(thickness) + 1
        val slant = maxOf(2, rnd(thickness))
        val widest = rnd(GAP_SPACES * staff.space)
        var x = staff.left + 1
        while (x < staff.right) {
            if (kept(x) || lost(x) <= line) {
                x++
                continue
            }
            var end = x
            while (end + 1 < staff.right && !kept(end + 1) && lost(end + 1) > line) end++
            val width = end - x + 1
            val across = kept(x - 1) && kept(end + 1) && (width <= slant || width in rnd(staff.space)..widest && (x..end).all { span(it) >= line + rnd(thickness) }) && !joined(img, x - 1, end + 1, staff.lineRow(k, x), rnd(2 * staff.space))
            // a stroke touching the line, kept over or under it at both ends of the gap
            val touching = !across && width <= widest && stroke(db, img, x - 1, x, rows(x - 1), staff.space)?.let { a ->
                stroke(db, img, end + 1, end, rows(end + 1), staff.space)?.let { b ->
                    halfTie(img, a, staff.space) && halfTie(img, b, staff.space) && !connected(img, a, b, rnd(2 * staff.space))
                }
            } == true
            if (across || touching) {
                for (c in x..end) for (y in rows(c)) if (db[c, y]) img[c, y] = true
            }
            x = end + 1
        }
    }

    /**
     * Whether the ink of column [a] and that of column [b] at [row] (or a row off it) are joined
     * within [reach] of them (8-connected).
     */
    private fun joined(img: InkMask, a: Int, b: Int, row: Int, reach: Int): Boolean {
        fun seed(x: Int) = intArrayOf(0, -1, 1).map { row + it }.firstOrNull { it >= 0 && it < img.height && img[x, it] }
        val from = seed(a) ?: return false
        val to = seed(b) ?: return false
        return connected(img, a to from, b to to, reach)
    }

    /**
     * In column [c], next to column [gap] of a gap in a line: a pixel of a thin stroke kept there
     * (its ink in [c] no taller than [STROKE] of a space, all of it within [rows]), against ink of
     * [gap] the line's removal erased; null when there is none (a head, a stem, a barline, nothing).
     */
    private fun stroke(db: InkMask, img: InkMask, c: Int, gap: Int, rows: List<Int>, space: Double): Pair<Int, Int>? {
        if (c < 0 || c >= img.width) return null
        val ink = rows.filter { img[c, it] }
        if (ink.isEmpty()) return null
        // the ink kept in the column, out of the window too: a head or a stem reaches past it
        val top = generateSequence(ink.min()) { it - 1 }.takeWhile { it >= 0 && img[c, it] }.last()
        val bottom = generateSequence(ink.max()) { it + 1 }.takeWhile { it < img.height && img[c, it] }.last()
        if (bottom - top + 1 > STROKE * space || ink.size != bottom - top + 1) return null
        val y = ink.firstOrNull { y -> (-1..1).any { d -> val r = y + d; r >= 0 && r < img.height && db[gap, r] && !img[gap, r] } } ?: return null
        return c to y
    }

    /**
     * Whether the ink at [seed] (column to row) is a small piece, as a tie's half cut at a line is:
     * no taller than [HALF_TIE] of a space, ending within two spaces of it (8-connected). A clef's
     * or a bowl's side, thin where it meets the line, goes on far from it.
     */
    private fun halfTie(img: InkMask, seed: Pair<Int, Int>, space: Double): Boolean {
        val reach = rnd(2 * space)
        val x0 = maxOf(0, seed.first - reach)
        val x1 = minOf(img.width - 1, seed.first + reach)
        val y0 = maxOf(0, seed.second - reach)
        val y1 = minOf(img.height - 1, seed.second + reach)
        val w = x1 - x0 + 1
        val seen = BooleanArray(w * (y1 - y0 + 1))
        val stack = ArrayDeque<Int>()
        val start = (seed.second - y0) * w + seed.first - x0
        stack.addLast(start)
        seen[start] = true
        var top = seed.second
        var bottom = seed.second
        while (stack.isNotEmpty()) {
            val p = stack.removeLast()
            val px = p % w
            val py = p / w
            if (px == 0 || px == w - 1 || py == 0 || py == y1 - y0) return false
            top = minOf(top, y0 + py)
            bottom = maxOf(bottom, y0 + py)
            if (bottom - top + 1 > HALF_TIE * space) return false
            for (dy in -1..1) for (dx in -1..1) {
                val q = (py + dy) * w + px + dx
                if (!seen[q] && img[x0 + px + dx, y0 + py + dy]) {
                    seen[q] = true
                    stack.addLast(q)
                }
            }
        }
        return true
    }

    /** Whether the ink at [a] and that at [b] (column to row) are joined within [reach] of them (8-connected). */
    private fun connected(img: InkMask, a: Pair<Int, Int>, b: Pair<Int, Int>, reach: Int): Boolean {
        val x0 = maxOf(0, minOf(a.first, b.first) - reach)
        val x1 = minOf(img.width - 1, maxOf(a.first, b.first) + reach)
        val y0 = maxOf(0, minOf(a.second, b.second) - reach)
        val y1 = minOf(img.height - 1, maxOf(a.second, b.second) + reach)
        val w = x1 - x0 + 1
        val seen = BooleanArray(w * (y1 - y0 + 1))
        val stack = ArrayDeque<Int>()
        val start = (a.second - y0) * w + a.first - x0
        stack.addLast(start)
        seen[start] = true
        val target = (b.second - y0) * w + b.first - x0
        while (stack.isNotEmpty()) {
            val p = stack.removeLast()
            if (p == target) return true
            val px = p % w
            val py = p / w
            for (dy in -1..1) for (dx in -1..1) {
                val nx = px + dx
                val ny = py + dy
                if (nx < 0 || nx >= w || ny < 0 || ny > y1 - y0) continue
                val q = ny * w + nx
                if (!seen[q] && img[x0 + nx, y0 + ny]) {
                    seen[q] = true
                    stack.addLast(q)
                }
            }
        }
        return false
    }

    /**
     * Whether a head lies on the ledger line at [row] over columns [run], or hangs from it away
     * from the staff ([side] -1 over it, 1 under it): at least half a space of its columns hold
     * ink spanning [HEAD_SPAN] of a space on one side of the line, within a space of it, and
     * [FAR_SPAN] on its far side (a head on the line spans half of it there, a hollow one with its
     * rim; a tilted head's half a little less). A tie or slur whose flat top
     * lies a space off the staff is no ledger line: only its thin ends dip from it, and erasing it
     * cut the tie in pieces nothing read (Mistral gagnant's ties over the staff). Heads between it
     * and the staff need no ledger line either: a tie under two notes in the space under the
     * staff was erased (Mistral gagnant's left hand). The ink is counted from the line on through
     * gaps no wider than a hollow head's: two ties one over the other, between the staves of a
     * system, spanned a head's height together and were erased as the next staff's ledger lines
     * (Mistral gagnant, the ties after the fermata of measure 80).
     */
    internal fun holdsHead(img: InkMask, run: IntRange, row: Int, space: Double, side: Int): Boolean {
        val far = rnd(space)
        val span = HEAD_SPAN * space
        val gap = rnd(HOLLOW * space)
        // the ink from the line on, [step] -1 up or 1 down, through gaps no wider than a hollow head's
        fun extent(x: Int, step: Int): Int {
            var start = (0..2).flatMap { listOf(row + it * step, row - it * step) }.firstOrNull { it >= 0 && it < img.height && img[x, it] } ?: return 0
            if ((start - row) * step < 0) start = row
            var end = start
            var y = start
            while ((y + step - row) * step <= far && y + step >= 0 && y + step < img.height && (y + step - end) * step <= gap + 1) {
                y += step
                if (img[x, y]) end = y
            }
            return (end - start) * step + 1
        }
        val columns = run.count { x ->
            val over = extent(x, -1)
            val under = extent(x, 1)
            maxOf(over, under) >= span && (if (side < 0) over else under) >= FAR_SPAN * space
        }
        return columns >= 0.5 * space
    }

    /** A head on or beside a ledger line spans at least this much of a space in its columns. */
    private const val HEAD_SPAN = 0.4

    /** A head on or beyond a ledger line spans at least this much of a space on its far side; a tie, its thickness. */
    private const val FAR_SPAN = 0.3

    /** The widest gap, in spaces, a stroke along or across a staff line is bridged over. */
    private const val GAP_SPACES = 4.0

    /** Half a tie cut at a line is at most this tall, in spaces. */
    private const val HALF_TIE = 0.75

    /** A thin stroke's ink in one column is at most this tall, in spaces (a head's or a stem's is taller). */
    private const val STROKE = 0.5

    /** A ledger line leading on to the next one out is erased over this much of a space at least, in one stretch. */
    private const val STUB = 0.25

    /** A hollow head's hole, over or under the line through it, is at most this tall, in spaces. */
    private const val HOLLOW = 0.5

    /** Sorted columns grouped into runs of neighbours. */
    private fun runs(columns: List<Int>): List<IntRange> {
        val out = mutableListOf<IntRange>()
        var start = -1
        var last = -1
        for (x in columns) {
            if (start >= 0 && x == last + 1) {
                last = x
                continue
            }
            if (start >= 0) out += start..last
            start = x
            last = x
        }
        if (start >= 0) out += start..last
        return out
    }
}
