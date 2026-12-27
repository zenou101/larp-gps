package com.larpgps.app.sim

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.*
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import com.larpgps.app.data.Palette
import com.larpgps.app.data.ThemeId
import com.larpgps.app.data.Themes
import kotlin.math.hypot
import kotlin.math.min

/** Glass joystick shared by the in-app control and the floating overlay. Reports x east, y north. */
class JoystickView(context: Context) : View(context) {
    var onMove: (Float, Float) -> Unit = { _, _ -> }
    var haptics = true
    var springy = true
    var palette: Palette = Themes.palette(ThemeId.AMETHYST, 0, true)
        set(value) { if (field != value) { field = value; onSizeChanged(width, height, width, height); invalidate() } }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var knobX = 0f
    private var knobY = 0f
    private var spring: ValueAnimator? = null
    private var atEdge = false

    init { contentDescription = "Movement joystick" }

    private fun alpha(color: Int, a: Int) = (color and 0x00FFFFFF) or (a shl 24)

    private var baseShader: Shader? = null
    private var glowShader: Shader? = null
    private var knobShader: Shader? = null

    private val radius get() = min(width, height) / 2f * 0.96f

    // Gradients are built once per size; the knob's are centred on the origin and moved with the canvas.
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val r = radius.coerceAtLeast(1f)
        val kr = r * 0.36f
        baseShader = RadialGradient(w / 2f, h / 2f - r * 0.4f, r * 1.5f, intArrayOf(alpha(palette.surface, 0xD0), alpha(palette.bg, 0xD0)), null, Shader.TileMode.CLAMP)
        glowShader = RadialGradient(0f, 0f, kr * 1.7f, intArrayOf(alpha(palette.accent, 0x60), alpha(palette.accent, 0)), floatArrayOf(0.5f, 1f), Shader.TileMode.CLAMP)
        knobShader = LinearGradient(0f, -kr, 0f, kr, palette.accentLight, palette.accentDeep, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val r = radius
        paint.shader = baseShader
        paint.style = Paint.Style.FILL
        canvas.drawCircle(cx, cy, r, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.018f
        paint.color = alpha(palette.accentLight, 0x66)
        canvas.drawCircle(cx, cy, r, paint)
        paint.color = alpha(palette.ink, 0x22)
        canvas.drawCircle(cx, cy, r * 0.62f, paint)

        // Direction chevrons
        paint.color = alpha(palette.accentLight, 0x99)
        paint.strokeWidth = r * 0.035f
        paint.strokeCap = Paint.Cap.ROUND
        val s = r * 0.07f
        for (i in 0..3) {
            canvas.save()
            canvas.rotate(i * 90f, cx, cy)
            canvas.drawLine(cx - s, cy - r * 0.78f, cx, cy - r * 0.78f - s, paint)
            canvas.drawLine(cx, cy - r * 0.78f - s, cx + s, cy - r * 0.78f, paint)
            canvas.restore()
        }

        val kr = r * 0.36f
        canvas.save()
        canvas.translate(cx + knobX * r * 0.6f, cy - knobY * r * 0.6f)
        paint.style = Paint.Style.FILL
        paint.shader = glowShader
        canvas.drawCircle(0f, 0f, kr * 1.7f, paint)
        paint.shader = knobShader
        canvas.drawCircle(0f, 0f, kr, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = r * 0.012f
        paint.color = 0x80FFFFFF.toInt()
        canvas.drawCircle(0f, 0f, kr, paint)
        canvas.restore()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                spring?.cancel()
                val r = min(width, height) / 2f * 0.6f
                var x = (event.x - width / 2f) / r
                var y = (height / 2f - event.y) / r
                val m = hypot(x, y)
                if (m > 1f) { x /= m; y /= m }
                if (haptics && m >= 1f && !atEdge) performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                atEdge = m >= 1f
                move(x, y)
                onMove(x, y)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                onMove(0f, 0f)
                if (!springy) { move(0f, 0f); return true }
                val sx = knobX
                val sy = knobY
                spring = ValueAnimator.ofFloat(1f, 0f).apply {
                    duration = 280
                    interpolator = OvershootInterpolator(2f)
                    addUpdateListener { a -> val k = a.animatedValue as Float; move(sx * k, sy * k) }
                    start()
                }
            }
        }
        return true
    }

    private fun move(x: Float, y: Float) { knobX = x; knobY = y; invalidate() }

    override fun onDetachedFromWindow() {
        spring?.cancel()
        onMove(0f, 0f)
        super.onDetachedFromWindow()
    }
}
