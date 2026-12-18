package com.novagame.ai.advice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommenderTest {

    private fun snap(ram: Int, temp: Float?, thermal: Int?) =
        PerfSnapshot(ram, 8000, 8000L * (100 - ram) / 100, temp, thermal)

    @Test
    fun highRamMentionsRam() {
        val tips = Recommender.advise(snap(90, 30f, 0))
        assertTrue(tips.first().contains("RAM"))
    }

    @Test
    fun highTemperatureMentionsTemperature() {
        val tips = Recommender.advise(snap(40, 44f, 0))
        assertTrue(tips.first().contains("Suhu"))
    }

    @Test
    fun missingSensorsDoNotCrashAndKeepFpsNote() {
        val tips = Recommender.advise(snap(40, null, null))
        assertEquals(Recommender.FPS_NOTE, tips.last())
        assertTrue(tips.first().contains("normal"))
    }

    @Test
    fun thermalLabelForNullIsUnavailable() {
        assertEquals("Tidak tersedia", ThermalLabels.name(null))
    }
}
