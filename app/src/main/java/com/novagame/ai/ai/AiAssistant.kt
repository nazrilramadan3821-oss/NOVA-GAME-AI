package com.novagame.ai.ai

import com.novagame.ai.advice.PerfSnapshot
import com.novagame.ai.advice.Recommender
import com.novagame.ai.advice.ThermalLabels
import java.util.Locale

data class AiStatus(val label: String, val online: Boolean)

/**
 * Antarmuka asisten AI. Sengaja terpisah dari monitoring: monitoring tetap jalan
 * tanpa internet. Implementasi online (jika nanti dibuat) harus memakai backend aman,
 * bukan API key di dalam APK.
 */
interface AiAssistant {
    val status: AiStatus
    fun answer(question: String, snapshot: PerfSnapshot): String
}

/** Asisten offline berbasis aturan. Tidak memakai internet. */
class LocalRuleAssistant : AiAssistant {

    override val status = AiStatus(
        label = "AI lokal (offline, berbasis aturan). AI online: belum dikonfigurasi.",
        online = false
    )

    override fun answer(question: String, snapshot: PerfSnapshot): String {
        val q = question.lowercase(Locale.ROOT)
        val temp = snapshot.batteryTempC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "Tidak tersedia"
        return when {
            q.contains("fps") || q.contains("lag") || q.contains("patah") ->
                "FPS game tidak dapat dibaca aplikasi ini tanpa akses khusus, jadi saya tidak menampilkan angka FPS. " +
                    "Yang terbaca: RAM sistem ${snapshot.ramUsedPercent}%, suhu baterai $temp. " +
                    Recommender.advise(snapshot).first()

            q.contains("ram") || q.contains("memori") ->
                "RAM sistem terpakai ${snapshot.ramUsedPercent}% (tersedia ${snapshot.ramAvailMb} MB dari ${snapshot.ramTotalMb} MB). " +
                    "Ini statistik seluruh sistem, bukan RAM game tertentu."

            q.contains("suhu") || q.contains("panas") ->
                "Suhu baterai: $temp. Status thermal sistem: ${ThermalLabels.name(snapshot.thermalStatus)}. " +
                    "Suhu CPU/GPU tidak tersedia untuk aplikasi biasa."

            q.contains("grafis") || q.contains("setting") || q.contains("saran") || q.contains("rekomendasi") ->
                Recommender.advise(snapshot).joinToString("\n")

            else ->
                "RAM sistem ${snapshot.ramUsedPercent}%, suhu baterai $temp, thermal ${ThermalLabels.name(snapshot.thermalStatus)}. " +
                    "Tanyakan tentang RAM, suhu, FPS, atau saran grafis."
        }
    }
}
