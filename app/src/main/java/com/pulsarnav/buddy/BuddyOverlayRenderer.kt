package com.pulsarnav.buddy

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.cos
import kotlin.math.sin

/**
 * Draws an animated, Dasai-Mochi-inspired expressive buddy pop-up onto PulsarNav's
 * 800x480 TFT Canvas.
 *
 * Respects Bajaj 5-inch TFT Asymmetrical Safe Viewport (34, 66, 448, 320) so the buddy
 * never overlaps the native speedometer/tachometer shroud (x >= 450, y >= 322).
 */
class BuddyOverlayRenderer {

    // Safe viewport constants from PulsarNav TFT mapping
    private val safeLeft = 34f
    private val safeTop = 66f
    private val safeRight = 448f
    private val safeBottom = 320f

    // Compact pop-up card dimensions positioned in bottom-left of safe viewport
    private val cardWidth = 136f
    private val cardHeight = 136f
    private val cardMargin = 10f

    private val cardRect = RectF()
    private val visorRect = RectF()
    private val browPath = Path()
    private val mouthPath = Path()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(235, 13, 14, 18) // Obsidian Dark (#0D0E12)
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f
    }

    private val visorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(22, 24, 31)
        style = Paint.Style.FILL
    }

    private val eyePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val accentStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 16f
        isFakeBoldText = true
    }

    private val subLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(180, 188, 204)
        textAlign = Paint.Align.CENTER
        textSize = 12f
    }

    /**
     * Call this right before PulsarNav JPEG-encodes the 800x480 TFT frame.
     *
     * @param canvas The 800x480 Bitmap Canvas (Live Map or Screen Cast frame).
     * @param state Current BuddyDisplayState from RideMoodEngine.
     * @param standaloneDarkMode If true, fills the safe viewport with #08090C when no map is active.
     * @return true if anything was drawn.
     */
    fun draw(
        canvas: Canvas,
        state: BuddyDisplayState,
        nowMs: Long = System.currentTimeMillis(),
        standaloneDarkMode: Boolean = false
    ): Boolean {
        if (standaloneDarkMode) {
            canvas.drawColor(Color.rgb(8, 9, 12))
        }
        if (state.mood == BuddyMood.HIDDEN) return standaloneDarkMode

        // Smooth slide-in/out for pop-up mode; stays anchored when Always-On IDLE is active
        val slideProgress = if (state.mood == BuddyMood.IDLE || state.visibleUntilMs == Long.MAX_VALUE) {
            1f
        } else {
            val elapsedIn = (nowMs - state.triggeredAtMs).coerceAtLeast(0L)
            val remainingOut = (state.visibleUntilMs - nowMs).coerceAtLeast(0L)
            when {
                elapsedIn < 280L -> easeOutCubic(elapsedIn / 280f)
                remainingOut < 280L -> easeOutCubic(remainingOut / 280f)
                else -> 1f
            }.coerceIn(0f, 1f)
        }

        val targetLeft = safeLeft + cardMargin
        val targetTop = safeBottom - cardHeight - cardMargin
        val slideOffsetY = (1f - slideProgress) * (cardHeight + 24f)

        // Subtle micro-shake when ANGRY or BRACING
        val phase = (nowMs % 10000L) / 1000f
        val shakeX = when (state.mood) {
            BuddyMood.ANGRY -> sin(phase * 45f) * 3.5f * state.intensity
            BuddyMood.BRACING -> sin(phase * 35f) * 2.5f
            else -> 0f
        }
        val bobY = when (state.mood) {
            BuddyMood.CALM_ECO -> sin(phase * 3.5f) * 3f
            BuddyMood.IDLE -> sin(phase * 2.2f) * 2f
            else -> 0f
        }

        val left = targetLeft + shakeX
        val top = targetTop + slideOffsetY + bobY
        cardRect.set(left, top, left + cardWidth, top + cardHeight)

        // Clip strictly to the safe viewport so slide animation never crosses into speedo shroud
        canvas.save()
        canvas.clipRect(safeLeft, safeTop, safeRight, safeBottom)

        val accentColor = when (state.mood) {
            BuddyMood.ANGRY -> Color.rgb(229, 32, 48)    // Pulsar Wine Red #E52030
            BuddyMood.BRACING -> Color.rgb(245, 158, 11) // Amber #F59E0B
            BuddyMood.CALM_ECO -> Color.rgb(16, 185, 129)// Emerald #10B981
            BuddyMood.IDLE -> Color.rgb(56, 189, 248)    // Cool Ice Blue #38BDF8
            BuddyMood.HIDDEN -> Color.TRANSPARENT
        }

        // Card shell
        canvas.drawRoundRect(cardRect, 20f, 20f, bgPaint)
        borderPaint.color = accentColor
        canvas.drawRoundRect(cardRect, 20f, 20f, borderPaint)

        // Helmet visor face box
        visorRect.set(left + 12f, top + 12f, left + cardWidth - 12f, top + 90f)
        canvas.drawRoundRect(visorRect, 14f, 14f, visorPaint)

        val cx = visorRect.centerX()
        val cy = visorRect.centerY()

        when (state.mood) {
            BuddyMood.ANGRY -> drawAngryFace(canvas, cx, cy, phase, accentColor)
            BuddyMood.CALM_ECO -> drawCalmEcoFace(canvas, cx, cy, phase, accentColor)
            BuddyMood.BRACING -> drawBracingFace(canvas, cx, cy, phase, accentColor)
            BuddyMood.IDLE -> drawIdleFace(canvas, cx, cy, phase, accentColor)
            BuddyMood.HIDDEN -> Unit
        }

        // Footer labels
        labelPaint.color = accentColor
        canvas.drawText(state.label, cardRect.centerX(), top + 111f, labelPaint)
        canvas.drawText(state.subLabel, cardRect.centerX(), top + 127f, subLabelPaint)

        canvas.restore()
        return true
    }

    private fun drawAngryFace(canvas: Canvas, cx: Float, cy: Float, phase: Float, accent: Int) {
        val pulse = 1f + 0.12f * sin(phase * 14f)
        eyePaint.color = accent

        // Sharp angled glowing eyes
        val eyeOffsetX = 24f
        val eyeY = cy - 2f
        val eyeRadius = 10f * pulse

        // Left & right glowing eyes
        canvas.drawCircle(cx - eyeOffsetX, eyeY, eyeRadius, eyePaint)
        canvas.drawCircle(cx + eyeOffsetX, eyeY, eyeRadius, eyePaint)

        // Heavy angled angry brow masks cutting across top of eyes
        accentStrokePaint.color = Color.rgb(22, 24, 31)
        accentStrokePaint.strokeWidth = 9f
        canvas.drawLine(cx - 38f, eyeY - 12f, cx - 8f, eyeY - 2f, accentStrokePaint)
        canvas.drawLine(cx + 38f, eyeY - 12f, cx + 8f, eyeY - 2f, accentStrokePaint)

        // Bright red brow highlight
        accentStrokePaint.color = Color.rgb(255, 77, 90)
        accentStrokePaint.strokeWidth = 3.5f
        canvas.drawLine(cx - 36f, eyeY - 13f, cx - 10f, eyeY - 4f, accentStrokePaint)
        canvas.drawLine(cx + 36f, eyeY - 13f, cx + 10f, eyeY - 4f, accentStrokePaint)

        // Zig-zag gritted mouth
        mouthPath.reset()
        val my = cy + 20f
        mouthPath.moveTo(cx - 18f, my + 2f)
        mouthPath.lineTo(cx - 9f, my - 4f)
        mouthPath.lineTo(cx, my + 2f)
        mouthPath.lineTo(cx + 9f, my - 4f)
        mouthPath.lineTo(cx + 18f, my + 2f)
        accentStrokePaint.color = Color.WHITE
        accentStrokePaint.strokeWidth = 3f
        canvas.drawPath(mouthPath, accentStrokePaint)

        // Animated turbo spark lines at corners
        accentStrokePaint.color = Color.rgb(255, 180, 60)
        accentStrokePaint.strokeWidth = 2.5f
        val sparkLen = 6f + 4f * abs(sin(phase * 18f))
        canvas.drawLine(cx - 46f, cy - 24f, cx - 46f + sparkLen, cy - 24f + sparkLen, accentStrokePaint)
        canvas.drawLine(cx + 46f, cy - 24f, cx + 46f - sparkLen, cy - 24f + sparkLen, accentStrokePaint)
    }

    private fun drawCalmEcoFace(canvas: Canvas, cx: Float, cy: Float, phase: Float, accent: Int) {
        // Gentle happy curved eyes (^ ^)
        accentStrokePaint.color = accent
        accentStrokePaint.strokeWidth = 4.5f

        val eyeY = cy - 4f
        val eyeOffsetX = 24f
        drawArcEye(canvas, cx - eyeOffsetX, eyeY, 12f, -10f)
        drawArcEye(canvas, cx + eyeOffsetX, eyeY, 12f, -10f)

        // Warm relaxed smile
        mouthPath.reset()
        mouthPath.moveTo(cx - 14f, cy + 14f)
        mouthPath.quadTo(cx, cy + 26f, cx + 14f, cy + 14f)
        accentStrokePaint.color = Color.WHITE
        accentStrokePaint.strokeWidth = 3.2f
        canvas.drawPath(mouthPath, accentStrokePaint)

        // Floating calm sparkle dot
        val sparkleAlpha = (140 + 115 * sin(phase * 4f)).toInt().coerceIn(40, 255)
        eyePaint.color = Color.argb(sparkleAlpha, 110, 231, 183)
        val sx = cx + 42f
        val sy = cy - 22f + sin(phase * 3f) * 3f
        canvas.drawCircle(sx, sy, 3.5f, eyePaint)
    }

    private fun drawBracingFace(canvas: Canvas, cx: Float, cy: Float, phase: Float, accent: Int) {
        // Wide surprised/bracing > < eyes
        accentStrokePaint.color = accent
        accentStrokePaint.strokeWidth = 4.5f

        val eyeY = cy - 4f
        // Left >
        canvas.drawLine(cx - 32f, eyeY - 9f, cx - 16f, eyeY, accentStrokePaint)
        canvas.drawLine(cx - 32f, eyeY + 9f, cx - 16f, eyeY, accentStrokePaint)
        // Right <
        canvas.drawLine(cx + 32f, eyeY - 9f, cx + 16f, eyeY, accentStrokePaint)
        canvas.drawLine(cx + 32f, eyeY + 9f, cx + 16f, eyeY, accentStrokePaint)

        // Tight 'O' mouth
        val r = 6f + 1.5f * abs(cos(phase * 16f))
        accentStrokePaint.color = Color.WHITE
        accentStrokePaint.strokeWidth = 3f
        canvas.drawCircle(cx, cy + 18f, r, accentStrokePaint)
    }


    private fun drawIdleFace(canvas: Canvas, cx: Float, cy: Float, phase: Float, accent: Int) {
        // Natural blink cycle every ~3.6 seconds + subtle horizontal gaze drift
        val blinkCycle = phase % 3.6f
        val isBlinking = blinkCycle in 3.35f..3.52f
        val gazeX = sin(phase * 0.9f) * 4f
        val eyeY = cy - 4f
        val eyeOffsetX = 22f

        if (isBlinking) {
            accentStrokePaint.color = accent
            accentStrokePaint.strokeWidth = 4f
            canvas.drawLine(cx - eyeOffsetX - 9f + gazeX, eyeY, cx - eyeOffsetX + 9f + gazeX, eyeY, accentStrokePaint)
            canvas.drawLine(cx + eyeOffsetX - 9f + gazeX, eyeY, cx + eyeOffsetX + 9f + gazeX, eyeY, accentStrokePaint)
        } else {
            eyePaint.color = accent
            canvas.drawRoundRect(
                cx - eyeOffsetX - 9f + gazeX, eyeY - 10f,
                cx - eyeOffsetX + 9f + gazeX, eyeY + 10f,
                7f, 7f, eyePaint
            )
            canvas.drawRoundRect(
                cx + eyeOffsetX - 9f + gazeX, eyeY - 10f,
                cx + eyeOffsetX + 9f + gazeX, eyeY + 10f,
                7f, 7f, eyePaint
            )
        }

        // Calm neutral slight smile
        mouthPath.reset()
        mouthPath.moveTo(cx - 10f, cy + 16f)
        mouthPath.quadTo(cx, cy + 21f, cx + 10f, cy + 16f)
        accentStrokePaint.color = Color.rgb(220, 226, 236)
        accentStrokePaint.strokeWidth = 2.8f
        canvas.drawPath(mouthPath, accentStrokePaint)
    }

    private fun drawArcEye(canvas: Canvas, x: Float, y: Float, halfW: Float, archHeight: Float) {
        browPath.reset()
        browPath.moveTo(x - halfW, y)
        browPath.quadTo(x, y + archHeight, x + halfW, y)
        canvas.drawPath(browPath, accentStrokePaint)
    }

    private fun easeOutCubic(t: Float): Float {
        val inv = 1f - t
        return 1f - inv * inv * inv
    }

    private fun abs(v: Float): Float = if (v < 0f) -v else v
}
