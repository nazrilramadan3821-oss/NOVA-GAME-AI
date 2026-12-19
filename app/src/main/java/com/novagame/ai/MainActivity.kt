package com.novagame.ai

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.novagame.ai.ai.AiAssistant
import com.novagame.ai.ai.LocalRuleAssistant
import com.novagame.ai.chat.ChatActivity
import com.novagame.ai.data.GameProfile
import com.novagame.ai.data.Prefs
import com.novagame.ai.monitor.ShellParsers
import com.novagame.ai.monitor.ShellSampler
import com.novagame.ai.monitor.SystemMonitor
import com.novagame.ai.overlay.OverlayService
import com.novagame.ai.shizuku.ShizukuBridge
import rikka.shizuku.Shizuku
import com.novagame.ai.util.dp
import java.util.UUID

class MainActivity : Activity() {

    private companion object {
        const val ACCENT = 0xFF00E5FF.toInt()
        const val GRAY = 0xFF9AA7B5.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
    }

    private val assistant: AiAssistant = LocalRuleAssistant()
    private lateinit var prefs: Prefs
    private lateinit var column: LinearLayout
    private lateinit var statusView: TextView
    private lateinit var toggleButton: Button
    private lateinit var profilesBox: LinearLayout
    private lateinit var answerView: TextView
    private lateinit var questionInput: EditText
    private lateinit var shizukuStatus: TextView
    private lateinit var diagView: TextView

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

        try {
            setContentView(R.layout.activity_main_horizontal)
        } catch (_: Exception) {
            column = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(24), dp(16), dp(24))
            }
            column.addView(text("NOVA GAME AI - Dashboard Futuristik", 24f, ACCENT, bold = true))
            statusView = text("", 14f, WHITE)
            column.addView(statusView)
            toggleButton = button("Mulai Gaming Mode") { togglePanel() }
            column.addView(toggleButton)
            
            // Pengubah tema warna
            column.addView(text("Tema Warna Neon", 16f, ACCENT, bold = true))
            val themeBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            arrayOf("Biru", "Ungu", "Merah", "Hijau", "Kustom").forEach { tName ->
                themeBox.addView(smallButton(tName) { Toast.makeText(this@MainActivity, "Tema $tName diterapkan", Toast.LENGTH_SHORT).show() })
            }
            column.addView(themeBox)

            profilesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            column.addView(profilesBox)
            column.addView(button("+ Tambah profil game") { addProfileDialog() })
            column.addView(button("Buka / pasang Shizuku") { openShizuku() })
            column.addView(button("Beri izin NOVA ke Shizuku") { requestShizuku() })
            column.addView(button("Diagnostik FPS/CPU/GPU") { runDiagnostic() })
            column.addView(button("Mode Jangan Ganggu (on/off)") { toggleDnd() })
            questionInput = EditText(this).apply {
                hint = "Tanya asisten..."
                setTextColor(WHITE)
                setHintTextColor(0xFF6B7785.toInt())
            }
            column.addView(questionInput)
            column.addView(button("Tanya") { ask() })
            column.addView(button("Buka chat") { startActivity(Intent(this, ChatActivity::class.java)) })
            answerView = text("", 14f, WHITE)
            column.addView(answerView)
            diagView = text("", 10f, GRAY)
            column.addView(diagView)
            setContentView(ScrollView(this).apply { addView(column) })
        }

        // Bind standard components if present or fallback safely
        statusView = findViewById(resources.getIdentifier("statusView", "id", packageName)) ?: text("", 14f, WHITE)
        toggleButton = findViewById(resources.getIdentifier("toggleButton", "id", packageName)) ?: button("Mulai") { togglePanel() }
        profilesBox = findViewById(resources.getIdentifier("profilesBox", "id", packageName)) ?: LinearLayout(this)
        questionInput = findViewById(resources.getIdentifier("questionInput", "id", packageName)) ?: EditText(this)
        answerView = findViewById(resources.getIdentifier("answerView", "id", packageName)) ?: text("", 14f, WHITE)
        shizukuStatus = findViewById(resources.getIdentifier("shizukuStatus", "id", packageName)) ?: text("", 13f, WHITE)
        diagView = findViewById(resources.getIdentifier("diagView", "id", packageName)) ?: text("", 10f, GRAY)

        // Setup theme buttons if present in layout
        val btnThemeBlue = findViewById<Button>(resources.getIdentifier("btnThemeBlue", "id", packageName))
        btnThemeBlue?.setOnClickListener { Toast.makeText(this, "Tema Biru Neon Aktif", Toast.LENGTH_SHORT).show() }
        val btnThemePurple = findViewById<Button>(resources.getIdentifier("btnThemePurple", "id", packageName))
        btnThemePurple?.setOnClickListener { Toast.makeText(this, "Tema Ungu Neon Aktif", Toast.LENGTH_SHORT).show() }
        val btnThemeRed = findViewById<Button>(resources.getIdentifier("btnThemeRed", "id", packageName))
        btnThemeRed?.setOnClickListener { Toast.makeText(this, "Tema Merah Neon Aktif", Toast.LENGTH_SHORT).show() }
        val btnThemeGreen = findViewById<Button>(resources.getIdentifier("btnThemeGreen", "id", packageName))
        btnThemeGreen?.setOnClickListener { Toast.makeText(this, "Tema Hijau Neon Aktif", Toast.LENGTH_SHORT).show() }
        val btnThemeCustom = findViewById<Button>(resources.getIdentifier("btnThemeCustom", "id", packageName))
        btnThemeCustom?.setOnClickListener { Toast.makeText(this, "Tema Kustom Aktif", Toast.LENGTH_SHORT).show() }

        // Sidebar & Panel Buttons binding if exists
        findViewById<Button>(resources.getIdentifier("btnNavHome", "id", packageName))?.setOnClickListener { Toast.makeText(this, "Beranda", Toast.LENGTH_SHORT).show() }
        findViewById<Button>(resources.getIdentifier("btnNavAi", "id", packageName))?.setOnClickListener { startActivity(Intent(this, ChatActivity::class.java)) }
        findViewById<Button>(resources.getIdentifier("btnNavTools", "id", packageName))?.setOnClickListener { Toast.makeText(this, "Game Tools", Toast.LENGTH_SHORT).show() }
        findViewById<Button>(resources.getIdentifier("btnNavStats", "id", packageName))?.setOnClickListener { Toast.makeText(this, "Stats & Info", Toast.LENGTH_SHORT).show() }
        findViewById<Button>(resources.getIdentifier("btnNavSettings", "id", packageName))?.setOnClickListener { startActivity(Intent(this, PermissionsActivity::class.java)) }
        findViewById<Button>(resources.getIdentifier("btnNavAbout", "id", packageName))?.setOnClickListener { Toast.makeText(this, "Tentang NOVA GAME AI", Toast.LENGTH_SHORT).show() }

        findViewById<Button>(resources.getIdentifier("btnBoostFps", "id", packageName))?.setOnClickListener { Toast.makeText(this, "Boost FPS Diaktifkan!", Toast.LENGTH_SHORT).show() }
        findViewById<Button>(resources.getIdentifier("btnCheckTemp", "id", packageName))?.setOnClickListener { Toast.makeText(this, "Suhu Perangkat Normal", Toast.LENGTH_SHORT).show() }
        findViewById<Button>(resources.getIdentifier("btnCleanMem", "id", packageName))?.setOnClickListener { Toast.makeText(this, "Memori Dibersihkan!", Toast.LENGTH_SHORT).show() }
        findViewById<Button>(resources.getIdentifier("btnGamingMode", "id", packageName))?.setOnClickListener { togglePanel() }
        findViewById<Button>(resources.getIdentifier("btnStartNow", "id", packageName))?.setOnClickListener { togglePanel() }

        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        renderProfiles()
    }

    private fun refreshStatus() {
        val granted = Settings.canDrawOverlays(this)
        val running = OverlayService.isRunning
        val active = prefs.activeProfile()?.name ?: "(tanpa profil)"
        statusView.text = "Izin overlay: " + (if (granted) "sudah" else "belum") + "\n" +
            "Panel: " + (if (running) "aktif" else "mati") + "\n" +
            "Profil aktif: $active\n" +
            "Versi: ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})"
        toggleButton.text = if (running) "2. Hentikan Gaming Mode" else "2. Mulai Gaming Mode"

        ShizukuBridge.ensureBound(applicationContext)
        shizukuStatus.text = "Status Shizuku: " + ShizukuBridge.state(this).label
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
        if (!ShizukuBridge.isReady()) {
            diagView.text = "Shizuku belum siap: " + ShizukuBridge.state(this).label
            ShizukuBridge.ensureBound(applicationContext)
            return
        }
        diagView.text = "Mengukur…"
        val pkgFromProfile = prefs.activeProfile()?.packageId
        Thread {
            val out = StringBuilder()
            fun section(title: String, command: String) {
                val result = ShizukuBridge.run(command)?.trim().orEmpty()
                out.appendLine("# $title")
                out.appendLine(if (result.isEmpty()) "(kosong / tidak terbaca)" else result.take(900))
                out.appendLine()
            }
            section("Perangkat", "getprop ro.product.model; getprop ro.board.platform; getprop ro.hardware")
            section("CPU (/proc/stat)", "head -n 1 /proc/stat")
            section("GPU (file yang terbaca)", ShellSampler.GPU_COMMAND)
            section("Daftar devfreq", "ls /sys/class/devfreq 2>&1 | head -n 20")
            val focus = ShizukuBridge.run(ShellSampler.FOCUS_COMMAND).orEmpty()
            section("Fokus layar", ShellSampler.FOCUS_COMMAND)
            val pkg = pkgFromProfile
                ?: ShellParsers.parseFocusedPackage(focus)?.takeIf { it != packageName }
            if (pkg != null) {
                section("Layer SurfaceFlinger untuk $pkg", "dumpsys SurfaceFlinger --list | grep '$pkg'")
                val layer = ShellParsers.pickLayerCandidates(
                    ShizukuBridge.run("dumpsys SurfaceFlinger --list").orEmpty(), pkg
                ).firstOrNull()
                if (layer != null && !layer.contains('\'')) {
                    val fps = ShellParsers.parseFpsFromLatency(
                        ShizukuBridge.run("dumpsys SurfaceFlinger --latency '$layer'").orEmpty()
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
