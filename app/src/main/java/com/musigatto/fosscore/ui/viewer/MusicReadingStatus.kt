package com.musigatto.fosscore.ui.viewer

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.musigatto.fosscore.FOSScoreApp
import com.musigatto.fosscore.library.Sheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.withContext

/** How many readings of the music of [key] ended since the app started: its music view opens again on them. */
@Composable
internal fun musicReadingsEnded(key: String): Int {
    val ended by remember(key) { PdfMusicReading.finished.filter { it.key == key } }.collectAsState(ReadingEnded(0, null))
    return ended.count
}

/** Whether the companion of [key] is kept, by this reader, or this reader found no music. */
private data class Kept(val file: Boolean, val current: Boolean, val noMusic: Boolean)

@Composable
private fun rememberKept(key: String, going: Boolean): Kept? {
    val context = LocalContext.current
    val ended = musicReadingsEnded(key)
    val kept by produceState<Kept?>(null, key, ended, going) {
        value = withContext(Dispatchers.IO) {
            Kept(PdfCompanion.file(context, key).isFile, PdfCompanion.isCurrent(context, key), PdfCompanion.hasNoMusic(context, key))
        }
    }
    return kept
}

/** The mark of the PDF [key] ([musicMark]), followed as its music is read. */
@Composable
internal fun rememberMusicMark(key: String): MusicMark? {
    val progress by PdfMusicReading.progressing.collectAsState()
    val going = progress[key]
    val kept = rememberKept(key, going != null) ?: return null
    return musicMark(kept.file, kept.current, kept.noMusic, going)
}

/**
 * Prototype: a small note, whether a PDF's music is read: green read, red not read (or read by
 * an older reader), with a ring filling up while it is read.
 */
@Composable
internal fun MusicMarkIcon(mark: MusicMark, modifier: Modifier = Modifier, size: Dp = 22.dp) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        if (mark is MusicMark.Reading) {
            CircularProgressIndicator(
                progress = { mark.done },
                strokeWidth = 2.dp,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Text(
            "♪",
            style = MaterialTheme.typography.titleMedium,
            color = when (mark) {
                MusicMark.Read -> READ
                MusicMark.NotRead -> NOT_READ
                is MusicMark.Reading -> MaterialTheme.colorScheme.primary
            },
        )
    }
}

/** Where the note of a PDF's music being read shows on the score. */
internal enum class MarkPlace { BAND, CORNER, NONE }

/**
 * In the playback band while the bars show ([barsShown]); in the bottom corner, where nothing is,
 * while they hide; nowhere while annotating ([editing]: the annotation bar may be anywhere) or
 * aiming a stamp with the loupe ([loupe]).
 */
internal fun readingMarkPlace(barsShown: Boolean, editing: Boolean, loupe: Boolean): MarkPlace = when {
    editing || loupe -> MarkPlace.NONE
    barsShown -> MarkPlace.BAND
    else -> MarkPlace.CORNER
}

/** Whether the music view of a PDF has its music read now: not read by this reader, music found in it or not tried. */
internal fun musicToRead(current: Boolean, noMusic: Boolean): Boolean = !current && !noMusic

private val READ = Color(0xFF43A047)
private val NOT_READ = Color(0xFFE53935)

/**
 * Prototype: the music view of a PDF ([musicView] chosen) not read yet, or read by an older
 * reader, has its music read at once (its note shows in the playback band while it is read), its
 * pages shown as they are read ([viewedFile]).
 */
@Composable
internal fun MusicReadingRefresh(sheet: Sheet, musicView: Boolean) {
    val context = LocalContext.current
    val key = sheet.hash
    val progress by PdfMusicReading.progressing.collectAsState()
    val going = progress[key]
    val kept = rememberKept(key, going != null)
    // no music, or an older reader's: the newest is read now, without waiting for the user to
    // leave the tablet, and shown as it is read once the music heard stops
    LaunchedEffect(key, musicView, kept) {
        val k = kept ?: return@LaunchedEffect
        if (musicView && musicToRead(k.current, k.noMusic)) {
            PdfMusicReading.readNow(context, (context.applicationContext as FOSScoreApp).applicationScope, sheet)
        }
    }
}
