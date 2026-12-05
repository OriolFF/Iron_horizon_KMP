package com.uriolus.ironhorizon.core

import kotlin.math.sqrt

/**
 * A small convex mesh: vertices, faces (3-5 vertices), unique edges with the faces they touch
 * (so the renderer can draw only the edges of faces turned to the camera), outward normals.
 */
class Mesh {
    var nv = 0; private set
    val vx = FloatArray(MAX_V); val vy = FloatArray(MAX_V); val vz = FloatArray(MAX_V)
    var nf = 0; private set
    val fn = IntArray(MAX_F)
    val f = IntArray(MAX_F * 5)
    val nx = FloatArray(MAX_F); val ny = FloatArray(MAX_F); val nz = FloatArray(MAX_F)
    var ne = 0; private set
    val ea = IntArray(MAX_E); val eb = IntArray(MAX_E)
    val ef0 = IntArray(MAX_E); val ef1 = IntArray(MAX_E)
    var radius = 0f; private set

    fun v(x: Float, y: Float, z: Float): Int {
        if (nv >= MAX_V) return nv - 1
        vx[nv] = x; vy[nv] = y; vz[nv] = z
        return nv++
    }

    fun f3(a: Int, b: Int, c: Int) = face(intArrayOf(a, b, c))
    fun f4(a: Int, b: Int, c: Int, d: Int) = face(intArrayOf(a, b, c, d))

    private fun face(idx: IntArray) {
        if (nf >= MAX_F) return
        fn[nf] = idx.size
        for (i in idx.indices) {
            f[nf * 5 + i] = idx[i]
            edge(idx[i], idx[(i + 1) % idx.size], nf)
        }
        nf++
    }

    private fun edge(a0: Int, b0: Int, face: Int) {
        val a = minOf(a0, b0)
        val b = maxOf(a0, b0)
        for (i in 0 until ne) if (ea[i] == a && eb[i] == b) {
            ef1[i] = face
            return
        }
        if (ne >= MAX_E) return
        ea[ne] = a; eb[ne] = b; ef0[ne] = face; ef1[ne] = -1
        ne++
    }

    fun end(): Mesh {
        var cx = 0f; var cy = 0f; var cz = 0f
        for (i in 0 until nv) { cx += vx[i]; cy += vy[i]; cz += vz[i] }
        val k = 1f / (if (nv != 0) nv else 1)
        cx *= k; cy *= k; cz *= k
        radius = 0f
        for (i in 0 until nv) {
            val r = sqrt(vx[i] * vx[i] + vy[i] * vy[i] + vz[i] * vz[i])
            if (r > radius) radius = r
        }
        for (fi in 0 until nf) {
            val a = f[fi * 5]; val b = f[fi * 5 + 1]; val c = f[fi * 5 + 2]
            val ux = vx[b] - vx[a]; val uy = vy[b] - vy[a]; val uz = vz[b] - vz[a]
            val wx = vx[c] - vx[a]; val wy = vy[c] - vy[a]; val wz = vz[c] - vz[a]
            var x = uy * wz - uz * wy
            var y = uz * wx - ux * wz
            var z = ux * wy - uy * wx
            val l = sqrt(x * x + y * y + z * z)
            if (l > 1e-9f) { x /= l; y /= l; z /= l }
            var fx = 0f; var fy = 0f; var fz = 0f
            for (i in 0 until fn[fi]) { val v = f[fi * 5 + i]; fx += vx[v]; fy += vy[v]; fz += vz[v] }
            fx /= fn[fi]; fy /= fn[fi]; fz /= fn[fi]
            if (x * (fx - cx) + y * (fy - cy) + z * (fz - cz) < 0) { x = -x; y = -y; z = -z } // convex: outward
            nx[fi] = x; ny[fi] = y; nz[fi] = z
        }
        return this
    }

    /** Box-like solid: bottom rectangle at y0, top rectangle at y1 (each x/z extents). Convex. */
    fun frustum(
        bx0: Float, bx1: Float, bz0: Float, bz1: Float, y0: Float,
        tx0: Float, tx1: Float, tz0: Float, tz1: Float, y1: Float,
    ): Mesh {
        val b0 = v(bx0, y0, bz0); val b1 = v(bx1, y0, bz0); val b2 = v(bx1, y0, bz1); val b3 = v(bx0, y0, bz1)
        val t0 = v(tx0, y1, tz0); val t1 = v(tx1, y1, tz0); val t2 = v(tx1, y1, tz1); val t3 = v(tx0, y1, tz1)
        f4(b0, b1, b2, b3)
        f4(t0, t1, t2, t3)
        f4(b0, b1, t1, t0)
        f4(b1, b2, t2, t1)
        f4(b2, b3, t3, t2)
        f4(b3, b0, t0, t3)
        return this
    }

    companion object {
        const val MAX_V = 24
        const val MAX_F = 16
        const val MAX_E = 40
    }
}
