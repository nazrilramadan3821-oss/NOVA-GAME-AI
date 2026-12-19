package com.novagame.ai.access

import android.content.Context
import com.novagame.ai.shizuku.ShizukuBridge
import com.novagame.ai.shizuku.ShizukuState

/**
 * Memandu pengguna mengaktifkan izin DUMP tanpa perintah manual.
 * Android tidak membolehkan aplikasi memberi izin ini ke dirinya sendiri; harus ada pihak berhak
 * (Shizuku/ADB) yang menjalankan `pm grant` sekali. Setelah diberikan, izin DUMP tetap ada
 * walau Shizuku dihentikan atau HP dihidupkan ulang.
 */
object DumpActivator {

    enum class Step {
        /** Izin DUMP sudah aktif. */
        DONE,
        INSTALL_SHIZUKU,
        START_SHIZUKU,
        GRANT_SHIZUKU,

        /** Shizuku terpasang dan sudah diberi izin, tapi layanannya masih menyambung. */
        WAIT,

        /** Shizuku siap: tinggal menjalankan `pm grant`. */
        READY_TO_GRANT
    }

    /** Langkah berikutnya yang harus dilakukan pengguna; murni, mudah diuji. */
    fun nextStep(dumpGranted: Boolean, shizuku: ShizukuState): Step = when {
        dumpGranted -> Step.DONE
        else -> when (shizuku) {
            ShizukuState.NOT_INSTALLED -> Step.INSTALL_SHIZUKU
            ShizukuState.NOT_RUNNING -> Step.START_SHIZUKU
            ShizukuState.NO_PERMISSION -> Step.GRANT_SHIZUKU
            ShizukuState.CONNECTING -> Step.WAIT
            ShizukuState.READY -> Step.READY_TO_GRANT
        }
    }

    fun grantCommand(packageName: String) = "pm grant $packageName ${DumpAccess.PERMISSION}"

    /**
     * Menjalankan `pm grant` lewat Shizuku. Panggil dari thread latar belakang.
     * @return keluaran perintah (kosong jika berhasil); cek hasil akhirnya dengan [DumpAccess.isGranted].
     */
    fun grantViaShizuku(context: Context): String {
        if (!ShizukuBridge.isReady()) return "Shizuku belum siap"
        return ShizukuBridge.run(grantCommand(context.packageName))?.trim().orEmpty()
    }
}
