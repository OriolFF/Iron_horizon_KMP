package com.uriolus.ironhorizon

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.pointerInput
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.uriolus.ironhorizon.core.AudioSink
import com.uriolus.ironhorizon.core.Btn
import com.uriolus.ironhorizon.core.DisplayList
import com.uriolus.ironhorizon.core.GS_PAUSE
import com.uriolus.ironhorizon.core.GS_PLAY
import com.uriolus.ironhorizon.core.Game
import com.uriolus.ironhorizon.core.GameConfig
import com.uriolus.ironhorizon.core.GamePlatform
import com.uriolus.ironhorizon.core.Mixer

/** Platform services for the shell: storage, logs, haptics (GamePlatform) plus audio output. */
interface HostServices : GamePlatform {
    /** On-screen touch controls (phones, tablets). */
    val touchUi: Boolean
    /** Start pulling samples from [mixer] on an audio thread. */
    fun startAudio(mixer: Mixer) {}
    fun pauseAudio() {}
    fun resumeAudio() {}
    fun stopAudio() {}
}

/** Owns the game, its mixer and the display list; created once per app/activity. */
class GameController(val host: HostServices, config: GameConfig) {
    val mixer = Mixer(44100)
    val game = Game(config.copy(touchUi = host.touchUi), host, mixer as AudioSink)
    val list = DisplayList()
    private var audioStarted = false

    fun start() {
        if (!audioStarted) { host.startAudio(mixer); audioStarted = true } else host.resumeAudio()
    }

    fun pause() {
        game.onBackground()
        host.pauseAudio()
    }

    fun dispose() {
        host.stopAudio()
        audioStarted = false
    }
}

/** Mutable frame timing, not Compose state: written by the frame clock, read while drawing. */
private class FrameClock {
    var lastGameNanos = 0L
    var pendingMs = 0
    var carryNanos = 0L
}

/** Display refresh above this many Hz is capped to ~60 game frames per second. */
private const val MIN_FRAME_NANOS = 15_500_000L

@Composable
fun App(controller: GameController) {
    val game = controller.game
    val renderer = remember { DisplayListRenderer() }
    val clock = remember { FrameClock() }
    val focus = remember { FocusRequester() }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        runCatching { focus.requestFocus() }
        while (true) {
            withFrameNanos { now ->
                if (clock.lastGameNanos == 0L) {
                    clock.lastGameNanos = now
                    tick++
                } else {
                    val d = now - clock.lastGameNanos
                    if (d >= MIN_FRAME_NANOS) {
                        val total = d + clock.carryNanos
                        clock.pendingMs += (total / 1_000_000L).toInt()
                        clock.carryNanos = total % 1_000_000L
                        clock.lastGameNanos = now
                        tick++
                    }
                }
            }
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { controller.start() }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { controller.pause() }
    DisposableEffect(Unit) { onDispose { controller.dispose() } }

    Box(
        Modifier.fillMaxSize()
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { e ->
                val b = keyToButton(e.key)
                if (b == 0) return@onKeyEvent false
                when (e.type) {
                    KeyEventType.KeyDown -> game.input.down(b)
                    KeyEventType.KeyUp -> game.input.up(b)
                }
                true
            }
            .pointerInput(game) {
                if (game.config.touchUi) touchControls(game) else mouseControls(game)
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_EXPRESSION") tick // redraw on every game frame
            val dt = clock.pendingMs
            clock.pendingMs = 0
            game.frame(dt, controller.list, size.width, size.height)
            with(renderer) { draw(controller.list) }
        }
    }
}

fun keyToButton(k: Key): Int = when (k) {
    Key.DirectionUp, Key.W -> Btn.UP
    Key.DirectionDown, Key.S -> Btn.DOWN
    Key.DirectionLeft, Key.A -> Btn.LEFT
    Key.DirectionRight, Key.D -> Btn.RIGHT
    Key.Z, Key.Spacebar, Key.ButtonA -> Btn.A
    Key.X, Key.ButtonB -> Btn.B
    Key.ShiftLeft, Key.ShiftRight, Key.Tab, Key.ButtonSelect -> Btn.SELECT
    Key.Enter, Key.NumPadEnter, Key.ButtonStart -> Btn.START
    Key.Escape, Key.P -> Btn.MENU
    else -> 0
}

/** Desktop: a mouse button anywhere is the e32 touch (fire; start on the title). */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.mouseControls(game: Game) {
    awaitPointerEventScope {
        while (true) {
            val ev = awaitPointerEvent()
            game.input.touch = ev.changes.any { it.pressed }
        }
    }
}

private const val ROLE_FIRE = 1
private const val ROLE_DRIVE = 2
private const val ROLE_OTHER = 3

/**
 * Phones and tablets: drag anywhere to drive (the touch-down point is neutral; up/down =
 * throttle, left/right = turn; lifting the finger stops), FIRE button bottom right, pause and
 * style buttons top right. Outside play, a tap is START.
 */
private suspend fun androidx.compose.ui.input.pointer.PointerInputScope.touchControls(game: Game) {
    val roles = HashMap<PointerId, Int>()
    awaitPointerEventScope {
        while (true) {
            val ev = awaitPointerEvent()
            val unit = size.height / 320f
            val input = game.input
            val t = game.touchLayout
            for (c in ev.changes) {
                val x = c.position.x / unit
                val y = c.position.y / unit
                if (c.pressed && !c.previousPressed) {
                    val playing = game.state == GS_PLAY
                    val role = when {
                        (playing || game.state == GS_PAUSE) && t.hitPause(x, y) -> { input.tap(Btn.START); ROLE_OTHER }
                        (playing || game.state == GS_PAUSE) && t.hitStyle(x, y) -> { input.tap(Btn.SELECT); ROLE_OTHER }
                        playing && t.hitFire(x, y) -> { input.down(Btn.A); ROLE_FIRE }
                        playing && !input.driveActive -> {
                            input.driveActive = true
                            input.driveX0 = x; input.driveY0 = y; input.driveX = x; input.driveY = y
                            input.dragLX = 0; input.dragLY = 0
                            ROLE_DRIVE
                        }
                        !playing -> { input.tap(Btn.START); ROLE_OTHER }
                        else -> ROLE_OTHER
                    }
                    roles[c.id] = role
                    c.consume()
                } else if (c.pressed) {
                    if (roles[c.id] == ROLE_DRIVE) {
                        input.driveX = x; input.driveY = y
                        input.dragLX = ((x - input.driveX0) / t.dragFull * 512).toInt().coerceIn(-512, 512)
                        input.dragLY = ((y - input.driveY0) / t.dragFull * 512).toInt().coerceIn(-512, 512)
                    }
                    c.consume()
                } else if (c.previousPressed) {
                    when (roles.remove(c.id)) {
                        ROLE_FIRE -> input.up(Btn.A)
                        ROLE_DRIVE -> { input.driveActive = false; input.dragLX = 0; input.dragLY = 0 }
                    }
                    c.consume()
                }
            }
            if (game.state != GS_PLAY) {
                // leaving play (pause, death, game over) drops held controls
                if (input.driveActive) { input.driveActive = false; input.dragLX = 0; input.dragLY = 0 }
                if (input.held and Btn.A != 0 && roles.values.none { it == ROLE_FIRE }) input.up(Btn.A)
            }
        }
    }
}
