package com.wildware.overlay

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val d = resources.displayMetrics.density
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#0A0A0A"))
            setPadding((24 * d).toInt(), 0, (24 * d).toInt(), 0)
        }
        status = TextView(this).apply { setTextColor(Color.WHITE); textSize = 16f; gravity = Gravity.CENTER }
        val start = Button(this).apply { text = "Запустить оверлей"; setOnClickListener { startOverlay() } }
        val stop = Button(this).apply { text = "Остановить"; setOnClickListener { stopService(Intent(this@MainActivity, OverlayService::class.java)) } }
        col.addView(status); col.addView(start); col.addView(stop)
        setContentView(col)

        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        // Root: выдаём разрешение «поверх других окон» без похода в настройки
        thread {
            try {
                Runtime.getRuntime().exec(arrayOf("su", "-c", "appops set $packageName SYSTEM_ALERT_WINDOW allow")).waitFor()
            } catch (e: Exception) { }
            runOnUiThread { refresh() }
        }
    }

    override fun onResume() { super.onResume(); refresh() }

    private fun refresh() {
        status.text = if (Settings.canDrawOverlays(this)) "Разрешение есть ✓" else "Нет разрешения «поверх других окон»"
    }

    private fun startOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        startForegroundService(Intent(this, OverlayService::class.java))
        moveTaskToBack(true)
    }
}
