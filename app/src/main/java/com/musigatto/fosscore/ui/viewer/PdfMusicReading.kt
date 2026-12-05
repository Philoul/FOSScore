package com.musigatto.fosscore.ui.viewer

import android.content.Context
import android.net.Uri
import android.os.Process
import android.util.Log
import com.musigatto.fosscore.library.Sheet
import com.musigatto.fosscore.pdf.MuPdfDoc
import com.musigatto.fosscore.pdf.MuPdfLock
import com.musigatto.fosscore.score.ScorePrecompute
import com.musigatto.fosscore.score.SheetFormat
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import kotlin.time.Duration.Companion.milliseconds

/** The [count]th reading that ended, of the PDF [key] (null before any). */
internal data class ReadingEnded(val count: Int, val key: String?)

/**
 * Whether a viewer of the PDF [key] opens its companion (again): none is [opened] yet, it read the
 * music again itself ([readings] counts its readings, the one opened came after [openedAfter]), or
 * the reading that just [ended] was this PDF's (read again in the background by a newer reader).
 */
internal fun companionToOpen(opened: Boolean, openedAfter: Int, readings: Int, ended: ReadingEnded, key: String): Boolean =
    !opened || openedAfter != readings || ended.key == key

/**
 * Whether a new reading of the music playing takes the place of the one [attached] in the music
 * going on ([state]: heard, paused, or about to be), without a gap ([sameMusic]: the same piece,
 * loaded the same way: a PDF read again). Stopped, it is simply attached.
 */
internal fun readingSwapsInPlace(sameMusic: Boolean, attached: Boolean, state: PlayState): Boolean =
    sameMusic && attached && state != PlayState.STOPPED

/**
 * Whether a PDF opened is read again at once: its companion was [kept][companionKept] by an older
 * reader (not [current]). The reading in the background takes the library in turn and waits for
 * the tablet to be left alone; the PDF on screen comes first.
 */
internal fun readAgainOnOpen(companionKept: Boolean, current: Boolean): Boolean = companionKept && !current

/**
 * One piece of work per key at a time: who asks for a key already being worked on gets that work
 * instead of a second one. A work can be hurried ([hurry]): it then stops yielding to the user.
 */
internal class OneAtATime<K : Any, V> {
    private val running = HashMap<K, Deferred<V>>()
    private val hurried: MutableSet<K> = ConcurrentHashMap.newKeySet()

    /** The work on [key] going on, or [work] started in [scope] for it; [hurried] from its start. */
    fun join(scope: CoroutineScope, key: K, hurried: Boolean = false, work: suspend () -> V): Deferred<V> = synchronized(running) {
        if (hurried) this@OneAtATime.hurried += key
        running[key]?.takeIf { it.isActive } ?: scope.async { work() }.also { started ->
            running[key] = started
            started.invokeOnCompletion {
                synchronized(running) { if (running[key] === started) running.remove(key) }
                this@OneAtATime.hurried.remove(key)
            }
        }
    }

    fun isRunning(key: K): Boolean = synchronized(running) { running[key]?.isActive == true }

    /** Someone waits for the work on [key]: it no longer pauses for the user. */
    fun hurry(key: K) {
        if (isRunning(key)) hurried += key
    }

    fun isHurried(key: K): Boolean = key in hurried
}

/**
 * Prototype: the music of the library's PDFs read into their companions ([PdfCompanion]) ahead,
 * in the background, at a low priority, whenever the user leaves the tablet alone (as
 * [ScorePrecompute] lays the MusicXML scores out), the most recently opened first ([readingOrder]). ▶ on a PDF whose music is
 * being read waits for that reading and hurries it; on one not read yet it reads it at once.
 */
internal object PdfMusicReading {
    /** The readings going on, by companion key (the PDF's hash). */
    val readings = OneAtATime<String, Conversion>()

    private val wake = MutableStateFlow(0)
    private val read = MutableStateFlow(ReadingEnded(0, null))
    private val progress = MutableStateFlow<Map<String, Conversion>>(emptyMap())

    /** Where each reading going on is, by companion key: the score shown says it ([ReadingStatus]). */
    val progressing: StateFlow<Map<String, Conversion>> = progress

    /** The reading of [key] is at [state]. */
    fun progressed(key: String, state: Conversion) = progress.update { it + (key to state) }

    private val parts = MutableStateFlow<Map<String, Int>>(emptyMap())

    /**
     * The pages of each reading going on whose music is kept to be played already
     * ([PdfCompanion.partFile]), by companion key: ▶ plays it while the rest is read.
     */
    val partsRead: StateFlow<Map<String, Int>> = parts

    /** The last reading that ended: a viewer of that PDF, or of one with no companion yet, opens it. */
    val finished: StateFlow<ReadingEnded> = read

    // after the start of the app, leave it the tablet a moment, as ScorePrecompute does: at 20 s,
    // the first reading seemed long to come. It waits for the user to leave the tablet anyway
    private const val START_DELAY_MS = 5_000L

    // a thread of its own at the background priority: the reading never takes the tablet from the user
    private val low: CoroutineDispatcher by lazy {
        Executors.newSingleThreadExecutor { work ->
            Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                work.run()
            }, "pdf-music").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }

    /** A PDF was added: there may be music to read. */
    fun changed() = wake.update { it + 1 }

    /** The reading of [key] ended: the viewers may open the companion it kept. */
    fun ended(key: String) {
        progress.update { it - key }
        parts.update { it - key }
        read.update { ReadingEnded(it.count + 1, key) }
    }

    /**
     * The music of the PDF at [uri] (kept under [key]) read now, hurried (it does not wait for the
     * user to leave the tablet): ▶ waits for it, or its music is shown, read by an older reader.
     * It runs in [scope], the app's: a viewer that goes (the other view of the PDF chosen) does not
     * end it, nor make it start again from its first page.
     */
    fun readNow(context: Context, scope: CoroutineScope, key: String, uri: Uri, title: String): Deferred<Conversion> {
        val app = context.applicationContext
        return readings.join(scope, key, hurried = true) { readInBackground(app, key, uri, title) }
    }

    /** [readNow] for a sheet of the library. */
    fun readNow(context: Context, scope: CoroutineScope, sheet: Sheet): Deferred<Conversion> =
        readNow(context, scope, sheet.hash, Uri.fromFile(File(sheet.path)), sheet.title)

    /** Where the work of the reading of [key] runs: the background thread, or anywhere once hurried. */
    fun workOn(key: String): CoroutineDispatcher = if (readings.isHurried(key)) Dispatchers.Default else low

    /** Starts the reading of the library's PDFs ([sheets]) in [scope], for as long as it lives. */
    fun start(context: Context, scope: CoroutineScope, sheets: Flow<List<Sheet>>) {
        val app = context.applicationContext
        scope.launch(Dispatchers.IO) {
            delay(START_DELAY_MS.milliseconds)
            // PDFs whose reading failed are not tried again until the app starts again
            val failed = mutableSetOf<String>()
            while (true) {
                val seen = wake.value
                val next = sheets.first()
                    .filter { SheetFormat.of(it.path) == SheetFormat.PDF && it.hash !in failed }
                    .let { list -> readingOrder(list) { Settings.openedAt(app, Uri.fromFile(File(it.path)).toString()) } }
                    // not read yet, or read by an older reader
                    .firstOrNull { !PdfCompanion.isCurrent(app, it.hash) && !PdfCompanion.hasNoMusic(app, it.hash) }
                if (next == null) {
                    wake.first { it != seen }
                    continue
                }
                ScorePrecompute.awaitIdle()
                val done = readings.join(scope, next.hash) { readInBackground(app, next.hash, Uri.fromFile(File(next.path)), next.title) }.await()
                if (done is Conversion.Failed && !PdfCompanion.hasNoMusic(app, next.hash)) failed += next.hash
            }
        }
    }

    private suspend fun readInBackground(context: Context, key: String, uri: Uri, title: String): Conversion {
        Log.i(LOG_TAG, "reading the music of ${PdfCompanion.name(key)} (hurried: ${readings.isHurried(key)})")
        val doc = MuPdfLock.mutex.withLockOn(Dispatchers.IO) { MuPdfDoc.open(context, uri) }
        return try {
            val done = convertPdfToMusicXml(
                context, doc, title, key,
                lock = { block -> MuPdfLock.mutex.withLockOn(Dispatchers.IO) { block() } },
                pause = { if (!readings.isHurried(key)) ScorePrecompute.awaitIdle() },
                work = { workOn(key) },
                // someone waits for it (▶, its music view): the pages read so far play meanwhile
                wantsPart = { readings.isHurried(key) },
                onPart = { pages -> parts.update { it + (key to pages) } },
                onProgress = { progressed(key, it) },
            )
            // what its first ▶ needs, made now (still in the background): it then plays at once
            if (done is Conversion.Done) {
                if (!readings.isHurried(key)) ScorePrecompute.awaitIdle()
                PdfCompanion.prepare(context, key)
            }
            done
        } finally {
            withContext(NonCancellable) { MuPdfLock.mutex.withLockOn(Dispatchers.IO) { doc.close() } }
            ended(key)
        }
    }

    private const val LOG_TAG = "FOSScore-PdfScore"
}

private suspend fun <T> kotlinx.coroutines.sync.Mutex.withLockOn(dispatcher: CoroutineDispatcher, block: suspend () -> T): T {
    lock()
    try {
        return withContext(dispatcher) { block() }
    } finally {
        unlock()
    }
}

/**
 * The PDFs of [sheets] in the order their music is read: the most recently opened first
 * ([openedAt], 0 for never), then the ones never opened, newest import first.
 */
internal fun readingOrder(sheets: List<Sheet>, openedAt: (Sheet) -> Long): List<Sheet> =
    sheets.sortedWith(compareByDescending<Sheet> { openedAt(it) }.thenByDescending { it.id })

/** What ▶ does on the score shown. */
internal enum class PlayAction { PLAY, NOTHING, WAIT_FOR_COMPANION, READ, METRONOME }

/**
 * What ▶ does: plays the [music] (a MusicXML score or a PDF's open companion); on a PDF whose
 * companion is kept but not open yet, waits for it to open and plays; on a PDF not read, reads
 * its music then plays; on a PDF without music ([noMusic]), counts with the metronome.
 */
internal fun playAction(music: Boolean, isMusicXml: Boolean, isPdf: Boolean, companionKept: Boolean, noMusic: Boolean): PlayAction = when {
    music -> PlayAction.PLAY
    isMusicXml -> PlayAction.NOTHING
    isPdf && companionKept -> PlayAction.WAIT_FOR_COMPANION
    isPdf && !noMusic -> PlayAction.READ
    else -> PlayAction.METRONOME
}

/**
 * Whether a PDF's music is read, as the library and the score show it (a small note): read by
 * this reader, not read (or read by an older one, read again soon), or being read ([done]: the
 * part read). Which reader read it is left to the developers' log.
 */
internal sealed interface MusicMark {
    data object Read : MusicMark

    data object NotRead : MusicMark

    data class Reading(val done: Float) : MusicMark
}

/**
 * The mark of a PDF: a reading going on ([progress]) first, then whether its companion is [kept]
 * and by this reader ([current]); none for a PDF this reader found no music in ([noMusic]).
 */
internal fun musicMark(kept: Boolean, current: Boolean, noMusic: Boolean, progress: Conversion?): MusicMark? = when {
    progress is Conversion.Reading -> MusicMark.Reading((progress.page - 1).coerceAtLeast(0).toFloat() / progress.pages.coerceAtLeast(1))
    progress == Conversion.Recognising -> MusicMark.Reading(1f)
    kept && current -> MusicMark.Read
    noMusic -> null
    else -> MusicMark.NotRead
}

/**
 * Whether the music view of a PDF opens again on its [new reading][newReading]: only once the
 * music heard stops ([state]), never in the middle of it.
 */
internal fun musicViewReopens(newReading: Boolean, state: PlayState): Boolean = newReading && state == PlayState.STOPPED
