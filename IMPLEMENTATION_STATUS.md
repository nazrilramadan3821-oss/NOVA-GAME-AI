# IMPLEMENTATION_STATUS — Gaming Mode

Terakhir diperbarui: build 4 (commit `70f9130`).

## Hasil build dan tes (terverifikasi)
- GitHub Actions run #4: **sukses** (`testDebugUnitTest` + `assembleDebug`), APK `NOVA-GAME-AI-build4.apk` (2,5 MB) terbit di Releases.
- Tes unit: `RecommenderTest`, `GameProfileTest`, `LocalRuleAssistantTest` (dijalankan di CI, lulus).
- Lint: belum dijalankan.
- **Belum diuji di perangkat**: semua perilaku UI/overlay di bawah ini hanya terkompilasi, belum dicoba di HP. Status "Siap uji" berarti kode ada dan build lulus.

## Fitur
| Fitur | Status |
|---|---|
| Bubble mengambang (geser, ketuk buka/tutup) | Siap uji |
| Panel bertab Monitor / Alat / AI, bisa digeser, animasi ringan | Siap uji |
| Monitor: RAM sistem, suhu baterai, thermal, durasi, baterai, grafik, tren | Berfungsi di HP (build 2–3), tata letak baru siap uji |
| Screenshot | Siap uji; butuh layanan Aksesibilitas "NOVA Screenshot" diaktifkan pengguna |
| Rekam layar | Siap uji; dialog persetujuan sistem tiap sesi; hasil di Movies/NOVA; tanpa audio |
| Volume ± | Siap uji (stream media) |
| Kecerahan ± | Siap uji; butuh izin "ubah pengaturan sistem"; mengubah mode ke manual |
| Jangan Ganggu, pintasan Baterai/Layar/Buka NOVA | Siap uji |
| Sembunyikan/tampilkan overlay | Siap uji; tampil lagi lewat notifikasi |
| Chat AI lokal (riwayat, loading, galat+coba lagi, mikrofon) | Siap uji |
| Profil game (tambah, pilih, tema, opasitas, mulai terlipat, hapus) | Siap uji |
| Pengaturan fitur (grafik, tab Alat, tab AI, animasi) | Siap uji; berlaku saat panel dimulai ulang |
| Halaman Izin & Petunjuk | Siap uji |

## Belum selesai / tidak mungkin (alasan)
- **FPS, beban CPU/GPU, suhu CPU/GPU**: Android tidak mengizinkan aplikasi biasa membacanya. Ditampilkan "tidak tersedia". Jalur lain (Shizuku) belum dikerjakan.
- **AI online / pemilihan provider**: belum ada. Hanya `LocalRuleAssistant` (berbasis aturan, bukan model bahasa). Antarmuka `AiAssistant` siap, tetapi online butuh backend aman dan persetujuan pengguna (tanpa API key di APK).
- **Deteksi game otomatis / ganti profil saat game dibuka**: tidak dibuat. Profil dipilih manual.
- **Rekam layar dengan audio**: belum.
- **Chat lewat keyboard di panel**: overlay tidak bisa menerima keyboard, jadi chat dibuka sebagai jendela terpisah.
- **Panel di atas Free Fire**: belum terkonfirmasi. Sebagian ROM menahan overlay/menghentikan layanan saat mode game.
- Gradle wrapper belum ada di repo (CI memakai Gradle 8.9 dari action).

## Izin Android
`SYSTEM_ALERT_WINDOW`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE`, `FOREGROUND_SERVICE_MEDIA_PROJECTION`, `POST_NOTIFICATIONS`, `WRITE_SETTINGS` (khusus kecerahan). Akses khusus: Aksesibilitas (screenshot), Jangan Ganggu. Tidak ada izin mikrofon, penyimpanan, atau internet.

## File diubah/dibuat
Diubah: `AndroidManifest.xml`, `OverlayService.kt` (bubble + panel bertab), `MainActivity.kt` (profil, pengaturan), `AiAssistant.kt` (tips aman, tolak cheat), `styles.xml`, `README.md`.
Baru: `data/GameProfile.kt`, `data/Prefs.kt`, `tools/NovaAccessibilityService.kt`, `record/RecordService.kt`, `record/RecordPermissionActivity.kt`, `chat/ChatStore.kt`, `chat/ChatActivity.kt`, `PermissionsActivity.kt`, `res/xml/nova_accessibility.xml`, `res/values/strings.xml`, dua tes baru, `PROJECT_MAP.md`.

## Menjalankan
1. Unduh APK terbaru dari tab Releases, pasang (menimpa versi lama).
2. Buka NOVA → Izin & petunjuk → berikan izin overlay → Mulai Gaming Mode.
3. Tambah profil game (opsional), buka game, ketuk bubble "N".
4. Build manual: tab Actions → Build APK → Run workflow.
