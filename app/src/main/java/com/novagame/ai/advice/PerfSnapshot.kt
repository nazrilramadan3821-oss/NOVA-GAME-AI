package com.novagame.ai.advice

/**
 * Ringkasan data performa SISTEM (bukan data khusus satu game).
 * Kelas ini murni Kotlin (tanpa Android API) supaya bisa diuji unit test.
 */
data class PerfSnapshot(
    val ramUsedPercent: Int,
    val ramTotalMb: Long,
    val ramAvailMb: Long,
    /** Suhu baterai dalam °C, null jika tidak tersedia. */
    val batteryTempC: Float?,
    /** Status thermal Android (0..6), null jika tidak tersedia. */
    val thermalStatus: Int?,
    /** FPS terukur lewat Shizuku, null jika tidak tersedia. */
    val fps: Float? = null,
    val cpuPercent: Int? = null,
    val gpuPercent: Int? = null
)

object ThermalLabels {
    fun name(status: Int?): String = when (status) {
        null -> "Tidak tersedia"
        0 -> "Normal"
        1 -> "Ringan"
        2 -> "Sedang"
        3 -> "Berat"
        4 -> "Kritis"
        5 -> "Darurat"
        6 -> "Shutdown"
        else -> "Tidak dikenal ($status)"
    }
}
