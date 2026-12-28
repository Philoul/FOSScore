package com.musigatto.fosscore.pdfscore

import com.musigatto.fosscore.pdfscore.music.Chord
import com.musigatto.fosscore.pdfscore.music.Fraction
import com.musigatto.fosscore.pdfscore.music.Key
import com.musigatto.fosscore.pdfscore.music.Pitch
import com.musigatto.fosscore.pdfscore.music.Rest
import kotlin.math.abs

/**
 * The music under a chord symbol says what the text reader could not: a flat it missed (Ebm7 read
 * "Em7"), a raised 7 it did not see (Bbm7 read "Bbm"). Each chord symbol read is weighed against
 * the notes that sound under it, on every staff, until the next one; of what it may have been
 * written as ([variants]: its root's and its bass's flat or not, its 7 or not), the one these notes
 * fit best is kept, the one read winning unless another fits clearly better. A 7 is put back
 * only where a raised mark was left unread after the chord ([Harmony.unread]): an "A" read
 * whole is an A, whatever G the melody sings over it.
 */
object ChordFit {
    /**
     * Of [read] and its [variants], the one the [notes] sounding under it fit best: each note a
     * pitch class (0 C to 11 B) and how long it sounds. A flat is put back where the [key] has
     * one; a 7 added or taken away needs a clearer fit than a flat, and is added only where a
     * raised mark after the chord was left [unread]. A 7 that is only a mark left by a flat read
     * "P" ([guessedSeven]) goes as easily as a flat.
     */
    fun choose(read: ChordSymbol, notes: List<Pair<Int, Double>>, key: Key? = null, unread: Boolean = false, guessedSeven: Boolean = false): ChordSymbol {
        val readFit = fitOf(read, notes) ?: return read
        // each other reading by what it gains over the one read, less what it must gain to be taken
        return variants(read, key, unread).filter { it != read }
            .map { it to (fitOf(it, notes) ?: readFit) - readFit - if (it.written != read.written && !(guessedSeven && dropsSeven(read, it))) OTHER_WRITTEN else AS_READ }
            .filter { it.second > 0 }
            .maxByOrNull { it.second }?.first ?: read
    }

    /**
     * How well [notes] (pitch classes and how long each sounds) fit [chord]: the share of them in
     * it less the share out of it, less for each of its tones not heard at all (its fifth may be
     * left out); null without notes.
     */
    private fun fitOf(chord: ChordSymbol, notes: List<Pair<Int, Double>>): Double? {
        val total = notes.sumOf { it.second }
        if (total <= 0.0) return null
        val heard = DoubleArray(12).also { pcs -> notes.forEach { (pc, length) -> pcs[pc] += length / total } }
        val tones = tones(chord)
        val inside = tones.sumOf { heard[it] }
        val fifth = Math.floorMod(root(chord) + 7, 12)
        val missing = tones.count { it != fifth && heard[it] == 0.0 }
        return inside - (1 - inside) - MISSING * missing
    }

    /** Whether [other] is [read] without its 7 ("Gb" for "Gb7", "Ebm" for "Ebm7"). */
    private fun dropsSeven(read: ChordSymbol, other: ChordSymbol) = read.written.endsWith('7') && other.written == read.written.dropLast(1)

    private fun lengthOf(measure: ScoreMeasure): Fraction? =
        measure.staves.flatMap { it.events }.maxOfOrNull { it.event.onset + it.event.duration.length }

    /** The notes (pitch classes, how long each) sounding in [measure] from [from] to [to], on every staff. */
    private fun notesOf(measure: ScoreMeasure, from: Fraction, to: Fraction): List<Pair<Int, Double>> = soundingIn(measure.staves, from, to)

    /**
     * What [read] may have been written as: its root's and bass's sign as read or as the [key]
     * gives it (any flat or none without a key), its 7 or not (a 7, or a 4, added only where a
     * raised mark after it was left [unread]).
     */
    fun variants(read: ChordSymbol, key: Key? = null, unread: Boolean = false): List<ChordSymbol> {
        val alters = { step: Char, alter: Int ->
            val keyed = key?.alter(Pitch.STEPS.indexOf(step))
            when {
                keyed != null -> listOf(alter, keyed).distinct()
                alter == 0 -> listOf(0, -1)
                else -> listOf(alter, 0)
            }
        }
        val writtens = listOf(read.written) + when {
            // a raised mark left unread after a chord is its 7; after one read with a sharp and no
            // more, it may be a 4 read as that sharp (A4 read "A*")
            unread && read.written == "" && read.alter == 1 && read.bassStep == null -> listOf("7", "4")
            unread && read.written == "" -> listOf("7")
            unread && read.written == "m" -> listOf("m7")
            read.written == "7" || read.written == "m7" -> listOf(read.written.dropLast(1))
            // a sus whose raised number was not read: a sus2 or a sus4 (a 7sus is a 7sus4)
            read.written == "sus" -> listOf("sus2", "sus4")
            else -> emptyList()
        }
        // a raised mark left unread after a chord read with a flat and no more may be that flat or
        // its 7 ("G’" for G7): without the flat, the mark is still there, its 7
        val flatOr7 = unread && read.written == "" && read.alter == -1 && read.bassStep == null
        return alters(read.step, read.alter).flatMap { alter ->
            (if (flatOr7 && alter == 0) listOf("7") else writtens).flatMap { written ->
                (read.bassStep?.let { alters(it, read.bassAlter) } ?: listOf(0)).mapNotNull { bassAlter ->
                    val text = read.step + sign(alter) + written + (read.bassStep?.let { "/$it" + sign(bassAlter) } ?: "")
                    ChordSymbols.parse(text)
                }
            }
        }.distinct()
    }

    /** The pitch classes (0 C to 11 B) a chord symbol's text says: its third, fifth, 7th, 6th, 9th, sus, bass. */
    fun tones(chord: ChordSymbol): Set<Int> {
        val w = chord.written.replace("(", "").replace(")", "")
        val minor = (w.startsWith("m") && !w.startsWith("maj")) || w.startsWith("min") || w.startsWith("dim") || w.startsWith("ø")
        val third = when {
            "sus2" in w || chord.kind == ChordSymbol.Kind.SUSPENDED_SECOND -> 2
            // a sus4 written with its 4 alone ("A4") too
            "sus" in w || chord.kind == ChordSymbol.Kind.SUSPENDED_FOURTH -> 5
            minor -> 3
            else -> 4
        }
        val fifth = when {
            w.startsWith("dim") || "b5" in w || "-5" in w || w.startsWith("ø") -> 6
            w.startsWith("aug") || w.startsWith("+") || "#5" in w || "+5" in w -> 8
            else -> 7
        }
        val intervals = mutableSetOf(0, third, fifth)
        when {
            "maj7" in w || "M7" in w || "maj9" in w -> intervals += 11
            w.startsWith("dim7") -> intervals += 9
            Regex("""(?<![b#+-])(7|9|11|13)""").containsMatchIn(w) || w.startsWith("ø") -> intervals += 10
        }
        if (Regex("""(?<![b#\d])6""").containsMatchIn(w)) intervals += 9
        when {
            "b9" in w -> intervals += 1
            "#9" in w -> intervals += 3
            Regex("""(?<![b#\d])9""").containsMatchIn(w) -> intervals += 2
        }
        val root = root(chord)
        val bass = chord.bassStep?.let { Math.floorMod(STEP_PC.getValue(it) + chord.bassAlter, 12) }
        return intervals.map { Math.floorMod(root + it, 12) }.toSet() + listOfNotNull(bass)
    }

    /**
     * The measures of a score with each chord symbol weighed against its notes ([choose]): those
     * sounding from where it starts ([harmonyOnset]) to the next one, or the measure's end. A chord
     * written over the end of a measure, ahead of its barline, is played there: it stays.
     */
    fun fit(measures: List<ScoreMeasure>): List<ScoreMeasure> = measures.map { measure ->
        val harmonies = measure.staves.flatMap { it.directions.filterIsInstance<Harmony>() }.sortedBy { it.x }
        if (harmonies.isEmpty()) return@map measure
        val length = lengthOf(measure) ?: return@map measure
        val starts = harmonies.map { harmonyOnset(it.x, measure.staves, length, it.chord) }
        val chosen = harmonies.indices.associate { i ->
            val from = starts[i]
            val to = starts.drop(i + 1).firstOrNull { it > from } ?: length
            harmonies[i] to choose(harmonies[i].chord, notesOf(measure, from, to), measure.staves.firstOrNull()?.key, harmonies[i].unread, harmonies[i].guessedSeven)
        }
        measure.copy(
            staves = measure.staves.map { staff ->
                staff.copy(directions = staff.directions.map { d -> if (d is Harmony) chosen[d]?.let { d.copy(chord = it) } ?: d else d })
            },
        )
    }

    /**
     * Where a chord symbol whose middle is at [x] starts in its measure ([length] long), read as a
     * musician reads it: from where it stands between the notes and rests written around it, on
     * any staff of the system ([staves]), not only the one it is over, and the measure's barlines.
     * Its time is taken in proportion between the two around it, then set on the start of a note
     * or rest or on a beat, whichever is nearest: a chord needs no note of its own (a change over a
     * note held through it). A measure rest, drawn in the middle of its measure, starts at its
     * beginning: it is no mark of where a chord over it starts. A [chord] written well between two
     * beats, over neither, starts on the one whose notes are its own ("F7" between beats 2 and 3,
     * its A heard from beat 3 on); the nearest when they tell nothing. The notes never take a chord
     * off a beat: chords change on the beat ("Cm7(b5)" over the first two eighths of a measure is
     * on its first beat, whatever the second eighth sounds).
     */
    fun harmonyOnset(x: Double, staves: List<MeasureStaff>, length: Fraction, chord: ChordSymbol? = null): Fraction {
        val written = staves.flatMap { it.events }
            .filter { (it.event as? Chord)?.grace != true && (it.event as? Rest)?.wholeMeasure != true && it.event.onset < length }
            .map { it.box.centerX to it.event.onset }
        val left = staves.minOfOrNull { it.box.left } ?: return Fraction.ZERO
        val right = staves.maxOf { it.box.right }
        val marks = (written + (left to Fraction.ZERO) + (right to length)).sortedBy { it.first }
        val before = marks.lastOrNull { it.first <= x } ?: marks.first()
        val after = marks.firstOrNull { it.first > x && it.second >= before.second } ?: marks.last()
        val share = if (after.first > before.first) ((x - before.first) / (after.first - before.first)).coerceIn(0.0, 1.0) else 0.0
        val time = before.second.toDouble() + share * (after.second - before.second).toDouble()
        val beat = staves.firstNotNullOfOrNull { it.time }?.let { Fraction.of(1, it.beatType.toLong()) } ?: Fraction.of(1, 4)
        val beats = generateSequence(Fraction.ZERO) { it + beat }.takeWhile { it < length }.toList()
        val times = (written.map { it.second } + beats).distinct().sorted()
        val nearest = times.minByOrNull { abs(it.toDouble() - time) } ?: Fraction.ZERO
        val lower = times.lastOrNull { it.toDouble() <= time } ?: return nearest
        val upper = times.firstOrNull { it.toDouble() > time } ?: return nearest
        val between = (time - lower.toDouble()) / (upper - lower).toDouble()
        if (chord == null || between < BETWEEN || between > 1 - BETWEEN || lower !in beats || upper !in beats) return nearest
        val tones = tones(chord)
        val own = { from: Fraction ->
            val to = times.firstOrNull { it > from } ?: length
            val heard = soundingIn(staves, from, to)
            val all = heard.sumOf { it.second }
            if (all == 0.0) null else heard.filter { it.first in tones }.sumOf { it.second } / all
        }
        val early = own(lower) ?: return nearest
        val late = own(upper) ?: return nearest
        return when {
            late - early > OWN_NOTES -> upper
            early - late > OWN_NOTES -> lower
            else -> nearest
        }
    }

    /** The notes (pitch classes, how long each) sounding on [staves] from [from] to [to]. */
    private fun soundingIn(staves: List<MeasureStaff>, from: Fraction, to: Fraction): List<Pair<Int, Double>> =
        staves.flatMap { it.events }.mapNotNull { (it.event as? Chord)?.takeIf { c -> !c.grace } }.flatMap { chord ->
            val end = chord.onset + chord.duration.length
            val heard = minOf(end, to) - maxOf(chord.onset, from)
            if (heard <= Fraction.ZERO) emptyList()
            else chord.pitches.filterNotNull().map { Math.floorMod(STEP_PC.getValue(Pitch.STEPS[it.step]) + it.alter, 12) to heard.toDouble() }
        }

    // how far from both times around it (a share of the time between them) a chord is over neither
    private const val BETWEEN = 0.25

    // how much more of its own notes the time after (or before) must have to take it
    private const val OWN_NOTES = 0.1

    private fun Fraction.toDouble() = numerator.toDouble() / denominator

    private fun root(chord: ChordSymbol) = Math.floorMod(STEP_PC.getValue(chord.step) + chord.alter, 12)

    private fun sign(alter: Int) = when (alter) {
        -1 -> "b"
        1 -> "#"
        else -> ""
    }

    private val STEP_PC = mapOf('C' to 0, 'D' to 2, 'E' to 4, 'F' to 5, 'G' to 7, 'A' to 9, 'B' to 11)

    // how much a tone of the chord not heard at all counts against it
    private const val MISSING = 0.15

    // how much better another reading must fit to take the place of the one read
    private const val AS_READ = 0.1

    // how much better a reading with a 7 more or less must fit: a note passing by is no 7th
    private const val OTHER_WRITTEN = 0.3
}
