package com.novagame.ai

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.provider.Settings
import android.text.InputType
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.novagame.ai.access.DumpAccess
import com.novagame.ai.access.DumpActivator
import com.novagame.ai.access.PrivilegedShell
import com.novagame.ai.advice.Recommender
import com.novagame.ai.advice.ThermalLabels
import com.novagame.ai.ai.AiAssistant
import com.novagame.ai.ai.LocalRuleAssistant
import com.novagame.ai.chat.ChatActivity
import com.novagame.ai.data.DockMode
import com.novagame.ai.data.GameProfile
import com.novagame.ai.data.Prefs
import com.novagame.ai.monitor.DataStatus
import com.novagame.ai.monitor.DeviceInfo
import com.novagame.ai.monitor.MetricFormatter
import com.novagame.ai.monitor.PerfSample
import com.novagame.ai.monitor.ShellParsers
import com.novagame.ai.monitor.ShellSampler
import com.novagame.ai.monitor.SystemMonitor
import com.novagame.ai.overlay.OverlayService
import com.novagame.ai.shizuku.ShizukuBridge
import com.novagame.ai.ui.NovaOrbView
import com.novagame.ai.util.dp
import java.util.Locale
import java.util.UUID
import rikka.shizuku.Shizuku

/**
 * Layar utama mode mendatar: navigasi kiri, halaman di tengah, Tools Cepat di kanan (khusus Beranda),
 * bar bawah (notifikasi, profil, Mulai). Semua angka di bar atas adalah data nyata dengan status
 * ACTUAL / ESTIMATED / N/A; tidak ada angka contoh.
 */
class MainActivity : Activity() {

    private companion object {
        const val ACCENT = 0xFF00E5FF.toInt()
        const val GRAY = 0xFF9AA7B5.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
        const val GREEN = 0xFF66BB6A.toInt()
        const val ORANGE = 0xFFFFA726.toInt()
        const val BLUE = 0xFF2979FF.toInt()
        const val EDGE = 0xFF1E5BD8.toInt()
        const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        const val SAMPLE_MS = 2000L

        const val PAGE_HOME = 0
        const val PAGE_AI = 1
        const val PAGE_TOOLS = 2
        const val PAGE_STATS = 3
        const val PAGE_SETTINGS = 4
        const val PAGE_ABOUT = 5
    }

    private val assistant: AiAssistant = LocalRuleAssistant()
    private lateinit var prefs: Prefs

    // Kerangka
    private lateinit var pageHost: FrameLayout
    private lateinit var toolsColumn: View
    private var pages: List<View> = emptyList()
    private var navItems: List<LinearLayout> = emptyList()
    private var currentPage = PAGE_HOME

    // Bar atas
    private var metricValues: List<TextView> = emptyList()
    private var metricStatus: List<TextView> = emptyList()

    // Bar bawah dan beranda
    private lateinit var toggleButton: Button
    private lateinit var modeView: TextView
    private lateinit var noteText: TextView
    private lateinit var badgeView: TextView
    private lateinit var readyText: TextView

    // Halaman
    private lateinit var statusView: TextView
    private lateinit var statsText: TextView
    private lateinit var profilesBox: LinearLayout
    private lateinit var answerView: TextView
    private lateinit var questionInput: EditText
    private lateinit var shizukuStatus: TextView
    private lateinit var dumpStatus: TextView
    private lateinit var diagView: TextView
    private val activateButtons = mutableListOf<Button>()

    // Sampling data nyata selama layar ini terlihat
    private var worker: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var liveMonitor: SystemMonitor? = null
    private var lastSample: PerfSample? = null

    private val sampleTask = object : Runnable {
        override fun run() {
            val monitor = liveMonitor ?: return
            val sample = try {
                monitor.sample()
            } catch (_: Exception) {
                null
            }
            if (sample != null) {
                runOnUiThread {
                    if (!isFinishing && worker != null) {
                        lastSample = sample
                        renderMetrics(sample)
                    }
                }
            }
            workerHandler?.postDelayed(this, SAMPLE_MS)
        }
    }

    private val permissionListener = Shizuku.OnRequestPermissionResultListener { _, _ ->
        runOnUiThread {
            ShizukuBridge.ensureBound(applicationContext)
            refreshStatus()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "NOVA GAME AI"
        prefs = Prefs(this)
        ShizukuBridge.addPermissionListener(permissionListener)

        pages = listOf(
            buildHomePage(), buildAiPage(), buildToolsPage(),
            buildStatsPage(), buildSettingsPage(), buildAboutPage()
        )

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0xFF050B1A.toInt(), 0xFF0A1633.toInt())
            )
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        root.addView(buildTopBar(), LinearLayout.LayoutParams(MATCH, WRAP))
        root.addView(buildMiddle(), LinearLayout.LayoutParams(MATCH, 0, 1f).apply {
            topMargin = dp(8); bottomMargin = dp(8)
        })
        root.addView(buildBottomBar(), LinearLayout.LayoutParams(MATCH, WRAP))
        setContentView(root)

        // Layar penuh tanpa bilah sistem; isi diberi jarak dari poni dan keyboard.
        window.setDecorFitsSystemWindows(false)
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        root.setOnApplyWindowInsetsListener { v, insets ->
            val i = insets.getInsets(
                WindowInsets.Type.displayCutout() or WindowInsets.Type.systemBars() or WindowInsets.Type.ime()
            )
            v.setPadding(maxOf(i.left, dp(12)), maxOf(i.top, dp(8)), maxOf(i.right, dp(12)), maxOf(i.bottom, dp(8)))
            insets
        }
        hideSystemBars()

        selectPage(PAGE_HOME)

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    private fun hideSystemBars() {
        window.insetsController?.apply {
            hide(WindowInsets.Type.systemBars())
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    // ------------------------------------------------------------ kerangka

    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    private fun panelBg(radiusDp: Int = 14, highlight: Boolean = false) = GradientDrawable(
        GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF0F2250.toInt(), 0xFF091533.toInt())
    ).apply {
        cornerRadius = dp(radiusDp).toFloat()
        setStroke(dp(1), if (highlight) ACCENT else EDGE)
    }

    private fun brandTitle(size: Float) = TextView(this).apply {
        val s = SpannableString("NOVA GAME AI")
        s.setSpan(ForegroundColorSpan(ACCENT), 10, 12, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        text = s
        textSize = size
        setTextColor(WHITE)
        setTypeface(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
    }

    private fun plain(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = value
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun statusColor(status: DataStatus) = when (status) {
        DataStatus.ACTUAL -> GREEN
        DataStatus.ESTIMATED -> ORANGE
        DataStatus.NA -> GRAY
    }

    private fun buildTopBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = panelBg(12)
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }
        brand.addView(plain("N", 26f, ACCENT, bold = true).apply {
            setTypeface(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
            setPadding(0, 0, dp(8), 0)
        })
        val names = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        names.addView(brandTitle(15f))
        names.addView(plain("Play Smarter • Win Easier", 9f, GRAY))
        brand.addView(names)
        bar.addView(brand, lp(0, WRAP, 1.1f))

        val metrics = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = panelBg(12)
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        val values = mutableListOf<TextView>()
        val statuses = mutableListOf<TextView>()
        listOf("⚙️" to "CPU", "🎛️" to "GPU", "💾" to "RAM", "📶" to "FPS").forEach { (icon, title) ->
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                if (title == "FPS") setOnClickListener { activateFps() }
            }
            cell.addView(plain(icon, 16f, WHITE).apply { setPadding(0, 0, dp(5), 0) })
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val value = plain("–", 14f, GRAY, bold = true)
            val status = plain(DataStatus.NA.label, 7f, GRAY)
            col.addView(plain(title, 9f, GRAY))
            col.addView(value)
            col.addView(status)
            cell.addView(col)
            values += value
            statuses += status
            metrics.addView(cell, lp(0, WRAP, 1f))
        }
        metricValues = values
        metricStatus = statuses
        bar.addView(metrics, lp(0, WRAP, 1.9f).apply { leftMargin = dp(8) })

        bar.addView(iconButton("⚙️") { selectPage(PAGE_SETTINGS) }, lp(dp(44), dp(44)).apply { leftMargin = dp(8) })
        bar.addView(iconButton("✕") { finish() }, lp(dp(44), dp(44)).apply { leftMargin = dp(8) })
        return bar
    }

    private fun iconButton(label: String, onClick: () -> Unit) = TextView(this).apply {
        text = label
        textSize = 18f
        gravity = Gravity.CENTER
        setTextColor(WHITE)
        background = panelBg(12)
        setOnClickListener { onClick() }
    }

    private fun buildMiddle(): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row.addView(buildNav(), lp(0, MATCH, 1f))
        pageHost = FrameLayout(this)
        row.addView(pageHost, lp(0, MATCH, 2.5f).apply { leftMargin = dp(8) })
        toolsColumn = buildToolsColumn()
        row.addView(toolsColumn, lp(0, MATCH, 1.1f).apply { leftMargin = dp(8) })
        return row
    }

    private fun buildNav(): View {
        val labels = listOf(
            "🏠" to "Beranda", "🤖" to "AI Assistant", "🎮" to "Game Tools",
            "📊" to "Stats & Info", "⚙️" to "Pengaturan", "ℹ️" to "Tentang"
        )
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBg(16)
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        val items = mutableListOf<LinearLayout>()
        labels.forEachIndexed { index, (icon, label) ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(4), dp(8), dp(4))
                setOnClickListener { selectPage(index) }
            }
            item.addView(plain(icon, 14f, WHITE).apply { setPadding(0, 0, dp(8), 0) })
            item.addView(plain(label, 12f, WHITE, bold = true), lp(0, WRAP, 1f))
            item.addView(plain("›", 16f, WHITE))
            items += item
            column.addView(item, lp(MATCH, 0, 1f).apply { if (index > 0) topMargin = dp(4) })
        }
        navItems = items
        return column
    }

    private fun updateNav() {
        navItems.forEachIndexed { i, item ->
            item.background = if (i == currentPage) {
                GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF00B8FF.toInt(), BLUE)).apply {
                    cornerRadius = dp(12).toFloat()
                }
            } else {
                GradientDrawable().apply {
                    setColor(0x1AFFFFFF)
                    cornerRadius = dp(12).toFloat()
                }
            }
        }
    }

    private fun selectPage(index: Int) {
        currentPage = index
        pageHost.removeAllViews()
        pageHost.addView(pages[index], FrameLayout.LayoutParams(MATCH, MATCH))
        toolsColumn.visibility = if (index == PAGE_HOME) View.VISIBLE else View.GONE
        updateNav()
    }

    private fun buildBottomBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val note = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = panelBg(12)
            setPadding(dp(10), dp(5), dp(10), dp(5))
            setOnClickListener { startActivity(Intent(this@MainActivity, PermissionsActivity::class.java)) }
        }
        note.addView(plain("📢", 20f, WHITE).apply { setPadding(0, 0, dp(8), 0) })
        val noteCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        noteCol.addView(plain("Notifikasi", 12f, ACCENT, bold = true))
        noteText = plain("", 11f, WHITE).apply { maxLines = 2 }
        noteCol.addView(noteText)
        note.addView(noteCol, lp(0, WRAP, 1f))
        note.addView(plain("›", 18f, ACCENT))
        bar.addView(note, lp(0, dp(52), 1.6f))

        modeView = plain("", 12f, WHITE, bold = true).apply {
            gravity = Gravity.CENTER
            background = panelBg(12)
            setPadding(dp(8), 0, dp(8), 0)
            maxLines = 1
            setOnClickListener { chooseProfileDialog() }
        }
        bar.addView(modeView, lp(0, dp(52), 1f).apply { leftMargin = dp(8) })

        toggleButton = Button(this).apply {
            isAllCaps = false
            textSize = 17f
            setTextColor(WHITE)
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT, intArrayOf(0xFF00B8FF.toInt(), BLUE)
            ).apply {
                cornerRadius = dp(14).toFloat()
                setStroke(dp(2), ACCENT)
            }
            setOnClickListener { togglePanel() }
        }
        bar.addView(toggleButton, lp(0, dp(52), 1.2f).apply { leftMargin = dp(8) })
        return bar
    }

    // ------------------------------------------------------------- beranda

    private fun buildHomePage(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = panelBg(16)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        card.addView(NovaOrbView(this), lp(0, MATCH, 1f))

        val info = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), 0, 0, 0)
        }
        info.addView(brandTitle(22f))
        info.addView(plain("Asisten game untuk membaca performa HP dan memberi saran yang jujur.", 12f, WHITE).apply {
            setPadding(0, dp(4), 0, dp(6))
        })
        listOf("Saran Performa", "Info Real-Time", "Asisten AI (lokal)").forEach { info.addView(checkRow(it)) }

        val statusRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(8), 0, 0)
        }
        badgeView = plain("⚡ Siap", 15f, GREEN, bold = true).apply {
            setPadding(dp(14), dp(6), dp(14), dp(6))
        }
        statusRow.addView(badgeView)
        readyText = plain("", 11f, WHITE).apply { setPadding(dp(10), 0, 0, 0) }
        statusRow.addView(readyText)
        info.addView(statusRow)
        card.addView(info, lp(0, WRAP, 1.5f))
        return card
    }

    private fun checkRow(label: String): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(3), 0, dp(3))
        }
        row.addView(
            plain("✔", 11f, 0xFF0B1220.toInt(), bold = true).apply {
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(BLUE)
                }
            },
            lp(dp(20), dp(20))
        )
        row.addView(plain(label, 13f, WHITE).apply { setPadding(dp(8), 0, 0, 0) })
        return row
    }

    private fun buildToolsColumn(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = panelBg(16)
            setPadding(dp(8), dp(6), dp(8), dp(8))
        }
        card.addView(plain("TOOLS CEPAT", 13f, ACCENT, bold = true).apply {
            setTypeface(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
            setPadding(dp(2), 0, 0, dp(4))
        })
        val tiles = listOf(
            Triple("🚀", "Saran\nFPS") { showFpsAdvice() },
            Triple("🌡️", "Cek\nSuhu") { showTemperature() },
            Triple("🧹", "Cek\nMemori") { showMemory() },
            Triple("🎮", "Mode\nGaming") { toggleDnd() }
        )
        for (r in 0 until 2) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until 2) {
                val (icon, label, action) = tiles[r * 2 + c]
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = panelBg(12)
                    setOnClickListener { action() }
                }
                tile.addView(plain(icon, 24f, WHITE).apply { gravity = Gravity.CENTER })
                tile.addView(plain(label, 10f, WHITE, bold = true).apply { gravity = Gravity.CENTER })
                row.addView(tile, lp(0, MATCH, 1f).apply { if (c == 1) leftMargin = dp(6) })
            }
            card.addView(row, lp(MATCH, 0, 1f).apply { if (r == 1) topMargin = dp(6) })
        }
        return card
    }

    // ---- aksi Tools Cepat (semuanya memakai data nyata; tidak ada klaim "boost")

    private fun needSample(): PerfSample? {
        val s = lastSample
        if (s == null) Toast.makeText(this, "Data belum siap, tunggu 2 detik", Toast.LENGTH_SHORT).show()
        return s
    }

    private fun showFpsAdvice() {
        val s = needSample() ?: return
        val fps = MetricFormatter.fps(s)
        val tips = Recommender.advise(s.toSnapshot()).joinToString("\n\n") { "• $it" }
        AlertDialog.Builder(this)
            .setTitle("Saran FPS")
            .setMessage(
                "FPS saat ini: ${fps.value} [${fps.status.label}]\n${fps.detail}\n\n$tips\n\n" +
                    "NOVA tidak bisa menaikkan FPS otomatis; saran ini dilakukan sendiri."
            )
            .setPositiveButton("Pengaturan layar") { _, _ -> startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }
            .setNeutralButton("Pengaturan baterai") { _, _ ->
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun showTemperature() {
        val s = needSample() ?: return
        val temp = MetricFormatter.temp(s)
        val headroom = s.thermalHeadroom?.let { String.format(Locale.US, " (headroom %.2f)", it) } ?: ""
        AlertDialog.Builder(this)
            .setTitle("Cek Suhu")
            .setMessage(
                "Suhu baterai: ${temp.value} [${temp.status.label}]\n" +
                    "Thermal: ${ThermalLabels.name(s.thermalStatus)}$headroom\n" +
                    "Baterai: ${s.batteryPercent?.let { "$it%" } ?: "N/A"}\n\n" +
                    "Suhu CPU/GPU: N/A. Android tidak memberi aplikasi biasa akses ke sensor itu."
            )
            .setPositiveButton("Tutup", null)
            .show()
    }

    private fun showMemory() {
        val s = needSample() ?: return
        val free = s.ramAvailMb
        AlertDialog.Builder(this)
            .setTitle("Cek Memori")
            .setMessage(
                "RAM sistem terpakai: ${s.ramUsedPercent}% (bebas $free MB dari ${s.ramTotalMb} MB) [ACTUAL]\n" +
                    "RAM NOVA sendiri: ${s.ownRamMb?.let { "$it MB" } ?: "N/A"}\n\n" +
                    "Android mengatur memori sendiri dan aplikasi biasa tidak boleh menutup aplikasi lain. " +
                    "Jika RAM tinggi, tutup aplikasi lain lewat layar Recent sebelum bermain."
            )
            .setPositiveButton("Tutup", null)
            .show()
    }

    // --------------------------------------------------------- halaman lain

    private fun scrollPage(content: View): View = ScrollView(this).apply {
        background = panelBg(16)
        isVerticalScrollBarEnabled = false
        setPadding(dp(12), dp(8), dp(12), dp(8))
        addView(content)
    }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun buildAiPage(): View {
        val col = column()
        col.addView(text("Tanya asisten", 16f, ACCENT, bold = true))
        col.addView(text(assistant.status.label, 12f, GRAY))
        questionInput = EditText(this).apply {
            hint = "Contoh: kenapa panas? / saran grafis / tips"
            setTextColor(WHITE)
            setHintTextColor(0xFF6B7785.toInt())
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_ACTION_DONE
        }
        col.addView(questionInput)
        col.addView(button("Tanya") { ask() })
        col.addView(button("Buka chat (dengan riwayat & suara)") {
            startActivity(Intent(this, ChatActivity::class.java))
        })
        answerView = text("", 14f, WHITE)
        col.addView(answerView)
        return scrollPage(col)
    }

    private fun buildToolsPage(): View {
        val col = column()
        col.addView(text("Profil game", 16f, ACCENT, bold = true))
        col.addView(
            text(
                "Pilih sendiri game Anda. NOVA tidak mendeteksi game otomatis. Profil menyimpan tema, " +
                    "transparansi, dan apakah panel mulai terlipat.",
                11f, GRAY
            )
        )
        profilesBox = column()
        col.addView(profilesBox)
        col.addView(button("+ Tambah profil game") { addProfileDialog() })

        col.addView(text("Optimasi aman (tanpa root)", 16f, ACCENT, bold = true))
        col.addView(button("Pengaturan baterai") {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        })
        col.addView(button("Pengaturan layar (refresh rate)") {
            startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS))
        })
        col.addView(button("Mode Jangan Ganggu (on/off)") { toggleDnd() })
        col.addView(
            text(
                "Aplikasi ini tidak bisa menaikkan FPS otomatis. Ia hanya menampilkan statistik " +
                    "sistem dan memberi saran yang Anda lakukan sendiri.",
                12f, GRAY
            )
        )
        return scrollPage(col)
    }

    private fun buildStatsPage(): View {
        val col = column()
        col.addView(text("Stats & Info (data nyata)", 16f, ACCENT, bold = true))
        col.addView(
            text(
                "FPS game tidak bisa dibaca aplikasi biasa. Tombol ini memandu Anda mengaktifkannya " +
                    "langkah demi langkah; tidak perlu perintah atau komputer.",
                11f, GRAY
            )
        )
        col.addView(newActivateButton())
        statsText = text("Menunggu data…", 12f, WHITE)
        col.addView(statsText)
        col.addView(button("Diagnostik FPS/CPU/GPU") { runDiagnostic() })
        diagView = text("", 10f, GRAY).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        col.addView(diagView)
        return scrollPage(col)
    }

    private fun buildSettingsPage(): View {
        val col = column()
        col.addView(text("Fitur panel", 16f, ACCENT, bold = true))
        col.addView(toggle("Grafik RAM di tab Monitor", prefs.showGraph) { prefs.showGraph = it })
        col.addView(toggle("Tab Alat (screenshot, rekam, volume…)", prefs.showToolsTab) { prefs.showToolsTab = it })
        col.addView(toggle("Tab AI", prefs.showAiTab) { prefs.showAiTab = it })
        col.addView(toggle("Animasi buka/tutup", prefs.animations) { prefs.animations = it })
        col.addView(text("Perubahan berlaku saat panel dimulai ulang.", 10f, GRAY))

        col.addView(text("Widget mini (saat panel diperkecil)", 16f, ACCENT, bold = true))
        col.addView(
            text(
                "Persegi panjang kecil berisi logo, FPS, dan RAM. Geser lalu lepas: ia menempel ke tepi layar " +
                    "dan posisinya diingat. Pilih sisi tetap jika Anda tidak mau ia berpindah.",
                11f, GRAY
            )
        )
        var sideButton: Button? = null
        sideButton = button("Posisi: ${prefs.miniSideMode.label}") {
            val modes = DockMode.values()
            AlertDialog.Builder(this)
                .setTitle("Posisi widget mini")
                .setSingleChoiceItems(modes.map { it.label }.toTypedArray(), prefs.miniSideMode.ordinal) { dialog, which ->
                    prefs.miniSideMode = modes[which]
                    sideButton?.text = "Posisi: ${modes[which].label}"
                    dialog.dismiss()
                }
                .show()
        }
        col.addView(sideButton!!)
        col.addView(text("Berlaku saat panel diperkecil berikutnya.", 10f, GRAY))

        col.addView(text("FPS, CPU, GPU (lewat Shizuku)", 16f, ACCENT, bold = true))
        shizukuStatus = text("", 13f, WHITE)
        col.addView(shizukuStatus)
        col.addView(
            text(
                "Android tidak mengizinkan aplikasi biasa membaca ini. Shizuku (gratis, resmi) memberi NOVA " +
                    "akses setara ADB atas izin Anda. Langkah: 1) pasang Shizuku. 2) Pengaturan > Opsi " +
                    "pengembang > aktifkan Debugging nirkabel (HP harus tersambung Wi-Fi). 3) Di Shizuku, " +
                    "pilih \"Mulai lewat Debugging nirkabel\" dan pasangkan. 4) Kembali ke sini, tekan " +
                    "\"Beri izin NOVA\". Perlu diulang setiap HP restart. NOVA hanya membaca statistik " +
                    "sistem; tidak menyentuh memori atau file game.",
                11f, GRAY
            )
        )
        col.addView(button("Buka / pasang Shizuku") { openShizuku() })
        col.addView(button("Beri izin NOVA ke Shizuku") { requestShizuku() })

        col.addView(text("Alternatif: izin DUMP (hanya FPS)", 16f, ACCENT, bold = true))
        dumpStatus = text("", 13f, WHITE)
        col.addView(dumpStatus)
        col.addView(newActivateButton())
        col.addView(
            text(
                "Tanpa Shizuku, FPS tetap bisa dibaca jika izin DUMP diberikan sekali lewat ADB. " +
                    "Jalankan perintah di bawah dari PC (kabel USB atau Wi-Fi) atau dari terminal ADB di HP " +
                    "(mis. Termux dengan Debugging nirkabel). Izin ini TIDAK membuka beban CPU/GPU; " +
                    "itu tetap butuh Shizuku. Setelah diberikan, mulai ulang Gaming Mode. " +
                    "Jika HP menolak (SecurityException), pakai Shizuku.",
                11f, GRAY
            )
        )
        col.addView(text(DumpAccess.GRANT_COMMAND, 11f, WHITE).apply {
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        })
        col.addView(button("Salin perintah ADB") { copyGrantCommand() })
        col.addView(button("Periksa izin DUMP") { refreshAccessStatus() })

        col.addView(text("Izin", 16f, ACCENT, bold = true))
        col.addView(button("Izin & petunjuk") {
            startActivity(Intent(this, PermissionsActivity::class.java))
        })
        return scrollPage(col)
    }

    private fun buildAboutPage(): View {
        val col = column()
        col.addView(brandTitle(20f))
        col.addView(text("Play Smarter • Win Easier", 12f, GRAY))
        statusView = text("", 14f, WHITE)
        col.addView(statusView)
        col.addView(
            text(
                "NOVA membaca statistik sistem dengan API resmi Android dan memberi saran. Setiap angka " +
                    "berlabel ACTUAL (terbaca langsung), ESTIMATED (perkiraan), atau N/A (tidak tersedia). " +
                    "NOVA tidak memakai root, tidak membaca memori game, dan tidak memalsukan angka.",
                12f, GRAY
            )
        )
        return scrollPage(col)
    }

    private fun chooseProfileDialog() {
        val profiles = prefs.profiles()
        if (profiles.isEmpty()) {
            addProfileDialog()
            return
        }
        val names = arrayOf("(tanpa profil)") + profiles.map { it.name }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Pilih profil game")
            .setItems(names) { _, which ->
                prefs.activeProfileId = if (which == 0) null else profiles[which - 1].id
                refreshStatus()
                renderProfiles()
            }
            .show()
    }

    // ------------------------------------------------------ data langsung

    private fun resetMetrics() {
        metricValues.forEach { it.text = "–"; it.setTextColor(GRAY) }
        metricStatus.forEach { it.text = DataStatus.NA.label; it.setTextColor(GRAY) }
        statsText.text = "Menunggu data…"
    }

    private fun renderMetrics(s: PerfSample) {
        val shown = listOf(MetricFormatter.cpu(s), MetricFormatter.gpu(s), MetricFormatter.ram(s), MetricFormatter.fps(s))
        shown.forEachIndexed { i, m ->
            metricValues[i].apply {
                text = m.value
                setTextColor(if (m.status == DataStatus.NA) GRAY else WHITE)
            }
            metricStatus[i].apply {
                text = m.status.label
                setTextColor(statusColor(m.status))
            }
        }
        val gpuName = s.gpuRenderer ?: "tidak terbaca"
        val hz = s.refreshRateHz?.let { String.format(Locale.US, "%.0f Hz (bukan FPS)", it) } ?: "N/A"
        statsText.text = MetricFormatter.strip(s).joinToString("\n\n") { m ->
            "${m.title}: ${m.value}  [${m.status.label}]\n${m.detail}"
        } + "\n\n" + MetricFormatter.cpuDetail(s) +
            "\nGPU: $gpuName\nLayar: $hz" +
            "\nThermal: ${ThermalLabels.name(s.thermalStatus)}" +
            "\nBaterai: ${s.batteryPercent?.let { "$it%" } ?: "N/A"}" +
            "\nPerangkat: ${DeviceInfo.summary()}"
    }

    private fun startSampling() {
        if (worker != null) return
        resetMetrics()
        liveMonitor = SystemMonitor(
            applicationContext,
            includeShell = true,
            gamePackage = { prefs.activeProfile()?.packageId }
        )
        worker = HandlerThread("nova-home").also { it.start() }
        workerHandler = Handler(worker!!.looper)
        workerHandler?.post(sampleTask)
    }

    private fun stopSampling() {
        workerHandler?.removeCallbacksAndMessages(null)
        worker?.quitSafely()
        worker = null
        workerHandler = null
        liveMonitor = null
        lastSample = null
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        renderProfiles()
        startSampling()
    }

    override fun onPause() {
        stopSampling()
        super.onPause()
    }

    private fun refreshStatus() {
        val granted = Settings.canDrawOverlays(this)
        val running = OverlayService.isRunning
        val active = prefs.activeProfile()?.name ?: "(tanpa profil)"
        statusView.text = "Izin overlay: " + (if (granted) "sudah" else "belum") + "\n" +
            "Panel: " + (if (running) "aktif" else "mati") + "\n" +
            "Profil aktif: $active\n" +
            "Versi: ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})"
        toggleButton.text = if (running) "■  Hentikan" else "▶  Mulai Sekarang"
        modeView.text = "🎮  Profil: ${prefs.activeProfile()?.name ?: "tanpa profil"}  ▾"
        badgeView.text = if (running) "⚡ Aktif" else "⚡ Siap"
        val badgeColor = if (running) GREEN else ACCENT
        badgeView.setTextColor(badgeColor)
        badgeView.background = GradientDrawable().apply {
            setColor(0x22000000)
            cornerRadius = dp(14).toFloat()
            setStroke(dp(2), badgeColor)
        }
        readyText.text = if (running) "Gaming Mode berjalan" else "Siap Digunakan"
        noteText.text = when {
            !granted -> "Izin overlay belum diberikan. Ketuk untuk petunjuk."
            running -> "Gaming Mode aktif. Ketuk widget mini di tepi layar."
            else -> "Selamat bermain dengan NOVA GAME AI! Tekan Mulai Sekarang."
        }

        ShizukuBridge.ensureBound(applicationContext)
        refreshAccessStatus()
    }

    private fun newActivateButton(): Button =
        button("⚡ Aktifkan FPS") { activateFps() }.also { activateButtons += it }

    private fun activateLabel(): String =
        if (DumpAccess.isGranted(this)) "✔ FPS aktif (izin DUMP)" else "⚡ Aktifkan FPS"

    private fun activateFps() {
        when (DumpActivator.nextStep(DumpAccess.isGranted(this), ShizukuBridge.state(this))) {
            DumpActivator.Step.DONE -> Toast.makeText(
                this, "Izin FPS sudah aktif. Buka game lalu tekan Mulai Sekarang.", Toast.LENGTH_LONG
            ).show()
            DumpActivator.Step.INSTALL_SHIZUKU -> showInstallShizukuDialog()
            DumpActivator.Step.START_SHIZUKU -> showStartShizukuDialog()
            DumpActivator.Step.GRANT_SHIZUKU -> requestShizuku()
            DumpActivator.Step.WAIT -> Toast.makeText(
                this, "Menghubungkan ke Shizuku… tekan lagi dalam 2 detik.", Toast.LENGTH_SHORT
            ).show()
            DumpActivator.Step.READY_TO_GRANT -> grantDumpNow()
        }
    }

    private fun showInstallShizukuDialog() {
        AlertDialog.Builder(this)
            .setTitle("Langkah 1: Pasang Shizuku")
            .setMessage(
                "Android melarang aplikasi biasa membaca FPS game. Shizuku adalah aplikasi resmi dan gratis " +
                    "yang memberi izin itu satu kali saja. NOVA hanya membaca statistik sistem; tidak menyentuh " +
                    "memori atau file game.\n\nPasang Shizuku, lalu kembali ke sini dan tekan \"Aktifkan FPS\" lagi."
            )
            .setPositiveButton("Buka Play Store") { _, _ -> openShizuku() }
            .setNeutralButton("Unduh dari GitHub") { _, _ ->
                try {
                    startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/RikkaApps/Shizuku/releases"))
                    )
                } catch (_: Exception) {
                    Toast.makeText(this, "Tidak ada aplikasi peramban", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Nanti", null)
            .show()
    }

    private fun showStartShizukuDialog() {
        AlertDialog.Builder(this)
            .setTitle("Langkah 2: Jalankan Shizuku")
            .setMessage(
                "1) Aktifkan Opsi Pengembang: Pengaturan > Tentang ponsel > ketuk Nomor build 7 kali.\n" +
                    "2) Di Opsi Pengembang aktifkan Debugging nirkabel (HP harus tersambung Wi-Fi).\n" +
                    "3) Buka Shizuku, pilih \"Mulai lewat Debugging nirkabel\", lalu ikuti petunjuk pairing.\n" +
                    "4) Setelah Shizuku berstatus berjalan, kembali ke NOVA dan tekan \"Aktifkan FPS\" lagi."
            )
            .setPositiveButton("Buka Shizuku") { _, _ -> openShizuku() }
            .setNeutralButton("Buka Opsi Pengembang") { _, _ ->
                try {
                    startActivity(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))
                } catch (_: Exception) {
                    startActivity(Intent(Settings.ACTION_SETTINGS))
                }
            }
            .setNegativeButton("Nanti", null)
            .show()
    }

    private fun grantDumpNow() {
        Toast.makeText(this, "Mengaktifkan…", Toast.LENGTH_SHORT).show()
        Thread {
            val output = DumpActivator.grantViaShizuku(applicationContext)
            runOnUiThread {
                refreshAccessStatus()
                val ok = DumpAccess.isGranted(this)
                AlertDialog.Builder(this)
                    .setTitle(if (ok) "FPS aktif" else "HP menolak izin DUMP")
                    .setMessage(
                        if (ok) {
                            "Izin tersimpan dan tetap ada walau Shizuku dihentikan atau HP dihidupkan ulang. " +
                                "Mulai ulang Gaming Mode, buka game, lalu lihat FPS di panel."
                        } else {
                            "Jawaban HP: ${output.ifEmpty { "(kosong)" }.take(300)}\n\n" +
                                "Tidak apa-apa: selama Shizuku berjalan, FPS, CPU, dan GPU tetap terbaca lewat Shizuku."
                        }
                    )
                    .setPositiveButton("OK", null)
                    .show()
            }
        }.start()
    }

    private fun refreshAccessStatus() {
        activateButtons.forEach { it.text = activateLabel() }
        shizukuStatus.text = "Status Shizuku: " + ShizukuBridge.state(this).label
        dumpStatus.text = "Izin DUMP: " + if (DumpAccess.isGranted(this)) {
            "diberikan (FPS bisa dibaca tanpa Shizuku)"
        } else {
            "belum diberikan"
        }
    }

    private fun copyGrantCommand() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("NOVA ADB", DumpAccess.GRANT_COMMAND))
        Toast.makeText(this, "Perintah disalin", Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        ShizukuBridge.removePermissionListener(permissionListener)
        super.onDestroy()
    }

    private fun openShizuku() {
        val launch = packageManager.getLaunchIntentForPackage(ShizukuBridge.PACKAGE)
        val intent = launch ?: Intent(
            Intent.ACTION_VIEW,
            Uri.parse("https://play.google.com/store/apps/details?id=${ShizukuBridge.PACKAGE}")
        )
        try {
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(
                this, "Cari \"Shizuku\" (pengembang RikkaApps) di Play Store atau GitHub", Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun requestShizuku() {
        if (!ShizukuBridge.requestPermission()) {
            Toast.makeText(
                this,
                "Shizuku belum berjalan. Pasang dan jalankan Shizuku dulu (lihat langkah di atas).",
                Toast.LENGTH_LONG
            ).show()
        }
        statusView.postDelayed({ refreshStatus() }, 800)
    }

    private fun runDiagnostic() {
        ShizukuBridge.ensureBound(applicationContext)
        val mode = PrivilegedShell.mode(this)
        if (mode == PrivilegedShell.Mode.NONE) {
            diagView.text = "Belum ada akses. Shizuku: " + ShizukuBridge.state(this).label +
                ". Izin DUMP: belum diberikan."
            return
        }
        diagView.text = "Mengukur…"
        val pkgFromProfile = prefs.activeProfile()?.packageId
        Thread {
            val out = StringBuilder()
            fun section(title: String, command: String) {
                val result = PrivilegedShell.run(applicationContext, command)?.trim().orEmpty()
                out.appendLine("# $title")
                out.appendLine(if (result.isEmpty()) "(kosong / tidak terbaca)" else result.take(900))
                out.appendLine()
            }
            out.appendLine("Mode akses: " + if (mode == PrivilegedShell.Mode.DUMP) {
                "DUMP (hanya dumpsys; bagian CPU/GPU/perangkat akan kosong)"
            } else {
                "Shizuku"
            })
            out.appendLine()
            section("Perangkat", "getprop ro.product.model; getprop ro.board.platform; getprop ro.hardware")
            section("CPU (/proc/stat)", "head -n 1 /proc/stat")
            section("GPU (file yang terbaca)", ShellSampler.GPU_COMMAND)
            section("Daftar devfreq", "ls /sys/class/devfreq 2>&1 | head -n 20")
            val focus = PrivilegedShell.run(applicationContext, ShellSampler.FOCUS_COMMAND).orEmpty()
            section("Fokus layar", ShellSampler.FOCUS_COMMAND)
            val pkg = pkgFromProfile
                ?: ShellParsers.parseFocusedPackage(focus)?.takeIf { it != packageName }
            if (pkg != null) {
                section("Layer SurfaceFlinger untuk $pkg", "dumpsys SurfaceFlinger --list | grep '$pkg'")
                val layer = ShellParsers.pickLayerCandidates(
                    PrivilegedShell.run(applicationContext, "dumpsys SurfaceFlinger --list").orEmpty(), pkg
                ).firstOrNull()
                if (layer != null && !layer.contains('\'')) {
                    val fps = ShellParsers.parseFpsFromLatency(
                        PrivilegedShell.run(applicationContext, "dumpsys SurfaceFlinger --latency '$layer'").orEmpty()
                    )
                    out.appendLine("# FPS layer pertama: " + (fps?.let { Math.round(it).toString() } ?: "tidak terbaca"))
                }
            } else {
                out.appendLine("# Buka game dulu (atau pilih profil dengan package ID) untuk menguji FPS.")
            }
            runOnUiThread { diagView.text = out.toString() }
        }.start()
    }

    private fun togglePanel() {
        if (OverlayService.isRunning) {
            stopService(Intent(this, OverlayService::class.java))
        } else {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Berikan izin overlay dulu", Toast.LENGTH_LONG).show()
                startActivity(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                )
                return
            }
            startForegroundService(Intent(this, OverlayService::class.java))
        }
        statusView.postDelayed({ refreshStatus() }, 500)
    }

    // ---------------------------------------------------------- profil game

    private fun renderProfiles() {
        profilesBox.removeAllViews()
        val profiles = prefs.profiles()
        val activeId = prefs.activeProfileId
        if (profiles.isEmpty()) {
            profilesBox.addView(text("Belum ada profil.", 12f, GRAY))
            return
        }
        profiles.forEach { p ->
            val isActive = p.id == activeId
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(10), dp(8), dp(10), dp(8))
                background = GradientDrawable().apply {
                    setColor(if (isActive) 0x3300E5FF else 0x1AFFFFFF)
                    cornerRadius = dp(10).toFloat()
                    if (isActive) setStroke(dp(1), ACCENT)
                }
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(8) }
                setOnClickListener {
                    prefs.activeProfileId = if (isActive) null else p.id
                    refreshStatus()
                    renderProfiles()
                }
            }
            card.addView(text((if (isActive) "● " else "○ ") + p.name, 14f, WHITE, bold = true))
            card.addView(
                text(
                    (p.packageId ?: "tanpa package ID") + "\nTema ${p.theme.label} · " +
                        "Opasitas ${p.opacityPercent}% · Mulai ${if (p.startCollapsed) "terlipat" else "terbuka"}",
                    11f, GRAY
                )
            )
            val actions = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            fun small(label: String, onClick: () -> Unit) {
                actions.addView(
                    smallButton(label, onClick),
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                )
            }
            small("Tema") { update(p.withNextTheme()) }
            small("Opasitas") { update(p.withNextOpacity()) }
            small("Awal") { update(p.copy(startCollapsed = !p.startCollapsed)) }
            small("Hapus") { delete(p) }
            card.addView(actions)
            profilesBox.addView(card)
        }
        profilesBox.addView(text("Ketuk kartu untuk memilih/mencabut profil aktif.", 10f, GRAY))
    }

    private fun update(updated: GameProfile) {
        prefs.saveProfiles(prefs.profiles().map { if (it.id == updated.id) updated else it })
        renderProfiles()
    }

    private fun delete(profile: GameProfile) {
        prefs.saveProfiles(prefs.profiles().filter { it.id != profile.id })
        if (prefs.activeProfileId == profile.id) prefs.activeProfileId = null
        refreshStatus()
        renderProfiles()
    }

    private fun addProfileDialog() {
        AlertDialog.Builder(this)
            .setTitle("Tambah profil game")
            .setItems(arrayOf("Pilih dari aplikasi terpasang", "Isi nama manual")) { _, which ->
                if (which == 0) pickInstalledApp() else manualProfileDialog()
            }
            .show()
    }

    private fun pickInstalledApp() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.loadLabel(packageManager).toString() to it.activityInfo.packageName }
            .filter { it.second != packageName }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase() }
        if (apps.isEmpty()) {
            Toast.makeText(this, "Daftar aplikasi tidak tersedia, isi nama manual", Toast.LENGTH_LONG).show()
            manualProfileDialog()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Pilih game")
            .setItems(apps.map { it.first }.toTypedArray()) { _, index ->
                val (name, pkg) = apps[index]
                createProfile(name, pkg)
            }
            .show()
    }

    private fun manualProfileDialog() {
        val input = EditText(this).apply {
            hint = "Nama game, mis. Free Fire"
            inputType = InputType.TYPE_CLASS_TEXT
        }
        AlertDialog.Builder(this)
            .setTitle("Nama profil")
            .setView(input)
            .setPositiveButton("Simpan") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) createProfile(name, null)
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun createProfile(name: String, pkg: String?) {
        val profile = GameProfile(UUID.randomUUID().toString(), name, pkg)
        prefs.saveProfiles(prefs.profiles() + profile)
        if (prefs.activeProfileId == null) prefs.activeProfileId = profile.id
        refreshStatus()
        renderProfiles()
    }

    // ---------------------------------------------------------------- lainnya

    private fun toggleDnd() {
        val manager = getSystemService(NotificationManager::class.java)
        if (!manager.isNotificationPolicyAccessGranted) {
            Toast.makeText(this, "Izinkan akses Jangan Ganggu untuk NOVA", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            return
        }
        val turnOn = manager.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL
        manager.setInterruptionFilter(
            if (turnOn) NotificationManager.INTERRUPTION_FILTER_PRIORITY
            else NotificationManager.INTERRUPTION_FILTER_ALL
        )
        Toast.makeText(
            this, if (turnOn) "Jangan Ganggu: aktif" else "Jangan Ganggu: mati", Toast.LENGTH_SHORT
        ).show()
    }

    private fun ask() {
        val question = questionInput.text.toString().trim()
        val snapshot = try {
            SystemMonitor(applicationContext).sample().toSnapshot()
        } catch (e: Exception) {
            answerView.text = "Gagal membaca data sistem: ${e.message}"
            return
        }
        answerView.text = assistant.answer(question, snapshot)
    }

    private fun toggle(label: String, initial: Boolean, onChange: (Boolean) -> Unit) = Switch(this).apply {
        text = label
        setTextColor(WHITE)
        isChecked = initial
        setPadding(0, dp(8), 0, dp(8))
        setOnCheckedChangeListener { _, checked -> onChange(checked) }
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(4))
        }

    private fun smallButton(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        textSize = 11f
        isAllCaps = false
        setTextColor(ACCENT)
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(4), 0, dp(4), 0)
        setOnClickListener { onClick() }
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(ACCENT)
        background = GradientDrawable().apply {
            setColor(0x2200E5FF)
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), ACCENT)
        }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) }
        setOnClickListener { onClick() }
    }
}
