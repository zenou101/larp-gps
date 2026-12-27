package com.larpgps.app.sim

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.provider.Settings.canDrawOverlays
import android.view.*
import android.widget.LinearLayout
import android.widget.TextView
import com.larpgps.app.core.Stick
import com.larpgps.app.data.ErrorLog
import com.larpgps.app.data.Settings
import com.larpgps.app.data.ThemeId
import com.larpgps.app.data.Themes
import com.larpgps.app.larp
import kotlin.math.abs
import kotlin.math.roundToInt

/** The floating control. Its window is exactly as big as what it draws, so other touches pass through. */
class OverlayJoystick(private val context: Context) {
    private val windows = context.getSystemService(WindowManager::class.java)
    private var root: LinearLayout? = null
    private var params: WindowManager.LayoutParams? = null
    private var builtFor = ""
    private var palette = Themes.palette(ThemeId.AMETHYST, 0, true)
    private var speedLabel: TextView? = null
    private var pauseButton: TextView? = null
    private var stopButton: TextView? = null

    private val density get() = context.resources.displayMetrics.density
    private fun px(dp: Float) = (dp * density).roundToInt()

    fun sync(state: SimState, config: Settings) {
        if (!config.overlayEnabled || !state.running || !canDrawOverlays(context) || context.larp.appVisible) return remove()
        val key = "${config.overlayCollapsed}|${config.overlayControls}|${config.overlaySize}|${config.palette}|${context.resources.displayMetrics.widthPixels}"
        palette = config.palette
        if (key != builtFor) { remove(); build(config); builtFor = if (root != null) key else "" }
        root?.alpha = config.overlayOpacity.coerceIn(0.3f, 1f)
        speedLabel?.text = config.unit.format(state.speedMps)
        pauseButton?.text = if (state.status == Status.PAUSED) "Resume" else "Pause"
        stopButton?.text = if (state.travelling) "Stop here" else "Stop"
    }

    fun remove() {
        val view = root ?: return
        root = null
        builtFor = ""
        context.larp.simulator.stick = Stick()
        runCatching { windows.removeView(view) }
    }

    private fun pill(color: Int, radius: Float) = GradientDrawable().apply {
        setColor(color); cornerRadius = radius; setStroke(px(1f), (palette.accentLight and 0x00FFFFFF) or (0x6E shl 24))
    }

    private fun button(text: String, description: String, onClick: () -> Unit) = TextView(context).apply {
        this.text = text
        contentDescription = description
        setTextColor(palette.ink)
        textSize = 13f
        gravity = Gravity.CENTER
        minWidth = px(44f)
        minHeight = px(40f)
        setPadding(px(10f), 0, px(10f), 0)
        background = pill((palette.surface and 0x00FFFFFF) or (0xE6 shl 24), px(20f).toFloat())
        setOnClickListener { onClick() }
    }

    private fun row(vararg views: View) = LinearLayout(context).apply {
        gravity = Gravity.CENTER
        views.forEach { addView(it, LinearLayout.LayoutParams(-2, -2).apply { setMargins(px(2f), px(2f), px(2f), px(2f)) }) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun drag(handle: View, onTap: () -> Unit = {}) {
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        handle.setOnTouchListener { _, e ->
            val p = params ?: return@setOnTouchListener false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = p.x; startY = p.y; moved = false }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (abs(dx) + abs(dy) > px(6f)) moved = true
                    if (moved) {
                        val screen = context.resources.displayMetrics
                        val view = root ?: return@setOnTouchListener true
                        p.x = (startX + dx.toInt()).coerceIn(0, (screen.widthPixels - view.width).coerceAtLeast(0))
                        p.y = (startY + dy.toInt()).coerceIn(0, (screen.heightPixels - view.height - px(96f)).coerceAtLeast(0))
                        runCatching { windows.updateViewLayout(view, p) }
                    }
                }
                MotionEvent.ACTION_UP -> if (moved) context.larp.settings.update { it.copy(overlayX = p.x, overlayY = p.y) } else onTap()
            }
            true
        }
    }

    private fun build(config: Settings) {
        val app = context.larp
        val box = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        speedLabel = null
        pauseButton = null
        stopButton = null
        if (config.overlayCollapsed) {
            val bubble = button("◎", "Expand floating joystick") {}.apply { textSize = 22f; minWidth = px(52f); minHeight = px(52f) }
            drag(bubble) { app.settings.update { it.copy(overlayCollapsed = false) } }
            box.addView(bubble)
        } else {
            val handle = button("⠿ Larp GPS", "Drag floating joystick") {}
            drag(handle)
            box.addView(row(
                handle,
                button("–", "Collapse floating joystick") { app.settings.update { it.copy(overlayCollapsed = true) } },
                button("✕", "Hide floating joystick") { app.settings.update { it.copy(overlayEnabled = false) } },
            ))
            val stick = JoystickView(context).apply {
                haptics = config.haptics
                springy = !config.reducedMotion
                palette = config.palette
                onMove = { x, y -> app.simulator.stick = Stick(x.toDouble(), y.toDouble()) }
            }
            box.addView(stick, LinearLayout.LayoutParams(px(config.overlaySize), px(config.overlaySize)))
            if (config.overlayControls) {
                fun change(factor: Double) {
                    app.simulator.setSpeed(app.simulator.state.value.speedMps * factor)
                    app.settings.update { it.copy(speedMps = app.simulator.state.value.speedMps) }
                    speedLabel?.text = app.settings.value.unit.format(app.settings.value.speedMps)
                }
                val label = button("", "Current speed") {}
                speedLabel = label
                box.addView(row(button("−", "Slower") { change(0.8) }, label, button("+", "Faster") { change(1.25) }))
                val pause = button("Pause", "Pause or resume") {
                    if (app.simulator.state.value.status == Status.PAUSED) app.simulator.resume() else app.simulator.pause()
                }
                pauseButton = pause
                val stop = button("Stop", "Stop") { app.simulator.stopHere() }.apply { setTextColor(0xFFF87171.toInt()) }
                stopButton = stop
                box.addView(row(pause, stop))
            }
        }
        val layout = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT,
        ).apply { gravity = Gravity.TOP or Gravity.START; x = config.overlayX; y = config.overlayY }
        // Saved in one orientation, the position can be off screen in the other.
        val screen = context.resources.displayMetrics
        box.measure(View.MeasureSpec.UNSPECIFIED, View.MeasureSpec.UNSPECIFIED)
        layout.x = layout.x.coerceIn(0, (screen.widthPixels - box.measuredWidth).coerceAtLeast(0))
        layout.y = layout.y.coerceIn(0, (screen.heightPixels - box.measuredHeight - px(96f)).coerceAtLeast(0))
        try {
            windows.addView(box, layout)
            root = box
            params = layout
        } catch (e: Exception) {
            ErrorLog.add("Floating joystick", e)
        }
    }
}
