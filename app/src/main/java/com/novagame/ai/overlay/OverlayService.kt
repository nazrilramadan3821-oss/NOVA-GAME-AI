package com.novagame.ai.overlay

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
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
import android.widget.ImageView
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
import com.novagame.ai.data.DockMath
import com.novagame.ai.data.DockSide
import com.novagame.ai.data.GameProfile
import com.novagame.ai.data.Prefs
import com.novagame.ai.monitor.DataStatus
import com.novagame.ai.monitor.DeviceInfo
import com.novagame.ai.monitor.Metric
import com.novagame.ai.monitor.MetricFormatter
import com.novagame.ai.monitor.MetricMath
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
 * Foreground service Gaming Mode: widget mini di tepi layar + panel bertab (Monitor / Alat / AI)
 * di atas aplikasi lain. Sampling statistik SISTEM berjalan di thread terpisah.
 *
 * Catatan jujur: beban CPU/GPU dan FPS game tidak dapat dibaca aplikasi biasa. Tanpa Shizuku
 * yang tampil hanya RAM, suhu baterai, dan info perangkat; sisanya berlabel N/A.
 * Setiap angka di strip diberi status ACTUAL / ESTIMATED / N/A (lihat MetricFormatter).
 */
class OverlayService : Service() {

    companion object {
        const val ACTION_STOP = "com.novagame.ai.action.STOP"
        const val ACTION_TOGGLE_HIDDEN = "com.novagame.ai.action.TOGGLE_HIDDEN"
        private const val CHANNEL_ID = "nova_monitor"
        private const val NOTIF_ID = 1001
        private const val INTERVAL_OPEN_MS = 2000L
        private const val INTERVAL_CLOSED_MS = 3000L
        private const val STALE_CHECK_MS = 3000L
        private const val DEFAULT_ACCENT = 0xFF00E5FF.toInt()
        private const val ORANGE = 0xFFFFA726.toInt()
        private const val RED = 0xFFFF5252.toInt()
        private const val GRAY = 0xFF9AA7B5.toInt()
        private const val GREEN = 0xFF66BB6A.toInt()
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

    // Widget mini (saat panel diperkecil): persegi panjang pipih yang menempel di tepi layar.
    private var bubbleView: LinearLayout? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var miniFps: TextView? = null
    private var miniRam: TextView? = null
    private var miniSide = DockSide.RIGHT

    // Panel
    private var panelView: LinearLayout? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var panelClosing = false
    @Volatile
    private var hiddenAll = false
    private var currentTab = 0
    private var tabLabels: List<ImageView> = emptyList()
    private var tabContents: List<View> = emptyList()

    private var durationValue: TextView? = null
    private var batteryValue: TextView? = null
    private var thermalText: TextView? = null
    private var perfLine: TextView? = null
    private var perfHint: TextView? = null
    private var deviceLine: TextView? = null
    private var stripBox: LinearLayout? = null
    private var stripValues: List<TextView> = emptyList()
    private var stripStatuses: List<TextView> = emptyList()
    private var stripMetrics: List<Metric> = emptyList()
    private var stripBars: List<NeonBarView?> = emptyList()
    private var fpsRing: ArcGaugeView? = null
    private var batteryBar: NeonBarView? = null
    private var monitorBatteryValue: TextView? = null
    private var monitorBatteryBar: NeonBarView? = null
    private var detailRows: List<View> = emptyList()
    private var actionResult: TextView? = null
    private var selectedCell = -1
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

    /** true saat layar mati: sampling dihentikan total sampai layar menyala lagi. */
    @Volatile
    private var paused = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    paused = true
                    workerHandler?.removeCallbacks(sampleTask)
                    workerHandler?.post { monitor?.onPause() }
                }
                Intent.ACTION_SCREEN_ON -> if (paused && isRunning) {
                    paused = false
                    workerHandler?.removeCallbacks(sampleTask)
                    workerHandler?.post(sampleTask)
                }
            }
        }
    }

    /** Jika sampel terakhir sudah basi, strip dikosongkan: nilai lama tidak boleh tampil sebagai aktual. */
    private val staleTask = object : Runnable {
        override fun run() {
            if (!isRunning) return
            val last = lastSample
            val interval = if (panelOpen) INTERVAL_OPEN_MS else INTERVAL_CLOSED_MS
            if (last != null && !paused && !MetricMath.isFresh(last.timeMs, System.currentTimeMillis(), interval)) {
                miniFps?.apply { text = "–"; setTextColor(GRAY) }
                miniRam?.apply { text = "–"; setTextColor(GRAY) }
            }
            if (panelView != null && !paused && last != null &&
                !MetricMath.isFresh(last.timeMs, System.currentTimeMillis(), interval)
            ) {
                renderStrip(MetricFormatter.stale())
                perfHint?.text = "Data belum diperbarui"
                batteryValue?.text = "–"
                batteryBar?.set(0f, GRAY)
                monitorBatteryValue?.text = "–"
                monitorBatteryBar?.set(0f, GRAY)
                thermalText?.text = "Thermal: data belum diperbarui"
            }
            uiHandler.postDelayed(this, STALE_CHECK_MS)
        }
    }

    private val sampleTask = object : Runnable {
        override fun run() {
            if (!isRunning || paused) return
            // Pembacaan Shizuku (FPS/CPU/GPU) berjalan selama panel atau widget mini terlihat.
            val withShell = !hiddenAll
            val sample = try {
                if (!withShell) monitor?.onShellSkipped()
                monitor?.sample(withShell)
            } catch (_: Exception) {
                null
            }
            if (sample != null) {
                history.add(sample)
                uiHandler.post {
                    if (isRunning) {
                        lastSample = sample
                        renderMini(sample)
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
        uiHandler.postDelayed(staleTask, STALE_CHECK_MS)

        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenReceiver, screenFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenReceiver, screenFilter)
        }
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

    private fun panelWidth(): Int = minOf(dp(360), screenBounds().width() - dp(16))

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

    // ----------------------------------------------------------- widget mini

    private fun miniWidth() = dp(148)
    private fun miniHeight() = dp(34)
    private fun miniMargin() = dp(8)

    /** Bingkai neon bersudut miring; sisi yang menempel ke tepi layar tetap siku. */
    private fun miniBackground(side: DockSide): NeonFrameDrawable {
        val cut = dp(8).toFloat()
        val left = side == DockSide.LEFT
        return NeonFrameDrawable(
            fillTop = (bgAlpha shl 24) or 0x0A1426,
            fillBottom = (bgAlpha shl 24) or 0x030610,
            neon = accent,
            cutTl = if (left) 0f else cut,
            cutTr = if (left) cut else 0f,
            cutBr = if (left) cut else 0f,
            cutBl = if (left) 0f else cut,
            lineWidth = dp(1).toFloat() * 1.3f,
            glowWidth = dp(3).toFloat()
        )
    }

    private fun miniCell(title: String, sizeSp: Float, valueSink: (TextView) -> Unit): LinearLayout {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        cell.addView(label(7f, GRAY, bold = true).apply { text = title; setPadding(0, dp(3), dp(3), 0) })
        val value = label(sizeSp, WHITE, bold = true).apply {
            text = "–"
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
        }
        valueSink(value)
        cell.addView(value)
        return cell
    }

    /** Sisi tempat widget berada: dipaksa oleh pengaturan, atau sisi terakhir yang tersimpan. */
    private fun savedSide(): DockSide = when (prefs.miniSideMode) {
        com.novagame.ai.data.DockMode.LEFT -> DockSide.LEFT
        com.novagame.ai.data.DockMode.RIGHT -> DockSide.RIGHT
        com.novagame.ai.data.DockMode.REMEMBER -> prefs.miniSide
    }

    /** Menaruh widget di posisi tersimpan (tepi layar + tinggi terakhir). */
    private fun placeMini(lp: WindowManager.LayoutParams) {
        val b = screenBounds()
        miniSide = savedSide()
        lp.x = DockMath.dockedX(miniSide, b.width(), lp.width)
        lp.y = DockMath.yFromFraction(prefs.miniYFraction, b.height(), lp.height, miniMargin())
    }

    private fun createBubble() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), 0, dp(8), 0)
        }
        box.addView(
            label(13f, 0xFF02121C.toInt(), bold = true).apply {
                text = "N"
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
                gravity = Gravity.CENTER
                background = roundBg(accent, 4)
            },
            LinearLayout.LayoutParams(dp(20), dp(20)).apply { marginEnd = dp(5) }
        )
        box.addView(
            miniCell("FPS", 16f) { miniFps = it },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.25f)
        )
        box.addView(
            miniCell("RAM", 12f) { miniRam = it },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        val lp = overlayParams(miniWidth(), miniHeight())
        placeMini(lp)
        box.background = miniBackground(miniSide)
        attachDrag(box, lp, onTap = { togglePanel() }, onRelease = { dockMini(animate = true) })
        bubbleView = box
        bubbleParams = lp
        windowManager.addView(box, lp)
        // Tepi layar sering dipakai gestur Kembali; minta sistem tidak mengambil sentuhan di widget.
        box.post {
            try {
                box.systemGestureExclusionRects = listOf(Rect(0, 0, box.width, box.height))
            } catch (_: Exception) {
                // tidak didukung
            }
        }
    }

    /** Setelah dilepas: menempel ke tepi terdekat (atau sisi pilihan), lalu posisi disimpan. */
    private fun dockMini(animate: Boolean) {
        val box = bubbleView ?: return
        val lp = bubbleParams ?: return
        val b = screenBounds()
        val side = DockMath.sideFor(prefs.miniSideMode, lp.x + lp.width / 2, b.width())
        val targetX = DockMath.dockedX(side, b.width(), lp.width)
        val targetY = DockMath.clampY(lp.y, b.height(), lp.height, miniMargin())
        miniSide = side
        prefs.miniSide = side
        prefs.miniYFraction = DockMath.yToFraction(targetY, b.height(), lp.height, miniMargin())
        box.background = miniBackground(side)
        lp.y = targetY
        if (!animate) {
            lp.x = targetX
            try {
                windowManager.updateViewLayout(box, lp)
            } catch (_: Exception) {
                // sudah dilepas
            }
            return
        }
        ValueAnimator.ofInt(lp.x, targetX).apply {
            duration = 140
            addUpdateListener {
                if (!isRunning) return@addUpdateListener
                lp.x = it.animatedValue as Int
                try {
                    windowManager.updateViewLayout(box, lp)
                } catch (_: Exception) {
                    // sudah dilepas
                }
            }
            start()
        }
    }

    private fun renderMini(sample: PerfSample) {
        val fps = MetricFormatter.fps(sample)
        miniFps?.apply {
            text = if (fps.status == DataStatus.ESTIMATED) "~${fps.value}" else fps.value
            setTextColor(
                when (fps.status) {
                    DataStatus.ACTUAL -> {
                        val v = fps.value.toFloatOrNull()
                        when {
                            v == null -> WHITE
                            v >= 50f -> accent
                            v >= 30f -> ORANGE
                            else -> RED
                        }
                    }
                    DataStatus.ESTIMATED -> ORANGE
                    DataStatus.NA -> GRAY
                }
            )
        }
        miniRam?.apply {
            if (sample.ramTotalMb > 0) {
                val ram = sample.ramUsedPercent
                text = "$ram%"
                setTextColor(levelColor(ram.toFloat(), 70f, 85f))
            } else {
                text = "–"
                setTextColor(GRAY)
            }
        }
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
            // Panel terbuka di sisi tempat widget mini berada, sejajar dengan tinggi widget.
            x = if (miniSide == DockSide.LEFT) dp(4) else bounds.width() - width - dp(4)
            y = bubbleParams?.y ?: dp(16)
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

        // Widget mini kembali ke posisi terakhir yang tersimpan (pengaturan sisi ikut berlaku).
        val bLp = bubbleParams
        val mini = bubbleView
        if (bLp != null && mini != null) {
            placeMini(bLp)
            mini.background = miniBackground(miniSide)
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
        fpsRing = null
        batteryBar = null
        monitorBatteryValue = null
        monitorBatteryBar = null
        detailRows = emptyList()
        actionResult = null
        stripBars = emptyList()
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
        val pad = dp(8)
        val cut = dp(10).toFloat()
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(pad, pad, pad, pad)
            background = NeonFrameDrawable(
                fillTop = (bgAlpha shl 24) or 0x0B1630,
                fillBottom = (bgAlpha shl 24) or 0x03060F,
                neon = accent,
                cutTl = cut, cutTr = 0f, cutBr = cut, cutBl = 0f,
                lineWidth = dp(1).toFloat() * 1.4f,
                glowWidth = dp(4).toFloat()
            )
        }

        val tabs = mutableListOf<Triple<Int, String, View>>()
        tabs += Triple(R.drawable.ic_home, "Monitor", buildMonitorTab())
        tabs += Triple(R.drawable.ic_chip, "Detail", buildDetailTab())
        if (prefs.showToolsTab) tabs += Triple(R.drawable.ic_gamepad, "Alat", buildToolsTab())
        if (prefs.showAiTab) tabs += Triple(R.drawable.ic_wand, "AI", buildAiTab())

        // Rel ikon di kiri
        val rail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, 0, dp(6), 0)
        }
        tabLabels = tabs.mapIndexed { index, (icon, name, _) ->
            ImageView(this).apply {
                setImageResource(icon)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(8), dp(8), dp(8), dp(8))
                contentDescription = name
                setOnClickListener { selectTab(index) }
            }.also {
                rail.addView(
                    it,
                    LinearLayout.LayoutParams(dp(36), dp(36)).apply { bottomMargin = dp(4) }
                )
            }
        }
        rail.addView(
            ImageView(this).apply {
                setImageResource(R.drawable.ic_settings)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(dp(8), dp(8), dp(8), dp(8))
                setColorFilter(GRAY)
                contentDescription = "Buka NOVA"
                setOnClickListener { launchSettings(Intent(this@OverlayService, MainActivity::class.java)) }
            },
            LinearLayout.LayoutParams(dp(36), dp(36))
        )
        panel.addView(rail, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        // Header: judul + durasi sesi + perkecil ke widget mini + hentikan
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(
            label(12f, accent, bold = true).apply {
                text = profile?.let { "NOVA · ${it.name}".uppercase() } ?: "NOVA GAME AI"
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
                maxLines = 1
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        durationValue = label(10f, GRAY).apply { text = "0m"; setPadding(dp(6), 0, dp(2), 0) }
        header.addView(durationValue)
        header.addView(label(16f, WHITE, bold = true).apply {
            text = "–"
            setPadding(dp(10), dp(2), dp(10), dp(2))
            setOnClickListener { closePanel(animate = prefs.animations) }
        })
        header.addView(label(14f, WHITE, bold = true).apply {
            text = "✕"
            setPadding(dp(8), dp(2), dp(2), dp(2))
            setOnClickListener { stopSelf() }
        })
        body.addView(header)
        body.addView(View(this).apply { setBackgroundColor((accent and 0x00FFFFFF) or 0x44000000) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
                topMargin = dp(3); bottomMargin = dp(5)
            })

        tabContents = tabs.map { it.third }
        tabContents.forEach { body.addView(it) }
        panel.addView(body, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        currentTab = currentTab.coerceIn(0, tabContents.size - 1)
        selectTab(currentTab)
        return panel
    }

    private fun selectTab(index: Int) {
        currentTab = index
        tabContents.forEachIndexed { i, view -> view.visibility = if (i == index) View.VISIBLE else View.GONE }
        tabLabels.forEachIndexed { i, tv ->
            tv.setColorFilter(if (i == index) accent else GRAY)
            tv.alpha = if (i == index) 1f else 0.65f
            tv.background = if (i == index) roundBg(0x2200E5FF, 8, accent) else null
        }
        panelView?.post { panelView?.let { v -> panelParams?.let { clamp(v, it) } } }
    }

    // ---------------------------------------------------------- tab Monitor

    private fun buildMonitorTab(): LinearLayout {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        content.addView(buildStrip())

        // Tombol cepat: Boost (saran), Gaming (Jangan Ganggu), Mode (ganti tema profil)
        val buttons = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(5), 0, 0)
        }
        fun quick(icon: Int, name: String, onClick: () -> Unit) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(2), dp(5), dp(2), dp(5))
                background = roundBg(0x3300121F, 8, 0x5500E5FF)
                setOnClickListener { onClick() }
            }
            box.addView(ImageView(this).apply {
                setImageResource(icon)
                setColorFilter(accent)
            }, LinearLayout.LayoutParams(dp(20), dp(20)))
            box.addView(label(9f, WHITE, bold = true).apply { text = name; gravity = Gravity.CENTER })
            buttons.addView(box, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(3); marginEnd = dp(3)
            })
        }
        quick(R.drawable.ic_rocket, "Boost") { boostAdvice() }
        quick(R.drawable.ic_target, "Gaming") { toggleDnd() }
        quick(R.drawable.ic_bolt, "Mode") { cycleMode() }
        content.addView(buttons)

        actionResult = label(9f, accent).apply { setPadding(0, dp(3), 0, 0); maxLines = 3 }
        content.addView(actionResult)
        return content
    }

    /** Tab Detail: CPU, GPU, baterai, thermal, sumber data, grafik dan saran. */
    private fun buildDetailTab(): LinearLayout {
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        detailRows.forEach { content.addView(it) }

        batteryValue = label(11f, WHITE, bold = true).apply { text = "–"; gravity = Gravity.END }
        batteryBar = NeonBarView(this)
        content.addView(metricRow("BATERAI", batteryValue!!, null, batteryBar!!))

        thermalText = label(10f, WHITE).apply { text = "Thermal: …"; setPadding(0, dp(5), 0, 0) }
        content.addView(thermalText)
        perfLine = label(9f, WHITE).apply { text = "CPU: …" }
        content.addView(perfLine)
        perfHint = label(9f, GRAY).apply { text = "Ketuk baris CPU/GPU/RAM/SUHU atau ring FPS untuk melihat sumber datanya" }
        content.addView(perfHint)

        if (prefs.showGraph) {
            val g = SparklineView(this)
            graph = g
            content.addView(
                g,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(22)).apply {
                    topMargin = dp(4)
                }
            )
        }
        tipText = label(10f, accent).apply { setPadding(0, dp(3), 0, 0) }
        content.addView(tipText)
        return content
    }

    /** Boost: hanya saran + info RAM sistem. Android melarang aplikasi menutup aplikasi lain. */
    private fun boostAdvice() {
        val sample = lastSample
        actionResult?.text = if (sample == null) {
            "Data sistem belum siap, coba lagi sebentar."
        } else {
            val tips = Recommender.advise(sample.toSnapshot()).take(2).joinToString(" • ")
            "RAM sistem ${sample.ramUsedPercent}% terpakai. $tips"
        }
    }

    /** Mode: ganti tema warna profil aktif (disimpan), lalu bangun ulang tampilan. */
    private fun cycleMode() {
        val current = profile
        if (current == null) {
            actionResult?.text = "Pilih profil game di aplikasi NOVA untuk mengganti mode."
            return
        }
        val next = current.withNextTheme()
        prefs.saveProfiles(prefs.profiles().map { if (it.id == current.id) next else it })
        profile = next
        accent = next.theme.accent
        val wasHidden = hiddenAll
        removePanelNow()
        bubbleView?.let {
            try {
                windowManager.removeView(it)
            } catch (_: Exception) {
                // sudah dilepas
            }
        }
        bubbleView = null
        bubbleParams = null
        createBubble()
        panelOpen = true
        openPanel(animate = false)
        hiddenAll = wasHidden
        updateVisibility()
        actionResult?.text = "Mode: tema ${next.theme.label}"
    }

    /** Satu baris metrik: nama kecil, nilai, badge status (opsional) dan batang neon. */
    private fun metricRow(title: String, value: TextView, status: TextView?, bar: NeonBarView): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(2), 0, dp(2))
        }
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(
            label(9f, GRAY, bold = true).apply { text = title },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        if (status != null) {
            status.setPadding(0, 0, dp(6), 0)
            top.addView(status)
        }
        top.addView(value)
        row.addView(top)
        row.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(4)).apply { topMargin = dp(1) })
        return row
    }

    /**
     * Blok utama: ring FPS besar di kiri, baris CPU / GPU / RAM / TEMP dengan batang neon di kanan.
     * Urutan [stripValues]/[stripStatuses] tetap CPU, GPU, FPS, RAM, TEMP (sel FPS memakai ring).
     */
    private fun buildStrip(): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val compact = screenBounds().height() < dp(420)
        val ringSize = if (compact) dp(82) else dp(96)

        fun pick(index: Int): View.OnClickListener = View.OnClickListener {
            selectedCell = if (selectedCell == index) -1 else index
            lastSample
                ?.takeIf { MetricMath.isFresh(it.timeMs, System.currentTimeMillis(), INTERVAL_CLOSED_MS) }
                ?.let { render(it) }
        }

        // Ring FPS
        val ringColumn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setOnClickListener(pick(2))
        }
        val ring = ArcGaugeView(this)
        fpsRing = ring
        ring.setGauge(0f, "–", "", "FPS", GRAY)
        ringColumn.addView(ring, LinearLayout.LayoutParams(ringSize, ringSize))
        val fpsStatus = label(8f, GRAY, bold = true).apply { text = DataStatus.NA.label; gravity = Gravity.CENTER }
        ringColumn.addView(fpsStatus)
        box.addView(ringColumn, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            marginEnd = dp(8)
        })

        val rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val values = MutableList(5) { label(11f, WHITE, bold = true).apply { text = "–"; gravity = Gravity.END } }
        val statuses = MutableList(5) { label(8f, GRAY).apply { text = DataStatus.NA.label } }
        val bars = MutableList<NeonBarView?>(5) { null }
        val detail = mutableListOf<View>()
        listOf("CPU" to 0, "GPU" to 1, "RAM" to 3, "SUHU" to 4).forEach { (title, index) ->
            val bar = NeonBarView(this)
            bars[index] = bar
            val row = metricRow(title, values[index], statuses[index], bar)
            row.setOnClickListener(pick(index))
            if (index == 0 || index == 1) detail += row else rows.addView(row)
        }
        detailRows = detail

        // Baris baterai ringkas di tab Monitor (nilai sama dengan tab Detail)
        monitorBatteryValue = label(11f, WHITE, bold = true).apply { text = "–"; gravity = Gravity.END }
        monitorBatteryBar = NeonBarView(this)
        rows.addView(metricRow("BATERAI", monitorBatteryValue!!, null, monitorBatteryBar!!))
        box.addView(rows, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        values[2] = label(11f, WHITE, bold = true) // tidak ditampilkan; nilai FPS ada di ring
        statuses[2] = fpsStatus
        stripBox = box
        stripValues = values
        stripStatuses = statuses
        stripBars = bars
        return box
    }

    private fun statusColor(status: DataStatus): Int = when (status) {
        DataStatus.ACTUAL -> GREEN
        DataStatus.ESTIMATED -> ORANGE
        DataStatus.NA -> GRAY
    }

    /** Angka pertama dalam teks nilai ("38%", "36.2°") atau null bila tidak ada (N/A). */
    private fun leadingNumber(text: String): Float? =
        Regex("""\d+(\.\d+)?""").find(text)?.value?.toFloatOrNull()

    private fun renderStrip(metrics: List<Metric>) {
        stripMetrics = metrics
        metrics.forEachIndexed { i, m ->
            stripValues.getOrNull(i)?.apply {
                text = m.value
                setTextColor(if (m.status == DataStatus.NA) GRAY else WHITE)
            }
            stripStatuses.getOrNull(i)?.apply {
                text = m.status.label
                setTextColor(statusColor(m.status))
            }
            val number = if (m.status == DataStatus.NA) null else leadingNumber(m.value)
            when (i) {
                2 -> {
                    val ring = fpsRing
                    if (number == null) {
                        ring?.setGauge(0f, "–", "", "FPS", GRAY)
                    } else {
                        val color = when {
                            m.status == DataStatus.ESTIMATED -> ORANGE
                            number >= 50f -> accent
                            number >= 30f -> ORANGE
                            else -> RED
                        }
                        val shown = (if (m.status == DataStatus.ESTIMATED) "~" else "") + number.toInt()
                        ring?.setGauge(number / 60f, shown, "", "FPS", color)
                    }
                }
                0, 1, 3 -> stripBars.getOrNull(i)?.set(
                    (number ?: 0f) / 100f,
                    if (number == null) GRAY else levelColor(number, 70f, 85f)
                )
                4 -> stripBars.getOrNull(i)?.set(
                    ((number ?: 25f) - 25f) / 25f,
                    if (number == null) GRAY else levelColor(number, 38f, 42f)
                )
            }
        }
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
            background = roundBg(0x3300121F, 8, 0x5500E5FF)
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
            launchSettings(
                Intent(
                    "android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS",
                    Uri.parse("package:$packageName")
                )
            )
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
            dnd.box.background = if (active) roundBg(0x6600E5FF, 8, accent) else roundBg(0x3300121F, 8, 0x5500E5FF)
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
    private fun attachDrag(
        view: View,
        lp: WindowManager.LayoutParams,
        onTap: (() -> Unit)?,
        onRelease: (() -> Unit)? = null
    ) {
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
                        if (!moved) onTap?.invoke() else onRelease?.invoke()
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

        batteryValue?.text = sample.batteryPercent?.let { "$it%" } ?: "–"
        val bat = sample.batteryPercent
        val batColor = if (bat == null) GRAY else if (bat <= 20) RED else accent
        batteryBar?.set((bat ?: 0) / 100f, batColor)
        monitorBatteryValue?.text = batteryValue?.text
        monitorBatteryBar?.set((bat ?: 0) / 100f, batColor)
        durationValue?.text = formatDuration(SystemClock.elapsedRealtime() - sessionStart)

        val headroom = sample.thermalHeadroom
        thermalText?.text = "Thermal: " + ThermalLabels.name(sample.thermalStatus) +
            (if (headroom != null) String.format(Locale.US, " (headroom %.2f)", headroom) else "")

        val metrics = MetricFormatter.strip(sample)
        renderStrip(metrics)
        perfLine?.text = MetricFormatter.cpuDetail(sample)
        val picked = metrics.getOrNull(selectedCell)
        perfHint?.text = if (picked != null) {
            "${picked.title}: ${picked.detail}"
        } else {
            val gpu = sample.gpuRenderer?.let { "GPU: $it" } ?: "GPU: nama chip tidak terbaca"
            val hz = sample.refreshRateHz?.let { String.format(Locale.US, " · Layar %.0f Hz (bukan FPS)", it) } ?: ""
            gpu + hz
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
        bubbleView?.let { v ->
            bubbleParams?.let { lp ->
                placeMini(lp)
                v.background = miniBackground(miniSide)
                try {
                    windowManager.updateViewLayout(v, lp)
                } catch (_: Exception) {
                    // sudah dilepas
                }
            }
        }
    }

    override fun onDestroy() {
        isRunning = false
        try {
            unregisterReceiver(screenReceiver)
        } catch (_: Exception) {
            // belum terdaftar
        }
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
        // Matikan timestats yang mungkin diaktifkan sampler (di thread terpisah, bukan main thread).
        val oldMonitor = monitor
        if (oldMonitor != null) {
            Thread {
                try {
                    oldMonitor.shutdown()
                } catch (_: Throwable) {
                    // diabaikan
                }
            }.start()
        }
        monitor = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
