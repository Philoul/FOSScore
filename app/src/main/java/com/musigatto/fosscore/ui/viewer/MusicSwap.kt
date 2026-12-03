package com.musigatto.fosscore.ui.viewer

import com.musigatto.fosscore.musicxml.Onset
import kotlin.math.max

/**
 * The bars of a piece as played: where each starts ([starts], in quarter notes, in the order
 * played: a repeat plays a measure again), the measure of the score each one is ([ranks], from its
 * notes' ids, [measureOf]), and where the music ends ([end]). Two readings of the same PDF are
 * matched by them: the music moves from one to the other in the same measure, at the same beat.
 */
internal data class PlayedBars(val starts: List<Double>, val ranks: List<Int?>, val end: Double) {

    /**
     * Whether the music at [quarters] (of this playing) has [margin] quarter notes ahead before
     * this playing ends: a reading of the first pages only is played no further than it reaches.
     */
    fun coversAhead(quarters: Double, margin: Double): Boolean = quarters + margin < end

    companion object {
        /**
         * The bars starting at [starts], with the measure of each from the first [onsets] in it; a
         * bar without notes (a rest), the measure after the one before.
         */
        fun of(starts: List<Double>, onsets: List<Onset>, end: Double): PlayedBars {
            var o = 0
            var before: Int? = null
            val ranks = starts.indices.map { b ->
                val until = starts.getOrNull(b + 1) ?: Double.MAX_VALUE
                while (o < onsets.size && onsets[o].quarters < starts[b] - EPSILON) o++
                val first = onsets.getOrNull(o)?.takeIf { it.quarters < until - EPSILON }
                val rank = first?.notes?.mapNotNull(::measureOf)?.minOrNull() ?: before?.plus(1)
                before = rank
                rank
            }
            return PlayedBars(starts, ranks, end)
        }
    }
}

/** The measure of the score (counted from 0) a note of a PDF's reading is in, from its id ([ScoreReading.noteId]). */
internal fun measureOf(id: String): Int? = NOTE_ID.matchEntire(id)?.groupValues?.get(1)?.toIntOrNull()

private val NOTE_ID = Regex("""fosscore-note-(\d+)-\d+-\d+-\d+""")

private const val EPSILON = 1e-6

/**
 * Where the music at [quarters] of one playing ([from]) is in another ([to]) of the same piece
 * read again: the same measure (its same time through, when a repeat plays it again; its last time
 * when the other plays it fewer times), as far into it, within it. A measure the other does not
 * have: the bar played at the same place in the order.
 */
internal fun swappedPosition(quarters: Double, from: PlayedBars, to: PlayedBars): Double {
    if (from.starts.isEmpty() || to.starts.isEmpty()) return quarters
    val b = from.starts.indexOfLast { it <= quarters + EPSILON }
    if (b < 0) return quarters
    val rank = from.ranks.getOrNull(b)
    val times = (0 until b).count { from.ranks[it] == rank }
    val same = if (rank == null) emptyList() else to.ranks.indices.filter { to.ranks[it] == rank }
    val target = same.getOrNull(times) ?: same.lastOrNull() ?: b.coerceAtMost(to.starts.lastIndex)
    val start = to.starts[target]
    val length = (to.starts.getOrNull(target + 1) ?: to.end) - start
    return start + (quarters - from.starts[b]).coerceIn(0.0, max(0.0, length - EPSILON))
}
