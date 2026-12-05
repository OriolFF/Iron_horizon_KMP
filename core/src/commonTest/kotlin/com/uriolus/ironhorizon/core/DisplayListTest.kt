package com.uriolus.ironhorizon.core

import kotlin.test.Test
import kotlin.test.assertEquals

class DisplayListTest {
    @Test
    fun growsAndKeepsData() {
        val dl = DisplayList()
        dl.begin(100f, 50f)
        repeat(5000) { dl.line(it.toFloat(), 1f, 2f, 3f, rgb(1, 2, 3), 1f) }
        dl.vgradient(0f, 10f, rgb(0, 0, 0), rgb(255, 128, 1))
        assertEquals(5001, dl.size)
        assertEquals(DisplayList.Op.LINE, dl.ops[4999])
        assertEquals(4999f, dl.data[dl.starts[4999]])
        assertEquals(rgb(255, 128, 1), dl.colors2[5000])
    }
}
