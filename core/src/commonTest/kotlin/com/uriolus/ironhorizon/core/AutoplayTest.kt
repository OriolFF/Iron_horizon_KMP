package com.uriolus.ironhorizon.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The autopilot plays the real game (fixed 1/60 s steps, rendering included) for a few
 * simulated minutes per seed. Checks that it is deterministic and that the game behaves:
 * waves get cleared, the AI uses its tactics, the player gets hit and dies sometimes.
 */
class AutoplayTest {
    private class Recorder : GamePlatform {
        val lines = ArrayList<String>()
        override fun log(line: String) {
            // frame cpu timings differ from run to run
            if (!line.contains("frame cpu")) lines += line
        }
    }

    private fun run(seed: Int, seconds: Int, dumb: Boolean = false): Pair<Recorder, Game> {
        val rec = Recorder()
        val game = Game(GameConfig(autoplay = true, seed = seed, dumbAi = dumb), rec)
        val dl = DisplayList()
        repeat(seconds * 60) { game.frame(16, dl, 960f, 540f) }
        return rec to game
    }

    @Test
    fun sameSeedSameGame() {
        val a = run(42, 60).first.lines
        val b = run(42, 60).first.lines
        assertEquals(a, b)
        assertTrue(a.size > 3, "expected some events, got $a")
    }

    @Test
    fun autopilotFightsThroughWaves() {
        var maxWave = 0
        var kills = 0
        var evades = 0
        var flanks = 0
        var covers = 0
        var deaths = 0
        for (seed in 1..4) {
            val (rec, game) = run(seed, 240)
            val st = game.stats()
            maxWave = maxOf(maxWave, rec.lines.filter { it.contains(" cleared ") }.size)
            kills += rec.lines.count { it.contains(" kill ") }
            deaths += rec.lines.count { it.contains("player destroyed") }
            evades += st.ai[AS_EVADE]
            flanks += st.ai[AS_FLANK]
            covers += st.ai[AS_COVER]
            assertTrue(!st.score.toFloat().isNaN())
        }
        println("kills=$kills deaths=$deaths waves cleared (best run)=$maxWave evade=$evades flank=$flanks cover=$covers")
        assertTrue(kills >= 8, "autopilot should destroy enemies, kills=$kills")
        assertTrue(maxWave >= 1, "at least one wave cleared")
        assertTrue(deaths >= 1, "the enemies should be able to kill the player")
        assertTrue(evades > 0 && covers > 0, "AI tactics in use: evade=$evades cover=$covers")
    }

    @Test
    fun skillGrowsWithWave() {
        val s1 = skillForWave(1)
        val s10 = skillForWave(10)
        assertTrue(s1.aimErr > s10.aimErr && s1.react > s10.react && !s1.flank && s10.flank)
        assertEquals(skillForWave(10).aimErr, skillForWave(20).aimErr)
    }

    @Test
    fun rngMatchesXorshift32() {
        val r = Rng(1)
        // x=1: x^=x<<13 -> 8193; x^=x>>>17 -> 8193; x^=x<<5 -> 270369
        assertEquals(270369, r.next())
        assertEquals(Rng(0).state, 0x9E3779B9.toInt())
    }

    @Test
    fun mixerPlaysAndStops() {
        val m = Mixer(22050)
        val buf = ShortArray(22050)
        m.playSample(Synth.SHOT)
        m.render(buf, buf.size)
        assertTrue(buf.take(3600).any { it.toInt() != 0 })
        assertTrue(buf.drop(3700).all { it.toInt() == 0 }, "sample ends after 3600 frames")
        assertEquals(3600, Synth.samples[Synth.SHOT].size)
        assertEquals(14000, Synth.samples[Synth.BOOM].size)
    }
}
