package com.novagame.ai.advice

import java.util.Locale

/**
 * Rekomendasi berbasis aturan sederhana dari data sistem yang benar-benar terbaca.
 * Tidak mengklaim meningkatkan FPS; hanya saran yang dilakukan pengguna sendiri.
 */
object Recommender {

    const val FPS_NOTE =
        "Catatan: FPS game tidak dapat dibaca aplikasi ini, jadi saran hanya berdasarkan RAM dan suhu sistem."

    fun advise(s: PerfSnapshot): List<String> {
        val tips = mutableListOf<String>()

        if (s.ramUsedPercent >= 85) {
            tips += "RAM sistem hampir penuh (${s.ramUsedPercent}%). Tutup aplikasi latar belakang secara manual dan turunkan kualitas grafis game."
        } else if (s.ramUsedPercent >= 70) {
            tips += "RAM sistem cukup terpakai (${s.ramUsedPercent}%). Jika game patah-patah, coba grafis yang lebih rendah."
        }

        val temp = s.batteryTempC
        if (temp != null) {
            val t = String.format(Locale.US, "%.1f", temp)
            if (temp >= 42f) {
                tips += "Suhu baterai tinggi ($t°C). Turunkan grafis/frame rate di pengaturan game, lepas casing, dan beri jeda."
            } else if (temp >= 38f) {
                tips += "Suhu baterai mulai hangat ($t°C). Pantau terus; hindari mengisi daya sambil bermain."
            }
        }

        val thermal = s.thermalStatus
        if (thermal != null && thermal >= 2) {
            tips += "Sistem melaporkan thermal ${ThermalLabels.name(thermal)}; Android dapat membatasi performa otomatis. Turunkan grafis atau istirahat sejenak."
        }

        if (tips.isEmpty()) {
            tips += "Kondisi sistem normal berdasarkan data yang tersedia."
        }
        tips += FPS_NOTE
        return tips
    }
}
