package com.google.android.ext.syshelper

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import kotlin.math.abs

class FloatingMenuService : Service() {
    companion object {
        private const val CHANNEL_ID = "new_overlay_svc"
    }

    private var colorActiveAccent = 0
    private var colorInactiveText = 0

    private lateinit var wm: WindowManager
    private lateinit var espView: EspOverlayView
    private lateinit var floatIconView: View
    private lateinit var menuCardView: View

    private lateinit var espParams: WindowManager.LayoutParams
    private lateinit var iconParams: WindowManager.LayoutParams
    private lateinit var menuParams: WindowManager.LayoutParams

    private var statusSummaryText: TextView? = null
    private var headerTitleView: TextView? = null
    private var headerAnimator: ValueAnimator? = null

    private lateinit var tabViews: Array<LinearLayout>
    private lateinit var tabIcons: Array<ImageView>
    private lateinit var tabLabels: Array<TextView>
    private lateinit var panelViews: Array<LinearLayout>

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

        colorActiveAccent = getColor(R.color.accent_orange)
        colorInactiveText = getColor(R.color.text_muted)

        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        espView = EspOverlayView(this)

        val themedCtx = ContextThemeWrapper(this, android.R.style.Theme_DeviceDefault_NoActionBar)
        val inflater = LayoutInflater.from(themedCtx)

        addEspWindow()
        addFloatingIconWindow(inflater)
        addMenuWindow(inflater)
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
        headerAnimator?.cancel()
        headerAnimator = null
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
                CHANNEL_ID, getString(R.string.notif_channel_name), NotificationManager.IMPORTANCE_LOW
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
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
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

    private fun secureFlag(): Int =
        if (ModConfig.streamerMode) WindowManager.LayoutParams.FLAG_SECURE else 0

    private fun addEspWindow() {
        espParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                    or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                    or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                    or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                    or secureFlag(),
            PixelFormat.TRANSLUCENT
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            espParams.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        wm.addView(espView, espParams)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addFloatingIconWindow(inflater: LayoutInflater) {
        val btn = inflater.inflate(R.layout.overlay_float_icon, null)
        val size = dp(48)
        iconParams = WindowManager.LayoutParams(
            size, size,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or secureFlag(),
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
    private fun addMenuWindow(inflater: LayoutInflater) {
        val root = inflater.inflate(R.layout.overlay_menu, null)

        val header = root.findViewById<View>(R.id.menuHeader)
        val closeBtn = root.findViewById<ImageButton>(R.id.btnCloseMenu)
        headerTitleView = root.findViewById(R.id.tvHeaderTitle)
        statusSummaryText = root.findViewById(R.id.tvStatusSummary)

        closeBtn.setOnClickListener { toggleMenu() }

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

        tabViews = arrayOf(
            root.findViewById(R.id.tabStatus),
            root.findViewById(R.id.tabEsp),
            root.findViewById(R.id.tabAim),
            root.findViewById(R.id.tabSys)
        )
        tabIcons = arrayOf(
            root.findViewById(R.id.iconTabStatus),
            root.findViewById(R.id.iconTabEsp),
            root.findViewById(R.id.iconTabAim),
            root.findViewById(R.id.iconTabSys)
        )
        tabLabels = arrayOf(
            root.findViewById(R.id.labelTabStatus),
            root.findViewById(R.id.labelTabEsp),
            root.findViewById(R.id.labelTabAim),
            root.findViewById(R.id.labelTabSys)
        )
        panelViews = arrayOf(
            root.findViewById(R.id.panelStatus),
            root.findViewById(R.id.panelEsp),
            root.findViewById(R.id.panelAim),
            root.findViewById(R.id.panelSys)
        )

        tabViews.forEachIndexed { idx, tab ->
            tab.setOnClickListener { selectTab(idx) }
        }

        bindControls(root)
        selectTab(0)
        setupHeaderReflexAnimation()

        val maxW = (resources.displayMetrics.widthPixels - dp(24)).coerceAtLeast(dp(260))
        val menuW = minOf(dp(330), maxW)
        menuParams = WindowManager.LayoutParams(
            menuW, dp(248),
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or secureFlag(),
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(12)
            y = dp(72)
        }

        root.visibility = View.GONE
        menuCardView = root
        wm.addView(menuCardView, menuParams)
    }

    private fun setupHeaderReflexAnimation() {
        val tv = headerTitleView ?: return
        val colors = intArrayOf(
            getColor(R.color.accent_purple_deep),
            getColor(R.color.accent_purple_light),
            getColor(R.color.accent_orange_light),
            getColor(R.color.accent_purple_light),
            getColor(R.color.accent_purple_deep)
        )
        val positions = floatArrayOf(0f, 0.28f, 0.50f, 0.72f, 1f)
        val shader = LinearGradient(0f, 0f, 220f, 36f, colors, positions, Shader.TileMode.MIRROR)
        val matrix = Matrix()
        tv.paint.shader = shader

        headerAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 3200L
            repeatCount = ValueAnimator.INFINITE
            repeatMode = ValueAnimator.REVERSE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                val f = anim.animatedValue as Float
                val w = (tv.width.takeIf { it > 0 } ?: 220).toFloat()
                val h = (tv.height.takeIf { it > 0 } ?: 36).toFloat()
                val dx = (f * 2f - 1f) * w
                val dy = kotlin.math.sin(f * Math.PI).toFloat() * (h * 0.65f)
                matrix.setTranslate(dx, dy)
                shader.setLocalMatrix(matrix)
                tv.invalidate()
            }
        }
    }

    private fun selectTab(idx: Int) {
        currentTab = idx
        for (i in tabViews.indices) {
            val active = (i == idx)
            if (active) {
                tabViews[i].setBackgroundResource(R.drawable.bg_sidebar_item_active)
                tabIcons[i].setColorFilter(colorActiveAccent)
                tabLabels[i].setTextColor(colorActiveAccent)
                panelViews[i].visibility = View.VISIBLE
            } else {
                tabViews[i].background = null
                tabIcons[i].setColorFilter(colorInactiveText)
                tabLabels[i].setTextColor(colorInactiveText)
                panelViews[i].visibility = View.GONE
            }
        }
        if (idx == 0) refreshStatusText()
    }

    private fun bindControls(root: View) {
        // ESP tab
        bindSwitch(root, R.id.swEspBox, ModConfig.espBox) { ModConfig.espBox = it; NativeEngine.syncConfig() }
        bindSwitch(root, R.id.swEspLine, ModConfig.espLine) { ModConfig.espLine = it; NativeEngine.syncConfig() }
        bindCycleButton(
            root, R.id.btnLineAnchor, getString(R.string.lbl_line_anchor),
            arrayOf(getString(R.string.anchor_top), getString(R.string.anchor_center), getString(R.string.anchor_bottom)),
            ModConfig.espLineMode
        ) {
            ModConfig.espLineMode = it
        }
        bindSwitch(root, R.id.swEspHealth, ModConfig.espHealth) { ModConfig.espHealth = it; NativeEngine.syncConfig() }
        bindSwitch(root, R.id.swEspDist, ModConfig.espDistance) { ModConfig.espDistance = it; NativeEngine.syncConfig() }
        bindSwitch(root, R.id.swEspName, ModConfig.espName) { ModConfig.espName = it; NativeEngine.syncConfig() }
        bindSwitch(root, R.id.swEspCount, ModConfig.espCount) { ModConfig.espCount = it; NativeEngine.syncConfig() }
        bindSwitch(root, R.id.swShowBots, ModConfig.espShowBots) { ModConfig.espShowBots = it }
        bindSeekBar(root, R.id.sbEspMaxDist, R.id.tvEspMaxDist, getString(R.string.lbl_esp_max_dist), "m", 50, 400, ModConfig.espMaxDist.toInt()) {
            ModConfig.espMaxDist = it.toFloat()
        }

        // AIM tab
        bindSwitch(root, R.id.swAimEnable, ModConfig.aimEnabled) { ModConfig.aimEnabled = it; NativeEngine.syncConfig() }
        bindSwitch(root, R.id.swAimShowFov, ModConfig.aimShowFov) { ModConfig.aimShowFov = it }
        bindSeekBar(root, R.id.sbAimFov, R.id.tvAimFov, getString(R.string.lbl_aim_fov), "", 40, 360, ModConfig.aimFov.toInt()) {
            ModConfig.aimFov = it.toFloat(); NativeEngine.syncConfig()
        }
        bindSeekBar(root, R.id.sbAimSmooth, R.id.tvAimSmooth, getString(R.string.lbl_aim_smooth), "%", 10, 100, (ModConfig.aimSmooth * 100f).toInt()) {
            ModConfig.aimSmooth = it / 100f; NativeEngine.syncConfig()
        }
        bindCycleButton(
            root, R.id.btnAimTrigger, getString(R.string.lbl_aim_trigger),
            arrayOf(getString(R.string.trigger_always), getString(R.string.trigger_fire), getString(R.string.trigger_scope), getString(R.string.trigger_fire_scope)),
            ModConfig.aimTrigger
        ) {
            ModConfig.aimTrigger = it; NativeEngine.syncConfig()
        }
        bindCycleButton(
            root, R.id.btnAimBone, getString(R.string.lbl_aim_bone),
            arrayOf(getString(R.string.bone_head), getString(R.string.bone_neck), getString(R.string.bone_chest)),
            ModConfig.aimBone
        ) {
            ModConfig.aimBone = it; NativeEngine.syncConfig()
        }
        bindSwitch(root, R.id.swAimIgnoreKnocked, ModConfig.aimIgnoreKnocked) { ModConfig.aimIgnoreKnocked = it; NativeEngine.syncConfig() }
        bindSwitch(root, R.id.swAimIgnoreBots, ModConfig.aimIgnoreBots) { ModConfig.aimIgnoreBots = it; NativeEngine.syncConfig() }
        bindSeekBar(root, R.id.sbAimMaxDist, R.id.tvAimMaxDist, getString(R.string.lbl_aim_max_dist), "m", 50, 300, ModConfig.aimMaxDist.toInt()) {
            ModConfig.aimMaxDist = it.toFloat(); NativeEngine.syncConfig()
        }

        // SYS tab
        bindSwitch(root, R.id.swStreamerMode, ModConfig.streamerMode) { enable ->
            ModConfig.streamerMode = enable
            applyStreamerMode(enable)
        }
        bindSwitch(root, R.id.swLogShield, ModConfig.logShieldEnabled) { enable ->
            ModConfig.logShieldEnabled = enable
            Thread {
                ModConfig.logShieldActive = NativeEngine.applyLogShield(enable)
            }.start()
        }
        root.findViewById<Button>(R.id.btnExitOverlay).setOnClickListener { stopSelf() }
    }

    private fun bindSwitch(root: View, id: Int, initial: Boolean, onChanged: (Boolean) -> Unit) {
        val sw = root.findViewById<Switch>(id)
        sw.isChecked = initial
        sw.setOnCheckedChangeListener { _, isChecked -> onChanged(isChecked) }
    }

    private fun bindSeekBar(
        root: View,
        sbId: Int,
        tvId: Int,
        label: String,
        unit: String,
        min: Int,
        max: Int,
        initial: Int,
        onChange: (Int) -> Unit
    ) {
        val tv = root.findViewById<TextView>(tvId)
        val sb = root.findViewById<SeekBar>(sbId)
        val clamped = initial.coerceIn(min, max)
        tv.text = "$label: $clamped$unit"
        sb.max = max - min
        sb.progress = clamped - min
        sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                val v = min + progress
                tv.text = "$label: $v$unit"
                onChange(v)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {}
            override fun onStopTrackingTouch(seekBar: SeekBar) {}
        })
    }

    private fun bindCycleButton(
        root: View,
        btnId: Int,
        label: String,
        options: Array<String>,
        initialIdx: Int,
        onSelect: (Int) -> Unit
    ) {
        val btn = root.findViewById<Button>(btnId)
        var idx = initialIdx.coerceIn(0, options.lastIndex)
        btn.text = "$label: ${options[idx]}"
        btn.setOnClickListener {
            idx = (idx + 1) % options.size
            btn.text = "$label: ${options[idx]}"
            onSelect(idx)
        }
    }

    private fun applyStreamerMode(enable: Boolean) {
        if (!viewsAttached) return
        val updateFlag = { lp: WindowManager.LayoutParams, v: View ->
            if (enable) lp.flags = lp.flags or WindowManager.LayoutParams.FLAG_SECURE
            else lp.flags = lp.flags and WindowManager.LayoutParams.FLAG_SECURE.inv()
            try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
        }
        if (::espParams.isInitialized && ::espView.isInitialized) updateFlag(espParams, espView)
        if (::iconParams.isInitialized && ::floatIconView.isInitialized) updateFlag(iconParams, floatIconView)
        if (::menuParams.isInitialized && ::menuCardView.isInitialized) updateFlag(menuParams, menuCardView)
    }

    private fun toggleMenu() {
        val show = menuCardView.visibility != View.VISIBLE
        menuCardView.visibility = if (show) View.VISIBLE else View.GONE
        if (show) {
            if (headerAnimator?.isStarted != true) headerAnimator?.start()
            else headerAnimator?.resume()
        } else {
            headerAnimator?.pause()
        }
    }

    private fun refreshStatusText() {
        val tv = statusSummaryText ?: return
        NativeEngine.refreshTelemetryFromActiveSlot()
        tv.text = buildString {
            append("Brand:       ").append(getString(R.string.brand_title)).append(" (v2.0-cpp-jni)\n")
            append("KPM 0x4E41:  ").append(if (ModConfig.kpmActive) getString(R.string.status_active) else getString(R.string.status_offline)).append('\n')
            append("PhysWalk:    ").append(if (ModConfig.physWalk) getString(R.string.status_enabled) else getString(R.string.status_unknown)).append('\n')
            append("Game PID:    ").append(if (ModConfig.gamePid > 0) ModConfig.gamePid else getString(R.string.status_waiting)).append('\n')
            append("il2cpp Base: 0x").append(ModConfig.il2cppBase.toString(16))
            if (ModConfig.suDenied) append(" (GRANT SU!)")
            append('\n')
            append("In Match:    ").append(if (ModConfig.inMatch) getString(R.string.status_yes) else getString(R.string.status_lobby))
            append(" [").append(ModConfig.diagStage).append("]\n")
            append("Enemies:     ").append(ModConfig.enemyCount).append(" (").append(ModConfig.loopMs).append("ms)\n")
            append("Log Shield:  ").append(if (ModConfig.logShieldActive) getString(R.string.status_active) else getString(R.string.status_off))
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
