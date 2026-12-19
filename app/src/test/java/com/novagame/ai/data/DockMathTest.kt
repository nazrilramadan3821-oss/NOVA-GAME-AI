package com.novagame.ai.data

import org.junit.Assert.assertEquals
import org.junit.Test

class DockMathTest {

    @Test
    fun rememberModeSnapsToNearestEdge() {
        assertEquals(DockSide.LEFT, DockMath.sideFor(DockMode.REMEMBER, 300, 2400))
        assertEquals(DockSide.RIGHT, DockMath.sideFor(DockMode.REMEMBER, 1500, 2400))
        assertEquals(DockSide.RIGHT, DockMath.sideFor(DockMode.REMEMBER, 1200, 2400)) // tepat di tengah
    }

    @Test
    fun fixedModeIgnoresWhereItWasDropped() {
        assertEquals(DockSide.LEFT, DockMath.sideFor(DockMode.LEFT, 2300, 2400))
        assertEquals(DockSide.RIGHT, DockMath.sideFor(DockMode.RIGHT, 100, 2400))
    }

    @Test
    fun dockedPositionsTouchTheEdges() {
        assertEquals(0, DockMath.dockedX(DockSide.LEFT, 2400, 400))
        assertEquals(2000, DockMath.dockedX(DockSide.RIGHT, 2400, 400))
        assertEquals(0, DockMath.dockedX(DockSide.RIGHT, 300, 400)) // layar lebih sempit dari widget
    }

    @Test
    fun yIsKeptInsideTheScreen() {
        assertEquals(20, DockMath.clampY(-50, 1080, 90, 20))
        assertEquals(970, DockMath.clampY(5000, 1080, 90, 20))
        assertEquals(500, DockMath.clampY(500, 1080, 90, 20))
    }

    @Test
    fun yFractionSurvivesRotation() {
        val f = DockMath.yToFraction(500, 1080, 90, 20)
        val back = DockMath.yFromFraction(f, 1080, 90, 20)
        assertEquals(500f, back.toFloat(), 1f)
        // layar berubah tinggi (rotasi): posisi relatif tetap, tidak keluar layar
        val y2 = DockMath.yFromFraction(f, 2400, 90, 20)
        assertEquals(true, y2 in 20..2290)
        assertEquals(0f, DockMath.yToFraction(20, 1080, 90, 20), 0.001f)
        assertEquals(1f, DockMath.yToFraction(970, 1080, 90, 20), 0.001f)
    }

    @Test
    fun namesParseSafely() {
        assertEquals(DockMode.REMEMBER, DockMode.fromName(null))
        assertEquals(DockMode.LEFT, DockMode.fromName("left"))
        assertEquals(DockSide.RIGHT, DockSide.fromName("sesuatu"))
        assertEquals(DockSide.LEFT, DockSide.fromName("LEFT"))
    }
}
