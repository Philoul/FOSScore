package com.musigatto.fosscore.ui.viewer

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.musigatto.fosscore.BuildConfig
import com.musigatto.fosscore.R
import com.musigatto.fosscore.musicxml.LayoutSpec
import com.musigatto.fosscore.ocr.GrayCrop
import com.musigatto.fosscore.ocr.OcrText
import com.musigatto.fosscore.ocr.TesseractReader
import com.musigatto.fosscore.ocr.TextKind
import com.musigatto.fosscore.ocr.TextReader
import com.musigatto.fosscore.pdf.MuPdfDoc
import com.musigatto.fosscore.pdfscore.ChordSymbols
import com.musigatto.fosscore.pdfscore.CommonSymbols
import com.musigatto.fosscore.pdfscore.MuPdfSvg
import com.musigatto.fosscore.pdfscore.MusicFont
import com.musigatto.fosscore.pdfscore.MusicXmlWriter
import com.musigatto.fosscore.pdfscore.OutlineSymbols
import com.musigatto.fosscore.pdfscore.OutlineText
import com.musigatto.fosscore.pdfscore.PageDrawing
import com.musigatto.fosscore.pdfscore.ScoreReader
import com.musigatto.fosscore.pdfscore.ScoreReading
import com.musigatto.fosscore.pdfscore.SmuflCodes
import com.musigatto.fosscore.pdfscore.Staves
import com.musigatto.fosscore.pdfscore.SymbolClassifier
import com.musigatto.fosscore.pdfscore.bitmap.BitmapPage
import com.musigatto.fosscore.pdfscore.bitmap.GrayImage
import com.musigatto.fosscore.pdfscore.bitmap.InkMask
import com.musigatto.fosscore.pdfscore.bitmap.OmrModel
import com.musigatto.fosscore.pdfscore.music.Chord
import com.musigatto.fosscore.score.MusicXmlPages
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Prototype: a PDF score read into MusicXML, kept beside the PDF as its companion ([PdfCompanion]):
 * the PDF stays the page shown, the companion is what ▶ plays. Each stage is timed, to try the
 * recognition (:pdfscore) on a device. The PDF's music glyphs are named by their SMuFL code points
 * (what MuseScore's PDFs carry), or, printed without fonts, by their look; a scanned page is drawn
 * in gray and read by its pixels.
 */
internal sealed interface Conversion {
    data class Reading(val page: Int, val pages: Int) : Conversion
    data object Recognising : Conversion
    data class Done(val report: ConversionReport) : Conversion
    data class Failed(val reason: String) : Conversion
}

internal data class ConversionReport(
    val pages: Int,
    /** The pages read as scans (by their pixels). */
    val scanned: Int,
    val measures: Int,
    val parts: Int,
    val notes: Int,
    val glyphs: Int,
    val named: Int,
    val traceMs: Long,
    val readMs: Long,
    val writeMs: Long,
)

/**
 * The MusicXML companion of a PDF score, kept as a file while the feature is a prototype (the
 * library's database gets it once it works). [key] names the PDF: its hash (the MD5 of its
 * content, which the library export keeps), or its uri outside the library. A PDF in which no music
 * was found gets a mark instead, so that ▶ goes to the metronome at once the next time.
 */
internal object PdfCompanion {
    /** The folder of the companions, inside `filesDir` (the library export carries it). */
    const val DIR = "companions"

    /** A companion's extension. */
    const val EXTENSION = "musicxml"

    private fun dir(context: Context) = File(context.filesDir, DIR)

    internal fun name(key: String) =
        if (HASH.matches(key)) key else key.hashCode().toUInt().toString(16) + "-" + key.length

    private val HASH = Regex("[0-9a-f]{32}")

    fun file(context: Context, key: String): File = File(dir(context), name(key) + "." + EXTENSION)

    /** A companion's places on the PDF ([CompanionPlaces]), beside it. */
    const val PLACES_EXTENSION = "places"

    private fun placesFile(context: Context, key: String): File = File(dir(context), name(key) + "." + PLACES_EXTENSION)

    /**
     * What a development build read of the PDF's text, raw ([OcrTrace]), beside its companion: the
     * library export carries it, to tell a misreading of the tablet from one of the reader.
     */
    const val OCR_EXTENSION = "ocr"

    private fun ocrFile(context: Context, key: String): File = File(dir(context), name(key) + "." + OCR_EXTENSION)

    /** Keeps [trace] as the raw text read of [key] ([OCR_EXTENSION]). */
    fun keepOcr(context: Context, key: String, trace: OcrTrace) {
        dir(context).mkdirs()
        written(ocrFile(context, key), trace.text())
    }

    /** Where the companion's notes are on the PDF; null when they were not kept. */
    fun places(context: Context, key: String): CompanionPlaces? = readPlaces(placesFile(context, key))

    /**
     * Whether the PDF has a companion read by this reader ([READER_STAMP]): one read by an older
     * reader is read again (in the background), for what the newer one reads that it did not.
     */
    fun isCurrent(context: Context, key: String): Boolean = file(context, key).isFile &&
        runCatching { CompanionPlaces.readerOf(placesFile(context, key).readText()) }.getOrNull() == READER_STAMP

    /** The PDF left the library: its companion, or its mark, goes too. */
    fun forget(context: Context, key: String) {
        file(context, key).delete()
        placesFile(context, key).delete()
        ocrFile(context, key).delete()
        noMusic(context, key).delete()
        File(context.cacheDir, "scores/" + file(context, key).name).deleteRecursively()
        dropParts(context, key)
    }

    /**
     * The music of the first [pages] pages of the PDF, kept while the rest is read: ▶ plays it
     * at once, and the music goes on in the whole reading once it is kept. Never taken for the
     * companion: a reading cut short leaves no partial companion behind as if it were whole.
     */
    fun partFile(context: Context, key: String, pages: Int): File = File(dir(context), "${name(key)}.part-$pages.$EXTENSION")

    private fun partPlacesFile(context: Context, key: String, pages: Int): File =
        File(dir(context), "${name(key)}.part-$pages.$PLACES_EXTENSION")

    /** Where the notes of the part read ([partFile]) are on the PDF. */
    fun partPlaces(context: Context, key: String, pages: Int): CompanionPlaces? = readPlaces(partPlacesFile(context, key, pages))

    /** Keeps the music of the first [pages] pages ([partFile]); the parts kept before go. */
    fun keepPart(context: Context, key: String, pages: Int, xml: String, places: String) {
        dir(context).mkdirs()
        written(partPlacesFile(context, key, pages), places)
        written(partFile(context, key, pages), xml)
        dropParts(context, key, keep = pages)
    }

    // the parts of the reading of [key] kept so far but [keep], and what playing them kept
    private fun dropParts(context: Context, key: String, keep: Int? = null) {
        val prefix = "${name(key)}.part-"
        dir(context).listFiles { f -> f.name.startsWith(prefix) && !f.name.endsWith(".part") }.orEmpty()
            .filter { f -> keep == null || !f.name.startsWith("$prefix$keep.") }
            .forEach { f ->
                f.delete()
                File(context.cacheDir, "scores/" + f.name).deleteRecursively()
            }
    }

    // written aside, then renamed: never seen half written
    private fun written(file: File, text: String) {
        val part = File(file.path + ".part")
        part.writeText(text)
        if (!part.renameTo(file)) {
            part.delete()
            throw java.io.IOException("${file.name} not kept")
        }
    }

    /** The mark of a PDF read without finding any music, by the reader of its version. */
    private fun noMusic(context: Context, key: String): File = File(dir(context), name(key) + ".none")

    /** Whether this reader ([READER_STAMP]) found no music in the PDF already. */
    fun hasNoMusic(context: Context, key: String): Boolean =
        runCatching { noMusic(context, key).readText().trim() == READER_STAMP }.getOrDefault(false)

    fun keep(context: Context, key: String, xml: String, places: String) {
        dir(context).mkdirs()
        noMusic(context, key).delete()
        // the places first: a companion found always has its own
        val placesPart = File(dir(context), name(key) + ".places.part")
        placesPart.writeText(places)
        if (!placesPart.renameTo(placesFile(context, key))) placesPart.delete()
        // written aside, then renamed: a companion is never seen half written
        val part = File(dir(context), name(key) + ".part")
        part.writeText(xml)
        // what MusicXmlPages kept of a former companion (its summary, its music) is of other notes
        File(context.cacheDir, "scores/" + file(context, key).name).deleteRecursively()
        if (!part.renameTo(file(context, key))) {
            part.delete()
            throw java.io.IOException("companion not kept")
        }
        // the whole reading kept: its parts are of no more use
        dropParts(context, key)
    }

    /**
     * The companion of [key] opened to be played, never shown: laid out once on a page of its own
     * (playback needs a layout), or null when there is none or it cannot be read.
     */
    suspend fun open(context: Context, key: String): MusicXmlPages? = open(context, file(context, key))

    /** The part read of [key] ([partFile]) opened to be played, as [open]. */
    suspend fun openPart(context: Context, key: String, pages: Int): MusicXmlPages? = open(context, partFile(context, key, pages))

    private suspend fun open(context: Context, companion: File): MusicXmlPages? {
        val file = companion.takeIf { it.isFile } ?: return null
        return try {
            // never drawn: its music is made at once, not after a first page that never comes
            MusicXmlPages.open(context, file, soundFirst = true).also {
                // played from what its preparation kept, without the seconds of a layout
                val spec = LayoutSpec(PLAY_WIDTH, PLAY_HEIGHT)
                it.playWithoutLayout(spec)
            }
        } catch (e: Exception) {
            Log.e(LOG_TAG, "companion not opened: ${e.message}", e)
            null
        }
    }

    /**
     * Makes and keeps what the first ▶ on the PDF needs (the companion's summary, layout and
     * music), right after it is read: the first ▶ then plays at once (it took 13 s on the Tab 3).
     */
    suspend fun prepare(context: Context, key: String) {
        val file = file(context, key).takeIf { it.isFile } ?: return
        try {
            MusicXmlPages.preparePlay(context, file, LayoutSpec(PLAY_WIDTH, PLAY_HEIGHT))
        } catch (e: Exception) {
            Log.w(LOG_TAG, "companion not prepared: ${e.message}")
        }
    }

    // the page the companion is laid out on to be played (no one sees it)
    private const val PLAY_WIDTH = 1200
    private const val PLAY_HEIGHT = 1700

    fun markNoMusic(context: Context, key: String) {
        dir(context).mkdirs()
        noMusic(context, key).writeText(READER_STAMP)
    }
}

/** The places kept in [file] ([CompanionPlaces]); null when there are none or they cannot be read. */
internal fun readPlaces(file: File): CompanionPlaces? =
    file.takeIf { it.isFile }?.let { f -> runCatching { CompanionPlaces.read(f.readText()) }.getOrNull() }

/** SMuFL's code points and names, from the Bravura index Verovio's data ships in the assets. */
private object SmuflIndex {
    @Volatile
    private var codes: Map<Int, String>? = null

    fun get(context: Context): Map<Int, String> = codes ?: context.assets.open("verovio/data/Bravura.xml")
        .use { SmuflCodes.read(it.readBytes().toString(Charsets.UTF_8)) }
        .also { codes = it }
}

/**
 * The reader of the text a page draws as outlines or pixels (Tesseract, in :ocr): started the first
 * time a reading needs it, let go when the readings end ([held]). Kept for the life of the app, its
 * language data left a Galaxy Tab 3 short of memory and the music crackled from the first note.
 */
private object Ocr {
    @Volatile
    private var context: Context? = null

    /** Held by each reading of a PDF: the reader is closed when the last one ends. */
    val held = HeldResource<TextReader> { context?.let { TesseractReader.open(it) } }

    fun get(context: Context): TextReader? {
        this.context = context.applicationContext
        return held.get()
    }
}

/** The resolution the text of a page is drawn at to be read. */
private const val OCR_DPI = 300.0

/** Around a piece of text, the white kept when it is drawn to be read, in its heights. */
private const val OCR_MARGIN = 0.3

/** How much larger a part of a row of chords is drawn to be read again ([OutlineText.toReadAgain]). */
private const val READ_AGAIN_SCALE = 1.5

/**
 * [page] (page [index] of [doc], printed without its fonts) with what the music needs of its text
 * drawn as outlines, read from its pixels ([OutlineText]): the number of each metronome mark, the
 * numbers of the endings, the words over the systems ("To Coda", "D.S. al Coda", "Rall.").
 */
private suspend fun readOutlineText(
    context: Context,
    doc: MuPdfDoc,
    index: Int,
    page: PageDrawing,
    lock: suspend (suspend () -> Any?) -> Any?,
    work: () -> CoroutineDispatcher,
    /** Where each text read is written down, raw, in a development build ([OcrTrace]). */
    trace: OcrTrace? = null,
): PageDrawing {
    val (lines, spots) = OutlineText.spots(page).partition { it.kind == OutlineText.Kind.LYRICS }
    if (spots.isEmpty() && lines.isEmpty()) return page
    val reader = withContext(Dispatchers.IO) { Ocr.get(context) } ?: return page
    // the page drawn in gray once, its pieces of text cut from it: drawing each piece ran the whole
    // page, and reading a page's text took 18 s on the Tab 3 (each piece drawn alone if it fails)
    val whole = lock { withContext(work()) { doc.pageGray(index, OCR_DPI) } } as? MuPdfDoc.GrayPage
    suspend fun pieceOf(left: Double, top: Double, right: Double, bottom: Double): MuPdfDoc.GrayPage? =
        whole?.crop(OCR_DPI, left, top, right, bottom)
            ?: lock { withContext(work()) { doc.cropGray(index, OCR_DPI, left, top, right, bottom) } } as? MuPdfDoc.GrayPage
    // the lines of lyrics: each drawn once, its syllables set apart in one picture, read word by
    // word, each word given back to its syllable's place
    val scale = OCR_DPI / POINTS_PER_INCH
    val spreads = lines.mapNotNull { spot ->
        val box = spot.box
        val margin = OCR_MARGIN * box.height
        val crop = pieceOf(box.left - margin, box.top - margin, box.right + margin, box.bottom + margin) ?: return@mapNotNull null
        val words = withContext(work()) {
            val picture = spreadPicture(GrayCrop(crop.width, crop.height, crop.pixels), box.left - margin, scale, spot, margin)
            reader.readWords(picture, OCR_DPI.toInt())
        }
        trace?.add(index, "LYRICS", box.left, box.top, box.right, box.bottom, words.joinToString(" ") { it.text }, null)
        box to OutlineText.spreadWords(spot, words.map { Triple(it.left / scale - margin, it.right / scale - margin, it.text) })
    }.toMap()
    // in a row of chords (judged over all the lines on its level: chords far apart are each a line),
    // a part not read as one read again alone, drawn larger: a chord's small raised signs are read
    // badly at the size lyrics are ("Cm7(b5) F7" read "Cm765) 7"), a "C" alone was read "[6"
    val again = OutlineText.toReadAgain(spreads)
    val lyrics = spreads.mapValues { (box, spread) ->
        val placed = again[box].orEmpty().fold(spread) { read, i ->
            val (partBox, _) = read[i]
            val partMargin = OCR_MARGIN * partBox.height
            val dpi = OCR_DPI * READ_AGAIN_SCALE
            val part = lock {
                withContext(work()) { doc.cropGray(index, dpi, partBox.left - partMargin, partBox.top - partMargin, partBox.right + partMargin, partBox.bottom + partMargin) }
            } as? MuPdfDoc.GrayPage ?: return@fold read
            val reread = withContext(work()) { reader.readLine(GrayCrop(part.width, part.height, part.pixels), dpi.toInt()) }?.trim()
            trace?.add(index, "CHORDS_AGAIN", partBox.left, partBox.top, partBox.right, partBox.bottom, reread, reread?.takeIf { ChordSymbols.parse(it) != null })
            if (reread != null && ChordSymbols.parse(reread) != null) read.toMutableList().also { it[i] = partBox to reread } else read
        }
        if (Log.isLoggable(LOG_TAG, Log.DEBUG)) Log.d(LOG_TAG, "page $index: lyrics read \"${placed.joinToString(" ") { it.second }}\"")
        trace?.add(index, "LYRICS_KEPT", box.left, box.top, box.right, box.bottom, null, placed.joinToString(" ") { it.second })
        placed
    }
    val read = spots.mapNotNull { spot ->
        val box = spot.box
        val margin = OCR_MARGIN * box.height
        val crop = pieceOf(box.left - margin, box.top - margin, box.right + margin, box.bottom + margin) ?: return@mapNotNull null
        // a measure number is read as digits only: a "1" is read "I" among letters
        val kind = if (spot.kind == OutlineText.Kind.NUMBER) TextKind.DIGITS else TextKind.LINE
        val text = withContext(work()) { reader.readLine(GrayCrop(crop.width, crop.height, crop.pixels), OCR_DPI.toInt(), kind) }
        // what the music needs of it, written as a PDF with fonts would
        val meant = text?.let { read ->
            when (spot.kind) {
                OutlineText.Kind.METRONOME -> OcrText.perMinute(read)?.let { "= $it" }
                OutlineText.Kind.ENDING -> OcrText.endingNumbers(read)
                OutlineText.Kind.WORDS -> read
                OutlineText.Kind.LYRICS -> null
                OutlineText.Kind.NUMBER -> OcrText.clean(read, TextKind.DIGITS)
            }
        }
        // each text read, on demand only (adb shell setprop log.tag.<tag> DEBUG): a page of lyrics
        // flooded the log, and Android dropped the live player's lines with them
        if (Log.isLoggable(LOG_TAG, Log.DEBUG)) Log.d(LOG_TAG, "page $index: ${spot.kind} read \"$text\" -> $meant")
        trace?.add(index, spot.kind.name, box.left, box.top, box.right, box.bottom, text, meant)
        meant?.let { box to it }
    }.toMap()
    return OutlineText.withLyrics(OutlineText.withTexts(page, read), lyrics)
}

/**
 * The digits of a scan's metronome mark ([ink], the page's pixels around them, drawn at [dpi]) read
 * by Tesseract: the digit classifier, made for time signatures, reads text digits badly (Halleluya
 * m121, "♩. = 42" lost). The reader is started only when a page has such a mark; null when it
 * cannot be, the classifier then reads them.
 */
private fun scanDigits(context: Context, ink: InkMask, dpi: Double): String? {
    val reader = Ocr.get(context) ?: return null
    val pixels = ByteArray(ink.width * ink.height) { i -> if (ink.ink[i]) 0 else -1 }
    return reader.readLine(GrayCrop(ink.width, ink.height, pixels), dpi.toInt(), TextKind.DIGITS)
}

/** The model that names a scan's symbols, shipped in :pdfscore's resources. */
private object ScanModel {
    @Volatile
    private var model: OmrModel? = null

    fun get(): OmrModel? = model ?: OmrModel.load()?.also { model = it }
}

/**
 * Names the symbols of a PDF printed without its fonts by their look, compared with the music fonts
 * Verovio's data ships in the assets (Bravura, Leipzig): only the symbols the recognition knows.
 */
private object Outlines {
    private val FONTS = listOf("Bravura", "Leipzig")

    @Volatile
    private var outlines: OutlineSymbols? = null

    fun get(context: Context): OutlineSymbols = outlines ?: OutlineSymbols(cached(context) ?: built(context)).also { outlines = it }

    /** The references kept by a former build: named after the fonts and the symbols they cover, so a change builds them again. */
    private fun file(context: Context) =
        File(context.cacheDir, "pdfscore-references-${(FONTS + CommonSymbols.NAMES).hashCode().toUInt().toString(16)}.bin")

    private fun cached(context: Context): SymbolClassifier? = file(context).takeIf { it.isFile }?.let { f ->
        runCatching { java.io.DataInputStream(f.inputStream().buffered()).use { SymbolClassifier.load(it) } }.getOrNull()
    }

    /** Built from the fonts' glyph files (several seconds on a slow tablet), then kept for the next time. */
    private fun built(context: Context): SymbolClassifier = SymbolClassifier(
        FONTS.mapNotNull { font ->
            MusicFont.readVerovio(font, CommonSymbols.NAMES.toSet()) { path ->
                runCatching { context.assets.open("verovio/data/$path").use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
            }
        }.flatMap { it.symbols },
    ).also { classifier ->
        runCatching { java.io.DataOutputStream(file(context).outputStream().buffered()).use { classifier.save(it) } }
            .onFailure { Log.w(LOG_TAG, "references not kept: ${it.message}") }
    }
}

/** The resolution a scanned page is drawn at to be read (the scans the reader is made for). */
private const val SCAN_DPI = 300.0

// an A4 page at [SCAN_DPI], in pixels
private const val SCAN_MAX_WIDTH = 2480.0

/** The resolution a page [width] points wide is drawn at to be read as a scan. */
internal fun scanDpi(width: Double): Double = if (width > 0) minOf(SCAN_DPI, SCAN_MAX_WIDTH * 72 / width) else SCAN_DPI

/** The most pixels a scanned page is drawn into to be read: one and a half A4 pages at 300 dpi (the Tab 3's memory). */
internal const val SCAN_MAX_PIXELS = 1.5 * 2480 * 3508

/**
 * The resolution a scanned page [width] x [height] points, drawn first at [first] dpi with a staff
 * space of [space] pixels, is read at: the one giving its staves the size the reader is made for
 * ([BitmapPage.readDpi]), within [SCAN_MAX_PIXELS].
 */
internal fun scanReadDpi(width: Double, height: Double, first: Double, space: Double): Double =
    minOf(BitmapPage.readDpi(first, space), if (width > 0 && height > 0) 72 * kotlin.math.sqrt(SCAN_MAX_PIXELS / (width * height)) else first)

/**
 * Whether a page is a picture of music (a scan), read by its pixels: it holds an image, and no
 * staff is drawn by its lines (a scan may carry a few: a frame, a text layer, a stamp).
 */
internal fun isScan(svg: ByteArray, page: PageDrawing): Boolean =
    containsImage(svg) && Staves.find(page.withLines(page.lines.filter { it.width <= MAX_STAFF_LINE })).isEmpty()

private fun PageDrawing.withLines(lines: List<com.musigatto.fosscore.pdfscore.DrawnLine>) =
    PageDrawing(width, height, glyphs, lines, shapes, texts)

/**
 * The thickest a staff line is drawn, in points (a staff space is 5 to 9): a scan stored as strips
 * of picture may lay a band of paper under each, evenly spaced like staff lines, far thicker.
 */
private const val MAX_STAFF_LINE = 2.0

private val IMAGE_TAG = "<image".toByteArray(Charsets.US_ASCII)

private fun containsImage(svg: ByteArray): Boolean {
    val first = IMAGE_TAG[0]
    for (i in 0..svg.size - IMAGE_TAG.size) {
        if (svg[i] != first) continue
        if (IMAGE_TAG.indices.all { svg[i + it] == IMAGE_TAG[it] }) return true
    }
    return false
}

/**
 * The reader's version: a PDF in which an older reader found no music is read again by a newer
 * one, and a companion an older reader wrote is read again. Bumped when the reader learns to read
 * pages it could not, or more of them (2: pages printed without their fonts, and scans; 3: the
 * text of PDFs printed without their fonts, read by OCR: tempos, endings, words, lyrics; 4: their
 * lyrics read word by word, stacked verses, no chord symbols sung; 5: chord symbols written as
 * harmonies, lyrics further under the voice, no lyrics between a piano's staves under a voice;
 * 6: the staves a system leaves out hidden, chord symbols placed by the music of the whole
 * system, their raised signs read again, no tempo for a title; 7: the staves left out hidden
 * around a keyboard too, no tuplet number in the lyrics, tuplet brackets, words between a
 * keyboard's staves; 8: chord symbols weighed against the notes under them; 9: a chord symbol
 * written before its barline moved to the measure its notes are in, a staff drawn resting kept by
 * an invisible clef, the room between staves written as the staff distance; 10: no tie drawn in
 * short pieces read as letters of the lyrics; 11: a word of letters named as symbols on a line's
 * baseline is lyrics, a chord's 7 read "1" and its flat ">" in parentheses mended, a word read in
 * capitals shaped as small letters made small; 12: a small note set off left against a chord a
 * second under it struck with it, not a grace note; 13: in a row of chords, a part not read as one
 * read again alone, drawn larger; 14: measures numbered as the PDF prints them, a pickup 0 when it
 * prints none; 15: tempo words between a voice and its piano, deeper lyrics and words under a
 * voice, a chord symbol's 7 put back only where a raised mark was left unread, one chord read
 * twice written once, a lone capital among chords no lyric, a row of chords judged over its level
 * and its parts read as nothing read again, a chord all named as symbols read, a chord's ties in
 * the order of its heads, accents read and played; 16: a chord read twice, once guessed, as
 * read; a raised 7 read as a flat its 7; a sus's 2 read "?" its 2; a chord and its raised
 * number named as tuplets' numbers read; 17: a chord drawn as one outline, its letters named as
 * symbols, read; a beam under the staff no letter; a chord's altered note written with its sign; a
 * resting staff's clef shown again on the lines after; two words read as one at an elision each on
 * its note; 18: a chord written before a barline played there, at the middle of its text; a 7 read
 * twice one 7; a 7 guessed after a flat read "P" what the notes say; raised marks off a chord's
 * first letter; words read whole and in part once; a ">" after a root its flat; a held word placed
 * by its start; 19: a chord with no note under it placed where it stands in its measure, a
 * measure rest no mark of it; 20: a chord between two beats on the one whose notes are its own,
 * never taken off the beat; 21: on scans, a digit named an octave sign a tuplet's number; a
 * tuplet's number over part of a beam the notes it is centred on; 22: on scans, a staff whose
 * line is blurred a pixel or two off found; 23: on scans, an octave sign far over its notes kept
 * with its dashed line, the line read to where the octave ends, a "15" with it two octaves; 24: on
 * scans, an arpeggio's wavy line found by its shape, whatever the classifier named it; 25: on
 * scans, a flag's pieces a stem's gap apart joined, its hooks counted on the whole flag; 26: on
 * scans, a beam's stub a beam, whatever it was named; 27: on scans, a tie touching a staff
 * line, or over heads at a ledger line's height, no longer erased with the line; 28: on scans, a
 * symbol cut along a staff line joined; 29: a tie begun a space and a half past its head, and on
 * scans a tie's arc no time signature digit; 30: a rest on the middle line with the note before it,
 * and on scans a beam piece named a composite a beam, a head on its stem into the staff its note,
 * a component named only what it cannot be a composite; 31: tuplet numbers in a row along a sloping
 * beam, or past its end, each take it, notes making no tuplet under a number lose the far end, and
 * on scans a tuplet's number kept by its beamed group; 32: on scans, a flag whose root was cut off
 * still its stem's; 33: on scans, a piece beside a stem past its head its flag, whatever it was
 * named; 34: and one named a half head with no hole; 35: head-sized pieces stacked on a chord's
 * heads heads, and a chord's flag hanging under its heads no head; 36: a head shared by a dotted
 * and an undotted note written once, the dotted note's head hidden; 37: a clef on the line nearest
 * where it is read (an octave clef's line read by its own shape), and on scans metronome marks
 * read; 38: on scans, a head at a flag's tip a head of its own, a second's two heads on one stem no
 * beam, a clef on a stem as tall as itself a chord; 39: on scans, a piece named nothing at a stem's
 * end its flag, and a voice starting late timed after the voices that start; 40: a tuplet number on
 * a beam its notes' only, and with the notes whose stems end by it; 41: notes hanging from another
 * staff's beam that staff's, a rest by a beam in its tuplet, two-digit tuplet numbers on scans, a
 * tuplet of five or more in the time that fills its measure; 42: a tempo mark from the music under
 * its left edge, an octave line ending at a barline after its staff's last note, a tuplet number
 * beside its group its tuplet's, crossed voices set right, on scans a slur-named beam a beam and a
 * flag kept with its heads; 43: a tempo mark from where its text starts along the measure; 44: on
 * scans, a metronome mark's digits read by Tesseract; 45: a stem ends where it leaves its heads; 46:
 * on scans, a hollowless half head stacked against another head a head, a head's stem the one it
 * leaves its way; 47: a scan read at the dpi its staff space asks for).
 */
internal const val READER_VERSION = 47

/**
 * What this reader stamps on what it reads, and reads again what another stamp is on: its version
 * ([READER_VERSION]) on a shared build, and on a development build the hash of its sources too
 * ([BuildConfig.READER_DEV], see app/build.gradle.kts), so a test device reads its PDFs again at
 * every change of the reader, while READER_VERSION is only bumped once per change shared.
 */
internal val READER_STAMP: String =
    if (BuildConfig.READER_DEV.isEmpty()) READER_VERSION.toString() else "$READER_VERSION-dev.${BuildConfig.READER_DEV}"

/**
 * Reads [doc] page by page under the viewer's lock ([lock]), so the pages keep being drawn between
 * two (MuPDF writes each as SVG, [MuPdfSvg] reads it; a scanned page is drawn in gray and read by
 * [BitmapPage]), then recognises the score, writes it as MusicXML and keeps it as the PDF's
 * companion under [key] ([PdfCompanion]). [onProgress] follows the stages.
 */
internal suspend fun convertPdfToMusicXml(
    context: Context,
    doc: MuPdfDoc,
    title: String,
    key: String,
    lock: suspend (suspend () -> Any?) -> Any?,
    /** Called before each page: the reading in the background waits there for the user to leave the tablet. */
    pause: suspend () -> Unit = {},
    /** Where the reading works: anywhere for ▶, a thread at a low priority in the background. */
    work: () -> CoroutineDispatcher = { Dispatchers.Default },
    /**
     * Whether the music of the pages read so far is wanted before the end ([PdfCompanion.keepPart]):
     * someone waits to play it. Then [onPart] says how many pages it has, after each page but the last.
     */
    wantsPart: () -> Boolean = { false },
    onPart: (pages: Int) -> Unit = {},
    onProgress: (Conversion) -> Unit,
): Conversion = Ocr.held.hold {
    try {
        val smufl = withContext(Dispatchers.IO) { SmuflIndex.get(context) }
        val start = SystemClock.elapsedRealtime()
        val pages = mutableListOf<PageDrawing>()
        // the PDF page each of [pages] is (a page that cannot be read is left out)
        val pdfPages = mutableListOf<Int>()
        var scanned = 0
        // the text read, raw, kept beside the companion by a development build only
        val trace = if (BuildConfig.READER_DEV.isNotEmpty()) OcrTrace() else null
        for (index in 0 until doc.pageCount) {
            pause()
            onProgress(Conversion.Reading(index + 1, doc.pageCount))
            val t0 = SystemClock.elapsedRealtime()
            // MuPDF under the viewer's lock, a page at a time; the SVG read off it
            val svg = lock { withContext(work()) { doc.pageSvg(index) } } as? ByteArray ?: continue
            val t1 = SystemClock.elapsedRealtime()
            val raw = withContext(work()) { MuPdfSvg.read(svg, smufl) }
            val t2 = SystemClock.elapsedRealtime()
            val page = when {
                raw.glyphs.any { it.name != null } -> raw
                isScan(svg, raw) -> {
                    // a picture: drawn in gray and read by its pixels
                    val model = withContext(Dispatchers.IO) { ScanModel.get() } ?: continue
                    // drawn first as an A4 page at 300 dpi would be (a page larger than A4, as wide as
                    // one), then again if its staff space asks for another dpi: the staves the size
                    // the reader is made for, whatever the paper and the scan's own resolution
                    val first = scanDpi(raw.width)
                    val drawn = lock { withContext(work()) { doc.pageGray(index, first) } } as? MuPdfDoc.GrayPage ?: continue
                    val space = withContext(work()) { BitmapPage.spaceOf(GrayImage(drawn.width, drawn.height, drawn.pixels)) }
                    val dpi = scanReadDpi(raw.width, raw.height, first, space)
                    val gray = if (dpi == first) drawn
                    else lock { withContext(work()) { doc.pageGray(index, dpi) } } as? MuPdfDoc.GrayPage ?: continue
                    val t3 = SystemClock.elapsedRealtime()
                    scanned++
                    withContext(work()) {
                        // the digits of its metronome marks read as text, by Tesseract
                        BitmapPage.read(GrayImage(gray.width, gray.height, gray.pixels), dpi, model) { ink -> scanDigits(context, ink, dpi) }
                    }.also {
                        Log.i(
                            LOG_TAG,
                            "page $index: scan ${gray.width}x${gray.height} at ${dpi.toInt()} dpi (staff space ${"%.1f".format(java.util.Locale.ROOT, space)} px " +
                                "at ${first.toInt()}) drawn in ${t3 - t2} ms, read in ${SystemClock.elapsedRealtime() - t3} ms",
                        )
                    }
                }
                else -> {
                    // printed without its fonts: the symbols named by their look (the reference
                    // shapes are built the first time a page needs them)
                    val outlines = withContext(Dispatchers.IO) { Outlines.get(context) }
                    Log.i(LOG_TAG, "page $index: references ready in ${SystemClock.elapsedRealtime() - t2} ms")
                    val named = withContext(work()) { outlines.name(raw) }
                    val tNamed = SystemClock.elapsedRealtime()
                    // its text drawn as outlines too: what the music needs of it is read from the pixels
                    readOutlineText(context, doc, index, named, lock, work, trace).also {
                        // how long naming the symbols and reading the text each took (the Tab 3 took 40 s a page)
                        Log.i(LOG_TAG, "page $index: symbols named in ${tNamed - t2} ms, text read in ${SystemClock.elapsedRealtime() - tNamed} ms")
                    }
                }
            }
            Log.i(LOG_TAG, "page $index: svg ${t1 - t0} ms (${svg.size} bytes), parsed ${t2 - t1} ms, named ${SystemClock.elapsedRealtime() - t2} ms")
            pages += page
            pdfPages += index
            if (index < doc.pageCount - 1 && wantsPart()) {
                // the music of the pages read so far, played while the rest is read
                try {
                    val part = withContext(work()) { ScoreReader.read(pages) }
                    if (part.measures.isNotEmpty()) {
                        val (xml, places) = withContext(work()) { written(part, title, pages, pdfPages) }
                        withContext(Dispatchers.IO) { PdfCompanion.keepPart(context, key, pages.size, xml, places) }
                        Log.i(LOG_TAG, "pages 1-${pages.size} read: ${part.measures.size} measures kept to play")
                        onPart(pages.size)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    // the whole reading goes on: its music plays at its end
                    Log.w(LOG_TAG, "pages 1-${pages.size} not kept to play: ${e.message}")
                }
            }
        }
        val traced = SystemClock.elapsedRealtime()
        onProgress(Conversion.Recognising)
        val score = withContext(work()) { ScoreReader.read(pages) }
        val read = SystemClock.elapsedRealtime()
        val notes = score.measures.sumOf { m -> m.staves.sumOf { s -> s.events.sumOf { (it.event as? Chord)?.pitches?.size ?: 0 } } }
        if (notes == 0) {
            // no music in it: ▶ goes to the metronome from now on
            withContext(Dispatchers.IO) { PdfCompanion.markNoMusic(context, key) }
            return Conversion.Failed(context.getString(R.string.pdf_to_musicxml_no_music))
        }
        val (xml, places) = withContext(work()) { written(score, title, pages, pdfPages) }
        val written = SystemClock.elapsedRealtime()
        withContext(Dispatchers.IO) {
            PdfCompanion.keep(context, key, xml, places)
            // never in the way of the companion: a trace not kept is only said
            trace?.let { runCatching { PdfCompanion.keepOcr(context, key, it) }.onFailure { e -> Log.w(LOG_TAG, "text read not kept: ${e.message}") } }
        }
        val glyphs = pages.flatMap { it.glyphs }
        val report = ConversionReport(
            pages = pages.size,
            scanned = scanned,
            measures = score.measures.size,
            parts = score.parts.size,
            notes = notes,
            glyphs = glyphs.size,
            named = glyphs.count { it.name != null },
            traceMs = traced - start,
            readMs = read - traced,
            writeMs = written - read,
        )
        Log.i(LOG_TAG, "converted: $report")
        Conversion.Done(report)
    } catch (e: Exception) {
        Log.e(LOG_TAG, "conversion failed: ${e.message}", e)
        Conversion.Failed(e.message ?: e.javaClass.simpleName)
    } catch (e: OutOfMemoryError) {
        // a scan drawn at 300 dpi is the biggest thing read: say so rather than close the app
        Log.e(LOG_TAG, "conversion out of memory", e)
        Conversion.Failed(e.javaClass.simpleName)
    }
}

private const val LOG_TAG = "FOSScore-PdfScore"

/**
 * [score] (read from [pages], PDF pages [pdfPages]) written as MusicXML, and where each of its
 * notes is on the PDF, for the playback bar and the page turns.
 */
private fun written(score: ScoreReading, title: String, pages: List<PageDrawing>, pdfPages: List<Int>): Pair<String, String> =
    MusicXmlWriter.write(score, title) to CompanionPlaces.write(
        pages.indices.associate { pdfPages[it] to PageSize(pages[it].width, pages[it].height) },
        score.followPlaces().mapValues { (_, place) -> place.copy(page = pdfPages[place.page]) },
        READER_STAMP,
    )

private fun seconds(ms: Long): String = String.format(Locale.getDefault(), "%.1f", ms / 1000.0)

/** Where the conversion is, then what it read and how long each stage took. */
@Composable
internal fun ConversionDialog(state: Conversion, onDismiss: () -> Unit) {
    val running = state is Conversion.Reading || state is Conversion.Recognising
    AlertDialog(
        onDismissRequest = { if (!running) onDismiss() },
        title = { Text(stringResource(R.string.pdf_to_musicxml_title)) },
        text = {
            Text(
                when (state) {
                    is Conversion.Reading -> stringResource(R.string.pdf_to_musicxml_reading, state.page, state.pages)
                    Conversion.Recognising -> stringResource(R.string.pdf_to_musicxml_recognising)
                    is Conversion.Failed -> stringResource(R.string.pdf_to_musicxml_failed, state.reason)
                    is Conversion.Done -> with(state.report) {
                        stringResource(
                            R.string.pdf_to_musicxml_report,
                            pages, measures, parts, notes, named, glyphs,
                            seconds(traceMs), seconds(readMs), seconds(writeMs), seconds(traceMs + readMs + writeMs),
                        ) + (if (scanned > 0) "\n" + stringResource(R.string.pdf_to_musicxml_scanned, scanned) else "") +
                            "\n\n" + stringResource(R.string.pdf_to_musicxml_kept)
                    }
                },
            )
        },
        confirmButton = {
            if (!running) TextButton(onClick = onDismiss) { Text(stringResource(R.string.pdf_to_musicxml_close)) }
        },
    )
}

/** What a PDF's companion is attached to playback with: it is laid out once, always the same way. */
internal const val COMPANION_LOADED = "companion"

/** Points in an inch: a PDF's unit. */
private const val POINTS_PER_INCH = 72.0

/**
 * The picture of a line of lyrics with its syllables set apart ([OutlineText.spread]), so the
 * reader takes each for a word of its own: each syllable's columns of [line] (drawn from
 * [lineLeft] points, at [scale] pixels a point) copied to its place, [margin] points from the
 * left, on white.
 */
internal fun spreadPicture(line: GrayCrop, lineLeft: Double, scale: Double, spot: OutlineText.Spot, margin: Double): GrayCrop {
    val (lefts, width) = OutlineText.spread(spot)
    val out = kotlin.math.ceil((width + 2 * margin) * scale).toInt() + 1
    val pixels = ByteArray(out * line.height) { WHITE }
    val origin = kotlin.math.floor(lineLeft * scale).toInt()
    spot.parts.forEachIndexed { i, part ->
        val from = (kotlin.math.floor(part.left * scale).toInt() - origin).coerceIn(0, line.width)
        val to = (kotlin.math.ceil(part.right * scale).toInt() - origin).coerceIn(from, line.width)
        val at = ((margin + lefts[i]) * scale).toInt()
        for (row in 0 until line.height) {
            for (column in from until to) {
                val x = at + column - from
                if (x in 0 until out) pixels[row * out + x] = line.pixels[row * line.width + column]
            }
        }
    }
    return GrayCrop(out, line.height, pixels)
}

private const val WHITE: Byte = -1
