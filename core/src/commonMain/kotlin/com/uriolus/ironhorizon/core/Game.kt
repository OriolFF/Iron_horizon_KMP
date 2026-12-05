package com.uriolus.ironhorizon.core

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.time.TimeSource

// IRON HORIZON - a vector-style 3D tank battle (Kotlin adaptation of the e32 / UNO Q original).
//
// Drive a tank across a plain of pyramids, blocks and obelisks under a ring of volcanic
// mountains, and destroy waves of enemy tanks and guided missiles that fight as a squad
// (see Ai.kt). Rendering: Scene3D (vectors, painter's algorithm), shaded faces with
// hidden-line edges, a distance-faded ground grid, tumbling debris and shock rings.

const val GS_TITLE = 0
const val GS_PLAY = 1
const val GS_PAUSE = 2
const val GS_GAMEOVER = 3

const val SFX_SHOT = 0
const val SFX_ESHOT = 1
const val SFX_BOOM = 2
const val SFX_HIT = 3
const val SFX_PING = 4
const val SFX_BUMP = 5
const val SFX_WAVE = 6

class Game(
    val config: GameConfig = GameConfig(),
    private val platform: GamePlatform = object : GamePlatform {},
    private val audio: AudioSink? = null,
) {
    val input = InputState()
    val touchLayout = TouchLayout()

    // ---------------------------------------------------------------- state
    internal val obst = Array(MAX_OBST) { Obst() }
    internal var nobst = 0
    internal val en = Array(MAX_EN) { Enemy() }
    internal val shell = Array(MAX_SHELL) { Shell() }
    internal val pl = Player()
    var wave = 0; internal set
    internal var time = 0f
    internal var skill = skillForWave(1)
    internal var demo = false
    internal val aiStats = IntArray(AS_COUNT)
    internal var pinch = -1
    internal val rng = Rng()

    // C statics that live across games
    internal var directorT = 0f
    internal var shellId = 0
    internal var wander = 0f
    private var sparkNext = 0
    // scratch
    internal val tmpBody = Body()
    internal val tmp2 = FloatArray(2)
    internal val dirIdx = IntArray(MAX_EN)
    internal var dodgeTc = 0f
    private val ap = Autopilot()
    private val playerBody = Body()

    var state = GS_TITLE; private set
    private var stateT = 0f
    var hiScore = 10000; private set
    private var waveLeft = 0
    private var maxSim = 0
    private var spawnT = 0f
    private var clearT = 0f
    private var msgT = 0f
    private var msg = ""
    private var modeT = 0f
    private var sweep = 0f
    private var sweepPrev = 0f
    private var flash = 0f
    private var profUs = 0L
    private var profN = 0
    private val kills = IntArray(EK_COUNT)
    private var pshots = 0
    private var eshots = 0
    private var ehits = 0 // accuracy stats for the log
    private var prevButtons = 0

    val score get() = pl.score

    // meshes
    private val mPyr = Mesh(); private val mBlock = Mesh(); private val mObelisk = Mesh()
    private val mHull = Mesh(); private val mTrackL = Mesh(); private val mTrackR = Mesh()
    private val mTurret = Mesh(); private val mBarrel = Mesh()
    private val mSting = Mesh(); private val mStingTur = Mesh(); private val mSeeker = Mesh()
    private val mShard = Array(3) { Mesh() }
    private val mShell = Mesh()

    // colours
    private val cEdge = rgb(80, 255, 110)
    private val cObEdge = rgb(40, 210, 90)
    private val cObFace = rgb(10, 80, 36)
    private val cSting = rgb(110, 255, 230)
    private val cSeek = rgb(255, 215, 70)
    private val cShellP = rgb(200, 255, 200)
    private val cShellE = rgb(255, 120, 60)
    private val cGrid = rgb(0, 110, 50)
    private val cMtn = rgb(0, 22, 12)
    private val cMtnEdge = rgb(30, 160, 70)
    private val cHud = rgb(90, 255, 120)
    private val cHudDim = rgb(30, 120, 60)
    private val cWarn = rgb(255, 70, 50)
    private val cPylonEdge = rgb(150, 60, 40)
    private val cPylonFace = rgb(60, 14, 8)

    // effects
    private val sparks = Array(MAX_SPARK) { Spark() }
    private val debris = Array(MAX_DEBRIS) { Debris() }
    private val rings = Array(MAX_RING) { Ring() }
    private val cracks = Array(MAX_CRACK) { Crack() }
    private var ncrack = 0

    // panorama: triangular mountains on the horizon, one of them a volcano
    private val peaks = Array(NPEAK) { Peak() }
    private val starA = FloatArray(NSTAR)
    private val starE = FloatArray(NSTAR)
    private val lava = Array(NLAVA) { Lava() }

    // rendering
    private var list = DisplayList()
    private var scene = Scene3D(list)
    private var screen = Screen2D(list)
    private val rot = Mat3()
    private val rot2 = Mat3()

    var renderMode: Int
        get() = scene.renderMode
        private set(v) { scene.renderMode = v }

    // ---------------------------------------------------------------- sound
    private fun sfx(id: Int) {
        if (demo && state == GS_TITLE && id != SFX_PING) {
            if (id != SFX_BOOM) return // keep the attract mode quiet but alive
        }
        val a = audio ?: return
        when (id) {
            SFX_SHOT -> a.playSample(Synth.SHOT)
            SFX_ESHOT -> if (!a.busy()) a.tone(180, 70)
            SFX_BOOM -> a.playSample(Synth.BOOM)
            SFX_HIT -> a.playSample(Synth.HIT)
            SFX_PING -> if (!a.busy()) a.tone(1400, 18)
            SFX_BUMP -> if (!a.busy()) a.tone(70, 120)
            SFX_WAVE -> a.tone(660, 220)
        }
    }

    private fun log(s: String) = platform.log(s)

    // ---------------------------------------------------------------- meshes
    private fun buildMeshes() {
        // pyramid, unit base half-size, height 1.6
        mPyr.apply {
            val a = v(-1f, 0f, -1f); val b = v(1f, 0f, -1f); val c = v(1f, 0f, 1f); val d = v(-1f, 0f, 1f); val t = v(0f, 1.6f, 0f)
            f4(a, b, c, d); f3(a, b, t); f3(b, c, t); f3(c, d, t); f3(d, a, t)
            end()
        }
        mBlock.frustum(-1f, 1f, -1f, 1f, 0f, -1f, 1f, -1f, 1f, 2f).end()
        // obelisk: tapering shaft with a pointed cap, base half-size 1, height 10
        mObelisk.apply {
            val b0 = v(-1f, 0f, -1f); val b1 = v(1f, 0f, -1f); val b2 = v(1f, 0f, 1f); val b3 = v(-1f, 0f, 1f)
            val t0 = v(-0.7f, 8.6f, -0.7f); val t1 = v(0.7f, 8.6f, -0.7f); val t2 = v(0.7f, 8.6f, 0.7f); val t3 = v(-0.7f, 8.6f, 0.7f)
            val ap = v(0f, 10f, 0f)
            f4(b0, b1, b2, b3)
            f4(b0, b1, t1, t0); f4(b1, b2, t2, t1); f4(b2, b3, t3, t2); f4(b3, b0, t0, t3)
            f3(t0, t1, ap); f3(t1, t2, ap); f3(t2, t3, ap); f3(t3, t0, ap)
            end()
        }
        // HAMMER: hull, two track wedges, turret, barrel (turret space)
        mHull.frustum(-1.55f, 1.55f, -2.9f, 2.7f, 0.45f, -1.25f, 1.25f, -2.5f, 1.9f, 1.35f).end()
        mTrackL.frustum(-2.2f, -1.5f, -2.9f, 2.9f, 0.0f, -2.2f, -1.5f, -3.3f, 3.4f, 0.95f).end()
        mTrackR.frustum(1.5f, 2.2f, -2.9f, 2.9f, 0.0f, 1.5f, 2.2f, -3.3f, 3.4f, 0.95f).end()
        mTurret.frustum(-1.15f, 1.15f, -1.5f, 1.2f, 1.35f, -0.8f, 0.8f, -1.2f, 0.45f, 2.25f).end()
        mBarrel.frustum(-0.17f, 0.17f, 0.6f, 4.1f, 1.58f, -0.13f, 0.13f, 0.6f, 4.1f, 1.88f).end()
        // STINGER: low wedge with a small sensor turret
        mSting.frustum(-1.9f, 1.9f, -2.8f, 3.6f, 0.2f, -1.0f, 1.0f, -2.4f, 0.6f, 1.35f).end()
        mStingTur.apply {
            val a = v(-0.6f, 1.35f, -1.4f); val b = v(0.6f, 1.35f, -1.4f); val c = v(0.6f, 1.35f, 0.4f); val d = v(-0.6f, 1.35f, 0.4f)
            val t = v(0f, 2.0f, -0.9f); val n = v(0f, 1.6f, 2.6f)
            f4(a, b, c, d); f3(a, b, t); f3(b, c, t); f3(d, a, t)
            f3(c, d, n); f3(c, t, n); f3(d, t, n)
            end()
        }
        // SEEKER: a long bipyramid dart
        mSeeker.apply {
            val n = v(0f, 0f, 3.0f); val a = v(0f, 0.9f, -1.2f); val b = v(0.9f, 0f, -1.2f); val c = v(0f, -0.9f, -1.2f); val d = v(-0.9f, 0f, -1.2f); val t = v(0f, 0f, -2.2f)
            f3(n, a, b); f3(n, b, c); f3(n, c, d); f3(n, d, a)
            f3(t, a, b); f3(t, b, c); f3(t, c, d); f3(t, d, a)
            end()
        }
        for (i in 0 until 3) mShard[i].apply {
            val s = 0.5f + i * 0.3f
            val a = v(-s, 0f, -s * 0.6f); val b = v(s, 0f, -s * 0.4f); val c = v(0f, 0f, s); val t = v(0.1f, s * 0.9f, 0f)
            f3(a, b, c); f3(a, b, t); f3(b, c, t); f3(c, a, t)
            end()
        }
        mShell.apply {
            val n = v(0f, 0f, 0.8f); val a = v(0f, 0.22f, 0f); val b = v(0.22f, 0f, 0f); val c = v(0f, -0.22f, 0f); val d = v(-0.22f, 0f, 0f); val t = v(0f, 0f, -0.8f)
            f3(n, a, b); f3(n, b, c); f3(n, c, d); f3(n, d, a)
            f3(t, a, b); f3(t, b, c); f3(t, c, d); f3(t, d, a)
            end()
        }
    }

    // ---------------------------------------------------------------- world
    private fun addObst(kind: Int, x: Float, z: Float, s: Float, h: Float) {
        if (nobst >= MAX_OBST) return
        val o = obst[nobst++]
        o.kind = kind; o.x = x; o.z = z; o.s = s; o.h = h; o.yaw = rng.frand() * PI_F
        o.r = when (kind) {
            OB_PYRAMID -> s * 1.2f
            OB_BLOCK -> s * 1.25f
            else -> s * 1.3f
        }
    }

    private fun genWorld() {
        nobst = 0
        // ring of boundary pylons
        for (i in 0 until 40) {
            val a = i * (2 * PI_F / 40)
            addObst(OB_PYLON, sin(a) * (ARENA_R + 9), cos(a) * (ARENA_R + 9), 1.2f, 12.0f)
        }
        val want = 36
        var tries = 0
        while (nobst < 40 + want && tries++ < 3000) {
            val a = rng.frand() * 2 * PI_F
            val r = 32 + sqrt(rng.frand()) * (ARENA_R - 55)
            val x = sin(a) * r
            val z = cos(a) * r
            val roll = rng.frand()
            val s: Float
            val h: Float
            val kind: Int
            if (roll < 0.45f) { kind = OB_PYRAMID; s = 4.0f + rng.frand() * 5.5f; h = s * 1.6f }
            else if (roll < 0.8f) { kind = OB_BLOCK; s = 2.6f + rng.frand() * 3.4f; h = s * (1.2f + rng.frand() * 1.4f) }
            else { kind = OB_OBELISK; s = 1.0f + rng.frand() * 0.5f; h = s * 10.0f }
            var ok = true
            var i = 40
            while (i < nobst && ok) {
                if (dist2d(x, z, obst[i].x, obst[i].z) < obst[i].r + s * 1.3f + 16) ok = false
                i++
            }
            if (ok) addObst(kind, x, z, s, h)
        }
        // a few clusters make good cover: a small block or obelisk next to some pyramids
        val base = nobst
        var i = 40
        val o = Obst()
        while (i < base && nobst < MAX_OBST) {
            o.copyFrom(obst[i])
            i += 4
            if (o.kind != OB_PYRAMID) continue
            val a = rng.frand() * 2 * PI_F
            val d = o.r + 7
            val x = o.x + sin(a) * d
            val z = o.z + cos(a) * d
            if (!pointBlocked(x, z, 6f) && x * x + z * z > 30 * 30) addObst(OB_BLOCK, x, z, 2.2f, 3.0f)
        }
        // panorama
        for (p in peaks) {
            p.a = rng.frand() * 2 * PI_F
            p.w = 0.10f + rng.frand() * 0.22f
            p.h = 0.035f + rng.frand() * 0.10f
        }
        peaks[0].a = 0.6f; peaks[0].w = 0.34f; peaks[0].h = 0.16f // the volcano
        for (k in 0 until NSTAR) {
            starA[k] = rng.frand() * 2 * PI_F
            starE[k] = 0.08f + rng.frand() * 0.5f
        }
        for (l in lava) { l.a = 0f; l.e = 0f; l.va = 0f; l.ve = 0f; l.life = 0f }
    }

    // ---------------------------------------------------------------- effects
    private fun spark(x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float, life: Float, col: Int) {
        for (k in 0 until MAX_SPARK) {
            val s = sparks[(sparkNext + k) % MAX_SPARK]
            if (s.life > 0) continue
            s.x = x; s.y = y; s.z = z; s.vx = vx; s.vy = vy; s.vz = vz
            s.life = life; s.max = life; s.col = col
            sparkNext = (sparkNext + k + 1) % MAX_SPARK
            return
        }
    }

    private fun debris(x: Float, y: Float, z: Float, vx: Float, vy: Float, vz: Float, m: Mesh, scale: Float, col: Int, life: Float) {
        for (d in debris) {
            if (d.live) continue
            d.live = true; d.px = x; d.py = y; d.pz = z; d.vx = vx; d.vy = vy; d.vz = vz
            d.m = m; d.scale = scale; d.col = col; d.life = life
            for (k in 0 until 3) { d.a[k] = rng.frand() * 6.28f; d.w[k] = rng.frand2() * 7 }
            return
        }
    }

    private fun ring(x: Float, z: Float, col: Int) {
        for (r in rings) {
            if (r.live) continue
            r.live = true; r.x = x; r.z = z; r.r = 1f; r.life = 1.0f; r.col = col
            return
        }
    }

    private fun explode(x: Float, y: Float, z: Float, size: Float, col: Int) {
        val hot = rgb(255, 230, 120)
        val mid = rgb(255, 140, 30)
        for (i in 0 until (70 * size).toInt()) {
            var vx = rng.frand2(); var vy = rng.frand() * 1.2f; var vz = rng.frand2()
            val l = sqrt(vx * vx + vy * vy + vz * vz)
            if (l > 1e-9f) { vx /= l; vy /= l; vz /= l }
            val sp = 6 + rng.frand() * 22 * size
            spark(x, y, z, vx * sp, vy * sp, vz * sp, 0.5f + rng.frand() * 1.1f, if (i % 3 == 0) col else if (i % 3 == 1) hot else mid)
        }
        for (i in 0 until (6 * size).toInt()) {
            val px = x + rng.frand2(); val pz = z + rng.frand2()
            val vx = rng.frand2() * 12; val vy = 7 + rng.frand() * 12; val vz = rng.frand2() * 12
            debris(px, y, pz, vx, vy, vz, mShard[i % 3], 0.8f + rng.frand(), col, 2.5f + rng.frand() * 2)
        }
        ring(x, z, mid)
        val d = dist2d(x, z, pl.x, pl.z)
        if (d < 80) pl.shake = max(pl.shake, 0.5f * (1 - d / 80))
        if (d < 120) flash = max(flash, 0.6f * (1 - d / 120))
        sfx(SFX_BOOM)
    }

    private fun message(m: String, t: Float) {
        msg = m
        msgT = t
    }

    private fun addScore(pts: Int) {
        if (demo) return
        pl.score += pts
        if (pl.score >= pl.nextLife) {
            pl.nextLife += 25000
            if (pl.lives < 6) { pl.lives++; message("BONUS TANK", 2.0f) }
        }
    }

    private fun killEnemy(i: Int, byPlayer: Boolean) {
        val e = en[i]
        if (!e.alive) return
        e.alive = false
        val col = if (e.kind == EK_SEEKER) cSeek else if (e.kind == EK_STINGER) cSting else cEdge
        explode(e.x, 1.2f, e.z, if (e.kind == EK_SEEKER) 0.8f else 1.3f, col)
        if (e.kind == EK_HAMMER) {
            debris(e.x, 1.3f, e.z, rng.frand2() * 5, 16 + rng.frand() * 6, rng.frand2() * 5, mTurret, 1.0f, col, 5.0f)
            debris(e.x, 1.4f, e.z, rng.frand2() * 9, 12f, rng.frand2() * 9, mBarrel, 1.0f, col, 5.0f)
            debris(e.x - 1.8f, 0.4f, e.z, -6 + rng.frand2() * 3, 6f, rng.frand2() * 4, mTrackL, 1.0f, col, 4.0f)
            debris(e.x + 1.8f, 0.4f, e.z, 6 + rng.frand2() * 3, 6f, rng.frand2() * 4, mTrackR, 1.0f, col, 4.0f)
        } else if (e.kind == EK_STINGER) {
            debris(e.x, 1.4f, e.z, rng.frand2() * 5, 15f, rng.frand2() * 5, mStingTur, 1.0f, col, 5.0f)
            debris(e.x, 0.6f, e.z, rng.frand2() * 4, 8f, rng.frand2() * 4, mSting, 0.8f, col, 3.5f)
        }
        if (byPlayer) {
            addScore(KINDS[e.kind].score)
            kills[e.kind]++
            log("t=${fmt(time, 1)} wave=$wave kill kind=${e.kind} state=${e.state} dist=${fmt(dist2d(e.x, e.z, pl.x, pl.z), 0)} score=${pl.score}")
        }
    }

    private fun playerHit(dmg: Float) {
        if (!pl.alive || demo) return
        pl.armor -= dmg
        ehits++
        pl.hitT = 0f
        pl.shake = 0.8f
        flash = 0.4f
        sfx(SFX_HIT)
        log("t=${fmt(time, 1)} player hit armor=${fmt(pl.armor, 0)}")
        if (pl.armor <= 0) playerDie() else platform.haptic(HAPTIC_HIT)
    }

    internal fun enemyFired(idx: Int) {
        eshots++
        sfx(SFX_ESHOT)
    }

    internal fun seekerBlast(idx: Int) {
        val e = en[idx]
        val d = dist2d(e.x, e.z, pl.x, pl.z)
        killEnemy(idx, false)
        if (d < 9) playerHit(min(45.0f, 30.0f + 3.0f * (wave - 1)))
    }

    private fun genCracks() {
        ncrack = 0
        val gw = screen.w
        val gh = screen.h
        val ox = gw / 2 + (rng.frand2() * 90).toInt()
        val oy = gh / 2 + (rng.frand2() * 60).toInt()
        for (b in 0 until 9) {
            if (ncrack >= MAX_CRACK) break
            var a = b * (2 * PI_F / 9) + rng.frand2() * 0.3f
            var x = ox.toFloat()
            var y = oy.toFloat()
            for (seg in 0 until 12) {
                if (ncrack >= MAX_CRACK) break
                val len = 14 + rng.frand() * 30
                a += rng.frand2() * 0.5f
                val nx = x + sin(a) * len
                val ny = y + cos(a) * len
                cracks[ncrack++].apply { x0 = x; y0 = y; x1 = nx; y1 = ny }
                if (rng.frand() < 0.25f && ncrack < MAX_CRACK) {
                    val ba = a + (if (rng.frand() < 0.5f) 0.8f else -0.8f)
                    val bl = 10 + rng.frand() * 25
                    cracks[ncrack++].apply { x0 = nx; y0 = ny; x1 = nx + sin(ba) * bl; y1 = ny + cos(ba) * bl }
                }
                x = nx; y = ny
                if (x < -10 || y < -10 || x > gw + 10 || y > gh + 10) break
            }
        }
    }

    private fun playerDie() {
        pl.alive = false
        pl.deadT = 0f
        pl.lives--
        pl.spd = 0f
        genCracks()
        for (i in 0 until 60)
            spark(pl.x + sin(pl.yaw) * 3, 1.5f, pl.z + cos(pl.yaw) * 3, rng.frand2() * 15, rng.frand() * 15, rng.frand2() * 15, 1.0f, rgb(255, 200, 80))
        sfx(SFX_BOOM)
        platform.haptic(HAPTIC_DEATH)
        log("t=${fmt(time, 1)} wave=$wave player destroyed lives=${pl.lives}")
    }

    // ---------------------------------------------------------------- waves
    private fun startWave(w: Int) {
        wave = w
        skill = skillForWave(w, config.dumbAi)
        waveLeft = 2 + w + w / 2
        maxSim = w / 3 + 1 // 1 at once in waves 1-2, 2 in 3-5, 3 in 6-8, then 4
        if (maxSim > 4) maxSim = 4
        spawnT = 1.5f
        message("WAVE $w", 2.5f)
        if (!demo) log("t=${fmt(time, 1)} wave $w: $waveLeft enemies, $maxSim at once")
    }

    private fun aliveEnemies(): Int = en.count { it.alive }

    private fun spawnEnemy() {
        var slot = -1
        for (i in 0 until MAX_EN) if (!en[i].alive) { slot = i; break }
        if (slot < 0) return
        var kind = EK_HAMMER
        val r = rng.frand()
        if (wave >= 4 && r < 0.22f) kind = EK_SEEKER
        else if (wave >= 2 && r < 0.22f + 0.25f + 0.03f * wave) kind = EK_STINGER
        for (t in 0 until 60) {
            // prefer the flanks and rear: out of the player's view
            val a = pl.yaw + PI_F + rng.frand2() * (if (t < 30) 1.9f else PI_F)
            val d = if (kind == EK_SEEKER) 170 + rng.frand() * 60 else 120 + rng.frand() * 110
            val x = pl.x + sin(a) * d
            val z = pl.z + cos(a) * d
            if (x * x + z * z > (ARENA_R - 20) * (ARENA_R - 20)) continue
            if (pointBlocked(x, z, 6f)) continue
            val e = en[slot]
            e.reset()
            e.alive = true; e.kind = kind; e.x = x; e.z = z; e.y = if (kind == EK_SEEKER) 2f else 0f
            e.yaw = bearing(x, z, pl.x, pl.z); e.tyaw = e.yaw
            e.reload = (if (wave <= 2) 3.0f else 1.5f) + rng.frand() * 1.5f // early waves: time to react
            e.aimOff = rng.frand2() * skill.aimErr
            e.lastShell = -1
            e.orbit = if (rng.frand() < 0.5f) 1.0f else -1.0f
            e.role = ROLE_ANCHOR
            e.state = -1
            aiSetState(e, if (kind == EK_SEEKER) AS_ENGAGE else AS_SPAWN)
            if (kind == EK_SEEKER) message("MISSILE APPROACHING", 2.0f)
            waveLeft--
            return
        }
    }

    private fun newGame(demo: Boolean) {
        this.demo = demo
        en.forEach { it.reset() }
        shell.forEach { it.reset() }
        sparks.forEach { it.life = 0f }
        debris.forEach { it.live = false }
        rings.forEach { it.live = false }
        aiStats.fill(0)
        kills.fill(0)
        genWorld()
        pl.reset()
        pl.alive = true
        pl.armor = 100f
        pl.lives = 3
        pl.nextLife = 25000
        pl.hitT = 99f
        time = 0f
        clearT = 0f
        startWave(if (demo) 3 else 1)
    }

    // ---------------------------------------------------------------- simulation
    private fun updateShells(dt: Float) {
        for (s in shell) {
            if (!s.live) continue
            s.x += s.vx * dt
            s.z += s.vz * dt
            s.life -= dt
            if (s.life <= 0 || s.x * s.x + s.z * s.z > (ARENA_R + 12) * (ARENA_R + 12)) { s.live = false; continue }
            var hit = false
            var k = 0
            while (k < nobst && !hit) {
                val o = obst[k++]
                val r = obstRAt(o, s.y)
                if (r <= 0) continue
                val dx = s.x - o.x
                val dz = s.z - o.z
                if (dx * dx + dz * dz < r * r) hit = true
            }
            if (hit) {
                for (j in 0 until 14)
                    spark(s.x, s.y, s.z, -s.vx * 0.05f + rng.frand2() * 8, rng.frand() * 9, -s.vz * 0.05f + rng.frand2() * 8, 0.4f + rng.frand() * 0.4f,
                        if (s.owner < 0) cShellP else cShellE)
                s.live = false
                continue
            }
            for (j in 0 until MAX_EN) {
                val e = en[j]
                if (!e.alive || j == s.owner || e.state == AS_SPAWN) continue
                if (enemyHitTest(e, s.x, s.y, s.z)) {
                    if (s.owner >= 0 && !demo) log("t=${fmt(time, 1)} friendly fire ${s.owner} -> $j")
                    killEnemy(j, s.owner < 0)
                    s.live = false
                    break
                }
            }
            if (!s.live) continue
            if (s.owner >= 0 && pl.alive && dist2d(s.x, s.z, pl.x, pl.z) < PLAYER_R) {
                // 20 per hit in wave 1 (5 hits to die), up to 34 (3 hits) from wave 8
                playerHit(min(34.0f, 20.0f + 2.0f * (wave - 1)))
                for (j in 0 until 20) spark(s.x, s.y, s.z, rng.frand2() * 10, rng.frand() * 8, rng.frand2() * 10, 0.5f, cShellE)
                s.live = false
            }
        }
    }

    private fun updateEffects(dt: Float) {
        for (s in sparks) {
            if (s.life <= 0) continue
            s.life -= dt
            s.vy -= 18 * dt
            s.x += s.vx * dt; s.y += s.vy * dt; s.z += s.vz * dt
            if (s.y < 0.05f) { s.y = 0.05f; s.vy = -s.vy * 0.3f; s.vx *= 0.6f; s.vz *= 0.6f }
        }
        for (d in debris) {
            if (!d.live) continue
            d.life -= dt
            if (d.life <= 0) { d.live = false; continue }
            d.vy -= 22 * dt
            d.px += d.vx * dt; d.py += d.vy * dt; d.pz += d.vz * dt
            for (k in 0 until 3) d.a[k] += d.w[k] * dt
            if (d.py < 0.3f) {
                d.py = 0.3f; d.vy = -d.vy * 0.35f; d.vx *= 0.6f; d.vz *= 0.6f
                for (k in 0 until 3) d.w[k] *= 0.6f
            }
            if (d.life < 1.0f && rng.frand() < 0.3f) spark(d.px, d.py, d.pz, rng.frand2(), 3 + rng.frand() * 3, rng.frand2(), 0.6f, rgb(90, 90, 90)) // smoke
        }
        for (r in rings) {
            if (!r.live) continue
            r.life -= dt * 1.1f
            r.r += dt * 32
            if (r.life <= 0) r.live = false
        }
        // volcano
        for (l in lava) {
            if (l.life > 0) {
                l.life -= dt
                l.ve -= 0.05f * dt
                l.a += l.va * dt
                l.e += l.ve * dt
                if (l.e < peaks[0].h * 0.7f) l.life = 0f
            } else if (rng.frand() < dt * 3) {
                l.a = peaks[0].a + rng.frand2() * 0.01f
                l.e = peaks[0].h * 0.93f
                l.va = rng.frand2() * 0.03f
                l.ve = 0.03f + rng.frand() * 0.04f
                l.life = 2.5f
            }
        }
        flash = max(0.0f, flash - dt * 2.5f)
        for (e in en) {
            if (!e.alive) continue
            if (e.kind == EK_SEEKER) { // exhaust
                val tx = e.x - sin(e.yaw) * 2.4f
                val tz = e.z - cos(e.yaw) * 2.4f
                for (k in 0 until 2) spark(tx, e.y, tz, rng.frand2() * 2, rng.frand() * 2, rng.frand2() * 2, 0.35f, rgb(255, 160, 40))
            } else if (e.recoil > 0.7f) { // muzzle flash
                val mx = e.x + sin(e.tyaw) * 4.6f
                val mz = e.z + cos(e.tyaw) * 4.6f
                for (k in 0 until 4)
                    spark(mx, 1.75f, mz, sin(e.tyaw) * 8 + rng.frand2() * 4, rng.frand() * 3, cos(e.tyaw) * 8 + rng.frand2() * 4, 0.2f, rgb(255, 220, 120))
            }
        }
    }

    private fun updatePlayer(dt: Float, buttons: Int) {
        val p = pl
        p.reload -= dt
        p.recoil = max(0.0f, p.recoil - dt * 3)
        p.shake = max(0.0f, p.shake - dt * 1.5f)
        p.hitT += dt
        p.bumpT -= dt
        if (!p.alive) {
            p.deadT += dt
            return
        }
        if (p.hitT > 3 && p.armor < 100) p.armor = min(100.0f, p.armor + dt * 6)
        var thr = 0f
        var turn = 0f
        var fire: Boolean
        if (demo || config.autoplay) {
            autopilot(dt, ap)
            thr = ap.thr; turn = ap.turn; fire = ap.fire
        } else {
            if (buttons and Btn.UP != 0) thr += 1
            if (buttons and Btn.DOWN != 0) thr -= 1
            if (buttons and Btn.RIGHT != 0) turn += 1
            if (buttons and Btn.LEFT != 0) turn -= 1
            val ly = if (abs(input.padLY) >= abs(input.dragLY)) input.padLY else input.dragLY
            val lx = if (abs(input.padLX) >= abs(input.dragLX)) input.padLX else input.dragLX
            if (abs(ly) > 60) thr = -ly / 512.0f
            if (abs(lx) > 60) turn = lx / 512.0f
            fire = (buttons and (Btn.A or Btn.B)) != 0
            if (input.touch) fire = true
        }
        val px = p.x
        val pz = p.z
        playerBody.x = p.x; playerBody.z = p.z; playerBody.yaw = p.yaw; playerBody.spd = p.spd
        val blocked = moveBody(playerBody, clampf(thr, -1f, 1f), turn, 15.0f, 8.0f, 1.35f, PLAYER_R, dt, -1)
        p.x = playerBody.x; p.z = playerBody.z; p.yaw = playerBody.yaw; p.spd = playerBody.spd
        p.vx = (p.x - px) / dt
        p.vz = (p.z - pz) / dt
        if (blocked && abs(p.spd) > 4 && p.bumpT <= 0) {
            p.bumpT = 0.6f
            p.shake = max(p.shake, 0.25f)
            p.spd *= 0.3f
            sfx(SFX_BUMP)
            if (!demo) message("MOVEMENT BLOCKED", 1.0f)
        }
        if (fire && p.reload <= 0) {
            var live = 0
            for (s in shell) if (s.live && s.owner == -1) live++
            if (live < 2) {
                fireShell(p.x, p.z, 1.45f, p.yaw, -1, PLAYER_SHELL_SPEED)
                p.reload = 0.75f
                pshots++
                p.recoil = 1.0f
                sfx(SFX_SHOT)
                if (!demo) platform.haptic(HAPTIC_FIRE)
            }
        }
    }

    private fun sim(dt: Float, buttons: Int) {
        time += dt
        updatePlayer(dt, buttons)
        if (pl.alive) aiUpdate(dt)
        updateShells(dt)
        updateEffects(dt)
        if (msgT > 0) msgT -= dt
        if (modeT > 0) modeT -= dt

        // radar sweep + blips
        sweepPrev = sweep
        sweep = (sweep + dt * 2.4f) % (2 * PI_F)
        for (e in en) {
            if (!e.alive) continue
            val rel = wrapPi(bearing(pl.x, pl.z, e.x, e.z) - pl.yaw)
            val ra = if (rel < 0) rel + 2 * PI_F else rel
            val crossed = if (sweep >= sweepPrev) (ra >= sweepPrev && ra < sweep) else (ra >= sweepPrev || ra < sweep)
            val d = dist2d(pl.x, pl.z, e.x, e.z)
            if (crossed && d < 300) {
                e.blip = 1f
                e.blipX = sin(rel) * d
                e.blipY = cos(rel) * d
                if (state == GS_PLAY) sfx(SFX_PING)
            }
        }

        // player death -> respawn or game over
        if (!pl.alive && pl.deadT > 3.2f) {
            if (pl.lives > 0) {
                pl.alive = true
                pl.armor = 100f
                pl.hitT = 99f
                // clear the field; the enemies come back from the edges
                for (e in en) if (e.alive) { e.alive = false; waveLeft++ }
                for (s in shell) s.live = false
                spawnT = 2.0f
                message("READY", 1.5f)
            } else if (state == GS_PLAY) {
                state = GS_GAMEOVER
                stateT = 0f
                log("GAME OVER score=${pl.score} wave=$wave kills: hammer=${kills[0]} stinger=${kills[1]} seeker=${kills[2]}")
                if (pl.score > hiScore) {
                    hiScore = pl.score
                    if (!config.autoplay) platform.writeInt("hiscore", hiScore)
                }
            }
        }

        // spawning and wave progress
        if (pl.alive) {
            spawnT -= dt
            val alive = aliveEnemies()
            if (waveLeft > 0 && alive < maxSim && spawnT <= 0) {
                spawnEnemy()
                spawnT = 2.5f + rng.frand() * 2.0f
            }
            if (waveLeft <= 0 && alive == 0) {
                if (clearT <= 0) {
                    clearT = 3.0f
                    addScore(500 * wave)
                    message("WAVE CLEARED", 2.8f)
                    sfx(SFX_WAVE)
                    if (!demo) log("t=${fmt(time, 1)} wave $wave cleared score=${pl.score}")
                }
                clearT -= dt
                if (clearT <= 0) {
                    pl.armor = 100f
                    startWave(if (demo && wave >= 6) 3 else wave + 1)
                }
            }
        }
    }

    // ---------------------------------------------------------------- rendering
    private fun peakH(a: Float): Float {
        var h = 0f
        for (i in 0 until NPEAK) {
            val p = peaks[i]
            val d = abs(wrapPi(a - p.a))
            if (d >= p.w) continue
            var v = p.h * (1 - d / p.w)
            if (i == 0) v = min(v, p.h * 0.93f) // volcano crater
            if (v > h) h = v
        }
        return h
    }

    private var angOk = false
    private fun angToX(a: Float): Float {
        val d = wrapPi(a - scene.yaw)
        angOk = abs(d) < 1.2f
        return scene.cx + scene.f * kotlin.math.tan(d)
    }

    private val skyTop = rgb(0, 0, 6)
    private val polyXY = FloatArray(2 * 64)

    private fun skyAt(hz: Float, y: Float, top: Int, hzc: Int): Int =
        mixc(top, hzc, clampf(256 - (hz - y) / scene.unit * 2.2f, 0f, 256f).toInt())

    private fun drawBackground() {
        val u = scene.unit
        val w = scene.w
        val h = scene.h
        val hz = scene.horizon
        var skyHz = rgb(0, 34, 26)
        var gndHz = rgb(0, 20, 8)
        var gndNear = rgb(0, 6, 2)
        if (renderMode == 1) { skyHz = rgb(0, 12, 8); gndHz = rgb(0, 6, 2); gndNear = BLACK }
        // sky: flat at the top, then a gradient over the last 116 px above the horizon
        val g0 = hz - 116.4f * u
        if (g0 > 0) list.rect(0f, 0f, w, min(g0, h), skyTop)
        if (hz > 0 && g0 < h) list.vgradient(g0, hz, skyTop, skyHz)
        // ground: gradient over 128 px below the horizon, then flat
        val g1 = hz + 128f * u
        if (hz < h) list.vgradient(hz, g1, gndHz, gndNear)
        if (g1 < h) list.rect(0f, max(g1, 0f), w, h - max(g1, 0f), gndNear)
        // stars
        for (i in 0 until NSTAR) {
            val x = angToX(starA[i])
            val y = hz - scene.f * starE[i]
            if (!angOk || x < 0 || x >= w || y < 0 || y >= h) continue
            list.rect(x, y, u, u, if (i and 3 != 0) rgb(120, 150, 130) else rgb(220, 255, 230))
        }
        // crescent moon
        run {
            val x = angToX(2.4f)
            val y = hz - scene.f * 0.34f
            if (angOk && x > -30 * u && x < w + 30 * u) {
                list.circle(x, y, 15.5f * u, rgb(190, 255, 200))
                val yy = y - 4 * u // carve the crescent with the sky colour of that height
                list.circle(x + 7 * u, yy, 14.5f * u, skyAt(hz, yy, skyTop, skyHz))
            }
        }
        // mountain silhouettes
        val lim = kotlin.math.atan((max(scene.cx, w - scene.cx) + 4) / scene.f)
        val fill = if (renderMode == 1) BLACK else cMtn
        for (i in 0 until NPEAK) {
            val p = peaks[i]
            val dc = wrapPi(p.a - scene.yaw)
            if (abs(dc) > lim + p.w) continue
            val a0 = max(dc - p.w, -lim)
            val a1 = min(dc + p.w, lim)
            if (a1 <= a0) continue
            val steps = 24
            var n = 0
            polyXY[n * 2] = scene.cx + scene.f * kotlin.math.tan(a0); polyXY[n * 2 + 1] = hz; n++
            for (k in 0..steps) {
                val a = a0 + (a1 - a0) * k / steps
                var v = p.h * (1 - abs(a - dc) / p.w)
                if (i == 0) v = min(v, p.h * 0.93f)
                polyXY[n * 2] = scene.cx + scene.f * kotlin.math.tan(a)
                polyXY[n * 2 + 1] = hz - scene.f * v
                n++
            }
            polyXY[n * 2] = scene.cx + scene.f * kotlin.math.tan(a1); polyXY[n * 2 + 1] = hz; n++
            list.poly(polyXY, n, fill)
        }
        // mountain edges, wireframe style (every peak, even the ones behind).
        // Each edge is clipped in angle space to the visible range before projecting.
        for (i in 0 until NPEAK) {
            val p = peaks[i]
            val dc = wrapPi(p.a - scene.yaw)
            if (abs(dc) > lim + p.w) continue
            val c = if (i == 0) rgb(60, 200, 90) else cMtnEdge
            val n: Int
            if (i == 0) {
                val t = 0.93f // crater rim
                pa[0] = dc - p.w; ph[0] = 0f
                pa[1] = dc - p.w * (1 - t); ph[1] = p.h * t
                pa[2] = dc + p.w * (1 - t); ph[2] = p.h * t
                pa[3] = dc + p.w; ph[3] = 0f
                n = 4
            } else {
                pa[0] = dc - p.w; ph[0] = 0f
                pa[1] = dc; ph[1] = p.h
                pa[2] = dc + p.w; ph[2] = 0f
                n = 3
            }
            for (k in 0 until n - 1) {
                var a0 = pa[k]; var h0 = ph[k]; var a1 = pa[k + 1]; var h1 = ph[k + 1]
                if (a1 < -lim || a0 > lim) continue
                if (a0 < -lim) { h0 += (h1 - h0) * (-lim - a0) / (a1 - a0); a0 = -lim }
                if (a1 > lim) { h1 = h0 + (h1 - h0) * (lim - a0) / (a1 - a0); a1 = lim }
                list.line(scene.cx + scene.f * kotlin.math.tan(a0), hz - scene.f * h0,
                    scene.cx + scene.f * kotlin.math.tan(a1), hz - scene.f * h1, c, scene.lineWidth)
            }
        }
        // lava from the volcano
        for (l in lava) {
            if (l.life <= 0) continue
            val x = angToX(l.a)
            val y = hz - scene.f * l.e
            if (!angOk) continue
            list.rect(x, y, 2 * u, 2 * u, mixc(rgb(255, 80, 0), rgb(255, 230, 90), (l.life * 100).toInt()))
        }
        // hit / explosion flash over the background
        val fl = (flash * 200).toInt()
        if (fl > 0) list.rect(0f, 0f, w, h, withAlpha(rgb(255, 170, 60), fl / 3))
        // horizon line
        if (hz >= 0 && hz < h) list.line(0f, hz, w, hz, cMtnEdge, scene.lineWidth)
    }

    private val pa = FloatArray(4)
    private val ph = FloatArray(4)

    private fun drawGrid() {
        val s = 30f
        val r = 240f
        val x0 = floor((pl.x - r) / s) * s
        val z0 = floor((pl.z - r) / s) * s
        var gx = x0
        while (gx <= pl.x + r) { scene.lineWorldFog(gx, 0f, pl.z - r, gx, 0f, pl.z + r, cGrid, 12); gx += s }
        var gz = z0
        while (gz <= pl.z + r) { scene.lineWorldFog(pl.x - r, 0f, gz, pl.x + r, 0f, gz, cGrid, 12); gz += s }
    }

    private fun drawRings() {
        for (r in rings) {
            if (!r.live) continue
            val c = shade(r.col, (r.life * 256).toInt())
            var px = r.x + r.r
            var pz = r.z
            for (k in 1..24) {
                val a = k * (2 * PI_F / 24)
                val cx = r.x + cos(a) * r.r
                val cz = r.z + sin(a) * r.r
                scene.lineWorldFog(px, 0.15f, pz, cx, 0.15f, cz, c, 1)
                px = cx; pz = cz
            }
        }
    }

    private fun queueObstacles() {
        val fe = scene.fogEnd
        for (i in 0 until nobst) {
            val o = obst[i]
            val dx = o.x - scene.camX
            val dz = o.z - scene.camZ
            if (dx * dx + dz * dz > fe * fe) continue
            rot.setYaw(o.yaw)
            when (o.kind) {
                OB_PYRAMID -> scene.mesh(mPyr, o.x, 0f, o.z, rot, o.s, cObEdge, cObFace, 0)
                OB_BLOCK -> { // non-uniform height: scale the y column
                    rot.scaleY(o.h / (2 * o.s))
                    scene.mesh(mBlock, o.x, 0f, o.z, rot, o.s, cObEdge, cObFace, 0)
                }
                OB_OBELISK -> scene.mesh(mObelisk, o.x, 0f, o.z, rot, o.s, cObEdge, cObFace, 0)
                OB_PYLON -> scene.mesh(mObelisk, o.x, 0f, o.z, rot, o.s, cPylonEdge, cPylonFace, 0)
            }
        }
    }

    private fun queueEnemies() {
        for (e in en) {
            if (!e.alive) continue
            var flags = 0
            var edge = if (e.kind == EK_SEEKER) cSeek else if (e.kind == EK_STINGER) cSting else cEdge
            val face = shade(edge, if (renderMode == 2) 150 else 95)
            if (e.state == AS_SPAWN) { // materialising: flickering wireframe
                if (rng.frand() < 0.35f) continue
                flags = Scene3D.MESH_WIRE
                edge = mixc(WHITE, edge, (e.stateT * 190).toInt())
            }
            val depth = scene.distTo(e.x, e.y + 1f, e.z)
            if (e.kind == EK_SEEKER) {
                rot.setYpr(e.yaw, 0f, e.age * 7)
                scene.mesh(mSeeker, e.x, e.y, e.z, rot, 1.0f, edge, face, flags, depth, 0)
                continue
            }
            rot.setYaw(e.yaw)
            rot2.setYaw(e.tyaw)
            if (e.kind == EK_HAMMER) {
                // far track, hull, near track, turret, barrel
                val lx = e.x + rot.mulX(-1.85f, 0f, 0f); val lz = e.z + rot.mulZ(-1.85f, 0f, 0f)
                val rx = e.x + rot.mulX(1.85f, 0f, 0f); val rz = e.z + rot.mulZ(1.85f, 0f, 0f)
                val leftFar = scene.distTo(lx, 0.5f, lz) > scene.distTo(rx, 0.5f, rz)
                scene.mesh(mTrackL, e.x, e.y, e.z, rot, 1f, edge, face, flags, depth, if (leftFar) 0 else 2)
                scene.mesh(mTrackR, e.x, e.y, e.z, rot, 1f, edge, face, flags, depth, if (leftFar) 2 else 0)
                scene.mesh(mHull, e.x, e.y, e.z, rot, 1f, edge, face, flags, depth, 1)
                val tpx = e.x + rot.mulX(0f, 0f, -0.4f)
                val tpz = e.z + rot.mulZ(0f, 0f, -0.4f)
                scene.mesh(mTurret, tpx, e.y, tpz, rot2, 1f, edge, face, flags, depth, 3)
                val bpx = tpx + rot2.mulX(0f, 0f, -e.recoil * 0.8f)
                val bpz = tpz + rot2.mulZ(0f, 0f, -e.recoil * 0.8f)
                scene.mesh(mBarrel, bpx, e.y, bpz, rot2, 1f, edge, face, flags, depth, 4)
            } else {
                scene.mesh(mSting, e.x, e.y, e.z, rot, 1f, edge, face, flags, depth, 0)
                scene.mesh(mStingTur, e.x, e.y, e.z, rot2, 1f, edge, face, flags, depth, 1)
            }
        }
    }

    private fun queueEffects() {
        for (s in shell) {
            if (!s.live) continue
            val c = if (s.owner < 0) cShellP else cShellE
            val yaw = kotlin.math.atan2(s.vx, s.vz)
            rot.setYaw(yaw)
            scene.mesh(mShell, s.x, s.y, s.z, rot, 1.0f, c, shade(c, 160), 0)
            scene.line(s.x, s.y, s.z, s.x - s.vx * 0.06f, s.y, s.z - s.vz * 0.06f, shade(c, 160), true) // tracer
        }
        for (d in debris) {
            if (!d.live) continue
            val c = if (d.life < 1) shade(d.col, (d.life * 256).toInt()) else d.col
            rot.setYpr(d.a[0], d.a[1], d.a[2])
            scene.mesh(d.m!!, d.px, d.py, d.pz, rot, d.scale, c, shade(c, 70), 0)
        }
        for (s in sparks) {
            if (s.life <= 0) continue
            scene.toCam(s.x, s.y, s.z)
            if (scene.tz < Scene3D.NEAR_Z) continue
            val k = (256 * s.life / s.max).toInt()
            scene.dot(s.x, s.y, s.z, shade(s.col, 80 + k * 2 / 3), if (scene.tz < 25) 2f else 1.3f)
        }
    }

    private fun drawDeathOverlay() {
        val t = pl.deadT
        // static noise, then the cracked screen
        val n = ((9000 * max(0.0f, 1.0f - t * 0.6f)).toInt() + 600) / 3
        val gw = screen.w
        val gh = screen.h
        for (i in 0 until n) {
            val r = rng.next()
            val x = (r.toUInt() % gw.toUInt()).toInt()
            val y = ((r ushr 12).toUInt() % gh.toUInt()).toInt()
            val v = (r ushr 24) and 255
            screen.fillRect(x.toFloat(), y.toFloat(), 1.7f, 1.7f, rgb(v / 2, v, v / 2))
        }
        val cc = rgb(200, 255, 210)
        for (i in 0 until ncrack) {
            val c = cracks[i]
            screen.line(c.x0, c.y0, c.x1, c.y1, cc)
            screen.line(c.x0 + 1, c.y0, c.x1 + 1, c.y1, shade(cc, 120))
        }
    }

    private fun renderWorld() {
        val p = pl
        val sh = p.shake
        val ox = if (sh > 0) rng.frand2() * sh * 6 else 0f
        val oy = if (sh > 0) rng.frand2() * sh * 5 else 0f
        val pitch = -p.recoil * 0.035f + (if (p.alive) 0f else min(0.25f, p.deadT * 0.2f))
        val bob = sin(time * 9.0f) * abs(p.spd) * 0.004f
        scene.camera(p.x, 2.3f + bob, p.z, p.yaw, pitch, ox, oy)
        scene.trisDrawn = 0
        scene.linesDrawn = 0
        drawBackground()
        drawGrid()
        drawRings()
        scene.beginQueue()
        queueObstacles()
        queueEnemies()
        queueEffects()
        scene.flush()
        if (!p.alive) drawDeathOverlay()
    }

    // ---------------------------------------------------------------- HUD (the original e32 calls, in its pixel units)
    private fun drawRadar() {
        val s = screen
        val cx = (s.w / 2).toFloat()
        val cy = 40f
        val r = 32f
        val range = 300f
        s.fillCircle(cx, cy, r, rgb(0, 18, 8))
        s.circle(cx, cy, r, cHud)
        s.circle(cx, cy, r / 2, cHudDim)
        // view cone
        val half = kotlin.math.atan((scene.w * 0.5f) / scene.f)
        s.line(cx, cy, cx + (sin(-half) * r).toInt(), cy - (cos(-half) * r).toInt(), cHudDim)
        s.line(cx, cy, cx + (sin(half) * r).toInt(), cy - (cos(half) * r).toInt(), cHudDim)
        // obstacles in range
        for (i in 0 until nobst) {
            val o = obst[i]
            val dx = o.x - pl.x
            val dz = o.z - pl.z
            val d2 = dx * dx + dz * dz
            if (d2 > range * range) continue
            val rel = wrapPi(kotlin.math.atan2(dx, dz) - pl.yaw)
            val d = sqrt(d2) / range * r
            s.pixel(cx + (sin(rel) * d).toInt(), cy - (cos(rel) * d).toInt(), if (o.kind == OB_PYLON) rgb(120, 40, 30) else cHudDim)
        }
        // sweep
        s.line(cx, cy, cx + (sin(sweep) * r).toInt(), cy - (cos(sweep) * r).toInt(), cHud)
        for (e in en) {
            if (!e.alive || e.blip <= 0.02f) continue
            val x = cx + (e.blipX / range * r).toInt()
            val y = cy - (e.blipY / range * r).toInt()
            val c = shade(if (e.kind == EK_SEEKER) rgb(255, 210, 40) else rgb(255, 60, 40), (e.blip * 256).toInt())
            s.fillRect(x - 1, y - 1, 3f, 3f, c)
        }
        s.fillRect(cx - 1, cy - 1, 3f, 3f, cHud)
    }

    private fun drawHeading() {
        val s = screen
        val cx = (s.w / 2).toFloat()
        val y = 78f
        val hd = pl.yaw * 180 / PI_F
        var d = -60
        while (d <= 60) {
            val deg = floor(hd / 5) * 5 + d
            val x = cx + ((deg - hd) * 1.6f).toInt()
            d += 5
            if (x < cx - 90 || x > cx + 90) continue
            val nd = ((deg.toInt() % 360) + 360) % 360
            val len = if (nd % 15 == 0) 5 else 2
            s.line(x, y, x, y + len, cHudDim)
            if (nd % 90 == 0) {
                val lab = when (nd) { 0 -> "N"; 90 -> "E"; 180 -> "S"; else -> "W" }
                s.text(x - 2, y + 7, lab, cHud, 1)
            }
        }
        s.line(cx, y - 3, cx, y + 6, cHud)
    }

    private fun lockedEnemy(): Int {
        for (i in 0 until MAX_EN) {
            val e = en[i]
            if (!e.alive || e.state == AS_SPAWN) continue
            val d = dist2d(pl.x, pl.z, e.x, e.z)
            if (d > SHELL_RANGE) continue
            val err = abs(wrapPi(bearing(pl.x, pl.z, e.x, e.z) - pl.yaw))
            if (err < kotlin.math.atan(KINDS[e.kind].r / max(d, 1.0f)) && losClear(pl.x, pl.z, e.x, e.z, 1.5f)) return i
        }
        return -1
    }

    private fun drawReticle(lock: Boolean) {
        val s = screen
        val cx = (scene.cx / scene.unit).toInt().toFloat()
        val cy = (scene.cy / scene.unit).toInt().toFloat()
        val c = if (lock) cWarn else cHud
        val w = if (lock) 34f else 40f
        val gap = if (lock) 26f else 32f
        s.line(cx, cy - gap - 34, cx, cy - gap, c)
        s.line(cx, cy + gap, cx, cy + gap + 34, c)
        s.line(cx - w, cy - gap, cx + w, cy - gap, c)
        s.line(cx - w, cy - gap, cx - w, cy - gap + 8, c)
        s.line(cx + w, cy - gap, cx + w, cy - gap + 8, c)
        s.line(cx - w, cy + gap, cx + w, cy + gap, c)
        s.line(cx - w, cy + gap, cx - w, cy + gap - 8, c)
        s.line(cx + w, cy + gap, cx + w, cy + gap - 8, c)
        if (lock) { s.line(cx - 6, cy, cx + 6, cy, c); s.line(cx, cy - 6, cx, cy + 6, c) }
    }

    private fun drawHud() {
        val s = screen
        val gw = s.w
        val gh = s.h
        s.text(8f, 6f, "SCORE ${pad(pl.score, 6)}", cHud, 1)
        s.text(8f, 17f, "WAVE $wave", cHudDim, 1)
        val hi = "HI ${pad(if (hiScore > pl.score) hiScore else pl.score, 6)}"
        s.text((gw - 8 - s.textWidth(hi, 1)).toFloat(), 6f, hi, cHud, 1)
        for (i in 0 until min(pl.lives, 6)) { // reserve tanks
            val x = (gw - 20 - i * 16).toFloat()
            val y = 19f
            s.rect(x, y + 3, 12f, 4f, cHudDim)
            s.rect(x + 3, y, 6f, 3f, cHudDim)
            s.line(x + 9, y + 1, x + 14, y + 1, cHudDim)
        }
        drawRadar()
        drawHeading()
        val lock = if (pl.alive) lockedEnemy() else -1
        if (pl.alive) drawReticle(lock >= 0)
        // armour + gun
        val by = (gh - 16).toFloat()
        s.text(8f, by, "ARMOR", cHudDim, 1)
        s.rect(42f, by - 1, 82f, 9f, cHudDim)
        val ac = if (pl.armor > 50) cHud else if (pl.armor > 25) YELLOW else cWarn
        s.fillRect(43f, by, (80 * max(0.0f, pl.armor) / 100).toInt().toFloat(), 7f, ac)
        val ready = pl.reload <= 0
        if (!config.touchUi) {
            s.text((gw - 98).toFloat(), by, if (ready) "GUN READY" else "LOADING", if (ready) cHud else cHudDim, 1)
            if (!ready) s.fillRect((gw - 98).toFloat(), by + 9, (54 * (1 - pl.reload / 0.75f)).toInt().toFloat(), 2f, cHudDim)
        }

        // warnings: the nearest threat, where it is
        if (pl.alive && state == GS_PLAY) {
            var warn: String? = null
            var bestd = 1e9f
            for (e in en) {
                if (!e.alive || e.state == AS_SPAWN) continue
                val d = dist2d(pl.x, pl.z, e.x, e.z)
                if (d > 200 || d > bestd) continue
                bestd = d
                val rel = wrapPi(bearing(pl.x, pl.z, e.x, e.z) - pl.yaw)
                warn = if (abs(rel) < 0.55f) (if (e.kind == EK_SEEKER) "MISSILE AHEAD" else "ENEMY IN RANGE")
                else if (abs(rel) > 2.4f) "ENEMY TO REAR"
                else if (rel < 0) "ENEMY TO LEFT" else "ENEMY TO RIGHT"
            }
            val blink = ((time * 4).toInt() and 1) == 0
            if (warn != null && blink && lock < 0) s.textC(98f, warn, cWarn, 1)
            if (lock >= 0) s.textC(98f, "TARGET LOCKED", cWarn, 1)
        }
        if (msgT > 0) s.textC((gh / 2 + 76).toFloat(), msg, cHud, 2)
        if (modeT > 0) s.textC((gh - 34).toFloat(), "STYLE: ${STYLE_NAMES[renderMode]}", cHud, 1)
        if (pl.alive && pl.hitT < 0.35f) { // hit: red frame
            s.rect(0f, 0f, gw.toFloat(), gh.toFloat(), cWarn)
            s.rect(1f, 1f, (gw - 2).toFloat(), (gh - 2).toFloat(), cWarn)
        }
        if (config.touchUi && state != GS_GAMEOVER) drawTouchControls(ready)
    }

    private fun drawTouchControls(ready: Boolean) {
        val s = screen
        val t = touchLayout
        // FIRE: fills up while loading
        val firing = input.held and (Btn.A or Btn.B) != 0
        s.fillCircle(t.fireX, t.fireY, t.fireR, withAlpha(rgb(0, 40, 16), if (firing) 200 else 120))
        if (!ready) s.fillCircle(t.fireX, t.fireY, t.fireR * (1 - pl.reload / 0.75f).coerceIn(0f, 1f), withAlpha(cHudDim, 110))
        s.circle(t.fireX, t.fireY, t.fireR, if (ready) cHud else cHudDim, if (firing) 2f else 1f)
        val label = if (ready) "FIRE" else "LOAD"
        s.text(t.fireX - s.textWidth(label, 2) / 2 + 1, t.fireY - 7, label, if (ready) cHud else cHudDim, 2)
        // pause and style
        s.fillCircle(t.pauseX, t.pauseY, t.btnR, withAlpha(rgb(0, 40, 16), 120))
        s.circle(t.pauseX, t.pauseY, t.btnR, cHudDim)
        s.fillRect(t.pauseX - 4, t.pauseY - 5, 3f, 11f, cHud)
        s.fillRect(t.pauseX + 2, t.pauseY - 5, 3f, 11f, cHud)
        s.fillCircle(t.styleX, t.styleY, t.btnR, withAlpha(rgb(0, 40, 16), 120))
        s.circle(t.styleX, t.styleY, t.btnR, cHudDim)
        s.text(t.styleX - 2, t.styleY - 3, "S", cHud, 1)
        // the drag gesture
        if (input.driveActive && state == GS_PLAY) {
            val r = t.dragFull
            s.circle(input.driveX0, input.driveY0, r, withAlpha(cHudDim, 160))
            var dx = input.driveX - input.driveX0
            var dy = input.driveY - input.driveY0
            val l = sqrt(dx * dx + dy * dy)
            if (l > r) { dx *= r / l; dy *= r / l }
            s.line(input.driveX0, input.driveY0, input.driveX0 + dx, input.driveY0 + dy, withAlpha(cHudDim, 200))
            s.fillCircle(input.driveX0 + dx, input.driveY0 + dy, 6f, withAlpha(cHud, 200))
        }
    }

    private fun drawTitle() {
        val s = screen
        val y = 44f
        val t = "IRON HORIZON"
        val w = s.textWidth(t, 5)
        s.text(((s.w - w) / 2 + 3).toFloat(), y + 3, t, rgb(0, 50, 20), 5)
        s.text(((s.w - w) / 2).toFloat(), y, t, rgb(90, 255, 120), 5)
        s.textC(y + 46, "A VECTOR TANK BATTLE", cHud, 1)
        s.textC(y + 62, "HI SCORE $hiScore", cHudDim, 1)
        val gh = s.h.toFloat()
        if (config.touchUi) {
            if (((time * 2.5f).toInt() and 1) == 0) s.textC(gh - 70, "TAP TO START", WHITE, 2)
            s.textC(gh - 40, "DRAG: DRIVE AND TURN   LIFT: STOP   FIRE BUTTON: SHOOT", cHudDim, 1)
            s.textC(gh - 28, "S: RENDER STYLE   II: PAUSE", cHudDim, 1)
        } else {
            if (((time * 2.5f).toInt() and 1) == 0) s.textC(gh - 70, "PRESS ENTER OR FIRE", WHITE, 2)
            s.textC(gh - 40, "DRIVE: UP/DOWN  TURN: LEFT/RIGHT  FIRE: SPACE", cHudDim, 1)
            s.textC(gh - 28, "SHIFT: RENDER STYLE   ENTER: PAUSE", cHudDim, 1)
        }
    }

    // ---------------------------------------------------------------- app
    init {
        rng.seed(config.seed ?: kotlin.random.Random.nextInt())
        buildMeshes()
        hiScore = platform.readInt("hiscore") ?: 10000
        renderMode = (platform.readInt("style") ?: 0).coerceIn(0, 2)
        if (config.showcase >= 0) {
            // fixed scene for screenshots: one of each enemy in front of the camera, and an explosion
            newGame(false)
            state = GS_PAUSE
            renderMode = config.showcase.coerceIn(0, 2)
            nobst = 40
            addObst(OB_PYRAMID, -26f, 52f, 7f, 11.2f)
            addObst(OB_BLOCK, 22f, 44f, 4f, 9f)
            addObst(OB_OBELISK, 4f, 70f, 1.3f, 13f)
            val kinds = intArrayOf(EK_HAMMER, EK_STINGER, EK_SEEKER)
            val pos = arrayOf(floatArrayOf(-5f, 0f, 17f), floatArrayOf(8f, 0f, 26f), floatArrayOf(-1f, 3f, 34f))
            for (i in 0 until 3) {
                val e = en[i]
                e.reset()
                e.alive = true; e.kind = kinds[i]; e.x = pos[i][0]; e.y = pos[i][1]; e.z = pos[i][2]
                e.yaw = 2.3f + i; e.tyaw = PI_F + 0.25f; e.state = AS_ENGAGE; e.age = 1f
            }
            explode(30f, 1.2f, 90f, 1.3f, cEdge)
            pl.shake = 0f
            flash = 0f
        } else if (config.icon) {
            newGame(false)
            state = GS_PAUSE
            renderMode = 0
            nobst = 40
            pl.yaw = 0.5f
            addObst(OB_PYRAMID, sin(0.95f) * 60, cos(0.95f) * 60, 7f, 11.2f)
            val e = en[0]
            e.reset()
            e.alive = true; e.kind = EK_HAMMER
            e.x = sin(0.47f) * 15f; e.z = cos(0.47f) * 15f
            e.yaw = 0.5f + PI_F - 0.75f; e.tyaw = e.yaw - 1.25f; e.state = AS_ENGAGE
            for (l in lava) { l.life = 0f }
        } else if (config.autoplay) {
            newGame(false)
            state = GS_PLAY
            log("IRON HORIZON autoplay test")
        } else {
            newGame(true)
            state = GS_TITLE
        }
    }

    /** The app went to the background: a running game pauses. */
    fun onBackground() {
        if (state == GS_PLAY) state = GS_PAUSE
        input.releaseAll()
    }

    /**
     * One frame (app_frame): input, simulation, then the picture into [out] for a [pxW] x [pxH] screen.
     */
    fun frame(dtMs: Int, out: DisplayList, pxW: Float, pxH: Float) {
        val t0 = TimeSource.Monotonic.markNow()
        if (out !== list) {
            list = out
            val mode = renderMode
            scene = Scene3D(out)
            screen = Screen2D(out)
            renderMode = mode
        }
        scene.setup(pxW, pxH)
        screen.setup(pxW, pxH)
        touchLayout.update(screen.w)
        out.begin(pxW, pxH)

        var dt = clampf(dtMs / 1000.0f, 0.0f, 0.05f)
        if (config.autoplay) dt = 1.0f / 60.0f // deterministic steps for the test
        val buttons = input.take()
        val pressed = buttons and prevButtons.inv()
        prevButtons = buttons
        if (pressed and Btn.SELECT != 0) {
            renderMode = (renderMode + 1) % 3
            modeT = 1.5f
            platform.writeInt("style", renderMode)
        }
        stateT += dt
        when (state) {
            GS_TITLE -> run {
                if (stateT > 0.5f && ((pressed and (Btn.START or Btn.A or Btn.B)) != 0 || input.touch)) {
                    newGame(false)
                    state = GS_PLAY
                    stateT = 0f
                    return@run
                }
                // attract mode: the autopilot fights; restart the demo every 60 s
                sim(dt, buttons)
                if (stateT > 60) { newGame(true); stateT = 0f }
            }
            GS_PLAY -> {
                if (pressed and (Btn.START or Btn.MENU) != 0) state = GS_PAUSE
                else sim(dt, buttons)
            }
            GS_PAUSE -> {
                if (config.showcase >= 0 || config.icon) {
                    time += dt
                    updateEffects(dt)
                } else if (pressed and (Btn.START or Btn.A) != 0) state = GS_PLAY
            }
            GS_GAMEOVER -> {
                sim(dt, buttons)
                if (config.autoplay) {
                    if (stateT > 3) { newGame(false); state = GS_PLAY; stateT = 0f }
                } else if (stateT > 5 || (stateT > 1.5f && (pressed and (Btn.START or Btn.A)) != 0)) {
                    newGame(true)
                    state = GS_TITLE
                    stateT = 0f
                }
            }
        }

        renderWorld()
        if (config.icon) {
            // no HUD
        } else if (state == GS_TITLE) {
            drawTitle()
        } else {
            drawHud()
            if (state == GS_PAUSE && config.showcase < 0) screen.textC((screen.h / 2 - 8).toFloat(), "PAUSED", WHITE, 3)
            if (state == GS_GAMEOVER) {
                screen.textC((screen.h / 2 - 20).toFloat(), "GAME OVER", cWarn, 4)
                screen.textC((screen.h / 2 + 22).toFloat(), "SCORE ${pl.score}", cHud, 2)
            }
        }

        profUs += t0.elapsedNow().inWholeMicroseconds
        if (++profN == 600) {
            log("t=${fmt(time, 1)} frame cpu ${fmt(profUs / 600.0f / 1000.0f, 2)} ms avg (tris ${scene.trisDrawn}, lines ${scene.linesDrawn}) " +
                "ai: engage=${aiStats[AS_ENGAGE]} flank=${aiStats[AS_FLANK]} evade=${aiStats[AS_EVADE]} cover=${aiStats[AS_COVER]} unstick=${aiStats[AS_UNSTICK]} " +
                "shots: player=$pshots enemy=$eshots enemy_hits=$ehits")
            profUs = 0
            profN = 0
        }
    }

    /** For tests: run the simulation only (no drawing). */
    internal fun stats() = Stats(wave, pl.score, kills.copyOf(), aiStats.copyOf(), pshots, eshots, ehits, state)

    data class Stats(
        val wave: Int, val score: Int, val kills: IntArray, val ai: IntArray,
        val playerShots: Int, val enemyShots: Int, val enemyHits: Int, val state: Int,
    )

    companion object {
        const val MAX_SPARK = 360
        const val MAX_DEBRIS = 48
        const val MAX_RING = 10
        const val MAX_CRACK = 80
        const val NPEAK = 26
        const val NSTAR = 90
        const val NLAVA = 40
        val STYLE_NAMES = arrayOf("PHOSPHOR", "VECTOR", "SOLID")
    }
}
