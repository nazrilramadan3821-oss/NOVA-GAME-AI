package com.novagame.ai

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.novagame.ai.tools.NovaAccessibilityService
import com.novagame.ai.util.dp

/** Halaman izin dan petunjuk: status tiap izin, alasannya, dan tombol ke pengaturan resmi Android. */
class PermissionsActivity : Activity() {

    private companion object {
        const val ACCENT = 0xFF00E5FF.toInt()
        const val GRAY = 0xFF9AA7B5.toInt()
        const val WHITE = 0xFFFFFFFF.toInt()
        const val GREEN = 0xFF00E676.toInt()
        const val ORANGE = 0xFFFFA726.toInt()
    }

    private lateinit var column: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Izin & Petunjuk"
        column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(24))
        }
        setContentView(ScrollView(this).apply { addView(column) })
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun render() {
        column.removeAllViews()
        column.addView(text("Izin & Petunjuk", 22f, ACCENT, bold = true))
        column.addView(
            text(
                "NOVA hanya meminta izin yang dipakai fitur yang Anda aktifkan. Semua diberikan " +
                    "lewat pengaturan resmi Android, dan bisa dicabut kapan saja.",
                12f, GRAY
            )
        )

        permission(
            "Tampil di atas aplikasi lain",
            "Wajib untuk panel dan widget mini di atas game.",
            Settings.canDrawOverlays(this),
            "Buka pengaturan"
        ) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }

        if (Build.VERSION.SDK_INT >= 33) {
            val granted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            permission(
                "Notifikasi",
                "Agar notifikasi \"NOVA aktif\" (tombol Tampil/Sembunyi dan Berhenti) terlihat.",
                granted,
                "Izinkan"
            ) { requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1) }
        }

        permission(
            "Aksesibilitas (khusus Screenshot)",
            "Dipakai hanya untuk menjalankan aksi sistem Tangkapan Layar. NOVA tidak membaca isi layar. " +
                "Aktifkan layanan \"NOVA Screenshot\".",
            NovaAccessibilityService.isEnabled(),
            "Buka pengaturan"
        ) { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }

        permission(
            "Ubah pengaturan sistem (kecerahan)",
            "Hanya untuk tombol Cerah − / Cerah +.",
            Settings.System.canWrite(this),
            "Buka pengaturan"
        ) {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
        }

        val dnd = getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted
        permission(
            "Akses Jangan Ganggu",
            "Hanya untuk tombol Jangan Ganggu.",
            dnd,
            "Buka pengaturan"
        ) { startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }

        info(
            "Rekam layar",
            "Android meminta persetujuan lewat dialog sistem setiap kali Anda mulai merekam. " +
                "Tidak ada izin tetap yang perlu diberikan di sini. Video disimpan di Movies/NOVA."
        )
        info(
            "Mikrofon / suara",
            "Tombol 🎤 di chat memakai layanan pengenalan suara bawaan HP (misalnya Google). " +
                "NOVA tidak meminta izin mikrofon sendiri. Jika HP tidak mendukung, akan muncul pemberitahuan."
        )

        column.addView(text("Petunjuk penggunaan", 16f, ACCENT, bold = true))
        column.addView(
            text(
                "1. Berikan izin overlay, lalu tekan \"Mulai Gaming Mode\" di layar utama.\n" +
                    "2. Widget mini (logo N, FPS, RAM) muncul di tepi layar. Ketuk untuk membuka panel, geser lalu lepas agar menempel ke tepi.\n" +
                    "3. Tombol – di panel menciutkan ke widget mini, ✕ menghentikan semuanya.\n" +
                    "4. Tab Alat: screenshot, rekam, volume, kecerahan, Jangan Ganggu.\n" +
                    "5. Tab AI: jawaban singkat dari asisten lokal; tombol Chat membuka percakapan.\n" +
                    "6. Menyembunyikan overlay: tombol Sembunyikan, lalu tampilkan lagi dari notifikasi NOVA.\n" +
                    "7. Jika panel hilang saat game berjalan, buka pengaturan baterai dan atur NOVA ke " +
                    "\"Tanpa batasan\"; sebagian HP mematikan layanan latar belakang saat mode game.",
                12f, WHITE
            )
        )
        column.addView(
            text(
                "Batasan: NOVA tidak bisa membaca FPS, beban CPU/GPU, atau layar game. " +
                    "Tidak ada cheat dan tidak ada akses ke memori atau file game.",
                11f, GRAY
            )
        )
    }

    private fun permission(
        name: String,
        reason: String,
        granted: Boolean,
        actionLabel: String,
        action: () -> Unit
    ) {
        column.addView(text(name, 14f, WHITE, bold = true))
        column.addView(text(reason, 11f, GRAY))
        column.addView(
            text(if (granted) "Status: aktif" else "Status: belum diberikan", 12f, if (granted) GREEN else ORANGE)
        )
        if (!granted) column.addView(button(actionLabel, action))
    }

    private fun info(name: String, body: String) {
        column.addView(text(name, 14f, WHITE, bold = true))
        column.addView(text(body, 11f, GRAY))
    }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(8), 0, dp(2))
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
        ).apply { topMargin = dp(6) }
        setOnClickListener { onClick() }
    }
}
