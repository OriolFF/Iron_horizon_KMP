package com.uriolus.ironhorizon.core

import kotlin.math.max
import kotlin.math.round

/**
 * 2D drawing in the original's pixel coordinates: the screen is always 320 "pixels" high and as
 * wide as the aspect ratio makes it (480 at 3:2, ~711 on a 2.2:1 phone). One unit = height / 320
 * real pixels. The HUD code keeps the original numbers (e32_draw_* calls) this way.
 */
class Screen2D(val out: DisplayList) {
    var unit = 1f; private set
    var w = 480; private set
    val h = 320

    fun setup(pxW: Float, pxH: Float) {
        unit = pxH / h
        w = (pxW / unit).toInt()
    }

    fun pixel(x: Float, y: Float, c: Int) = fillRect(x, y, 1f, 1f, c)

    /** Snapped to whole device pixels, so neighbouring squares (font glyphs) leave no seams. */
    fun fillRect(x: Float, y: Float, w: Float, h: Float, c: Int) {
        if (w <= 0f || h <= 0f) return
        val x0 = round(x * unit)
        val y0 = round(y * unit)
        val x1 = round((x + w) * unit)
        val y1 = round((y + h) * unit)
        out.rect(x0, y0, max(1f, x1 - x0), max(1f, y1 - y0), c)
    }

    /** 1 px outline, like e32_draw_rect. */
    fun rect(x: Float, y: Float, w: Float, h: Float, c: Int) {
        fillRect(x, y, w, 1f, c)
        fillRect(x, y + h - 1, w, 1f, c)
        fillRect(x, y + 1, 1f, h - 2, c)
        fillRect(x + w - 1, y + 1, 1f, h - 2, c)
    }

    /** 1 px line, endpoints included (pixel centres, square caps). */
    fun line(x0: Float, y0: Float, x1: Float, y1: Float, c: Int, width: Float = 1f) {
        out.line((x0 + 0.5f) * unit, (y0 + 0.5f) * unit, (x1 + 0.5f) * unit, (y1 + 0.5f) * unit, c, width * unit)
    }

    fun circle(cx: Float, cy: Float, r: Float, c: Int, width: Float = 1f) =
        out.ring((cx + 0.5f) * unit, (cy + 0.5f) * unit, r * unit, c, width * unit)

    fun fillCircle(cx: Float, cy: Float, r: Float, c: Int) =
        out.circle((cx + 0.5f) * unit, (cy + 0.5f) * unit, (r + 0.5f) * unit, c)

    fun textWidth(s: String, scale: Int): Int = s.length * Font5x7.CELL_W * scale

    /** The e32 5x7 font, each glyph column drawn as vertical runs of squares. */
    fun text(x: Float, y: Float, s: String, c: Int, scale: Int) {
        val k = scale.toFloat()
        var cx = x
        for (ch in s) {
            var code = ch.code
            if (code < Font5x7.FIRST || code > Font5x7.LAST) code = '?'.code
            val g = (code - Font5x7.FIRST) * 5
            for (col in 0 until 5) {
                val bits = Font5x7.glyphs[g + col]
                var row = 0
                while (row < 7) {
                    if (bits and (1 shl row) != 0) {
                        var end = row + 1
                        while (end < 7 && bits and (1 shl end) != 0) end++
                        fillRect(cx + col * k, y + row * k, k, (end - row) * k, c)
                        row = end
                    } else row++
                }
            }
            cx += Font5x7.CELL_W * k
        }
    }

    /** Centred text, like the game's text_c(). */
    fun textC(y: Float, s: String, c: Int, scale: Int) = text(((w - textWidth(s, scale)) / 2).toFloat(), y, s, c, scale)
}
