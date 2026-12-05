package com.uriolus.ironhorizon.core

/** Colours are ARGB ints. The game's colours are the original's 8-bit RGB values. */
fun rgb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

fun withAlpha(c: Int, a: Int): Int = (c and 0xFFFFFF) or (a.coerceIn(0, 255) shl 24)

const val BLACK = 0xFF000000.toInt()
const val WHITE = 0xFFFFFFFF.toInt()
val YELLOW = rgb(255, 255, 0)

/** Darken: k 0..256 (256 = unchanged, 0 = black). */
fun shade(c: Int, k: Int): Int {
    if (k >= 256) return c
    if (k <= 0) return BLACK
    val r = ((c shr 16) and 255) * k shr 8
    val g = ((c shr 8) and 255) * k shr 8
    val b = (c and 255) * k shr 8
    return (c and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
}

/** Mix: t 0 -> a, 256 -> b. */
fun mixc(a: Int, b: Int, t: Int): Int {
    if (t <= 0) return a
    if (t >= 256) return b
    val r = (((a shr 16) and 255) * (256 - t) + ((b shr 16) and 255) * t) shr 8
    val g = (((a shr 8) and 255) * (256 - t) + ((b shr 8) and 255) * t) shr 8
    val bl = ((a and 255) * (256 - t) + (b and 255) * t) shr 8
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or bl
}
