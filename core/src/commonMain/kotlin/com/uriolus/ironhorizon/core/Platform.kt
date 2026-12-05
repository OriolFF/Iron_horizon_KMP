package com.uriolus.ironhorizon.core

import kotlin.math.abs
import kotlin.math.round

/** What the game needs from the platform (e32 HAL replacement). All calls come from the game thread. */
interface GamePlatform {
    fun log(line: String) {}
    fun readInt(name: String): Int? = null
    fun writeInt(name: String, value: Int) {}
    /** [kind]: HAPTIC_* */
    fun haptic(kind: Int) {}
}

const val HAPTIC_FIRE = 0
const val HAPTIC_HIT = 1
const val HAPTIC_DEATH = 2

/** Sound output with the e32 semantics: one tone channel, one sample channel, each call replaces. */
interface AudioSink {
    fun playSample(id: Int)
    fun tone(freqHz: Int, ms: Int)
    fun busy(): Boolean
}

/** Debug options of the original build flags (IH_AUTOPLAY, IH_SHOWCASE, IH_SEED, IH_DUMB_AI). */
data class GameConfig(
    val autoplay: Boolean = false,
    /** Render mode of the fixed showcase scene (0..2), or -1 for the normal game. */
    val showcase: Int = -1,
    val seed: Int? = null,
    val dumbAi: Boolean = false,
    /** Fixed scene for the app icon: a HAMMER in front of the volcano, no HUD. */
    val icon: Boolean = false,
    /** On-screen touch controls and touch wording. */
    val touchUi: Boolean = false,
)

object Btn {
    const val UP = 1 shl 0
    const val DOWN = 1 shl 1
    const val LEFT = 1 shl 2
    const val RIGHT = 1 shl 3
    const val A = 1 shl 4
    const val B = 1 shl 5
    const val START = 1 shl 10
    const val SELECT = 1 shl 11
    const val MENU = 1 shl 12
}

/**
 * Input filled by the platform before each frame. A press shorter than a frame is not lost:
 * [down] latches the button until the game has seen it.
 */
class InputState {
    var held = 0; private set
    private var latched = 0
    /** Gamepad stick, -512..512 (LY: up is negative). */
    var padLX = 0
    var padLY = 0
    /** Touch drag, -512..512, same convention. */
    var dragLX = 0
    var dragLY = 0
    /** Mouse / touch "anywhere" (e32_touch): fire, or start on the title. */
    var touch = false

    // the drag gesture, in screen (virtual 320-high) coordinates, for the HUD to draw
    var driveActive = false
    var driveX0 = 0f; var driveY0 = 0f; var driveX = 0f; var driveY = 0f

    fun down(b: Int) { held = held or b; latched = latched or b }
    fun up(b: Int) { held = held and b.inv() }
    fun tap(b: Int) { latched = latched or b }

    internal fun take(): Int {
        val b = held or latched
        latched = 0
        return b
    }

    fun releaseAll() {
        held = 0; latched = 0; padLX = 0; padLY = 0; dragLX = 0; dragLY = 0; touch = false; driveActive = false
    }
}

/** On-screen buttons, in virtual coordinates (the HUD draws them, the platform hit-tests them). */
class TouchLayout {
    var fireX = 0f; var fireY = 0f; val fireR = 40f
    var pauseX = 0f; var pauseY = 0f
    var styleX = 0f; var styleY = 0f
    val btnR = 13f
    /** Full drag distance (stick at 512), virtual px. */
    val dragFull = 38f

    fun update(vw: Int) {
        fireX = vw - 60f; fireY = 320f - 62f
        pauseX = vw - 22f; pauseY = 48f
        styleX = vw - 54f; styleY = 48f
    }

    fun hitFire(x: Float, y: Float) = d2(x - fireX, y - fireY) < (fireR * 1.25f).let { it * it }
    fun hitPause(x: Float, y: Float) = d2(x - pauseX, y - pauseY) < (btnR * 1.6f).let { it * it }
    fun hitStyle(x: Float, y: Float) = d2(x - styleX, y - styleY) < (btnR * 1.6f).let { it * it }
    private fun d2(x: Float, y: Float) = x * x + y * y
}

// printf helpers for the log lines and HUD
internal fun fmt(x: Float, decimals: Int): String {
    var p = 1L
    repeat(decimals) { p *= 10 }
    val v = round(abs(x.toDouble()) * p).toLong()
    val ip = v / p
    val fp = v % p
    val sign = if (x < 0 && v != 0L) "-" else ""
    return if (decimals == 0) "$sign$ip" else "$sign$ip." + fp.toString().padStart(decimals, '0')
}

internal fun pad(v: Int, width: Int): String = v.toString().padStart(width)
