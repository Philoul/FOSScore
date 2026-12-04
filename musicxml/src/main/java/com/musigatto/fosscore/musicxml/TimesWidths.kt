package com.musigatto.fosscore.musicxml

/**
 * How wide a text is in Times Roman (Adobe's metrics, which MuPDF's Nimbus Roman shares), in
 * thousandths of the font size: where a piece of Verovio's text ("Times, serif") ends on a page
 * MuPDF draws.
 */
internal object TimesWidths {
    fun of(text: String): Double =
        ENTITY.replace(text) { "x" }.sumOf { (if (it.code in 32..126) WIDTHS[it.code - 32] else DEFAULT).toDouble() }

    private val ENTITY = Regex("&[#\\w]+;")

    // width of a letter outside printable ASCII: about a lowercase letter's
    private const val DEFAULT = 500

    // printable ASCII, space (32) to tilde (126), from Times-Roman.afm
    private val WIDTHS = intArrayOf(
        250, 333, 408, 500, 500, 833, 778, 333, 333, 333, 500, 564, 250, 333, 250, 278,
        500, 500, 500, 500, 500, 500, 500, 500, 500, 500, 278, 278, 564, 564, 564, 444,
        921, 722, 667, 667, 722, 611, 556, 722, 722, 333, 389, 722, 611, 889, 722, 722,
        556, 722, 667, 556, 611, 722, 722, 944, 722, 722, 611, 333, 278, 333, 469, 500,
        333, 444, 500, 444, 500, 444, 333, 500, 500, 278, 278, 500, 278, 778, 500, 500,
        500, 500, 333, 389, 278, 500, 500, 722, 500, 500, 444, 480, 200, 480, 541,
    )
}
