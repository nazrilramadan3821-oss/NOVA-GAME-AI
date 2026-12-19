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
import android.media.AudioManager
import android.net.Uri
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
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.novagame.ai.MainActivity
import com.novagame.ai.R
import com.novagame.ai.advice.Recommender
import com.novagame.ai.advice.ThermalLabels
import com.novagame.ai.ai.AiAssistant
import com.novagame.ai.ai.LocalRuleAssistant
import com.novagame.ai.chat.ChatActivity
import com.novagame.ai.data.GameProfile
import com.novagame.ai.data.Prefs
import com.novagame.ai.monitor.PerfSample
import com.novagame.ai.monitor.SampleHistory
import com.novagame.ai.monitor.SystemMonitor
import com.novagame.ai.record.RecordPermissionActivity
import com.novagame.ai.record.RecordService
import com.novagame.ai.shizuku.ShizukuBridge
import com.novagame.ai.tools.NovaAccessibilityService
import com.novagame.ai.util.dp
import java.util.Locale

/**
 * Foreground service Gaming Mode: bubble mengambang + panel bertab (Monitor / Alat / AI)
 * di atas aplikasi lain. Sampling statistik SISTEM berjalan di thread terpisah.
 *
 * Catatan jujur: beban CPU/GPU dan FPS game tidak dapat dibaca aplikasi biasa,
 * jadi yang ditampilkan adalah RAM sistem dan suhu baterai (data asli).
 */
class OverlayService : Service() {

    companion object {
        const val ACTION_STOP = "com.novagame.ai.action.STOP"
        const val ACTION_TOGGLE_HIDDEN = "com.novagame.ai.action.TOGGLE_HIDDEN"
        private const val CHANNEL_ID = "nova_monitor"
        private const val NOTIF_ID = 1001
        private const val INTERVAL_OPEN_MS = 2000L
        private const val INTERVAL_CLOSED_MS = 5000L
        private const val DEFAULT_ACCENT = 0xFF00E5FF.toInt()
        private const val ORANGE = 0xFFFFA726.toInt()
        private const val RED = 0xFFFF5252.toInt()
        private const val GRAY = 0xFF9AA7B5.toInt()
        private const val WHITE = 0xFFFFFFFF.toInt()

        @Volatile
        var isRunning: Boolean = false
            private set
    }

    private class TileRef(val box: LinearLayout, val icon: TextView, val name: TextView)

    private lateinit var windowManager: WindowManager
    private lateinit var prefs: Prefs
    private val assistant: AiAssistant = LocalRuleAssistant()

    private var profile: GameProfile? = null
    private var accent = DEFAULT_ACCENT
    private var bgAlpha = 0xE6

    // Bubble
    private var bubbleView: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    // Panel
    private var panelView: LinearLayout? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var panelClosing = false
    private var hiddenAll = false
    private var currentTab = 0
    private var tabLabels: List<TextView> = emptyList()
    private var tabContents: List<View> = emptyList()

    private var ramGauge: ArcGaugeView? = null
    private var tempGauge: ArcGaugeView? = null
    private var durationValue: TextView? = null
    private var batteryValue: TextView? = null
    private var thermalText: TextView? = null
    private var perfLine: TextView? = null
    private var perfHint: TextView? = null
    private var trendText: TextView? = null
    private var tipText: TextView? = null
    private var graph: SparklineView? = null
    private var dndTile: TileRef? = null
    private var recordTile: TileRef? = null
    private var aiAnswer: TextView? = null

    private var monitor: SystemMonitor? = null
    private val history = SampleHistory(60)
    private var lastSample: PerfSample? = null
    private var sessionStart = 0L

    private var worker: HandlerThread? = null
    private var workerHandler: Handler? = null
    private val uiHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var panelOpen = true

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
                if (panelOpen) INTERVAL_OPEN_MS else INTERVAL_CLOSED_MS
            )
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_TOGGLE_HIDDEN -> {
                if (isRunning) setHidden(!hiddenAll) else stopSelf()
                return START_NOT_STICKY
            }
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

        val flagsImmutable = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val stopIntent = PendingIntent.getService(
            this, 0,
            Intent(this, OverlayService::class.java).setAction(ACTION_STOP),
            flagsImmutable
        )
        val toggleIntent = PendingIntent.getService(
            this, 2,
            Intent(this, OverlayService::class.java).setAction(ACTION_TOGGLE_HIDDEN),
            flagsImmutable
        )
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), flagsImmutable
        )
        val icon = Icon.createWithResource(this, R.drawable.ic_stat_nova)

        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_nova)
            .setContentTitle("NOVA GAME AI aktif")
            .setContentText("Gaming Mode berjalan. Tampil/Sembunyi atau Berhenti dari sini.")
            .setContentIntent(openIntent)
            .addAction(Notification.Action.Builder(icon, "Tampil/Sembunyi", toggleIntent).build())
            .addAction(Notification.Action.Builder(icon, "Berhenti", stopIntent).build())
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }
    }

    // ---------------------------------------------------------------- start

    private fun startOverlay() {
        isRunning = true
        sessionStart = SystemClock.elapsedRealtime()
        prefs = Prefs(applicationContext)
        profile = prefs.activeProfile()
        accent = profile?.theme?.accent ?: DEFAULT_ACCENT
        bgAlpha = (profile?.opacityPercent ?: 90) * 255 / 100
        // FPS/CPU/GPU hanya terbaca jika Shizuku aktif dan NOVA sudah diberi izin.
        monitor = SystemMonitor(
            applicationContext,
            includeShell = true,
            gamePackage = { profile?.packageId }
        )
        ShizukuBridge.ensureBound(applicationContext)
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        panelOpen = !(profile?.startCollapsed ?: false)
        createBubble()
        if (panelOpen) openPanel(animate = prefs.animations)
        updateVisibility()

        worker = HandlerThread("nova-monitor").also { it.start() }
        workerHandler = Handler(worker!!.looper)
        workerHandler?.post(sampleTask)
    }

    private fun overlayParams(width: Int, height: Int) = WindowManager.LayoutParams(
        width,
        height,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        // NOT_FOCUSABLE + NOT_TOUCH_MODAL: sentuhan di luar jendela tetap sampai ke game.
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT
    ).apply { gravity = Gravity.TOP or Gravity.START }

    private fun screenBounds() = windowManager.currentWindowMetrics.bounds

    private fun panelWidth(): Int = minOf(dp(300), screenBounds().width() - dp(16))

    private fun roundBg(color: Int, radiusDp: Int, strokeColor: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeColor != null) setStroke(dp(1), strokeColor)
    }

    private fun label(size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        textSize = size
        setTextColor(color)
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

    // --------------------------------------------------------------- bubble

    private fun createBubble() {
        val size = dp(46)
        val bubble = TextView(this).apply {
            text = "N"
            textSize = 18f
            setTextColor(accent)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xE6101826.toInt())
                setStroke(dp(2), accent)
            }
        }
        val lp = overlayParams(size, size).apply {
            val bounds = screenBounds()
            x = bounds.width() - size - dp(4)
            y = bounds.height() / 3
        }
        attachDrag(bubble, lp) { togglePanel() }
        bubbleView = bubble
        bubbleParams = lp
        windowManager.addView(bubble, lp)
    }

    private fun togglePanel() {
        if (panelView != null && !panelClosing) closePanel(animate = prefs.animations) else openPanel(animate = prefs.animations)
    }

    // ---------------------------------------------------------------- panel

    private fun openPanel(animate: Boolean) {
        if (panelView != null && !panelClosing) return
        if (panelClosing) removePanelNow()
        if (hiddenAll) hiddenAll = false

        val width = panelWidth()
        val bounds = screenBounds()
        val lp = overlayParams(width, WindowManager.LayoutParams.WRAP_CONTENT).apply {
            // Posisi awal: sisi kanan atas, seperti panel game turbo.
            val bubbleLp = bubbleParams
            x = (bubbleLp?.x ?: (bounds.width() - width)) + dp(46) - width
            y = bubbleLp?.y ?: dp(16)
        }
        val panel = buildPanel()
        panelView = panel
        panelParams = lp
        panelOpen = true
        attachDrag(panel, lp, null)
        windowManager.addView(panel, lp)
        panel.post { clamp(panel, lp) }

        if (animate) {
            panel.alpha = 0f
            panel.scaleX = 0.9f
            panel.scaleY = 0.9f
            panel.pivotX = width.toFloat()
            panel.pivotY = 0f
            panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(160).start()
        }
        lastSample?.let { render(it) }
        updateVisibility()
    }

    private fun closePanel(animate: Boolean) {
        val panel = panelView ?: return
        if (panelClosing) return
        panelOpen = false

        // Bubble muncul di sudut tempat panel berada.
        val lp = panelParams
        val bLp = bubbleParams
        if (lp != null && bLp != null) {
            bLp.x = lp.x + lp.width - dp(46)
            bLp.y = lp.y
        }

        if (animate) {
            panelClosing = true
            panel.pivotX = panel.width.toFloat()
            panel.pivotY = 0f
            panel.animate().alpha(0f).scaleX(0.9f).scaleY(0.9f).setDuration(140)
                .withEndAction {
                    if (isRunning && panelClosing) removePanelNow()
                }.start()
        } else {
            removePanelNow()
        }
    }

    private fun removePanelNow() {
        panelView?.let {
            it.animate().cancel()
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
                // sudah dilepas
            }
        }
        panelView = null
        panelParams = null
        panelClosing = false
        ramGauge = null
        tempGauge = null
        durationValue = null
        batteryValue = null
        thermalText = null
        perfLine = null
        perfHint = null
        trendText = null
        tipText = null
        graph = null
        dndTile = null
        recordTile = null
        aiAnswer = null
        tabLabels = emptyList()
        tabContents = emptyList()
        if (isRunning) {
            val bubble = bubbleView
            val bLp = bubbleParams
            if (bubble != null && bLp != null) {
                try {
                    windowManager.updateViewLayout(bubble, bLp)
                } catch (_: Exception) {
                    // ignore
                }
                bubble.post { clamp(bubble, bLp) }
            }
            updateVisibility()
        }
    }

    private fun updateVisibility() {
        val showPanel = panelView != null
        bubbleView?.visibility = if (hiddenAll || showPanel) View.GONE else View.VISIBLE
        panelView?.visibility = if (hiddenAll) View.GONE else View.VISIBLE
    }

    private fun setHidden(hidden: Boolean) {
        hiddenAll = hidden
        updateVisibility()
        if (!hidden && panelView == null && panelOpen) openPanel(animate = false)
    }

    private fun buildPanel(): LinearLayout {
        val pad = dp(10)
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
            // Cukup pekat agar tulisan terbaca di atas game, tetap sedikit tembus pandang.
            background = roundBg((bgAlpha shl 24) or 0x101826, 14, accent)
        }

        // Header: judul + perkecil ke bubble + hentikan
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            label(12f, accent, bold = true).apply {
                text = profile?.let { "NOVA · ${it.name}" } ?: "NOVA GAME AI"
                maxLines = 1
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        header.addView(label(16f, WHITE, bold = true).apply {
            text = "–"
            setPadding(dp(10), dp(2), dp(10), dp(2))
            setOnClickListener { closePanel(animate = prefs.animations) }
        })
        header.addView(label(16f, WHITE, bold = true).apply {
            text = "✕"
            setPadding(dp(10), dp(2), dp(4), dp(2))
            setOnClickListener { stopSelf() }
        })
        panel.addView(header)

        // Isi per tab
        val tabs = mutableListOf<Pair<String, View>>()
        tabs += "Monitor" to buildMonitorTab()
        if (prefs.showToolsTab) tabs += "Alat" to buildToolsTab()
        if (prefs.showAiTab) tabs += "AI" to buildAiTab()

        if (tabs.size > 1) {
            val bar = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(4), 0, dp(6))
            }
            val labels = tabs.mapIndexed { index, (name, _) ->
                label(11f, GRAY, bold = true).apply {
                    text = name
                    gravity = Gravity.CENTER
                    setPadding(0, dp(5), 0, dp(5))
                    setOnClickListener { selectTab(index) }
                }.also {
                    bar.addView(it, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                }
            }
            tabLabels = labels
            panel.addView(bar)
        }
        tabContents = tabs.map { it.second }
        tabContents.forEach { panel.addView(it) }
        currentTab = currentTab.coerceIn(0, tabContents.size - 1)
        selectTab(currentTab)
        return panel
    }

    private fun selectTab(index: Int) {
        currentTab = index
        tabContents.forEachIndexed { i, view -> view.visibility = if (i == index) View.VISIBLE else View.GONE }
        tabLabels.forEachIndexed { i, tv ->
            tv.setTextColor(if (i == index) accent else GRAY)
            tv.background = if (i == index) roundBg(0x22FFFFFF, 8) else null
        }
        panelView?.post { panelView?.let { v -> panelParams?.let { clamp(v, it) } } }
    }

    // ---------------------------------------------------------- tab Monitor

    private fun buildMonitorTab(): LinearLayout {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val compact = screenBounds().height() < dp(420)
        val gaugeSize = if (compact) dp(62) else dp(76)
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

        thermalText = label(11f, WHITE).apply { text = "Thermal: …"; setPadding(0, dp(6), 0, 0) }
        content.addView(thermalText)
        perfLine = label(11f, WHITE).apply { text = "FPS · CPU · GPU: tidak tersedia" }
        content.addView(perfLine)
        perfHint = label(9f, GRAY).apply { text = "Aktifkan Shizuku di aplikasi NOVA untuk FPS/CPU/GPU" }
        content.addView(perfHint)

        if (prefs.showGraph) {
            val g = SparklineView(this)
            graph = g
            content.addView(
                g,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(28)).apply {
                    topMargin = dp(6)
                }
            )
        }
        trendText = label(9f, GRAY)
        content.addView(trendText)
        tipText = label(10f, accent).apply { setPadding(0, dp(4), 0, 0) }
        content.addView(tipText)
        return content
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

    // ------------------------------------------------------------ tab Alat

    private fun tile(icon: String, name: String, onClick: () -> Unit): TileRef {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(2), dp(6), dp(2), dp(6))
            background = roundBg(0x33FFFFFF, 10)
            setOnClickListener { onClick() }
        }
        val iconView = label(18f, WHITE).apply { text = icon; gravity = Gravity.CENTER }
        val nameView = label(9f, WHITE).apply { text = name; gravity = Gravity.CENTER; maxLines = 2 }
        box.addView(iconView)
        box.addView(nameView)
        return TileRef(box, iconView, nameView)
    }

    private fun tileRow(vararg tiles: TileRef?): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(3), 0, dp(3))
        }
        for (t in tiles) {
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(3)
                marginEnd = dp(3)
            }
            if (t != null) row.addView(t.box, lp) else row.addView(View(this), lp)
        }
        return row
    }

    private fun buildToolsTab(): LinearLayout {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val dnd = tile("🔕", "Jangan Ganggu") { toggleDnd() }
        dndTile = dnd
        val rec = tile("⏺", if (RecordService.isRecording) "Stop rekam" else "Rekam") { toggleRecord() }
        recordTile = rec

        content.addView(
            tileRow(
                tile("📸", "Screenshot") { doScreenshot() },
                rec,
                tile("🔉", "Volume −") { adjustVolume(AudioManager.ADJUST_LOWER) },
                tile("🔊", "Volume +") { adjustVolume(AudioManager.ADJUST_RAISE) }
            )
        )
        content.addView(
            tileRow(
                tile("🔅", "Cerah −") { adjustBrightness(-30) },
                tile("🔆", "Cerah +") { adjustBrightness(30) },
                dnd,
                tile("🔋", "Baterai") {
                    launchSettings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            )
        )
        content.addView(
            tileRow(
                tile("📺", "Layar") { launchSettings(Intent(Settings.ACTION_DISPLAY_SETTINGS)) },
                tile("⚙", "Buka NOVA") { launchSettings(Intent(this, MainActivity::class.java)) },
                tile("🙈", "Sembunyikan") { hideWithHint() },
                null
            )
        )
        content.addView(label(9f, GRAY).apply {
            text = "Screenshot butuh layanan Aksesibilitas NOVA. Kecerahan butuh izin ubah pengaturan sistem."
            setPadding(0, dp(4), 0, 0)
        })
        return content
    }

    private fun launchSettings(intent: Intent) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            Toast.makeText(this, "Tidak dapat membuka pengaturan", Toast.LENGTH_SHORT).show()
        }
    }

    private fun hideWithHint() {
        setHidden(true)
        Toast.makeText(
            this, "Overlay disembunyikan. Tampilkan lagi dari notifikasi NOVA.", Toast.LENGTH_LONG
        ).show()
    }

    private fun doScreenshot() {
        val svc = NovaAccessibilityService.instance
        if (svc == null) {
            Toast.makeText(
                this, "Aktifkan layanan \"NOVA Screenshot\" di Aksesibilitas dulu", Toast.LENGTH_LONG
            ).show()
            launchSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            return
        }
        // Sembunyikan overlay sebentar supaya panel tidak ikut terfoto.
        val wasHidden = hiddenAll
        setHidden(true)
        uiHandler.postDelayed({
            if (!isRunning) return@postDelayed
            val ok = try {
                svc.takeScreenshot()
            } catch (_: Exception) {
                false
            }
            uiHandler.postDelayed({
                if (!isRunning) return@postDelayed
                if (!wasHidden) setHidden(false)
                if (!ok) {
                    Toast.makeText(this, "Screenshot ditolak sistem", Toast.LENGTH_SHORT).show()
                }
            }, 900)
        }, 350)
    }

    private fun toggleRecord() {
        if (RecordService.isRecording) {
            startService(Intent(this, RecordService::class.java).setAction(RecordService.ACTION_STOP))
        } else {
            launchSettings(Intent(this, RecordPermissionActivity::class.java))
        }
    }

    private fun adjustVolume(direction: Int) {
        val audio = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
    }

    private fun adjustBrightness(delta: Int) {
        if (!Settings.System.canWrite(this)) {
            Toast.makeText(this, "Izinkan NOVA mengubah pengaturan sistem", Toast.LENGTH_LONG).show()
            launchSettings(
                Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))
            )
            return
        }
        try {
            val resolver = contentResolver
            val current = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128)
            Settings.System.putInt(
                resolver, Settings.System.SCREEN_BRIGHTNESS_MODE,
                Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
            )
            val next = (current + delta).coerceIn(10, 255)
            Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, next)
            Toast.makeText(this, "Kecerahan ${next * 100 / 255}%", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Gagal mengubah kecerahan", Toast.LENGTH_SHORT).show()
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
        updateToolTiles()
    }

    private fun updateToolTiles() {
        val dnd = dndTile
        if (dnd != null) {
            val manager = getSystemService(NotificationManager::class.java)
            val active = manager.isNotificationPolicyAccessGranted && dndActive(manager)
            dnd.box.background = if (active) roundBg(0x6600E5FF, 10, accent) else roundBg(0x33FFFFFF, 10)
        }
        recordTile?.let {
            val recording = RecordService.isRecording
            it.name.text = if (recording) "Stop rekam" else "Rekam"
            it.box.background = if (recording) roundBg(0x66FF5252, 10, RED) else roundBg(0x33FFFFFF, 10)
        }
    }

    // --------------------------------------------------------------- tab AI

    private fun buildAiTab(): LinearLayout {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(label(9f, GRAY).apply { text = assistant.status.label })

        val answer = label(11f, WHITE).apply {
            text = "Pilih pertanyaan di bawah atau buka chat."
            setPadding(0, dp(6), 0, dp(6))
            maxLines = 8
        }
        aiAnswer = answer
        content.addView(answer)

        fun quick(question: String) {
            val sample = lastSample
            answer.text = if (sample == null) {
                "Data sistem belum siap, coba lagi sebentar."
            } else {
                assistant.answer(question, sample.toSnapshot())
            }
        }
        content.addView(
            tileRow(
                tile("🎮", "Saran grafis") { quick("saran grafis") },
                tile("🌡", "Kenapa panas?") { quick("kenapa panas") },
                tile("💡", "Tips main") { quick("tips strategi") },
                tile("💬", "Chat / 🎤") { launchSettings(Intent(this, ChatActivity::class.java)) }
            )
        )
        return content
    }

    // ---------------------------------------------------------------- drag

    /** Geser jendela overlay. Jika [onTap] diberikan, sentuhan singkat memanggilnya. */
    private fun attachDrag(view: View, lp: WindowManager.LayoutParams, onTap: (() -> Unit)?) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        view.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var touchX = 0f
            private var touchY = 0f
            private var moved = false

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = lp.x
                        startY = lp.y
                        touchX = event.rawX
                        touchY = event.rawY
                        moved = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = event.rawX - touchX
                        val dy = event.rawY - touchY
                        if (!moved && (Math.abs(dx) > slop || Math.abs(dy) > slop)) moved = true
                        if (moved) {
                            lp.x = startX + dx.toInt()
                            lp.y = startY + dy.toInt()
                            clamp(v, lp)
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) onTap?.invoke()
                        return true
                    }
                }
                return false
            }
        })
    }

    private fun clamp(view: View, lp: WindowManager.LayoutParams) {
        if (!isRunning) return
        try {
            val bounds = screenBounds()
            lp.x = lp.x.coerceIn(0, maxOf(0, bounds.width() - maxOf(view.width, lp.width.coerceAtLeast(0))))
            lp.y = lp.y.coerceIn(0, maxOf(0, bounds.height() - view.height))
            windowManager.updateViewLayout(view, lp)
        } catch (_: Exception) {
            // view sudah dilepas
        }
    }

    // --------------------------------------------------------------- render

    private fun levelColor(value: Float, warn: Float, danger: Float): Int = when {
        value >= danger -> RED
        value >= warn -> ORANGE
        else -> accent
    }

    private fun formatDuration(ms: Long): String {
        val minutes = ms / 60000L
        return if (minutes < 60) "${minutes}m"
        else String.format(Locale.US, "%.1fh", minutes / 60f)
    }

    private fun render(sample: PerfSample) {
        if (panelView == null) return
        updateToolTiles()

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

        val fpsPart = sample.fps?.let { "FPS ${Math.round(it)}" } ?: "FPS –"
        val cpuPart = sample.cpuPercent?.let { "CPU $it%" } ?: "CPU –"
        val gpuPart = sample.gpuPercent?.let { "GPU $it%" } ?: "GPU –"
        perfLine?.text = "$fpsPart · $cpuPart · $gpuPart"
        perfHint?.text = when {
            !sample.shellActive -> "Aktifkan Shizuku di aplikasi NOVA untuk FPS/CPU/GPU"
            sample.fps == null && sample.gpuPercent == null ->
                "FPS butuh game terbuka; GPU tidak terbaca di HP ini (lihat Diagnostik)"
            sample.fps == null -> "FPS butuh game terbuka (perkiraan dari SurfaceFlinger)"
            sample.gpuPercent == null -> "GPU tidak terbaca di HP ini (lihat Diagnostik). FPS: perkiraan"
            else -> "Via Shizuku. FPS = perkiraan dari SurfaceFlinger"
        }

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
        if (!isRunning) return
        // Rotasi / perubahan ukuran layar: bangun ulang panel dengan lebar baru dan jaga di layar.
        if (panelView != null && !panelClosing) {
            val wasHidden = hiddenAll
            removePanelNow()
            panelOpen = true
            openPanel(animate = false)
            hiddenAll = wasHidden
            updateVisibility()
        }
        bubbleView?.let { v -> bubbleParams?.let { v.post { clamp(v, it) } } }
    }

    override fun onDestroy() {
        isRunning = false
        workerHandler?.removeCallbacksAndMessages(null)
        uiHandler.removeCallbacksAndMessages(null)
        worker?.quitSafely()
        worker = null
        workerHandler = null
        try {
            if (::windowManager.isInitialized) {
                panelView?.let { it.animate().cancel(); windowManager.removeView(it) }
                bubbleView?.let { windowManager.removeView(it) }
            }
        } catch (_: Exception) {
            // sudah dilepas
        }
        panelView = null
        bubbleView = null
        monitor = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
