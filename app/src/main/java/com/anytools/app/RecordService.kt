package com.anytools.app

import android.app.*
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.MediaRecorder
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.util.DisplayMetrics
import android.view.Display
import android.widget.Toast

class RecordService : Service() {
    companion object {
        const val STOP = "stop"
        var running = false
    }

    private val handler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var display: VirtualDisplay? = null
    private var recorder: MediaRecorder? = null
    private var uri: Uri? = null
    private var file: ParcelFileDescriptor? = null
    private var started = false

    override fun onBind(i: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, id: Int): Int {
        if (intent == null || intent.action == STOP) { stopSelf(); return START_NOT_STICKY }
        val prefs = getSharedPreferences("record", MODE_PRIVATE)
        val mic = prefs.getBoolean("mic", false)
        running = true
        var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
        if (mic && Build.VERSION.SDK_INT >= 30) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        startForeground(1, notification(), type)
        val code = intent.getIntExtra("code", 0)
        @Suppress("DEPRECATION")
        val data = intent.getParcelableExtra<Intent>("data")!!
        projection = getSystemService(MediaProjectionManager::class.java).getMediaProjection(code, data)
        projection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() { stopSelf() }
        }, handler)
        val delay = prefs.getInt("delay", 3)
        if (delay > 0) toast("Recording in $delay s")
        handler.postDelayed({
            try { record(mic) } catch (e: Exception) {
                toast("Could not record. Try a lower setting.")
                stopSelf()
            }
        }, delay * 1000L)
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun record(mic: Boolean) {
        val prefs = getSharedPreferences("record", MODE_PRIVATE)
        val m = DisplayMetrics()
        getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).getRealMetrics(m)
        val target = prefs.getInt("res", 720)
        val short = minOf(m.widthPixels, m.heightPixels)
        val scale = if (target == 0 || target >= short) 1f else target.toFloat() / short
        val w = (m.widthPixels * scale).toInt() / 16 * 16
        val h = (m.heightPixels * scale).toInt() / 16 * 16

        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "AnyTools_${System.currentTimeMillis()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/AnyTools")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        file = contentResolver.openFileDescriptor(uri!!, "w")

        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(this) else MediaRecorder()
        recorder = r
        if (mic) r.setAudioSource(MediaRecorder.AudioSource.MIC)
        r.setVideoSource(MediaRecorder.VideoSource.SURFACE)
        r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
        r.setVideoEncoder(MediaRecorder.VideoEncoder.H264)
        if (mic) {
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioSamplingRate(44100)
            r.setAudioEncodingBitRate(128000)
        }
        r.setVideoSize(w, h)
        r.setVideoFrameRate(prefs.getInt("fps", 30))
        r.setVideoEncodingBitRate(prefs.getInt("mbps", 8) * 1_000_000)
        r.setOutputFile(file!!.fileDescriptor)
        r.prepare()
        display = projection!!.createVirtualDisplay("AnyTools", w, h, m.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, r.surface, null, null)
        r.start()
        started = true
    }

    private fun notification(): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("rec", "Recording", NotificationManager.IMPORTANCE_LOW))
        val stop = PendingIntent.getService(this, 0,
            Intent(this, RecordService::class.java).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "rec")
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("AnyTools screen recorder")
            .setContentText("Tap to stop")
            .setContentIntent(stop)
            .setOngoing(true)
            .build()
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        var saved = started
        if (started) try { recorder?.stop() } catch (e: Exception) { saved = false }
        recorder?.release()
        display?.release()
        projection?.stop()
        file?.close()
        uri?.let {
            if (saved) {
                contentResolver.update(it, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
                toast("Saved to Movies/AnyTools")
            } else contentResolver.delete(it, null, null)
        }
        running = false
        super.onDestroy()
    }
}
