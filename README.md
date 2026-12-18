# NOVA GAME AI

Panel gaya "game turbo" (Android 11–14) yang tampil di atas game: gauge RAM dan suhu baterai, durasi sesi, sisa baterai, status thermal, tren singkat, dan tombol cepat (Jangan Ganggu, Baterai, Layar, Buka NOVA). Kotlin + Android SDK, tanpa dependency tambahan.

## Yang tersedia dan batasannya

- RAM: statistik seluruh sistem, **bukan** RAM Free Fire.
- Suhu: suhu baterai + status thermal Android. Suhu CPU/GPU tidak tersedia untuk aplikasi biasa ("Tidak tersedia").
- Beban CPU % dan GPU %: **tidak tersedia**. Android memblokir pembacaannya untuk aplikasi biasa (panel Game Turbo bawaan HP bisa karena ia bagian dari sistem). Gauge NOVA memakai RAM dan suhu baterai yang asli.
- FPS: **tidak tersedia**. Android tidak mengizinkan aplikasi biasa membaca FPS game lain, dan refresh rate layar bukan FPS game.
- Booster: hanya jalan pintas ke pengaturan baterai, layar, dan Jangan Ganggu, plus saran teks. Tidak ada root, tidak mematikan proses, tidak menyentuh file/memori game.
- Asisten AI: saat ini lokal (offline, berbasis aturan). Antarmuka `AiAssistant` disiapkan untuk AI online lewat backend aman nanti (jangan taruh API key di APK).

## Tanda pengenal (signing) agar update APK mudah

APK baru hanya bisa menimpa yang lama jika **tanda tangannya sama** dan **versionCode lebih besar**.

- `versionCode` = nomor run GitHub Actions, naik otomatis tiap build.
- Tanda tangan default: `keystore/nova-debug.jks` (ada di repo, untuk pemakaian pribadi). Selama file ini tidak diganti, semua build bisa saling menimpa. **Jangan hapus/ubah file ini.**
- Karena repo publik, siapa pun bisa melihat keystore itu. Untuk keamanan lebih, isi GitHub Secrets (Settings → Secrets and variables → Actions): `NOVA_KEYSTORE_BASE64`, `NOVA_STORE_PASSWORD`, `NOVA_KEY_ALIAS`, `NOVA_KEY_PASSWORD`. Catatan: berganti keystore berarti sekali copot-pasang aplikasi.

## Mengunduh dan memasang (dari browser HP)

1. Buka tab **Releases** di repository, pilih build terbaru, unduh file `.apk`.
   (Alternatif: tab **Actions** → run terbaru → Artifacts.)
2. Buka file APK, izinkan "pasang dari sumber ini" jika diminta, lalu **Pasang/Update**.
3. Buka NOVA GAME AI → "Izinkan tampil di atas aplikasi lain" → aktifkan → kembali → "Mulai panel".
4. Buka Free Fire; panel muncul di pojok kiri atas. Geser untuk memindah, `–`/`+` untuk memperkecil/memperbesar, `✕` untuk menutup.

Menjalankan build manual: tab **Actions** → *Build APK* → **Run workflow**.
