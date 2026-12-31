// The cells of a reading (DigitCells.kt): where points and colons go, which cells get a slashed zero, the style names.
package io.github.zombu4.meter121.kit

import kotlin.test.Test
import kotlin.test.assertEquals

class DigitCellsTests {
    private fun chars(cells: List<SegmentCell>): String = cells.joinToString("") { it.ch.toString() }

    @Test
    fun offIsThreeCells() {
        assertEquals(listOf('o', 'f', 'f'), segmentLayout("off", 3).map { it.ch })
        assertEquals("  off", chars(segmentLayout("off", 5)))
    }

    @Test
    fun colonBelongsToTheCellBeforeIt() {
        val cells = segmentLayout("12:34", 4)
        assertEquals("1234", chars(cells))
        assertEquals(listOf(false, true, false, false), cells.map { it.colon })
        assertEquals(listOf(false, false, false, false), cells.map { it.point })
        val padded = segmentLayout("12:34", 5)
        assertEquals(" 1234", chars(padded))
        assertEquals(listOf(false, false, true, false, false), padded.map { it.colon })
    }

    @Test
    fun pointBelongsToTheCellBeforeIt() {
        val cells = segmentLayout("1.234", 6)
        assertEquals("  1234", chars(cells))
        assertEquals(listOf(false, false, true, false, false, false), cells.map { it.point })
        assertEquals(cells, segmentLayout("1,234", 6))
        assertEquals(listOf(SegmentCell(' ', point = true), SegmentCell('5')), segmentLayout(".5", 2))
    }

    @Test
    fun onlyTheDigitZeroIsSlashed() {
        val overload = segmentLayout("1.0 OFL", 6)
        assertEquals("10 OFL", chars(overload))
        assertEquals(listOf(false, true, false, false, false, false), slashedZero(overload))
        assertEquals(0, slashedZero(segmentLayout("OPEN", 5)).count { it })
        assertEquals(4, slashedZero(segmentLayout("-0.000", 6)).count { it })
    }

    @Test
    fun styleLabels() {
        assertEquals(listOf("LCD", "Plain", "Plain, slashed 0"), DigitStyle.entries.map { it.label })
    }
}
