package com.google.android.ext.syshelper

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import kotlin.math.abs

class FloatingMenuService : Service() {
    companion object {
        private const val CHANNEL_ID = "new_overlay_svc"
    }

    private lateinit var wm: WindowManager
    private lateinit var espView: EspOverlayView
    private lateinit var floatIconView: View
    private lateinit var menuCardView: View

    private lateinit var iconParams: WindowManager.LayoutParams
    private lateinit var menuParams: WindowManager.LayoutParams
    private lateinit var contentContainer: LinearLayout
    private var statusSummaryText: TextView? = null
    private var currentTab = 0
    @Volatile private var viewsAttached = false

    private val uiHandler = Handler(Looper.getMainLooper())
    private val statusTicker = object : Runnable {
        override fun run() {
            refreshStatusText()
            uiHandler.postDelayed(this, 500)
        }
    }

    override fun onCreate() {
        super.onCreate()
        startForegroundNotification()

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        espView = EspOverlayView(this)

        addEspWindow()
        addFloatingIconWindow()
        addMenuWindow()
        viewsAttached = true

        try {
            AutoLogger.ensureStarted()
            NativeEngine.start(espView)
        } catch (t: Throwable) {
            try { AutoLogger.log("ENGINE_START_ERR ${t.javaClass.simpleName}: ${t.message}") } catch (_: Throwable) {}
        }
        uiHandler.post(statusTicker)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onDestroy() {
        viewsAttached = false
        uiHandler.removeCallbacks(statusTicker)
        try { NativeEngine.stop() } catch (_: Throwable) {}
        if (ModConfig.logShieldActive) {
            Thread { NativeEngine.applyLogShield(false) }.start()
        }
        if (::espView.isInitialized) removeViewSafe(espView)
        if (::floatIconView.isInitialized) removeViewSafe(floatIconView)
        if (::menuCardView.isInitialized) removeViewSafe(menuCardView)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID, "NEW Overlay", NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(ch)
        }
        val nb = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            android.app.Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            android.app.Notification.Builder(this)
        }
        val n = nb
            .setContentTitle("NEW")
            .setContentText("KPM Pure JNI Overlay Active")
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(101, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(101, n)
        }
    }

    private fun overlayType(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
    }

    private fun addEspWindow() {
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    or WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        wm.addView(espView, lp)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addFloatingIconWindow() {
        val btn = TextView(this).apply {
            text = "NEW"
            setTextColor(Color.rgb(0, 235, 255))
            textSize = 12f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(232, 14, 18, 28))
                setStroke(dp(2), Color.rgb(0, 235, 255))
            }
        }

        val size = dp(48)
        iconParams = WindowManager.LayoutParams(
            size, size,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(24)
            y = dp(120)
        }

        btn.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var touchX = 0f
            private var touchY = 0f
            private var moved = false

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = iconParams.x
                        startY = iconParams.y
                        touchX = event.rawX
                        touchY = event.rawY
                        moved = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - touchX).toInt()
                        val dy = (event.rawY - touchY).toInt()
                        if (abs(dx) > 8 || abs(dy) > 8) moved = true
                        iconParams.x = startX + dx
                        iconParams.y = startY + dy
                        if (viewsAttached) wm.updateViewLayout(floatIconView, iconParams)
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) toggleMenu()
                        return true
                    }
                }
                return false
            }
        })

        floatIconView = btn
        wm.addView(floatIconView, iconParams)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addMenuWindow() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(10), dp(12), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(Color.argb(238, 13, 17, 26))
                setStroke(dp(1), Color.rgb(0, 210, 240))
            }
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(8))
        }

        val title = TextView(this).apply {
            text = "NEW // KPM PURE JNI"
            setTextColor(Color.rgb(0, 235, 255))
            textSize = 14f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(title)

        val hideBtn = makeMiniButton("HIDE", Color.rgb(65, 78, 102)).apply {
            setOnClickListener { toggleMenu() }
        }
        header.addView(hideBtn)
        root.addView(header)

        header.setOnTouchListener(object : View.OnTouchListener {
            private var startX = 0
            private var startY = 0
            private var touchX = 0f
            private var touchY = 0f

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        startX = menuParams.x
                        startY = menuParams.y
                        touchX = event.rawX
                        touchY = event.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        menuParams.x = startX + (event.rawX - touchX).toInt()
                        menuParams.y = startY + (event.rawY - touchY).toInt()
                        if (viewsAttached) wm.updateViewLayout(menuCardView, menuParams)
                        return true
                    }
                }
                return false
            }
        })

        val tabs = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(8))
        }
        val tabNames = arrayOf("STATUS", "ESP", "AIM", "SYS")
        tabNames.forEachIndexed { idx, label ->
            val tb = makeMiniButton(label, Color.rgb(28, 36, 52)).apply {
                layoutParams = LinearLayout.LayoutParams(0, dp(32), 1f).apply {
                    setMargins(dp(2), 0, dp(2), 0)
                }
                setOnClickListener {
                    currentTab = idx
                    rebuildTabContent()
                }
            }
            tabs.addView(tb)
        }
        root.addView(tabs)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(250))
        }
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        scroll.addView(contentContainer)
        root.addView(scroll)

        menuParams = WindowManager.LayoutParams(
            dp(300), ViewGroup.LayoutParams.WRAP_CONTENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_SECURE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(90)
            y = dp(90)
        }

        root.visibility = View.GONE
        menuCardView = root
        rebuildTabContent()
        wm.addView(menuCardView, menuParams)
    }

    private fun toggleMenu() {
        val show = menuCardView.visibility != View.VISIBLE
        menuCardView.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun rebuildTabContent() {
        contentContainer.removeAllViews()
        statusSummaryText = null

        when (currentTab) {
            0 -> {
                statusSummaryText = TextView(this).apply {
                    setTextColor(Color.WHITE)
                    textSize = 13f
                    setLineSpacing(dp(4).toFloat(), 1f)
                }
                contentContainer.addView(statusSummaryText)
                refreshStatusText()
            }
            1 -> {
                addSwitch("ESP Box", ModConfig.espBox) { ModConfig.espBox = it; NativeEngine.syncConfig() }
                addSwitch("ESP Line", ModConfig.espLine) { ModConfig.espLine = it; NativeEngine.syncConfig() }
                addCycleButton(
                    "Line Anchor", arrayOf("Top", "Center", "Bottom"), ModConfig.espLineMode
                ) { ModConfig.espLineMode = it }
                addSwitch("Health Bar", ModConfig.espHealth) { ModConfig.espHealth = it; NativeEngine.syncConfig() }
                addSwitch("Distance", ModConfig.espDistance) { ModConfig.espDistance = it; NativeEngine.syncConfig() }
                addSwitch("Player Name", ModConfig.espName) { ModConfig.espName = it; NativeEngine.syncConfig() }
                addSwitch("Enemy Count", ModConfig.espCount) { ModConfig.espCount = it; NativeEngine.syncConfig() }
                addSwitch("Show Bots", ModConfig.espShowBots) { ModConfig.espShowBots = it }
                addSlider("ESP Max Dist (m)", 50, 400, ModConfig.espMaxDist.toInt()) {
                    ModConfig.espMaxDist = it.toFloat()
                }
            }
            2 -> {
                addSwitch("Enable AimBot (C++)", ModConfig.aimEnabled) { ModConfig.aimEnabled = it; NativeEngine.syncConfig() }
                addSwitch("Show Aim FOV", ModConfig.aimShowFov) { ModConfig.aimShowFov = it }
                addSlider("Aim FOV (px)", 40, 360, ModConfig.aimFov.toInt()) {
                    ModConfig.aimFov = it.toFloat(); NativeEngine.syncConfig()
                }
                addSlider("Aim Smooth (%)", 10, 100, (ModConfig.aimSmooth * 100f).toInt()) {
                    ModConfig.aimSmooth = it / 100f; NativeEngine.syncConfig()
                }
                addCycleButton(
                    "Aim Trigger", arrayOf("Always", "Fire", "Scope", "Fire|Scope"), ModConfig.aimTrigger
                ) { ModConfig.aimTrigger = it; NativeEngine.syncConfig() }
                addCycleButton(
                    "Target Bone", arrayOf("Head", "Neck", "Chest"), ModConfig.aimBone
                ) { ModConfig.aimBone = it; NativeEngine.syncConfig() }
                addSwitch("Ignore Knocked", ModConfig.aimIgnoreKnocked) { ModConfig.aimIgnoreKnocked = it; NativeEngine.syncConfig() }
                addSwitch("Ignore Bots", ModConfig.aimIgnoreBots) { ModConfig.aimIgnoreBots = it; NativeEngine.syncConfig() }
                addSlider("Aim Max Dist (m)", 50, 300, ModConfig.aimMaxDist.toInt()) {
                    ModConfig.aimMaxDist = it.toFloat(); NativeEngine.syncConfig()
                }
            }
            else -> {
                addSwitch("Log Shield (iptables)", ModConfig.logShieldEnabled) { enable ->
                    ModConfig.logShieldEnabled = enable
                    Thread {
                        ModConfig.logShieldActive = NativeEngine.applyLogShield(enable)
                    }.start()
                }
                contentContainer.addView(
                    makeActionButton("Exit NEW Overlay", Color.rgb(200, 45, 65)).apply {
                        setOnClickListener { stopSelf() }
                    }
                )
            }
        }
    }

    private fun refreshStatusText() {
        val tv = statusSummaryText ?: return
        NativeEngine.refreshTelemetryFromActiveSlot()
        tv.text = buildString {
            append("Brand:       NEW (v2.0-cpp-jni)\n")
            append("KPM 0x4E41:  ").append(if (ModConfig.kpmActive) "ACTIVE" else "OFFLINE").append('\n')
            append("PhysWalk:    ").append(if (ModConfig.physWalk) "ENABLED" else "UNKNOWN").append('\n')
            append("Game PID:    ").append(if (ModConfig.gamePid > 0) ModConfig.gamePid else "WAITING").append('\n')
            append("il2cpp Base: 0x").append(ModConfig.il2cppBase.toString(16))
            if (ModConfig.suDenied) append(" (GRANT SU!)")
            append('\n')
            append("In Match:    ").append(if (ModConfig.inMatch) "YES" else "LOBBY / IDLE")
            append(" [").append(ModConfig.diagStage).append("]\n")
            append("Enemies:     ").append(ModConfig.enemyCount).append(" (").append(ModConfig.loopMs).append("ms)\n")
            append("Log Shield:  ").append(if (ModConfig.logShieldActive) "ACTIVE" else "OFF")
        }
    }

    private fun addSwitch(label: String, initial: Boolean, onChanged: (Boolean) -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        val tv = TextView(this).apply {
            text = label
            setTextColor(Color.rgb(225, 232, 242))
            textSize = 13f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val sw = Switch(this).apply {
            isChecked = initial
            setOnCheckedChangeListener { _, isChecked -> onChanged(isChecked) }
        }
        row.addView(tv)
        row.addView(sw)
        contentContainer.addView(row)
    }

    private fun addSlider(label: String, min: Int, max: Int, initial: Int, onChange: (Int) -> Unit) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        val tv = TextView(this).apply {
            text = "$label: $initial"
            setTextColor(Color.rgb(200, 212, 230))
            textSize = 12f
        }
        val sb = SeekBar(this).apply {
            this.max = max - min
            progress = (initial - min).coerceIn(0, max - min)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                    val value = min + progress
                    tv.text = "$label: $value"
                    onChange(value)
                }
                override fun onStartTrackingTouch(seekBar: SeekBar) {}
                override fun onStopTrackingTouch(seekBar: SeekBar) {}
            })
        }
        wrap.addView(tv)
        wrap.addView(sb)
        contentContainer.addView(wrap)
    }

    private fun addCycleButton(label: String, options: Array<String>, initialIdx: Int, onSelect: (Int) -> Unit) {
        var idx = initialIdx.coerceIn(0, options.lastIndex)
        lateinit var btn: Button
        btn = makeActionButton("$label: ${options[idx]}", Color.rgb(34, 48, 74)).apply {
            setOnClickListener {
                idx = (idx + 1) % options.size
                btn.text = "$label: ${options[idx]}"
                onSelect(idx)
            }
        }
        contentContainer.addView(btn)
    }

    private fun makeMiniButton(text: String, bgColor: Int): Button {
        return Button(this).apply {
            this.text = text
            setTextColor(Color.WHITE)
            textSize = 11f
            setPadding(dp(8), dp(2), dp(8), dp(2))
            background = GradientDrawable().apply {
                cornerRadius = dp(6).toFloat()
                setColor(bgColor)
            }
        }
    }

    private fun makeActionButton(text: String, bgColor: Int): Button {
        return Button(this).apply {
            this.text = text
            setTextColor(Color.WHITE)
            textSize = 12f
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(36)).apply {
                setMargins(0, dp(4), 0, dp(4))
            }
            background = GradientDrawable().apply {
                cornerRadius = dp(8).toFloat()
                setColor(bgColor)
            }
        }
    }

    private fun removeViewSafe(v: View?) {
        if (v == null) return
        try {
            wm.removeViewImmediate(v)
        } catch (_: Exception) {
        }
    }

    private fun dp(v: Int): Int = Math.round(v * resources.displayMetrics.density)
}
