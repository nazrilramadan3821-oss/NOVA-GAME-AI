package com.novagame.ai.record

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Toast

/**
 * Activity transparan yang meminta persetujuan MediaProjection (dialog sistem Android),
 * lalu menyerahkan hasilnya ke [RecordService]. Persetujuan diminta setiap sesi rekam.
 */
class RecordPermissionActivity : Activity() {

    private companion object {
        const val REQUEST_CAPTURE = 4001
    }

    @Suppress("DEPRECATION")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val manager = getSystemService(MediaProjectionManager::class.java)
        try {
            startActivityForResult(manager.createScreenCaptureIntent(), REQUEST_CAPTURE)
        } catch (e: Exception) {
            Toast.makeText(this, "Rekam layar tidak tersedia: ${e.message}", Toast.LENGTH_LONG).show()
            finish()
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQUEST_CAPTURE) {
            if (resultCode == RESULT_OK && data != null) {
                val start = Intent(this, RecordService::class.java)
                    .setAction(RecordService.ACTION_START)
                    .putExtra(RecordService.EXTRA_CODE, resultCode)
                    .putExtra(RecordService.EXTRA_DATA, data)
                startForegroundService(start)
            } else {
                Toast.makeText(this, "Rekam layar dibatalkan", Toast.LENGTH_SHORT).show()
            }
        }
        finish()
    }
}
