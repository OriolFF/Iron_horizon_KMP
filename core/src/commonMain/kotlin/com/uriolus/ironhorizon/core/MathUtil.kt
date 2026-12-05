package com.uriolus.ironhorizon.core

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

const val PI_F = 3.14159265f

fun wrapPi(a: Float): Float {
    var x = a
    while (x > PI_F) x -= 2 * PI_F
    while (x < -PI_F) x += 2 * PI_F
    return x
}

fun clampf(v: Float, a: Float, b: Float): Float = if (v < a) a else if (v > b) b else v

fun dist2d(ax: Float, az: Float, bx: Float, bz: Float): Float {
    val dx = bx - ax
    val dz = bz - az
    return sqrt(dx * dx + dz * dz)
}

fun bearing(ax: Float, az: Float, bx: Float, bz: Float): Float = atan2(bx - ax, bz - az)

/** xorshift32, like e32_random(); seed 0 is replaced as in the HAL. */
class Rng(seed: Int = 0x9E3779B9.toInt()) {
    var state: Int = if (seed == 0) 0x9E3779B9.toInt() else seed
        private set

    fun seed(s: Int) {
        state = if (s == 0) 0x9E3779B9.toInt() else s
    }

    fun next(): Int {
        var x = state
        x = x xor (x shl 13)
        x = x xor (x ushr 17)
        x = x xor (x shl 5)
        state = x
        return x
    }

    /** [0, 1) */
    fun frand(): Float = (next() ushr 8) * (1.0f / 16777216.0f)

    /** [-1, 1) */
    fun frand2(): Float = frand() * 2.0f - 1.0f

    /** Unsigned value modulo [n], like `e32_random() % n`. */
    fun nextMod(n: Int): Int = (next().toUInt() % n.toUInt()).toInt()
}

/** Row-major 3x3 rotation, mutable so the frame loop does not allocate. */
class Mat3 {
    val m = FloatArray(9)

    /** local +z -> (sin yaw, 0, cos yaw) */
    fun setYaw(yaw: Float): Mat3 {
        val c = cos(yaw)
        val s = sin(yaw)
        m[0] = c; m[1] = 0f; m[2] = s
        m[3] = 0f; m[4] = 1f; m[5] = 0f
        m[6] = -s; m[7] = 0f; m[8] = c
        return this
    }

    /** R = Ryaw * Rpitch(x) * Rroll(z) */
    fun setYpr(yaw: Float, pitch: Float, roll: Float): Mat3 {
        val cy = cos(yaw); val sy = sin(yaw)
        val cp = cos(pitch); val sp = sin(pitch)
        val cr = cos(roll); val sr = sin(roll)
        // T = P * Rr
        val t0 = cr; val t1 = -sr; val t2 = 0f
        val t3 = cp * sr; val t4 = cp * cr; val t5 = -sp
        val t6 = sp * sr; val t7 = sp * cr; val t8 = cp
        // out = Y * T, Y = [cy 0 sy; 0 1 0; -sy 0 cy]
        m[0] = cy * t0 + sy * t6; m[1] = cy * t1 + sy * t7; m[2] = cy * t2 + sy * t8
        m[3] = t3; m[4] = t4; m[5] = t5
        m[6] = -sy * t0 + cy * t6; m[7] = -sy * t1 + cy * t7; m[8] = -sy * t2 + cy * t8
        return this
    }

    fun copyFrom(o: Mat3): Mat3 {
        o.m.copyInto(m)
        return this
    }

    /** Scales the y column (non-uniform height, as the blocks use). */
    fun scaleY(k: Float): Mat3 {
        m[1] *= k; m[4] *= k; m[7] *= k
        return this
    }

    fun mulX(x: Float, y: Float, z: Float) = m[0] * x + m[1] * y + m[2] * z
    fun mulY(x: Float, y: Float, z: Float) = m[3] * x + m[4] * y + m[5] * z
    fun mulZ(x: Float, y: Float, z: Float) = m[6] * x + m[7] * y + m[8] * z
}
