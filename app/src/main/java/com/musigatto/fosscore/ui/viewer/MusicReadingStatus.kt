package com.musigatto.fosscore.ui.viewer

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.musigatto.fosscore.FOSScoreApp
import com.musigatto.fosscore.R
import com.musigatto.fosscore.library.Sheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.withContext
import kotlin.time.Duration.Companion.milliseconds

/** How many readings of the music of [key] ended since the app started: its music view opens again on each. */
@Composable
internal fun musicReadingsEnded(key: String): Int {
    val ended by remember(key) { PdfMusicReading.finished.filter { it.key == key } }.collectAsState(ReadingEnded(0, null))
    return ended.count
}

/**
 * Prototype: over a PDF (or its music view), what was read of its music: by an older reader, being
 * read again (page by page), or read by this one ([readingStatus]). The music view of an older
 * reading has its music read again at once.
 */
@Composable
internal fun BoxScope.MusicReadingStatus(sheet: Sheet, asMusic: Boolean) {
    val context = LocalContext.current
    val key = sheet.hash
    val ended = musicReadingsEnded(key)
    val progress by PdfMusicReading.progressing.collectAsState()
    val going = progress[key]
    val kept by produceState<Triple<Boolean, Boolean, Boolean>?>(null, key, ended, going == null) {
        value = withContext(Dispatchers.IO) {
            Triple(PdfCompanion.file(context, key).isFile, PdfCompanion.isCurrent(context, key), PdfCompanion.hasNoMusic(context, key))
        }
    }
    // the music of an older reader shown: the newest is read now, without waiting for the user to
    // leave the tablet, and shown once read
    LaunchedEffect(key, asMusic, kept) {
        val (file, current, _) = kept ?: return@LaunchedEffect
        if (asMusic && file && !current) {
            PdfMusicReading.readNow(context, (context.applicationContext as FOSScoreApp).applicationScope, sheet)
        }
    }
    val status = kept?.let { (file, current, noMusic) -> readingStatus(file, current, noMusic, going) }
    var shown by remember(key) { mutableStateOf(false) }
    LaunchedEffect(status) {
        shown = status != null
        if (status != null && !status.stays) {
            delay(SAID_MS.milliseconds)
            shown = false
        }
    }
    if (!shown || status == null) return
    val text = when (status) {
        ReadingStatus.Older -> stringResource(R.string.music_reading_older)
        is ReadingStatus.Reading -> stringResource(R.string.music_reading_page, status.page, status.pages)
        ReadingStatus.Recognising -> stringResource(R.string.pdf_reading_music)
        ReadingStatus.Current -> stringResource(R.string.music_reading_current, READER_VERSION)
        ReadingStatus.NotRead -> stringResource(R.string.music_reading_not_yet)
    }
    // a plain box, not a Surface: the page under it keeps its touches
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.inverseOnSurface,
        modifier = Modifier
            .align(Alignment.TopCenter)
            .padding(top = TOP_OFFSET.dp)
            .background(MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.85f), RoundedCornerShape(50))
            .padding(horizontal = 14.dp, vertical = 6.dp),
    )
}

// how long a status that does not stay is said
private const val SAID_MS = 4000L

// under the viewer's top bar
private const val TOP_OFFSET = 72
