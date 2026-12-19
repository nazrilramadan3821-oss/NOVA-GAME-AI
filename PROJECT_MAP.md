# PROJECT_MAP — NOVA GAME AI

Sumber utama informasi struktur proyek. Diperbarui hanya pada bagian yang berubah.
Terakhir diverifikasi terhadap repo: commit `93fd23b` (Shizuku) + perubahan Monitor CPU/GPU/FPS yang belum di-commit. Status fitur: lihat `IMPLEMENTATION_STATUS.md`.

## 1. Teknologi
- Android native, Kotlin 1.9.24, AGP 8.5.2, Gradle 8.9 (dipasang oleh GitHub Actions, belum ada Gradle wrapper di repo), JDK 17.
- compileSdk 34, targetSdk 34, minSdk 30 (Android 11–14).
- UI dibangun lewat kode (View programatik), tanpa AndroidX/Compose, tanpa dependency runtime. Satu dependency tes: `junit:junit:4.13.2`.
- Package / applicationId: `com.novagame.ai`.

## 2. Struktur (diperbarui untuk UI dashboard gaming futuristik horizontal)
```
.github/workflows/build-apk.yml   CI: tes + assembleDebug + artifact + GitHub Releases
keystore/nova-debug.jks           tanda tangan tetap agar APK bisa di-update (jangan diubah)
app/build.gradle.kts              signingConfig "nova", versionCode = GITHUB_RUN_NUMBER
app/src/main/AndroidManifest.xml
app/src/main/java/com/novagame/ai/
  MainActivity.kt                 layar utama (izin overlay, mulai/hentikan panel, pintasan pengaturan, tanya asisten)
  advice/PerfSnapshot.kt          data murni + label thermal
  advice/Recommender.kt           rekomendasi berbasis aturan (murni, ada unit test)
  ai/AiAssistant.kt               antarmuka AiAssistant + LocalRuleAssistant (offline)
  monitor/SystemMonitor.kt        RAM, baterai, thermal, refresh rate nyata (API Android resmi) + SampleHistory
  monitor/FpsGuide.kt             modul panduan penggunaan FPS counter bawaan OEM/Game Dashboard
  overlay/OverlayService.kt       foreground service + panel overlay + sampling di HandlerThread
  overlay/ArcGaugeView.kt         gauge busur
  overlay/SparklineView.kt        grafik garis
  util/Ui.kt                      ekstensi dp()
app/src/test/.../RecommenderTest.kt
```

## 3. Entry point, service, state
- Entry: `MainActivity` (LAUNCHER). Service: `OverlayService` (foreground, `specialUse`).
- State: `OverlayService.isRunning` (static volatile). Tidak ada navigasi/state management khusus.

## 4. Manifest dan izin (sebelum Gaming Mode)
`SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `POST_NOTIFICATIONS`; ditambah di Gaming Mode: `FOREGROUND_SERVICE_MEDIA_PROJECTION`, `WRITE_SETTINGS`. Service baru: `RecordService` (mediaProjection), `NovaAccessibilityService`. Activity baru: `PermissionsActivity`, `ChatActivity`, `RecordPermissionActivity`.

## 5. API dan penyimpanan
- Tidak ada jaringan, tidak ada API key. SharedPreferences lokal: `nova_prefs` (profil, pengaturan fitur) dan `nova_chat` (riwayat). Tanpa rahasia.

## 6. Fitur yang berfungsi (terverifikasi di HP pengguna, build 2–3)
Overlay panel, gauge RAM/suhu baterai, thermal, tren, tombol Jangan Ganggu/Baterai/Layar, asisten lokal. Belum terverifikasi: tampil di atas Free Fire (menunggu jawaban pengguna).

## 7. Build dan tes (sesuai proyek)
- CI: `gradle --no-daemon testDebugUnitTest assembleDebug` (workflow `Build APK`). Lint belum dijalankan di CI.
- Di lingkungan Claude tidak ada Android SDK dan jaringan Bash dibatasi, jadi build/tes hanya diverifikasi lewat GitHub Actions.

## 8. Keterbatasan Android (berlaku untuk seluruh proyek)
- Beban CPU/GPU dan FPS game tidak dapat dibaca aplikasi biasa; hanya lewat Shizuku (opsional). Rincian per data: `IMPLEMENTATION_STATUS.md` bagian Monitor performa.
- Screenshot via tombol memerlukan layanan Aksesibilitas (aksi sistem), bukan membaca layar.
- Rekam layar memerlukan persetujuan MediaProjection setiap sesi (Android 14 satu kali pakai).
- Kecerahan sistem memerlukan izin "Ubah pengaturan sistem" (WRITE_SETTINGS).
- Overlay NOT_FOCUSABLE tidak bisa menerima keyboard; chat ketik dibuka di jendela terpisah.
- ROM tertentu dapat menahan overlay/mematikan layanan saat mode game.

## 9. Implementation Plan — Gaming Mode
Urutan (dependensi di dalam kurung):
1. Data: `GameProfile`/`NeonTheme` (murni, tes) dan `Prefs` (SharedPreferences) — fondasi untuk profil dan pengaturan fitur.
2. Manifest + resource: izin baru, `<queries>`, tema dialog/translucent, string aksesibilitas, konfigurasi layanan aksesibilitas (1).
3. Alat sistem: `NovaAccessibilityService` (screenshot), `RecordService` + `RecordPermissionActivity` (rekam layar).
4. AI: perluas `LocalRuleAssistant` (tips aman, tolak cheat), `ChatStore`, `ChatActivity` (riwayat, loading/error/retry, mikrofon via RecognizerIntent) (2).
5. `OverlayService`: bubble mengambang + panel bertab Monitor/Alat/AI, animasi, tema/opasitas dari profil, tombol alat (3, 4, 1).
6. `MainActivity` (profil game, pengaturan fitur) + `PermissionsActivity` (izin dan petunjuk) (1, 2).
7. Tes unit tambahan, push, verifikasi CI, `IMPLEMENTATION_STATUS.md`, perbarui peta ini.

## 10. File yang diubah/dibuat untuk Gaming Mode (SELESAI, build 4)
Diubah: `AndroidManifest.xml`, `OverlayService.kt`, `MainActivity.kt`, `AiAssistant.kt`, `styles.xml`, `README.md`.
Baru: `data/GameProfile.kt`, `data/Prefs.kt`, `tools/NovaAccessibilityService.kt`, `record/RecordService.kt`, `record/RecordPermissionActivity.kt`, `chat/ChatStore.kt`, `chat/ChatActivity.kt`, `PermissionsActivity.kt`, `res/xml/nova_accessibility.xml`, `res/values/strings.xml`, tes baru.

## 11. Monitor performa (setelah commit `93fd23b`)
- Shizuku: dependency `dev.rikka.shizuku:api/provider:13.1.5`, `shizuku/ShizukuBridge.kt`, `shizuku/ShellService.kt` (+ AIDL `IShellService`), `monitor/ShellSampler.kt` + `ShellParsers.kt` (murni, ada tes).
- Model status data: `monitor/Metrics.kt` (`DataStatus`, `Metric`, `MetricFormatter`, `MetricMath`, murni, ada tes). Pengumpulan: `monitor/SystemMonitor.kt` (`PerfSample`), `DeviceInfo.kt`, `GpuInfo.kt`.
- Tampilan: strip CPU|GPU|FPS|RAM|TEMP di `OverlayService.buildStrip()`; jeda saat layar mati, deteksi sampel basi.

## 12. UI mendatar
`MainActivity.kt` memegang kerangka (bar atas, nav kiri, halaman, Tools Cepat, bar bawah) dan semua halaman. `ui/NovaOrbView.kt` = bola berputar. Orientasi dikunci di `AndroidManifest.xml`.

## 13. Widget mini
`overlay/OverlayService.kt` (`createBubble`, `dockMini`, `placeMini`, `renderMini`) dan `data/DockMath.kt` (murni, diuji). Prefs: `miniSideMode`, `miniSide`, `miniYFraction`.
