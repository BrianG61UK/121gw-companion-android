// The cells of a reading as the app draws it: the style the user chose and the layout all styles share.  A cell holds
// one character; a point or a colon belongs to the cell before it and takes no cell of its own.

package io.github.zombu4.meter121.kit

/** How the reading is drawn (App settings "Reading"). */
enum class DigitStyle(val label: String) { LCD("LCD"), PLAIN("Plain"), PLAIN_SLASHED("Plain, slashed 0") }

/** One character cell: the character, whether its decimal point is lit and whether a colon follows it. */
data class SegmentCell(val ch: Char, val point: Boolean = false, val colon: Boolean = false)

/** The cells of `text`, right-aligned in `cells`: '.' and ',' set the point of the cell before, ':' its colon. */
fun segmentLayout(text: String, cells: Int): List<SegmentCell> {
    val out = ArrayList<SegmentCell>()
    for (ch in text) {
        if (ch == '.' || ch == ',' || ch == ':') {
            if (out.isEmpty()) out.add(SegmentCell(' '))
            val last = out.last()
            out[out.lastIndex] = if (ch == ':') last.copy(colon = true) else last.copy(point = true)
        } else {
            out.add(SegmentCell(ch))
        }
    }
    return List(maxOf(0, cells - out.size)) { SegmentCell(' ') } + out
}

/** Per cell, whether it gets a slashed zero: the digit '0' only, never the letter 'O' of OFL or OPEN. */
fun slashedZero(cells: List<SegmentCell>): List<Boolean> = cells.map { it.ch == '0' }
