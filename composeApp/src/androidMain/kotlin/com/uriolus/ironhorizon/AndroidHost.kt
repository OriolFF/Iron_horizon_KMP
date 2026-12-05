package com.uriolus.ironhorizon

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import com.uriolus.ironhorizon.core.HAPTIC_DEATH
import com.uriolus.ironhorizon.core.HAPTIC_FIRE
import com.uriolus.ironhorizon.core.HAPTIC_HIT
import com.uriolus.ironhorizon.core.Mixer

class AndroidHost(context: Context) : HostServices {
    private val prefs = context.getSharedPreferences("ironhorizon", Context.MODE_PRIVATE)
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= 31)
        (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as VibratorManager?)?.defaultVibrator
    else @Suppress("DEPRECATION") (context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator?)

    override val touchUi = true

    override fun log(line: String) { Log.i("IronHorizon", line) }

    override fun readInt(name: String): Int? = if (prefs.contains(name)) prefs.getInt(name, 0) else null

    override fun writeInt(name: String, value: Int) { prefs.edit().putInt(name, value).apply() }

    override fun haptic(kind: Int) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        val effect = when (kind) {
            HAPTIC_FIRE -> VibrationEffect.createOneShot(12, 90)
            HAPTIC_HIT -> VibrationEffect.createOneShot(45, 200)
            HAPTIC_DEATH -> VibrationEffect.createOneShot(260, 255)
            else -> return
        }
        runCatching { v.vibrate(effect) }
    }

    @Volatile private var running = false
    @Volatile private var paused = false
    private var thread: Thread? = null

    override fun startAudio(mixer: Mixer) {
        if (running) return
        running = true
        thread = Thread({
            val rate = mixer.outputRate
            val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val track = AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
                .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(min, rate * 2 / 25))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
            track.play()
            val n = 256
            val buf = ShortArray(n)
            var playing = true
            while (running) {
                if (paused) {
                    if (playing) { track.pause(); track.flush(); playing = false }
                    Thread.sleep(20)
                    continue
                }
                if (!playing) { track.play(); playing = true }
                mixer.render(buf, n)
                track.write(buf, 0, n)
            }
            track.stop()
            track.release()
        }, "IronHorizon-audio").apply { priority = Thread.MAX_PRIORITY; start() }
    }

    override fun pauseAudio() { paused = true }
    override fun resumeAudio() { paused = false }
    override fun stopAudio() { running = false }
}
