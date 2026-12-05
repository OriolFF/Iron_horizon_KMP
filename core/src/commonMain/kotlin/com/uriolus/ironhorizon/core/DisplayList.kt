package com.uriolus.ironhorizon.core

/**
 * One frame of drawing, in screen pixels, built by the game core and replayed by the platform
 * renderer (Compose Canvas). The core never touches a graphics API, so it runs headless in tests.
 *
 * Storage is a few growable primitive arrays that are reused every frame: after the first
 * frames nothing is allocated.
 */
class DisplayList {
    /** Opcodes, see [Op]. */
    var ops = IntArray(1024); private set
    /** One colour (ARGB) per op. */
    var colors = IntArray(1024); private set
    /** Second colour per op (VGRADIENT: the bottom colour), unused otherwise. */
    var colors2 = IntArray(1024); private set
    /** Index of each op's first float in [data]. */
    var starts = IntArray(1024); private set
    var data = FloatArray(8192); private set
    var size = 0; private set
    private var dataSize = 0

    var width = 0f; private set
    var height = 0f; private set

    object Op {
        /** data: x, y, w, h */
        const val RECT = 0
        /** data: x0, y0, x1, y1, strokeWidth */
        const val LINE = 1
        /** data: n, x0, y0, x1, y1, ... (convex, filled) */
        const val POLY = 2
        /** data: y0, y1. Full-width vertical gradient from colors (top) to colors2 (bottom). */
        const val VGRADIENT = 3
        /** data: x, y, size. Filled square centred on (x, y). */
        const val POINT = 4
        /** data: cx, cy, r. Filled circle. */
        const val CIRCLE = 5
        /** data: cx, cy, r, strokeWidth. Circle outline. */
        const val RING = 6
    }

    fun begin(width: Float, height: Float) {
        this.width = width
        this.height = height
        size = 0
        dataSize = 0
    }

    fun rect(x: Float, y: Float, w: Float, h: Float, argb: Int) {
        val s = op(Op.RECT, argb, 4)
        data[s] = x; data[s + 1] = y; data[s + 2] = w; data[s + 3] = h
    }

    fun line(x0: Float, y0: Float, x1: Float, y1: Float, argb: Int, width: Float) {
        val s = op(Op.LINE, argb, 5)
        data[s] = x0; data[s + 1] = y0; data[s + 2] = x1; data[s + 3] = y1; data[s + 4] = width
    }

    /** Filled convex polygon from [n] points stored as x, y pairs in [xy]. */
    fun poly(xy: FloatArray, n: Int, argb: Int) {
        val s = op(Op.POLY, argb, 1 + 2 * n)
        data[s] = n.toFloat()
        xy.copyInto(data, s + 1, 0, 2 * n)
    }

    fun vgradient(y0: Float, y1: Float, topArgb: Int, bottomArgb: Int) {
        val s = op(Op.VGRADIENT, topArgb, 2)
        data[s] = y0; data[s + 1] = y1
        colors2[size - 1] = bottomArgb
    }

    fun point(x: Float, y: Float, size: Float, argb: Int) {
        val s = op(Op.POINT, argb, 3)
        data[s] = x; data[s + 1] = y; data[s + 2] = size
    }

    fun circle(cx: Float, cy: Float, r: Float, argb: Int) {
        val s = op(Op.CIRCLE, argb, 3)
        data[s] = cx; data[s + 1] = cy; data[s + 2] = r
    }

    fun ring(cx: Float, cy: Float, r: Float, argb: Int, width: Float) {
        val s = op(Op.RING, argb, 4)
        data[s] = cx; data[s + 1] = cy; data[s + 2] = r; data[s + 3] = width
    }

    private fun op(code: Int, argb: Int, floats: Int): Int {
        if (size == ops.size) {
            ops = ops.copyOf(size * 2)
            colors = colors.copyOf(size * 2)
            colors2 = colors2.copyOf(size * 2)
            starts = starts.copyOf(size * 2)
        }
        if (dataSize + floats > data.size) data = data.copyOf(maxOf(data.size * 2, dataSize + floats))
        val s = dataSize
        ops[size] = code
        colors[size] = argb
        starts[size] = s
        size++
        dataSize += floats
        return s
    }
}
