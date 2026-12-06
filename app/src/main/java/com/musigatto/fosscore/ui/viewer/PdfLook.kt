package com.musigatto.fosscore.ui.viewer

import kotlin.math.min

/**
 * How a PDF lays its music out, in its staff spaces: its page's [width] and [height], and the
 * height of the [music] on its fullest page, from the top line of its first system to the bottom
 * line of its last. The MusicXML view of the PDF copies it (maintainer, 2026-11-20): the same
 * lines and pages, the music as large as fills them from the size it is on the PDF.
 */
data class PdfLook(val width: Double, val height: Double, val music: Double) {
    /**
     * The music size (Verovio's scale) of a page [pageWidth] × [viewportHeight] px that shows the
     * music as large as the PDF shown whole on that screen: where its music is laid out from
     * (its pages fitting the screen are measured as Verovio lays them out, [LayoutSpec.fitted]).
     */
    fun scale(pageWidth: Int, viewportHeight: Int): Int {
        // the PDF shown whole: px per staff space
        val shown = min(pageWidth / width, viewportHeight / height)
        return (shown / VEROVIO_SPACE_PX * 100).toInt()
    }
}

// Verovio's staff space at a scale of 100, in px (a staff 72 px high)
private const val VEROVIO_SPACE_PX = 18.0
