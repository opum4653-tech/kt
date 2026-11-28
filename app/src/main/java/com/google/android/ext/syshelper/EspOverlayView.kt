package com.google.android.ext.syshelper

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

class EspOverlayView(
    context: Context,
    private val scraper: GameScraper
) : View(context) {

    private val boxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.6f
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.0f
    }
    private val fovPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.0f
        color = Color.argb(180, 0, 230, 255)
    }
    private val hpBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(170, 15, 15, 20)
    }
    private val hpFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 26f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }
    private val textStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(220, 0, 0, 0)
        textSize = 26f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        style = Paint.Style.STROKE
        strokeWidth = 4.5f
    }
    private val pillBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(195, 14, 18, 28)
    }
    private val pillStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f
    }
    private val countText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 30f
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    private val pillRect = RectF()
    private val headXY = FloatArray(2)
    private val toeXY = FloatArray(2)
    private val aimHeadXY = FloatArray(2)
    private val targetQ = FloatArray(4)
    private val nextQ = FloatArray(4)

    @Volatile private var lockedAddr = 0L

    fun onFrameUpdated(fs: GameScraper.FrameState) {
        val w = width
        val h = height
        if (w > 0 && h > 0) {
            processAim(fs, w, h)
        }
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width
        val h = height
        if (w <= 0 || h <= 0) return

        val cx = w * 0.5f
        val cy = h * 0.5f

        if (ModConfig.aimEnabled && ModConfig.aimShowFov) {
            fovPaint.color = if (lockedAddr != 0L) {
                Color.argb(220, 255, 65, 90)
            } else {
                Color.argb(175, 0, 230, 255)
            }
            canvas.drawCircle(cx, cy, ModConfig.aimFov, fovPaint)
        }

        val fs = scraper.latestFrame ?: return
        if (!fs.inMatch) return
        val vm = scraper.liveViewMatrix ?: fs.viewMatrix

        var drawnEnemies = 0
        for (i in 0 until fs.enemyCount) {
            val e = fs.enemies[i]
            if (e.distance > ModConfig.espMaxDist) continue
            if (!ModConfig.espShowBots && e.isBot) continue

            if (!QuaternionMath.worldToScreen(vm, e.headX, e.headY + 0.18f, e.headZ, w, h, headXY)) {
                continue
            }
            if (!QuaternionMath.worldToScreen(vm, e.toeX, e.toeY - 0.08f, e.toeZ, w, h, toeXY)) {
                if (!QuaternionMath.worldToScreen(vm, e.headX, e.headY - 1.8f, e.headZ, w, h, toeXY)) {
                    val clipW = (vm[3] * e.headX + vm[7] * (e.headY + 0.18f) + vm[11] * e.headZ + vm[15]).coerceAtLeast(0.1f)
                    val estH = ((h * 0.5f) * kotlin.math.abs(vm[5]) * 1.8f / clipW).coerceIn(16f, h.toFloat())
                    toeXY[0] = headXY[0]
                    toeXY[1] = headXY[1] + estH
                }
            }
            drawnEnemies++

            val topY = min(headXY[1], toeXY[1])
            val botY = max(headXY[1], toeXY[1])
            val boxH = max(14f, botY - topY)
            val boxW = boxH * 0.52f
            val centerX = (headXY[0] + toeXY[0]) * 0.5f
            val left = centerX - boxW * 0.5f
            val right = centerX + boxW * 0.5f

            val primaryColor = when {
                e.isKnocked -> Color.rgb(255, 195, 0)
                e.isBot -> Color.rgb(0, 225, 255)
                e.isVisible -> Color.rgb(255, 55, 85)
                else -> Color.rgb(255, 140, 50)
            }

            if (ModConfig.espLine) {
                linePaint.color = primaryColor
                val startY: Float
                val endY: Float
                when (ModConfig.espLineMode) {
                    1 -> { startY = cy; endY = topY }
                    2 -> { startY = h.toFloat(); endY = botY }
                    else -> { startY = 0f; endY = topY }
                }
                canvas.drawLine(cx, startY, centerX, endY, linePaint)
            }

            if (ModConfig.espBox) {
                boxPaint.color = primaryColor
                canvas.drawRect(left, topY, right, botY, boxPaint)
            }

            if (ModConfig.espHealth && e.hpValid && e.maxHp > 0) {
                val frac = (e.hp.toFloat() / e.maxHp.toFloat()).coerceIn(0f, 1f)
                val barW = 6f
                val barLeft = left - barW - 5f
                val barRight = left - 5f
                canvas.drawRect(barLeft - 1f, topY - 1f, barRight + 1f, botY + 1f, hpBgPaint)

                val r = (255 * (1f - frac)).toInt()
                val g = (255 * frac).toInt()
                hpFillPaint.color = Color.rgb(r, g, 40)
                val fillTop = botY - boxH * frac
                canvas.drawRect(barLeft, fillTop, barRight, botY, hpFillPaint)
            }

            if (ModConfig.espName || ModConfig.espDistance) {
                val label = buildString {
                    if (ModConfig.espName) {
                        if (e.isBot) append("[BOT] ")
                        append(if (e.name.isEmpty()) "Enemy" else e.name)
                    }
                    if (ModConfig.espDistance) {
                        if (isNotEmpty()) append(' ')
                        append(e.distance.toInt()).append('m')
                    }
                }
                val ty = topY - 10f
                canvas.drawText(label, centerX, ty, textStroke)
                canvas.drawText(label, centerX, ty, textPaint)
            }
        }

        if (ModConfig.espCount) {
            val badge = if (drawnEnemies > 0) "ENEMIES: $drawnEnemies" else "CLEAR"
            val pw = 220f
            val ph = 50f
            val py = 28f
            pillRect.set(cx - pw * 0.5f, py, cx + pw * 0.5f, py + ph)
            pillStroke.color = if (drawnEnemies > 0) Color.rgb(255, 60, 85) else Color.rgb(55, 220, 140)
            countText.color = if (drawnEnemies > 0) Color.rgb(255, 95, 115) else Color.rgb(110, 245, 175)
            canvas.drawRoundRect(pillRect, 25f, 25f, pillBgPaint)
            canvas.drawRoundRect(pillRect, 25f, 25f, pillStroke)
            canvas.drawText(badge, cx, py + 34f, countText)
        }
    }

    private fun processAim(fs: GameScraper.FrameState, w: Int, h: Int) {
        if (!ModConfig.aimEnabled || !fs.inMatch || fs.enemyCount <= 0) {
            lockedAddr = 0L
            return
        }

        val triggerActive = when (ModConfig.aimTrigger) {
            0 -> true
            1 -> fs.localFiring
            2 -> fs.localSighted
            else -> fs.localFiring || fs.localSighted
        }
        if (!triggerActive) {
            lockedAddr = 0L
            return
        }

        val cx = w * 0.5f
        val cy = h * 0.5f
        val maxFov = ModConfig.aimFov
        var chosen: GameScraper.Enemy? = null

        if (lockedAddr != 0L) {
            for (i in 0 until fs.enemyCount) {
                val e = fs.enemies[i]
                if (e.addr != lockedAddr) continue
                if (isAimCandidate(e) && getTargetScreenDist(fs, e, w, h, cx, cy) <= maxFov * 1.25f) {
                    chosen = e
                }
                break
            }
        }

        if (chosen == null) {
            var bestDist = maxFov
            for (i in 0 until fs.enemyCount) {
                val e = fs.enemies[i]
                if (!isAimCandidate(e)) continue
                val sd = getTargetScreenDist(fs, e, w, h, cx, cy)
                if (sd < bestDist) {
                    bestDist = sd
                    chosen = e
                }
            }
        }

        if (chosen == null) {
            lockedAddr = 0L
            return
        }
        lockedAddr = chosen.addr

        val frac = when (ModConfig.aimBone) {
            0 -> 1.0f
            1 -> 0.86f
            else -> 0.68f
        }
        val tx = chosen.toeX + (chosen.headX - chosen.toeX) * frac
        val ty = chosen.toeY + (chosen.headY - chosen.toeY) * frac
        val tz = chosen.toeZ + (chosen.headZ - chosen.toeZ) * frac

        val dx = tx - fs.camPos[0]
        val dy = ty - fs.camPos[1]
        val dz = tz - fs.camPos[2]

        if (!QuaternionMath.lookRotation(dx, dy, dz, targetQ)) return
        if (!QuaternionMath.slerpClamped(fs.curRot, targetQ, ModConfig.aimSmooth, 0.35f, nextQ)) return
        scraper.writeRotation(nextQ)
    }

    private fun isAimCandidate(e: GameScraper.Enemy): Boolean {
        if (e.distance > ModConfig.aimMaxDist || e.hp <= 0) return false
        if (ModConfig.aimIgnoreKnocked && e.isKnocked) return false
        if (ModConfig.aimIgnoreBots && e.isBot) return false
        return true
    }

    private fun getTargetScreenDist(
        fs: GameScraper.FrameState,
        e: GameScraper.Enemy,
        w: Int, h: Int,
        cx: Float, cy: Float
    ): Float {
        if (!QuaternionMath.worldToScreen(fs.viewMatrix, e.headX, e.headY, e.headZ, w, h, aimHeadXY)) {
            return Float.MAX_VALUE
        }
        val dx = aimHeadXY[0] - cx
        val dy = aimHeadXY[1] - cy
        return sqrt((dx * dx + dy * dy).toDouble()).toFloat()
    }
}
