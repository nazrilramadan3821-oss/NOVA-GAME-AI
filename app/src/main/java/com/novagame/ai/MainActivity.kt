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
import com.novagame.ai.monitor.SystemMonitor
import com.novagame.ai.overlay.OverlayService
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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "NOVA GAME AI"
        prefs = Prefs(this)

        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(24))
        }

        column.addView(text("NOVA GAME AI", 24f, ACCENT, bold = true))
        statusView = text("", 14f, WHITE)
        column.addView(statusView)

        column.addView(button("1. Izin & petunjuk") {
            startActivity(Intent(this, PermissionsActivity::class.java))
        })
        toggleButton = button("2. Mulai Gaming Mode") { togglePanel() }
        column.addView(toggleButton)

        // Profil game
        column.addView(text("Profil game", 16f, ACCENT, bold = true))
        column.addView(
            text(
                "Pilih sendiri game Anda. NOVA tidak mendeteksi game otomatis. Profil menyimpan tema, " +
                    "transparansi, dan apakah panel mulai terlipat.",
                11f, GRAY
            )
        )
        profilesBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        column.addView(profilesBox)
        column.addView(button("+ Tambah profil game") { addProfileDialog() })

        // Pengaturan fitur
        column.addView(text("Fitur panel", 16f, ACCENT, bold = true))
        column.addView(toggle("Grafik RAM di tab Monitor", prefs.showGraph) { prefs.showGraph = it })
        column.addView(toggle("Tab Alat (screenshot, rekam, volume…)", prefs.showToolsTab) { prefs.showToolsTab = it })
        column.addView(toggle("Tab AI", prefs.showAiTab) { prefs.showAiTab = it })
        column.addView(toggle("Animasi buka/tutup", prefs.animations) { prefs.animations = it })
        column.addView(text("Perubahan berlaku saat panel dimulai ulang.", 10f, GRAY))

        // Optimasi aman
        column.addView(text("Optimasi aman (tanpa root)", 16f, ACCENT, bold = true))
        column.addView(button("Pengaturan baterai") {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        })
        column.addView(button("Pengaturan layar (refresh rate)") {
            startActivity(Intent(Settings.ACTION_DISPLAY_SETTINGS))
        })
        column.addView(button("Mode Jangan Ganggu (on/off)") { toggleDnd() })
        column.addView(
            text(
                "Aplikasi ini tidak bisa menaikkan FPS otomatis. Ia hanya menampilkan statistik " +
                    "sistem dan memberi saran yang Anda lakukan sendiri.",
                12f, GRAY
            )
        )

        // Asisten
        column.addView(text("Tanya asisten", 16f, ACCENT, bold = true))
        column.addView(text(assistant.status.label, 12f, GRAY))
        questionInput = EditText(this).apply {
            hint = "Contoh: kenapa panas? / saran grafis / tips"
            setTextColor(WHITE)
            setHintTextColor(0xFF6B7785.toInt())
            inputType = InputType.TYPE_CLASS_TEXT
        }
        column.addView(questionInput)
        column.addView(button("Tanya") { ask() })
        column.addView(button("Buka chat (dengan riwayat & suara)") {
            startActivity(Intent(this, ChatActivity::class.java))
        })
        answerView = text("", 14f, WHITE)
        column.addView(answerView)

        setContentView(ScrollView(this).apply { addView(column) })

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
