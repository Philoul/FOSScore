package com.musigatto.fosscore.ui.viewer

import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.musigatto.fosscore.R
import com.musigatto.fosscore.score.SheetFormat
import java.io.File

/**
 * How a PDF whose music is read is shown: as itself, or as that music laid out as a MusicXML
 * score ([musicXml]), which its layout panel then sets (size, transposition written, lyrics,
 * parts). [onChoose] switches from one to the other, with the note the other opens on (its page,
 * [anchorNote]); the choice is kept per score. [compare], when the music is read, opens the
 * comparative view of the PDF and its music ([CompareScreen]).
 */
class ScoreView(val musicXml: Boolean, val compare: (() -> Unit)? = null, val onChoose: (musicXml: Boolean, anchor: String?) -> Unit)

/**
 * The first note of a page, the one its other view opens on: the lowest measure, then staff, then
 * place, as a reading names its notes ([ID]); null without such notes.
 */
internal fun anchorNote(ids: Collection<String>): String? = ids.mapNotNull { id ->
    ID.matchEntire(id)?.groupValues?.drop(1)?.map { it.toInt() }?.let { id to it }
}.minWithOrNull { (_, a), (_, b) -> a.zip(b).map { (x, y) -> x.compareTo(y) }.firstOrNull { it != 0 } ?: 0 }?.first

// the id a reading gives a note: measure, staff, event, pitch (ScoreReading.noteId)
private val ID = Regex("""fosscore-note-(\d+)-(\d+)-(\d+)-(\d+)""")

/**
 * Whether the top bar shows on opening the score: as it was left when the same score opens again
 * ([shownBefore]: its music view, a page more read, 2026-12-06: the bar hid at each page read),
 * else as asked ([asked]: a setlist's score as the one before was left).
 */
internal fun chromeOnOpen(asked: Boolean, shownBefore: Boolean?): Boolean = shownBefore ?: asked

/** The choice between the PDF and the MusicXML view of it, at the top of the layout panel. */
@Composable
internal fun ViewChoice(view: ScoreView) {
    SectionLabel(stringResource(R.string.view_section_label))
    OptionRow(stringResource(R.string.view_pdf), !view.musicXml, Role.RadioButton) { if (view.musicXml) view.onChoose(false, null) }
    OptionRow(stringResource(R.string.view_musicxml), view.musicXml, Role.RadioButton) { if (!view.musicXml) view.onChoose(true, null) }
    view.compare?.let { compare -> OptionRow(stringResource(R.string.view_compare), false, Role.Button) { compare() } }
}

/**
 * The layout panel of a PDF: the PDF is laid out as printed, so the panel offers its MusicXML
 * view, where the layout settings apply.
 */
@Composable
fun PdfLayoutOverlay(view: ScoreView, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    PanelOverlay(stringResource(R.string.menu_layout), onDismiss, modifier) {
        ViewChoice(view)
        Text(
            stringResource(R.string.view_layout_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

/**
 * The file the viewer shows for the score at [path]: the score itself, or the music read from it
 * ([companion]) when the MusicXML view is chosen ([musicView]) and that music is there. A
 * MusicXML score is always itself. While its music is read, the pages read so far ([part],
 * [PdfCompanion.partFile]) are newer than the music kept: the music view shows them, growing.
 */
internal fun viewedFile(path: String, musicView: Boolean, companion: File, part: File? = null): File = when {
    !musicView || SheetFormat.of(path).isMusicXml -> File(path)
    part?.isFile == true -> part
    companion.isFile -> companion
    else -> File(path)
}

// the pages read so far of a reading going on ([PdfCompanion.partFile]): "<name>.part-<pages>.musicxml"
private val PART = Regex("""\.part-\d+(\.[^.]+)$""")

/**
 * The music of the whole reading [file] is of: itself, or the companion the pages read so far
 * ([PdfCompanion.partFile]) will become. The page reached is remembered by it, kept from one
 * part to the next.
 */
internal fun wholeReadingOf(file: File): File = File(file.path.replace(PART, "$1"))

/** Where the notes of the music in [file] (a companion or the pages read so far) are on the PDF: the file beside it. */
internal fun placesBeside(file: File): File = File(file.parent, file.nameWithoutExtension + "." + PdfCompanion.PLACES_EXTENSION)
