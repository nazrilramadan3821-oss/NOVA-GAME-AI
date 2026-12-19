package com.novagame.ai.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MetricsTest {

    private fun sample(
        cpu: Int? = null,
        gpu: Int? = null,
        fps: Float? = null,
        fpsEstimated: Boolean = false,
        shell: Boolean = false,
        dumpOnly: Boolean = false,
        freq: Int? = null,
        temp: Float? = 36.5f,
        ramTotal: Long = 8000
    ) = PerfSample(
        timeMs = 1_000L,
        ramTotalMb = ramTotal,
        ramAvailMb = 2000,
        batteryTempC = temp,
        batteryPercent = 80,
        thermalStatus = 0,
        thermalHeadroom = null,
        fps = fps,
        cpuPercent = cpu,
        gpuPercent = gpu,
        shellActive = shell,
        dumpOnly = dumpOnly,
        fpsEstimated = fpsEstimated,
        cpuCores = 8,
        cpuMaxFreqMhz = freq,
        ownCpuPercent = 3,
        ownRamMb = 120,
        gpuRenderer = "Adreno (TM) 650"
    )

    @Test
    fun withoutShizukuCpuGpuFpsAreNotAvailable() {
        val s = sample()
        assertEquals(DataStatus.NA, MetricFormatter.cpu(s).status)
        assertEquals(DataStatus.NA, MetricFormatter.gpu(s).status)
        assertEquals(DataStatus.NA, MetricFormatter.fps(s).status)
        assertEquals("–", MetricFormatter.fps(s).value)
    }

    @Test
    fun ramAndTempAreActual() {
        val s = sample()
        assertEquals(DataStatus.ACTUAL, MetricFormatter.ram(s).status)
        assertEquals("75%", MetricFormatter.ram(s).value)
        assertEquals(DataStatus.ACTUAL, MetricFormatter.temp(s).status)
        assertEquals("36.5°", MetricFormatter.temp(s).value)
    }

    @Test
    fun missingTempAndRamAreNa() {
        val s = sample(temp = null, ramTotal = 0)
        assertEquals(DataStatus.NA, MetricFormatter.temp(s).status)
        assertEquals(DataStatus.NA, MetricFormatter.ram(s).status)
    }

    @Test
    fun rendererNameIsNeverShownAsGpuPercent() {
        val gpu = MetricFormatter.gpu(sample())
        assertEquals("–", gpu.value)
        assertTrue(gpu.detail.contains("bukan beban"))
    }

    @Test
    fun fpsStatusDependsOnHowLayerWasChosen() {
        val actual = MetricFormatter.fps(sample(fps = 59.6f, shell = true))
        assertEquals(DataStatus.ACTUAL, actual.status)
        assertEquals("60", actual.value)
        val guessed = MetricFormatter.fps(sample(fps = 30f, fpsEstimated = true, shell = true))
        assertEquals(DataStatus.ESTIMATED, guessed.status)
    }

    @Test
    fun shellActiveWithoutFpsExplainsGameNotFound() {
        val m = MetricFormatter.fps(sample(shell = true))
        assertEquals(DataStatus.NA, m.status)
        assertTrue(m.detail.contains("game"))
    }

    @Test
    fun cpuFallsBackToFrequencyButNeverInventsLoad() {
        val freqOnly = MetricFormatter.cpu(sample(freq = 2800))
        assertEquals(DataStatus.ACTUAL, freqOnly.status)
        assertEquals("2800MHz", freqOnly.value)
        assertTrue(freqOnly.detail.contains("N/A"))
        assertEquals("42%", MetricFormatter.cpu(sample(cpu = 42, shell = true)).value)
    }

    @Test
    fun dumpModeGivesFpsButStaysNaForCpuAndGpu() {
        val s = sample(fps = 58f, shell = true, dumpOnly = true)
        val fps = MetricFormatter.fps(s)
        assertEquals(DataStatus.ACTUAL, fps.status)
        assertTrue(fps.detail.contains("DUMP"))
        val cpu = MetricFormatter.cpu(s)
        assertEquals(DataStatus.NA, cpu.status)
        assertTrue(cpu.detail.contains("Shizuku"))
        val gpu = MetricFormatter.gpu(s)
        assertEquals(DataStatus.NA, gpu.status)
        assertTrue(gpu.detail.contains("Shizuku"))
    }

    @Test
    fun cpuDetailSeparatesDeviceFromOwnProcess() {
        val text = MetricFormatter.cpuDetail(sample(cpu = 40))
        assertTrue(text.contains("perangkat 40%"))
        assertTrue(text.contains("NOVA sendiri 3%"))
        assertTrue(MetricFormatter.cpuDetail(sample()).contains("perangkat N/A"))
    }

    @Test
    fun stripHasFixedOrderAndStaleStripIsAllNa() {
        assertEquals(listOf("CPU", "GPU", "FPS", "RAM", "TEMP"), MetricFormatter.strip(sample()).map { it.title })
        assertTrue(MetricFormatter.stale().all { it.status == DataStatus.NA && it.value == "–" })
    }

    @Test
    fun ownCpuPercentIsNormalizedByCores() {
        // 2 detik CPU dalam 1 detik di 8 core = 25% kapasitas
        assertEquals(25, MetricMath.ownCpuPercent(2000, 1000, 8))
        assertEquals(0, MetricMath.ownCpuPercent(0, 1000, 8))
        assertEquals(100, MetricMath.ownCpuPercent(50_000, 1000, 8))
        assertNull(MetricMath.ownCpuPercent(100, 0, 8))
        assertNull(MetricMath.ownCpuPercent(-1, 1000, 8))
        assertNull(MetricMath.ownCpuPercent(100, 1000, 0))
    }

    @Test
    fun freshnessWindow() {
        assertTrue(MetricMath.isFresh(10_000, 12_000, 2000))
        assertTrue(MetricMath.isFresh(10_000, 16_000, 2000))
        assertFalse(MetricMath.isFresh(10_000, 16_001, 2000))
        assertFalse(MetricMath.isFresh(10_000, 9_000, 2000)) // jam mundur = tidak dipercaya
    }

    @Test
    fun cpuFreqParsesMaxAndRejectsGarbage() {
        assertEquals(2841, ShellParsers.parseCpuFreqMhz("1804800\n2841600\n300000\n"))
        assertNull(ShellParsers.parseCpuFreqMhz(""))
        assertNull(ShellParsers.parseCpuFreqMhz("Permission denied\n"))
        assertNull(ShellParsers.parseCpuFreqMhz("0\n-5\n"))
    }
}
