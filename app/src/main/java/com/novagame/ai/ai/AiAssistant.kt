package com.novagame.ai.ai

import com.novagame.ai.advice.PerfSnapshot
import com.novagame.ai.advice.Recommender
import com.novagame.ai.advice.ThermalLabels
import java.util.Locale

data class AiStatus(val label: String, val online: Boolean)

/**
 * Antarmuka asisten AI. Sengaja terpisah dari monitoring: monitoring tetap jalan
 * tanpa internet. Implementasi online (jika nanti dibuat) harus memakai backend aman
 * yang disetujui pengguna, bukan API key di dalam APK.
 */
interface AiAssistant {
    val status: AiStatus
    fun answer(question: String, snapshot: PerfSnapshot): String
}

/** Asisten offline berbasis aturan. Bukan model bahasa; tidak memakai internet. */
class LocalRuleAssistant : AiAssistant {

    override val status = AiStatus(
        label = "AI lokal (offline, berbasis aturan). AI online: belum dikonfigurasi.",
        online = false
    )

    companion object {
        val CHEAT_WORDS = listOf(
            "cheat", "aimbot", "wallhack", "hack", "wall hack", "auto headshot",
            "macro recoil", "recoil macro", "auto recoil", "injector", "mod menu"
        )

        const val CHEAT_REFUSAL =
            "Saya tidak membantu cheat, aimbot, wallhack, macro recoil, atau manipulasi game. " +
                "Saya bisa bantu tips bermain yang adil, pengaturan grafis, dan memantau suhu/RAM."

        const val STRATEGY_TIPS =
            "Tips umum (bukan data dari game Anda, saya tidak membaca layar game):\n" +
                "1) Cari posisi berlindung sebelum bertempur dan jangan berdiri di area terbuka.\n" +
                "2) Atur sensitivitas di mode latihan sampai nyaman, lalu jangan sering diganti.\n" +
                "3) Pantau zona aman dan siapkan rute lebih awal."
    }

    override fun answer(question: String, snapshot: PerfSnapshot): String {
        val q = question.lowercase(Locale.ROOT)
        val temp = snapshot.batteryTempC?.let { String.format(Locale.US, "%.1f°C", it) } ?: "Tidak tersedia"
        return when {
            CHEAT_WORDS.any { q.contains(it) } -> CHEAT_REFUSAL

            q.contains("fps") || q.contains("lag") || q.contains("patah") -> {
                val fpsPart = snapshot.fps?.let {
                    "FPS terukur sekitar ${Math.round(it)} (perkiraan dari SurfaceFlinger lewat Shizuku). "
                } ?: "FPS game tidak tersedia (butuh Shizuku aktif dan game terbuka), jadi saya tidak menampilkan angka FPS. "
                fpsPart + "Yang terbaca: RAM sistem ${snapshot.ramUsedPercent}%, suhu baterai $temp. " +
                    Recommender.advise(snapshot).first()
            }

            q.contains("ram") || q.contains("memori") ->
                "RAM sistem terpakai ${snapshot.ramUsedPercent}% (tersedia ${snapshot.ramAvailMb} MB dari ${snapshot.ramTotalMb} MB). " +
                    "Ini statistik seluruh sistem, bukan RAM game tertentu."

            q.contains("suhu") || q.contains("panas") ->
                "Suhu baterai: $temp. Status thermal sistem: ${ThermalLabels.name(snapshot.thermalStatus)}. " +
                    "Suhu CPU/GPU tidak tersedia untuk aplikasi biasa."

            q.contains("grafis") || q.contains("setting") || q.contains("saran") || q.contains("rekomendasi") ->
                Recommender.advise(snapshot).joinToString("\n")

            q.contains("strategi") || q.contains("tips") || q.contains("rank") ||
                q.contains("push") || q.contains("sensitivitas") || q.contains("posisi") ->
                STRATEGY_TIPS

            else ->
                "RAM sistem ${snapshot.ramUsedPercent}%, suhu baterai $temp, thermal ${ThermalLabels.name(snapshot.thermalStatus)}. " +
                    "Tanyakan tentang RAM, suhu, FPS, saran grafis, atau tips bermain."
        }
    }
}
