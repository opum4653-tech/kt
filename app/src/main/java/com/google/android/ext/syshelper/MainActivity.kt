package com.google.android.ext.syshelper

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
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

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.rgb(11, 15, 23))
            setPadding(dp(24), dp(48), dp(24), dp(24))
        }

        root.addView(TextView(this).apply {
            text = "NEW"
            setTextColor(Color.rgb(0, 235, 255))
            textSize = 28f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        })

        root.addView(TextView(this).apply {
            text = "Kotlin WindowManager Overlay + Pure JNI KPM"
            setTextColor(Color.rgb(155, 170, 195))
            textSize = 13f
            setPadding(0, dp(4), 0, dp(24))
        })

        statusView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 14f
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setLineSpacing(dp(4).toFloat(), 1f)
            background = GradientDrawable().apply {
                cornerRadius = dp(12).toFloat()
                setColor(Color.rgb(18, 24, 36))
                setStroke(dp(1), Color.rgb(40, 56, 82))
            }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(0, 0, 0, dp(20))
            }
        }
        root.addView(statusView)

        root.addView(makeButton("START NEW OVERLAY", Color.rgb(0, 175, 215)) {
            startOverlay()
        })
        root.addView(makeButton("STOP OVERLAY", Color.rgb(185, 45, 65)) {
            stopService(Intent(this, FloatingMenuService::class.java))
            Toast.makeText(this, "Overlay stopped", Toast.LENGTH_SHORT).show()
        })

        setContentView(root)
        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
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
            Toast.makeText(this, "Grant overlay permission first", Toast.LENGTH_LONG).show()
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
        Toast.makeText(this, "NEW overlay started", Toast.LENGTH_SHORT).show()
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
            append("Overlay Perm: ").append(if (Settings.canDrawOverlays(this@MainActivity)) "GRANTED" else "REQUIRED").append('\n')
            append("KPM 0x4E41:   ").append(if (kpmOk) "ACTIVE (Direct JNI)" else "OFFLINE").append('\n')
            append("PhysWalk:     ").append(if (physOk) "ENABLED" else "UNKNOWN").append('\n')
            append("Game PID:     ").append(if (ModConfig.gamePid > 0) ModConfig.gamePid else "IDLE").append('\n')
            append("In Match:     ").append(if (ModConfig.inMatch) "YES" else "NO")
        }
    }

    private fun makeButton(text: String, bgColor: Int, onClick: () -> Unit): Button {
        return Button(this).apply {
            this.text = text
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(48)
            ).apply {
                setMargins(0, 0, 0, dp(12))
            }
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(bgColor)
            }
            setOnClickListener { onClick() }
        }
    }

    private fun dp(v: Int): Int = Math.round(v * resources.displayMetrics.density)
}
