package com.novagame.ai

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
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
import android.widget.TextView
import android.widget.Toast
import com.novagame.ai.ai.AiAssistant
import com.novagame.ai.ai.LocalRuleAssistant
import com.novagame.ai.monitor.SystemMonitor
import com.novagame.ai.overlay.OverlayService
import com.novagame.ai.util.dp

class MainActivity : Activity() {

    private val assistant: AiAssistant = LocalRuleAssistant()
    private lateinit var statusView: TextView
    private lateinit var toggleButton: Button
    private lateinit var answerView: TextView
    private lateinit var questionInput: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "NOVA GAME AI"

        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(24))
        }

        column.addView(text("NOVA GAME AI", 24f, 0xFF00E5FF.toInt(), bold = true))
        statusView = text("", 14f, 0xFFFFFFFF.toInt())
        column.addView(statusView)

        column.addView(button("1. Izinkan tampil di atas aplikasi lain") { openOverlayPermission() })
        toggleButton = button("2. Mulai panel") { togglePanel() }
        column.addView(toggleButton)

        column.addView(text("Optimasi aman (tanpa root)", 16f, 0xFF00E5FF.toInt(), bold = true))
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
                12f, 0xFF9AA7B5.toInt()
            )
        )

        column.addView(text("Tanya asisten", 16f, 0xFF00E5FF.toInt(), bold = true))
        column.addView(text(assistant.status.label, 12f, 0xFF9AA7B5.toInt()))
        questionInput = EditText(this).apply {
            hint = "Contoh: kenapa panas? / saran grafis"
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF6B7785.toInt())
            inputType = InputType.TYPE_CLASS_TEXT
        }
        column.addView(questionInput)
        column.addView(button("Tanya") { ask() })
        answerView = text("", 14f, 0xFFFFFFFF.toInt())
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
    }

    private fun refreshStatus() {
        val granted = Settings.canDrawOverlays(this)
        val running = OverlayService.isRunning
        statusView.text = "Izin overlay: " + (if (granted) "sudah" else "belum") + "\n" +
            "Panel: " + (if (running) "aktif" else "mati") + "\n" +
            "Versi: ${BuildConfig.VERSION_NAME} (build ${BuildConfig.VERSION_CODE})"
        toggleButton.text = if (running) "2. Hentikan panel" else "2. Mulai panel"
    }

    private fun openOverlayPermission() {
        startActivity(
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
        )
    }

    private fun togglePanel() {
        if (OverlayService.isRunning) {
            stopService(Intent(this, OverlayService::class.java))
        } else {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Berikan izin overlay dulu", Toast.LENGTH_LONG).show()
                openOverlayPermission()
                return
            }
            startForegroundService(Intent(this, OverlayService::class.java))
        }
        statusView.postDelayed({ refreshStatus() }, 500)
    }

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

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(4))
        }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(0xFF00E5FF.toInt())
        background = GradientDrawable().apply {
            setColor(0x2200E5FF)
            cornerRadius = dp(10).toFloat()
            setStroke(dp(1), 0xFF00E5FF.toInt())
        }
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(8) }
        setOnClickListener { onClick() }
    }
}
