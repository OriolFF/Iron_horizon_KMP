@file:OptIn(ExperimentalForeignApi::class)

package com.uriolus.ironhorizon

import com.uriolus.ironhorizon.core.HAPTIC_DEATH
import com.uriolus.ironhorizon.core.HAPTIC_FIRE
import com.uriolus.ironhorizon.core.HAPTIC_HIT
import com.uriolus.ironhorizon.core.Mixer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.get
import kotlinx.cinterop.pointed
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import platform.AVFAudio.AVAudioEngine
import platform.AVFAudio.AVAudioFormat
import platform.AVFAudio.AVAudioSession
import platform.AVFAudio.AVAudioSessionCategoryAmbient
import platform.AVFAudio.AVAudioSourceNode
import platform.AVFAudio.setActive
import platform.Foundation.NSUserDefaults
import platform.UIKit.UIImpactFeedbackGenerator
import platform.UIKit.UIImpactFeedbackStyle

class IosHost : HostServices {
    private val defaults = NSUserDefaults.standardUserDefaults

    override val touchUi = true

    override fun log(line: String) = println(line)

    override fun readInt(name: String): Int? =
        if (defaults.objectForKey(name) != null) defaults.integerForKey(name).toInt() else null

    override fun writeInt(name: String, value: Int) = defaults.setInteger(value.toLong(), name)

    private val light = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleLight)
    private val medium = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleMedium)
    private val heavy = UIImpactFeedbackGenerator(UIImpactFeedbackStyle.UIImpactFeedbackStyleHeavy)

    override fun haptic(kind: Int) {
        when (kind) {
            HAPTIC_FIRE -> light.impactOccurred()
            HAPTIC_HIT -> medium.impactOccurred()
            HAPTIC_DEATH -> heavy.impactOccurred()
        }
    }

    private var engine: AVAudioEngine? = null
    private val buf = ShortArray(8192)

    override fun startAudio(mixer: Mixer) {
        if (engine != null) return
        val session = AVAudioSession.sharedInstance()
        session.setCategory(AVAudioSessionCategoryAmbient, null) // respects the silent switch, mixes with music
        session.setActive(true, null)
        val format = AVAudioFormat(standardFormatWithSampleRate = mixer.outputRate.toDouble(), channels = 1u)
        val node = AVAudioSourceNode(format = format) { _, _, frameCount, abl ->
            val n = minOf(frameCount.toInt(), buf.size)
            mixer.render(buf, n)
            val list = abl!!.pointed
            val out = list.mBuffers[0].mData!!.reinterpret<FloatVar>()
            for (i in 0 until n) out[i] = buf[i] / 32768f
            0
        }
        val e = AVAudioEngine()
        e.attachNode(node)
        e.connect(node, to = e.mainMixerNode, format = format)
        e.prepare()
        e.startAndReturnError(null)
        engine = e
    }

    override fun pauseAudio() { engine?.pause() }
    override fun resumeAudio() { engine?.startAndReturnError(null) }
    override fun stopAudio() { engine?.stop(); engine = null }
}
