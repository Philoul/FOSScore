package com.musigatto.fosscore.pdf

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * The pieces of text of a page printed without its fonts are cut from the page drawn once in gray,
 * not drawn one by one: each drawing ran the whole page, and reading a page's text took 18 s on
 * the Tab 3 (2026-12-06).
 */
class GrayCropTest {
    // a page 4 × 3 px whose pixels are numbered, drawn from (10, 20): its origin on the page
    private val page = MuPdfDoc.GrayPage(4, 3, ByteArray(12) { it.toByte() }, x = 10, y = 20)

    @Test
    fun aPieceIsCutWhereItIsOnThePage() {
        // points at 72 dpi: one point a pixel. From (11, 21) to (13, 23): 2 × 2 pixels
        val piece = page.crop(72.0, 11.0, 21.0, 13.0, 23.0)
        assertEquals(2, piece.width)
        assertEquals(2, piece.height)
        assertArrayEquals(byteArrayOf(5, 6, 9, 10), piece.pixels)
    }

    /** Past the page's edges, white paper. */
    @Test
    fun pastThePageIsWhite() {
        val piece = page.crop(72.0, 12.0, 22.0, 15.0, 24.0)
        assertEquals(3, piece.width)
        assertArrayEquals(byteArrayOf(10, 11, -1, -1, -1, -1), piece.pixels)
    }
}
