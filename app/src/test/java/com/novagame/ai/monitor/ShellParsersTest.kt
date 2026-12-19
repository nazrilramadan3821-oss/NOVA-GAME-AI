package com.novagame.ai.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ShellParsersTest {

    @Test
    fun cpuPercentFromTwoProcStatReads() {
        val a = ShellParsers.parseProcStat("cpu  100 0 100 800 0 0 0 0 0 0")!!
        val b = ShellParsers.parseProcStat("cpu  200 0 200 1000 0 0 0 0 0 0")!!
        // selisih total = 500, idle = 200 -> terpakai 300/500 = 60%
        assertEquals(60, ShellParsers.cpuPercent(a, b))
    }

    @Test
    fun cpuPercentIsNullWithoutProgress() {
        val a = ShellParsers.parseProcStat("cpu  1 1 1 1")!!
        assertNull(ShellParsers.cpuPercent(a, a))
    }

    @Test
    fun procStatGarbageIsNull() {
        assertNull(ShellParsers.parseProcStat("bukan data"))
        assertNull(ShellParsers.parseProcStat(""))
    }

    @Test
    fun fpsFromSixtyFramesPerSecond() {
        val period = 16_666_666L
        val start = 5_000_000_000L
        val sb = StringBuilder("$period\n")
        for (i in 0..119) {
            val t = start + i * period
            sb.append("$t $t $t\n")
        }
        val fps = ShellParsers.parseFpsFromLatency(sb.toString())!!
        assertEquals(60f, fps, 1f)
    }

    @Test
    fun fpsIgnoresPendingAndEmptyEntries() {
        val period = 33_333_333L
        val start = 9_000_000_000L
        val sb = StringBuilder("$period\n")
        for (i in 0..59) {
            val t = start + i * period
            sb.append("$t $t $t\n")
        }
        sb.append("0 0 0\n")
        sb.append("${Long.MAX_VALUE} ${Long.MAX_VALUE} ${Long.MAX_VALUE}\n")
        val fps = ShellParsers.parseFpsFromLatency(sb.toString())!!
        assertEquals(30f, fps, 1f)
    }

    @Test
    fun fpsIsNullWhenNoValidFrames() {
        assertNull(ShellParsers.parseFpsFromLatency("16666666\n0 0 0\n0 0 0\n"))
        assertNull(ShellParsers.parseFpsFromLatency(""))
    }

    @Test
    fun focusedPackageIsParsed() {
        val text = "  mCurrentFocus=Window{abc123 u0 com.dts.freefireth/com.dts.freefireth.FFMainActivity}"
        assertEquals("com.dts.freefireth", ShellParsers.parseFocusedPackage(text))
        assertNull(ShellParsers.parseFocusedPackage("mCurrentFocus=null"))
    }

    @Test
    fun layerCandidatesPreferSurfaceView() {
        val list = """
            Task=12#0
            com.dts.freefireth/com.dts.freefireth.FFMainActivity#0
            SurfaceView[com.dts.freefireth/com.dts.freefireth.FFMainActivity](BLAST)#0
            Background for SurfaceView[com.dts.freefireth/com.dts.freefireth.FFMainActivity]#0
            com.other.app/com.other.Main#0
        """.trimIndent()
        val result = ShellParsers.pickLayerCandidates(list, "com.dts.freefireth")
        assertEquals(2, result.size)
        assertEquals(true, result.first().startsWith("SurfaceView"))
    }

    @Test
    fun gpuFromKgslPercentage() {
        assertEquals(37, ShellParsers.parseGpuPercent("== /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage\n37 %\n"))
    }

    @Test
    fun gpuFromKgslBusyTotal() {
        assertEquals(25, ShellParsers.parseGpuPercent("== /sys/class/kgsl/kgsl-3d0/gpubusy\n 250 1000\n"))
    }

    @Test
    fun gpuFromDevfreqLoad() {
        assertEquals(12, ShellParsers.parseGpuPercent("== /sys/class/devfreq/13000000.mali/load\n12@600000000Hz\n"))
    }

    @Test
    fun gpuUnknownFormatIsNotGuessed() {
        assertNull(ShellParsers.parseGpuPercent("== /sys/kernel/ged/hal/gpu_utilization\n78 78 100\n"))
        assertNull(ShellParsers.parseGpuPercent(""))
        assertNotNull(ShellParsers.parseGpuPercent("== /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage\n0 %"))
    }
}
