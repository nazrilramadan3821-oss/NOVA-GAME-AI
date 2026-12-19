package com.novagame.ai.monitor

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Debug
import android.view.Display
import java.io.File

/** Pembacaan informasi perangkat lewat API publik. Semua fungsi mengembalikan null jika gagal. */
object DeviceInfo {

    fun summary(): String {
        val soc = if (Build.VERSION.SDK_INT >= 31) Build.SOC_MODEL.takeIf { it.isNotBlank() && it != "unknown" } else null
        val base = "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
        return if (soc != null) "$base · $soc" else base
    }

    fun cpuCores(): Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)

    /**
     * Frekuensi core tertinggi (MHz) dari sysfs, jika SELinux mengizinkan aplikasi biasa membacanya.
     * Banyak perangkat menolak; hasilnya null dan panel menampilkan N/A.
     */
    fun cpuMaxFreqMhz(cores: Int): Int? {
        val text = buildString {
            for (i in 0 until cores) {
                try {
                    val value = File("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq").readText().trim()
                    appendLine(value)
                } catch (_: Exception) {
                    // ditolak atau tidak ada
                }
            }
        }
        return ShellParsers.parseCpuFreqMhz(text)
    }

    /** /proc/stat langsung. Sejak Android 8 hampir selalu ditolak untuk aplikasi biasa. */
    fun readProcStat(): ShellParsers.CpuTimes? = try {
        ShellParsers.parseProcStat(File("/proc/stat").readText())
    } catch (_: Exception) {
        null
    }

    /** RAM proses NOVA sendiri (PSS) dalam MB. */
    fun ownRamMb(): Int? = try {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        (info.totalPss / 1024).takeIf { it > 0 }
    } catch (_: Exception) {
        null
    }

    /** Refresh rate layar saat ini. Ini BUKAN FPS game. */
    fun refreshRateHz(context: Context): Float? = try {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
        dm.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate?.takeIf { it > 0f }
    } catch (_: Exception) {
        null
    }
}
