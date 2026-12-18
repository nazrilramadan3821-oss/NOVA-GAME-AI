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
 * Foreground service yang menampilkan panel transparan di atas aplikasi lain
 * dan mengambil sampel statistik SISTEM di thread terpisah.
 */
class OverlayService : Service() {

    companion object {
        const val ACTION_STOP = "com.novagame.ai.action.STOP"
        private const val CHANNEL_ID = "nova_monitor"
        private const val NOTIF_ID = 1001
        private const val INTERVAL_EXPANDED_MS = 2000L
        private const val INTERVAL_COLLAPSED_MS = 5000L
        private const val CYAN = 0xFF00E5FF.toInt()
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

    private var ramText: TextView? = null
    private var batteryText: TextView? = null
    private var thermalText: TextView? = null
    private var trendText: TextView? = null
    private var tipText: TextView? = null
    private var graph: SparklineView? = null

    private var monitor: SystemMonitor? = null
    private val history = SampleHistory(60)
    private var lastSample: PerfSample? = null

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

    private fun startOverlay() {
        isRunning = true
        monitor = SystemMonitor(applicationContext)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            // NOT_FOCUSABLE + NOT_TOUCH_MODAL: sentuhan di luar panel tetap sampai ke game.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(8)
            y = dp(48)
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

    private fun buildPanel(): LinearLayout {
        val pad = dp(8)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            minimumWidth = dp(190)
            background = GradientDrawable().apply {
                setColor(0xCC0B1220.toInt())
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), CYAN)
            }
        }

        // Header: judul + tombol perkecil/perbesar + tutup
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val title = label(13f, CYAN, bold = true).apply { text = "NOVA GAME AI" }
        header.addView(title, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val toggle = label(16f, WHITE, bold = true).apply {
            text = "–"
            setPadding(dp(10), dp(2), dp(10), dp(2))
            setOnClickListener { toggleExpanded() }
        }
        toggleButton = toggle
        header.addView(toggle)

        val close = label(16f, WHITE, bold = true).apply {
            text = "✕"
            setPadding(dp(10), dp(2), dp(4), dp(2))
            setOnClickListener { stopSelf() }
        }
        header.addView(close)
        panel.addView(header)

        // Isi
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        ramText = label(12f, WHITE).apply { text = "RAM sistem: …" }
        val ramNote = label(9f, GRAY).apply { text = "Statistik sistem, bukan RAM game" }
        batteryText = label(12f, WHITE).apply { text = "Suhu baterai: …" }
        thermalText = label(12f, WHITE).apply { text = "Thermal: …" }
        val cpuGpu = label(12f, WHITE).apply { text = "Suhu CPU/GPU: Tidak tersedia" }
        val fps = label(12f, WHITE).apply { text = "FPS tidak tersedia" }
        graph = SparklineView(this)
        trendText = label(10f, GRAY)
        tipText = label(10f, CYAN).apply { maxWidth = dp(230) }

        content.addView(ramText)
        content.addView(ramNote)
        content.addView(batteryText)
        content.addView(thermalText)
        content.addView(cpuGpu)
        content.addView(fps)
        content.addView(
            graph,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)).apply {
                topMargin = dp(6)
            }
        )
        content.addView(trendText)
        content.addView(tipText)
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
            params.x = params.x.coerceIn(0, maxOf(0, bounds.width() - view.width))
            params.y = params.y.coerceIn(0, maxOf(0, bounds.height() - view.height))
            windowManager.updateViewLayout(view, params)
        } catch (_: Exception) {
            // view sudah dilepas
        }
    }

    private fun render(sample: PerfSample) {
        if (!expanded) return
        val usedGb = (sample.ramTotalMb - sample.ramAvailMb) / 1024f
        val totalGb = sample.ramTotalMb / 1024f
        ramText?.text = String.format(
            Locale.US, "RAM sistem: %d%% (%.1f/%.1f GB)", sample.ramUsedPercent, usedGb, totalGb
        )

        val temp = sample.batteryTempC
        batteryText?.text = "Suhu baterai: " +
            (if (temp != null) String.format(Locale.US, "%.1f°C", temp) else "Tidak tersedia")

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
        // Rotasi / perubahan ukuran layar: pastikan panel tetap di dalam layar.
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
