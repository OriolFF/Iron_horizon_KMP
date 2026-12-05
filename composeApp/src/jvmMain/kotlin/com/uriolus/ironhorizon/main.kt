package com.uriolus.ironhorizon

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.use
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import org.jetbrains.skia.EncodedImageFormat
import java.io.File

/**
 * Desktop entry point.
 *   (no args)                         open the game window
 *   --screenshot out.png [--size WxH] [--frames n]
 *                                     render n frames (default 60, at 60 fps) offscreen and save the last one
 */
fun main(args: Array<String>) {
    val shot = args.valueAfter("--screenshot")
    if (shot != null) {
        val (w, h) = (args.valueAfter("--size") ?: "1200x800").split("x").map { it.toInt() }
        val frames = args.valueAfter("--frames")?.toInt() ?: 60
        screenshot(File(shot), w, h, frames)
        return
    }
    application {
        Window(
            onCloseRequest = ::exitApplication,
            title = "IRON HORIZON",
            state = rememberWindowState(width = 1200.dp, height = 800.dp),
        ) {
            App()
        }
    }
}

private fun screenshot(file: File, w: Int, h: Int, frames: Int) {
    ImageComposeScene(w, h, Density(1f)) { App() }.use { scene ->
        var image = scene.render(0L)
        for (i in 1..frames) image = scene.render(i * 16_666_667L)
        val png = image.encodeToData(EncodedImageFormat.PNG) ?: error("PNG encoding failed")
        file.absoluteFile.parentFile?.mkdirs()
        file.writeBytes(png.bytes)
        println("wrote ${file.absolutePath} (${w}x$h, $frames frames)")
    }
}

private fun Array<String>.valueAfter(flag: String): String? = indexOf(flag).takeIf { it >= 0 }?.let { getOrNull(it + 1) }
