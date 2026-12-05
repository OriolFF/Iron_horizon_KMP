package com.uriolus.ironhorizon.core

import kotlin.concurrent.Volatile
import kotlin.math.exp
import kotlin.math.floor
import kotlin.time.TimeSource

/** The three synthesized sounds of the original (gen_sounds), unsigned 8-bit mono at 22050 Hz. */
object Synth {
    const val RATE = 22050
    const val SHOT = 0
    const val BOOM = 1
    const val HIT = 2

    val samples: Array<ByteArray> by lazy { generate() }

    private fun generate(): Array<ByteArray> {
        var lcg = 12345
        fun noise8(): Int {
            lcg = lcg * 1103515245 + 12345
            return ((lcg ushr 16) and 255) - 128
        }
        fun u8(v: Float): Byte = clampf(v, 0f, 255f).toInt().toByte()

        val shot = ByteArray(3600)
        var ph = 0f
        for (i in shot.indices) {
            val t = i / 22050.0f
            val f = 120 + 1100 * exp(-t * 22)
            ph += f / 22050.0f
            val env = exp(-t * 14)
            val sq = if ((ph - floor(ph)) < 0.5f) 1.0f else -1.0f
            val v = (128 + env * (sq * 70 + noise8() * 0.25f)).toInt()
            shot[i] = u8(v.toFloat())
        }
        val boom = ByteArray(14000)
        var lp = 0f
        var lp2 = 0f
        for (i in boom.indices) {
            val t = i / 22050.0f
            lp += (noise8() - lp) * 0.12f
            lp2 += (lp - lp2) * 0.3f
            val env = (if (t < 0.01f) t / 0.01f else 1.0f) * exp(-t * 4.5f)
            boom[i] = u8(128 + lp2 * 3.2f * env)
        }
        val hit = ByteArray(6000)
        lp = 0f
        for (i in hit.indices) {
            val t = i / 22050.0f
            lp += (noise8() - lp) * 0.5f
            val buzz = if ((i / 40) and 1 != 0) 50.0f else -50.0f
            val env = exp(-t * 9)
            hit[i] = u8(128 + (lp * 0.8f + buzz) * env)
        }
        return arrayOf(shot, boom, hit)
    }
}

/**
 * Software mixer with the e32 HAL semantics (hal/linux/src/e32_linux.c): one square-wave tone
 * channel and one 8-bit sample channel, each new call replaces what that channel plays.
 *
 * The game thread calls [playSample] / [tone] / [busy]; the platform's audio thread calls
 * [render]. Commands cross threads through a single-producer single-consumer ring.
 */
class Mixer(val outputRate: Int = 44100) : AudioSink {
    var volume = 128

    // ---- game thread
    private val cmd = IntArray(64 * 3)
    @Volatile private var head = 0 // written by the game thread
    @Volatile private var tail = 0 // written by the audio thread
    private val clock = TimeSource.Monotonic.markNow()
    private var busyUntilMs = 0L
    @Volatile var muted = false

    init { Synth.samples } // generate now, not on the audio thread

    private fun push(a: Int, b: Int, c: Int) {
        val h = head
        val next = (h + 1) % 64
        if (next == tail) return // full: drop
        cmd[h * 3] = a; cmd[h * 3 + 1] = b; cmd[h * 3 + 2] = c
        head = next
    }

    override fun playSample(id: Int) {
        push(1, id, 0)
        val ms = Synth.samples[id].size * 1000L / Synth.RATE
        busyUntilMs = maxOf(busyUntilMs, nowMs() + ms)
    }

    override fun tone(freqHz: Int, ms: Int) {
        push(2, freqHz, ms)
        busyUntilMs = maxOf(busyUntilMs, nowMs() + ms)
    }

    override fun busy(): Boolean = nowMs() < busyUntilMs

    private fun nowMs() = clock.elapsedNow().inWholeMilliseconds

    // ---- audio thread
    private var toneStep = 0L      // 16.16 phase step
    private var tonePhase = 0L
    private var toneLeft = 0L
    private var pcm: ByteArray? = null
    private var pcmPos = 0L        // 32.32
    private var pcmStep = 0L

    /** Fill [out] with [n] 16-bit mono samples at [outputRate]. */
    fun render(out: ShortArray, n: Int) {
        while (tail != head) {
            val t = tail
            val a = cmd[t * 3]; val b = cmd[t * 3 + 1]; val c = cmd[t * 3 + 2]
            when (a) {
                1 -> { pcm = Synth.samples[b]; pcmPos = 0; pcmStep = (Synth.RATE.toLong() shl 32) / outputRate }
                2 -> {
                    toneStep = (minOf(b, 20000).toLong() shl 16) / outputRate
                    tonePhase = 0
                    toneLeft = if (b == 0) 0 else c.toLong() * outputRate / 1000
                }
            }
            tail = (t + 1) % 64
        }
        val vol = if (muted) 0 else volume
        for (i in 0 until n) {
            var s = 0
            if (toneLeft > 0 && toneStep != 0L) {
                s += if (tonePhase and 0x8000L != 0L) -vol * 24 else vol * 24
                tonePhase += toneStep
                toneLeft--
            }
            val p = pcm
            if (p != null) {
                val idx = (pcmPos ushr 32).toInt()
                if (idx >= p.size) pcm = null
                else {
                    s += ((p[idx].toInt() and 255) - 128) * vol / 2
                    pcmPos += pcmStep
                }
            }
            out[i] = s.coerceIn(-32768, 32767).toShort()
        }
    }
}
