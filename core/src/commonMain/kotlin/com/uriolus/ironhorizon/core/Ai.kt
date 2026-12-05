package com.uriolus.ironhorizon.core

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// ai.cpp - movement, line of sight and the enemy AI for IRON HORIZON.
//
// Strategy, in layers:
//   Director (squad level, every 1.2 s): the enemy nearest the player is the ANCHOR and fights
//     head on; the others become FLANKERS and drive to points beside and behind the player
//     (the side they are already on), then close in. While the player aims at one enemy, the
//     others press in (pinch), so turning to face one threat exposes your back to another.
//   Per enemy:
//     ENGAGE  keep the kind's preferred range: close in, back off while facing the player, or
//             orbit (strafe) around it; with no line of sight it drives around obstacles.
//     FLANK   reach the assigned flank point, firing on the way when it has a shot.
//     EVADE   dodge sideways from a shell it sees coming, or when the player has held it in
//             the sights for longer than its reaction time.
//     COVER   shoot and scoot: after firing (or when aimed at while reloading) it hides on the
//             far side of an obstacle until reloaded, then comes back out to engage.
//     UNSTICK back up and turn when it has not moved for a while.
//   Gunnery: the turret turns independently of the hull at a limited rate and aims at the
//   intercept point (lead targeting); it holds fire without line of sight or when another
//   enemy is in the line of fire. Seekers (missiles) weave toward the player, harder when
//   they are in the player's sights.
// Difficulty (reaction time, aim error, turret speed, reload, how often they dodge or hide)
// grows with the wave number (skillForWave).

fun skillForWave(w: Int, dumb: Boolean = false): Skill {
    // gentle start, full strength from wave 10 (k^1.3 keeps the first waves easy)
    val k = clampf((w - 1) / 9.0f, 0.0f, 1.0f).pow(1.3f)
    if (dumb) // baseline for measuring the tactics: no squad play, dodging, cover or lead
        return Skill(99f, 0.120f - 0.108f * k, 0.55f + 1.35f * k, 1.4f - 0.7f * k, 0f, 0f, false)
    return Skill(
        react = 1.1f - 0.9f * k,
        aimErr = 0.120f - 0.108f * k,
        turretRate = 0.55f + 1.35f * k,
        reloadK = 1.4f - 0.7f * k,
        evadeChance = 0.15f + 0.7f * k,
        coverChance = 0.15f + 0.65f * k,
        flank = w >= 3,
    )
}

fun obstRAt(o: Obst, y: Float): Float {
    if (y >= o.h) return 0f
    if (o.kind == OB_PYRAMID) return o.r * (1.0f - y / o.h)
    return o.r
}

/** Hit test against the enemy's real shape: an oriented box for tanks, a sphere for seekers. */
fun enemyHitTest(e: Enemy, x: Float, y: Float, z: Float): Boolean {
    val k = KINDS[e.kind]
    val dx = x - e.x
    val dz = z - e.z
    if (e.kind == EK_SEEKER) return dx * dx + dz * dz + (y - e.y) * (y - e.y) < k.r * k.r * 1.6f
    if (y > k.h + 0.3f) return false
    val c = cos(e.yaw)
    val s = sin(e.yaw)
    val lx = dx * c - dz * s
    val lz = dx * s + dz * c // right, forward
    val hw = if (e.kind == EK_HAMMER) 2.2f else 1.9f
    val hl = if (e.kind == EK_HAMMER) 3.4f else 3.6f
    return abs(lx) < hw + 0.3f && abs(lz) < hl + 0.3f
}

fun Game.losClear(x0: Float, z0: Float, x1: Float, z1: Float, y: Float): Boolean {
    val dx = x1 - x0
    val dz = z1 - z0
    val len2 = dx * dx + dz * dz
    if (len2 < 1e-4f) return true
    for (i in 0 until nobst) {
        val o = obst[i]
        val r = obstRAt(o, y)
        if (r <= 0) continue
        val t = clampf(((o.x - x0) * dx + (o.z - z0) * dz) / len2, 0.0f, 1.0f)
        val px = x0 + dx * t - o.x
        val pz = z0 + dz * t - o.z
        if (px * px + pz * pz < r * r) return false
    }
    return true
}

fun Game.pointBlocked(x: Float, z: Float, rad: Float): Boolean {
    for (i in 0 until nobst) {
        val o = obst[i]
        val rr = o.r + rad
        val dx = x - o.x
        val dz = z - o.z
        if (dx * dx + dz * dz < rr * rr) return true
    }
    return false
}

fun Game.steerAvoid(x: Float, z: Float, des0: Float, look: Float, selfR: Float, self: Int): Float {
    var des = des0
    for (it in 0 until 3) {
        val dx = sin(des)
        val dz = cos(des)
        var best = 1e9f
        var bx = 0f; var bz = 0f; var br = 0f
        var hit = false
        fun test(ox: Float, oz: Float, r: Float) {
            val rx = ox - x
            val rz = oz - z
            if (abs(rx) > look + r + 8 || abs(rz) > look + r + 8) return
            val proj = rx * dx + rz * dz
            if (proj < 0 || proj > look + r) return
            val lat = rx * dz - rz * dx
            val need = r + selfR + 1.8f
            if (abs(lat) >= need) return
            if (proj < best) { best = proj; bx = rx; bz = rz; br = need; hit = true }
        }
        for (i in 0 until nobst) test(obst[i].x, obst[i].z, obst[i].r)
        for (i in 0 until MAX_EN) {
            val e = en[i]
            if (!e.alive || i == self || e.kind == EK_SEEKER) continue
            test(e.x, e.z, KINDS[e.kind].r)
        }
        if (self >= 0 && pl.alive && en[self].kind != EK_SEEKER) test(pl.x, pl.z, PLAYER_R)
        if (!hit) break
        val d = sqrt(bx * bx + bz * bz)
        val b = atan2(bx, bz)
        val off = if (br >= d) PI_F * 0.5f else asin(br / d)
        val lat = bx * dz - bz * dx // > 0: obstacle to the right of the path -> pass on its left
        des = if (lat > 0) b - off - 0.06f else b + off + 0.06f
    }
    return wrapPi(des)
}

/** Lead targeting: the intercept point goes to [aim] (x, z). Returns false (aim untouched) if there is none. */
fun leadAim(sx: Float, sz: Float, tx: Float, tz: Float, tvx: Float, tvz: Float, speed: Float, aim: FloatArray): Boolean {
    val dx = tx - sx
    val dz = tz - sz
    val a = tvx * tvx + tvz * tvz - speed * speed
    val b = 2 * (dx * tvx + dz * tvz)
    val c = dx * dx + dz * dz
    val t: Float
    if (abs(a) < 1e-3f) {
        if (abs(b) < 1e-6f) return false
        t = -c / b
    } else {
        val disc = b * b - 4 * a * c
        if (disc < 0) return false
        val sq = sqrt(disc)
        val t1 = (-b - sq) / (2 * a)
        val t2 = (-b + sq) / (2 * a)
        t = if (t1 > 0 && (t1 < t2 || t2 <= 0)) t1 else t2
    }
    if (t <= 0 || t > 4) return false
    aim[0] = tx + tvx * t
    aim[1] = tz + tvz * t
    return true
}

/** A moving body (player or enemy): x, z, yaw, spd. */
class Body { var x = 0f; var z = 0f; var yaw = 0f; var spd = 0f }

fun Game.moveBody(
    b: Body, thr: Float, turn: Float, maxF: Float, maxR: Float, turnRate: Float, r: Float, dt: Float, self: Int,
): Boolean {
    val target = if (thr >= 0) thr * maxF else thr * maxR
    val acc = 20.0f * dt
    b.spd = if (b.spd < target) min(b.spd + acc, target) else max(b.spd - acc, target)
    b.yaw = wrapPi(b.yaw + clampf(turn, -1f, 1f) * turnRate * dt)
    var nx = b.x + sin(b.yaw) * b.spd * dt
    var nz = b.z + cos(b.yaw) * b.spd * dt
    var blocked = false
    for (i in 0 until nobst) {
        val o = obst[i]
        val dx = nx - o.x
        val dz = nz - o.z
        val mind = o.r + r
        val d2 = dx * dx + dz * dz
        if (d2 < mind * mind) {
            val d = sqrt(d2) + 1e-4f
            nx = o.x + dx / d * mind
            nz = o.z + dz / d * mind
            blocked = true
        }
    }
    for (i in -1 until MAX_EN) {
        if (i == self) continue
        val ox: Float; val oz: Float; val orr: Float
        if (i < 0) {
            if (!pl.alive) continue
            ox = pl.x; oz = pl.z; orr = PLAYER_R
        } else {
            val e = en[i]
            if (!e.alive || e.kind == EK_SEEKER || e.state == AS_SPAWN) continue
            ox = e.x; oz = e.z; orr = KINDS[e.kind].r
        }
        val dx = nx - ox
        val dz = nz - oz
        val mind = orr + r
        val d2 = dx * dx + dz * dz
        if (d2 < mind * mind) {
            val d = sqrt(d2) + 1e-4f
            nx = ox + dx / d * mind
            nz = oz + dz / d * mind
            blocked = true
        }
    }
    val rr = sqrt(nx * nx + nz * nz)
    if (rr > ARENA_R) { nx *= ARENA_R / rr; nz *= ARENA_R / rr; blocked = true }
    b.x = nx
    b.z = nz
    return blocked
}

/** moveBody for an enemy. */
fun Game.moveEnemy(e: Enemy, thr: Float, turn: Float, maxF: Float, maxR: Float, turnRate: Float, r: Float, dt: Float, self: Int): Boolean {
    tmpBody.x = e.x; tmpBody.z = e.z; tmpBody.yaw = e.yaw; tmpBody.spd = e.spd
    val blocked = moveBody(tmpBody, thr, turn, maxF, maxR, turnRate, r, dt, self)
    e.x = tmpBody.x; e.z = tmpBody.z; e.yaw = tmpBody.yaw; e.spd = tmpBody.spd
    return blocked
}

fun Game.fireShell(x: Float, z: Float, y: Float, yaw: Float, owner: Int, speed: Float): Int {
    for (i in 0 until MAX_SHELL) {
        val s = shell[i]
        if (s.live) continue
        s.live = true
        s.owner = owner
        s.id = ++shellId
        s.x = x + sin(yaw) * 4.2f
        s.z = z + cos(yaw) * 4.2f
        s.y = y
        s.vx = sin(yaw) * speed
        s.vz = cos(yaw) * speed
        s.life = SHELL_RANGE / speed
        return i
    }
    return -1
}

fun Game.aiSetState(e: Enemy, s: Int) {
    if (e.state != s && s >= 0) aiStats[s]++
    e.prevState = e.state
    e.state = s
    e.stateT = 0f
}

private fun hullHalfW(kind: Int) = if (kind == EK_HAMMER) 2.2f else 1.9f
private fun hullHalfL(kind: Int) = if (kind == EK_HAMMER) 3.4f else 3.6f

/**
 * Simulates e holding (thr, turn) for up to 1.6 s against shell s (same motion model as
 * moveBody) and returns the smallest clearance between the shell and the hull box
 * (negative = hit); dodgeTc = when it is smallest.
 */
private fun Game.dodgeMargin(e: Enemy, s: Shell, thr: Float, turn: Float): Float {
    val k = KINDS[e.kind]
    val hw = hullHalfW(e.kind)
    val hl = hullHalfL(e.kind)
    var x = e.x; var z = e.z; var yaw = e.yaw; var spd = e.spd
    val vt = if (thr >= 0) thr * k.maxF else thr * k.maxR
    val h = 0.04f
    var best = 1e9f
    dodgeTc = 0f
    val v2 = s.vx * s.vx + s.vz * s.vz
    val tpass = ((e.x - s.x) * s.vx + (e.z - s.z) * s.vz) / v2 + 0.3f // shell is past by then
    val tmax = min(1.6f, tpass)
    var t = 0f
    while (t <= tmax) {
        val dx = s.x + s.vx * t - x
        val dz = s.z + s.vz * t - z
        val c = cos(yaw)
        val sn = sin(yaw)
        val m = max(abs(dx * c - dz * sn) - hw, abs(dx * sn + dz * c) - hl)
        if (m < best) { best = m; dodgeTc = t }
        val a = 20.0f * h
        spd = if (spd < vt) min(spd + a, vt) else max(spd - a, vt)
        yaw += turn * k.turn * h
        x += sin(yaw) * spd * h
        z += cos(yaw) * spd * h
        t += h
    }
    return best
}

/**
 * A player shell that will hit e within 1.6 s if e carries on as it is. The shell was
 * probably aimed with lead, at where e is going, so the dodge is planned: each of the nine
 * throttle x turn choices is simulated against the shell's path and the one that clears the
 * hull by the most is kept. Returns the shell id or -1; fills evadeThr/evadeTurn/evadeDur
 * only for a shell not seen before (the caller rolls the dice once per shell).
 */
private fun Game.incomingThreat(e: Enemy): Int {
    val k = KINDS[e.kind]
    val cur = if (e.spd >= 0) e.spd / k.maxF else e.spd / k.maxR // as a throttle value
    for (i in 0 until MAX_SHELL) {
        val s = shell[i]
        if (!s.live || s.owner != -1) continue
        val rx = e.x - s.x
        val rz = e.z - s.z
        if (rx * s.vx + rz * s.vz < 0) continue                              // already past
        if (abs(rx * s.vz - rz * s.vx) > 20.0f * PLAYER_SHELL_SPEED) continue // far off line
        if (s.id == e.lastShell) return s.id
        if (dodgeMargin(e, s, cur, 0f) > 0.8f) continue
        var bestM = -1e9f
        for (a in -1..1) for (b in -1..1) {
            val m = dodgeMargin(e, s, a.toFloat(), b.toFloat())
            if (m > bestM) { bestM = m; e.evadeThr = a.toFloat(); e.evadeTurn = b.toFloat(); e.evadeDur = dodgeTc + 0.2f }
        }
        return s.id
    }
    return -1
}

private fun Game.findCover(e: Enemy, out: FloatArray): Boolean {
    var best = 1e9f
    for (i in 0 until nobst) {
        val o = obst[i]
        if (o.kind == OB_PYLON || o.h < 3.0f || o.r < 2.5f) continue
        val d = dist2d(e.x, e.z, o.x, o.z)
        if (d > 75) continue
        val px = o.x - pl.x
        val pz = o.z - pl.z
        val pd = sqrt(px * px + pz * pz)
        if (pd < 30) continue
        val hx = o.x + px / pd * (o.r + 5.0f)
        val hz = o.z + pz / pd * (o.r + 5.0f)
        if (hx * hx + hz * hz > (ARENA_R - 12) * (ARENA_R - 12)) continue
        if (pointBlocked(hx, hz, 3.4f)) continue
        if (losClear(hx, hz, pl.x, pl.z, 1.5f)) continue
        val cost = dist2d(e.x, e.z, hx, hz)
        if (cost < best) { best = cost; out[0] = hx; out[1] = hz }
    }
    return best < 1e9f
}

private fun Game.friendlyInLine(self: Int, yaw: Float, range: Float): Boolean {
    val me = en[self]
    val dx = sin(yaw)
    val dz = cos(yaw)
    for (i in 0 until MAX_EN) {
        val o = en[i]
        if (!o.alive || i == self || o.state == AS_SPAWN) continue
        val rx = o.x - me.x
        val rz = o.z - me.z
        val proj = rx * dx + rz * dz
        if (proj < 0 || proj > range) continue
        if (abs(rx * dz - rz * dx) < KINDS[o.kind].r + 1.5f) return true
    }
    return false
}

private val FLANK_ANGLES = floatArrayOf(1.9f, -1.9f, PI_F, 1.2f, -1.2f)

fun Game.aiDirector(dt: Float) {
    directorT -= dt
    if (directorT > 0) return
    directorT = 1.2f
    var n = 0
    for (i in 0 until MAX_EN)
        if (en[i].alive && en[i].kind != EK_SEEKER && en[i].state != AS_SPAWN) dirIdx[n++] = i
    for (a in 1 until n) // sort by distance to the player (insertion sort, n <= 6)
        for (b in a downTo 1) {
            val da = dist2d(en[dirIdx[b]].x, en[dirIdx[b]].z, pl.x, pl.z)
            val db = dist2d(en[dirIdx[b - 1]].x, en[dirIdx[b - 1]].z, pl.x, pl.z)
            if (da < db) { val tmp = dirIdx[b]; dirIdx[b] = dirIdx[b - 1]; dirIdx[b - 1] = tmp }
        }
    for (r in 0 until n) {
        val e = en[dirIdx[r]]
        val role = if (r == 0 || !skill.flank) ROLE_ANCHOR else ROLE_FLANK
        if (role == ROLE_FLANK && e.role != ROLE_FLANK) {
            // take the flank on the side it is already on, so flankers don't cross the player's sights
            val rel = wrapPi(bearing(pl.x, pl.z, e.x, e.z) - pl.yaw)
            val a = FLANK_ANGLES[(r - 1) % 5]
            e.flankAng = if (rel >= 0) abs(a) else -abs(a)
            e.flankDone = false
        }
        e.role = role
    }
    // pincer: who is the player aiming at?
    pinch = -1
    for (i in 0 until MAX_EN)
        if (en[i].alive && en[i].aimedT > 0.2f) pinch = i
}

private fun Game.seekerUpdate(e: Enemy, idx: Int, dt: Float, dist: Float, brg: Float) {
    val k = KINDS[EK_SEEKER]
    e.age += dt
    val amp = if (e.aimedT > 0) 0.95f else 0.5f
    var des = brg + sin(e.age * 3.1f + idx * 1.7f) * amp
    des = if (dist < 28) brg // terminal dive
    else steerAvoid(e.x, e.z, des, min(dist, 22.0f), k.r, idx)
    val err = wrapPi(des - e.yaw)
    val px = e.x
    val pz = e.z
    moveEnemy(e, 1.0f, err * 3.0f, k.maxF, 0f, k.turn, k.r, dt, idx)
    e.vx = (e.x - px) / dt
    e.vz = (e.z - pz) / dt
    e.y = 2.0f + 0.7f * sin(e.age * 4.0f)
    e.tyaw = e.yaw
    if (dist < 5.6f && pl.alive) seekerBlast(idx)
    else if (e.age > 30) seekerBlast(idx) // fuel out
}

private val JUKE = floatArrayOf(1.0f, 0.15f, -0.8f)

private fun Game.enemyUpdate(e: Enemy, idx: Int, dt: Float) {
    val k = KINDS[e.kind]
    val dist = dist2d(e.x, e.z, pl.x, pl.z)
    val brg = bearing(e.x, e.z, pl.x, pl.z)
    e.stateT += dt
    e.recoil = max(0.0f, e.recoil - dt * 2.5f)
    e.blip = max(0.0f, e.blip - dt * 0.55f)

    // is the player looking down our throat?
    var aimed = false
    if (pl.alive && dist < 230) {
        val from = bearing(pl.x, pl.z, e.x, e.z)
        aimed = abs(wrapPi(from - pl.yaw)) < atan(4.5f / max(dist, 1.0f)) + 0.03f
    }
    if (e.kind == EK_SEEKER) {
        e.aimedT = if (aimed) e.aimedT + dt else 0f
        seekerUpdate(e, idx, dt, dist, brg)
        return
    }
    if (e.state == AS_SPAWN) {
        if (e.stateT > 1.3f) aiSetState(e, AS_ENGAGE)
        e.tyaw = e.yaw
        return
    }
    e.los = pl.alive && losClear(e.x, e.z, pl.x, pl.z, 1.6f)
    aimed = aimed && e.los
    e.aimedT = if (aimed) e.aimedT + dt else 0f

    // ---- reactions ----
    val shellDodge = e.state == AS_EVADE && e.evadeYaw > 50
    if (!shellDodge && e.state != AS_UNSTICK) {
        val sid = incomingThreat(e)
        if (sid >= 0 && sid != e.lastShell) {
            e.lastShell = sid // roll once per shell
            val chance = skill.evadeChance * (if (e.kind == EK_STINGER) 1.3f else 0.8f)
            if (rng.frand() < chance) { e.evadeYaw = 99f; aiSetState(e, AS_EVADE) }
        } else if (e.aimedT > skill.react && e.state != AS_COVER && e.reload > 0.8f) {
            e.aimedT = -2.0f // don't re-trigger at once
            if (rng.frand() < skill.coverChance && findCover(e, tmp2)) {
                e.coverX = tmp2[0]; e.coverZ = tmp2[1]
                aiSetState(e, AS_COVER)
            } else {
                // break out of the sights sideways, changing speed at random so a lead shot misses
                val side = if (rng.frand() < 0.5f) 1.0f else -1.0f
                e.evadeYaw = bearing(pl.x, pl.z, e.x, e.z) + side * PI_F * 0.5f
                e.evadeDur = if (e.kind == EK_STINGER) 1.4f else 2.0f
                e.evadeThr = 1f
                e.jukeT = 0.2f + rng.frand() * 0.3f
                aiSetState(e, AS_EVADE)
            }
        }
    }

    // ---- movement ----
    var des = brg
    var thr = 0f
    var look = 26.0f
    var faceReverse = false
    when (e.state) {
        AS_ENGAGE -> run {
            if (e.role == ROLE_FLANK && !e.flankDone) { aiSetState(e, AS_FLANK); return@run }
            var pref = k.pref
            if (skill.flank && pinch >= 0 && pinch != idx) pref *= 0.65f // the player is busy with someone else: press in
            e.orbitT -= dt
            if (e.orbitT <= 0) { e.orbit = if (rng.frand() < 0.5f) -1.0f else 1.0f; e.orbitT = 2.5f + rng.frand() * 3.5f }
            if (!e.los) { des = brg; thr = 1f; look = min(30.0f, dist) }
            else if (dist > pref + 25) { des = brg + e.orbit * 0.45f; thr = 1f }                       // zig-zag in
            else if (dist < pref - 25) { des = brg + e.orbit * 0.35f; thr = -0.9f; faceReverse = true }
            else { des = brg + e.orbit * (PI_F * 0.5f - 0.3f); thr = if (e.kind == EK_STINGER) 1.0f else 0.7f }
        }
        AS_FLANK -> {
            var tx = pl.x + sin(pl.yaw + e.flankAng) * 75.0f
            var tz = pl.z + cos(pl.yaw + e.flankAng) * 75.0f
            val rr = sqrt(tx * tx + tz * tz)
            if (rr > ARENA_R - 20) { tx *= (ARENA_R - 20) / rr; tz *= (ARENA_R - 20) / rr }
            val dt2 = dist2d(e.x, e.z, tx, tz)
            if (dt2 < 18 || e.stateT > 14 || dist < 32) { e.flankDone = true; aiSetState(e, AS_ENGAGE) }
            des = bearing(e.x, e.z, tx, tz)
            thr = 1f
            look = min(30.0f, dt2)
        }
        AS_EVADE -> {
            if (e.evadeYaw > 50) { des = e.yaw; thr = e.evadeThr; faceReverse = true } // shell dodge (planned)
            else {                                                                  // break away sideways
                des = e.evadeYaw
                e.jukeT -= dt
                if (e.jukeT <= 0) {
                    e.evadeThr = JUKE[rng.nextMod(3)]
                    e.jukeT = 0.3f + rng.frand() * 0.35f
                }
                thr = e.evadeThr
                faceReverse = thr < 0
            }
            if (e.stateT > e.evadeDur) aiSetState(e, AS_ENGAGE)
        }
        AS_COVER -> {
            val dc = dist2d(e.x, e.z, e.coverX, e.coverZ)
            if (dc > 3.5f) { des = bearing(e.x, e.z, e.coverX, e.coverZ); thr = if (dc > 12) 1.0f else 0.5f; look = min(26.0f, dc) }
            else { des = brg; thr = 0f } // hull toward the player, ready to come out
            if ((e.reload <= 0 && e.stateT > 1.5f) || e.stateT > 9) aiSetState(e, AS_ENGAGE)
        }
        AS_UNSTICK -> {
            des = e.yaw + e.orbit
            thr = -1f
            if (e.stateT > 0.9f) aiSetState(e, if (e.prevState == AS_UNSTICK) AS_ENGAGE else e.prevState)
        }
    }
    if (e.state != AS_UNSTICK && thr > 0 && !(e.state == AS_EVADE && e.evadeYaw > 50)) des = steerAvoid(e.x, e.z, des, look, k.r, idx)
    val err = wrapPi(des - e.yaw)
    var turn = clampf(err * 2.5f, -1f, 1f)
    if (e.state == AS_UNSTICK) turn = e.orbit
    if (shellDodge || (e.state == AS_EVADE && e.evadeYaw > 50)) turn = e.evadeTurn
    if (!faceReverse && thr > 0) thr *= if (abs(err) > 1.2f) 0.15f else (if (abs(err) > 0.6f) 0.55f else 1.0f)
    val px = e.x
    val pz = e.z
    moveEnemy(e, thr, turn, k.maxF, k.maxR, k.turn, k.r, dt, idx)
    e.vx = (e.x - px) / dt
    e.vz = (e.z - pz) / dt
    val moved = dist2d(px, pz, e.x, e.z)
    if (abs(thr) > 0.4f && moved < abs(thr) * k.maxF * dt * 0.2f) e.stuckT += dt
    else e.stuckT = max(0.0f, e.stuckT - dt)
    if (e.stuckT > 1.2f && e.state != AS_UNSTICK) {
        e.stuckT = 0f
        e.orbit = if (rng.frand() < 0.5f) -1.0f else 1.0f
        aiSetState(e, AS_UNSTICK)
    }

    // ---- gunnery ----
    tmp2[0] = pl.x; tmp2[1] = pl.z
    if (!config.dumbAi) leadAim(e.x, e.z, pl.x, pl.z, pl.vx, pl.vz, ENEMY_SHELL_SPEED, tmp2)
    val aimYaw = bearing(e.x, e.z, tmp2[0], tmp2[1]) + e.aimOff
    val terr = wrapPi(aimYaw - e.tyaw)
    val tstep = skill.turretRate * k.turretK * dt
    e.tyaw = wrapPi(e.tyaw + clampf(terr, -tstep, tstep))
    e.reload -= dt
    val hidden = e.state == AS_COVER && dist2d(e.x, e.z, e.coverX, e.coverZ) <= 3.5f
    if (pl.alive && !hidden && e.reload <= 0 && e.los && dist < 235 && abs(terr) < 0.035f &&
        !friendlyInLine(idx, e.tyaw, dist)
    ) {
        fireShell(e.x, e.z, 1.65f, e.tyaw, idx, ENEMY_SHELL_SPEED)
        e.recoil = 1.0f
        e.reload = k.reload * skill.reloadK * (0.85f + 0.3f * rng.frand())
        e.aimOff = rng.frand2() * skill.aimErr
        enemyFired(idx)
        // shoot and scoot
        if (e.kind == EK_HAMMER && e.state == AS_ENGAGE && rng.frand() < skill.coverChance * 0.7f && findCover(e, tmp2)) {
            e.coverX = tmp2[0]; e.coverZ = tmp2[1]
            aiSetState(e, AS_COVER)
        }
    }
}

fun Game.aiUpdate(dt: Float) {
    aiDirector(dt)
    for (i in 0 until MAX_EN)
        if (en[i].alive) enemyUpdate(en[i], i, dt)
}

/** The player's autopilot: drives the title-screen demo (and autoplay test runs). Returns thr, turn, fire in [ap]. */
fun Game.autopilot(dt: Float, ap: Autopilot) {
    wander += dt * 0.3f
    var best = -1
    var bestScore = 1e9f
    for (i in 0 until MAX_EN) {
        val e = en[i]
        if (!e.alive || e.state == AS_SPAWN) continue
        val d = dist2d(pl.x, pl.z, e.x, e.z)
        val los = losClear(pl.x, pl.z, e.x, e.z, 1.5f)
        val s = d + (if (los) 0f else 120f) - (if (e.kind == EK_SEEKER) 80f else 0f)
        if (s < bestScore) { bestScore = s; best = i }
    }
    ap.fire = false
    var des: Float
    if (best < 0) {
        val rc = sqrt(pl.x * pl.x + pl.z * pl.z)
        des = if (rc > 150) bearing(pl.x, pl.z, 0f, 0f) else pl.yaw + sin(wander) * 0.6f
        des = steerAvoid(pl.x, pl.z, des, 25f, PLAYER_R, -1)
        ap.thr = 0.6f
    } else {
        val e = en[best]
        val d = dist2d(pl.x, pl.z, e.x, e.z)
        tmp2[0] = e.x; tmp2[1] = e.z
        leadAim(pl.x, pl.z, e.x, e.z, e.vx, e.vz, PLAYER_SHELL_SPEED, tmp2)
        val los = losClear(pl.x, pl.z, e.x, e.z, 1.5f)
        if (los) {
            des = bearing(pl.x, pl.z, tmp2[0], tmp2[1])
            val err = wrapPi(des - pl.yaw)
            ap.fire = abs(err) < atan(2.0f / max(d, 1.0f)) && d < SHELL_RANGE - 10
            ap.thr = if (e.kind == EK_SEEKER) -0.5f else if (d > 120) 0.8f else if (d < 40) -0.6f else 0.25f
        } else {
            des = steerAvoid(pl.x, pl.z, bearing(pl.x, pl.z, e.x, e.z), min(30.0f, d), PLAYER_R, -1)
            ap.thr = 1.0f
        }
    }
    val err = wrapPi(des - pl.yaw)
    ap.turn = clampf(err * 3.0f, -1f, 1f)
    if (ap.thr > 0 && abs(err) > 1.0f) ap.thr *= 0.3f
}

class Autopilot { var thr = 0f; var turn = 0f; var fire = false }
