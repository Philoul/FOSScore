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

/** What the music does as it nears the end of the part of a reading it plays ([partStep]). */
internal enum class PartStep { GO_ON, BACK_TO_WHOLE, WAIT }

/** A part read is played no closer than this to its end (quarter notes): the music never stops there. */
internal const val PART_GUARD = 4.0

/** A part read takes the music only with this much of it ahead (quarter notes) of where the music is. */
internal const val PART_AHEAD = 8.0

/**
 * The music at [position] plays the part read so far of a reading ending at [partEnd] (null: a
 * whole reading): it goes on, or near that end goes back to the [whole] reading heard before (an
 * older reader's), or else waits for the next pages to be read.
 */
internal fun partStep(position: Double, partEnd: Double?, whole: Boolean): PartStep = when {
    partEnd == null || position < partEnd - PART_GUARD -> PartStep.GO_ON
    whole -> PartStep.BACK_TO_WHOLE
    else -> PartStep.WAIT
}
