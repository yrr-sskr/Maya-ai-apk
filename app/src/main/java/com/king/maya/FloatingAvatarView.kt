package com.king.maya

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

enum class AvatarState { IDLE, LISTENING, THINKING, SPEAKING }

class FloatingAvatarView(context: Context) : View(context) {

    @Volatile
    var state: AvatarState = AvatarState.IDLE
        set(value) {
            field = value
            postInvalidate()
        }

    private var tick = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val animHandler = Handler(Looper.getMainLooper())

    private val frameLoop = object : Runnable {
        override fun run() {
            tick += 0.09f
            invalidate()
            animHandler.postDelayed(this, 33L)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        animHandler.post(frameLoop)
    }

    override fun onDetachedFromWindow() {
        animHandler.removeCallbacks(frameLoop)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val bobY = sin(tick * 1.4f) * (h * 0.03f)
        val cy = h * 0.48f + bobY
        val r = minOf(w, h) * 0.25f

        val accent = when (state) {
            AvatarState.IDLE -> Color.parseColor("#00E5FF")
            AvatarState.LISTENING -> Color.parseColor("#00E676")
            AvatarState.THINKING -> Color.parseColor("#FFD740")
            AvatarState.SPEAKING -> Color.parseColor("#FF4081")
        }

        // Outer neon aura glow
        paint.style = Paint.Style.FILL
        paint.shader = RadialGradient(
            cx, cy, r * 2.0f,
            intArrayOf(Color.argb(120, Color.red(accent), Color.green(accent), Color.blue(accent)), Color.TRANSPARENT),
            null,
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r * 2.0f, paint)
        paint.shader = null

        // State rings
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 4f
        if (state == AvatarState.LISTENING) {
            val pulse = 1.25f + 0.35f * abs(sin(tick * 3.0f))
            paint.color = Color.argb(180, Color.red(accent), Color.green(accent), Color.blue(accent))
            canvas.drawCircle(cx, cy, r * pulse, paint)
        } else if (state == AvatarState.THINKING) {
            paint.color = accent
            val oval = RectF(cx - r * 1.55f, cy - r * 1.55f, cx + r * 1.55f, cy + r * 1.55f)
            val startAngle = (tick * 90f) % 360f
            canvas.drawArc(oval, startAngle, 110f, false, paint)
            canvas.drawArc(oval, startAngle + 180f, 110f, false, paint)
        }

        // Floating hair back (twintails swaying)
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#1D1B4B")
        val sway = sin(tick * 1.8f) * 8f
        val leftTail = Path().apply {
            moveTo(cx - r * 0.72f, cy - r * 0.25f)
            quadTo(cx - r * 1.45f + sway, cy + r * 0.5f, cx - r * 1.05f - sway * 0.5f, cy + r * 1.25f)
            quadTo(cx - r * 0.65f, cy + r * 0.6f, cx - r * 0.55f, cy - r * 0.05f)
            close()
        }
        val rightTail = Path().apply {
            moveTo(cx + r * 0.72f, cy - r * 0.25f)
            quadTo(cx + r * 1.45f - sway, cy + r * 0.5f, cx + r * 1.05f + sway * 0.5f, cy + r * 1.25f)
            quadTo(cx + r * 0.65f, cy + r * 0.6f, cx + r * 0.55f, cy - r * 0.05f)
            close()
        }
        canvas.drawPath(leftTail, paint)
        canvas.drawPath(rightTail, paint)

        // Small glowing dress/body silhouette
        paint.color = Color.parseColor("#232C5C")
        val body = Path().apply {
            moveTo(cx - r * 0.40f, cy + r * 0.72f)
            lineTo(cx + r * 0.40f, cy + r * 0.72f)
            lineTo(cx + r * 0.78f, cy + r * 1.55f)
            quadTo(cx, cy + r * 1.72f, cx - r * 0.78f, cy + r * 1.55f)
            close()
        }
        canvas.drawPath(body, paint)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = accent
        canvas.drawPath(body, paint)

        // Head / Face
        paint.style = Paint.Style.FILL
        paint.color = Color.parseColor("#FFE4D6")
        canvas.drawCircle(cx, cy, r * 0.85f, paint)

        // Hair bangs
        paint.color = Color.parseColor("#2B266B")
        val hairTop = Path().apply {
            addArc(RectF(cx - r * 0.92f, cy - r * 0.95f, cx + r * 0.92f, cy + r * 0.35f), 175f, 190f)
            lineTo(cx + r * 0.45f, cy - r * 0.15f)
            lineTo(cx + r * 0.15f, cy - r * 0.42f)
            lineTo(cx - r * 0.15f, cy - r * 0.12f)
            lineTo(cx - r * 0.55f, cy - r * 0.35f)
            close()
        }
        canvas.drawPath(hairTop, paint)

        // Glowing hair ribbons
        paint.color = accent
        canvas.drawCircle(cx - r * 0.75f, cy - r * 0.25f, r * 0.14f, paint)
        canvas.drawCircle(cx + r * 0.75f, cy - r * 0.25f, r * 0.14f, paint)

        // Blinking eyes
        val blinking = (tick % 14f) > 13.4f
        val eyeY = cy + r * 0.08f
        val eyeXOffset = r * 0.32f
        if (blinking) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4f
            paint.color = Color.parseColor("#1D1B4B")
            canvas.drawLine(cx - eyeXOffset - r * 0.13f, eyeY, cx - eyeXOffset + r * 0.13f, eyeY, paint)
            canvas.drawLine(cx + eyeXOffset - r * 0.13f, eyeY, cx + eyeXOffset + r * 0.13f, eyeY, paint)
        } else {
            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#1D1B4B")
            canvas.drawCircle(cx - eyeXOffset, eyeY, r * 0.14f, paint)
            canvas.drawCircle(cx + eyeXOffset, eyeY, r * 0.14f, paint)
            paint.color = accent
            canvas.drawCircle(cx - eyeXOffset, eyeY + 2f, r * 0.07f, paint)
            canvas.drawCircle(cx + eyeXOffset, eyeY + 2f, r * 0.07f, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(cx - eyeXOffset - 3f, eyeY - 4f, r * 0.045f, paint)
            canvas.drawCircle(cx + eyeXOffset - 3f, eyeY - 4f, r * 0.045f, paint)
        }

        // Cute blush
        paint.color = Color.argb(90, 255, 105, 180)
        canvas.drawOval(RectF(cx - r * 0.60f, cy + r * 0.24f, cx - r * 0.34f, cy + r * 0.37f), paint)
        canvas.drawOval(RectF(cx + r * 0.34f, cy + r * 0.24f, cx + r * 0.60f, cy + r * 0.37f), paint)

        // Lip-sync mouth
        val mouthY = cy + r * 0.42f
        if (state == AvatarState.SPEAKING) {
            val openH = r * (0.06f + 0.11f * abs(sin(tick * 6.5f)))
            paint.style = Paint.Style.FILL
            paint.color = Color.parseColor("#D81B60")
            canvas.drawOval(RectF(cx - r * 0.15f, mouthY - openH, cx + r * 0.15f, mouthY + openH), paint)
        } else {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3.5f
            paint.color = Color.parseColor("#AD1457")
            canvas.drawArc(
                RectF(cx - r * 0.16f, mouthY - r * 0.08f, cx + r * 0.16f, mouthY + r * 0.08f),
                10f, 160f, false, paint
            )
        }

        // Floating sparkle orbit when active
        if (state != AvatarState.IDLE) {
            paint.style = Paint.Style.FILL
            paint.color = accent
            val sx = cx + cos(tick * 2.5f) * r * 1.45f
            val sy = cy + sin(tick * 2.5f) * r * 0.9f
            canvas.drawCircle(sx, sy, 5f, paint)
        }
    }
}
