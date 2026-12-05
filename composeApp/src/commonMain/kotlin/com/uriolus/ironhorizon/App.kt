package com.uriolus.ironhorizon

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.uriolus.ironhorizon.core.DisplayList
import com.uriolus.ironhorizon.core.TestScene

/** Mutable frame timing, not Compose state: written by the frame clock, read while drawing. */
private class FrameClock {
    var pendingDt = 0f
    var lastNanos = 0L
    var fpsFrames = 0
    var fpsNanos = 0L
}

@Composable
fun App() {
    val scene = remember { TestScene() }
    val list = remember { DisplayList() }
    val renderer = remember { DisplayListRenderer() }
    val clock = remember { FrameClock() }
    var tick by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        while (true) {
            withFrameNanos { now ->
                if (clock.lastNanos != 0L) {
                    val d = now - clock.lastNanos
                    clock.pendingDt += d / 1e9f
                    clock.fpsFrames++
                    clock.fpsNanos += d
                    if (clock.fpsNanos >= 1_000_000_000L) {
                        status = "M0  ${list.width.toInt()}x${list.height.toInt()}  ${clock.fpsFrames} fps"
                        clock.fpsFrames = 0
                        clock.fpsNanos = 0
                    }
                }
                clock.lastNanos = now
                tick++
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_EXPRESSION") tick // redraw every frame
            val dt = clock.pendingDt.coerceAtMost(0.05f)
            clock.pendingDt = 0f
            scene.frame(dt, list, size.width, size.height)
            with(renderer) { draw(list) }
        }
        BasicText(
            status,
            Modifier.align(Alignment.TopCenter).padding(top = 8.dp),
            style = TextStyle(color = Color(0xFF5AFF78), fontSize = 12.sp),
        )
    }
}
