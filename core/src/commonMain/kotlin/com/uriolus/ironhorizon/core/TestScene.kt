package com.uriolus.ironhorizon.core

import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/**
 * M0 placeholder: checks the whole chain (core -> display list -> Canvas) on every platform,
 * full screen at native resolution. A sky gradient, a horizon and a turning pyramid, in the
 * game's colours. Replaced by the real game in M1.
 */
class TestScene {
    private var t = 0f
    private val xy = FloatArray(16)
    private val px = FloatArray(5)
    private val py = FloatArray(5)

    fun frame(dt: Float, out: DisplayList, w: Float, h: Float) {
        t += dt
        out.begin(w, h)
        val hz = h * 0.5f
        out.vgradient(0f, hz, argb(0, 0, 6), argb(0, 34, 26))
        out.vgradient(hz, h, argb(0, 20, 8), argb(0, 6, 2))
        val unit = h / 320f
        out.line(0f, hz, w, hz, argb(30, 160, 70), unit)

        // pyramid (the game's mesh: base half-size 1, height 1.6), scale 6, 30 units ahead
        val f = (h * 0.5f) / tan(22.2f * 3.14159265f / 180f)
        val c = cos(t * 0.6f)
        val s = sin(t * 0.6f)
        val vx = floatArrayOf(-1f, 1f, 1f, -1f, 0f)
        val vy = floatArrayOf(0f, 0f, 0f, 0f, 1.6f)
        val vz = floatArrayOf(-1f, -1f, 1f, 1f, 0f)
        for (i in 0 until 5) {
            val x = (vx[i] * c + vz[i] * s) * 6f
            val z = (-vx[i] * s + vz[i] * c) * 6f + 30f
            val y = vy[i] * 6f - 2.3f
            px[i] = w * 0.5f + f * x / z
            py[i] = hz - f * y / z
        }
        val edge = argb(40, 210, 90)
        val face = argb(10, 80, 36)
        // the four sides, back to front is good enough for a test pattern
        for (k in 0 until 4) {
            val a = k
            val b = (k + 1) % 4
            xy[0] = px[a]; xy[1] = py[a]; xy[2] = px[b]; xy[3] = py[b]; xy[4] = px[4]; xy[5] = py[4]
            out.poly(xy, 3, face)
        }
        for (k in 0 until 4) {
            val b = (k + 1) % 4
            out.line(px[k], py[k], px[b], py[b], edge, unit)
            out.line(px[k], py[k], px[4], py[4], edge, unit)
        }
        // corner marks: the screen edges must be visible on every device
        val m = 12f * unit
        val hud = argb(90, 255, 120)
        out.line(0f, 0f, m, 0f, hud, unit); out.line(0f, 0f, 0f, m, hud, unit)
        out.line(w, 0f, w - m, 0f, hud, unit); out.line(w - 1, 0f, w - 1, m, hud, unit)
        out.line(0f, h - 1, m, h - 1, hud, unit); out.line(0f, h, 0f, h - m, hud, unit)
        out.line(w, h - 1, w - m, h - 1, hud, unit); out.line(w - 1, h, w - 1, h - m, hud, unit)
    }
}

fun argb(r: Int, g: Int, b: Int, a: Int = 255): Int = (a shl 24) or (r shl 16) or (g shl 8) or b
