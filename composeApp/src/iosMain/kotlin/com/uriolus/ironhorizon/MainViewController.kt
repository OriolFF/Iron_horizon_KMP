package com.uriolus.ironhorizon

import androidx.compose.ui.window.ComposeUIViewController
import com.uriolus.ironhorizon.core.GameConfig
import platform.Foundation.NSProcessInfo

/**
 * Debug launch arguments (Xcode scheme or `xcrun simctl launch <dev> com.uriolus.ironhorizon -autoplay -seed 7`):
 *   -autoplay  -seed N  -showcase M  -dumbAi
 */
private val controller: GameController by lazy {
    @Suppress("UNCHECKED_CAST")
    val args = (NSProcessInfo.processInfo.arguments as List<String>)
    fun after(flag: String) = args.indexOf(flag).takeIf { it >= 0 }?.let { args.getOrNull(it + 1) }
    GameController(
        IosHost(),
        GameConfig(
            autoplay = "-autoplay" in args,
            showcase = after("-showcase")?.toIntOrNull() ?: -1,
            seed = after("-seed")?.toIntOrNull(),
            dumbAi = "-dumbAi" in args,
        ),
    )
}

fun MainViewController() = ComposeUIViewController { App(controller) }
