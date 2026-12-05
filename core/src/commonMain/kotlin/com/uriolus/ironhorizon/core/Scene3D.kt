package com.uriolus.ironhorizon.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * The 3D part of the original gfx.cpp, drawing vectors instead of pixels.
 *
 * Same camera, near-plane clipping, projection, light, fog and render styles. The original
 * z-buffer is replaced by the painter's algorithm: objects are queued with their distance and
 * drawn far to near; each convex mesh draws its front faces, then the edges of those faces
 * (hidden-line removal), so the VECTOR style still hides what is behind a black face.
 */
class Scene3D(val out: DisplayList) {
    // screen
    var w = 480f; private set
    var h = 320f; private set
    /** Real pixels per original pixel (height / 320). */
    var unit = 1f; private set
    var lineWidth = 1f; private set

    // camera (as Camera in gfx.h)
    var camX = 0f; private set
    var camY = 0f; private set
    var camZ = 0f; private set
    var yaw = 0f; private set
    var f = 1f; private set
    var cx = 0f; private set
    var cy = 0f; private set
    var horizon = 0f; private set
    private var cyw = 1f; private var syw = 0f; private var cp = 1f; private var sp = 0f

    val fogStart = 80f
    val fogEnd = 320f
    /** 0 phosphor, 1 classic wireframe (VECTOR), 2 solid */
    var renderMode = 0
    var trisDrawn = 0
    var linesDrawn = 0

    // result of toCam()
    var tx = 0f; private set
    var ty = 0f; private set
    var tz = 0f; private set

    fun setup(pxW: Float, pxH: Float) {
        w = pxW
        h = pxH
        unit = pxH / 320f
        lineWidth = max(1f, unit * LINE_SCALE)
    }

    /**
     * The original: FOV 64 deg across 480 px on a 480x320 screen. Here the vertical field of view
     * is kept (focal length from the height), so wider screens see more to the sides.
     * [ox], [oy]: screen shake in original pixels.
     */
    fun camera(x: Float, y: Float, z: Float, yaw: Float, pitch: Float, ox: Float, oy: Float) {
        camX = x; camY = y; camZ = z; this.yaw = yaw
        f = (h * 0.75f) / tan(32f * PI_F / 180f)
        cx = w * 0.5f + ox * unit
        cy = h * 0.5f + oy * unit
        cyw = cos(yaw); syw = sin(yaw)
        cp = cos(pitch); sp = sin(pitch)
        horizon = cy - f * sp / cp
    }

    fun toCam(wx: Float, wy: Float, wz: Float) {
        val dx = wx - camX
        val dy = wy - camY
        val dz = wz - camZ
        val x = dx * cyw - dz * syw
        val z = dx * syw + dz * cyw
        tx = x
        ty = dy * cp + z * sp
        tz = -dy * sp + z * cp
    }

    fun fogK(d: Float): Int {
        if (d <= fogStart) return 256
        if (d >= fogEnd) return 0
        return (256f * (fogEnd - d) / (fogEnd - fogStart)).toInt()
    }

    // ------------------------------------------------------------------ immediate drawing

    /** Camera-space line, clipped at the near plane. */
    fun lineCam(ax0: Float, ay0: Float, az0: Float, bx0: Float, by0: Float, bz0: Float, col: Int, glow: Boolean) {
        var ax = ax0; var ay = ay0; var az = az0
        var bx = bx0; var by = by0; var bz = bz0
        if (az < NEAR_Z && bz < NEAR_Z) return
        if (az < NEAR_Z) {
            val t = (NEAR_Z - az) / (bz - az)
            ax += (bx - ax) * t; ay += (by - ay) * t; az = NEAR_Z
        }
        if (bz < NEAR_Z) {
            val t = (NEAR_Z - bz) / (az - bz)
            bx += (ax - bx) * t; by += (ay - by) * t; bz = NEAR_Z
        }
        val x0 = cx + f * ax / az; val y0 = cy - f * ay / az
        val x1 = cx + f * bx / bz; val y1 = cy - f * by / bz
        // off screen on one side
        if ((x0 < 0 && x1 < 0) || (x0 > w && x1 > w) || (y0 < 0 && y1 < 0) || (y0 > h && y1 > h)) return
        linesDrawn++
        if (glow) out.line(x0, y0, x1, y1, shade(col, 110), lineWidth * 3f)
        out.line(x0, y0, x1, y1, col, lineWidth)
    }

    /** World-space line split into [segments] pieces, each fogged by its distance (L_FOG). */
    fun lineWorldFog(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, col: Int, segments: Int) {
        toCam(ax, ay, az)
        var px = tx; var py = ty; var pz = tz
        val ex = (bx - ax) / segments; val ey = (by - ay) / segments; val ez = (bz - az) / segments
        for (i in 1..segments) {
            toCam(ax + ex * i, ay + ey * i, az + ez * i)
            val qx = tx; val qy = ty; val qz = tz
            val k = fogK((pz + qz) * 0.5f)
            if (k > 0 && (pz >= NEAR_Z || qz >= NEAR_Z)) lineCam(px, py, pz, qx, qy, qz, shade(col, k), false)
            px = qx; py = qy; pz = qz
        }
    }

    /** Filled convex polygon in camera space, clipped at the near plane. */
    fun polyCam(xs: FloatArray, ys: FloatArray, zs: FloatArray, n: Int, col: Int) {
        var m = 0
        for (i in 0 until n) {
            if (m >= 10) break
            val j = (i + 1) % n
            val ina = zs[i] >= NEAR_Z
            val inb = zs[j] >= NEAR_Z
            if (ina) { clx[m] = xs[i]; cly[m] = ys[i]; clz[m] = zs[i]; m++ }
            if (ina != inb) {
                val t = (NEAR_Z - zs[i]) / (zs[j] - zs[i])
                clx[m] = xs[i] + (xs[j] - xs[i]) * t
                cly[m] = ys[i] + (ys[j] - ys[i]) * t
                clz[m] = NEAR_Z
                m++
            }
        }
        if (m < 3) return
        for (i in 0 until m) {
            val inz = 1f / clz[i]
            pxy[2 * i] = cx + f * clx[i] * inz
            pxy[2 * i + 1] = cy - f * cly[i] * inz
        }
        trisDrawn += m - 2
        out.poly(pxy, m, col)
    }

    private val clx = FloatArray(12); private val cly = FloatArray(12); private val clz = FloatArray(12)
    private val pxy = FloatArray(24)

    // ------------------------------------------------------------------ queued objects (painter's algorithm)

    private var n = 0
    private var kind = IntArray(256)
    private var depth = FloatArray(256)
    private var sub = IntArray(256)
    private var meshes = arrayOfNulls<Mesh>(256)
    private var params = FloatArray(256 * P)
    private var col1 = IntArray(256)
    private var col2 = IntArray(256)
    private var iflags = IntArray(256)
    private var order = IntArray(256)

    fun beginQueue() { n = 0 }

    private fun slot(k: Int, d: Float, s: Int): Int {
        if (n == kind.size) {
            val c = n * 2
            kind = kind.copyOf(c); depth = depth.copyOf(c); sub = sub.copyOf(c); meshes = meshes.copyOf(c)
            params = params.copyOf(c * P); col1 = col1.copyOf(c); col2 = col2.copyOf(c); iflags = iflags.copyOf(c)
            order = order.copyOf(c)
        }
        kind[n] = k; depth[n] = d; sub[n] = s
        return n++
    }

    fun distTo(x: Float, y: Float, z: Float): Float {
        val dx = x - camX; val dy = y - camY; val dz = z - camZ
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /**
     * Queue a mesh (gfx_mesh). [groupDepth]/[sub]: parts of one object (an enemy) share a depth and
     * are drawn in [sub] order.
     */
    fun mesh(
        m: Mesh, px: Float, py: Float, pz: Float, rot: Mat3, scale: Float, edge: Int, face: Int, flags: Int,
        groupDepth: Float = -1f, sub: Int = 0,
    ) {
        val i = slot(K_MESH, if (groupDepth >= 0) groupDepth else distTo(px, py, pz), sub)
        meshes[i] = m
        val o = i * P
        params[o] = px; params[o + 1] = py; params[o + 2] = pz; params[o + 3] = scale
        rot.m.copyInto(params, o + 4)
        col1[i] = edge; col2[i] = face; iflags[i] = flags
    }

    /** gfx_dot with L_Z | L_FOG: a square of [size] original pixels. */
    fun dot(x: Float, y: Float, z: Float, col: Int, size: Float) {
        val i = slot(K_DOT, distTo(x, y, z), 0)
        val o = i * P
        params[o] = x; params[o + 1] = y; params[o + 2] = z; params[o + 3] = size
        col1[i] = col
    }

    /** World-space line, depth-sorted with the objects (shell tracers). */
    fun line(ax: Float, ay: Float, az: Float, bx: Float, by: Float, bz: Float, col: Int, glow: Boolean) {
        val i = slot(K_LINE, distTo((ax + bx) * 0.5f, (ay + by) * 0.5f, (az + bz) * 0.5f), 0)
        val o = i * P
        params[o] = ax; params[o + 1] = ay; params[o + 2] = az
        params[o + 3] = bx; params[o + 4] = by; params[o + 5] = bz
        col1[i] = col; iflags[i] = if (glow) 1 else 0
    }

    /** Draw everything queued, far to near. */
    fun flush() {
        for (i in 0 until n) order[i] = i
        // shell sort: far first, then by sub
        var gap = n / 2
        while (gap > 0) {
            for (i in gap until n) {
                val t = order[i]
                var j = i
                while (j >= gap && before(t, order[j - gap])) {
                    order[j] = order[j - gap]
                    j -= gap
                }
                order[j] = t
            }
            gap /= 2
        }
        for (k in 0 until n) {
            val i = order[k]
            when (kind[i]) {
                K_MESH -> drawMesh(i)
                K_DOT -> drawDot(i)
                K_LINE -> {
                    val o = i * P
                    toCam(params[o], params[o + 1], params[o + 2])
                    val ax = tx; val ay = ty; val az = tz
                    toCam(params[o + 3], params[o + 4], params[o + 5])
                    lineCam(ax, ay, az, tx, ty, tz, col1[i], iflags[i] != 0)
                }
            }
        }
        n = 0
    }

    /** a is drawn before b */
    private fun before(a: Int, b: Int): Boolean =
        if (depth[a] != depth[b]) depth[a] > depth[b] else sub[a] < sub[b]

    private val wvx = FloatArray(Mesh.MAX_V); private val wvy = FloatArray(Mesh.MAX_V); private val wvz = FloatArray(Mesh.MAX_V)
    private val cvx = FloatArray(Mesh.MAX_V); private val cvy = FloatArray(Mesh.MAX_V); private val cvz = FloatArray(Mesh.MAX_V)
    private val front = BooleanArray(Mesh.MAX_F)
    private val fxs = FloatArray(5); private val fys = FloatArray(5); private val fzs = FloatArray(5)

    private fun drawMesh(i: Int) {
        val m = meshes[i]!!
        val o = i * P
        val px = params[o]; val py = params[o + 1]; val pz = params[o + 2]; val scale = params[o + 3]
        val r = params
        val r0 = o + 4
        val flags = iflags[i]
        toCam(px, py, pz)
        val ccx = tx; val ccz = tz
        val rad = m.radius * scale
        if (ccz + rad < NEAR_Z) return
        val zf = ccz + rad // outside the side planes
        if (abs(ccx) - rad > zf * (max(cx, w - cx) + 2) / f + rad) return
        if (ccz - rad > fogEnd) return
        for (v in 0 until m.nv) {
            val lx = m.vx[v] * scale; val ly = m.vy[v] * scale; val lz = m.vz[v] * scale
            val wx = px + r[r0] * lx + r[r0 + 1] * ly + r[r0 + 2] * lz
            val wy = py + r[r0 + 3] * lx + r[r0 + 4] * ly + r[r0 + 5] * lz
            val wz = pz + r[r0 + 6] * lx + r[r0 + 7] * ly + r[r0 + 8] * lz
            wvx[v] = wx; wvy[v] = wy; wvz[v] = wz
            toCam(wx, wy, wz)
            cvx[v] = tx; cvy[v] = ty; cvz[v] = tz
        }
        val dist = if (ccz > 0) ccz else 0f
        val fogk = fogK(dist)
        val edge = col1[i]
        val face = col2[i]
        val wire = flags and MESH_WIRE != 0
        for (fi in 0 until m.nf) {
            if (wire) { front[fi] = false; continue }
            // normals are rotated but not scaled (a y-scaled block keeps its face directions closely enough)
            val nx = m.nx[fi]; val ny = m.ny[fi]; val nz = m.nz[fi]
            val wnx = r[r0] * nx + r[r0 + 1] * ny + r[r0 + 2] * nz
            val wny = r[r0 + 3] * nx + r[r0 + 4] * ny + r[r0 + 5] * nz
            val wnz = r[r0 + 6] * nx + r[r0 + 7] * ny + r[r0 + 8] * nz
            val v0 = m.f[fi * 5]
            front[fi] = wnx * (wvx[v0] - camX) + wny * (wvy[v0] - camY) + wnz * (wvz[v0] - camZ) < 0
            if (!front[fi]) continue
            val c = if (renderMode == 1) BLACK else {
                val l = wnx * LX + wny * LY + wnz * LZ
                val lit = 0.25f + 0.75f * max(0f, l)
                val k = (lit * (if (renderMode == 2) 256 else 200)).toInt()
                shade(face, (k * fogk) shr 8)
            }
            val cnt = m.fn[fi]
            for (k in 0 until cnt) {
                val v = m.f[fi * 5 + k]
                fxs[k] = cvx[v]; fys[k] = cvy[v]; fzs[k] = cvz[v]
            }
            polyCam(fxs, fys, fzs, cnt, c)
        }
        val ec = shade(if (renderMode == 2) shade(edge, 170) else edge, fogk)
        if (fogk <= 0) return
        val glow = dist < 45
        for (e in 0 until m.ne) {
            if (!wire && !front[m.ef0[e]] && (m.ef1[e] < 0 || !front[m.ef1[e]])) continue
            val a = m.ea[e]; val b = m.eb[e]
            lineCam(cvx[a], cvy[a], cvz[a], cvx[b], cvy[b], cvz[b], ec, glow)
        }
    }

    private fun drawDot(i: Int) {
        val o = i * P
        toCam(params[o], params[o + 1], params[o + 2])
        if (tz < NEAR_Z) return
        val sx = cx + f * tx / tz
        val sy = cy - f * ty / tz
        if (sx < -8 || sy < -8 || sx > w + 8 || sy > h + 8) return
        out.point(sx, sy, params[o + 3] * unit, shade(col1[i], fogK(tz)))
    }

    companion object {
        const val NEAR_Z = 0.25f
        const val MESH_WIRE = 1
        /** Line thickness in original pixels: a little thinner than 1 px scaled up, for a crisp vector look. */
        const val LINE_SCALE = 0.8f
        private const val K_MESH = 0
        private const val K_DOT = 1
        private const val K_LINE = 2
        private const val P = 13
        // light direction (-0.45, 0.75, -0.48), normalised
        private val LLEN = sqrt(0.45f * 0.45f + 0.75f * 0.75f + 0.48f * 0.48f)
        private val LX = -0.45f / LLEN
        private val LY = 0.75f / LLEN
        private val LZ = -0.48f / LLEN
    }
}
