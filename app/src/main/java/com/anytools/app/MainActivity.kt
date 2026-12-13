package com.anytools.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.*

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("record", MODE_PRIVATE) }
    private lateinit var root: LinearLayout
    private lateinit var mic: Switch

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val p = (20 * resources.displayMetrics.density).toInt()
            setPadding(p, p, p, p)
        }
        label("Screen Recorder", 22f)
        choice("Resolution", "res", listOf("720p" to 720, "1080p" to 1080, "Native" to 0), 720)
        choice("Frame rate", "fps", listOf("30 fps" to 30, "60 fps" to 60), 30)
        choice("Video quality", "mbps", listOf("4 Mbps" to 4, "8 Mbps" to 8, "16 Mbps" to 16), 8)
        choice("Countdown", "delay", listOf("Off" to 0, "3 s" to 3, "10 s" to 10), 3)
        mic = Switch(this).apply {
            text = "Record microphone"
            isChecked = prefs.getBoolean("mic", false)
            setOnCheckedChangeListener { _, on -> prefs.edit().putBoolean("mic", on).apply() }
        }
        root.addView(mic)
        button("Start recording") { start() }
        button("Stop recording") {
            if (RecordService.running)
                startService(Intent(this, RecordService::class.java).setAction(RecordService.STOP))
        }
        label("Videos are saved to Movies/AnyTools", 14f)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun label(t: String, size: Float) =
        root.addView(TextView(this).apply { text = t; textSize = size; setPadding(0, 24, 0, 8) })

    private fun button(t: String, run: () -> Unit) =
        root.addView(Button(this).apply { text = t; setOnClickListener { run() } })

    private fun choice(title: String, key: String, items: List<Pair<String, Int>>, def: Int) {
        label(title, 16f)
        val group = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val saved = prefs.getInt(key, def)
        items.forEach { (name, value) ->
            val r = RadioButton(this).apply { text = name; id = android.view.View.generateViewId() }
            group.addView(r)
            if (value == saved) group.check(r.id)
            r.setOnClickListener { prefs.edit().putInt(key, value).apply() }
        }
        root.addView(group)
    }

    private fun start() {
        if (RecordService.running) return
        val need = mutableListOf<String>()
        if (mic.isChecked) need += Manifest.permission.RECORD_AUDIO
        if (Build.VERSION.SDK_INT >= 33) need += Manifest.permission.POST_NOTIFICATIONS
        val missing = need.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1) else askCapture()
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        if (mic.isChecked && checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "Allow the microphone or turn it off", Toast.LENGTH_LONG).show()
        } else askCapture()
    }

    private fun askCapture() {
        val m = getSystemService(MediaProjectionManager::class.java)
        startActivityForResult(m.createScreenCaptureIntent(), 2)
    }

    override fun onActivityResult(req: Int, result: Int, data: Intent?) {
        if (req != 2 || result != RESULT_OK || data == null) return
        startForegroundService(Intent(this, RecordService::class.java)
            .putExtra("code", result).putExtra("data", data))
        moveTaskToBack(true)
    }
}
