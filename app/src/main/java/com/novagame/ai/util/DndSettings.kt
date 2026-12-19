package com.novagame.ai.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/** Membuka halaman akses Jangan Ganggu milik NOVA; jika ROM tidak punya halaman detail, buka daftar umum. */
object DndSettings {
    /** Nama aksi halaman detail akses Jangan Ganggu per aplikasi (tidak ada konstantanya di SDK publik). */
    private const val ACTION_DETAIL = "android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS"

    fun open(context: Context) {
        val detail = Intent(
            ACTION_DETAIL,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(detail)
        } catch (_: Exception) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {
                // ROM tanpa halaman ini
            }
        }
    }
}
