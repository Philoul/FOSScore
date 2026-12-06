package com.musigatto.fosscore.musicxml

import kotlin.math.abs
import org.json.JSONArray
import org.json.JSONObject

/**
 * How to lay out the score: pages of [width] × [height] pixels (the viewport), music at
 * [scale] percent of Verovio's default size, transposed by [semitones], showing [parts] (empty
 * shows them all) with lyrics placed as [lyrics], keeping the lyrics of the parts left out when
 * [hiddenLyrics]. [marginTop] and [marginBottom] pixels of every page stay free of music, for
 * bars the viewer draws over the page. [annotating] spaces the lines of music out, to leave room
 * for annotations between them. [fileBreaks] keeps the lines and pages the file writes (the
 * MusicXML read from a PDF keeps the PDF's) and spreads the lines over each page as the PDF
 * does, where the music is otherwise broken to fit the page and packed at its top. Music
 * [fromPdf] hides the staves its PDF hides on its first line too, however it is laid out.
 * [linesAt], when not 0, is the scale of the music size of 100 % of a PDF's music, from which it
 * is made as large as fills as many lines as the file writes, but no larger than the file's
 * fullest page fits the screen ([fitted]): [scale] goes on from it. [lineByLine] lays each line
 * the file writes on a page of its own, as high as the line, without the title: a PDF's lines one
 * by one, to be shown under the PDF's own (the comparative view).
 */
data class LayoutSpec(
    val width: Int,
    val height: Int,
    val scale: Int = 100,
    val semitones: Int = 0,
    val parts: Set<String> = emptySet(),
    val lyrics: LyricsPlacement = LyricsPlacement.FILE,
    val hiddenLyrics: Boolean = false,
    val marginTop: Int = 0,
    val marginBottom: Int = 0,
    val annotating: Boolean = false,
    val fileBreaks: Boolean = false,
    val fromPdf: Boolean = false,
    val linesAt: Int = 0,
    val lineByLine: Boolean = false
) {
    /**
     * This layout with the music size of 100 % as large as fills [fileLines] lines (the file's)
     * where Verovio makes [verovioLines] of it at [linesAt] (the lines it makes are about as many
     * as the music is large), and no larger than [fitScale], where the file's fullest page fits
     * the screen ([fitScale]); [scale] goes on from it. Without lines to go by, as it is.
     */
    fun fitted(fileLines: Int?, verovioLines: Int, fitScale: Int = MAX_SCALE): LayoutSpec = copy(
        scale = if (linesAt > 0 && fileLines != null && fileLines > 0 && verovioLines > 0) {
            val full = minOf(linesAt * fileLines / verovioLines, fitScale)
            (scale * full / linesAt).coerceIn(MIN_SCALE, MAX_SCALE)
        } else scale,
        linesAt = 0,
    )

    init {
        require(width > 0 && height > 0) { "empty viewport" }
        require(marginTop >= 0 && marginBottom >= 0 && marginTop + marginBottom < height) { "margins larger than the page" }
        require(scale in MIN_SCALE..MAX_SCALE) { "scale out of range: $scale" }
        require(semitones in -12..12) { "transposition out of range: $semitones" }
    }

    companion object {
        const val MIN_SCALE = 10
        const val MAX_SCALE = 400

        // Verovio draws a five-line staff 72 px high at scale 100.
        private const val STAFF_PX_AT_100 = 72f

        // A comfortable staff on a tablet held at arm's length on a music stand.
        private const val STAFF_MM = 7f

        /**
         * A starting music size for a screen of [widthPx] × [heightPx] at [densityDpi]: staves
         * about 7 mm high, but never more than 1/14 of the shorter side (on a phone, 7 mm would
         * leave one measure per line).
         *
         * Use `DisplayMetrics.densityDpi`, not `xdpi`: some ROMs report a wrong `xdpi` (the
         * Galaxy Tab 3 gave a 2.5 times too large size).
         */
        fun defaultScale(widthPx: Int, heightPx: Int, densityDpi: Int): Int {
            val staffPx = minOf(STAFF_MM / 25.4f * densityDpi, minOf(widthPx, heightPx) / 14f)
            return Math.round(staffPx / STAFF_PX_AT_100 * 100f).coerceIn(20, 200)
        }
    }
}

/**
 * What to play: the parts heard ([audible], null hears the parts shown), instruments replacing
 * the file's (General MIDI program per part id), and a tempo factor (1.0 = as written).
 */
data class SoundSpec(
    val audible: Set<String>? = null,
    val programs: Map<String, Int> = emptyMap(),
    val tempo: Double = 1.0
)

/**
 * The scale at which pages [heights] px high at the scale [at] are no higher than [room] px: the
 * music, its margins, its page all scale together.
 */
fun fitScale(heights: List<Int>, at: Int, room: Int): Int =
    heights.maxOrNull()?.takeIf { it > 0 }?.let { (at.toLong() * room / it).toInt() } ?: LayoutSpec.MAX_SCALE

/** Verovio options (JSON) for a [LayoutSpec]. */
internal object VerovioOptions {
    // Page margins in Verovio units (1/10 mm at scale 100).
    private const val MARGIN = 40

    // Verovio's default (1.2) let words touch in narrow measures of real songs.
    private const val LYRIC_WORD_SPACE = 2.5

    // Room between two lines of music while annotating, in half staff spaces: Verovio's 4 leaves
    // about 8 staff spaces from one staff to the next, 16 leaves about 14, room to write above
    // and below a staff.
    private const val ANNOTATION_SYSTEM_SPACING = 16

    // The room between the staves of a line, in half staff spaces: no less than a cue staff's
    // worth, no more than Verovio takes (48)
    private const val MIN_SPACING_STAFF = 8
    private const val MAX_SPACING_STAFF = 24

    // Tempo factors outside this range make no musical sense and stress the MIDI player.
    const val MIN_TEMPO = 0.2
    const val MAX_TEMPO = 4.0

    fun layout(spec: LayoutSpec, staffDistance: Double? = null): JSONObject = JSONObject().apply {
        // Verovio page units are 1/10 mm at scale 100: this maps one page to the viewport.
        put("pageWidth", (spec.width * 100 / spec.scale).coerceIn(100, 100_000))
        put("pageHeight", (spec.height * 100 / spec.scale).coerceIn(100, 60_000))
        put("scale", spec.scale)
        put("pageMarginLeft", MARGIN)
        put("pageMarginRight", MARGIN)
        put("pageMarginTop", MARGIN + spec.marginTop * 100 / spec.scale)
        put("pageMarginBottom", MARGIN + spec.marginBottom * 100 / spec.scale)
        // the number of each measure and staff in the SVG (data-n): what annotations hang on
        put("svgAdditionalAttribute", JSONArray(listOf("measure@n", "staff@n")))
        put("breaks", if (spec.fileBreaks) "encoded" else "auto")
        put("footer", "none")
        put("header", "auto")
        put("adjustPageHeight", false)
        put("svgViewBox", true)
        // No indentation: about half the size, so MuPDF parses it faster.
        put("svgFormatRaw", true)
        put("transpose", interval(spec.semitones))
        put("lyricWordSpace", LYRIC_WORD_SPACE)
        // no "//" between lines hiding staves: a PDF draws none
        put("systemDivider", "none")
        // Verovio keeps the options it was given until given others: what a layout may set below
        // is set every time, Verovio's own when it does not apply (a layout measuring a PDF's
        // music left its lines spread over the page to the music laid out after it)
        put("spacingSystem", DEFAULT_SPACING_SYSTEM)
        put("condenseFirstPage", false)
        put("justifyVertically", false)
        put("justificationMaxVertical", DEFAULT_JUSTIFICATION_MAX_VERTICAL)
        put("justificationBraceGroup", DEFAULT_JUSTIFICATION_GROUP)
        put("justificationBracketGroup", DEFAULT_JUSTIFICATION_GROUP)
        put("justificationStaff", DEFAULT_JUSTIFICATION_GROUP)
        put("minLastJustification", DEFAULT_MIN_LAST_JUSTIFICATION)
        put("spacingStaff", DEFAULT_SPACING_STAFF)
        if (spec.annotating) put("spacingSystem", ANNOTATION_SYSTEM_SPACING)
        // the staves the PDF hides on a line (a part resting there) hidden on its first page
        // too: Verovio leaves that page whole otherwise
        if (spec.fileBreaks || spec.fromPdf) put("condenseFirstPage", true)
        // the lines of a page laid out like its PDF spread over the page, as the PDF's do
        if (spec.fileBreaks) {
            put("justifyVertically", true)
            put("justificationMaxVertical", 1.0)
            // the lines spread apart, not the staves of one line (a piano's two, a voice over its piano)
            put("justificationBraceGroup", 0.0)
            put("justificationBracketGroup", 0.0)
            put("justificationStaff", 0.0)
            // and its last line goes across the page, as the PDF's
            put("minLastJustification", 0.0)
            // the room the PDF leaves between the staves of a line (Verovio counts half spaces)
            staffDistance?.let { put("spacingStaff", Math.round(it * 2).toInt().coerceIn(MIN_SPACING_STAFF, MAX_SPACING_STAFF)) }
        }
        // each line of the file on a page of its own, as high as it: pages too short for two
        if (spec.lineByLine) {
            put("breaks", "line")
            put("pageHeight", LINE_PAGE_HEIGHT)
            put("adjustPageHeight", true)
            put("header", "none")
            put("justifyVertically", false)
        }
    }

    // a page shorter than any line of music (Verovio units): one line a page
    private const val LINE_PAGE_HEIGHT = 100

    /**
     * The options that count the lines Verovio makes of the music at [LayoutSpec.linesAt], on the
     * page width of [spec]: broken to fit, on pages too short to hold two lines, so it makes a page
     * of each ([LayoutSpec.fitted]).
     */
    fun linesCount(spec: LayoutSpec): JSONObject = layout(spec.copy(scale = spec.linesAt, fileBreaks = false, annotating = false, marginTop = 0, marginBottom = 0)).apply {
        put("pageHeight", LINES_COUNT_HEIGHT)
        put("breaks", "auto")
    }

    // a page shorter than any line of music (Verovio units)
    private const val LINES_COUNT_HEIGHT = 100

    // Verovio's own values of the options a layout may set (Verovio 6.3, options.cpp)
    private const val DEFAULT_SPACING_SYSTEM = 4
    private const val DEFAULT_JUSTIFICATION_MAX_VERTICAL = 0.2
    private const val DEFAULT_JUSTIFICATION_GROUP = 1.0
    private const val DEFAULT_MIN_LAST_JUSTIFICATION = 0.8
    private const val DEFAULT_SPACING_STAFF = 12

    /**
     * The options that lay the music out at [LayoutSpec.linesAt] on the page width of [spec] as
     * the file breaks it into lines and pages, each page as high as its music and Verovio's
     * margins: how high each is ([fitScale]).
     */
    fun pageHeights(spec: LayoutSpec, staffDistance: Double? = null): JSONObject =
        layout(spec.copy(scale = spec.linesAt, fileBreaks = true, annotating = false, marginTop = 0, marginBottom = 0), staffDistance).apply {
            put("pageHeight", PAGE_HEIGHTS_HEIGHT)
            put("adjustPageHeight", true)
            // its lines not spread over the page: Verovio then leaves a page as high as it is let be
            put("justifyVertically", false)
        }

    // a page higher than any page of music (Verovio units)
    private const val PAGE_HEIGHTS_HEIGHT = 60_000

    /** The cheapest layout (one endless system), for a toolkit that is never drawn. */
    fun unpaged(semitones: Int): JSONObject =
        JSONObject().put("transpose", interval(semitones)).put("breaks", "none")

    private val INTERVALS = listOf("P1", "m2", "M2", "m3", "M3", "P4", "A4", "P5", "m6", "M6", "m7", "M7", "P8")

    /** Verovio's transposition interval for [semitones] (-12..12), "" for none. */
    fun interval(semitones: Int): String {
        if (semitones == 0) return ""
        val name = INTERVALS[abs(semitones).coerceAtMost(12)]
        return if (semitones < 0) "-$name" else name
    }
}
