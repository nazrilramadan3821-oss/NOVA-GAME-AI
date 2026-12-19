package com.novagame.ai.monitor

import android.content.Context
import android.os.Build

object FpsGuide {
    data class GuideInfo(
        val oemName: String,
        val guideSteps: String,
        val dashboardName: String
    )

    fun getDeviceFpsGuide(context: Context): GuideInfo {
        val manufacturer = Build.MANUFACTURER.lowercase()
        val brand = Build.BRAND.lowercase()

        return when {
            manufacturer.contains("xiaomi") || manufacturer.contains("redmi") || brand.contains("poco") -> {
                GuideInfo(
                    oemName = "Xiaomi / Redmi / POCO",
                    dashboardName = "Game Turbo",
                    guideSteps = "1. Buka aplikasi Keamanan (Security) > Game Turbo.\n" +
                            "2. Atau swipe dari sudut kiri/kanan atas layar saat game berjalan untuk membuka panel Game Turbo.\n" +
                            "3. Ketuk ikon Pengaturan (Gear) di Game Turbo > Fitur Tambahan / Tampilan.\n" +
                            "4. Aktifkan 'FPS' atau 'Monitor Performa' untuk menampilkan counter bawaan."
                )
            }
            manufacturer.contains("samsung") -> {
                GuideInfo(
                    oemName = "Samsung Galaxy",
                    dashboardName = "Game Launcher / Game Booster",
                    guideSteps = "1. Buka aplikasi Game Launcher.\n" +
                            "2. Ketuk menu 'More' (Lainnya) di pojok kanan bawah > Game Booster.\n" +
                            "3. Buka panel Game Booster dari navigation bar / floating icon saat game berjalan.\n" +
                            "4. Ketuk ikon Performa / Labs untuk melihat informasi FPS atau gunakan plugin 'Perf Z' dari Good Guardians."
                )
            }
            manufacturer.contains("oppo") || brand.contains("realme") -> {
                GuideInfo(
                    oemName = "OPPO / Realme",
                    dashboardName = "Game Space / Games",
                    guideSteps = "1. Buka aplikasi Game Space / Games.\n" +
                            "2. Swipe dari sisi kiri layar ke dalam saat game berjalan untuk memunculkan panel Sidebar.\n" +
                            "3. Aktifkan 'Pro Gamer Mode' atau lihat statistik performa (jika didukung versi ColorOS/Realme UI Anda)."
                )
            }
            manufacturer.contains("vivo") || brand.contains("iqoo") -> {
                GuideInfo(
                    oemName = "Vivo / iQOO",
                    dashboardName = "Ultra Game Mode",
                    guideSteps = "1. Buka Pengaturan > Ultra Game Mode.\n" +
                            "2. Tambahkan game Anda ke daftar.\n" +
                            "3. Swipe ke kiri dari tepi layar saat game berjalan untuk membuka panel Ultra Game Mode.\n" +
                            "4. Lihat informasi FPS dan CPU/GPU real-time di panel tersebut."
                )
            }
            manufacturer.contains("asus") -> {
                GuideInfo(
                    oemName = "ASUS ROG",
                    dashboardName = "Armoury Crate / Game Genie",
                    guideSteps = "1. Swipe dari tepi kiri layar untuk membuka panel Game Genie.\n" +
                            "2. Aktifkan 'FPS' atau 'Real-time Info' pada panel overlay Game Genie."
                )
            }
            else -> {
                GuideInfo(
                    oemName = Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
                    dashboardName = "Game Dashboard Bawaan",
                    guideSteps = "1. Cek pengaturan sistem untuk menu 'Game Mode', 'Game Space', atau 'Floating Dashboard'.\n" +
                            "2. Akses panel game bawaan melalui gestur swipe pinggir layar saat bermain.\n" +
                            "3. Tanpa akses root/ADB, pembacaan FPS game eksternal dibatasi oleh sistem Android (11-14).\n" +
                            "4. Gunakan FPS counter resmi dari OEM HP Anda di atas."
                )
            }
        }
    }
}
