package com.novagame.ai.monitor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellSamplerTest {

    private val pkg = "com.dts.freefireth"
    private val layerName = "SurfaceView[$pkg/$pkg.Main](BLAST)#0"

    private fun latency(fps: Int, frames: Int = 120): String {
        val period = 1_000_000_000L / fps
        val sb = StringBuilder("$period\n")
        for (i in 0 until frames) {
            val t = 5_000_000_000L + i * period
            sb.append("$t $t $t\n")
        }
        return sb.toString()
    }

    private fun timestats(frames: Long) =
        "SurfaceFlinger TimeStats:\ntotalFrames = 999\n\nlayerName = $layerName\npackageName = $pkg\ntotalFrames = $frames\ndroppedFrames = 0\n"

    /** Fake shell dengan pencatat perintah. */
    private class Fake(val responses: (String) -> String?) {
        val calls = mutableListOf<String>()
        val run: (String) -> String? = { cmd -> calls += cmd; responses(cmd) }
    }

    @Test
    fun fpsFromLatencyWhenAvailable() {
        val fake = Fake { cmd ->
            when {
                cmd == ShellSampler.LIST_COMMAND -> layerName
                cmd.contains("--latency") -> latency(60)
                else -> ""
            }
        }
        val data = ShellSampler(fake.run, { 1_000L }).sample(pkg, "com.novagame.ai")
        assertEquals(60f, data.fps!!, 1f)
        assertEquals(ShellSampler.SOURCE_LATENCY, data.fpsSource)
        assertNull(data.fpsReason)
    }

    @Test
    fun noLayerGivesReasonAndNoNumber() {
        val fake = Fake { cmd -> if (cmd == ShellSampler.LIST_COMMAND) "Task=1#0\n" else "" }
        val data = ShellSampler(fake.run, { 1_000L }).sample(pkg, "com.novagame.ai")
        assertNull(data.fps)
        assertNull(data.fpsSource)
        assertTrue(data.fpsReason!!.contains("layer game"))
    }

    @Test
    fun emptyLatencyFallsBackToTimestatsAcrossTwoReads() {
        var now = 1_000L
        var frames = 1_000L
        val fake = Fake { cmd ->
            when {
                cmd == ShellSampler.LIST_COMMAND -> layerName
                cmd.contains("--latency") -> "16666666\n0 0 0\n0 0 0\n"
                cmd == ShellSampler.TIMESTATS_DUMP -> timestats(frames)
                else -> ""
            }
        }
        val sampler = ShellSampler(fake.run, { now })

        val first = sampler.sample(pkg, "com.novagame.ai")
        assertNull(first.fps)
        assertTrue(first.fpsReason!!.contains("timestats"))
        assertTrue(fake.calls.contains(ShellSampler.TIMESTATS_ENABLE))

        now += 2_000L
        frames += 120L // 120 frame dalam 2 detik = 60 FPS
        val second = sampler.sample(pkg, "com.novagame.ai")
        assertEquals(60f, second.fps!!, 1f)
        assertEquals(ShellSampler.SOURCE_TIMESTATS, second.fpsSource)
    }

    @Test
    fun failedDiscoveryIsRateLimited() {
        var now = 1_000L
        val fake = Fake { cmd -> if (cmd == ShellSampler.LIST_COMMAND) "Task=1#0\n" else "" }
        val sampler = ShellSampler(fake.run, { now })
        sampler.sample(pkg, "x")
        val listCallsAfterFirst = fake.calls.count { it == ShellSampler.LIST_COMMAND }
        now += 2_000L
        sampler.sample(pkg, "x")
        now += 2_000L
        sampler.sample(pkg, "x")
        assertEquals(listCallsAfterFirst, fake.calls.count { it == ShellSampler.LIST_COMMAND })
        now += ShellSampler.DISCOVERY_RETRY_MS
        sampler.sample(pkg, "x")
        assertEquals(listCallsAfterFirst + 1, fake.calls.count { it == ShellSampler.LIST_COMMAND })
    }

    @Test
    fun unreadableGpuGivesReasonAndIsRetriedRarely() {
        var now = 1_000L
        val fake = Fake { "" }
        val sampler = ShellSampler(fake.run, { now })
        val first = sampler.sample(pkg, "x")
        assertNull(first.gpuPercent)
        assertNotNull(first.gpuReason)
        val gpuCalls = fake.calls.count { it == ShellSampler.GPU_COMMAND }
        now += 2_000L
        sampler.sample(pkg, "x")
        assertEquals(gpuCalls, fake.calls.count { it == ShellSampler.GPU_COMMAND })
    }

    @Test
    fun unknownGpuFormatSaysFormatUnknown() {
        val fake = Fake { cmd ->
            if (cmd == ShellSampler.GPU_COMMAND) "== /sys/kernel/ged/hal/gpu_utilization\n78 78 100\n" else ""
        }
        val data = ShellSampler(fake.run, { 1_000L }).sample(pkg, "x")
        assertNull(data.gpuPercent)
        assertTrue(data.gpuReason!!.contains("formatnya belum dikenal"))
    }

    @Test
    fun noTargetPackageGivesReasonNotZero() {
        val fake = Fake { "" }
        val data = ShellSampler(fake.run, { 1_000L }).sample(null, "com.novagame.ai")
        assertNull(data.fps)
        assertTrue(data.fpsReason!!.contains("tidak ada game"))
    }

    @Test
    fun timestatsParserIgnoresGlobalTotalFrames() {
        val map = ShellParsers.parseTimeStats(timestats(77))
        assertEquals(1, map.size)
        assertEquals(77L, map[layerName])
        assertTrue(ShellParsers.parseTimeStats("bukan data").isEmpty())
    }
}
