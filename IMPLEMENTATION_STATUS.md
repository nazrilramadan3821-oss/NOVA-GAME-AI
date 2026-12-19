# IMPLEMENTATION_STATUS — Gaming Mode

Terakhir diperbarui: Monitor CPU/GPU/FPS (setelah commit `93fd23b`, Shizuku). Belum di-build/dites; lihat bagian "Monitor performa".

## Hasil build dan tes (terverifikasi)
- GitHub Actions run #4: **sukses** (`testDebugUnitTest` + `assembleDebug`), APK `NOVA-GAME-AI-build4.apk` (2,5 MB) terbit di Releases.
- Tes unit: `RecommenderTest`, `GameProfileTest`, `LocalRuleAssistantTest` (dijalankan di CI, lulus).
- Lint: belum dijalankan.
- **Belum diuji di perangkat**: semua perilaku UI/overlay di bawah ini hanya terkompilasi, belum dicoba di HP. Status "Siap uji" berarti kode ada dan build lulus.

## Fitur
| Fitur | Status |
|---|---|
| Widget mini pipih di tepi layar (logo N, FPS, RAM; geser lalu menempel; ketuk buka panel; posisi diingat; sisi kiri/kanan bisa dipilih) | Siap uji (build belum dijalankan) |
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

## Monitor performa (CPU / GPU / FPS / RAM / TEMP)
Strip di tab Monitor: **CPU | GPU | FPS | RAM | TEMP**, tiap sel berstatus `ACTUAL` / `ESTIMATED` / `N/A`. Ketuk sel untuk melihat sumber atau alasan N/A.

| Data | Tanpa Shizuku | Dengan Shizuku | Catatan |
|---|---|---|---|
| CPU perangkat (%) | N/A (`/proc/stat` diblokir sejak Android 8) | ACTUAL | Dibaca `/proc/stat` |
| Frekuensi CPU | ACTUAL hanya jika sysfs boleh dibaca (banyak HP menolak), selain itu N/A | ACTUAL | Tampil di sel CPU bila persen tidak ada |
| CPU NOVA sendiri | ACTUAL (`Process.getElapsedCpuTime`) | sama | Hanya di baris detail; BUKAN CPU game |
| GPU (%) | N/A | ACTUAL bila sysfs vendor dikenal (Adreno kgsl, Mali/devfreq) | Selain itu N/A |
| Nama GPU | ACTUAL (EGL/GLES) | sama | Hanya identitas chip, tidak pernah ditampilkan sebagai persen |
| FPS | N/A | ACTUAL jika paket game dipilih di profil; ESTIMATED jika layer ditebak dari aplikasi fokus | Dari waktu present layer di SurfaceFlinger |
| RAM sistem | ACTUAL | sama | + RAM NOVA sendiri (PSS) di detail |
| TEMP | ACTUAL (suhu baterai) | sama | Bukan suhu CPU/GPU |
| Refresh rate layar | ACTUAL | sama | Ditampilkan terpisah, bukan FPS |
| Info perangkat | ACTUAL | sama | Merek, model, Android, SoC (API 31+) |

Perilaku: sampel basi (>3x interval) mengosongkan strip menjadi N/A, bukan menampilkan angka lama. Pembacaan Shizuku hanya berjalan saat panel terbuka dan terlihat; layar mati menghentikan seluruh sampling.

### Jalur izin DUMP (tanpa Shizuku, hanya FPS)
- Pengguna menjalankan sekali: `adb shell pm grant com.novagame.ai android.permission.DUMP` (PC, atau terminal ADB di HP). Tombol salin ada di layar utama NOVA.
- NOVA lalu menjalankan sendiri `dumpsys window` dan `dumpsys SurfaceFlinger` (daftar putih ketat di `access/DumpAccess.kt`) untuk FPS dan aplikasi fokus.
- **Tidak** membuka `/proc/stat` dan sysfs GPU (diblokir SELinux): CPU dan GPU tetap N/A di mode ini dan panel menyebutkannya.
- Prioritas sumber: Shizuku (lengkap) > DUMP (FPS saja) > tidak ada.
- **Belum terverifikasi di HP**: apakah `SurfaceFlinger --latency` benar-benar dapat dibaca hanya dengan izin DUMP berbeda per HP/ROM. Jika gagal, FPS tampil N/A dan Diagnostik menunjukkan keluarannya.

### Batas Android (jangan dijanjikan)
- **Aplikasi biasa bisa**: RAM sistem (ActivityManager), suhu/level baterai, thermal status & headroom (PowerManager), refresh rate, nama GPU (EGL), CPU proses sendiri, jumlah core.
- **Aplikasi biasa tidak bisa (andal)**: beban CPU/GPU perangkat, FPS game lain, suhu CPU/GPU, frekuensi CPU di banyak HP.
- **Butuh Shizuku (izin eksplisit pengguna, setara ADB)**: `/proc/stat`, sysfs GPU vendor, `dumpsys SurfaceFlinger --latency`. Tidak semua HP punya sysfs GPU yang terbaca.
- **Hanya aplikasi sistem / izin khusus**: `DUMP`, `READ_FRAME_BUFFER`, `PACKAGE_USAGE_STATS` tidak memberi FPS; API GPU khusus produsen tidak ada yang publik lintas merek.
- **Butuh root (tidak dipakai)**: membaca memori game atau statistik proses aplikasi lain.
- **Tidak relevan untuk game lain**: `FrameMetrics` hanya mengukur jendela milik NOVA sendiri; `ADPF PerformanceHintManager` hanya memberi petunjuk dari aplikasi ke sistem, bukan membaca performa game lain.

### File diubah/dibuat
Baru: `monitor/Metrics.kt`, `monitor/DeviceInfo.kt`, `monitor/GpuInfo.kt`, `access/DumpAccess.kt`, `test/.../monitor/MetricsTest.kt`, `test/.../access/DumpAccessTest.kt`.
Diubah: `AndroidManifest.xml` (izin DUMP), `MainActivity.kt` (bagian DUMP + diagnostik), `monitor/SystemMonitor.kt`, `monitor/ShellSampler.kt`, `monitor/ShellParsers.kt`, `overlay/OverlayService.kt`.

### Cara uji di HP
1. Pasang APK build terbaru. Buka NOVA, mulai Gaming Mode.
2. Tanpa Shizuku: strip harus menunjukkan RAM dan TEMP `ACTUAL`; CPU/GPU/FPS `N/A` (CPU bisa menampilkan MHz jika HP mengizinkan). Baris bawah menampilkan nama GPU dan Hz layar.
3. Dengan Shizuku (jalankan, beri izin ke NOVA): pilih paket game di profil, buka game, ketuk bubble. FPS `ACTUAL`, CPU `ACTUAL`; GPU `ACTUAL` hanya jika HP didukung.
4. Matikan layar 10 detik lalu nyalakan: strip menjadi N/A sebentar lalu terisi lagi, tidak menampilkan angka lama.
5. Laporkan HP/Android dan isi tombol Diagnostik FPS/CPU/GPU bila ada yang N/A padahal Shizuku aktif.

## Tampilan mendatar (landscape)
- `MainActivity` dan `PermissionsActivity` dikunci `sensorLandscape`. Layar penuh, jarak otomatis dari poni dan keyboard.
- Susunan: bar atas (logo, CPU/GPU/RAM/FPS langsung dengan status, pengaturan, tutup), navigasi kiri (Beranda, AI Assistant, Game Tools, Stats & Info, Pengaturan, Tentang), halaman tengah, Tools Cepat di kanan (hanya Beranda), bar bawah (notifikasi, pilih profil, Mulai/Hentikan).
- Bola tengah: `ui/NovaOrbView.kt`. Berputar sendiri; bisa diputar dengan jari dan meluncur lalu kembali ke kecepatan normal. Berhenti saat layar tidak terlihat.
- Angka di bar atas dibaca langsung (interval 2 detik, hanya saat layar utama terlihat). Tidak ada angka contoh; tanpa akses tampil N/A.
- Fitur lama dipindah, bukan dihapus: profil dan Optimasi aman di Game Tools; Shizuku, DUMP, fitur panel, izin di Pengaturan; diagnostik di Stats & Info; asisten di AI Assistant.
- Beda dari mockup, demi kejujuran: "Boost FPS" menjadi **Saran FPS**, "Bersihkan Memori" menjadi **Cek Memori** (Android melarang aplikasi biasa menutup aplikasi lain), "Mode Gaming" menyalakan Jangan Ganggu, dropdown "Mode" menjadi **pilih profil game**, "Optimasi Performa" menjadi "Saran Performa".
- **Belum dikompilasi dan belum dilihat di HP.** Ukuran font dan proporsi mungkin perlu disetel setelah dicoba di layar nyata.

## Widget mini (pengganti bubble bulat)
- Tombol – di panel menciutkan panel menjadi persegi panjang pipih 138x30 dp, sisi yang menempel ke tepi dibuat rata, tema hitam-biru dengan garis neon sesuai profil. Isi: logo N, FPS, RAM.
- FPS: putih = ACTUAL, oranye `~` = ESTIMATED, abu `–` = N/A. RAM berwarna menurut tingkat. Nilai basi menjadi `–`.
- Geser dengan jari, lepas: menempel ke tepi terdekat (animasi 140 ms). Ketuk: panel terbuka di sisi yang sama sejajar tinggi widget.
- Posisi tersimpan di `nova_prefs` (`mini_side`, `mini_y` sebagai pecahan tinggi layar agar aman saat rotasi). Pengaturan > Widget mini: Ikuti posisi terakhir / Selalu kiri / Selalu kanan.
- Dimulai dari tengah tepi layar (45% tinggi), area yang pada kebanyakan game landscape berada di antara minimap dan joystick/tombol tembak. NOVA tidak bisa mengetahui letak tombol game; jika menutup sesuatu, geser ke posisi lain atau kecilkan opasitas lewat profil.
- Memakai jendela overlay yang sama (`TYPE_APPLICATION_OVERLAY`, NOT_FOCUSABLE), jadi sentuhan di luar widget tetap sampai ke game. Meminta pengecualian gestur Kembali di area widget (`systemGestureExclusionRects`), dan memakai `DockMath` yang diuji unit.
- Selama widget terlihat, pembacaan Shizuku/DUMP berjalan tiap 3 detik agar FPS tetap hidup; layar mati menghentikannya.
- Belum diuji di HP: perilaku di dekat poni, ROM yang menahan overlay, dan di atas Free Fire.

## Tombol "Aktifkan FPS" (pemandu izin DUMP)
- Ada di Stats & Info, di Pengaturan, dan di sel FPS bar atas. Satu tombol, langkah berikutnya otomatis: pasang Shizuku, jalankan Shizuku (Debugging nirkabel), beri izin NOVA, lalu NOVA menjalankan sendiri `pm grant ... DUMP` lewat Shizuku.
- Aplikasi tidak bisa memberi izin DUMP ke dirinya sendiri; harus ada Shizuku/ADB sekali. Setelah diberikan, izin DUMP tetap ada walau Shizuku dihentikan atau HP restart, dan FPS tetap terbaca (CPU/GPU tetap butuh Shizuku).
- Logika langkah: `access/DumpActivator.kt` (`nextStep` murni, ada tes).
- Belum diuji di HP: respons `pm grant` di vivo/Funtouch bisa menolak; dialog akan menampilkan jawaban HP.

## 14. Desain overlay ala gaming
- Panel dalam game: bingkai neon bersudut miring (`NeonFrameDrawable`), rel ikon tab di kiri (Monitor/Alat/AI), ring FPS besar, baris CPU/GPU/RAM/SUHU/BATERAI dengan batang neon (`NeonBarView`) dan label ACTUAL/ESTIMATED/N/A tetap ada.
- Widget mini: bingkai neon, badge "N", FPS besar (cyan ≥50, oranye 30–49, merah <30 untuk data ACTUAL; `~` oranye untuk ESTIMATED; abu-abu untuk N/A), RAM %.
- Hanya tampilan yang berubah; logika data, docking, dan izin tidak diubah. Build hijau di GitHub Actions; belum diuji visual di HP.
