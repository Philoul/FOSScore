package com.musigatto.fosscore.pdfscore

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The text a page printed without its fonts draws as outlines, which the music needs read: the
 * number of a metronome mark ("♩ = 70": the note is named by [OutlineSymbols], the "= 70" is an
 * outline of no symbol), the numbers of the endings ("1. 2.", under their bracket) and the words
 * over the systems ("To Coda", "D.S. al Coda", "Rall."). Their letters are not read here: [spots]
 * says where they are, whoever has the page's pixels reads them (an OCR), and [withTexts] puts what
 * was read back as the page's text, from which the directions are read as from a PDF with fonts.
 */
object OutlineText {
    /** What a spot holds, so its reader knows what to expect: a line of [LYRICS] is read word by word, with their places. */
    enum class Kind { METRONOME, ENDING, WORDS, LYRICS }

    /**
     * A piece of text to read: where it is, and what it is. A line of lyrics has its [parts], left to
     * right: its syllables (a PDF printed without fonts draws each text it was given as one fill),
     * read apart ([spread]) so that no two are read as one word.
     */
    data class Spot(val box: Box, val kind: Kind, val parts: List<Box> = emptyList())

    /** Where the text to read is on [page] (its outlines named), left to right within each kind. */
    fun spots(page: PageDrawing): List<Spot> {
        val systems = Staves.find(page)
        val staves = systems.flatMap { it.staves }
        if (staves.isEmpty()) return emptyList()
        val fills = page.shapes.withIndex().groupBy { (i, shape) -> if (shape.fill < 0) -1 - i else shape.fill }.values
        val boxes = fills.map { fill -> fill.map { it.value.box }.reduce(::union) }
        // how many outlines each fill has: a word has several (its letters, their holes), a slur one
        val outlines = fills.map { it.size }
        val metronome = page.glyphs.filter { it.name?.startsWith(METRONOME_NOTE) == true }.mapNotNull { note ->
            val space = staves.minBy { abs(it.top - note.box.bottom) }.space
            // the outlines on the note's line, one after the other from right after it
            var right = note.box.right
            val line = mutableListOf<Box>()
            // "=" may be two short lines: part of the mark, between the note and its number
            val bars = page.lines.filter { it.isHorizontal && it.length < 2 * space }
                .map { Box(minOf(it.x1, it.x2), it.y1 - it.width / 2, maxOf(it.x1, it.x2), it.y1 + it.width / 2) }
            for (box in (boxes + bars).filter { it.centerY in note.box.top..note.box.bottom + 0.5 * space && it.left > note.box.centerX }.sortedBy { it.left }) {
                if (box.left - right > GAP * space) break
                if (box.height > TALLEST * space) continue
                line += box
                right = max(right, box.right)
            }
            line.takeIf { it.isNotEmpty() }?.reduce(::union)
        }.distinct().sortedBy { it.left }.map { Spot(it, Kind.METRONOME) }
        val endings = systems.flatMap { system -> endings(page, system.staves.first(), boxes) }.map { Spot(it, Kind.ENDING) }
        val taken = (metronome + endings).map { it.box }
        val words = systems.flatMap { system ->
            val staff = system.staves.first()
            val space = staff.space
            // the outlines over the system: letters (not slurs, not wide lines), not already taken
            val letters = boxes.filterIndexed { i, box ->
                box.bottom <= staff.top && box.top >= staff.top - REACH * space &&
                    (box.width <= LETTER * space || outlines[i] >= 2) && box.height <= TALLEST * space && min(box.width, box.height) > 1.0 &&
                    taken.none { overlaps(it, box) }
            }
            // a row of several runs on one line is lyrics or chord symbols, not the words of a
            // direction; but words wider than a chord symbol in it may be one ("To Coda" at the end
            // of the chords' line, J'ai encore rêvé d'elle)
            // letters named as music symbols (the "o", "d", "a" of "To Coda") go with the word they
            // stand in, never making one alone (a tuplet's number)
            val named = page.glyphs.map { it.box }.filter { box ->
                box.bottom <= staff.top && box.top >= staff.top - REACH * space && box.height <= TALLEST * space && taken.none { overlaps(it, box) }
            }
            withNamedLetters(lines(letters, space), named, space).groupBy { run -> Math.round(run.bottom / (0.5 * space)) }.values
                .flatMap { row -> if (row.size < LYRICS_ROW) row else row.filter { it.width >= WIDE_WORDS * space } }
        }.map { Spot(it, Kind.WORDS) }
        // the lines of lyrics under each staff: letters (and hyphens) on one line, whatever the
        // gaps between the syllables, down to the staff under it
        // the lines of lyrics: under each staff, and over the top one (a song's words written over
        // its piano part); a word over the music may be read twice, as words and as a lyric
        val lyrics = systems.flatMap { system ->
            system.staves.flatMapIndexed { s, staff ->
                val space = staff.space
                val floor = minOf(staff.bottom + LYRICS_REACH * space, (system.staves.getOrNull(s + 1)?.top ?: Double.MAX_VALUE) - space)
                fun letter(i: Int, box: Box) = box.left >= staff.left - space && (box.width <= LETTER * space || outlines[i] >= 2) &&
                    box.height <= TALLEST * space && taken.none { overlaps(it, box) }
                val under = boxes.filterIndexed { i, box -> letter(i, box) && box.top >= staff.bottom + LYRICS_FROM * space && box.bottom <= floor }
                val over = if (s > 0) emptyList() else boxes.filterIndexed { i, box -> letter(i, box) && box.bottom <= staff.top && box.top >= staff.top - REACH * space }
                // the letters named as music symbols (an "o" as a whole note) are part of their syllable
                val named = page.glyphs.map { it.box }.filter { it.left >= staff.left - space && it.height <= TALLEST * space }
                lyricLines(under, named, space) + lyricLines(over, named, space)
            }
        }
        // a line between two systems is found under the one and over the other: read once
        // (its syllables the same: two verses close together may overlap, and are two lines)
        val distinct = lyrics.fold(mutableListOf<Spot>()) { kept, spot -> kept.apply { if (none { it.parts.any { part -> part in spot.parts } }) add(spot) } }
        return metronome + endings + words + distinct
    }

    /**
     * Where each part of a line of lyrics is drawn in a picture of its parts set apart (by the
     * line's height, so a reader takes each for a word of its own): its left there, in points from
     * the picture's left; and the picture's width.
     */
    fun spread(spot: Spot): Pair<List<Double>, Double> {
        val gap = spot.box.height
        val lefts = spot.parts.runningFold(0.0) { left, part -> left + part.width + gap }
        return lefts.dropLast(1) to (lefts.lastOrNull()?.minus(gap) ?: 0.0).coerceAtLeast(0.0)
    }

    /**
     * The words read in the [spread] picture of [spot] (each its left and right there, in points,
     * and its text) given back to the parts they fall in: each part read, its box and its text (the
     * words in it, joined: a reader may cut "S'aiment" in two).
     */
    fun spreadWords(spot: Spot, words: List<Triple<Double, Double, String>>): List<Pair<Box, String>> {
        val (lefts, _) = spread(spot)
        return spot.parts.indices.mapNotNull { i ->
            val from = lefts[i]
            val to = from + spot.parts[i].width
            val gap = spot.box.height / 2
            words.filter { (l, r, _) -> (l + r) / 2 in from - gap..to + gap }.sortedBy { it.first }
                .joinToString("") { it.third.trim() }.takeIf { it.isNotEmpty() }?.let { spot.parts[i] to it }
        }
    }

    /**
     * [page] with the words read in each line of lyrics ([read]: a line's box, its words' boxes and
     * texts), each a text of its own on its line's bottom, with its width: a lyric is placed by its middle.
     */
    fun withLyrics(page: PageDrawing, read: Map<Box, List<Pair<Box, String>>>): PageDrawing = PageDrawing(
        page.width, page.height, page.glyphs, page.lines, page.shapes,
        page.texts + read.flatMap { (line, words) ->
            words.filter { it.second.isNotBlank() }.map { (box, text) -> DrawnText(text.trim(), LYRICS_FONT, box.left, line.bottom, line.height, box.width) }
        },
    )

    /** The font of a word of the lyrics read from the pixels. */
    const val LYRICS_FONT = DrawnText.READ_LYRICS_FONT

    // [letters] in lines of lyrics: at one height, the syllables of a line however far apart; each
    // line with its syllables, the [named] symbols among its letters joined to theirs
    private fun lyricLines(letters: List<Box>, named: List<Box>, space: Double): List<Spot> {
        val runs = mutableListOf<MutableList<Box>>()
        for (box in letters.sortedBy { it.left }) {
            // at the height of the run's letters (not of the box they make: two verses close
            // together would grow into one), not too far after its last
            val run = runs.firstOrNull { run ->
                val middle = run.sumOf { it.centerY } / run.size
                abs(box.centerY - middle) <= 0.5 * max(box.height, run.maxOf { it.height }) && box.left - run.maxOf { it.right } <= LYRICS_GAP * space
            }
            if (run != null) run += box else runs += mutableListOf(box)
        }
        return runs.mapNotNull { run ->
            val line = run.reduce(::union)
            // a lone dash, a tie under a note: no line of lyrics
            if (line.height < FLAT * space || line.width < space) return@mapNotNull null
            val inside = named.filter { it.left >= line.left && it.right <= line.right && it.top >= line.top - 0.2 * space && it.bottom <= line.bottom + 0.2 * space }
            // syllables touching (a letter named apart from its word) are one
            val parts = (run + inside).sortedBy { it.left }.fold(mutableListOf<Box>()) { parts, box ->
                parts.apply { if (isNotEmpty() && box.left - last().right <= TOUCH * space) this[lastIndex] = union(last(), box) else add(box) }
            }
            Spot(line, Kind.LYRICS, parts)
        }
    }

    /** [page] with the [read] text of each of its [spots] as text, written on the spot's bottom line. */
    fun withTexts(page: PageDrawing, read: Map<Box, String>): PageDrawing = PageDrawing(
        page.width, page.height, page.glyphs, page.lines, page.shapes,
        page.texts + read.map { (box, text) -> DrawnText(text, FONT, box.left, box.bottom, box.height) },
    )

    /** The font of a text read from the pixels. */
    const val FONT = DrawnText.READ_FONT

    // a symbol that is a digit: a tuplet's, a time signature's, a fingering's ("tuplet2")
    private val DIGIT = Regex("""\d$""")

    // the numbers under the endings' brackets over [staff]: as Directions.endings finds them
    private fun endings(page: PageDrawing, staff: Staff, boxes: List<Box>): List<Box> {
        val space = staff.space
        val strokes = Strokes.of(page)
        val hooks = strokes.filter { it.isVertical && it.length in 0.5 * space..3.0 * space }
        return strokes.filter { line ->
            line.isHorizontal && line.length >= 2 * space && line.y1 < staff.top - 0.5 * space && line.y1 >= staff.top - Directions.ENDING_REACH * space
        }.mapNotNull { line ->
            val left = min(line.x1, line.x2)
            val hooked = hooks.any { abs(it.x1 - left) < 0.3 * space && abs(min(it.y1, it.y2) - line.y1) <= 0.3 * space }
            if (!hooked) return@mapNotNull null
            // its digits and dot may have been named as symbols (a tuplet's 2, an augmentation dot:
            // Pas de boogie woogie's "2." was never read): a digit followed by its dot, which a
            // tuplet's number under its bracket has not (Pas de boogie woogie, page 1: a false "7.")
            val dotted = page.glyphs.filter { glyph ->
                DIGIT.containsMatchIn(glyph.name.orEmpty()) && page.glyphs.any { dot ->
                    dot.name == "augmentationDot" && dot.box.left >= glyph.box.right - 0.2 * space &&
                        dot.box.left <= glyph.box.right + space && abs(dot.box.bottom - glyph.box.bottom) <= 0.4 * space
                }
            }
            val dots = page.glyphs.filter { it.name == "augmentationDot" && dotted.any { d -> it.box.left >= d.box.right - 0.2 * space && it.box.left <= d.box.right + space } }
            val parts = boxes.filter { it.width > 0.4 * space } + (dotted + dots).map { it.box }
            parts.filter { it.left >= left - 0.2 * space && it.left <= left + 3 * space && it.top > line.y1 && it.bottom <= line.y1 + 3 * space }
                .takeIf { it.isNotEmpty() }?.reduce(::union)
        }
    }

    // [runs] of text with the [named] boxes beside them on their line, close enough to be letters of theirs
    private fun withNamedLetters(runs: List<Box>, named: List<Box>, space: Double): List<Box> {
        val out = runs.toMutableList()
        var grew = true
        val left = named.toMutableList()
        while (grew) {
            grew = false
            for (box in left.toList()) {
                val i = out.indexOfFirst { run ->
                    min(run.bottom, box.bottom) - max(run.top, box.top) >= 0.5 * min(run.height, box.height) &&
                        box.left - run.right <= GAP * space && run.left - box.right <= GAP * space
                }
                if (i >= 0) {
                    out[i] = union(out[i], box)
                    left.remove(box)
                    grew = true
                }
            }
        }
        return out
    }

    // [letters] in lines of text: side by side, at one height, close enough to be one run
    private fun lines(letters: List<Box>, space: Double): List<Box> {
        val runs = mutableListOf<Box>()
        for (box in letters.sortedBy { it.left }) {
            val i = runs.indexOfFirst { run ->
                min(run.bottom, box.bottom) - max(run.top, box.top) >= 0.5 * min(run.height, box.height) && box.left - run.right <= GAP * space
            }
            if (i >= 0) runs[i] = union(runs[i], box) else runs += box
        }
        // a lone dot or dash is no text
        return runs.filter { it.height >= FLAT * space }
    }

    private fun overlaps(a: Box, b: Box) = min(a.right, b.right) > max(a.left, b.left) && min(a.bottom, b.bottom) > max(a.top, b.top)

    private const val METRONOME_NOTE = "metNote"

    // the widest gap between two outlines of one text, the tallest of its outlines, the widest of
    // its letters (a whole word may be one fill of several outlines), and how far over its system
    // it may be, in spaces
    private const val GAP = 2.0
    private const val TALLEST = 4.0
    private const val LETTER = 3.0
    private const val REACH = 6.0

    // where lyrics are under a staff (spaces under its bottom line, as Lyrics reads them), and the
    // widest gap between two syllables of one line (a long melisma)
    private const val LYRICS_FROM = 0.5
    private const val LYRICS_REACH = 5.5
    private const val LYRICS_GAP = 12.0

    // two outlines of a line of lyrics this close (spaces) are one syllable
    private const val TOUCH = 0.05

    // this many runs of text on one line over a system are a line of lyrics
    private const val LYRICS_ROW = 4

    // how wide (in spaces) words are, in a row of lyrics or chord symbols, to be read all the same
    private const val WIDE_WORDS = 8.0

    // a run less high than this (spaces) is a dot, a dash, an "=" alone: no text. The Tab 3 read
    // dozens of "=" 0.66 space high a score, a third of a second each, at 0.6
    private const val FLAT = 0.8

    private fun union(a: Box, b: Box) = Box(min(a.left, b.left), min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom))
}
