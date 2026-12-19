package com.novagame.ai.tools

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * Layanan aksesibilitas minimal. Satu-satunya fungsinya: menjalankan aksi sistem
 * "Tangkapan Layar" saat pengguna menekan tombol Screenshot. Tidak membaca isi layar.
 */
class NovaAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: NovaAccessibilityService? = null
            private set

        fun isEnabled(): Boolean = instance != null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Sengaja kosong: NOVA tidak memproses event layar.
    }

    override fun onInterrupt() {
        // Tidak ada yang perlu dihentikan.
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }

    /** @return true jika sistem menerima permintaan tangkapan layar. */
    fun takeScreenshot(): Boolean = performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
}
