package com.novagame.ai.monitor

data class ShellData(
    val fps: Float?,
    val cpuPercent: Int?,
    val gpuPercent: Int?,
    val gamePackage: String?,
    /** true = paket game berasal dari profil; false = ditebak dari aplikasi yang sedang fokus. */
    val fromProfile: Boolean = false,
    val cpuFreqMhz: Int? = null,
    /** Metode pengukuran FPS yang dipakai, null jika FPS tidak tersedia. */
    val fpsSource: String? = null,
    /** Alasan FPS tidak tersedia, null jika FPS terbaca. */
    val fpsReason: String? = null,
    /** Alasan GPU tidak tersedia, null jika GPU terbaca. */
    val gpuReason: String? = null
)

/**
 * Mengambil FPS, CPU, dan GPU lewat perintah shell. [run] mengeksekusi perintah dan
 * mengembalikan keluarannya (null jika gagal). Harus dipanggil dari thread latar belakang.
 *
 * FPS dicoba bertingkat: (1) `SurfaceFlinger --latency` pada layer game, (2) `--timestats`
 * (selisih totalFrames). Tidak ada angka bawaan: jika keduanya gagal, FPS null beserta alasan.
 * Pencarian ulang layer dan pembacaan GPU yang gagal dibatasi (backoff) agar hemat baterai.
 */
class ShellSampler(
    private val run: (String) -> String?,
    private val nowMs: () -> Long = { System.currentTimeMillis() }
) {

    companion object {
        const val GPU_COMMAND =
            "for f in /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage /sys/class/kgsl/kgsl-3d0/gpubusy " +
                "/sys/class/devfreq/*mali*/load /sys/class/devfreq/*gpu*/load " +
                "/sys/kernel/gpu/gpu_busy /sys/kernel/ged/hal/gpu_utilization; do " +
                "[ -r \"\$f\" ] && { echo \"== \$f\"; cat \"\$f\" 2>/dev/null; }; done"
        const val CPU_FREQ_COMMAND = "cat /sys/devices/system/cpu/cpu*/cpufreq/scaling_cur_freq 2>/dev/null"
        const val FOCUS_COMMAND = "dumpsys window | grep mCurrentFocus"
        const val LIST_COMMAND = "dumpsys SurfaceFlinger --list"
        const val TIMESTATS_ENABLE = "dumpsys SurfaceFlinger --timestats -enable"
        const val TIMESTATS_DISABLE = "dumpsys SurfaceFlinger --timestats -disable"
        const val TIMESTATS_DUMP = "dumpsys SurfaceFlinger --timestats -dump -maxlayers 30"

        const val SOURCE_LATENCY = "SurfaceFlinger latency"
        const val SOURCE_TIMESTATS = "SurfaceFlinger timestats"

        const val DISCOVERY_RETRY_MS = 10_000L
        const val GPU_RETRY_MS = 30_000L
    }

    private class FpsResult(val fps: Float?, val source: String?, val reason: String?)

    private var prevCpu: ShellParsers.CpuTimes? = null

    private var layer: String? = null
    private var layerPackage: String? = null
    private var nextDiscoveryAt = 0L
    private var lastFpsReason: String? = null

    private var timestatsEnabled = false
    private var prevStatsTime = 0L
    private var prevStats: Map<String, Long> = emptyMap()

    private var gpuRetryAt = 0L
    private var lastGpuReason: String? = null

    /** @param pkg paket game dari profil; null = pakai aplikasi yang sedang fokus. */
    fun sample(pkg: String?, ownPackage: String): ShellData {
        val now = nowMs()
        val cpu = sampleCpu()
        val gpu = sampleGpu(now)

        val target = pkg ?: run(FOCUS_COMMAND)?.let { ShellParsers.parseFocusedPackage(it) }
            ?.takeIf { it != ownPackage }
        val fps = if (target != null) {
            sampleFps(target, now)
        } else {
            FpsResult(null, null, "tidak ada game terdeteksi (buka game atau pilih profil dengan package ID)")
        }
        val freq = run(CPU_FREQ_COMMAND)?.let { ShellParsers.parseCpuFreqMhz(it) }
        return ShellData(
            fps = fps.fps,
            cpuPercent = cpu,
            gpuPercent = gpu.first,
            gamePackage = target,
            fromProfile = pkg != null,
            cpuFreqMhz = freq,
            fpsSource = fps.source,
            fpsReason = fps.reason,
            gpuReason = gpu.second
        )
    }

    /** Dipanggil saat pengambilan sampel dijeda, agar selisih CPU/frame tidak mencakup jeda panjang. */
    fun reset() {
        prevCpu = null
        prevStats = emptyMap()
        prevStatsTime = 0L
    }

    /** Mematikan statistik timestats yang kita aktifkan. Panggil dari thread latar belakang. */
    fun shutdown() {
        if (timestatsEnabled) {
            run(TIMESTATS_DISABLE)
            timestatsEnabled = false
        }
    }

    private fun sampleCpu(): Int? {
        val cur = run("head -n 1 /proc/stat")?.let { ShellParsers.parseProcStat(it) } ?: return null
        val prev = prevCpu
        prevCpu = cur
        return if (prev == null) null else ShellParsers.cpuPercent(prev, cur)
    }

    private fun sampleGpu(now: Long): Pair<Int?, String?> {
        if (now < gpuRetryAt) return null to lastGpuReason
        val out = run(GPU_COMMAND)
        val percent = out?.let { ShellParsers.parseGpuPercent(it) }
        if (percent != null) {
            gpuRetryAt = 0L
            lastGpuReason = null
            return percent to null
        }
        val readable = out?.contains("== ") == true
        val reason = if (readable) {
            "file sensor GPU terbaca tapi formatnya belum dikenal (lihat Diagnostik)"
        } else {
            "tidak ada file sensor GPU yang bisa dibaca shell di HP ini (lihat Diagnostik)"
        }
        gpuRetryAt = now + GPU_RETRY_MS
        lastGpuReason = reason
        return null to reason
    }

    private fun latencyFps(name: String): Float? {
        if (name.contains('\'')) return null
        val out = run("dumpsys SurfaceFlinger --latency '$name'") ?: return null
        return ShellParsers.parseFpsFromLatency(out)
    }

    private fun sampleFps(pkg: String, now: Long): FpsResult {
        // 1) Layer yang sudah dikenal: satu panggilan murah per siklus.
        val cached = layer
        if (cached != null && layerPackage == pkg) {
            val fps = latencyFps(cached)
            if (fps != null && fps >= 1f) return FpsResult(fps, SOURCE_LATENCY, null)
        }

        // 2) timestats, jika sudah diaktifkan sebelumnya.
        timestatsFps(pkg, now)?.let { return FpsResult(it, SOURCE_TIMESTATS, null) }

        // 3) Pencarian ulang dibatasi supaya tidak membebani HP saat metode gagal.
        if (now < nextDiscoveryAt) {
            return FpsResult(null, null, lastFpsReason ?: "sedang mencari layer game")
        }
        nextDiscoveryAt = now + DISCOVERY_RETRY_MS

        val list = run(LIST_COMMAND)
        if (list.isNullOrBlank()) {
            return fail("perintah dumpsys SurfaceFlinger tidak mengembalikan data (akses ditolak atau timeout)")
        }
        val candidates = ShellParsers.pickLayerCandidates(list, pkg)
        if (candidates.isEmpty()) {
            layer = null
            return fail("layer game ($pkg) tidak ada di SurfaceFlinger; pastikan game sedang tampil")
        }

        var bestName: String? = null
        var bestFps = 0f
        for (candidate in candidates) {
            val fps = latencyFps(candidate) ?: continue
            if (fps > bestFps) {
                bestFps = fps
                bestName = candidate
            }
        }
        if (bestName != null && bestFps >= 1f) {
            layer = bestName
            layerPackage = pkg
            lastFpsReason = null
            return FpsResult(bestFps, SOURCE_LATENCY, null)
        }

        // 4) Fallback: aktifkan timestats; FPS baru tersedia setelah dua pembacaan.
        layer = null
        if (!timestatsEnabled) {
            run(TIMESTATS_ENABLE)
            timestatsEnabled = true
        }
        timestatsFps(pkg, now)?.let { return FpsResult(it, SOURCE_TIMESTATS, null) }
        return fail(
            "SurfaceFlinger --latency kosong untuk layer game (umum di Android 12+); " +
                "timestats sedang mengumpulkan data"
        )
    }

    private fun fail(reason: String): FpsResult {
        lastFpsReason = reason
        return FpsResult(null, null, reason)
    }

    /** FPS dari selisih totalFrames antara dua pembacaan timestats. */
    private fun timestatsFps(pkg: String, now: Long): Float? {
        if (!timestatsEnabled) return null
        val out = run(TIMESTATS_DUMP) ?: return null
        val stats = ShellParsers.parseTimeStats(out).filterKeys { it.contains(pkg) }
        val prev = prevStats
        val prevTime = prevStatsTime
        prevStats = stats
        prevStatsTime = now
        if (stats.isEmpty() || prev.isEmpty()) return null
        val seconds = (now - prevTime) / 1000f
        if (seconds < 0.5f) return null
        var best = 0f
        for ((name, frames) in stats) {
            val before = prev[name] ?: continue
            val delta = frames - before
            if (delta > 0) best = maxOf(best, delta / seconds)
        }
        return if (best >= 1f) best else null
    }
}
