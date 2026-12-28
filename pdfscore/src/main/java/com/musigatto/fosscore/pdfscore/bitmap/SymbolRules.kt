package com.musigatto.fosscore.pdfscore.bitmap

/**
 * A symbol of a scanned page: its SMuFL [name], its box in deskewed pixels ([x0]..[x1] x [y0]..[y1],
 * inclusive), how sure the classifier is, and the blob it came from.
 */
data class BitmapSymbol(val name: String, val x0: Int, val y0: Int, val x1: Int, val y1: Int, val confidence: Double, val blob: Int) {
    val centerX: Double get() = (x0 + x1) / 2.0
    val centerY: Double get() = (y0 + y1) / 2.0
}

/** The classes a blob is predicted as, after the rules of SPEC 11.1, and their scores. */
class Prediction(val names: List<String>, val confidences: DoubleArray)

/**
 * From the blobs' classes to the page's named symbols (SPEC 11): which blobs are symbols, where a
 * symbol may stand, and the rules for the classes the classifier alone reads poorly (whole and half
 * rests, flags, time signature digits).
 */
class SymbolRules(
    private val blobs: List<Blob>,
    private val staves: List<BitmapStaff>,
    private val space: Double,
    private val thickness: Double,
    private val db: InkMask,
    private val model: OmrModel,
    // how a blob's digit is read (a tuplet's number, a time signature's)
    private val readDigit: (Blob) -> Classified = { model.digits.classify(Features.of(it.mask, space, model.thresholds)) },
) {
    /**
     * The blobs' classes from their kNN [scores] (in [classes] order): no 'composite' for a piece,
     * no flag but for a piece (a flag only exists cut from its stem); a component cut into pieces
     * and read as a slur, a beam or nothing (or only as what it cannot be) is a composite, and its
     * pieces are heads, flags, dots, accidentals or nothing.
     */
    fun predict(scores: List<DoubleArray>, classes: List<String>): Prediction {
        val composite = classes.indexOf("composite")
        val names = mutableListOf<String>()
        val confidences = DoubleArray(blobs.size)
        val ruledOut = mutableSetOf<Int>()
        blobs.forEachIndexed { i, blob ->
            val p = scores[i].copyOf()
            // a piece named a composite that is a beam over most of its width is a beam (Halleluya's
            // scan, 75: a run's main beam, cut from its stems, named a composite then nothing); or
            // named a slur (117: a main beam with a triplet bracket's hooks touching it)
            val slur = classes.indexOf("slur")
            val namedSlur = slur >= 0 && p.indices.all { p[it] <= p[slur] }
            val beamPiece = blob.pass >= 2 && composite >= 0 && (p[composite] >= 0.5 || namedSlur) && isBeamPiece(blob)
            if (blob.pass >= 2 && composite >= 0) p[composite] = 0.0
            if (blob.pass != 2) classes.forEachIndexed { c, name -> if (name in FLAGS) p[c] = 0.0 }
            // a tie's arc is no time signature's digit (Halleluya's scan, 72: a tie over the staff's
            // top line named an "8")
            if (isArc(blob)) classes.forEachIndexed { c, name -> if (name.startsWith("timeSig")) p[c] = 0.0 }
            val sum = p.sum()
            if (sum > 0) for (c in p.indices) p[c] /= sum else ruledOut += i
            var best = 0
            for (c in 1 until p.size) if (p[c] > p[best]) best = c
            if (beamPiece) {
                names += "beam"
                confidences[i] = maxOf(scores[i][composite], if (slur >= 0) scores[i][slur] else 0.0)
            } else {
                names += classes[best]
                confidences[i] = p[best]
            }
        }
        // or named only what it cannot be (Halleluya's scan, 76: a chord on its stem named a flag)
        val forced = blobs.filter { it.pass == 2 }.map { it.parent }.toSet()
            .filter { names[it] == "slur" || names[it] == "other" || names[it] == "beam" || it in ruledOut || stemmedClef(it, names) }.toSet()
        forced.forEach { names[it] = "composite" }
        blobs.forEachIndexed { j, blob ->
            val name = names[j]
            if (blob.pass == 2 && blob.parent in forced && name !in NON_SYMBOLS &&
                !(name.startsWith("notehead") || name.startsWith("flag") || name.startsWith("augmentationDot") || name.startsWith("accidental"))
            ) {
                names[j] = "other"
            }
        }
        // a second's heads on a component's only stem are no beam: a beam joins two stems
        blobs.forEachIndexed { j, b ->
            if (names[j] == "beam" && b.pass == 2 && blobs.getOrNull(b.parent)?.stems?.count { it.thin } == 1 && secondHeads(j).isNotEmpty()) names[j] = "other"
        }
        stackedHeads(names)
        stemFlags(names)
        undottedFermatas(names)
        return Prediction(names, confidences)
    }

    /**
     * The two heads of a second in piece [i] of a stemmed component, or none: a piece two heads
     * wide ([SECOND_WIDTH] spaces), its stem through its middle, with a head on each side of it
     * ([SECOND_HEAD] spaces tall, half a head wide at least) a step apart (their centres
     * [SECOND_STEP] spaces apart). The heads of a second touch across the stem, and the classifier,
     * which knows heads one by one, named them a beam (Halleluya's scan, 94).
     */
    private fun secondHeads(i: Int): List<BitmapSymbol> {
        val b = blobs[i]
        val parent = blobs.getOrNull(b.parent) ?: return emptyList()
        if (b.pass != 2 || (b.x1 - b.x0 + 1) / space !in SECOND_WIDTH) return emptyList()
        val stem = parent.stems.firstOrNull { st ->
            val x = (st.x0 + st.x1) / 2.0
            st.thin && x > b.x0 + 0.3 * (b.x1 - b.x0) && x < b.x1 - 0.3 * (b.x1 - b.x0) && st.y0 <= b.y1 && st.y1 >= b.y0
        } ?: return emptyList()
        fun side(from: Int, to: Int): BitmapSymbol? {
            val cols = (from..to).filter { x -> x - b.x0 in 0 until b.mask.width && (0 until b.mask.height).any { b.mask[x - b.x0, it] } }
            val rows = (0 until b.mask.height).filter { y -> (from..to).count { x -> x - b.x0 in 0 until b.mask.width && b.mask[x - b.x0, y] } >= 0.3 * space }
            if (cols.size < 0.5 * space || rows.isEmpty() || (rows.last() - rows.first() + 1) / space !in SECOND_HEAD) return null
            return BitmapSymbol("noteheadBlack", cols.first(), b.y0 + rows.first(), cols.last(), b.y0 + rows.last(), 0.5, i)
        }
        val left = side(b.x0, stem.x0 - 1) ?: return emptyList()
        val right = side(stem.x1 + 1, b.x1) ?: return emptyList()
        return if (kotlin.math.abs(left.centerY - right.centerY) / space in SECOND_STEP) listOf(left, right) else emptyList()
    }

    /**
     * Whether component [i], named a clef, is a chord on its stem: a stem runs over most of its
     * height ([CLEF_STEM] of it at least) and one of its pieces is a head. A clef's straight strokes
     * are short (a third of it); a chord a second wide with a head on a ledger line, all on one stem,
     * looked like a treble clef with an "8" under it (Halleluya's scan, 94: the chord after an
     * arpeggio read as a clef, and the notes after it an octave and more off).
     */
    private fun stemmedClef(i: Int, names: List<String>): Boolean {
        val b = blobs[i]
        if (b.pass != 1 || !(names[i].startsWith("gClef") || names[i].startsWith("fClef") || names[i].startsWith("cClef"))) return false
        val tall = b.stems.any { it.thin && it.y1 - it.y0 + 1 >= CLEF_STEM * (b.y1 - b.y0 + 1) }
        return tall && blobs.indices.any { j -> blobs[j].pass == 2 && blobs[j].parent == i && names[j].startsWith("notehead") }
    }

    /**
     * A head-sized piece ([STACKED_HEAD_WIDTH], [STACKED_HEAD_HEIGHT] spaces) of a component with a
     * stem, named a rest or a flag, stacked against a head of it (touching, over most of its
     * width), is a head too: a rest is never joined to a stem, a flag is taller than a head
     * (Halleluya's scan, 102: a chord's two low heads named a whole rest and a 32nd's flag).
     */
    private fun stackedHeads(names: MutableList<String>) {
        fun misnamed(i: Int): Boolean = (names[i].startsWith("rest") || names[i].startsWith("flag")) && headSized(i)
        var changed = true
        while (changed) {
            changed = false
            blobs.indices.filter(::misnamed).forEach { i ->
                if (stackedOnHead(i, names)) {
                    names[i] = "noteheadBlack"
                    changed = true
                }
            }
        }
    }

    /** Whether piece [i] is head-sized ([STACKED_HEAD_WIDTH], [STACKED_HEAD_HEIGHT] spaces), of a component with a stem. */
    private fun headSized(i: Int): Boolean {
        val b = blobs[i]
        val w = (b.x1 - b.x0 + 1) / space
        val h = (b.y1 - b.y0 + 1) / space
        return b.pass == 2 && w in STACKED_HEAD_WIDTH && h in STACKED_HEAD_HEIGHT && blobs.getOrNull(b.parent)?.stems?.any { it.thin } == true
    }

    /** Whether piece [i] is stacked against a head of its component: touching it, over most of its width. */
    private fun stackedOnHead(i: Int, names: List<String>): Boolean {
        val b = blobs[i]
        return blobs.indices.any { j ->
            val h = blobs[j]
            val overlap = minOf(b.x1, h.x1) - maxOf(b.x0, h.x0) + 1
            j != i && h.pass == 2 && h.parent == b.parent && names[j].startsWith("notehead") &&
                !names[j].startsWith("noteheadParenthesis") && overlap >= 0.7 * minOf(b.x1 - b.x0 + 1, h.x1 - h.x0 + 1) &&
                maxOf(b.y0 - h.y1, h.y0 - b.y1) <= thickness + 1
        }
    }

    /**
     * A piece named a parenthesis beside its component's stem ([FLAG_BESIDE_STEM] spaces right of
     * it at most), past the head on the stem, is the note's flag: a parenthesis is never joined to
     * a stem (Halleluya's scan, 89: eighths' flags named right parentheses). So is one named a half
     * head with no hole: a stroke (98: a flag's piece a staff line cut off); and one named nothing
     * at the stem's end (95: a flag's root, its tail cut off by a ledger line). Down when the
     * head is over it. A half head with no hole stacked against another head stays a head: a
     * chord's half heads in thirds, their outlines cut open by the staff lines (Mistral gagnant's
     * scan, 28, 48, 77: arpeggiated half chords read as one head).
     */
    private fun stemFlags(names: MutableList<String>) {
        blobs.forEachIndexed { i, b ->
            val other = names[i] == "other"
            val misnamed = other || names[i].startsWith("noteheadParenthesis") ||
                names[i] == "noteheadHalf" && !hasHole(b.mask) && !(headSized(i) && stackedOnHead(i, names))
            if (b.pass != 2 || !misnamed) return@forEachIndexed
            val parent = blobs.getOrNull(b.parent) ?: return@forEachIndexed
            val cy = (b.y0 + b.y1) / 2.0
            val stem = parent.stems.filter { it.thin }.firstOrNull { s ->
                b.x0 - (s.x0 + s.x1) / 2.0 in -0.5 * space..FLAG_BESIDE_STEM * space && cy >= s.y0 && cy <= s.y1 &&
                    // a piece named nothing: only at the stem's end, as a flag's root is
                    (!other || minOf(b.y0 - s.y0, s.y1 - b.y1) <= FLAG_ROOT_REACH * space)
            } ?: return@forEachIndexed
            val x = (stem.x0 + stem.x1) / 2.0
            val head = blobs.indices.firstOrNull { j ->
                val h = blobs[j]
                j != i && h.pass == 2 && h.parent == b.parent && names[j].startsWith("notehead") &&
                    !names[j].startsWith("noteheadParenthesis") && x >= h.x0 - 0.5 * space && x <= h.x1 + 0.5 * space &&
                    (h.y1 <= b.y0 + thickness || h.y0 >= b.y1 - thickness)
            }?.let { blobs[it] } ?: return@forEachIndexed
            names[i] = if (head.y1 <= b.y0 + thickness) "flag8thDown" else "flag8thUp"
        }
    }

    /** Whether [mask] encloses blank: blank its border's blank does not reach, four ways. */
    private fun hasHole(mask: InkMask): Boolean = holeRows(mask) != null

    /** The rows [mask]'s enclosed blank spans, top to bottom (all its holes); null when it has none. */
    private fun holeRows(mask: InkMask): IntRange? {
        val w = mask.width
        val h = mask.height
        val reached = BooleanArray(w * h)
        val queue = ArrayDeque<Int>()
        fun visit(x: Int, y: Int) {
            if (x < 0 || y < 0 || x >= w || y >= h || mask[x, y] || reached[y * w + x]) return
            reached[y * w + x] = true
            queue.addLast(y * w + x)
        }
        for (x in 0 until w) { visit(x, 0); visit(x, h - 1) }
        for (y in 0 until h) { visit(0, y); visit(w - 1, y) }
        while (queue.isNotEmpty()) {
            val p = queue.removeFirst()
            val x = p % w
            val y = p / w
            visit(x - 1, y); visit(x + 1, y); visit(x, y - 1); visit(x, y + 1)
        }
        val rows = (0 until w * h).filter { !mask.ink[it] && !reached[it] }.map { it / w }
        return if (rows.isEmpty()) null else rows.min()..rows.max()
    }

    /**
     * A fermata's dot is a blob of its own, under its arc (over it, a fermata below): an arc read
     * as a fermata with no dot between its legs is a tie or a slur (Mistral gagnant, a tie over
     * two heads whose ends sat on a staff line kept stubs of the line, as legs).
     */
    private fun undottedFermatas(names: MutableList<String>) {
        blobs.forEachIndexed { i, arc ->
            if (!names[i].startsWith("fermata")) return@forEachIndexed
            val below = names[i].contains("Below")
            val quarter = (arc.x1 - arc.x0 + 1) / 4.0
            val dotted = blobs.withIndex().any { (j, dot) ->
                val cx = (dot.x0 + dot.x1) / 2.0
                val cy = (dot.y0 + dot.y1) / 2.0
                j != i && dot.pass != 3 && dot.x1 - dot.x0 + 1 <= DOT_SIZE * space && dot.y1 - dot.y0 + 1 <= DOT_SIZE * space &&
                    cx >= arc.x0 + quarter && cx <= arc.x1 - quarter &&
                    if (below) cy >= arc.y0 - 0.5 * space && cy <= arc.y1 else cy >= arc.y0 && cy <= arc.y1 + 0.5 * space
            }
            if (!dotted) names[i] = "slur"
        }
    }

    /**
     * The blobs that are the page's symbols (SPEC 11.2): accepted pass-3 joins (surer than their
     * parts), the components not read as composites, and the pieces of those that are.
     */
    fun select(prediction: Prediction): List<Int> {
        val names = prediction.names
        val conf = prediction.confidences
        val dropped = mutableSetOf<Int>()
        val keep = mutableListOf<Int>()
        for (i in blobs.indices.filter { blobs[it].pass == 3 }.sortedWith(compareBy({ -conf[it] }, { it }))) {
            val (a, b) = blobs[i].parts ?: continue
            if (names[i] in NON_SYMBOLS || conf[i] < 0.5 || a in dropped || b in dropped) continue
            // a piece named a half head with no hole is no head: an eighth rest's stroke, cut
            // from it by a staff line (Halleluya's scan, 105: the rest read a half note)
            val hollowless = { it: Int -> names[it] == "noteheadHalf" && !hasHole(blobs[it].mask) }
            if (listOf(a, b).all { names[it] in NON_SYMBOLS || conf[it] < conf[i] || hollowless(it) }) {
                keep += i
                dropped += a
                dropped += b
            }
        }
        blobs.forEachIndexed { i, blob ->
            when (blob.pass) {
                1 -> if (names[i] != "composite" && i !in dropped) keep += i
                2 -> if (names[blob.parent] == "composite" && blob.parent !in dropped) keep += i
            }
        }
        return keep.sorted()
    }

    /** The named symbols of the page, every rule applied. */
    fun symbols(prediction: Prediction, keep: List<Int>): List<BitmapSymbol> {
        // an arpeggio's wavy line, whatever it was named, and none of its pieces
        val wavy = blobs.indices.filter { isWavyLine(blobs[it]) }.toSet()
        val (numbers, numbered) = twoDigitNumbers(keep, prediction.names)
        val named = keep.filter { prediction.names[it] !in NON_SYMBOLS && it !in wavy && blobs[it].parent !in wavy && it !in numbered }.map { i ->
            val b = blobs[i]
            BitmapSymbol(prediction.names[i], b.x0, b.y0, b.x1, b.y1, prediction.confidences[i], i)
        } + wavy.map { i ->
            val b = blobs[i]
            BitmapSymbol(WAVY_LINE, b.x0, b.y0, b.x1, b.y1, 1.0, i)
        } + keep.filter { prediction.names[it] == "other" }.flatMap(::secondHeads) + numbers
        return arpeggios(timeSignatures(flags(rests(context(named)), prediction)).filter(::clefFits)).map(::tupletNumber)
    }

    /**
     * A metronome mark ("♩. = 56"): its [note] (named as a SMuFL metronome note), its [dot] if
     * dotted, the [perMinute] written after "=", and where that text is (its left at [x], its
     * baseline at [y], [height] tall), in deskewed pixels.
     */
    class MetronomeMark(val note: BitmapSymbol, val dot: BitmapSymbol?, val perMinute: Int, val x: Int, val y: Int, val height: Int)

    /**
     * The metronome marks among [symbols]: a small head (smaller than a staff's) on a stem up, out
     * of the staves, then "=" (two short strokes one over the other) and digits on the line. The
     * classifier has no class for them: the note was a head over the staff, the "=" two tenutos and
     * the digits text, left out, and the music was played at the default tempo (Halleluya, scan:
     * "♩. = 56" over the first system). The digits are read as text by [readText] when it is given
     * (their picture, cut from the page): the digit classifier, made for time signatures, reads text
     * digits badly (Halleluya m121, "♩. = 42": its 4 no digit, the mark lost). Without it, or when it
     * reads no number, each digit is read by the digit classifier ([read]).
     */
    internal fun metronomeMarks(symbols: List<BitmapSymbol>, read: (Blob) -> Classified = readDigit, readText: ((InkMask) -> String?)? = null): List<MetronomeMark> =
        symbols.filter { it.name == "noteheadBlack" || it.name == "noteheadHalf" }.mapNotNull { head ->
            val b = blobs[head.blob]
            val parent = blobs.getOrNull(b.parent) ?: return@mapNotNull null
            if (head.y1 - head.y0 + 1 > METRONOME_HEAD * space) return@mapNotNull null
            if (parent.stems.size != 1 || parent.y0 > head.y0 - space) return@mapNotNull null
            if (staves.any { st -> head.centerY >= st.top - 0.5 * space && head.centerY <= st.bottom + 0.5 * space && head.centerX >= st.left && head.centerX <= st.right }) return@mapNotNull null
            // "=": two short flat strokes, one over the other, right after the note
            val strokes = blobs.filter { it.pass == 1 && it.y1 - it.y0 + 1 <= EQUALS_STROKE * space && (it.x1 - it.x0 + 1) in (0.6 * space).toInt()..(2 * space).toInt() &&
                it.x0 > head.x1 && it.x0 - head.x1 <= EQUALS_REACH * space && kotlin.math.abs((it.y0 + it.y1) / 2.0 - head.centerY) <= space }
            val equals = strokes.flatMap { a -> strokes.filter { c -> c !== a && c.y0 > a.y1 && c.y0 - a.y1 <= 0.8 * space && minOf(a.x1, c.x1) - maxOf(a.x0, c.x0) > 0.5 * (a.x1 - a.x0) }.map { a to it } }
                .firstOrNull() ?: return@mapNotNull null
            val eqRight = maxOf(equals.first.x1, equals.second.x1)
            val eqY = (equals.first.y0 + equals.second.y1) / 2.0
            // the digits after it, one after the other, as tall as text
            val digits = mutableListOf<Blob>()
            var right = eqRight
            for (d in blobs.filter { it.pass == 1 && it.x0 > eqRight && (it.y1 - it.y0 + 1) in space.toInt()..(2.5 * space).toInt() && kotlin.math.abs((it.y0 + it.y1) / 2.0 - eqY) <= space }.sortedBy { it.x0 }) {
                if (d.x0 - right > space) break
                digits += d
                right = d.x1
            }
            if (digits.size !in 1..3) return@mapNotNull null
            // read as text when a reader is given, else (or when it reads no number) digit by digit
            val number = readText?.let { r -> r(picture(digits))?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) && it.length <= 3 }?.toInt()?.takeIf { it in 20..300 } }
                ?: digits.map { digit(it, read) }.takeIf { all -> all.all { it.length == 1 && it[0].isDigit() } }
                    ?.joinToString("")?.toInt()?.takeIf { it in 20..300 } ?: return@mapNotNull null
            // a dot between the note and "=": a speck of ink, a third of a space or less
            val x0 = head.x1 + 1
            val x1 = minOf(equals.first.x0, equals.second.x0) - 1
            val ys = (head.y0 - (0.3 * space).toInt()).coerceAtLeast(0)..(head.y1 + (0.3 * space).toInt()).coerceAtMost(db.height - 1)
            val ink = (x0..x1.coerceAtMost(db.width - 1)).flatMap { x -> ys.filter { y -> db[x, y] }.map { y -> x to y } }
            val dot = ink.takeIf { it.isNotEmpty() }?.let { pts ->
                val (dx0, dx1) = pts.minOf { it.first } to pts.maxOf { it.first }
                val (dy0, dy1) = pts.minOf { it.second } to pts.maxOf { it.second }
                BitmapSymbol("metAugmentationDot", dx0, dy0, dx1, dy1, 1.0, head.blob).takeIf { dx1 - dx0 + 1 <= DOT * space && dy1 - dy0 + 1 <= DOT * space }
            }
            val flagged = symbols.any { it.name.startsWith("flag") && blobs[it.blob].parent == b.parent }
            val name = when {
                head.name == "noteheadHalf" -> "metNoteHalfUp"
                flagged -> "metNote8thUp"
                else -> "metNoteQuarterUp"
            }
            MetronomeMark(head.copy(name = name), dot, number, minOf(equals.first.x0, equals.second.x0), digits.maxOf { it.y1 }, digits.maxOf { it.y1 } - digits.minOf { it.y0 } + 1)
        }

    /** The page's ink around [digits] (deskewed, staff lines kept), with a margin, to be read as text. */
    private fun picture(digits: List<Blob>): InkMask {
        val margin = (TEXT_MARGIN * (digits.maxOf { it.y1 } - digits.minOf { it.y0 } + 1)).toInt()
        val x0 = (digits.minOf { it.x0 } - margin).coerceAtLeast(0)
        val y0 = (digits.minOf { it.y0 } - margin).coerceAtLeast(0)
        val x1 = (digits.maxOf { it.x1 } + margin).coerceAtMost(db.width - 1)
        val y1 = (digits.maxOf { it.y1 } + margin).coerceAtMost(db.height - 1)
        return InkMask(x1 - x0 + 1, y1 - y0 + 1).also { out -> for (y in y0..y1) for (x in x0..x1) out[x - x0, y - y0] = db[x, y] }
    }

    /**
     * The digit [b] is, read by [read]: the digit classifier, made for time signatures, has no 0 and
     * reads one a 6 (Halleluya, "♩. = 50" read 56). A "6" whose hole reaches its upper third and
     * spans half its height at least is a 0: a 6's hole is in its lower half.
     */
    private fun digit(b: Blob, read: (Blob) -> Classified): String {
        val name = read(b).name.removePrefix("timeSig")
        if (name != "6") return name
        val height = b.y1 - b.y0 + 1
        val hole = holeRows(b.mask) ?: return name
        return if (hole.first <= ZERO_HOLE_TOP * height && hole.last - hole.first + 1 >= 0.5 * height) "0" else name
    }

    /**
     * Whether piece [b] is a beam: [BEAM_PIECE_MIN_LENGTH] spaces long at least, one of its beams
     * ([BitmapPage.beamShapes]) spanning [BEAM_PIECE_SPAN] of it and joining two stems of its
     * composite at least (a stem reaching it, half a space given).
     */
    private fun isBeamPiece(b: Blob): Boolean {
        val width = b.x1 - b.x0 + 1
        val stems = blobs.getOrNull(b.parent)?.stems.orEmpty()
        return width >= BEAM_PIECE_MIN_LENGTH * space && BitmapPage.beamShapes(b, space).any { s ->
            val (left, right) = s.points[0] to s.points[1]
            val joined = stems.count { stem ->
                val x = (stem.x0 + stem.x1) / 2.0
                val y = left.y + (right.y - left.y) * (x - left.x) / (right.x - left.x)
                x >= left.x && x <= right.x && stem.y0 <= y + 0.5 * space && stem.y1 >= y - 0.5 * space
            }
            right.x - left.x >= BEAM_PIECE_SPAN * width && joined >= 2
        }
    }

    /**
     * Whether [b] is a tie's arc: wide and flat ([ARC_MIN_WIDTH], [ARC_MAX_HEIGHT]), one thin
     * stroke in each column ([ARC_STROKE], a line's thickness more over a staff line: a tie
     * crossing one is given back with the line's stretch under it), its middle over or under both its ends by
     * [ARC_BULGE] of a space at least. A time signature's digit cut by the staff lines leaves
     * pieces of two strokes a column (a "6", an "8") or straight ones (a "7"'s bar).
     */
    internal fun isArc(b: Blob): Boolean {
        val w = b.x1 - b.x0 + 1
        val h = b.y1 - b.y0 + 1
        if (w < ARC_MIN_WIDTH * space || h > ARC_MAX_HEIGHT * space) return false
        val centres = DoubleArray(w)
        for (x in 0 until w) {
            val ys = (0 until h).filter { b.mask[x, it] }
            if (ys.isEmpty() || ys.last() - ys.first() + 1 != ys.size) return false
            // a stroke over a staff line: the line given back with it ([LineRemoval]) thickens it
            val onLine = staves.any { st -> (0 until 5).any { k -> st.lineRow(k, b.x0 + x) - b.y0 in ys.first()..ys.last() } }
            if (ys.size > ARC_STROKE * space + (if (onLine) thickness + 1 else 0.0)) return false
            centres[x] = (ys.first() + ys.last()) / 2.0
        }
        val end = maxOf(1, w / 6)
        val left = centres.take(end).average()
        val right = centres.takeLast(end).average()
        val middle = centres.drop(w / 2 - end / 2).take(end).average()
        val bulge = ARC_BULGE * space
        return (middle <= left - bulge && middle <= right - bulge) || (middle >= left + bulge && middle >= right + bulge)
    }

    /**
     * A tuplet's number, which the classifier has no class for and names an octave sign (a small
     * italic digit, as the "8" of "8va"): a symbol so named is read again by the digit
     * classifier, and a digit other than 8 is a tuplet's number (Halleluya, measures 102 to 116:
     * every "3" of the sixteenth triplets named an octave sign, the notes under it moved an octave
     * and the triplets read as sixteenths). With a dashed line after it, the digit stays an octave
     * sign, and a 1 or a 5 is the "15" of a "15ma" (two octaves).
     */
    internal fun tupletNumber(
        s: BitmapSymbol,
        readDigit: (Blob) -> Classified = this.readDigit,
    ): BitmapSymbol {
        if (s.name != "ottava" || s.blob !in blobs.indices) return s
        val read = readDigit(blobs[s.blob])
        val digit = read.name.removePrefix("timeSig").toIntOrNull() ?: return s
        // with its dashed line after it, an octave sign: a "15" (one blob, read 1 or 5) two octaves
        if (octaveDashes(s) != null) return if (digit == 1 || digit == 5) s.copy(name = "quindicesima") else s
        return if (digit in 2..9 && digit != 8) s.copy(name = "tuplet$digit", confidence = read.score) else s
    }

    /**
     * The tuplets' numbers of two digits ("10" to "19"): two blobs of a digit's size side by side,
     * level, a beam close over or under them, each read a digit. The classifier has no class for
     * them (Halleluya's scan, 105: a "10" over a run of ten sixteenths, by their beam, its "1" named
     * text and its "0" a time signature's 3, the run read in no tuplet). A time signature's digits
     * stand on no beam. Returns the numbers, and the blobs they are made of.
     */
    private fun twoDigitNumbers(keep: List<Int>, names: List<String>): Pair<List<BitmapSymbol>, Set<Int>> {
        val beams = blobs.indices.filter { names[it] == "beam" }.map { blobs[it] }
        if (beams.isEmpty()) return emptyList<BitmapSymbol>() to emptySet()
        val sized = keep.filter { i ->
            val b = blobs[i]
            val h = b.y1 - b.y0 + 1
            val w = b.x1 - b.x0 + 1
            b.pass == 1 && b.stems.isEmpty() && names[i] !in setOf("composite", "beam", "slur") &&
                h in (NUMBER_HEIGHT.start * space).toInt()..(NUMBER_HEIGHT.endInclusive * space).toInt() && w <= NUMBER_DIGIT_WIDTH * space
        }.sortedBy { blobs[it].x0 }
        val numbers = mutableListOf<BitmapSymbol>()
        val used = mutableSetOf<Int>()
        for (i in sized) {
            if (i in used) continue
            val a = blobs[i]
            val j = sized.firstOrNull { j ->
                val b = blobs[j]
                j != i && j !in used && b.x0 - a.x1 in -1..(NUMBER_GAP * space).toInt() &&
                    kotlin.math.abs(b.y0 - a.y0) <= NUMBER_LEVEL * space && kotlin.math.abs(b.y1 - a.y1) <= NUMBER_LEVEL * space
            } ?: continue
            val b = blobs[j]
            val x0 = a.x0
            val x1 = b.x1
            val y0 = minOf(a.y0, b.y0)
            val y1 = maxOf(a.y1, b.y1)
            val centre = (x0 + x1) / 2
            val byBeam = beams.any { beam ->
                centre in beam.x0..beam.x1 && (beam.y0 - y1 in 0..(NUMBER_BEAM_REACH * space).toInt() || y0 - beam.y1 in 0..(NUMBER_BEAM_REACH * space).toInt())
            }
            if (!byBeam) continue
            val tens = digit(a, readDigit).toIntOrNull() ?: continue
            val units = digit(b, readDigit).toIntOrNull() ?: continue
            if (tens != 1) continue
            numbers += BitmapSymbol("tuplet${10 + units}", x0, y0, x1, y1, minOf(readDigit(a).score, readDigit(b).score), i)
            used += i
            used += j
        }
        return numbers to used
    }

    /**
     * Symbols where they may stand: within their class's reach of a staff (in spaces); a dot only
     * beside or over a head or rest.
     */
    private fun context(symbols: List<BitmapSymbol>): List<BitmapSymbol> {
        // an octave sign over notes on ledger lines stands further out, its dashed line after it
        val groups = symbols.associateWith { beamedGroup(it) }
        val kept = symbols.filter {
            val distance = staffDistance(it)
            distance <= (REACH[it.name] ?: 4.5) || distance <= OCTAVE_REACH && octaveDashes(it) != null || stemmedNear(it, distance) ||
                groups[it] != null || inTupletRow(it, groups)
        }
        // a flag is kept with a head of its stem's: over a chord on ledger lines it stands further
        // out than its heads (Halleluya's scan, 118: an eighth's flag 4.8 spaces over the staff)
        val keptParents = kept.filter { it.name.startsWith("notehead") }.map { blobs[it.blob].parent }.filter { it >= 0 }.toSet()
        val near = kept + symbols.filter { it !in kept && it.name.startsWith("flag") && blobs[it.blob].parent in keptParents }
        val heads = near.filter { it.name in HEADS_AND_RESTS }
        return near.filter { s ->
            s.name != "augmentationDot" || heads.any { h ->
                val cx = s.centerX
                val cy = s.centerY
                (h.x1 - 0.2 * space <= cx && cx <= h.x1 + 2.5 * space && kotlin.math.abs(cy - h.centerY) <= 1.0 * space) ||
                    (kotlin.math.abs(cx - h.centerX) <= 0.8 * space && kotlin.math.abs(cy - h.centerY) <= 2.5 * space)
            }
        }
    }

    /** The dashed line of an octave sign, in pixels: from its first dash to its last, at their height. */
    class OctaveDashes(val x0: Int, val x1: Int, val y: Double)

    /**
     * The dashed line running on from octave sign [s] ("8va - - - -", "15ma - - -"): small flat
     * blobs at its height, the first within [FIRST_DASH_GAP] spaces of it (past its "va"), each
     * next within [DASH_GAP] of the last; null with fewer than [MIN_DASHES].
     */
    internal fun octaveDashes(s: BitmapSymbol): OctaveDashes? {
        if (!isOctaveSign(s.name)) return null
        val dashes = blobs.filter { b ->
            val w = b.x1 - b.x0 + 1
            val h = b.y1 - b.y0 + 1
            b.pass == 1 && b.x0 > s.x1 && h <= DASH_HEIGHT * space + thickness && w >= DASH_MIN * space && w <= DASH_MAX * space &&
                (b.y0 + b.y1) / 2.0 in s.y0 - 0.5 * space..s.y1 + 0.5 * space
        }.sortedBy { it.x0 }
        var end = s.x1
        val run = mutableListOf<Blob>()
        for (dash in dashes) {
            if (dash.x0 - end > (if (run.isEmpty()) FIRST_DASH_GAP else DASH_GAP) * space) break
            run += dash
            end = dash.x1
        }
        if (run.size < MIN_DASHES) return null
        return OctaveDashes(run.first().x0, run.last().x1, run.map { (it.y0 + it.y1) / 2.0 }.average())
    }

    private fun isOctaveSign(name: String) = name.startsWith("ottava") || name.startsWith("quindicesima")

    /**
     * Whether head [s], [distance] spaces out of the nearest staff, is a note of it on its ledger
     * lines: within [STEMMED_HEAD_REACH] spaces, a piece of a composite with stems that reaches
     * into the staff (its stem down to it; Halleluya's scan, 75: a run's last notes, on four ledger
     * lines, and the next measure's first, were dropped as too far out).
     */
    private fun stemmedNear(s: BitmapSymbol, distance: Double): Boolean {
        if (s.name !in HEADS_AND_RESTS || !s.name.startsWith("notehead") || distance > STEMMED_HEAD_REACH) return false
        val parent = blobs.getOrNull(blobs[s.blob].parent) ?: return false
        return parent.stems.isNotEmpty() && staves.any { staff ->
            s.centerX >= staff.left - 3 * space && s.centerX <= staff.right + space && parent.y0 <= staff.bottom && parent.y1 >= staff.top
        }
    }

    /**
     * The beamed group [s] is a tuplet's number of, however far out of the staff the group goes:
     * within [TUPLET_GAP] spaces over or under a component with stems (two at least) that spans it
     * (Halleluya's scan, 102 and 103: the "3"s by runs on ledger lines, between the staves or under
     * the lower one, were left out as too far from a staff).
     */
    private fun beamedGroup(s: BitmapSymbol): Blob? {
        if (!isTupletNumber(s)) return null
        val gap = -rnd(thickness)..rnd(TUPLET_GAP * space)
        return blobs.firstOrNull { g ->
            if (g.pass != 1 || g.stems.size < 2 || s.centerX < g.x0 || s.centerX > g.x1) return@firstOrNull false
            // the group's ink over the number's columns: a sloping beam is near it there, not at its box's edge
            val rows = (maxOf(s.x0, g.x0)..minOf(s.x1, g.x1)).flatMap { x -> (0 until g.mask.height).filter { g.mask[x - g.x0, it] } }
            rows.isNotEmpty() && (s.y0 - (g.y0 + rows.max()) in gap || g.y0 + rows.min() - s.y1 in gap)
        }
    }

    private fun isTupletNumber(s: BitmapSymbol) = s.name == "ottava" && tupletNumber(s).name.startsWith("tuplet")

    /**
     * Whether tuplet number [s] stands in a row with one by its beamed group ([groups]), at its
     * height within half a space, over the same group: numbers set level along a sloping beam
     * stand further from it towards its far end.
     */
    private fun inTupletRow(s: BitmapSymbol, groups: Map<BitmapSymbol, Blob?>): Boolean = isTupletNumber(s) &&
        groups.any { (other, g) -> g != null && s.centerX >= g.x0 && s.centerX <= g.x1 && kotlin.math.abs(other.centerY - s.centerY) <= 0.5 * space }

    /** How far out of the nearest staff (by its first and last lines) a symbol's centre is, in spaces. */
    private fun staffDistance(s: BitmapSymbol): Double {
        var best = 1e9
        for (staff in staves) {
            if (s.centerX < staff.left - 3 * space || s.centerX > staff.right + space) continue
            val d = if (staff.top <= s.centerY && s.centerY <= staff.bottom) 0.0 else minOf(kotlin.math.abs(s.centerY - staff.top), kotlin.math.abs(s.centerY - staff.bottom))
            best = minOf(best, d / space)
        }
        return best
    }

    /**
     * Whole and half rests (SPEC 11.3): kept when not a piece, as wide as a rest, flat, and touching
     * a staff or ledger line of the nearest staff; named whole when hanging under the nearest line,
     * half when sitting on it.
     */
    private fun rests(symbols: List<BitmapSymbol>): List<BitmapSymbol> = symbols.mapNotNull { s ->
        if (s.name != "restWhole") return@mapNotNull s
        if (blobs[s.blob].pass == 2) return@mapNotNull null
        val w = s.x1 - s.x0 + 1
        val h = s.y1 - s.y0 + 1
        if (!(0.8 * space <= w && w <= 2.0 * space && h <= 0.75 * space + thickness)) return@mapNotNull null
        val staff = nearestStaff(s, 3.5) ?: return@mapNotNull null
        val off = staff.off((s.x0 + s.x1) / 2)
        val y = staff.rows
        val rows = (1..3).map { y[0] + off - rnd(it * space) } + y.map { it + off } + (1..3).map { y[4] + off + rnd(it * space) }
        if (rows.none { kotlin.math.abs(s.y0 - it) <= thickness + 1 || kotlin.math.abs(s.y1 - it) <= thickness + 1 }) return@mapNotNull null
        val lines = (1..3).map { y[0] + off - it * space } + y.map { (it + off).toDouble() } + (1..3).map { y[4] + off + it * space }
        val cy = (s.y0 + s.y1 + 1) / 2.0
        val line = lines.minByOrNull { kotlin.math.abs(cy - it) } ?: return@mapNotNull s
        s.copy(name = if (cy > line) "restWhole" else "restHalf")
    }

    /**
     * The staff nearest a symbol's centre vertically (0 within its lines), within [reach] spaces and
     * its extent (one space more each side); first on ties.
     */
    private fun nearestStaff(s: BitmapSymbol, reach: Double): BitmapStaff? {
        var best: BitmapStaff? = null
        var bestDistance = 0.0
        for (staff in staves) {
            if (!(staff.left - space <= s.centerX && s.centerX <= staff.right + space)) continue
            val d = if (staff.top <= s.centerY && s.centerY <= staff.bottom) 0.0 else minOf(kotlin.math.abs(s.centerY - staff.top), kotlin.math.abs(s.centerY - staff.bottom))
            if (d <= reach * space && (best == null || d < bestDistance)) {
                best = staff
                bestDistance = d
            }
        }
        return best
    }

    /**
     * Flags (SPEC 11.4): a flag piece is dropped when its note has no head; pieces of it a staff line
     * cut off join it; its name counts the hooks of its pieces and keeps the classifier's direction.
     */
    private fun flags(symbols: List<BitmapSymbol>, prediction: Prediction): List<BitmapSymbol> {
        val names = prediction.names
        val used = mutableSetOf<Int>()
        val out = mutableListOf<BitmapSymbol>()
        for (s in symbols) {
            if (s.blob in used) continue
            if (!s.name.startsWith("flag")) {
                out += s
                continue
            }
            val parent = blobs[s.blob].parent
            val hasHead = blobs.indices.any { j -> blobs[j].pass == 2 && blobs[j].parent == parent && names[j].startsWith("notehead") }
            if (!hasHead) continue
            var parts = listOf(s.blob) + blobs.indices.filter { j ->
                val b = blobs[j]
                // over or under it (a staff line cut it), or beside it but for a stem's gap (its root at the stem)
                j != s.blob && j !in used && b.pass == 2 && b.parent == parent && (names[j].startsWith("flag") || names[j] == "other") &&
                    maxOf(b.x0 - s.x1, s.x0 - b.x1) <= FLAG_PIECE_GAP * space && maxOf(b.y0 - s.y1, s.y0 - b.y1) <= 0.5 * space + thickness
            }
            if (parts.drop(1).any { it in used }) parts = listOf(s.blob)
            used.addAll(parts)
            var flag = s
            if (parts.size > 1) {
                flag = s.copy(
                    x0 = parts.minOf { blobs[it].x0 },
                    y0 = parts.minOf { blobs[it].y0 },
                    x1 = parts.maxOf { blobs[it].x1 },
                    y1 = parts.maxOf { blobs[it].y1 },
                )
            }
            val stems = if (parent >= 0) blobs[parent].stems.filter { it.thin } else emptyList()
            val stem = stems.minWithOrNull(
                compareBy<Segment>({ kotlin.math.abs((it.x0 + it.x1) / 2.0 - flag.x0) }, { it.x0 }, { it.x1 }, { it.y0 }, { it.y1 }),
            )
            val down = !s.name.endsWith("Up")
            var whole = union(parts.map { blobs[it] })
            tipHead(whole, down)?.let { rows ->
                // a head the flag's tip touches: a head of its own, and the flag without it
                val headY0 = if (down) flag.y0 else flag.y1 - rows + 1
                val inked = (0 until whole.width).filter { x -> (0 until rows).any { r -> whole[x, if (down) r else whole.height - 1 - r] } }
                out += BitmapSymbol("noteheadBlack", flag.x0 + inked.first(), headY0, flag.x0 + inked.last(), headY0 + rows - 1, flag.confidence, s.blob)
                whole = rowsOf(whole, if (down) rows until whole.height else 0 until whole.height - rows)
                flag = if (down) flag.copy(y0 = flag.y0 + rows) else flag.copy(y1 = flag.y1 - rows)
            }
            stem?.let {
                // counted on the whole flag: a curve's piece alone is crossed twice by a column
                val hooks = minOf(hooks(whole), 3)
                flag = flag.copy(name = FLAG_NAMES[hooks - 1] + if (down) "Down" else "Up")
            }
            out += flag
        }
        return out
    }

    /**
     * The rows of a head at a flag's tip (its top when the flag hangs down, its bottom when up), or
     * null: a row a space wide within [TIP_HEAD_REACH] spaces of the tip, and the rows from the tip
     * to the first past it whose longest ink run is under [TIP_HEAD_ROW] spaces, together a head's
     * height ([TIP_HEAD_HEIGHT]), with a flag's length ([TIP_HEAD_FLAG] spaces) of ink left past them. A flag's tip is a thin tail: so wide a block is
     * a head its curl touches (Halleluya's scan, 97: a chord's low head joined to its eighth's flag
     * was read a second hook, and the note a sixteenth without that head).
     */
    private fun tipHead(mask: InkMask, down: Boolean): Int? {
        fun run(y: Int): Int {
            var best = 0
            var n = 0
            for (x in 0 until mask.width) {
                n = if (mask[x, y]) n + 1 else 0
                best = maxOf(best, n)
            }
            return best
        }
        val rows = (0 until mask.height).map { if (down) it else mask.height - 1 - it }
        val wide = rows.indexOfFirst { run(it) >= space }
        if (wide < 0 || wide > TIP_HEAD_REACH * space) return null
        val end = (wide until rows.size).firstOrNull { run(rows[it]) < TIP_HEAD_ROW * space } ?: return null
        return end.takeIf { end / space in TIP_HEAD_HEIGHT && mask.height - end >= TIP_HEAD_FLAG * space }
    }

    /** The rows [range] of [mask], as an image of their own. */
    private fun rowsOf(mask: InkMask, range: IntRange): InkMask {
        val out = InkMask(mask.width, range.last - range.first + 1)
        for (y in range) for (x in 0 until mask.width) if (mask[x, y]) out[x, y - range.first] = true
        return out
    }

    /** The ink of [parts] in one mask, each where it is on the page. */
    private fun union(parts: List<Blob>): InkMask {
        val x0 = parts.minOf { it.x0 }
        val y0 = parts.minOf { it.y0 }
        val out = InkMask(parts.maxOf { it.x1 } - x0 + 1, parts.maxOf { it.y1 } - y0 + 1)
        for (p in parts) for (y in 0 until p.mask.height) for (x in 0 until p.mask.width) if (p.mask[x, y]) out[p.x0 - x0 + x, p.y0 - y0 + y] = true
        return out
    }

    /**
     * A flag piece's hooks: on its columns w/4 .. w/2, the ink runs at least max(1, rnd(T/2)) long;
     * the most frequent count of 1 or more (ties: the smaller; none: 1), at most 3.
     */
    private fun hooks(mask: InkMask): Int {
        val minRun = maxOf(1, rnd(thickness / 2))
        val counts = IntArray(8)
        for (x in mask.width / 4..mask.width / 2) {
            var n = 0
            var y = 0
            while (y < mask.height) {
                if (!mask[x, y]) {
                    y++
                    continue
                }
                var end = y
                while (end + 1 < mask.height && mask[x, end + 1]) end++
                if (end - y + 1 >= minRun) n++
                y = end + 1
            }
            if (n < counts.size) counts[n]++
        }
        var best = 1
        if ((1 until 8).any { counts[it] > 0 }) for (k in 2 until 8) if (counts[k] > counts[best]) best = k
        return best.coerceIn(1, 3)
    }

    /**
     * Time signature digits read again with the staff lines kept (SPEC 11.5): each digit-like
     * symbol's half of its staff, then the other half, cut from the deskewed image and read by the
     * digit classifier; the readings replace the symbols. A symbol as tall as the staff, across its
     * lines, may be a time signature whose digits touch through a staff line and make one blob the
     * classifier names otherwise (Mistral gagnant: 12/8 read as mf, 9/8 as a C clef, 6/8 as a
     * natural, the measures then 3/4 long): it is one when a digit is read in both halves of the
     * staff there, else it stays what it was named ([mayBeDigits]).
     */
    private fun timeSignatures(symbols: List<BitmapSymbol>): List<BitmapSymbol> {
        val keep = symbols.filterNot { isDigit(it) || mayBeDigits(it) }.toMutableList()
        val done = mutableSetOf<List<Int>>()
        for (s in symbols.filter(::mayBeDigits)) {
            val read = readDigits(s, done)
            if (read.count { it.second } > 0 && read.count { !it.second } > 0) keep += read.map { it.first } else keep += s
        }
        for (s in symbols.filter(::isDigit).sortedWith(compareBy({ -it.confidence }, { it.blob }))) keep += readDigits(s, done).map { it.first }
        return keep
    }

    /**
     * An arpeggio's wavy line, which the classifier has no class for and names a quarter rest (as
     * tall and narrow): a "rest" holding a vertical stroke (the wave's spine, inked all along; a
     * rest's strokes are slanted) just before a note at its height (Mistral gagnant: every rolled
     * chord had a quarter rest before it).
     */
    internal fun arpeggios(symbols: List<BitmapSymbol>): List<BitmapSymbol> {
        val heads = symbols.filter { it.name.startsWith("notehead") }
        return symbols.map { s ->
            if (s.name == "restQuarter" && s.blob in blobs.indices && blobs[s.blob].stems.isNotEmpty() && heads.any { h ->
                    h.x0 >= s.x1 - 0.2 * space && h.x0 <= s.x1 + ARPEGGIO_GAP * space && h.centerY >= s.y0 - 0.5 * space && h.centerY <= s.y1 + 0.5 * space
                }
            ) s.copy(name = WAVY_LINE) else s
        }
    }

    /**
     * Whether [b] is an arpeggio's wavy line, whatever the classifier named it (Halleluya's
     * "other" or "composite"): narrow and tall, one stroke per row (a few rows aside), its middle
     * swaying left and right again and again, by [WAVE_SWAY] of a space at least, and turning at
     * least [WAVE_TURNS] times a space (a quarter rest, a zigzag too, turns two or three times).
     */
    internal fun isWavyLine(b: Blob): Boolean {
        val w = b.x1 - b.x0 + 1
        val h = b.y1 - b.y0 + 1
        if (b.pass != 1 || w < WAVE_WIDTH_MIN * space || w > WAVE_WIDTH_MAX * space || h < WAVE_HEIGHT_MIN * space) return false
        var split = 0
        val middles = (0 until h).mapNotNull { y ->
            val runs = mutableListOf<Pair<Int, Int>>()
            var x = 0
            while (x < w) {
                if (!b.mask[x, y]) {
                    x++
                    continue
                }
                val start = x
                while (x < w && b.mask[x, y]) x++
                runs += start to x - 1
            }
            if (runs.size > 1) split++
            runs.singleOrNull()?.let { (a, z) -> (a + z) / 2.0 }
        }
        if (split > WAVE_SPLIT_ROWS * h) return false
        // the turns of the middle, each a sway of at least [WAVE_SWAY] from the last extreme
        val sway = maxOf(2.0, WAVE_SWAY * space)
        var turns = 0
        var extreme = middles.firstOrNull() ?: return false
        var rising: Boolean? = null
        // before the first sway, the leftmost and rightmost middles so far: a line may start mid-sway
        var low = extreme
        var high = extreme
        for (m in middles) {
            when (rising) {
                null -> {
                    low = minOf(low, m)
                    high = maxOf(high, m)
                    if (m - low >= sway || high - m >= sway) {
                        rising = m - low >= sway
                        extreme = m
                    }
                }
                true -> if (m > extreme) extreme = m else if (extreme - m >= sway) {
                    turns++
                    rising = false
                    extreme = m
                }
                false -> if (m < extreme) extreme = m else if (m - extreme >= sway) {
                    turns++
                    rising = true
                    extreme = m
                }
            }
        }
        return turns >= maxOf(WAVE_MIN_TURNS.toDouble(), WAVE_TURNS * h / space)
    }

    private fun isDigit(s: BitmapSymbol) = s.name.startsWith("timeSig") && s.name.length > 7 && s.name.substring(7).all { it.isDigit() }

    /**
     * Whether a symbol named otherwise may be a time signature misread: one as tall as its staff,
     * across its lines; or a bass or C clef past a staff's start (Mistral gagnant, 81: a 3/4 read
     * as two bass clefs, the melody then read in the bass clef).
     */
    internal fun mayBeDigits(s: BitmapSymbol): Boolean = !isDigit(s) && s.name !in NEVER_DIGITS && staves.any { st ->
        st.left <= s.centerX && s.centerX <= st.right && (
            (s.y0 <= st.top + 0.5 * space && s.y1 >= st.bottom - 0.5 * space && s.y1 - s.y0 + 1 <= (4 + TIME_SIGNATURE_MARGIN) * space) ||
                ((s.name == "fClef" || s.name == "cClef") && st.left + OPENING_CLEF_REACH * space < s.centerX &&
                    s.centerY >= st.top - 0.5 * space && s.centerY <= st.bottom + 0.5 * space)
            )
    }

    /**
     * Whether a symbol named a treble clef is one: it reaches from over its staff's top line to
     * under its bottom line (a clef change drawn small too). An octave line's "8" and its hook, on
     * a scan, were read as a treble clef over the staff, and the notes after it a fifth off.
     */
    internal fun clefFits(s: BitmapSymbol): Boolean {
        if (!s.name.startsWith("gClef")) return true
        val staff = nearestStaff(s, 4.0) ?: return false
        return s.y0 <= staff.top + 0.3 * space && s.y1 >= staff.bottom + 0.3 * space
    }

    /** The digits read in [s]'s staff halves, each with whether it is in the upper half; each half once ([done]). */
    private fun readDigits(s: BitmapSymbol, done: MutableSet<List<Int>>): List<Pair<BitmapSymbol, Boolean>> {
        val si = staves.indexOfFirst { st ->
            st.top - 0.5 * space <= s.centerY && s.centerY <= st.bottom + 0.5 * space && st.left - space <= s.centerX && s.centerX <= st.right + space
        }
        if (si < 0) return emptyList()
        val staff = staves[si]
        val upper = s.centerY < staff.rows[2] + staff.off((s.x0 + s.x1) / 2)
        val out = mutableListOf<Pair<BitmapSymbol, Boolean>>()
        for (half in listOf(upper, !upper)) {
            val (crop, box) = digitSlot(staff, s.x0, s.x1, half) ?: continue
            val key = listOf(si, if (half) 1 else 0) + box.toList()
            if (!done.add(key)) continue
            for ((digit, at) in split(crop, box)) {
                val read = model.digits.classify(Features.of(digit, space, model.thresholds))
                if (read.name != "other") out += BitmapSymbol(read.name, at[0], at[1], at[2], at[3], read.score, s.blob) to half
            }
        }
        return out
    }

    /**
     * A number of two digits (12/8) cut in two at its thinnest column in the middle third, when
     * wider than [MAX_DIGIT_WIDTH] spaces: the digit classifier reads one digit, and two digits
     * often touch.
     */
    internal fun split(crop: InkMask, box: IntArray): List<Pair<InkMask, IntArray>> {
        if (crop.width <= MAX_DIGIT_WIDTH * space) return listOf(crop to box)
        val ink = IntArray(crop.width) { x -> (0 until crop.height).count { crop[x, it] } }
        val cut = (crop.width / 3..2 * crop.width / 3).minByOrNull { ink[it] } ?: return listOf(crop to box)
        return listOfNotNull(
            Blobs.crop(db, box[0], box[1], box[0] + cut - 1, box[3]),
            Blobs.crop(db, box[0] + cut + 1, box[1], box[2], box[3]),
        )
    }

    /**
     * The digit in the upper (lines 1-3) or lower (lines 3-5) half of [staff] around columns
     * [x0]..[x1], cut from the deskewed image with its staff lines; null when there is none.
     */
    private fun digitSlot(staff: BitmapStaff, x0: Int, x1: Int, upper: Boolean): Pair<InkMask, IntArray>? {
        val from = maxOf(x0, 0)
        val to = minOf(x1, db.width - 1)
        if (from > to) return null
        val (a, b) = if (upper) 0 to 2 else 2 to 4
        val off = staff.off(from + (to - from + 1) / 2)
        val m = rnd(thickness / 2)
        val r0 = staff.rows[a] + off - m
        val r1 = staff.rows[b] + off + m
        if (r0 < 0 || r1 >= db.height) return null
        val lines = intArrayOf(staff.rows[a] + off, staff.rows[a + 1] + off, staff.rows[b] + off)
        val inner = (r0..r1).filter { r -> lines.all { kotlin.math.abs(r - it) > m + 1 } }
        if (inner.isEmpty()) return null
        val inked = { x: Int -> inner.any { db[x, it] } }
        val start = (from..to).firstOrNull(inked) ?: return null
        val gapMax = rnd(0.2 * space)
        var right = start
        var gap = 0
        var x = start
        while (x + 1 < db.width) {
            x++
            if (inked(x)) {
                right = x
                gap = 0
            } else if (++gap > gapMax) {
                break
            }
        }
        var left = start
        gap = 0
        x = start
        while (x - 1 >= 0) {
            x--
            if (inked(x)) {
                left = x
                gap = 0
            } else if (++gap > gapMax) {
                break
            }
        }
        val (crop, box) = Blobs.crop(db, left, r0, right, r1) ?: return null
        return crop to box
    }

    companion object {
        /** Never a time signature read wrong: the treble clef (taller than a staff), and what names no symbol. */
        private val NEVER_DIGITS = setOf("gClef", "gClef8vb", "slur", "beam", "composite", "other", "text")

        /** A system's opening clef starts within this many spaces of its staff's left end. */
        private const val OPENING_CLEF_REACH = 4.0

        /** Two pieces of a flag side by side are at most this far apart (spaces): the gap a stem taken out leaves. */
        private const val FLAG_PIECE_GAP = 0.3

        /** A piece named nothing is a flag's root when it starts this near its stem's end (spaces). */
        private const val FLAG_ROOT_REACH = 0.5

        /** A component named a clef is a chord when a stem runs over this share of its height. */
        private const val CLEF_STEM = 0.75

        // a second's two heads in one piece: this wide (spaces), each this tall, their centres this far apart
        private val SECOND_WIDTH = 1.8..3.2
        private val SECOND_HEAD = 0.7..1.4
        private val SECOND_STEP = 0.3..0.8

        // a head at a flag's tip: rows this wide at least (spaces), a space wide this near the tip, this tall together, and this much flag past them
        private const val TIP_HEAD_ROW = 0.5
        private const val TIP_HEAD_REACH = 0.5
        private val TIP_HEAD_HEIGHT = 0.7..1.4
        private const val TIP_HEAD_FLAG = 1.5

        /** The name of an arpeggio's wavy line. */
        const val WAVY_LINE = "wiggleArpeggiatoUp"

        // an arpeggio's wavy line: this wide and at least this tall (spaces), at most this share of
        // its rows split in two strokes, swaying this far (spaces), turning this often (turns a space, and at least)
        private const val WAVE_WIDTH_MIN = 0.3
        private const val WAVE_WIDTH_MAX = 0.8
        private const val WAVE_HEIGHT_MIN = 2.0
        private const val WAVE_SPLIT_ROWS = 0.1
        private const val WAVE_SWAY = 0.1
        private const val WAVE_TURNS = 1.0
        private const val WAVE_MIN_TURNS = 4

        // an octave sign's dashes: at most this tall (spaces, over a line's thickness), this wide
        private const val DASH_HEIGHT = 0.4
        private const val DASH_MIN = 0.25
        private const val DASH_MAX = 1.5

        // the gap before the first dash (past the sign's "va" or "ma") and between dashes, in spaces
        private const val FIRST_DASH_GAP = 3.0
        private const val DASH_GAP = 2.0

        private const val MIN_DASHES = 2

        // how far out of its staff an octave sign followed by its dashes stands: as far as notes on ledger lines
        private const val OCTAVE_REACH = 8.0

        /** A tuplet's number stands this close over or under its beamed group (spaces). */
        private const val TUPLET_GAP = 1.5

        /** A head on its stem down into a staff is its note this far out of it at most (spaces). */
        private const val STEMMED_HEAD_REACH = 7.0

        /** A fermata's dot is at most this wide and tall, in spaces. */
        private const val DOT_SIZE = 0.7

        /** An arpeggio stands this close (in spaces) before its chord's heads. */
        private const val ARPEGGIO_GAP = 1.5

        /** How much taller than the staff (in spaces) a time signature's blob may be. */
        private const val TIME_SIGNATURE_MARGIN = 0.6

        /** A time signature digit is at most this wide (in spaces); "12" is 2.6 wide, "8" 1.5. */
        private const val MAX_DIGIT_WIDTH = 2.2

        /** A metronome mark's head is at most this tall (in spaces): smaller than a staff's. */
        private const val METRONOME_HEAD = 0.85

        /** A stroke of a metronome mark's "=" is at most this thick (in spaces), and starts at most this far right of the note. */
        private const val EQUALS_STROKE = 0.35
        private const val EQUALS_REACH = 2.5

        /** Around a metronome mark's digits, the white kept in their picture read as text, in their height. */
        private const val TEXT_MARGIN = 0.3

        /** A 0's hole starts at most this share of its height down (a 6's, halfway down or lower). */
        private const val ZERO_HOLE_TOP = 0.35

        /** A metronome mark's dot is at most this wide and tall (in spaces). */
        private const val DOT = 0.4

        /** A tuplet's number is this tall (spaces). */
        val NUMBER_HEIGHT = 1.0..2.0

        /** ... each of its digits this wide at most (spaces). */
        const val NUMBER_DIGIT_WIDTH = 1.5

        /** ... this far apart at most (spaces). */
        const val NUMBER_GAP = 0.6

        /** ... their tops and bottoms this close (spaces). */
        const val NUMBER_LEVEL = 0.3

        /** ... and a beam this close over or under it (spaces). */
        const val NUMBER_BEAM_REACH = 1.5

        val NON_SYMBOLS = setOf("other", "text", "slur", "beam", "composite")
        /** A tie's arc is at least this wide, in spaces. */
        // a piece named a composite is a beam when one of its beams spans this share of it, the
        // piece this long at least (spaces)
        private const val BEAM_PIECE_SPAN = 0.8

        // a flag's piece cut from its stem starts this far right of it at most (spaces)
        private const val FLAG_BESIDE_STEM = 1.0

        // a head's piece in a chord's stack: its width and height (spaces)
        private val STACKED_HEAD_WIDTH = 1.0..1.7
        private val STACKED_HEAD_HEIGHT = 0.7..1.2
        private const val BEAM_PIECE_MIN_LENGTH = 2.0

        private const val ARC_MIN_WIDTH = 1.5

        /** A tie's arc is at most this tall, in spaces. */
        private const val ARC_MAX_HEIGHT = 0.8

        /** A tie's stroke is at most this thick in a column, in spaces. */
        private const val ARC_STROKE = 0.35

        /** A tie's middle lies at least this far over or under its ends, in spaces. */
        private const val ARC_BULGE = 0.15

        val FLAGS = setOf("flag8thUp", "flag8thDown", "flag16thUp", "flag16thDown", "flag32ndUp", "flag32ndDown")
        private val FLAG_NAMES = listOf("flag8th", "flag16th", "flag32nd")
        private val HEADS_AND_RESTS = setOf("noteheadBlack", "noteheadHalf", "noteheadWhole", "restWhole", "restQuarter", "rest8th", "rest16th", "rest32nd")

        /** How far (in spaces) out of a staff each class may stand; 4.5 for the others. */
        private val REACH: Map<String, Double> = mapOf(
            "restWhole" to 1.0, "restQuarter" to 0.6, "rest8th" to 0.8, "rest16th" to 1.0, "rest32nd" to 1.2,
            "gClef" to 1.0, "fClef" to 0.5, "cClef" to 0.5, "timeSigCommon" to 0.3, "timeSigCutCommon" to 0.6,
        ) + (0..9).associate { "timeSig$it" to 0.3 }
    }
}
