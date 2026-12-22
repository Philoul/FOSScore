package com.musigatto.fosscore.pdfscore

import com.musigatto.fosscore.pdfscore.music.NoteType
import kotlin.math.abs

/** Something written over a system, held from [x]: a tempo, words. */
sealed interface Direction {
    val x: Double
}

/** A metronome mark: [perMinute] [beat]s a minute, the beat [dots] times dotted ("♩. = 40"). */
data class TempoMark(override val x: Double, val beat: NoteType, val dots: Int, val perMinute: Int) : Direction

/**
 * Words that say how to play the music ("Rall.", "a tempo", "cresc.", "D.S. al Coda"): over it, or
 * [below] the staff (between a keyboard's staves: "caisse claire").
 */
data class Words(override val x: Double, val text: String, val below: Boolean = false) : Direction

/**
 * A chord symbol over the music ("Gb/Ab"), where it is written; [unread] when it was read from the
 * pixels and a raised mark is drawn right after its letters (a 7 its reading left out: "Bm" for Bm7);
 * [guessedSeven] when its 7 is only a mark the text reader left right after a flat it read "P"
 * ("GP?": maybe that flat read as two marks, the Gb of J'ai encore rêvé d'elle).
 */
data class Harmony(override val x: Double, val chord: ChordSymbol, val unread: Boolean = false, val guessedSeven: Boolean = false) : Direction

/** A sign a jump goes to: a segno ("D.S." jumps back to it) or a coda ("To Coda" jumps on to it). */
data class Mark(override val x: Double, val kind: Kind) : Direction {
    enum class Kind { SEGNO, CODA }
}

/**
 * An ending (a first or second time): the bracket over the measures from [x] to [right], played
 * the times its [numbers] say ("1", "1, 2"); [closed] when the bracket has a hook at its end too
 * (an open one is the last ending).
 */
data class Ending(val x: Double, val right: Double, val numbers: String, val closed: Boolean)

/**
 * Reads what is written over each system: metronome marks (a note symbol, maybe dotted, then
 * "= 62") and tempo or expression words. Words are told from lyrics by what they say (the fonts'
 * names say nothing in every PDF): only the usual tempo and expression words are directions.
 */
object Directions {
    /** Each system's directions, left to right, as [Staves.find] gives the systems. */
    /**
     * The words written between the staves of a keyboard under a voice ([system], by staff): no
     * lyric is sung there ([Lyrics]), but a line of words says how to play ("caisse claire",
     * "cresc."); they go under its upper staff. Accents and the like read as letters ("a", "TT")
     * are no words: a line of them has a word of three letters at least, and letters only.
     * The tempo and expression words between the voice right over it and its upper staff ("rall.",
     * "a tempo", among the voice's lyrics) go over that staff.
     */
    fun between(page: PageDrawing, system: StaffSystem): List<List<Direction>> {
        val voices = system.staves.indices.any { s -> system.braces.none { s in it } }
        return system.staves.indices.map { s ->
            if (!voices || system.braces.none { it.first == s && it.last > s }) return@map emptyList()
            val upper = system.staves[s]
            val lower = system.staves[s + 1]
            val space = upper.space
            val over = system.staves.getOrNull(s - 1)?.takeIf { system.braces.none { (s - 1) in it } }?.let { voice ->
                words(page.texts.filter { it.y > voice.bottom + 0.5 * space && it.y < upper.top && it.x >= upper.left && it.x <= upper.right }, space)
            }.orEmpty()
            val texts = page.texts.filter { it.y > upper.bottom + 0.5 * space && it.y <= lower.top + 0.5 * space && it.x >= upper.left && it.x <= upper.right }
            val rows = mutableListOf<MutableList<DrawnText>>()
            for (text in texts.sortedBy { it.y }) {
                rows.lastOrNull()?.takeIf { text.y - it.first().y <= ROW * space }?.add(text) ?: rows.add(mutableListOf(text))
            }
            over + rows.flatMap { row ->
                // the words of a row close to each other are one line of them
                val lines = mutableListOf<MutableList<DrawnText>>()
                for (text in row.sortedBy { it.x }) {
                    val last = lines.lastOrNull()?.last()
                    val end = last?.let { it.x + (it.width ?: (CHAR_WIDTH * it.size * it.text.length)) }
                    if (end != null && text.x - end <= LINE_GAP * space) lines.last() += text else lines += mutableListOf(text)
                }
                lines.map { line -> Words(line.first().x, line.joinToString(" ") { it.text.trim() }, below = true) }
            }.filter { isPlaying(it.text) }
        }
    }

    // a line of words, not of accents, slurs or ledger lines read as letters ("TT", "Use"):
    // letters only, a word of four at least, or one of the short words that say how to play
    private fun isPlaying(text: String): Boolean {
        val tokens = text.split(Regex("""\s+""")).filter { it.isNotEmpty() }
        return tokens.isNotEmpty() && tokens.all { t -> t.all { it.isLetter() || it in ".'’-" } } &&
            tokens.any { t -> t.count { it.isLetter() } >= 4 || t.trimEnd('.').lowercase() in SHORT_PLAYING }
    }

    /**
     * The tempo and expression words among [texts] (lyrics, chords around them), left to right: a
     * word read apart from the one after it on its line ("a", "tempo") is one with it.
     */
    private fun words(texts: List<DrawnText>, space: Double): List<Words> {
        val phrases = phrases(texts, space)
        val followers = phrases.values.toSet()
        return texts.filter { it !in followers }.mapNotNull { text ->
            phrases[text]?.let { Words(text.x, text.text.trim() + " " + it.text.trim()) }
                ?: Words(text.x, text.text.trim()).takeIf { isWords(text.text) }
        }.sortedBy { it.x }
    }

    /**
     * The words of [texts] that are no direction alone but are one with the word right after them
     * on their line ("a" of "a tempo", read apart from the pixels), with that word: no lyrics.
     */
    fun phrases(texts: List<DrawnText>, space: Double): Map<DrawnText, DrawnText> = texts.filterNot { isWords(it.text) }.mapNotNull { text ->
        val end = text.x + (text.width ?: (CHAR_WIDTH * text.size * text.text.length))
        texts.filter { it !== text && abs(it.y - text.y) <= SAME_LINE * space && it.x > text.x && it.x - end <= PHRASE_GAP * space }
            .minByOrNull { it.x }
            ?.takeIf { isWords(text.text.trim() + " " + it.text.trim()) }
            ?.let { text to it }
    }.toMap()

    // how far apart (in spaces) two words of one direction are, at most; how far off their line
    private const val PHRASE_GAP = 1.5
    private const val SAME_LINE = 0.3

    // the short words that say how to play
    private val SHORT_PLAYING = setOf("rit", "rall", "dim", "pizz", "arco", "sim", "solo", "cresc", "decresc", "accel")

    // the gap (in spaces) between two words of one line written between staves
    private const val LINE_GAP = 3.0

    fun read(page: PageDrawing, systems: List<StaffSystem>): List<List<Direction>> = systems.map { system ->
        val staff = system.staves.first()
        val space = staff.space
        val over = { y: Double -> y < staff.top && y >= staff.top - REACH * space }
        // over this system only: two systems may stand side by side on one row (a coda after a gap)
        val across = { x: Double -> x >= staff.left - 2 * space && x <= staff.right }
        // a metronome mark may stand over the chord symbols, higher than words
        val tempos = page.glyphs.filter { it.box.bottom < staff.top && it.box.bottom >= staff.top - ENDING_REACH * space && across(it.box.left) }.mapNotNull { note ->
            val beat = BEATS[note.name] ?: return@mapNotNull null
            val dots = page.glyphs.count { dot ->
                dot.name == "metAugmentationDot" && dot.box.left >= note.box.right - 0.1 * space &&
                    dot.box.left <= note.box.right + 1.5 * space && abs(dot.box.centerY - note.box.bottom) <= space
            }
            page.texts.filter { it.x >= note.box.right - 0.5 * space && it.x <= note.box.right + 4 * space && abs(it.y - note.box.bottom) <= space }
                .minByOrNull { it.x }
                ?.let { PER_MINUTE.find(it.text)?.groupValues?.get(1)?.toIntOrNull() }
                ?.let { TempoMark(note.box.left, beat, dots, it) }
        }
        // the same words read twice at one place (outlines read as words and as a line of text), or
        // whole once and their first words alone once ("To Coda", "To"): once, whole
        fun within(short: Words, long: Words) = abs(short.x - long.x) <= TWICE * space &&
            (long.text.equals(short.text, ignoreCase = true) || long.text.lowercase().startsWith(short.text.lowercase() + " "))
        val words = words(page.texts.filter { over(it.y) && across(it.x) }, space)
            .fold(listOf<Words>()) { kept, w ->
                when {
                    kept.any { within(w, it) } -> kept
                    else -> kept.filterNot { within(it, w) }.let { rest -> rest + w.copy(x = kept.firstOrNull { within(it, w) }?.x ?: w.x) }
                }
            }
        // what is drawn by the chords: their outlines, and those named as symbols by their look (a
        // raised 7 named a tuplet's 7), each one fill of its own
        val drawn = page.shapes + page.glyphs.map { glyph ->
            val box = glyph.box
            DrawnShape(listOf(Point(box.left, box.top), Point(box.right, box.top), Point(box.right, box.bottom), Point(box.left, box.bottom)), false)
        }
        val harmonies = harmonies(page.texts.filter { over(it.y) && across(it.x) }, space, drawn)
        val marks = page.glyphs.filter { over(it.box.bottom) && across(it.box.left) }.mapNotNull { glyph ->
            when (glyph.name) {
                "segno" -> Mark(glyph.box.left, Mark.Kind.SEGNO)
                "coda", "codaSquare" -> Mark(glyph.box.left, Mark.Kind.CODA)
                else -> null
            }
        }
        // a coda or segno in the margin left of the system, by any of its staves: its start
        val bottom = system.staves.last().lineYs.last()
        val margin = page.glyphs.filter { glyph ->
            glyph.box.right <= staff.left + 0.5 * space && glyph.box.right >= staff.left - MARGIN_REACH * space &&
                glyph.box.bottom >= staff.top - space && glyph.box.top <= bottom + space
        }.mapNotNull { glyph ->
            when (glyph.name) {
                "segno" -> Mark(staff.left, Mark.Kind.SEGNO)
                "coda", "codaSquare" -> Mark(staff.left, Mark.Kind.CODA)
                else -> null
            }
        }
        (tempos + words + harmonies + marks + margin).sortedBy { it.x }
    }

    /**
     * The chord symbols of [texts] (over a staff): their words in rows, each word where it is
     * written (by its share of a text read with its width, else by its characters); a row of chords
     * ([ChordSymbols.isRow]) gives one for each, the same chord read twice at one place once. A
     * chord read from the pixels with a raised mark of [drawn] right after its letters is [Harmony.unread].
     */
    private fun harmonies(texts: List<DrawnText>, space: Double, drawn: List<DrawnShape> = emptyList()): List<Harmony> {
        val words = texts.flatMap { text ->
            val read = text.text
            val char = text.width?.let { it / read.length.coerceAtLeast(1) } ?: (CHAR_WIDTH * text.size)
            val pixels = text.font == DrawnText.READ_FONT || text.font == DrawnText.READ_LYRICS_FONT
            Regex("""\S+""").findAll(read).map { m -> Triple(text.y, text.x + m.range.first * char, m.value) to Triple(char, pixels, text.width != null) }.toList()
        }
        val rows = mutableListOf<MutableList<Pair<Triple<Double, Double, String>, Triple<Double, Boolean, Boolean>>>>()
        for (word in words.sortedBy { it.first.first }) {
            val row = rows.lastOrNull()?.takeIf { word.first.first - it.first().first.first <= ROW * space }
            if (row != null) row += word else rows += mutableListOf(word)
        }
        /**
         * A chord as read: from a text of [signs] characters starting at [start], a mark taken for a
         * sign in it if [guessed]; its middle [measured] if the text was read with its width.
         */
        data class Read(val harmony: Harmony, val signs: Int, val guessed: Boolean, val start: Double, val measured: Boolean)
        val found = rows.flatMap { row ->
            val ordered = row.sortedBy { it.first.second }
            // a row of chords may say how to play too ("rall.", "a tempo"): those words are no chords
            if (!ChordSymbols.isRow(ordered.map { it.first.third }.filterNot { isWords(it) })) return@flatMap emptyList()
            ordered.mapNotNull { (word, how) ->
                val (y, left, text) = word
                val (char, pixels, measured) = how
                val chord = ChordSymbols.withoutNumber(text)
                val symbol = ChordSymbols.parse(chord) ?: ChordSymbols.parse(chord.trimEnd('?', '’', '\'', ')', '.')) ?: return@mapNotNull null
                val start = left + (text.length - chord.length) * char
                // where it stands: its middle, as a chord is written centred over its beat (it may
                // start left of it, before the barline of its measure: Gb/Ab over measure 53 of
                // J'ai encore rêvé d'elle went into 52)
                // its 7 only a mark right after a flat read "P": maybe that flat's outline read twice
                val guessedSeven = '7' in symbol.written && FLAT_THEN_MARK.matches(chord)
                val harmony = Harmony(start + chord.length * char / 2, symbol, pixels && raisedAfter(start + chord.substringBefore('/').length * char, start, y, space, drawn), guessedSeven)
                Read(harmony, chord.length, chord.any { it in GUESSED }, start, measured)
            }
        }
        // one chord read twice, with more of its signs one time ("Bm’" and "Bm"), is as read with
        // them; and it left a mark unread if either reading did (a word read alone has no width:
        // its end guessed short of the mark). Read once with a mark guessed a sign ("A’", a flat)
        // and once with as many signs read ("A4"), it is as read: the guess was wrong. Both start
        // at one place (the middle of a word read alone is guessed), the one read with its width
        // says where its middle is
        return found.sortedBy { it.start }.fold(listOf<Read>()) { kept, read ->
            val h = read.harmony
            val same = kept.indexOfFirst {
                abs(it.start - read.start) <= TWICE * space &&
                    (sameChord(it.harmony.chord, h.chord) || it.harmony.chord.step == h.chord.step && it.guessed != read.guessed)
            }
            if (same < 0) return@fold kept + read
            val other = kept[same]
            val fuller = when {
                sameChord(other.harmony.chord, h.chord) -> if (h.chord.written.length > other.harmony.chord.written.length) read else other
                read.signs != other.signs -> if (read.signs > other.signs) read else other
                else -> if (read.guessed) other else read
            }
            val unread = other.harmony.unread || h.unread
            val guessedSeven = other.harmony.guessedSeven && h.guessedSeven
            val placed = if (read.measured && !other.measured) read else other
            kept.toMutableList().also {
                it[same] = fuller.copy(harmony = fuller.harmony.copy(x = placed.harmony.x, unread = unread, guessedSeven = guessedSeven), start = placed.start, measured = placed.measured)
            }
        }.map { it.harmony }
    }

    /** Whether [a] and [b] are one chord read with fewer or more of its signs: one root, one bass, one's kind the start of the other's. */
    private fun sameChord(a: ChordSymbol, b: ChordSymbol) = a.step == b.step && a.alter == b.alter && a.bassStep == b.bassStep && a.bassAlter == b.bassAlter &&
        (a.written.startsWith(b.written) || b.written.startsWith(a.written))

    /**
     * Whether a small mark of [drawn] stands raised off the baseline [y] of a chord's letters (from
     * [start] to [end]), at or right after them: its 7 or other raised number. The hole of a
     * letter ("A", "B") is no mark: drawn with it (one fill), in it. The baseline is that of its
     * first letter as drawn where the text reader put it lower (its line read with a measure's
     * number: the letters themselves were raised).
     */
    private fun raisedAfter(end: Double, start: Double, y: Double, space: Double, drawn: List<DrawnShape>): Boolean {
        val first = drawn.filter { abs(it.box.left - start) <= FIRST_LETTER * space && it.box.bottom in y - RAISED_TOP * space..y && it.box.height >= RAISED * space }
        val base = first.maxOfOrNull { it.box.bottom } ?: y
        return raisedOff(base, end, start, space, drawn)
    }

    private fun raisedOff(y: Double, end: Double, start: Double, space: Double, drawn: List<DrawnShape>): Boolean = drawn.any { shape ->
        val box = shape.box
        box.left >= start && box.left <= end + RAISED_AFTER * space && box.bottom <= y - RAISED * space && box.top >= y - RAISED_TOP * space &&
            box.height <= RAISED_SIZE * space && box.width <= RAISED_SIZE * space &&
            drawn.none { other ->
                val around = other.box
                other !== shape && shape.fill >= 0 && other.fill == shape.fill &&
                    around.left <= box.left && around.right >= box.right && around.top <= box.top && around.bottom >= box.bottom
            }
    }

    /**
     * Each system's endings, left to right: over the top staff, a level line at least two spaces
     * long with a hook down at its start, and its number ("1.", "1, 2.") just under the line by the
     * hook. A hook down at its end too closes it; the last ending stays open.
     */
    fun endings(page: PageDrawing, systems: List<StaffSystem>): List<List<Ending>> = systems.map { system ->
        val staff = system.staves.first()
        val space = staff.space
        // the strokes: lines, and thin filled rectangles (a PDF printed without fonts)
        val strokes = Strokes.of(page)
        val hooks = strokes.filter { it.isVertical && it.length in 0.5 * space..3.0 * space }
        strokes.filter { line ->
            line.isHorizontal && line.length >= 2 * space && line.y1 < staff.top - 0.5 * space && line.y1 >= staff.top - ENDING_REACH * space &&
                minOf(line.x1, line.x2) >= staff.left - 2 * space && minOf(line.x1, line.x2) <= staff.right
        }.mapNotNull { line ->
            val left = minOf(line.x1, line.x2)
            val right = maxOf(line.x1, line.x2)
            val hookAt = { x: Double -> hooks.any { abs(it.x1 - x) < 0.3 * space && minOf(it.y1, it.y2) >= line.y1 - 0.3 * space && minOf(it.y1, it.y2) <= line.y1 + 0.3 * space } }
            if (!hookAt(left)) return@mapNotNull null
            page.texts.filter { it.x >= left - 0.2 * space && it.x <= left + 3 * space && it.y > line.y1 && it.y <= line.y1 + 3 * space }
                .minByOrNull { it.x }
                ?.let { ENDING.find(it.text)?.groupValues?.get(1) }
                ?.let { numbers -> Ending(left, right, numbers.replace(Regex("""\s+"""), " "), closed = hookAt(right)) }
        }.sortedBy { it.x }
    }

    /** An ending's numbers, with their dot: "1.", "1, 2." (a tuplet's bracket has a number with none). */
    private val ENDING = Regex("""^\s*(\d+(?:\s*,\s*\d+)*)\.\s*$""")

    /** Whether [text] is a tempo or expression word ("Rall.", "a tempo"), not a lyric. */
    fun isWords(text: String): Boolean = WORDS.containsMatchIn(text)

    /** How near (in spaces) the same words or chord read twice are: one. */
    private const val TWICE = 1.5

    /** The marks a text reader may give for a raised sign it misread (a flat, a 7): [ChordSymbols] guesses which. */
    private const val GUESSED = "’'?P"

    /** A chord read as its root, a flat read "P" and a mark ("GP?"). */
    private val FLAT_THEN_MARK = Regex("""^[A-G]P[?’']$""")

    /** How far under a row of chords (in spaces) a text is still on it. */
    private const val ROW = 1.0

    /** A character's width, as a share of the text's size (a guess good enough to place a chord). */
    private const val CHAR_WIDTH = 0.5

    // a chord's raised mark (in spaces): its bottom this far over the baseline at least, its top
    // this far at most; no larger than this; this far after the letters at most
    private const val RAISED = 0.4
    private const val RAISED_TOP = 3.0
    private const val RAISED_SIZE = 1.6
    private const val RAISED_AFTER = 1.0

    // how far from where a chord's text starts (in spaces) its first letter is drawn
    private const val FIRST_LETTER = 0.5

    /** How far left of a system (in spaces) a coda or segno in its margin may be. */
    private const val MARGIN_REACH = 8.0

    /** How far over the top line (in spaces) a direction is written. */
    private const val REACH = 6.0

    /** How far over the top line (in spaces) an ending's bracket may be: over a line of lyrics too. */
    const val ENDING_REACH = 9.0

    private val BEATS = mapOf(
        "metNoteWhole" to NoteType.WHOLE,
        "metNoteHalfUp" to NoteType.HALF,
        "metNoteQuarterUp" to NoteType.QUARTER,
        "metNote8thUp" to NoteType.EIGHTH,
        "metNote16thUp" to NoteType.SIXTEENTH,
    )

    private val PER_MINUTE = Regex("""=\s*(\d+)""")

    /** The usual tempo and expression words, at the start of the text. */
    private val WORDS = Regex(
        // the pass it is for first, maybe: "3° fois al Coda", "2nd time to Coda"
        """^\s*(?:\d+\s*(?:°|ème|eme|e|st|nd|rd|th)?\.?\s*(?:fois|times?)\s+)?""" +
            """(rall|rit|ritard|riten|accel|a tempo|tempo|rubato|poco|molto|meno|più|piu|cresc|decresc|dim|smorz|morendo|""" +
            """calando|allarg|string|sostenuto|dolce|espress|fine|d\.\s?c\.|d\.\s?s\.|da capo|dal segno|al coda|to coda|""" +
            """lento|largo|adagio|andante|moderato|allegr|presto|vivace|""" +
            // "To" and a sign: "To 𝄋", "3. To ⊕" (the OCR reads the sign too: "To $", "3. To @")
            """(\d+\.\s*)*to\b(?!\s+[a-zA-Z]{3}))""",
        RegexOption.IGNORE_CASE,
    )
}
