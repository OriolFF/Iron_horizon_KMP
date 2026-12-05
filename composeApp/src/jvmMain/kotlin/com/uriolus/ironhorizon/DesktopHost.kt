package com.uriolus.ironhorizon

import com.uriolus.ironhorizon.core.Mixer
import java.util.prefs.Preferences
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine

class DesktopHost(
    override val touchUi: Boolean,
    private val audio: Boolean,
    private val persist: Boolean,
) : HostServices {
    private val prefs = Preferences.userRoot().node("com/uriolus/ironhorizon")
    private val memory = HashMap<String, Int>()

    override fun log(line: String) = println(line)

    override fun readInt(name: String): Int? =
        if (persist) prefs.getInt(name, Int.MIN_VALUE).takeIf { it != Int.MIN_VALUE } else memory[name]

    override fun writeInt(name: String, value: Int) {
        if (persist) { prefs.putInt(name, value); prefs.flush() } else memory[name] = value
    }

    @Volatile private var running = false
    @Volatile private var paused = false
    private var thread: Thread? = null

    override fun startAudio(mixer: Mixer) {
        if (!audio || running) return
        running = true
        thread = Thread({
            val fmt = AudioFormat(mixer.outputRate.toFloat(), 16, 1, true, false)
            val line: SourceDataLine = runCatching { AudioSystem.getSourceDataLine(fmt) }.getOrNull() ?: return@Thread
            line.open(fmt, mixer.outputRate * 2 / 25) // ~40 ms
            line.start()
            val n = 441
            val buf = ShortArray(n)
            val bytes = ByteArray(n * 2)
            while (running) {
                if (paused) { Thread.sleep(10); continue }
                mixer.render(buf, n)
                for (i in 0 until n) {
                    val s = buf[i].toInt()
                    bytes[2 * i] = s.toByte()
                    bytes[2 * i + 1] = (s shr 8).toByte()
                }
                line.write(bytes, 0, bytes.size)
            }
            line.drain()
            line.close()
        }, "IronHorizon-audio").apply { isDaemon = true; start() }
    }

    override fun pauseAudio() { paused = true }
    override fun resumeAudio() { paused = false }
    override fun stopAudio() { running = false }
}
