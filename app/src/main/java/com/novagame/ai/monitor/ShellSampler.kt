package com.novagame.ai.monitor

data class ShellData(
    val fps: Float?,
    val cpuPercent: Int?,
    val gpuPercent: Int?,
    val gamePackage: String?,
    /** true = paket game berasal dari profil; false = ditebak dari aplikasi yang sedang fokus. */
    val fromProfile: Boolean = false,
    val cpuFreqMhz: Int? = null
)

/**
 * Mengambil FPS, CPU, dan GPU lewat perintah shell. [run] mengeksekusi perintah dan
 * mengembalikan keluarannya (null jika gagal). Harus dipanggil dari thread latar belakang.
 */
class ShellSampler(private val run: (String) -> String?) {

    companion object {
        const val GPU_COMMAND =
            "for f in /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage /sys/class/kgsl/kgsl-3d0/gpubusy " +
                "/sys/class/devfreq/*mali*/load /sys/class/devfreq/*gpu*/load " +
                "/sys/kernel/gpu/gpu_busy /sys/kernel/ged/hal/gpu_utilization; do " +
                "[ -r \"\$f\" ] && { echo \"== \$f\"; cat \"\$f\" 2>/dev/null; }; done"
        const val CPU_FREQ_COMMAND = "cat /sys/devices/system/cpu/cpu*/cpufreq/scaling_cur_freq 2>/dev/null"
        const val FOCUS_COMMAND = "dumpsys window | grep mCurrentFocus"
    }

    private var prevCpu: ShellParsers.CpuTimes? = null
    private var layer: String? = null
    private var layerPackage: String? = null

    /** @param pkg paket game dari profil; null = pakai aplikasi yang sedang fokus. */
    fun sample(pkg: String?, ownPackage: String): ShellData {
        val cpu = sampleCpu()
        val gpu = run(GPU_COMMAND)?.let { ShellParsers.parseGpuPercent(it) }

        val target = pkg ?: run(FOCUS_COMMAND)?.let { ShellParsers.parseFocusedPackage(it) }
            ?.takeIf { it != ownPackage }
        val fps = if (target != null) sampleFps(target) else null
        val freq = run(CPU_FREQ_COMMAND)?.let { ShellParsers.parseCpuFreqMhz(it) }
        return ShellData(fps, cpu, gpu, target, fromProfile = pkg != null, cpuFreqMhz = freq)
    }

    /** Dipanggil saat pengambilan sampel dijeda, agar selisih CPU tidak mencakup jeda panjang. */
    fun reset() {
        prevCpu = null
    }

    private fun sampleCpu(): Int? {
        val cur = run("head -n 1 /proc/stat")?.let { ShellParsers.parseProcStat(it) } ?: return null
        val prev = prevCpu
        prevCpu = cur
        return if (prev == null) null else ShellParsers.cpuPercent(prev, cur)
    }

    private fun latencyFps(name: String): Float? {
        if (name.contains('\'')) return null
        val out = run("dumpsys SurfaceFlinger --latency '$name'") ?: return null
        return ShellParsers.parseFpsFromLatency(out)
    }

    private fun sampleFps(pkg: String): Float? {
        val cached = layer
        if (cached != null && layerPackage == pkg) {
            val fps = latencyFps(cached)
            if (fps != null && fps >= 1f) return fps
        }
        // Cari ulang layer game; pilih yang FPS-nya tertinggi.
        val list = run("dumpsys SurfaceFlinger --list") ?: return null
        var bestName: String? = null
        var bestFps = 0f
        for (candidate in ShellParsers.pickLayerCandidates(list, pkg)) {
            val fps = latencyFps(candidate) ?: continue
            if (fps > bestFps) {
                bestFps = fps
                bestName = candidate
            }
        }
        layer = bestName
        layerPackage = pkg
        return if (bestName != null && bestFps >= 1f) bestFps else null
    }
}
