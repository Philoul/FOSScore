package com.musigatto.fosscore.ui.viewer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.net.Uri
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.musigatto.fosscore.FOSScoreApp
import com.musigatto.fosscore.R
import com.musigatto.fosscore.musicxml.LayoutSpec
import com.musigatto.fosscore.musicxml.Onset
import com.musigatto.fosscore.pdf.MAX_RENDER_PIXELS
import com.musigatto.fosscore.pdf.MuPdfDoc
import com.musigatto.fosscore.pdf.MuPdfLock
import com.musigatto.fosscore.score.MusicXmlPages
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Prototype: the comparative view of a PDF and its music read (maintainer, 2026-12-06). Each line
 * of the PDF, then the same line of its music laid out by Verovio just under it, stretched measure
 * by measure so that every barline stands under the PDF's: the reading's errors are seen measure
 * by measure, on every score. What matters is the horizontal scale, not the size.
 */
@Composable
internal fun CompareScreen(pdf: File, key: String, title: String, playback: PlaybackViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    BackHandler(onBack = onClose)
    // the tempo the music is written at, once the comparison is open: the band's tempo from it
    var writtenBpm by remember { mutableStateOf<Double?>(null) }
    Surface(Modifier.fillMaxSize(), color = Color.White) {
        // clear of the status bar (the app draws edge to edge); the band clears the navigation bar
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.compare_title, title),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onClose) { Text(stringResource(R.string.compare_close)) }
            }
            BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
                val width = constraints.maxWidth
                val height = constraints.maxHeight
                // null while it opens; a comparison without lines when the music was not read (with
                // where its measures are: an older reader's, read again soon)
                // read by an older reader (without where its measures are): read again now, and
                // shown once read
                val readings = musicReadingsEnded(key)
                LaunchedEffect(key) {
                    if (!withContext(Dispatchers.IO) { PdfCompanion.isCurrent(context, key) }) {
                        PdfMusicReading.readNow(context, (context.applicationContext as FOSScoreApp).applicationScope, key, Uri.fromFile(pdf), title)
                    }
                }
                val opened by produceState<Comparison?>(null, pdf, key, width, readings) {
                    value = withContext(Dispatchers.IO) {
                        runCatching { Comparison.open(context, pdf, key, width, height) }
                            .onFailure { Log.e("FOSScore-Compare", "comparison not opened: ${it.message}", it) }
                            .getOrNull() ?: Comparison.NONE
                    }
                }
                val comparison = opened
                DisposableEffect(comparison) { onDispose { comparison?.close() } }
                LaunchedEffect(comparison) { writtenBpm = comparison?.writtenBpm }
                val scope = rememberCoroutineScope()
                // a long press on a measure: the music from there, as on the score (maintainer, 2026-12-13)
                fun playFrom(line: Int, x: Float) {
                    val shown = comparison ?: return
                    scope.launch {
                        val onsets = (playback.currentPlayback ?: playback.music())?.onsets ?: return@launch
                        shown.startAt(line, x, onsets)?.let { playback.playFromMeasure(it) }
                    }
                }
                when {
                    comparison == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    comparison.lines.isEmpty() -> Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                        Text(stringResource(R.string.compare_not_read))
                    }
                    else -> {
                        val list = rememberLazyListState()
                        val playing by playback.cursor.collectAsState()
                        val bar = remember(playing, comparison) { comparison.barAt(playing) }
                        // the line played kept in sight
                        LaunchedEffect(bar?.first) {
                            val line = bar?.first ?: return@LaunchedEffect
                            if (list.layoutInfo.visibleItemsInfo.none { it.index == line && it.offset >= 0 && it.offset + it.size <= list.layoutInfo.viewportEndOffset }) {
                                list.animateScrollToItem(line)
                            }
                        }
                        LazyColumn(Modifier.fillMaxSize(), state = list) {
                            items(comparison.lines.size) { i -> CompareLine(comparison, i, bar?.takeIf { it.first == i }?.second) { x -> playFrom(i, x) } }
                        }
                    }
                }
            }
            CompareBand(pdf, playback, writtenBpm)
        }
    }
}

/**
 * The score's own playback band, as over the score (maintainer, 2026-12-13): a comparison is
 * often heard, so it is played again, from the start or the loop's, looped between A and B, at
 * another tempo. Its options stay on the score's.
 */
@Composable
private fun CompareBand(pdf: File, playback: PlaybackViewModel, written: Double?) {
    val context = LocalContext.current
    val key = Uri.fromFile(pdf).toString()
    val metronomeVm: MetronomeViewModel = viewModel(key = "metronome:$key", factory = MetronomeViewModel.factory(context, key))
    val metronome by metronomeVm.settings.collectAsState()
    val state by playback.state.collectAsState()
    val loop by playback.loop.collectAsState()
    val tempo by playback.tempo.collectAsState()
    val clicking by playback.clicking.collectAsState()
    val tick by playback.tick.collectAsState()
    val bar by playback.bar.collectAsState()
    val writtenBpm = written ?: DEFAULT_BPM
    // the tempo written where the music is, in its own beat ("♩. = 42"), as the viewer's band shows it
    val writtenTempo by playback.writtenTempo.collectAsState()
    val beatBpm = writtenTempo?.perMinute ?: writtenBpm
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).navigationBarsPadding()) {
        PlaybackBand(
            barText = bar?.let { stringResource(R.string.playback_bar, it + 1) },
            state = state,
            loop = loop,
            bpm = bpmOf(tempo, beatBpm),
            beat = writtenTempo?.symbol,
            minBpm = bpmOf(MIN_TEMPO_FACTOR, beatBpm),
            maxBpm = bpmOf(MAX_TEMPO_FACTOR, beatBpm),
            clicking = clicking,
            tick = tick,
            pulses = metronome.meter.pulses,
            onPlayPause = { playback.playPause(emptySet()) },
            onRestart = playback::restart,
            onLoop = playback::toggleLoop,
            onA = playback::tapA,
            onB = playback::tapB,
            onTempo = { playback.setTempo(factorOf(it, beatBpm)) },
            onOptions = null,
            onMetronome = playback::toggleClicks,
            onTap = { metronomeVm.tap()?.let { bpm -> playback.setTempo(factorOf(bpm, beatBpm)) } },
        )
    }
}

/**
 * Line [index] of the PDF, then the same line of its music just under it. A long press on it
 * gives [onLongPress] its x, in the PDF strip's pixels.
 */
@Composable
private fun CompareLine(comparison: Comparison, index: Int, barX: Float?, onLongPress: (Float) -> Unit) {
    val strips by produceState<Pair<Bitmap, Bitmap?>?>(null, comparison, index) {
        value = comparison.strips(index)
    }
    val density = LocalDensity.current
    val (pdf, music) = strips ?: run {
        // a line not drawn yet: about as high as it will be
        Spacer(Modifier.fillMaxWidth().height(with(density) { comparison.estimatedHeight(index).toDp() }))
        return
    }
    Column(
        Modifier.fillMaxWidth()
            .pointerInput(pdf) { detectTapGestures(onLongPress = { p -> onLongPress(p.x * pdf.width / size.width) }) }
            .drawWithContent {
            drawContent()
            // the playback bar across both strips, where the PDF draws the notes heard
            barX?.let { x ->
                val at = x * size.width / pdf.width
                drawLine(BAR, Offset(at, 0f), Offset(at, size.height), strokeWidth = 3.dp.toPx())
            }
        },
    ) {
        Image(pdf.asImageBitmap(), null, Modifier.fillMaxWidth(), contentScale = ContentScale.FillWidth)
        if (music != null) {
            Image(music.asImageBitmap(), null, Modifier.fillMaxWidth().background(MUSIC_BACKGROUND), contentScale = ContentScale.FillWidth)
        }
        Spacer(Modifier.fillMaxWidth().height(2.dp).background(Color.LightGray))
    }
}

private val BAR = Color(0xCCE53935)

// the music read drawn on a faint tint: told from the PDF at a glance
private val MUSIC_BACKGROUND = Color(0xFFF3F7FF)

/**
 * What the comparative view of a PDF draws from: the PDF ([doc]), where its measures are
 * ([lines]), and its music laid out on its lines, one a page ([music]), [width] px wide.
 */
internal class Comparison private constructor(
    private val doc: MuPdfDoc?,
    private val music: MusicXmlPages?,
    val lines: List<PdfLine>,
    private val width: Int,
    // the PDF's units (points) to the screen's pixels, by page
    private val pdfScale: (Int) -> Float,
    // the PDF's staff space, in its units
    private val space: Double,
    // where the reading placed each note: its PDF page and x (the page's units)
    private val notes: Map<String, Pair<Int, Double>> = emptyMap(),
    // where the notes are on the PDF's pages: to play from a measure
    private val places: CompanionPlaces? = null,
    /** The tempo the music is written at, when it says. */
    val writtenBpm: Double? = null,
) {
    /**
     * Where the music starts for a long press on line [index] at [x] (the PDF strip's pixels): the
     * first time the measure there is played ([onsets]), as on the score ([measureStartAt]).
     */
    fun startAt(index: Int, x: Float, onsets: List<Onset>): Double? {
        val line = lines.getOrNull(index) ?: return null
        val geometry = places?.geometry(line.page) ?: return null
        return measureStartAt(geometry, x / pdfScale(line.page), ((line.top + line.bottom) / 2).toFloat(), onsets)
    }

    /** Where the playback bar stands while the notes [playing] sound: the line, and its x in the PDF strip's pixels. */
    fun barAt(playing: List<String>): Pair<Int, Float>? =
        barAt(lines, playing) { notes[it] }?.let { (line, x) -> line to (x * pdfScale(lines[line].page)).toFloat() }

    // one at a time: the PDF's page drawn last, kept for its next line
    private val lock = Mutex()
    private var page: Pair<Int, Bitmap>? = null

    /** About how high line [index] is drawn, before it is. */
    fun estimatedHeight(index: Int): Float {
        val line = lines[index]
        return ((line.bottom - line.top + 2 * LINE_AIR * space) * pdfScale(line.page) * 2).toFloat()
    }

    /** Line [index]: the PDF's strip, and the music's stretched under it (null when it cannot be drawn). */
    suspend fun strips(index: Int): Pair<Bitmap, Bitmap?>? = lock.withLock {
        withContext(Dispatchers.IO) {
            val line = lines[index]
            val scale = pdfScale(line.page)
            val pdf = doc ?: return@withContext null
            val pageBitmap = page?.takeIf { it.first == line.page }?.second
                ?: (MuPdfLock.mutex.withLock { pdf.render(line.page, width, width * PAGE_TALL) } ?: return@withContext null)
                    .also { page = line.page to it }
            // from halfway to the line over it to halfway to the line under it, on its page
            val before = lines.getOrNull(index - 1)?.takeIf { it.page == line.page }
            val after = lines.getOrNull(index + 1)?.takeIf { it.page == line.page }
            val top = (before?.let { (it.bottom + line.top) / 2 } ?: (line.top - LINE_AIR * space)) * scale
            val bottom = (after?.let { (line.bottom + it.top) / 2 } ?: (line.bottom + LINE_AIR * space)) * scale
            val y0 = top.toInt().coerceIn(0, pageBitmap.height - 1)
            val y1 = bottom.toInt().coerceIn(y0 + 1, pageBitmap.height)
            val strip = Bitmap.createBitmap(pageBitmap, 0, y0, pageBitmap.width, y1 - y0)
            strip to runCatching { musicStrip(index, line, scale, pageBitmap.width) }
                .onFailure { Log.w(LOG_TAG, "line $index of the music not drawn: ${it.message}") }.getOrNull()
        }
    }

    // the music's line [index] (a page of its own), each measure stretched over the PDF's
    private suspend fun musicStrip(index: Int, line: PdfLine, scale: Float, pdfWidth: Int): Bitmap? {
        val music = music ?: return null
        if (index >= music.pageCount) return null
        // drawn twice as fine as shown: its measures stretched or shrunk, its lines stay thin and sharp
        // (a line is wider than high: the hole as high as wide, the picture not shrunk to a tall one)
        val picture = music.render(index, width * SHARPER, width * SHARPER) ?: return null
        // the measures of the page: known once it is drawn (read from its SVG)
        var geometry = music.geometry(index)
        var waited = 0
        while (geometry == null && waited < GEOMETRY_WAIT_MS) {
            delay(GEOMETRY_POLL_MS)
            waited += GEOMETRY_POLL_MS.toInt()
            geometry = music.geometry(index)
        }
        val measures = geometry?.measures ?: return null
        // the picture shown as wide as the page drawn: finer, its pixels smaller
        val cut = slices(line, scale, measures, picture.width / geometry.width, picture.width.toFloat(), pdfWidth.toFloat() / picture.width)
        if (cut.isEmpty()) return null
        // as high as the picture shown as wide as the screen: its own shape kept (halved blindly,
        // a picture drawn less fine came out half as high)
        val out = Bitmap.createBitmap(pdfWidth, musicStripHeight(picture.width, picture.height, pdfWidth), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        for (s in cut) {
            if (s.fromRight <= s.fromLeft || s.toRight <= s.toLeft) continue
            canvas.drawBitmap(
                picture,
                // whole pixels: a barline cut between two slices drawn across half pixels came out gray
                Rect(kotlin.math.round(s.fromLeft).toInt(), 0, kotlin.math.round(s.fromRight).toInt(), picture.height),
                RectF(kotlin.math.round(s.toLeft), 0f, kotlin.math.round(s.toRight), out.height.toFloat()),
                paint,
            )
        }
        return out
    }

    fun close() {
        val doc = doc ?: return
        runCatching { music?.close() }
        // off the main thread: the PDF's lock may be held by a reading going on
        kotlinx.coroutines.CoroutineScope(Dispatchers.IO).launch { runCatching { MuPdfLock.mutex.withLock { doc.close() } } }
    }

    companion object {
        /** No comparison: the music was not read, or not with where its measures are. */
        val NONE = Comparison(null, null, emptyList(), 0, { 1f }, 1.0)

        /**
         * The comparative view of the PDF [pdf], whose music is kept under [key], [width] × [height]
         * px; its lines empty when the music was not read with where its measures are (an older
         * reader: read again soon).
         */
        suspend fun open(context: Context, pdf: File, key: String, width: Int, height: Int): Comparison? {
            val places = PdfCompanion.places(context, key) ?: return null
            val look = places.look() ?: return null
            val measures = places.measures().takeIf { it.isNotEmpty() } ?: return null
            val companion = PdfCompanion.file(context, key).takeIf { it.isFile } ?: return null
            val doc = MuPdfLock.mutex.withLock { MuPdfDoc.open(context, Uri.fromFile(pdf)) }
            val sizes = HashMap<Int, Float>()
            // the page as MuPdfDoc draws it: smaller than the screen when its pixels would be too many
            val pdfScale = { page: Int ->
                sizes.getOrPut(page) {
                    doc.pageSize(page)?.takeIf { it.width > 0f }
                        ?.let { box -> pdfDrawnWidth(width, box.width, box.height, MAX_RENDER_PIXELS) / box.width } ?: 1f
                }
            }
            // every page's size known before the lines are drawn
            MuPdfLock.mutex.withLock { (0 until doc.pageCount).forEach { doc.ensurePageSize(it) } }
            val music = MusicXmlPages.open(context, companion)
            // the music's staff space the PDF's, on the screen: its lines as long as the PDF's
            val spacePx = width / look.width
            val scale = (spacePx / VEROVIO_SPACE_PX * 100).toInt().coerceIn(LayoutSpec.MIN_SCALE, LayoutSpec.MAX_SCALE)
            music.layout(LayoutSpec(width, height, scale, fileBreaks = true, fromPdf = true, lineByLine = true))
            val space = (doc.pageSize(0)?.width?.toDouble() ?: 595.0) / look.width
            val notes = HashMap<String, Pair<Int, Double>>()
            for (page in 0 until doc.pageCount) {
                val geometry = places.geometry(page) ?: continue
                for (id in geometry.noteIds) geometry.head(id)?.let { notes[id] = page to it.x.toDouble() }
            }
            return Comparison(doc, music, pdfLines(measures), width, pdfScale, space, notes, places, music.info.tempo)
        }

        // Verovio's staff space at a scale of 100, in px
        private const val VEROVIO_SPACE_PX = 18.0

        // around a line, the room kept for what is over and under it (chords, lyrics), in staff spaces
        private const val LINE_AIR = 6.0

        // a page drawn as wide as the screen: the hole it is drawn in is that many widths high
        private const val PAGE_TALL = 4

        // the music's line drawn this many times finer than shown
        private const val SHARPER = 2

        // the measures of a line drawn before are read from its SVG behind: the Tab 3 took more
        // than 3 s with the other lines, and the lines after the first showed without their music
        private const val GEOMETRY_WAIT_MS = 20_000
        private const val GEOMETRY_POLL_MS = 50L

        private const val LOG_TAG = "FOSScore-Compare"
    }
}
