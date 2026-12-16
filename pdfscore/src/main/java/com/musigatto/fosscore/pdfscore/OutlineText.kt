package com.musigatto.fosscore.pdfscore

import kotlin.math.abs
import kotlin.math.hypot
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
    /** What a spot holds: a tempo's number, an ending's, words, a line of lyrics, a measure's number (digits only). */
    enum class Kind { METRONOME, ENDING, WORDS, LYRICS, NUMBER }

    /**
     * A piece of text to read: where it is, and what it is. A line of lyrics has its [parts], left to
     * right: its words or syllables (their letters, closer than a word space, joined: a PDF printed
     * without fonts may draw each text as one fill, or each letter as one), read apart ([spread]) so
     * that no two are read as one word.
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
        // an octave line's "8va" is music, not text
        val taken = (metronome + endings).map { it.box } + StaffNotes.octaveMarks(page)
        val beams = stemmedBeams(page, staves.first().space)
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
                // a short run over the staff's clef is the number of the system's first measure
                .map { run -> Spot(run, if (isNumber(run, staff)) Kind.NUMBER else Kind.WORDS) }
        }
        // the lines of lyrics: under each staff, and over the top one (a song's words written over
        // its piano part); a word over the music may be read twice, as words and as a lyric
        // the letters named as music symbols (an "o" as a whole note) are part of their syllable,
        // and so are the letters drawn as short lines (an "l")
        val strokes = letterLines(page.lines, staves.first().space)
            .map { Box(minOf(it.x1, it.x2) - it.width / 2, minOf(it.y1, it.y2), maxOf(it.x1, it.x2) + it.width / 2, maxOf(it.y1, it.y2)) }
        // a chord whose letters are all named as symbols ("B♭" as a tuplet's 8 and a flat) is a
        // letter all the same: an accidental never follows a tuplet's number, raised by it; nor does
        // another number ("F4" as a 9 and a 4)
        val namedChords = page.glyphs.filter { it.name?.startsWith("tuplet") == true }.mapNotNull { digit ->
            val space = staves.minBy { abs(it.top - digit.box.bottom) }.space
            page.glyphs.firstOrNull { sign ->
                (sign.name in ACCIDENTALS || sign !== digit && sign.name?.startsWith("tuplet") == true) &&
                    sign.box.left >= digit.box.right - SIGN_GAP * space && sign.box.left <= digit.box.right + SIGN_GAP * space &&
                    sign.box.bottom <= digit.box.bottom - SIGN_RAISED * space
            }?.let { union(digit.box, it.box) }
        }
        // a word drawn as one outline, its letters all named as symbols ("B♭7♯5" as a tuplet's 9, a
        // flat, a 7 and a sharp): the outline holds a tuplet's number and more symbols side by side,
        // which a slur over its notes' marks never does; each a letter
        val namedWords = page.shapes.flatMap { shape ->
            val box = shape.box
            val space = staves.minBy { abs(it.top - box.bottom) }.space
            if (box.height > NAMED_WORD_HEIGHT * space || box.width > NAMED_WORD_WIDTH * space) return@flatMap emptyList()
            val inside = page.glyphs.filter { it.box.left >= box.left && it.box.right <= box.right && it.box.top >= box.top && it.box.bottom <= box.bottom }
            if (inside.size < 2 || inside.none { it.name?.startsWith("tuplet") == true }) emptyList() else inside.map { it.box }
        }
        // a beam is no letter, but what touches it may be (the "f" of "mf" under one)
        val pieces = page.shapes.map { it.box }.filter { box -> beams.none { within(box, it) } } + namedChords + namedWords
        val lyrics = systems.flatMap { system ->
            val first = system.staves.first()
            // each outline a letter (or a letter's piece): one fill may draw letters of two verses
            // (their hyphens as one path), and grown into one box they made one line of both
            fun letters(staff: Staff) = pieces.filter { box ->
                box.left >= staff.left - staff.space && box.width <= LETTER * staff.space && box.height <= TALLEST * staff.space && taken.none { overlaps(it, box) }
            }
            fun named(staff: Staff) = (page.glyphs.map { it.box } + strokes).filter { it.left >= staff.left - staff.space && it.height <= TALLEST * staff.space }
            val under = system.staves.flatMapIndexed { s, staff ->
                // between a voice and the keyboard under it, a line deeper than its lyrics is words
                // ("rall."): they may say how to play, never be sung
                val voice = system.braces.none { s in it }
                val overKeyboard = voice && system.braces.any { it.first == s + 1 && it.last > s + 1 }
                val (kept, deeper) = verses(staff, staves, letters(staff), named(staff), voice)
                kept + if (overKeyboard) deeper.map { Spot(it.box, Kind.WORDS) } else emptyList()
            }
            // what is over the top staff is read too: whether it is sung (or chord symbols) is
            // told by its words ([Lyrics]); a line of marks under a staff may look like lyrics here
            val over = lyricLines(letters(first).filter { box -> box.bottom <= first.top && box.top >= first.top - REACH * first.space }, named(first), first.space)
            under + over
        }
        // a line between two systems is found under the one and over the other: read once
        // (its syllables the same: two verses close together may overlap, and are two lines)
        val distinct = lyrics.fold(mutableListOf<Spot>()) { kept, spot -> kept.apply { if (none { it.parts.any { part -> part in spot.parts } }) add(spot) } }
        return metronome + endings + words + distinct
    }

    /** Whether [run], over [staff], is where a measure number is printed: short, over its clef. */
    private fun isNumber(run: Box, staff: Staff): Boolean {
        val space = staff.space
        return run.width <= NUMBER_WIDTH * space && run.left > staff.left - NUMBER_REACH * space && run.left < staff.left + NUMBER_REACH * space &&
            run.bottom >= staff.top - NUMBER_HEIGHT * space
    }

    /**
     * The lines of lyrics under [staff] ([letters]: the page's; [named]: its letters named as
     * symbols), down to the staff under it ([staves]: the page's): the first within [LYRICS_REACH]
     * of it ([LYRICS_LOW_REACH] for a [voice] with none nearer), then the verses stacked under
     * them, each right under the one before; and the lines deeper than those.
     */
    private fun verses(staff: Staff, staves: List<Staff>, letters: List<Box>, named: List<Box>, voice: Boolean): Pair<List<Spot>, List<Spot>> {
        val space = staff.space
        val from = staff.bottom + LYRICS_FROM * space
        val floor = minOf(staff.bottom + VERSES_REACH * space, (staves.filter { it.top > staff.bottom }.minOfOrNull { it.top } ?: Double.MAX_VALUE) - space)
        val lines = lyricLines(letters.filter { it.top >= from && it.bottom <= floor }, named, space, named.filter { it.top >= staff.bottom + SYMBOLS_FROM * space && it.bottom <= floor })
        val kept = lines.filter { it.box.bottom <= staff.bottom + LYRICS_REACH * space }
            .ifEmpty { if (!voice) emptyList() else lines.filter { it.box.bottom <= staff.bottom + LYRICS_LOW_REACH * space } }.toMutableList()
        for (line in lines.filter { it !in kept }.sortedBy { it.box.top }) {
            if (kept.isNotEmpty() && line.box.top <= kept.maxOf { it.box.bottom } + VERSE_GAP * space) kept += line
        }
        return lines.partition { it in kept }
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
     * words in it, joined: a reader may cut "S'aiment" in two); words read well apart in one part
     * come back each with its own box, where it was read; a part read as nothing, its text empty.
     */
    fun spreadWords(spot: Spot, words: List<Triple<Double, Double, String>>): List<Pair<Box, String>> {
        val (lefts, _) = spread(spot)
        return spot.parts.indices.flatMap { i ->
            val part = spot.parts[i]
            val from = lefts[i]
            val to = from + part.width
            val gap = spot.box.height / 2
            val inPart = words.filter { (l, r, t) -> t.isNotBlank() && (l + r) / 2 in from - gap..to + gap }.sortedBy { it.first }
            // words read well apart in one part (a part holds a whole word or more) are words of
            // their own, each where it was read; closer, the reader cut one word
            val groups = inPart.fold(mutableListOf<MutableList<Triple<Double, Double, String>>>()) { groups, word ->
                groups.apply { if (isNotEmpty() && word.first - last().last().second < WORD_APART * spot.box.height) last() += word else add(mutableListOf(word)) }
            }
            if (groups.size <= 1) {
                // a part read as nothing stays, its text empty: in a row of chords it is read again
                listOf(part to inPart.joinToString("") { it.third.trim() })
            } else {
                groups.map { group ->
                    val left = (part.left + group.first().first - from).coerceIn(part.left, part.right)
                    val right = (part.left + group.last().second - from).coerceIn(left, part.right)
                    Box(left, part.top, right, part.bottom) to group.joinToString("") { it.third.trim() }
                }
            }
        }
    }

    /**
     * The parts of each line read ([lines]: its box, each part's box and text) to read again alone,
     * drawn larger: in a row of chord symbols, the parts not read as one. A chord's small raised
     * signs are read badly at the size lyrics are: "Cm7(b5)" and "F7" side by side were read
     * "Cm765) 7". The row is judged over all the lines on its level: chords far apart are each a
     * line of their own, and one alone misread ("[6" for a "C") was no row.
     */
    fun toReadAgain(lines: Map<Box, List<Pair<Box, String>>>): Map<Box, List<Int>> {
        val level = { a: Box, b: Box -> min(a.bottom, b.bottom) - max(a.top, b.top) >= 0.5 * min(a.height, b.height) }
        return lines.mapValues { (box, placed) ->
            val row = lines.filterKeys { level(it, box) }.values.flatten().sortedBy { it.first.left }
            if (!ChordSymbols.isRow(row.map { it.second }.filter { it.isNotBlank() })) emptyList()
            else placed.indices.filter { ChordSymbols.parse(placed[it].second) == null }
        }
    }

    /**
     * [page] with the words read in each line of lyrics ([read]: a line's box, its words' boxes and
     * texts), each a text of its own on its line's bottom, with its width: a lyric is placed by its middle.
     */
    fun withLyrics(page: PageDrawing, read: Map<Box, List<Pair<Box, String>>>): PageDrawing {
        // a digit in a line of lyrics read is one of its letters, named a tuplet's number by its
        // look: no symbol, but drawn all the same (a chord's raised 4 or 7 after its letters)
        val letters = page.glyphs.filter { glyph ->
            glyph.name?.startsWith("tuplet") == true &&
                read.any { (line, words) -> words.any { it.second.isNotBlank() } && glyph.box.centerX in line.left..line.right && glyph.box.centerY in line.top..line.bottom }
        }.toSet()
        return withLyrics(page, read, letters)
    }

    private fun withLyrics(page: PageDrawing, read: Map<Box, List<Pair<Box, String>>>, letters: Set<DrawnGlyph>): PageDrawing = PageDrawing(
        page.width, page.height,
        page.glyphs.filterNot { it in letters },
        page.lines,
        page.shapes + letters.map { glyph ->
            val box = glyph.box
            DrawnShape(listOf(Point(box.left, box.top), Point(box.right, box.top), Point(box.right, box.bottom), Point(box.left, box.bottom)), false)
        },
        page.texts + read.flatMap { (line, words) ->
            val small = words.any { (_, text) -> text.any { it.isLowerCase() } }
            words.filter { it.second.isNotBlank() }.map { (box, text) -> DrawnText(cased(text.trim(), small), LYRICS_FONT, box.left, line.bottom, line.height, box.width) }
        },
    )

    /**
     * [word] in small letters when read all in capitals that look like small ones but for their
     * size (c, o, s, v, w, x, z, accented or not) in a line with [small] letters: the text reader
     * cannot tell "CÒ" from "cò".
     */
    private fun cased(word: String, small: Boolean): String {
        val letters = word.filter { it.isLetter() }
        val plain = java.text.Normalizer.normalize(letters, java.text.Normalizer.Form.NFD).filter { it.isLetter() }
        return if (small && letters.length >= 2 && letters.all { it.isUpperCase() } && plain.all { it in SAME_SHAPE }) word.lowercase() else word
    }

    // the capitals shaped as their small letters
    private const val SAME_SHAPE = "COSVWXZ"

    /** The font of a word of the lyrics read from the pixels. */
    const val LYRICS_FONT = DrawnText.READ_LYRICS_FONT

    // [letters] in lines of lyrics: at one height, the syllables of a line however far apart; each
    // line with its syllables, the [named] symbols among its letters joined to theirs. The
    // [symbols] (letters named as music symbols where lyrics are written: a word may have no other
    // letter, "je" as a parenthesis and a circled x head) are letters too, in a line that has others
    private fun lyricLines(letters: List<Box>, named: List<Box>, space: Double, symbols: List<Box> = emptyList()): List<Spot> {
        val runs = mutableListOf<MutableList<Box>>()
        // the small marks (an apostrophe, an i's dot, an accent, a hyphen) set no line's height:
        // each goes to the line whose letters it stands among
        val (marks, body) = (letters + symbols).partition { it.height < MARK * space }
        for (box in body.sortedBy { it.left }) {
            // at the height of the run's letters (not of the box they make: two verses close
            // together would grow into one), not too far after its last
            // (of the lines it may be of, the one whose middle is nearest: a measure number a little
            // lower at the line's start took the small letters after a capital)
            fun middle(run: List<Box>) = run.sumOf { it.centerY } / run.size
            val run = runs.filter { run ->
                abs(box.centerY - middle(run)) <= 0.5 * max(box.height, run.maxOf { it.height }) && box.left - run.maxOf { it.right } <= LYRICS_GAP * space
            }.minByOrNull { abs(box.centerY - middle(it)) }
            if (run != null) run += box else runs += mutableListOf(box)
        }
        for (mark in marks) {
            fun height(run: List<Box>) = max(0.0, max(run.minOf { it.top } - mark.centerY, mark.centerY - run.maxOf { it.bottom }))
            // among the lines it may be of, the one whose middle is nearest: two verses close
            // together, a mark at the top of the lower one's letters is within the upper one's descenders
            runs.filter { run -> mark.left >= run.minOf { it.left } - LYRICS_GAP * space && mark.right <= run.maxOf { it.right } + LYRICS_GAP * space && height(run) <= MARK * space }
                .minByOrNull { run -> abs(mark.centerY - run.sumOf { it.centerY } / run.size) }?.add(mark)
        }
        val drawn = letters.toSet()
        val lettered = runs.filter { run -> run.any { it in drawn } }
        // a word of letters all named as symbols ("ça": a tuplet's 9 and a circled x head) is of
        // the line whose letters stand on its baseline (the bottom of its letters without descender)
        val onBaseline = runs.filter { run ->
            run !in lettered && run.minOf { it.bottom }.let { base -> lettered.any { line -> line.any { it in drawn && abs(it.bottom - base) <= BASELINE * space } } }
        }
        return runs.filter { it in lettered || it in onBaseline }.mapNotNull { run ->
            // a lone dash, a tie under a note: no line of lyrics
            run.reduce(::union).takeIf { it.height >= FLAT * space && it.width >= space } ?: return@mapNotNull null
            // the letters named as music symbols at the run's height, among its letters or next to
            // them (a "J" named a tuplet's 6 at the line's start), are letters of it
            val middle = run.sumOf { it.centerY } / run.size
            val height = run.maxOf { it.height }
            val letters = run.toMutableList()
            var near = named.filter { abs(it.centerY - middle) <= 0.5 * max(height, it.height) && it !in letters }
            while (true) {
                val joined = near.filter { box -> letters.any { it.left - box.right <= NAMED_NEAR * space && box.left - it.right <= NAMED_NEAR * space } }
                if (joined.isEmpty()) break
                letters += joined
                near = near - joined.toSet()
            }
            // the letters of one word (closer than a word space: a PDF may draw each letter as a
            // fill of its own) are one part, read as one word
            val tall = letters.filter { it.height >= MARK * space }.ifEmpty { letters }.sortedBy { it.height }
            val word = WORD_GAP * tall[tall.size / 2].height
            val parts = letters.sortedBy { it.left }.fold(mutableListOf<Box>()) { parts, box ->
                parts.apply { if (isNotEmpty() && box.left - last().right <= max(word, TOUCH * space)) this[lastIndex] = union(last(), box) else add(box) }
            }
            Spot(parts.reduce(::union), Kind.LYRICS, parts)
        }
    }

    /**
     * The [lines] short enough to be a letter (an "l"), but no piece of a longer path: a curve (a
     * tie, a slur) may be drawn as short straight pieces end to end, which taken for letters joined
     * a line of lyrics one after the other.
     */
    private fun letterLines(lines: List<DrawnLine>, space: Double): List<DrawnLine> {
        val short = lines.filter { it.length <= LETTER_LINE * space }
        val cell = JOINED * space
        val parent = IntArray(short.size) { it }
        fun root(i: Int): Int {
            var r = i
            while (parent[r] != r) r = parent[r]
            parent[i] = r
            return r
        }
        // the ends of the lines, by cell: two ends in one cell or next cells, close enough, are joined
        val ends = HashMap<Long, MutableList<Int>>()
        fun key(cx: Long, cy: Long) = (cx shl 32) xor (cy and 0xffffffffL)
        short.forEachIndexed { i, line ->
            for ((x, y) in listOf(line.x1 to line.y1, line.x2 to line.y2)) {
                val cx = Math.floor(x / cell).toLong()
                val cy = Math.floor(y / cell).toLong()
                for (dx in -1L..1L) for (dy in -1L..1L) ends[key(cx + dx, cy + dy)]?.forEach { j ->
                    val other = short[j]
                    if (hypot(other.x1 - x, other.y1 - y) <= cell || hypot(other.x2 - x, other.y2 - y) <= cell) parent[root(j)] = root(i)
                }
                ends.getOrPut(key(cx, cy)) { mutableListOf() } += i
            }
        }
        val paths = short.indices.groupBy { root(it) }.values.associate { path ->
            root(path.first()) to path.map { short[it] }.let { p -> max(p.maxOf { max(it.x1, it.x2) } - p.minOf { min(it.x1, it.x2) }, p.maxOf { max(it.y1, it.y2) } - p.minOf { min(it.y1, it.y2) }) }
        }
        return short.filterIndexed { i, _ -> (paths[root(i)] ?: 0.0) <= LETTER_LINE * space }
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

    /**
     * The beams of [page] a stem ends on: music, not a letter, however short (one under a staff
     * was read "ln" as a syllable).
     */
    private fun stemmedBeams(page: PageDrawing, space: Double): List<Box> {
        val stems = page.lines.filter { it.isVertical && it.length >= space }
        return Rhythms.beams(page, space).filter { beam ->
            stems.any { stem ->
                val x = stem.x1
                x >= beam.left - STEM_ON_BEAM * space && x <= beam.right + STEM_ON_BEAM * space &&
                    (abs(stem.y1 - beam.yAt(x)) <= space || abs(stem.y2 - beam.yAt(x)) <= space)
            }
        }.map { Box(it.left - STEM_ON_BEAM * space, minOf(it.yLeft, it.yRight) - space / 2, it.right + STEM_ON_BEAM * space, maxOf(it.yLeft, it.yRight) + space / 2) }
    }

    private fun within(box: Box, around: Box): Boolean =
        box.left >= around.left && box.right <= around.right && box.top >= around.top && box.bottom <= around.bottom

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

    // a chord's raised sign named as an accidental: this near its letter (in spaces), its bottom this far over the letter's at least
    // the most a word drawn as one outline, its letters named as symbols, spans (spaces)
    private const val NAMED_WORD_HEIGHT = 3.0
    private const val NAMED_WORD_WIDTH = 8.0

    // how far past a beam's end its stem may stand (spaces)
    private const val STEM_ON_BEAM = 0.2

    private const val SIGN_GAP = 0.6
    private const val SIGN_RAISED = 0.3
    private val ACCIDENTALS = setOf("accidentalFlat", "accidentalSharp", "accidentalNatural")
    private const val TALLEST = 4.0
    private const val LETTER = 3.0
    private const val REACH = 6.0

    // where lyrics are under a staff (spaces under its bottom line, as Lyrics reads them), and the
    // widest gap between two syllables of one line (a long melisma). With no line that near, the
    // first one is looked for down to Lyrics' band: a voice's low notes push its lyrics down (5.7
    // spaces, Leidenstadt measure 31, never read); marks there under lyrics nearer are no verse
    private const val LYRICS_FROM = 0.5
    private const val LYRICS_REACH = 5.5
    private const val LYRICS_LOW_REACH = 6.0
    private const val LYRICS_GAP = 12.0

    // two outlines of a line of lyrics this close (spaces) are one syllable
    private const val TOUCH = 0.05

    // letters of a line of lyrics closer than this (in the height of its middle letter) are one
    // word: a word space is about half a letter's height, the letters of a word a fifth at most
    private const val WORD_GAP = 0.4

    // a letter named as a music symbol this close (spaces) to a letter of a line of lyrics is one of its letters
    private const val NAMED_NEAR = 1.0

    // a line this short (spaces) may be a letter (an "l"), joined to the letters of a line of lyrics it stands among
    private const val LETTER_LINE = 2.0

    // two lines whose ends are this close (spaces) are pieces of one path
    private const val JOINED = 0.05

    // a word of named letters whose bottom is this close (spaces) to a line's letters stands on its baseline
    private const val BASELINE = 0.2

    // an outline of a line of lyrics less high than this (spaces) is a mark (an apostrophe, a dot, a hyphen), no letter
    private const val MARK = 0.6

    // how deep under a staff (spaces) verses stacked under its first line of lyrics are read
    private const val VERSES_REACH = 12.0

    // a line of lyrics this close (spaces) under another is the next verse
    private const val VERSE_GAP = 1.5

    // where under a staff (spaces) a music symbol may be a letter of the lyrics: a note's head nearer is a note
    private const val SYMBOLS_FROM = 1.5

    // two words read in one part this far apart (in the line's height) are two words: the reader
    // cuts a word ("S'" "aiment") with a smaller gap
    private const val WORD_APART = 0.5

    // this many runs of text on one line over a system are a line of lyrics
    private const val LYRICS_ROW = 4

    // how wide (in spaces) words are, in a row of lyrics or chord symbols, to be read all the same
    private const val WIDE_WORDS = 8.0

    // a run less high than this (spaces) is a dot, a dash, an "=" alone: no text. The Tab 3 read
    // dozens of "=" 0.66 space high a score, a third of a second each, at 0.6
    private const val FLAT = 0.8

    // a measure number (in spaces): at most this wide (three digits), from this far around the
    // staff's start (over its clef), its foot this close over the staff
    private const val NUMBER_WIDTH = 4.0
    private const val NUMBER_REACH = 4.0
    private const val NUMBER_HEIGHT = 5.0

    private fun union(a: Box, b: Box) = Box(min(a.left, b.left), min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom))
}
