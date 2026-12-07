package com.musigatto.fosscore.ui.viewer

import kotlin.math.min

/**
 * How a PDF lays its music out, in its staff spaces: its page's [width] and [height], and the
 * height of the [music] on its fullest page, from the top line of its first system to the bottom
 * line of its last. The MusicXML view of the PDF shows its music as large as the PDF shows it
 * (maintainer, 2026-12-07).
 */
data class PdfLook(val width: Double, val height: Double, val music: Double) {
    /**
     * The music size (Verovio's scale) of a page [pageWidth] × [viewportHeight] px that shows the
     * music as large as the PDF shown whole on that screen: its music size of 100 %.
     */
    fun scale(pageWidth: Int, viewportHeight: Int): Int {
        // the PDF shown whole: px per staff space
        val shown = min(pageWidth / width, viewportHeight / height)
        return (shown / VEROVIO_SPACE_PX * 100).toInt()
    }
}

// Verovio's staff space at a scale of 100, in px (a staff 72 px high)
private const val VEROVIO_SPACE_PX = 18.0
