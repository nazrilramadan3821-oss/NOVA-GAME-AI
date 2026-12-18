package com.novagame.ai.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.novagame.ai.MainActivity
import com.novagame.ai.R
import com.novagame.ai.advice.Recommender
import com.novagame.ai.advice.ThermalLabels
import com.novagame.ai.monitor.PerfSample
import com.novagame.ai.monitor.SampleHistory
import com.novagame.ai.monitor.SystemMonitor
import com.novagame.ai.util.dp
import java.util.Locale

/**
 * Foreground service yang menampilkan panel gaya "game turbo" di atas aplikasi lain
 * dan mengambil sampel statistik SISTEM di thread terpisah.
 *
 * Catatan jujur: beban CPU/GPU dan FPS game tidak dapat dibaca aplikasi biasa,
 * jadi gauge menampilkan RAM sistem dan suhu baterai (data asli).
 */
class OverlayService : Service() {

    companion object {
        const val ACTION_STOP = "com.novagame.ai.action.STOP"
        private const val CHANNEL_ID = "nova_monitor"
        private const val NOTIF_ID = 1001
        private const val INTERVAL_EXPANDED_MS = 2000L
        private const val INTERVAL_COLLAPSED_MS = 5000L
        private const val CYAN = 0xFF00E5FF.toInt()
        private const val ORANGE = 0xFFFFA726.toInt()
        private const val RED = 0xFFFF5252.toInt()
        private const val GRAY = 0xFF9AA7B5.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    private lateinit var windowManager: WindowManager
    private lateinit var params: WindowManager.LayoutParams
    private var root: LinearLayout? = null
    private var body: LinearLayout? = null
    private var toggleButton: TextView? = null

    private var ramGauge: ArcGaugeView? = null
    private var tempGauge: ArcGaugeView? = null
    private var durationValue: TextView? = null
    private var batteryValue: TextView? = null
    private var thermalText: TextView? = null
    private var trendText: TextView? = null
    private var tipText: TextView? = null
    private var graph: SparklineView? = null
    private var dndTile: LinearLayout? = null

    private var monitor: SystemMonitor? = null
    private val history = SampleHistory(60)
    private var lastSample: PerfSample? = null
    private var sessionStart = 0L

    private var worker: HandlerThread? = null
    private var workerHandler: Handler? = null
    private val uiHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var expanded = true

    private val sampleTask = object : Runnable {
        override fun run() {
            if (!isRunning) return
            val sample = try {
                monitor?.sample()
            } catch (_: Exception) {
                null
            }
            if (sample != null) {
                history.add(sample)
                uiHandler.post {
                    if (isRunning) {
                        lastSample = sample
                        render(sample)
                    }
                }
            }
            workerHandler?.postDelayed(
                this,
                if (expanded) INTERVAL_EXPANDED_MS else INTERVAL_COLLAPSED_MS
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        startAsForeground()

        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Izin overlay belum diberikan", Toast.LENGTH_LONG).show()
            stopSelf()
            return START_NOT_STICKY
        }

        if (!isRunning) {
            try {
                startOverlay()
            } catch (e: Exception) {
                Toast.makeText(this, "Gagal menampilkan panel: ${e.message}", Toast.LENGTH_LONG).show()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startAsForeground() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Monitoring NOVA", NotificationManager.IMPORTANCE_LOW)
        )

        val stopIntent = PendingIntent.getService(
            this, 0,
            Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val openIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_stat_nova), "Berhenti", stopIntent
        ).build()

        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_nova)
            .setContentTitle("NOVA GAME AI aktif")
            .setContentText("Monitoring performa berjalan. Ketuk Berhenti untuk menutup.")
            .setContentIntent(openIntent)
            .addAction(stopAction)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    private fun panelWidth(): Int {
        val screenWidth = windowManager.currentWindowMetrics.bounds.width()
        return minOf(dp(300), screenWidth - dp(16))
    }

    private fun startOverlay() {
        isRunning = true
        sessionStart = SystemClock.elapsedRealtime()
        monitor = SystemMonitor(applicationContext)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val width = panelWidth()
        val screenWidth = windowManager.currentWindowMetrics.bounds.width()

        params = WindowManager.LayoutParams(
            width,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // NOT_FOCUSABLE + NOT_TOUCH_MODAL: sentuhan di luar panel tetap sampai ke game.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            // Default: di sisi kanan layar, seperti panel game turbo.
            x = maxOf(0, screenWidth - width - dp(8))
            y = dp(24)
        }

        val panel = buildPanel()
        root = panel
        windowManager.addView(panel, params)

        worker = HandlerThread("nova-monitor").also { it.start() }
        workerHandler = Handler(worker!!.looper)
        workerHandler?.post(sampleTask)
    }

    private fun label(size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        textSize = size
        setTextColor(color)
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    private fun roundBg(color: Int, radiusDp: Int, strokeColor: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeColor != null) setStroke(dp(1), strokeColor)
    }

    /** Kolom info di samping gauge: nilai besar + keterangan kecil. */
    private fun infoColumn(valueView: TextView, caption: String): LinearLayout {
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        valueView.gravity = Gravity.CENTER
        column.addView(valueView)
        column.addView(label(9f, GRAY).apply {
            text = caption
            gravity = Gravity.CENTER
            maxLines = 2
        })
        return column
    }

    private fun tile(icon: String, name: String, onClick: () -> Unit): LinearLayout {
        val tile = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(4), dp(6), dp(4), dp(6))
            background = roundBg(0x33FFFFFF, 10)
            setOnClickListener { onClick() }
        }
        tile.addView(label(18f, WHITE).apply { text = icon; gravity = Gravity.CENTER })
        tile.addView(label(9f, WHITE).apply { text = name; gravity = Gravity.CENTER; maxLines = 2 })
        return tile
    }

    private fun buildPanel(): LinearLayout {
        val pad = dp(10)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            // Cukup pekat agar tulisan terbaca di atas game, tetap sedikit tembus pandang.
            background = roundBg(0xE6101826.toInt(), 14, CYAN)
        }

        // Header: judul + perkecil/perbesar + tutup
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            label(12f, CYAN, bold = true).apply { text = "NOVA GAME AI" },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        val toggle = label(16f, WHITE, bold = true).apply {
            text = "–"
            setPadding(dp(10), dp(2), dp(10), dp(2))
            setOnClickListener { toggleExpanded() }
        }
        toggleButton = toggle
        header.addView(toggle)
        header.addView(label(16f, WHITE, bold = true).apply {
            text = "✕"
            setPadding(dp(10), dp(2), dp(4), dp(2))
            setOnClickListener { stopSelf() }
        })
        panel.addView(header)

        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Baris gauge: [durasi] (RAM) (SUHU) [baterai]
        val gaugeSize = dp(76)
        ramGauge = ArcGaugeView(this)
        tempGauge = ArcGaugeView(this)
        durationValue = label(16f, WHITE, bold = true).apply { text = "0m" }
        batteryValue = label(16f, WHITE, bold = true).apply { text = "–" }

        val gaugeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        gaugeRow.addView(
            infoColumn(durationValue!!, "Durasi sesi"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        gaugeRow.addView(ramGauge, LinearLayout.LayoutParams(gaugeSize, gaugeSize))
        gaugeRow.addView(tempGauge, LinearLayout.LayoutParams(gaugeSize, gaugeSize))
        gaugeRow.addView(
            infoColumn(batteryValue!!, "Daya baterai tersisa"),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        content.addView(gaugeRow)

        content.addView(label(9f, GRAY).apply {
            text = "RAM = statistik sistem, bukan RAM game"
            gravity = Gravity.CENTER
        })

        // Status thermal + keterbatasan data
        thermalText = label(11f, WHITE).apply { text = "Thermal: …"; setPadding(0, dp(6), 0, 0) }
        content.addView(thermalText)
        content.addView(label(9f, GRAY).apply {
            text = "CPU/GPU: Tidak tersedia · FPS tidak tersedia"
        })

        graph = SparklineView(this)
        content.addView(
            graph,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(28)).apply {
                topMargin = dp(6)
            }
        )
        trendText = label(9f, GRAY)
        content.addView(trendText)
        tipText = label(10f, CYAN).apply { setPadding(0, dp(4), 0, dp(6)) }
        content.addView(tipText)

        // Tombol cepat (semua benar-benar berfungsi)
        val tiles = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val tileParams = {
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            }
        }
        val dnd = tile("🔕", "Jangan Ganggu") { toggleDnd() }
        dndTile = dnd
        tiles.addView(dnd, tileParams())
        tiles.addView(tile("🔋", "Baterai") {
            launchSettings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }, tileParams())
        tiles.addView(tile("📺", "Layar") {
            launchSettings(Intent(Settings.ACTION_DISPLAY_SETTINGS))
        }, tileParams())
        tiles.addView(tile("⚙", "Buka NOVA") {
            launchSettings(Intent(this, MainActivity::class.java))
        }, tileParams())
        content.addView(tiles)

        body = content
        panel.addView(content)

        panel.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var touchX = 0f
            private var touchY = 0f

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = params.x
                        startY = params.y
                        touchX = event.rawX
                        touchY = event.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = startX + (event.rawX - touchX).toInt()
                        params.y = startY + (event.rawY - touchY).toInt()
                        clampAndUpdate()
                        return true
                    }
                }
                return false
            }
        })
        return panel
    }

    private fun launchSettings(intent: Intent) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(this, "Tidak dapat membuka pengaturan", Toast.LENGTH_SHORT).show()
        }
    }

    private fun dndActive(manager: NotificationManager): Boolean {
        val filter = manager.currentInterruptionFilter
        return filter != NotificationManager.INTERRUPTION_FILTER_ALL &&
            filter != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
    }

    private fun toggleDnd() {
        val manager = getSystemService(NotificationManager::class.java)
        if (!manager.isNotificationPolicyAccessGranted) {
            Toast.makeText(this, "Izinkan akses Jangan Ganggu untuk NOVA", Toast.LENGTH_LONG).show()
            launchSettings(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            return
        }
        val turnOn = !dndActive(manager)
        manager.setInterruptionFilter(
            if (turnOn) NotificationManager.INTERRUPTION_FILTER_PRIORITY
            else NotificationManager.INTERRUPTION_FILTER_ALL
        )
        updateDndTile()
    }

    private fun updateDndTile() {
        val tile = dndTile ?: return
        val manager = getSystemService(NotificationManager::class.java)
        val active = manager.isNotificationPolicyAccessGranted && dndActive(manager)
        tile.background = if (active) roundBg(0x6600E5FF, 10, CYAN) else roundBg(0x33FFFFFF, 10)
    }

    private fun toggleExpanded() {
        expanded = !expanded
        body?.visibility = if (expanded) View.VISIBLE else View.GONE
        toggleButton?.text = if (expanded) "–" else "+"
        lastSample?.let { if (expanded) render(it) }
        root?.post { clampAndUpdate() }
    }

    private fun clampAndUpdate() {
        val view = root ?: return
        if (!isRunning) return
        try {
            val bounds = windowManager.currentWindowMetrics.bounds
            params.width = panelWidth()
            params.x = params.x.coerceIn(0, maxOf(0, bounds.width() - params.width))
            params.y = params.y.coerceIn(0, maxOf(0, bounds.height() - view.height))
            windowManager.updateViewLayout(view, params)
        } catch (_: Exception) {
            // view sudah dilepas
        }
    }

    private fun levelColor(value: Float, warn: Float, danger: Float): Int = when {
        value >= danger -> RED
        value >= warn -> ORANGE
        else -> CYAN
    }

    private fun formatDuration(ms: Long): String {
        val minutes = ms / 60000L
        return if (minutes < 60) "${minutes}m"
        else String.format(Locale.US, "%.1fh", minutes / 60f)
    }

    private fun render(sample: PerfSample) {
        updateDndTile()
        if (!expanded) return

        val ram = sample.ramUsedPercent
        ramGauge?.setGauge(ram / 100f, ram.toString(), "%", "RAM", levelColor(ram.toFloat(), 70f, 85f))

        val temp = sample.batteryTempC
        if (temp != null) {
            // Skala gauge suhu: 25°C (kosong) sampai 50°C (penuh).
            tempGauge?.setGauge(
                (temp - 25f) / 25f,
                String.format(Locale.US, "%.1f", temp),
                "°C",
                "SUHU",
                levelColor(temp, 38f, 42f)
            )
        } else {
            tempGauge?.setGauge(0f, "–", "", "SUHU", GRAY)
        }

        batteryValue?.text = sample.batteryPercent?.let { "$it%" } ?: "–"
        durationValue?.text = formatDuration(SystemClock.elapsedRealtime() - sessionStart)

        val headroom = sample.thermalHeadroom
        thermalText?.text = "Thermal: " + ThermalLabels.name(sample.thermalStatus) +
            (if (headroom != null) String.format(Locale.US, " (headroom %.2f)", headroom) else "")

        val samples = history.snapshot()
        graph?.setValues(samples.map { it.ramUsedPercent.toFloat() })

        if (samples.size >= 2) {
            val first = samples.first()
            val last = samples.last()
            val minutes = (last.timeMs - first.timeMs) / 60000f
            val ramDelta = last.ramUsedPercent - first.ramUsedPercent
            val tempFirst = first.batteryTempC
            val tempLast = last.batteryTempC
            val tempPart = if (tempFirst != null && tempLast != null) {
                String.format(Locale.US, ", suhu %+.1f°C", tempLast - tempFirst)
            } else {
                ""
            }
            trendText?.text = String.format(
                Locale.US, "Tren %.1f mnt: RAM %+d%%%s", minutes, ramDelta, tempPart
            )
        }

        tipText?.text = Recommender.advise(sample.toSnapshot()).first()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // Rotasi / perubahan ukuran layar: sesuaikan lebar dan pastikan panel tetap di layar.
        root?.post { clampAndUpdate() }
    }

    override fun onDestroy() {
        isRunning = false
        workerHandler?.removeCallbacksAndMessages(null)
        uiHandler.removeCallbacksAndMessages(null)
        worker?.quitSafely()
        worker = null
        workerHandler = null
        try {
            root?.let { windowManager.removeView(it) }
        } catch (_: Exception) {
            // sudah dilepas
        }
        root = null
        monitor = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
