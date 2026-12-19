package com.novagame.ai.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.IBinder
import rikka.shizuku.Shizuku

enum class ShizukuState(val label: String) {
    NOT_INSTALLED("Shizuku belum terpasang"),
    NOT_RUNNING("Shizuku terpasang tapi belum dijalankan"),
    NO_PERMISSION("Shizuku aktif, NOVA belum diberi izin"),
    CONNECTING("Menghubungkan ke Shizuku…"),
    READY("Siap: FPS/CPU/GPU dapat dibaca")
}

/** Jembatan ke Shizuku. Semua pemanggilan dibungkus agar tidak crash jika Shizuku tidak ada. */
object ShizukuBridge {

    const val PACKAGE = "moe.shizuku.privileged.api"
    private const val REQUEST_CODE = 7001

    @Volatile
    private var service: IShellService? = null

    @Volatile
    private var binding = false

    private val connection = object : android.content.ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            service = if (binder != null && binder.pingBinder()) IShellService.Stub.asInterface(binder) else null
            binding = false
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            service = null
            binding = false
        }
    }

    private fun running(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Throwable) {
        false
    }

    fun hasPermission(): Boolean = try {
        running() && !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    private fun installed(context: Context): Boolean = try {
        context.packageManager.getPackageInfo(PACKAGE, 0)
        true
    } catch (_: Exception) {
        false
    }

    fun state(context: Context): ShizukuState = when {
        !running() -> if (installed(context)) ShizukuState.NOT_RUNNING else ShizukuState.NOT_INSTALLED
        !hasPermission() -> ShizukuState.NO_PERMISSION
        service == null -> ShizukuState.CONNECTING
        else -> ShizukuState.READY
    }

    fun isReady(): Boolean = service != null && hasPermission()

    /** Meminta izin lewat dialog Shizuku. @return false jika Shizuku tidak berjalan. */
    fun requestPermission(): Boolean = try {
        if (!running() || Shizuku.isPreV11()) {
            false
        } else {
            Shizuku.requestPermission(REQUEST_CODE)
            true
        }
    } catch (_: Throwable) {
        false
    }

    fun addPermissionListener(listener: Shizuku.OnRequestPermissionResultListener) {
        try {
            Shizuku.addRequestPermissionResultListener(listener)
        } catch (_: Throwable) {
            // Shizuku tidak tersedia
        }
    }

    fun removePermissionListener(listener: Shizuku.OnRequestPermissionResultListener) {
        try {
            Shizuku.removeRequestPermissionResultListener(listener)
        } catch (_: Throwable) {
            // diabaikan
        }
    }

    /** Menghubungkan ke UserService shell jika izin sudah ada. Aman dipanggil berulang. */
    fun ensureBound(context: Context) {
        if (service != null || binding || !hasPermission()) return
        try {
            binding = true
            val args = Shizuku.UserServiceArgs(
                ComponentName(context.packageName, ShellService::class.java.name)
            ).daemon(false).processNameSuffix("shell").debuggable(false).version(1)
            Shizuku.bindUserService(args, connection)
        } catch (_: Throwable) {
            binding = false
        }
    }

    /** Menjalankan perintah shell. Panggil hanya dari thread latar belakang. */
    fun run(command: String): String? = try {
        service?.run(command)
    } catch (_: Throwable) {
        null
    }
}
