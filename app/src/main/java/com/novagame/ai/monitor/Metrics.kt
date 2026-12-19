package com.novagame.ai.monitor

import java.util.Locale

/** Asal sebuah angka di panel. Tidak ada status keempat: angka lama tidak boleh tampil sebagai aktual. */
enum class DataStatus(val label: String) {
    /** Berhasil dibaca langsung dari sumber data saat sampel ini diambil. */
    ACTUAL("ACTUAL"),

    /** Hasil perkiraan/heuristik, bukan pengukuran langsung. */
    ESTIMATED("ESTIMATED"),

    /** Tidak tersedia atau aksesnya ditolak Android. */
    NA("N/A")
}

/** Satu sel di strip panel. [value] sudah berformat; [detail] menjelaskan sumber atau alasan N/A. */
data class Metric(
    val title: String,
    val value: String,
    val status: DataStatus,
    val detail: String
)

/** Parser/hitungan murni (tanpa Android API) agar bisa diuji unit test. */
object MetricMath {

    /**
     * Pemakaian CPU proses sendiri sebagai persen dari KAPASITAS SELURUH CORE
     * (100% = semua core penuh). [deltaCpuMs] dari Process.getElapsedCpuTime().
     */
    fun ownCpuPercent(deltaCpuMs: Long, deltaWallMs: Long, cores: Int): Int? {
        if (deltaWallMs <= 0L || deltaCpuMs < 0L || cores <= 0) return null
        val pct = (deltaCpuMs * 100.0) / (deltaWallMs.toDouble() * cores)
        return Math.round(pct).toInt().coerceIn(0, 100)
    }

    /** Sampel dianggap basi jika lebih tua dari [factor] kali interval. */
    fun isFresh(sampleTimeMs: Long, nowMs: Long, intervalMs: Long, factor: Int = 3): Boolean =
        nowMs - sampleTimeMs in 0..(intervalMs * factor)
}

object MetricFormatter {

    private const val SHIZUKU_HINT = "Aktifkan Shizuku atau izin DUMP di aplikasi NOVA"

    fun cpu(s: PerfSample): Metric = when {
        s.cpuPercent != null -> Metric(
            "CPU", "${s.cpuPercent}%", DataStatus.ACTUAL,
            "Beban seluruh perangkat (/proc/stat)" + (s.cpuMaxFreqMhz?.let { ", maks core $it MHz" } ?: "")
        )
        s.cpuMaxFreqMhz != null -> Metric(
            "CPU", "${s.cpuMaxFreqMhz}MHz", DataStatus.ACTUAL,
            "Frekuensi core tertinggi saat ini. Beban CPU perangkat: N/A" + reasonSuffix(s)
        )
        else -> Metric("CPU", "–", DataStatus.NA, "Beban dan frekuensi CPU dibatasi Android." + reasonSuffix(s))
    }

    fun gpu(s: PerfSample): Metric =
        if (s.gpuPercent != null) {
            Metric("GPU", "${s.gpuPercent}%", DataStatus.ACTUAL, "Beban GPU dari sysfs vendor via Shizuku")
        } else {
            val renderer = s.gpuRenderer?.let { " Renderer: $it (nama chip, bukan beban)." } ?: ""
            Metric(
                "GPU", "–", DataStatus.NA,
                if (s.dumpOnly) "Mode DUMP hanya memberi FPS; beban GPU butuh Shizuku.$renderer"
                else if (s.shellActive) "Tidak tersedia: ${s.gpuReason ?: "sumber beban GPU tidak terbaca di HP ini"}.$renderer"
                else "Beban GPU dibatasi Android. $SHIZUKU_HINT.$renderer"
            )
        }

    fun fps(s: PerfSample): Metric {
        val fps = s.fps
        return when {
            fps != null && !s.fpsEstimated -> Metric(
                "FPS", Math.round(fps).toString(), DataStatus.ACTUAL,
                "Frame yang ditampilkan layer game (SurfaceFlinger via " + (if (s.dumpOnly) "izin DUMP" else "Shizuku") + ")"
            )
            fps != null -> Metric(
                "FPS", Math.round(fps).toString(), DataStatus.ESTIMATED,
                "Layer ditebak dari aplikasi yang sedang fokus; pilih game di profil agar lebih tepat"
            )
            s.shellActive -> Metric(
                "FPS", "–", DataStatus.NA,
                "Tidak tersedia: " + (s.fpsReason ?: "tidak ada layer game yang terbaca. Buka game dulu") +
                    (s.refreshRateHz?.let { ". Layar ${Math.round(it)} Hz bukan FPS game" } ?: "")
            )
            else -> Metric("FPS", "–", DataStatus.NA, "FPS game lain tidak bisa dibaca aplikasi biasa. $SHIZUKU_HINT")
        }
    }

    fun ram(s: PerfSample): Metric =
        if (s.ramTotalMb > 0) {
            Metric(
                "RAM", "${s.ramUsedPercent}%", DataStatus.ACTUAL,
                "RAM sistem terpakai" + (s.ownRamMb?.let { "; NOVA sendiri $it MB" } ?: "")
            )
        } else {
            Metric("RAM", "–", DataStatus.NA, "ActivityManager tidak mengembalikan data")
        }

    fun temp(s: PerfSample): Metric {
        val t = s.batteryTempC
        return if (t != null) {
            Metric("TEMP", String.format(Locale.US, "%.1f°", t), DataStatus.ACTUAL, "Suhu baterai (bukan suhu CPU/GPU)")
        } else {
            Metric("TEMP", "–", DataStatus.NA, "Suhu baterai tidak dilaporkan perangkat")
        }
    }

    /** Urutan sel strip: CPU | GPU | FPS | RAM | TEMP. */
    fun strip(s: PerfSample): List<Metric> = listOf(cpu(s), gpu(s), fps(s), ram(s), temp(s))

    /** Strip saat sampel basi atau belum ada: semua N/A, tanpa nilai lama. */
    fun stale(): List<Metric> = listOf("CPU", "GPU", "FPS", "RAM", "TEMP").map {
        Metric(it, "–", DataStatus.NA, "Data belum diperbarui")
    }

    /** CPU perangkat vs CPU NOVA sendiri, dipisah jelas. */
    fun cpuDetail(s: PerfSample): String {
        val device = s.cpuPercent?.let { "perangkat $it%" } ?: "perangkat N/A"
        val own = s.ownCpuPercent?.let { "NOVA sendiri $it%" } ?: "NOVA sendiri N/A"
        return "CPU ${s.cpuCores} core · $device · $own"
    }

    private fun reasonSuffix(s: PerfSample): String =
        if (s.dumpOnly) " Mode DUMP hanya memberi FPS; CPU butuh Shizuku."
        else if (s.shellActive) ""
        else " $SHIZUKU_HINT untuk membacanya."
}
