package com.novagame.ai.monitor

/**
 * Parser murni (tanpa Android API) untuk keluaran perintah shell, supaya bisa diuji unit test.
 * Semua fungsi mengembalikan null jika format tidak dikenali: tidak ada angka karangan.
 */
object ShellParsers {

    data class CpuTimes(val idle: Long, val total: Long)

    fun parseProcStat(text: String): CpuTimes? {
        val line = text.lineSequence().map { it.trim() }.firstOrNull { it.startsWith("cpu ") } ?: return null
        val nums = line.split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
        if (nums.size < 4) return null
        val idle = nums[3] + (nums.getOrNull(4) ?: 0L)
        val total = nums.take(8).sum()
        return CpuTimes(idle, total)
    }

    fun cpuPercent(prev: CpuTimes, cur: CpuTimes): Int? {
        val total = cur.total - prev.total
        if (total <= 0) return null
        val idle = cur.idle - prev.idle
        return (((total - idle) * 100) / total).toInt().coerceIn(0, 100)
    }

    /**
     * Keluaran `dumpsys SurfaceFlinger --latency <layer>`: baris pertama periode refresh,
     * lalu baris "desiredPresent actualPresent frameReady" (ns). Mengembalikan FPS dari
     * waktu present aktual dalam jendela 1 detik terakhir.
     */
    fun parseFpsFromLatency(text: String): Float? {
        val lines = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        if (lines.size < 3) return null
        val times = lines.drop(1).mapNotNull { line ->
            val parts = line.split(Regex("\\s+"))
            if (parts.size < 3) null else parts[1].toLongOrNull()
        }.filter { it > 0L && it != Long.MAX_VALUE }
        if (times.size < 2) return null
        val sorted = times.sorted()
        val last = sorted.last()
        val window = sorted.filter { it >= last - 1_000_000_000L }
        if (window.size < 2) return null
        val spanSeconds = (window.last() - window.first()) / 1e9
        if (spanSeconds <= 0.0) return null
        return ((window.size - 1) / spanSeconds).toFloat()
    }

    /** Frekuensi tertinggi (MHz) dari beberapa baris nilai kHz (`scaling_cur_freq`). */
    fun parseCpuFreqMhz(text: String): Int? {
        val maxKhz = text.lineSequence().mapNotNull { it.trim().toLongOrNull() }
            .filter { it in 1..10_000_000L }.maxOrNull() ?: return null
        return (maxKhz / 1000).toInt()
    }

    /** Dari `dumpsys window | grep mCurrentFocus`. */
    fun parseFocusedPackage(text: String): String? {
        val match = Regex("""mCurrentFocus=Window\{\S+ \S+ ([\w.]+)/""").find(text) ?: return null
        return match.groupValues[1]
    }

    /** Kandidat layer milik [pkg] dari `dumpsys SurfaceFlinger --list`; SurfaceView didahulukan. */
    fun pickLayerCandidates(list: String, pkg: String): List<String> {
        val matches = list.lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() && it.contains(pkg) && !it.contains('\'') }
            .filter { !it.startsWith("Background for") }
            .toList()
        val (surface, other) = matches.partition { it.startsWith("SurfaceView") }
        return (surface + other).take(4)
    }

    /**
     * Keluaran `dumpsys SurfaceFlinger --timestats -dump`: pasangan "layerName = X" lalu
     * "totalFrames = N" (kumulatif sejak statistik diaktifkan). totalFrames global (sebelum
     * layerName pertama) diabaikan. Format mengikuti AOSP TimeStats; belum diverifikasi di
     * semua perangkat, jadi parser longgar dan mengembalikan peta kosong jika tidak cocok.
     */
    fun parseTimeStats(text: String): Map<String, Long> {
        val result = LinkedHashMap<String, Long>()
        var current: String? = null
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            val layer = Regex("""^layerName\s*=\s*(.+)$""").find(line)
            if (layer != null) {
                current = layer.groupValues[1].trim()
                continue
            }
            val frames = Regex("""^totalFrames\s*=\s*(\d+)""").find(line)
            if (frames != null && current != null && !result.containsKey(current)) {
                result[current] = frames.groupValues[1].toLong()
            }
        }
        return result
    }

    /**
     * Beban GPU dari keluaran bergaya "== path\nisi" yang hanya mengenali format yang diketahui:
     * kgsl gpu_busy_percentage ("NN %"), kgsl gpubusy ("busy total"), dan devfreq load ("NN@freq").
     */
    fun parseGpuPercent(text: String): Int? {
        var path: String? = null
        val body = StringBuilder()
        val sections = mutableListOf<Pair<String, String>>()
        fun flush() {
            path?.let { sections += it to body.toString().trim() }
            body.clear()
        }
        for (line in text.lineSequence()) {
            if (line.startsWith("== ")) {
                flush()
                path = line.removePrefix("== ").trim()
            } else {
                body.appendLine(line)
            }
        }
        flush()

        for ((p, content) in sections) {
            val value: Int? = when {
                p.endsWith("gpu_busy_percentage") ->
                    Regex("""(\d+)""").find(content)?.groupValues?.get(1)?.toIntOrNull()
                p.endsWith("kgsl-3d0/gpubusy") -> {
                    val n = Regex("""\d+""").findAll(content).map { it.value.toLong() }.toList()
                    if (n.size >= 2 && n[1] > 0) ((n[0] * 100) / n[1]).toInt() else null
                }
                p.contains("/devfreq/") && p.endsWith("/load") ->
                    Regex("""^(\d+)@""").find(content)?.groupValues?.get(1)?.toIntOrNull()
                else -> null
            }
            if (value != null) return value.coerceIn(0, 100)
        }
        return null
    }
}
