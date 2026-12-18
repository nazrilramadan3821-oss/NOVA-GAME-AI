package com.novagame.ai.monitor

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import com.novagame.ai.advice.PerfSnapshot

data class PerfSample(
    val timeMs: Long,
    val ramTotalMb: Long,
    val ramAvailMb: Long,
    val batteryTempC: Float?,
    val batteryPercent: Int?,
    val thermalStatus: Int?,
    /** 1.0 = batas throttling; null jika perangkat tidak mendukung. */
    val thermalHeadroom: Float?
) {
    val ramUsedPercent: Int
        get() = if (ramTotalMb <= 0) 0 else (((ramTotalMb - ramAvailMb) * 100) / ramTotalMb).toInt()

    fun toSnapshot() = PerfSnapshot(
        ramUsedPercent = ramUsedPercent,
        ramTotalMb = ramTotalMb,
        ramAvailMb = ramAvailMb,
        batteryTempC = batteryTempC,
        thermalStatus = thermalStatus
    )
}

/** Menyimpan sampel terakhir (ring buffer kecil) untuk grafik dan tren. */
class SampleHistory(private val capacity: Int) {
    private val items = ArrayDeque<PerfSample>()

    @Synchronized
    fun add(sample: PerfSample) {
        if (items.size >= capacity) items.removeFirst()
        items.addLast(sample)
    }

    @Synchronized
    fun snapshot(): List<PerfSample> = items.toList()
}

/**
 * Membaca statistik SISTEM memakai API Android resmi. Tidak ada nilai buatan:
 * data yang tidak tersedia dikembalikan sebagai null.
 */
class SystemMonitor(private val context: Context) {

    private val activityManager =
        context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val powerManager =
        context.getSystemService(Context.POWER_SERVICE) as PowerManager

    fun sample(): PerfSample {
        val mem = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(mem)
        val mb = 1024L * 1024L

        var tempC: Float? = null
        var level: Int? = null
        try {
            val battery: Intent? =
                context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            if (battery != null) {
                val rawTemp = battery.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE)
                if (rawTemp != Int.MIN_VALUE) tempC = rawTemp / 10f
                val rawLevel = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                if (rawLevel >= 0 && scale > 0) level = (rawLevel * 100) / scale
            }
        } catch (_: Exception) {
            // data baterai tidak tersedia
        }

        var thermalStatus: Int? = null
        try {
            thermalStatus = powerManager.currentThermalStatus
        } catch (_: Exception) {
            // thermal API tidak tersedia
        }

        var headroom: Float? = null
        try {
            val h = powerManager.getThermalHeadroom(10)
            if (!h.isNaN()) headroom = h
        } catch (_: Exception) {
            // tidak didukung perangkat
        }

        return PerfSample(
            timeMs = System.currentTimeMillis(),
            ramTotalMb = mem.totalMem / mb,
            ramAvailMb = mem.availMem / mb,
            batteryTempC = tempC,
            batteryPercent = level,
            thermalStatus = thermalStatus,
            thermalHeadroom = headroom
        )
    }
}
