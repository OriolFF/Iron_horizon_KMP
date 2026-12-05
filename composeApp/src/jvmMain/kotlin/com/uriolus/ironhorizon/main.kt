package com.uriolus.ironhorizon

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.decodeToImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.uriolus.ironhorizon.core.GameConfig
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * Desktop entry point.
 *   (no args)                 open the game window (F11 or Alt+Enter: full screen)
 *   --autoplay                the autopilot plays (fixed 1/60 s steps), restarts after game over
 *   --seed N                  fixed random seed
 *   --showcase M              fixed scene with one of each enemy, render style M (0..2)
 *   --dumb-ai                 AI baseline: no squad play, dodging, cover or lead
 *   --icon                    the app icon scene (no HUD)
 *   --touch                   show the touch controls (to check them on desktop)
 *   --screenshot out.png [--size WxH] [--frames n]
 *                             render n frames (default 60, at 60 fps) offscreen and save the last one
 */
fun main(args: Array<String>) {
    val config = GameConfig(
        autoplay = "--autoplay" in args,
        showcase = args.valueAfter("--showcase")?.toInt() ?: -1,
        seed = args.valueAfter("--seed")?.toInt(),
        dumbAi = "--dumb-ai" in args,
        icon = "--icon" in args,
    )
    val touch = "--touch" in args
    val shot = args.valueAfter("--screenshot")
    if (shot != null) {
        val (w, h) = (args.valueAfter("--size") ?: "1200x800").split("x").map { it.toInt() }
        val frames = args.valueAfter("--frames")?.toInt() ?: 60
        screenshot(File(shot), w, h, frames, GameController(DesktopHost(touch, audio = false, persist = false), config))
        return
    }
    val controller = GameController(DesktopHost(touch, audio = true, persist = true), config)
    application {
        val state = rememberWindowState(width = 1200.dp, height = 800.dp)
        Window(
            onCloseRequest = { controller.dispose(); exitApplication() },
            title = "IRON HORIZON",
            state = state,
            icon = remember { Thread.currentThread().contextClassLoader.getResourceAsStream("icon.png")?.use { BitmapPainter(it.readBytes().decodeToImageBitmap()) } },
            onPreviewKeyEvent = { e ->
                val full = e.key == Key.F11 || (e.key == Key.Enter && e.isAltPressed)
                if (full && e.type == KeyEventType.KeyDown) {
                    state.placement = if (state.placement == WindowPlacement.Fullscreen) WindowPlacement.Floating else WindowPlacement.Fullscreen
                    true
                } else false
            },
        ) {
            App(controller)
        }
    }
}

private fun screenshot(file: File, w: Int, h: Int, frames: Int, controller: GameController) {
    val owner = object : LifecycleOwner {
        val registry = LifecycleRegistry.createUnsafe(this).apply { currentState = Lifecycle.State.RESUMED }
        override val lifecycle: Lifecycle get() = registry
    }
    ImageComposeScene(w, h, Density(1f)) {
        CompositionLocalProvider(LocalLifecycleOwner provides owner) { App(controller) }
    }.use { scene ->
        var image = scene.render(0L)
        for (i in 1..frames) image = scene.render(i * 16_666_667L)
        val png = image.encodeToData(EncodedImageFormat.PNG) ?: error("PNG encoding failed")
        file.absoluteFile.parentFile?.mkdirs()
        file.writeBytes(png.bytes)
        println("wrote ${file.absolutePath} (${w}x$h, $frames frames)")
    }
}

private fun Array<String>.valueAfter(flag: String): String? = indexOf(flag).takeIf { it >= 0 }?.let { getOrNull(it + 1) }
