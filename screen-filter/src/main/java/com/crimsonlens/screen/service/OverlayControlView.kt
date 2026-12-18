package com.crimsonlens.screen.service

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Floating control pill shown in its own small overlay window while the filter is running.
 *
 * Built from plain Android views (no ComposeView) so it can live in a service window without
 * extra lifecycle machinery. The window itself is WRAP_CONTENT, so touches outside the pill
 * still reach the applications underneath. The pill can be dragged anywhere on the screen and
 * collapsed into a tiny dot.
 */
class OverlayControlView(
    context: Context,
    private val listener: Listener
) : FrameLayout(context) {

    interface Listener {
        fun onPauseToggle()
        fun onStop()
        fun onPresetCycle()
        fun onOpenApp()
        fun onCollapsedChange(collapsed: Boolean)
        fun onDragBy(dx: Int, dy: Int)
        fun onDragEnd()
    }

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

    private val expanded: LinearLayout
    private val collapsedView: TextView
    private val pauseButton: TextView
    private val presetButton: TextView
    private val appButton: TextView
    private val stopButton: TextView
    private val collapseButton: TextView
    private val fpsView: TextView

    private var collapsed = false
    private var paused = false
    private var presetName: String? = null
    private var fps = 0
    private var showPerformance = false

    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f
    private var dragging = false

    init {
        setBackgroundColor(Color.TRANSPARENT)
        clipChildren = false

        expanded = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedBg(22f, 0xCC141518.toInt(), 1f, 0x33FFFFFF)
            setPadding(dp(5f), dp(4f), dp(5f), dp(4f))
        }

        fpsView = TextView(context).apply {
            textSize = 10f
            setTextColor(0xB3FFFFFF.toInt())
            typeface = Typeface.MONOSPACE
            gravity = Gravity.CENTER
            includeFontPadding = false
            setPadding(dp(4f), 0, dp(4f), 0)
            visibility = View.GONE
        }

        pauseButton = iconButton("Ⅱ", "暂停滤镜") { listener.onPauseToggle() }

        presetButton = TextView(context).apply {
            textSize = 12f
            setTextColor(0xFFECEEF1.toInt())
            gravity = Gravity.CENTER
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = dp(88f)
            minWidth = dp(44f)
            includeFontPadding = false
            setPadding(dp(9f), 0, dp(9f), 0)
            background = roundedBg(14f, 0x1FFFFFFF, 1f, 0x24FFFFFF)
            isClickable = true
            isFocusable = false
            contentDescription = "切换预设"
            setOnClickListener { listener.onPresetCycle() }
        }

        appButton = iconButton("↗", "打开赤曜屏幕滤镜") { listener.onOpenApp() }

        stopButton = iconButton(
            "■",
            "停止滤镜",
            textColor = 0xFFFF5A5F.toInt(),
            shapeColor = 0x26FF5A5F
        ) { listener.onStop() }

        collapseButton = TextView(context).apply {
            text = "▾"
            textSize = 14f
            setTextColor(0xB3FFFFFF.toInt())
            gravity = Gravity.CENTER
            includeFontPadding = false
            isClickable = true
            isFocusable = false
            contentDescription = "收起控制条"
            setOnClickListener { applyCollapsed(true, notify = true) }
            layoutParams = LinearLayout.LayoutParams(dp(24f), dp(36f))
        }

        expanded.addView(
            fpsView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        expanded.addView(
            pauseButton,
            LinearLayout.LayoutParams(dp(36f), dp(36f)).apply {
                marginStart = dp(2f)
                marginEnd = dp(2f)
            }
        )
        expanded.addView(
            presetButton,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32f)).apply {
                marginStart = dp(2f)
                marginEnd = dp(2f)
            }
        )
        expanded.addView(
            appButton,
            LinearLayout.LayoutParams(dp(34f), dp(36f)).apply {
                marginStart = dp(2f)
                marginEnd = dp(2f)
            }
        )
        expanded.addView(
            stopButton,
            LinearLayout.LayoutParams(dp(36f), dp(36f)).apply {
                marginStart = dp(2f)
                marginEnd = dp(2f)
            }
        )
        expanded.addView(collapseButton)

        collapsedView = TextView(context).apply {
            text = "●"
            textSize = 12f
            setTextColor(0xFFC4232F.toInt())
            gravity = Gravity.CENTER
            includeFontPadding = false
            background = roundedBg(16f, 0xCC141518.toInt(), 1f, 0x66FFFFFF)
            isClickable = true
            isFocusable = false
            contentDescription = "展开滤镜控制条"
            setOnClickListener { applyCollapsed(false, notify = true) }
            layoutParams = LayoutParams(dp(32f), dp(32f))
        }

        addView(
            expanded,
            LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        addView(collapsedView)
        collapsedView.visibility = View.GONE

        refreshTexts()
    }

    // ---------------------------------------------------------------------------------------
    // State setters (call on the main thread)
    // ---------------------------------------------------------------------------------------

    fun setCollapsed(value: Boolean) {
        if (collapsed == value) return
        collapsed = value
        expanded.visibility = if (value) View.GONE else View.VISIBLE
        collapsedView.visibility = if (value) View.VISIBLE else View.GONE
    }

    fun isCollapsed(): Boolean = collapsed

    fun setPaused(value: Boolean) {
        if (paused == value) return
        paused = value
        refreshTexts()
    }

    fun setPresetName(name: String?) {
        if (presetName == name) return
        presetName = name
        refreshTexts()
    }

    fun setFps(value: Int, show: Boolean) {
        if (fps == value && showPerformance == show) return
        fps = value
        showPerformance = show
        refreshTexts()
    }

    // ---------------------------------------------------------------------------------------
    // Touch handling: drag anywhere on the pill, let clicks on buttons go through
    // ---------------------------------------------------------------------------------------

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                lastRawX = ev.rawX
                lastRawY = ev.rawY
                dragging = false
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                        dragging = true
                        lastRawX = ev.rawX
                        lastRawY = ev.rawY
                        return true
                    }
                } else {
                    return true
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downRawX = ev.rawX
                downRawY = ev.rawY
                lastRawX = ev.rawX
                lastRawY = ev.rawY
                dragging = false
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) {
                    val totalDx = ev.rawX - downRawX
                    val totalDy = ev.rawY - downRawY
                    if (abs(totalDx) > touchSlop || abs(totalDy) > touchSlop) {
                        dragging = true
                        lastRawX = ev.rawX
                        lastRawY = ev.rawY
                    }
                    return true
                }
                val dx = (ev.rawX - lastRawX).roundToInt()
                val dy = (ev.rawY - lastRawY).roundToInt()
                lastRawX = ev.rawX
                lastRawY = ev.rawY
                if (dx != 0 || dy != 0) {
                    listener.onDragBy(dx, dy)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                if (dragging) {
                    listener.onDragEnd()
                }
                dragging = false
                return true
            }
        }
        return super.onTouchEvent(ev)
    }

    // ---------------------------------------------------------------------------------------
    // Internals
    // ---------------------------------------------------------------------------------------

    private fun applyCollapsed(value: Boolean, notify: Boolean) {
        collapsed = value
        expanded.visibility = if (value) View.GONE else View.VISIBLE
        collapsedView.visibility = if (value) View.VISIBLE else View.GONE
        if (notify) listener.onCollapsedChange(value)
    }

    private fun refreshTexts() {
        pauseButton.text = if (paused) "▶" else "Ⅱ"
        pauseButton.contentDescription = if (paused) "恢复滤镜" else "暂停滤镜"
        presetButton.text = shortName(presetName)
        fpsView.text = "${fps}fps"
        fpsView.visibility = if (showPerformance) View.VISIBLE else View.GONE
    }

    private fun shortName(name: String?): String {
        val raw = name?.trim().orEmpty()
        if (raw.isEmpty()) return "预设"
        val primary = raw.substringBefore("/").trim().ifEmpty { raw }
        return if (primary.length > 6) primary.take(5) + "…" else primary
    }

    private fun iconButton(
        glyph: String,
        description: String,
        textColor: Int = 0xFFECEEF1.toInt(),
        shapeColor: Int = 0x1FFFFFFF,
        onClick: () -> Unit
    ): TextView {
        return TextView(context).apply {
            text = glyph
            textSize = 15f
            setTextColor(textColor)
            gravity = Gravity.CENTER
            includeFontPadding = false
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            background = roundedBg(18f, shapeColor, 1f, 0x26FFFFFF)
            isClickable = true
            isFocusable = false
            contentDescription = description
            setOnClickListener { onClick() }
        }
    }

    private fun roundedBg(radiusDp: Float, fill: Int, strokeDp: Float, stroke: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
            setStroke(dp(strokeDp).coerceAtLeast(1), stroke)
        }
    }

    private fun dp(value: Float): Int = (value * density + 0.5f).toInt()
}
