package com.novagame.ai.ai

import com.novagame.ai.advice.PerfSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalRuleAssistantTest {

    private val assistant = LocalRuleAssistant()
    private val snapshot = PerfSnapshot(60, 4000, 1600, 36f, 0)

    @Test
    fun refusesCheatRequests() {
        assertEquals(LocalRuleAssistant.CHEAT_REFUSAL, assistant.answer("cara pasang aimbot", snapshot))
        assertEquals(LocalRuleAssistant.CHEAT_REFUSAL, assistant.answer("ada wallhack?", snapshot))
    }

    @Test
    fun fpsQuestionAdmitsFpsUnavailable() {
        val answer = assistant.answer("fps saya berapa?", snapshot)
        assertTrue(answer.contains("tidak tersedia"))
    }

    @Test
    fun fpsQuestionReportsMeasuredFpsWhenAvailable() {
        val answer = assistant.answer("fps saya berapa?", snapshot.copy(fps = 58.4f))
        assertTrue(answer.contains("58"))
        assertTrue(answer.contains("perkiraan"))
    }

    @Test
    fun ramAnswerLabelsSystemStatistic() {
        val answer = assistant.answer("ram", snapshot)
        assertTrue(answer.contains("60%"))
        assertTrue(answer.contains("bukan RAM game"))
    }

    @Test
    fun strategyTipsStateTheyAreGeneric() {
        val answer = assistant.answer("tips strategi", snapshot)
        assertTrue(answer.contains("tidak membaca layar"))
    }

    @Test
    fun missingTemperatureShowsUnavailable() {
        val answer = assistant.answer("suhu", snapshot.copy(batteryTempC = null))
        assertTrue(answer.contains("Tidak tersedia"))
    }
}
