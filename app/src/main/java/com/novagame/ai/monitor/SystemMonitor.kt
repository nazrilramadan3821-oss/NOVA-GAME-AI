package com.novagame.ai.monitor

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import com.novagame.ai.advice.PerfSnapshot
import android.os.Process
import android.os.SystemClock
import com.novagame.ai.access.PrivilegedShell
import com.novagame.ai.shizuku.ShizukuBridge

data class PerfSample(
    val timeMs: Long,
    val ramTotalMb: Long,
    val ramAvailMb: Long,
    val batteryTempC: Float?,
    val batteryPercent: Int?,
    val thermalStatus: Int?,
    /** 1.0 = batas throttling; null jika perangkat tidak mendukung. */
    val thermalHeadroom: Float?,
    /** Diisi hanya jika Shizuku aktif (lihat ShellSampler). */
    val fps: Float? = null,
    val cpuPercent: Int? = null,
    val gpuPercent: Int? = null,
    val shellActive: Boolean = false,
    /** true = akses hanya lewat izin DUMP (cuma FPS); CPU/GPU butuh Shizuku. */
    val dumpOnly: Boolean = false,
    /** true = FPS memakai layer yang ditebak dari aplikasi fokus (bukan paket dari profil). */
    val fpsEstimated: Boolean = false,
    val cpuCores: Int = 1,
    /** Frekuensi core tertinggi (MHz); null jika sysfs ditolak. */
    val cpuMaxFreqMhz: Int? = null,
    /** CPU proses NOVA sendiri (% kapasitas seluruh core). BUKAN CPU game. */
    val ownCpuPercent: Int? = null,
    val ownRamMb: Int? = null,
    /** Nama chip GPU. BUKAN persentase pemakaian. */
    val gpuRenderer: String? = null,
    /** Refresh rate layar. BUKAN FPS game. */
    val refreshRateHz: Float? = null,
    /** Metode pengukuran FPS ("SurfaceFlinger latency" / "timestats"); null jika FPS tidak tersedia. */
    val fpsSource: String? = null,
    /** Alasan diagnostik FPS tidak tersedia. */
    val fpsReason: String? = null,
    /** Alasan diagnostik GPU tidak tersedia. */
    val gpuReason: String? = null
) {
    val ramUsedPercent: Int
        get() = if (ramTotalMb <= 0) 0 else (((ramTotalMb - ramAvailMb) * 100) / ramTotalMb).toInt()

    fun toSnapshot() = PerfSnapshot(
        ramUsedPercent = ramUsedPercent,
        ramTotalMb = ramTotalMb,
        ramAvailMb = ramAvailMb,
        batteryTempC = batteryTempC,
        thermalStatus = thermalStatus,
        fps = fps,
        cpuPercent = cpuPercent,
        gpuPercent = gpuPercent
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
class SystemMonitor(
    private val context: Context,
    /** true = ikut mengukur FPS/CPU/GPU lewat Shizuku. Hanya untuk thread latar belakang. */
    private val includeShell: Boolean = false,
    /** Paket game dari profil aktif; null = aplikasi yang sedang fokus. */
    private val gamePackage: () -> String? = { null }
) {

    // Lambda dalam tanda kurung: ShellSampler punya parameter kedua (nowMs) dengan nilai bawaan.
    private val shell = ShellSampler({ command -> PrivilegedShell.run(context, command) })

    private val activityManager =
        context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val powerManager =
        context.getSystemService(Context.POWER_SERVICE) as PowerManager

    private val cores = DeviceInfo.cpuCores()
    private var prevOwnCpuMs = Process.getElapsedCpuTime()
    private var prevOwnWallMs = SystemClock.elapsedRealtime()
    private var prevDirectCpu: ShellParsers.CpuTimes? = null

    /** Panggil saat pemantauan dijeda (layar mati, panel disembunyikan) agar selisih tidak menyesatkan. */
    fun onPause() {
        shell.reset()
        prevDirectCpu = null
        prevOwnCpuMs = Process.getElapsedCpuTime()
        prevOwnWallMs = SystemClock.elapsedRealtime()
    }

    /** Mematikan statistik yang diaktifkan sampler. Panggil dari thread latar belakang. */
    fun shutdown() {
        if (includeShell) shell.shutdown()
    }

    /** Panel tertutup: pembacaan shell dilewati, jadi baseline CPU perangkat harus diulang. */
    fun onShellSkipped() {
        shell.reset()
        prevDirectCpu = null
    }

    private fun sampleOwnCpu(): Int? {
        val cpuMs = Process.getElapsedCpuTime()
        val wallMs = SystemClock.elapsedRealtime()
        val pct = MetricMath.ownCpuPercent(cpuMs - prevOwnCpuMs, wallMs - prevOwnWallMs, cores)
        prevOwnCpuMs = cpuMs
        prevOwnWallMs = wallMs
        return pct
    }

    /** Beban CPU perangkat lewat /proc/stat langsung; hampir selalu null (ditolak) pada Android 8+. */
    private fun sampleDirectCpu(): Int? {
        val cur = DeviceInfo.readProcStat() ?: return null
        val prev = prevDirectCpu
        prevDirectCpu = cur
        return if (prev == null) null else ShellParsers.cpuPercent(prev, cur)
    }

    /** @param withShell false = lewati pembacaan Shizuku (panel tertutup) agar hemat baterai. */
    fun sample(withShell: Boolean = includeShell): PerfSample {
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

        var extra: ShellData? = null
        var mode = PrivilegedShell.Mode.NONE
        if (includeShell && withShell) {
            ShizukuBridge.ensureBound(context)
            mode = PrivilegedShell.mode(context)
            if (mode != PrivilegedShell.Mode.NONE) {
                extra = try {
                    shell.sample(gamePackage(), context.packageName)
                } catch (_: Exception) {
                    null
                }
            }
        }

        val directFreq = DeviceInfo.cpuMaxFreqMhz(cores)
        val directCpu = sampleDirectCpu()

        return PerfSample(
            timeMs = System.currentTimeMillis(),
            ramTotalMb = mem.totalMem / mb,
            ramAvailMb = mem.availMem / mb,
            batteryTempC = tempC,
            batteryPercent = level,
            thermalStatus = thermalStatus,
            thermalHeadroom = headroom,
            fps = extra?.fps,
            cpuPercent = directCpu ?: extra?.cpuPercent,
            gpuPercent = extra?.gpuPercent,
            shellActive = extra != null,
            dumpOnly = extra != null && mode == PrivilegedShell.Mode.DUMP,
            fpsEstimated = extra != null && !extra.fromProfile,
            cpuCores = cores,
            cpuMaxFreqMhz = directFreq ?: extra?.cpuFreqMhz,
            ownCpuPercent = sampleOwnCpu(),
            ownRamMb = DeviceInfo.ownRamMb(),
            gpuRenderer = GpuInfo.renderer(),
            refreshRateHz = DeviceInfo.refreshRateHz(context),
            fpsSource = extra?.fpsSource,
            fpsReason = extra?.fpsReason,
            gpuReason = extra?.gpuReason
        )
    }
}
