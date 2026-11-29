package com.google.android.ext.syshelper

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var statusView: TextView
    private val handler = Handler(Looper.getMainLooper())
    private val ticker = object : Runnable {
        override fun run() {
            refreshStatus()
            handler.postDelayed(this, 600)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusView = findViewById(R.id.statusView)
        findViewById<Button>(R.id.btnStartOverlay).setOnClickListener { startOverlay() }
        findViewById<Button>(R.id.btnStopOverlay).setOnClickListener {
            stopService(Intent(this, FloatingMenuService::class.java))
            Toast.makeText(this, getString(R.string.toast_overlay_stopped), Toast.LENGTH_SHORT).show()
        }

        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        if (ModConfig.streamerMode) {
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
        handler.post(ticker)
    }

    override fun onPause() {
        handler.removeCallbacks(ticker)
        super.onPause()
    }

    private fun startOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
            Toast.makeText(this, getString(R.string.toast_grant_overlay), Toast.LENGTH_LONG).show()
            return
        }

        Thread {
            try {
                Runtime.getRuntime().exec(arrayOf("su", "-c", "id")).waitFor()
            } catch (_: Exception) {
            }
        }.start()

        val svc = Intent(this, FloatingMenuService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(svc)
        } else {
            startService(svc)
        }
        Toast.makeText(this, getString(R.string.toast_overlay_started), Toast.LENGTH_SHORT).show()
    }

    private fun refreshStatus() {
        val kpmBits = try {
            NativeEngine.nativeTestKpm()
        } catch (_: Throwable) {
            0
        }
        val kpmOk = (kpmBits and 1) != 0
        val physOk = (kpmBits and 2) != 0

        statusView.text = buildString {
            append("Overlay Perm: ").append(
                if (Settings.canDrawOverlays(this@MainActivity)) getString(R.string.status_granted)
                else getString(R.string.status_required)
            ).append('\n')
            append("Engine:       ").append(
                if (kpmOk) getString(R.string.status_active_jni)
                else getString(R.string.status_offline)
            ).append('\n')
            append("Protection:   ").append(
                if (physOk) getString(R.string.status_enabled)
                else getString(R.string.status_unknown)
            ).append('\n')
            append("Game PID:     ").append(
                if (ModConfig.gamePid > 0) ModConfig.gamePid else getString(R.string.status_idle)
            ).append('\n')
            append("In Match:     ").append(
                if (ModConfig.inMatch) getString(R.string.status_yes) else getString(R.string.status_no)
            )
        }
    }
}
