package com.novagame.ai.access

import android.content.Context
import android.content.pm.PackageManager
import com.novagame.ai.shizuku.ShizukuBridge
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Jalur alternatif tanpa Shizuku: izin `android.permission.DUMP` yang diberikan pengguna SEKALI lewat
 * ADB (`pm grant`). Dengan izin itu aplikasi boleh menjalankan `dumpsys` sendiri.
 *
 * Batas: DUMP tidak membuka /proc/stat dan sysfs GPU (diblokir SELinux untuk aplikasi biasa),
 * jadi jalur ini hanya mencakup FPS dan deteksi aplikasi fokus. CPU/GPU tetap butuh Shizuku.
 * Hanya perintah dumpsys yang sangat spesifik yang dijalankan (lihat [isAllowed]).
 */
object DumpAccess {

    const val PERMISSION = "android.permission.DUMP"
    const val GRANT_COMMAND = "adb shell pm grant com.novagame.ai android.permission.DUMP"

    private val allowed = Regex(
        """^dumpsys (window|SurfaceFlinger --list|SurfaceFlinger --latency '[^']+'""" +
            """|SurfaceFlinger --timestats (-enable|-disable|-dump -maxlayers \d{1,3}))""" +
            """( \| grep (mCurrentFocus|'[\w.]+'))?$"""
    )

    private val executor by lazy { Executors.newCachedThreadPool() }

    /** Daftar putih perintah; semua yang lain ditolak sebelum dijalankan. */
    fun isAllowed(command: String): Boolean = allowed.matches(command)

    fun isGranted(context: Context): Boolean =
        context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    /** Menjalankan perintah dumpsys yang diizinkan. null jika ditolak, gagal, atau izin belum ada. */
    fun run(command: String): String? {
        if (!isAllowed(command)) return null
        return try {
            val process = ProcessBuilder("sh", "-c", command).redirectErrorStream(true).start()
            val reader = executor.submit<String> { process.inputStream.bufferedReader().use { it.readText() } }
            try {
                val text = reader.get(5, TimeUnit.SECONDS)
                if (text.contains("Permission Denial", ignoreCase = true)) null else text
            } catch (_: Exception) {
                null
            } finally {
                process.destroy()
            }
        } catch (_: Exception) {
            null
        }
    }
}

/** Memilih sumber akses: Shizuku jika siap (paling lengkap), lalu izin DUMP, lalu tidak ada. */
object PrivilegedShell {

    enum class Mode { NONE, SHIZUKU, DUMP }

    fun mode(context: Context): Mode = when {
        ShizukuBridge.isReady() -> Mode.SHIZUKU
        DumpAccess.isGranted(context) -> Mode.DUMP
        else -> Mode.NONE
    }

    /** Panggil hanya dari thread latar belakang. */
    fun run(context: Context, command: String): String? = when (mode(context)) {
        Mode.SHIZUKU -> ShizukuBridge.run(command)
        Mode.DUMP -> DumpAccess.run(command)
        Mode.NONE -> null
    }
}
