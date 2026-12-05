package com.musigatto.fosscore.ui.viewer

import com.musigatto.fosscore.library.Sheet
import org.junit.Assert.assertEquals
import org.junit.Test

class PdfReadingOrderTest {
    private fun sheet(id: Long) = Sheet(id = id, fileName = "$id.pdf", path = "/scores/$id.pdf", hash = "h$id", title = "$id", composer = "", genre = "", musicalKey = "", tags = "")

    /**
     * The PDFs are read the most recently opened first, then the ones never opened, newest import
     * first: they were read newest import first only, and the score just played waited behind
     * the whole library (2026-12-04).
     */
    @Test
    fun theMostRecentlyOpenedPdfsAreReadFirst() {
        val sheets = (1L..5L).map { sheet(it) }
        val opened = mapOf(2L to 100L, 4L to 300L, 1L to 200L)
        assertEquals(listOf(4L, 1L, 2L, 5L, 3L), readingOrder(sheets) { opened[it.id] ?: 0L }.map { it.id })
    }
}
