package com.uriolus.ironhorizon

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.uriolus.ironhorizon.core.DisplayList
import com.uriolus.ironhorizon.core.DisplayList.Op

/** Replays a [DisplayList] on a Compose canvas. Reuses one Path; no other per-op allocation. */
class DisplayListRenderer {
    private val path = Path()

    fun DrawScope.draw(list: DisplayList) {
        drawRect(Color.Black)
        val d = list.data
        for (i in 0 until list.size) {
            val s = list.starts[i]
            val c = Color(list.colors[i])
            when (list.ops[i]) {
                Op.RECT -> drawRect(c, Offset(d[s], d[s + 1]), Size(d[s + 2], d[s + 3]))
                Op.LINE -> drawLine(c, Offset(d[s], d[s + 1]), Offset(d[s + 2], d[s + 3]), d[s + 4], StrokeCap.Square)
                Op.POLY -> {
                    val n = d[s].toInt()
                    path.reset()
                    path.moveTo(d[s + 1], d[s + 2])
                    for (k in 1 until n) path.lineTo(d[s + 1 + 2 * k], d[s + 2 + 2 * k])
                    path.close()
                    drawPath(path, c)
                }
                Op.VGRADIENT -> {
                    val y0 = d[s]
                    val y1 = d[s + 1]
                    if (y1 > y0) drawRect(
                        Brush.verticalGradient(listOf(c, Color(list.colors2[i])), y0, y1),
                        Offset(0f, y0), Size(list.width, y1 - y0),
                    )
                }
                Op.CIRCLE -> drawCircle(c, d[s + 2], Offset(d[s], d[s + 1]))
                Op.RING -> drawCircle(c, d[s + 2], Offset(d[s], d[s + 1]), style = Stroke(d[s + 3]))
                Op.POINT -> {
                    val h = d[s + 2] * 0.5f
                    drawRect(c, Offset(d[s] - h, d[s + 1] - h), Size(d[s + 2], d[s + 2]))
                }
            }
        }
    }
}
