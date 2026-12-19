package com.novagame.ai.record

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.widget.Toast
import com.novagame.ai.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Merekam layar (tanpa audio) memakai MediaProjection setelah persetujuan pengguna.
 * Hasil disimpan ke Movies/NOVA lewat MediaStore (tanpa izin penyimpanan tambahan).
 */
class RecordService : Service() {

    companion object {
        const val ACTION_START = "com.novagame.ai.record.START"
        const val ACTION_STOP = "com.novagame.ai.record.STOP"
        const val EXTRA_CODE = "code"
        const val EXTRA_DATA = "data"
        private const val CHANNEL_ID = "nova_record"
        private const val NOTIF_ID = 1002

        @Volatile
        var isRecording: Boolean = false
            private set
    }

    private var projection: MediaProjection? = null
    private var recorder: MediaRecorder? = null
    private var display: VirtualDisplay? = null
    private var descriptor: ParcelFileDescriptor? = null
    private var outputUri: Uri? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                finishRecording(showToast = true)
                stopSelf()
            }
            ACTION_START -> {
                // Android 14: layanan foreground bertipe mediaProjection harus aktif
                // sebelum getMediaProjection().
                startAsForeground()
                val source: Intent = intent ?: return START_NOT_STICKY
                @Suppress("DEPRECATION")
                val data: Intent? = if (Build.VERSION.SDK_INT >= 33) {
                    source.getParcelableExtra(EXTRA_DATA, Intent::class.java)
                } else {
                    source.getParcelableExtra(EXTRA_DATA)
                }
                val code = source.getIntExtra(EXTRA_CODE, 0)
                if (data == null || isRecording) {
                    stopSelf()
                } else {
                    try {
                        beginRecording(code, data)
                    } catch (e: Exception) {
                        Toast.makeText(this, "Gagal merekam: ${e.message}", Toast.LENGTH_LONG).show()
                        finishRecording(showToast = false)
                        stopSelf()
                    }
                }
            }
            else -> stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startAsForeground() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Rekam layar NOVA", NotificationManager.IMPORTANCE_LOW)
        )
        val stopIntent = PendingIntent.getService(
            this, 1,
            Intent(this, RecordService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(this, R.drawable.ic_stat_nova), "Stop rekam", stopIntent
        ).build()
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_nova)
            .setContentTitle("NOVA sedang merekam layar")
            .setContentText("Ketuk Stop rekam untuk menyimpan video.")
            .addAction(stopAction)
            .setOngoing(true)
            .build()
        startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
    }

    private fun beginRecording(resultCode: Int, data: Intent) {
        val manager = getSystemService(MediaProjectionManager::class.java)
        val proj = manager.getMediaProjection(resultCode, data)
        projection = proj
        // Android 14 mewajibkan callback terdaftar sebelum membuat VirtualDisplay.
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                mainHandler.post {
                    finishRecording(showToast = true)
                    stopSelf()
                }
            }
        }, mainHandler)

        val metrics = resources.displayMetrics
        val width = metrics.widthPixels and 1.inv()
        val height = metrics.heightPixels and 1.inv()

        val name = "NOVA_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/NOVA")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("tidak bisa membuat file video")
        outputUri = uri
        val pfd = contentResolver.openFileDescriptor(uri, "w")
            ?: throw IllegalStateException("tidak bisa membuka file video")
        descriptor = pfd

        val rec = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
        recorder = rec
        rec.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        rec.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        rec.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        rec.setVideoSize(width, height)
        rec.setVideoFrameRate(30)
        rec.setVideoEncodingBitRate(6_000_000)
        rec.setOutputFile(pfd.fileDescriptor)
        rec.prepare()

        display = proj.createVirtualDisplay(
            "nova-record", width, height, metrics.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            rec.surface, null, null
        )
        rec.start()
        isRecording = true
        Toast.makeText(this, "Merekam layar…", Toast.LENGTH_SHORT).show()
    }

    private fun finishRecording(showToast: Boolean) {
        val wasRecording = isRecording
        isRecording = false

        var saved = false
        try {
            recorder?.stop()
            saved = wasRecording
        } catch (_: RuntimeException) {
            // rekaman terlalu singkat / tidak valid
        }
        try { recorder?.release() } catch (_: Exception) {}
        recorder = null
        try { display?.release() } catch (_: Exception) {}
        display = null
        val proj = projection
        projection = null
        try { proj?.stop() } catch (_: Exception) {}
        try { descriptor?.close() } catch (_: Exception) {}
        descriptor = null

        val uri = outputUri
        outputUri = null
        if (uri != null) {
            try {
                if (saved) {
                    val done = ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }
                    contentResolver.update(uri, done, null, null)
                } else {
                    contentResolver.delete(uri, null, null)
                }
            } catch (_: Exception) {
                // file sudah tidak ada
            }
        }
        if (showToast && wasRecording) {
            Toast.makeText(
                this,
                if (saved) "Video disimpan di Movies/NOVA" else "Rekaman terlalu singkat, tidak disimpan",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    override fun onDestroy() {
        finishRecording(showToast = false)
        mainHandler.removeCallbacksAndMessages(null)
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
