// The reading drawn cell by cell (ports Views/SevenSegment.swift), the layout in DigitCells.kt of the kit.  Style LCD:
// the meter's seven-segment glass, unlit segments drawn faintly.  Styles PLAIN and PLAIN_SLASHED: each cell's character
// in the system sans font at the LCD's digit height, nothing unlit; PLAIN_SLASHED draws the digit zero itself.

package io.github.zombu4.meter121.views

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.zombu4.meter121.kit.DigitStyle
import io.github.zombu4.meter121.kit.segmentLayout
import io.github.zombu4.meter121.kit.slashedZero

//   aaa
//  f   b
//   ggg
//  e   c
//   ddd
// bit i of a mask lights segment a, b, c, d, e, f, g for i = 0..6
private val masks: Map<Char, Int> = mapOf(
    '0' to 0b0111111, '1' to 0b0000110, '2' to 0b1011011, '3' to 0b1001111, '4' to 0b1100110,
    '5' to 0b1101101, '6' to 0b1111101, '7' to 0b0000111, '8' to 0b1111111, '9' to 0b1101111,
    '-' to 0b1000000, ' ' to 0, 'O' to 0b0111111, 'F' to 0b1110001, 'f' to 0b1110001, 'L' to 0b0111000, 'E' to 0b1111001,
    'A' to 0b1110111, 'P' to 0b1110011, 'U' to 0b0111110, 'n' to 0b1010100, 'r' to 0b1010000, 'd' to 0b1011110,
    'b' to 0b1111100, 'C' to 0b0111001, 'H' to 0b1110110, 'S' to 0b1101101, 't' to 0b1111000, 'o' to 0b1011100,
    'u' to 0b0011100, 'N' to 0b0110111, 'D' to 0b1011110, '_' to 0b0001000,
)

/**
 * `height` is the largest size: on a narrow screen the cells shrink with their proportions kept, so the display never
 * makes the page wider than the screen (6 cells at 92 pt are 386 pt, more than a phone has beside the unit).
 */
@Composable
fun SevenSegmentText(
    text: String,
    modifier: Modifier = Modifier,
    cells: Int = 6,                       // the main display: a sign cell and five digits
    lit: Color = Bench.yellow,
    height: Dp = 96.dp,
    style: DigitStyle = DigitStyle.LCD,
) {
    val off = bench().segmentOff
    val used = segmentLayout(text, cells)
    val slashed = slashedZero(used)
    val paint = remember {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textAlign = android.graphics.Paint.Align.CENTER }
    }
    val ratio = used.size * 0.70f          // width / height: each cell 0.58 h wide, 0.12 h apart
    Canvas(
        modifier
            .widthIn(max = height * ratio)
            .aspectRatio(ratio)
            .semantics { contentDescription = text },
    ) {
        val h = size.height
        val w = h * 0.58f
        val lcd = style == DigitStyle.LCD
        val r = h * 0.06f                  // diameter of the point and colon dots
        for ((i, cell) in used.withIndex()) {
            val x0 = i * (w + h * 0.12f)
            if (lcd) {
                drawCell(x0, w, h, 0b1111111, off)
                drawCell(x0, w, h, masks[cell.ch] ?: 0, lit)
            } else if (style == DigitStyle.PLAIN_SLASHED && slashed[i]) {
                drawSlashedZero(x0 + w / 2f, h, lit)
            } else if (cell.ch != ' ') {
                drawGlyph(paint, cell.ch, x0 + w / 2f, w, h, lit)
            }
            // the decimal point, an ellipse in a square of side r (a circle); the plain styles show it only when lit
            if (cell.point || lcd) {
                drawCircle(if (cell.point) lit else off, radius = r / 2f, center = Offset(x0 + w + h * 0.03f, h - r * 1.4f + r / 2f))
            }
            // the colon: two dots in the gap to the next cell, on the LCD leaning as the segments do
            if (cell.colon) {
                for (y in listOf(0.32f, 0.68f)) {
                    val lean = if (lcd) h * 0.08f * (1f - y) else 0f
                    drawCircle(lit, radius = r / 2f, center = Offset(x0 + w + h * 0.06f + lean, h * y))
                }
            }
        }
    }
}

/**
 * The character in the sans font, centred on `cx`: the size at which the ink of "8" is `h` high, condensed when its ink
 * is wider than 0.92 of the cell width `w`.
 */
private fun DrawScope.drawGlyph(paint: android.graphics.Paint, ch: Char, cx: Float, w: Float, h: Float, color: Color) {
    val bounds = android.graphics.Rect()
    paint.textScaleX = 1f
    paint.textSize = 1000f                 // measured large: the bounds are whole pixels
    paint.getTextBounds("8", 0, 1, bounds)
    val scale = h / bounds.height()
    val baseline = h - bounds.bottom * scale
    paint.textSize = 1000f * scale
    val text = ch.toString()
    paint.getTextBounds(text, 0, 1, bounds)
    val widest = w * 0.92f
    if (bounds.width() > widest) paint.textScaleX = widest / bounds.width()
    paint.color = color.toArgb()
    drawIntoCanvas { it.nativeCanvas.drawText(text, cx, baseline, paint) }
}

/** The zero of PLAIN_SLASHED: a ring with fully rounded ends, `h` high and 0.52 h wide (inside the 0.58 h cell), and a slash rising inside it. */
private fun DrawScope.drawSlashedZero(cx: Float, h: Float, color: Color) {
    val t = h * 0.075f                     // stroke width, as the companion
    val width = h * 0.52f
    val radius = (width - t) / 2f          // of the ring's rounded ends, at the middle of the stroke
    drawRoundRect(
        color, topLeft = Offset(cx - radius, t / 2f), size = Size(width - t, h - t),
        cornerRadius = CornerRadius(radius, radius), style = Stroke(t),
    )
    // the slash ends on the middle of the ring's stroke, at 45 degrees on the lower left and the upper right end
    val d = radius * 0.7071f
    val end = t / 2f + radius              // height of the upper end's centre; the lower one is h - end
    drawLine(color, Offset(cx - d, h - end + d), Offset(cx + d, end - d), strokeWidth = t)
}

/** The segments of one cell whose bit is set in `mask`, in `color`. */
private fun DrawScope.drawCell(x0: Float, w: Float, h: Float, mask: Int, color: Color) {
    val t = h * 0.09f                      // segment thickness
    val slant = h * 0.08f                  // italic lean of the glass
    val half = h / 2f
    fun pt(x: Float, y: Float) = Offset(x0 + x + slant * (1f - y / h), y)
    fun horizontal(y: Float) = Path().apply {
        val p0 = pt(t * 0.6f, y)
        moveTo(p0.x, p0.y)
        for (p in listOf(pt(t * 1.1f, y - t / 2), pt(w - t * 1.1f, y - t / 2), pt(w - t * 0.6f, y),
                         pt(w - t * 1.1f, y + t / 2), pt(t * 1.1f, y + t / 2))) lineTo(p.x, p.y)
        close()
    }
    fun vertical(x: Float, y0: Float, y1: Float) = Path().apply {
        val p0 = pt(x, y0 + t * 0.6f)
        moveTo(p0.x, p0.y)
        for (p in listOf(pt(x + t / 2, y0 + t * 1.1f), pt(x + t / 2, y1 - t * 1.1f), pt(x, y1 - t * 0.6f),
                         pt(x - t / 2, y1 - t * 1.1f), pt(x - t / 2, y0 + t * 1.1f))) lineTo(p.x, p.y)
        close()
    }
    val segs = listOf(
        horizontal(t / 2),                  // a
        vertical(w - t / 2, 0f, half),      // b
        vertical(w - t / 2, half, h),       // c
        horizontal(h - t / 2),              // d
        vertical(t / 2, half, h),           // e
        vertical(t / 2, 0f, half),          // f
        horizontal(half),                   // g
    )
    for ((i, s) in segs.withIndex()) if (mask and (1 shl i) != 0) drawPath(s, color)
}
