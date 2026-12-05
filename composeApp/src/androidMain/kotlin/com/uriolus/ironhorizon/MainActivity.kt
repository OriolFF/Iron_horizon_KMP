package com.uriolus.ironhorizon

import android.os.Build
import android.os.Bundle
import android.view.InputDevice
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.uriolus.ironhorizon.core.Btn
import com.uriolus.ironhorizon.core.GS_PLAY
import com.uriolus.ironhorizon.core.GameConfig

/**
 * Debug launch flags (adb):
 *   adb shell am start -n com.uriolus.ironhorizon/.MainActivity --ez autoplay true --ei seed 7 --ei showcase 1 --ez dumbAi true
 */
class MainActivity : ComponentActivity() {
    private lateinit var controller: GameController

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val config = GameConfig(
            autoplay = intent.getBooleanExtra("autoplay", false),
            showcase = intent.getIntExtra("showcase", -1),
            seed = if (intent.hasExtra("seed")) intent.getIntExtra("seed", 1) else null,
            dumbAi = intent.getBooleanExtra("dumbAi", false),
        )
        controller = GameController(AndroidHost(applicationContext), config)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.attributes = window.attributes.apply {
            preferredRefreshRate = 60f // the game runs at 60 fps; don't drive a 120 Hz panel
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                // draw under the camera cutout too: the game uses the whole screen
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                else WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        hideSystemBars()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // Back pauses a running game; anywhere else it leaves the app
                if (controller.game.state == GS_PLAY) controller.game.input.tap(Btn.MENU) else finish()
            }
        })
        setContent { App(controller) }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /** Gamepad sticks and hats. */
    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (ev.isFromSource(InputDevice.SOURCE_JOYSTICK) && ev.action == MotionEvent.ACTION_MOVE) {
            val input = controller.game.input
            input.padLX = (ev.getAxisValue(MotionEvent.AXIS_X) * 512).toInt()
            input.padLY = (ev.getAxisValue(MotionEvent.AXIS_Y) * 512).toInt()
            val hx = ev.getAxisValue(MotionEvent.AXIS_HAT_X)
            val hy = ev.getAxisValue(MotionEvent.AXIS_HAT_Y)
            setHat(hx < -0.5f, Btn.LEFT); setHat(hx > 0.5f, Btn.RIGHT)
            setHat(hy < -0.5f, Btn.UP); setHat(hy > 0.5f, Btn.DOWN)
            return true
        }
        return super.dispatchGenericMotionEvent(ev)
    }

    private val hatHeld = IntArray(1)
    private fun setHat(on: Boolean, b: Int) {
        val input = controller.game.input
        val was = hatHeld[0] and b != 0
        if (on && !was) { input.down(b); hatHeld[0] = hatHeld[0] or b }
        if (!on && was) { input.up(b); hatHeld[0] = hatHeld[0] and b.inv() }
    }

    private fun hideSystemBars() {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
    }

}
