package com.novagame.ai.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GameProfileTest {

    @Test
    fun themeCyclesAndWraps() {
        var theme = NeonTheme.CYAN
        repeat(NeonTheme.values().size) { theme = theme.next() }
        assertEquals(NeonTheme.CYAN, theme)
    }

    @Test
    fun unknownThemeNameFallsBackToCyan() {
        assertEquals(NeonTheme.CYAN, NeonTheme.fromName("tidak-ada"))
        assertEquals(NeonTheme.CYAN, NeonTheme.fromName(null))
        assertEquals(NeonTheme.MAGENTA, NeonTheme.fromName("MAGENTA"))
    }

    @Test
    fun opacityStepsWrapAround() {
        var profile = GameProfile("1", "Free Fire", null, opacityPercent = 95)
        profile = profile.withNextOpacity()
        assertEquals(70, profile.opacityPercent)
        assertEquals(85, profile.withNextOpacity().opacityPercent)
    }

    @Test
    fun withNextThemeKeepsOtherFields() {
        val profile = GameProfile("1", "Free Fire", "com.dts.freefireth", startCollapsed = true)
        val changed = profile.withNextTheme()
        assertEquals(NeonTheme.GREEN, changed.theme)
        assertEquals("com.dts.freefireth", changed.packageId)
        assertEquals(true, changed.startCollapsed)
    }
}
