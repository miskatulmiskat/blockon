package com.miskatul.blockon

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import kotlin.math.abs
import kotlin.math.max
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Locale

object Ui {
    // Premium dark design system (v1.3.0). Accent/theme/font remain
    // user-customizable in Settings; stored v1.2 choices are preserved.
    var BG = Color.parseColor("#080808")
    var CARD = Color.parseColor("#171717")
    var TILE = Color.parseColor("#202020")
    var ELEVATED = Color.parseColor("#262626")
    var ORANGE = Color.parseColor("#FF922E")
    var DEEP_ORANGE = Color.parseColor("#F47719")
    var PEACH = Color.parseColor("#FFB36F")
    var ACCENT_LIGHT = Color.parseColor("#FFB36F")
    var ACCENT_DARK = Color.parseColor("#F47719")
    val BORDER = Color.parseColor("#303030")
    val SUCCESS = Color.parseColor("#55C878")
    val WARNING = Color.parseColor("#E9A23B")
    val ERROR = Color.parseColor("#E65F5F")

    fun applyTheme(c: Context) {
        when (Prefs.themeName(c)) {
            "Pure black" -> { BG = Color.parseColor("#000000"); CARD = Color.parseColor("#101010"); TILE = Color.parseColor("#181818"); ELEVATED = Color.parseColor("#1F1F1F") }
            "Deep brown" -> { BG = Color.parseColor("#0D0703"); CARD = Color.parseColor("#1C120A"); TILE = Color.parseColor("#261910"); ELEVATED = Color.parseColor("#302015") }
            // "Warm dark" (the v1.2 stored value) is now the premium palette.
            else -> { BG = Color.parseColor("#080808"); CARD = Color.parseColor("#171717"); TILE = Color.parseColor("#202020"); ELEVATED = Color.parseColor("#262626") }
        }
        try { ORANGE = Color.parseColor(Prefs.accent(c)) } catch (_: Exception) { }
        ACCENT_LIGHT = lighten(ORANGE, 0.22f)
        ACCENT_DARK = lighten(ORANGE, -0.14f)
        PEACH = lighten(ORANGE, 0.34f)
    }

    private fun lighten(color: Int, amount: Float): Int {
        val r = Color.red(color); val g = Color.green(color); val b = Color.blue(color)
        fun mix(v: Int) = if (amount >= 0) (v + (255 - v) * amount).toInt() else (v * (1 + amount)).toInt()
        return Color.rgb(mix(r).coerceIn(0, 255), mix(g).coerceIn(0, 255), mix(b).coerceIn(0, 255))
    }

    fun font(c: Context): Typeface = when (Prefs.fontName(c)) {
        "Serif" -> Typeface.SERIF
        "Mono" -> Typeface.MONOSPACE
        "Condensed" -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        else -> Typeface.SANS_SERIF
    }
    val CREAM = Color.parseColor("#FFF2E8")
    val MUTED = Color.parseColor("#AAA39D")
    val DARK_TEXT = Color.parseColor("#1A0E02")
    val RED = Color.parseColor("#E65F5F")

    fun dp(c: Context, v: Int): Int = (v * c.resources.displayMetrics.density).toInt()

    fun rounded(color: Int, radiusDp: Int, c: Context): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(c, radiusDp).toFloat()
            setStroke(dp(c, 1), BORDER)
        }

    /** Subtle press feedback: scale down while touched, restore on release. */
    fun pressFeedback(v: View) {
        v.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
            }
            false
        }
    }

    fun orangeGradient(radiusDp: Int, c: Context): GradientDrawable =
        GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            intArrayOf(ACCENT_LIGHT, ACCENT_DARK)
        ).apply { cornerRadius = dp(c, radiusDp).toFloat() }

    fun text(c: Context, s: String, size: Float, color: Int = CREAM, bold: Boolean = false): TextView =
        TextView(c).apply {
            text = s
            textSize = size
            setTextColor(color)
            typeface = if (bold) Typeface.create(font(c), Typeface.BOLD) else font(c)
        }

    fun card(c: Context, color: Int = CARD, radius: Int = 24): LinearLayout =
        LinearLayout(c).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(color, radius, c)
            val pad = dp(c, 20)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(c, 14) }
        }

    fun pillButton(c: Context, label: String, filled: Boolean, onClick: () -> Unit): TextView =
        TextView(c).apply {
            text = label
            textSize = 15f
            gravity = Gravity.CENTER
            typeface = Typeface.create(font(c), Typeface.BOLD)
            setTextColor(if (filled) DARK_TEXT else CREAM)
            background = if (filled) orangeGradient(999, c) else rounded(TILE, 999, c)
            val px = dp(c, 18); val py = dp(c, 13)
            setPadding(px, py, px, py)
            minHeight = dp(c, 48)
            isClickable = true
            pressFeedback(this)
            setOnClickListener {
                if (Prefs.hapticsOn(c)) performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
        }

    fun bigButton(c: Context, label: String, onClick: () -> Unit): TextView =
        TextView(c).apply {
            text = label
            textSize = 17f
            gravity = Gravity.CENTER
            letterSpacing = 0.08f
            typeface = Typeface.create(font(c), Typeface.BOLD)
            setTextColor(DARK_TEXT)
            background = orangeGradient(999, c)
            setPadding(dp(c, 20), dp(c, 18), dp(c, 20), dp(c, 18))
            minHeight = dp(c, 56)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(c, 14) }
            isClickable = true
            pressFeedback(this)
            setOnClickListener {
                if (Prefs.hapticsOn(c)) performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                onClick()
            }
        }

    fun spacer(c: Context, h: Int): View = View(c).apply {
        layoutParams = LinearLayout.LayoutParams(1, dp(c, h))
    }

    fun fmtDuration(ms: Long): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        val h = totalSec / 3600
        val m = (totalSec % 3600) / 60
        val s = totalSec % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    fun fmtMinutes(min: Long): String = when {
        min < 60 -> "${min}m"
        min % 60 == 0L -> "${min / 60}h"
        else -> "${min / 60}h ${min % 60}m"
    }

    fun fmtClockTime(ts: Long): String =
        SimpleDateFormat("h:mm a", Locale.US).format(ts)

    fun fmtClockMin(min: Int): String {
        val h24 = min / 60; val m = min % 60
        val ampm = if (h24 < 12) "AM" else "PM"
        val h = when { h24 == 0 -> 12; h24 > 12 -> h24 - 12; else -> h24 }
        return String.format(Locale.US, "%d:%02d %s", h, m, ampm)
    }
}

/** Circular countdown ring for the lock screen. fraction 1 = full time left. */
class RingView(c: Context) : View(c) {
    var fraction: Float = 1f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Ui.TILE
    }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        color = Ui.ORANGE
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val stroke = Ui.dp(context, 10).toFloat()
        track.strokeWidth = stroke
        arc.strokeWidth = stroke
        val inset = stroke / 2 + Ui.dp(context, 4)
        val rect = RectF(inset, inset, width - inset, height - inset)
        track.color = Ui.TILE
        arc.color = Ui.ORANGE
        canvas.drawArc(rect, 0f, 360f, false, track)
        canvas.drawArc(rect, -90f, 360f * fraction, false, arc)
    }
}


/**
 * A tree that grows slowly with session progress.
 * growth 0 = seed/sprout, 1 = full tree. Drawn with simple shapes.
 */
class TreeView(c: Context) : View(c) {
    var growth: Float = 0f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }

    private val trunkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#8A5A33") }
    private val leafPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#4CAF50") }
    private val leafDark = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#2E7D32") }
    private val groundPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#5D4037"); style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val groundY = height * 0.92f
        // ground mound
        canvas.drawOval(RectF(cx - width * 0.34f, groundY - height * 0.05f, cx + width * 0.34f, groundY + height * 0.06f), groundPaint)
        val g = growth
        // trunk grows from a sprout stem to a full trunk
        val trunkH = height * (0.10f + 0.34f * g)
        val trunkW = width * (0.025f + 0.045f * g)
        val trunkTop = groundY - trunkH
        canvas.drawRoundRect(
            RectF(cx - trunkW / 2, trunkTop, cx + trunkW / 2, groundY),
            trunkW / 2, trunkW / 2, trunkPaint
        )
        if (g < 0.08f) {
            // sprout: two small leaves
            val r = width * 0.07f
            canvas.drawCircle(cx - r * 0.8f, trunkTop - r * 0.4f, r, leafPaint)
            canvas.drawCircle(cx + r * 0.8f, trunkTop - r * 0.7f, r, leafDark)
            return
        }
        // canopy: circles appear and grow with progress
        val canopyR = width * (0.10f + 0.24f * g)
        val canopyY = trunkTop - canopyR * 0.55f
        val blobs = listOf(
            Triple(0f, -0.55f, 1.0f),
            Triple(-0.75f, 0.05f, 0.78f),
            Triple(0.75f, 0.05f, 0.78f),
            Triple(-0.42f, -0.75f, 0.66f),
            Triple(0.42f, -0.75f, 0.66f),
            Triple(0f, 0.18f, 0.85f)
        )
        val visible = (1 + (g * (blobs.size - 1)).toInt()).coerceIn(1, blobs.size)
        for (i in 0 until visible) {
            val (dx, dy, scale) = blobs[i]
            val r = canopyR * scale * (0.55f + 0.45f * g)
            canvas.drawCircle(cx + dx * canopyR, canopyY + dy * canopyR, r, if (i % 2 == 0) leafPaint else leafDark)
        }
        // fruit dots near the end
        if (g > 0.75f) {
            val fruit = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ui.ORANGE }
            val fr = width * 0.022f
            canvas.drawCircle(cx - canopyR * 0.5f, canopyY - canopyR * 0.3f, fr, fruit)
            canvas.drawCircle(cx + canopyR * 0.45f, canopyY + canopyR * 0.1f, fr, fruit)
            canvas.drawCircle(cx + canopyR * 0.1f, canopyY - canopyR * 0.85f, fr, fruit)
        }
    }
}

/**
 * Signature BlockOn vertical drag-to-set timer.
 * Drag UP = more time, drag DOWN = less time. The scale follows the
 * selected value; major ticks every 15 min, minor every 5 min.
 * Snaps to 5-minute steps (1-minute with slow precise drags near the
 * handle is handled by the +/- controls in the sheet). Faster drags
 * move faster. Accessible: TalkBack scroll actions + range info,
 * and the sheet always shows +/- alternatives.
 */
class VerticalTimerView(c: Context) : View(c) {
    var minutes: Int = 45
        private set
    var minMinutes: Int = 5
    var maxMinutes: Int = 480
    var onChange: ((Int) -> Unit)? = null

    private var lastY = 0f
    private var lastTime = 0L
    private var accumPx = 0f
    private var dragging = false

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.LEFT }
    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val handleRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    init {
        isFocusable = true
        contentDescription = "Duration selector. Drag up for more time, drag down for less time."
    }

    fun setMinutes(v: Int, notify: Boolean = true) {
        val snapped = (v.coerceIn(minMinutes, maxMinutes) / 5 * 5).coerceAtLeast(minMinutes)
        if (snapped != minutes) {
            minutes = snapped
            contentDescription = "Selected duration ${Ui.fmtMinutes(minutes.toLong())}. Drag up for more time, drag down for less time."
            invalidate()
            if (notify) onChange?.invoke(minutes)
        } else invalidate()
    }

    fun setExact(v: Int) {
        minutes = v.coerceIn(1, maxMinutes)
        invalidate()
    }

    /** Exact +/- adjustment (1-minute precision, bypasses 5-min snap). */
    fun adjustExact(delta: Int) {
        val v = (minutes + delta).coerceIn(1, maxMinutes)
        if (v != minutes) {
            minutes = v
            contentDescription = "Selected duration ${Ui.fmtMinutes(minutes.toLong())}"
            invalidate()
            onChange?.invoke(minutes)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = true
                lastY = event.y
                lastTime = event.eventTime
                accumPx = 0f
                parent?.requestDisallowInterceptTouchEvent(true)
                invalidate()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return true
                val dy = lastY - event.y // up = positive = more time
                val dt = max(1L, event.eventTime - lastTime)
                val speed = abs(dy) / dt.toFloat() // px per ms
                // Faster drag = faster adjustment.
                val gain = when {
                    speed > 1.6f -> 2.6f
                    speed > 0.9f -> 1.7f
                    speed > 0.45f -> 1.15f
                    else -> 0.8f
                }
                accumPx += dy * gain
                val pxPerStep = Ui.dp(context, 14).toFloat() // 14dp drag = 5 min
                val steps = (accumPx / pxPerStep).toInt()
                if (steps != 0) {
                    accumPx -= steps * pxPerStep
                    val before = minutes
                    setMinutes(minutes + steps * 5)
                    if (minutes != before && Prefs.hapticsOn(context)) {
                        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    }
                }
                lastY = event.y
                lastTime = event.eventTime
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                parent?.requestDisallowInterceptTouchEvent(false)
                performClick()
                invalidate()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = "android.widget.SeekBar"
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_FORWARD)
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_BACKWARD)
        try {
            info.rangeInfo = AccessibilityNodeInfo.RangeInfo.obtain(
                AccessibilityNodeInfo.RangeInfo.RANGE_TYPE_INT,
                minMinutes.toFloat(), maxMinutes.toFloat(), minutes.toFloat()
            )
        } catch (_: Exception) { }
    }

    override fun performAccessibilityAction(action: Int, arguments: android.os.Bundle?): Boolean {
        return when (action) {
            AccessibilityNodeInfo.ACTION_SCROLL_FORWARD -> { setMinutes(minutes + 5); true }
            AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD -> { setMinutes(minutes - 5); true }
            else -> super.performAccessibilityAction(action, arguments)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width * 0.42f
        val top = Ui.dp(context, 26).toFloat()
        val bottom = (height - Ui.dp(context, 26)).toFloat()
        val midY = (top + bottom) / 2f
        val trackW = Ui.dp(context, 10).toFloat()

        // Track
        trackPaint.color = Ui.TILE
        canvas.drawRoundRect(RectF(cx - trackW / 2, top, cx + trackW / 2, bottom), trackW / 2, trackW / 2, trackPaint)

        // Dynamic scale: visible window follows selected value.
        // 15 min major spacing in px; window shows about +/- 45 min.
        val pxPerMin = (bottom - top) / 105f
        val firstMajor = ((minutes - 60) / 15) * 15
        labelPaint.typeface = Typeface.create(Ui.font(context), Typeface.BOLD)
        labelPaint.textSize = Ui.dp(context, 13).toFloat()
        var v = firstMajor
        while (v <= minutes + 60) {
            if (v in 0..maxMinutes) {
                val y = midY - (v - minutes) * pxPerMin
                if (y in top - 4..bottom + 4) {
                    val selected = v == minutes
                    tickPaint.color = if (selected) Ui.ORANGE else Ui.BORDER
                    tickPaint.strokeWidth = Ui.dp(context, if (selected) 3 else 2).toFloat()
                    val len = Ui.dp(context, if (selected) 34 else 22).toFloat()
                    canvas.drawLine(cx + trackW, y, cx + trackW + len, y, tickPaint)
                    labelPaint.color = if (selected) Ui.ORANGE else Ui.MUTED
                    val label = when {
                        v == 0 -> "0"
                        v % 60 == 0 -> "${v / 60} h"
                        else -> "$v min"
                    }
                    canvas.drawText(label, cx + trackW + len + Ui.dp(context, 10), y + labelPaint.textSize / 3, labelPaint)
                }
            }
            v += 15
        }
        // Minor ticks every 5 min
        var m = ((minutes - 55) / 5) * 5
        while (m <= minutes + 55) {
            if (m % 15 != 0 && m in 0..maxMinutes) {
                val y = midY - (m - minutes) * pxPerMin
                if (y in top..bottom) {
                    tickPaint.color = Ui.BORDER
                    tickPaint.strokeWidth = Ui.dp(context, 1).toFloat()
                    canvas.drawLine(cx + trackW, y, cx + trackW + Ui.dp(context, 12), y, tickPaint)
                }
            }
            m += 5
        }

        // Orange selected region: from handle down to bottom of track.
        trackPaint.color = Ui.ORANGE
        canvas.drawRoundRect(RectF(cx - trackW / 2, midY, cx + trackW / 2, bottom), trackW / 2, trackW / 2, trackPaint)

        // Handle
        val r = Ui.dp(context, if (dragging) 30 else 27).toFloat()
        handlePaint.color = Ui.ORANGE
        canvas.drawCircle(cx, midY, r, handlePaint)
        handleRing.color = Ui.CREAM
        handleRing.strokeWidth = Ui.dp(context, 3).toFloat()
        canvas.drawCircle(cx, midY, r - Ui.dp(context, 4), handleRing)
        // Up/down chevrons inside handle
        tickPaint.color = Ui.DARK_TEXT
        tickPaint.strokeWidth = Ui.dp(context, 3).toFloat()
        val cw = Ui.dp(context, 9).toFloat()
        val ch = Ui.dp(context, 6).toFloat()
        val gap = Ui.dp(context, 7).toFloat()
        canvas.drawLine(cx - cw, midY - gap + ch, cx, midY - gap, tickPaint)
        canvas.drawLine(cx, midY - gap, cx + cw, midY - gap + ch, tickPaint)
        canvas.drawLine(cx - cw, midY + gap - ch, cx, midY + gap, tickPaint)
        canvas.drawLine(cx, midY + gap, cx + cw, midY + gap - ch, tickPaint)
    }
}

/** Premium rounded bar chart; tap a bar to select it. Real values only. */
class BarChartView(c: Context) : View(c) {
    var values: List<Long> = emptyList()
    var labels: List<String> = emptyList()
    var selectedIndex: Int = -1
    var onSelect: ((Int) -> Unit)? = null

    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }

    init { contentDescription = "Focus chart. Tap a bar to see its value." }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN && values.isNotEmpty()) {
            val slot = width.toFloat() / values.size
            val idx = (event.x / slot).toInt().coerceIn(0, values.lastIndex)
            selectedIndex = idx
            if (Prefs.hapticsOn(context)) performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
            invalidate()
            onSelect?.invoke(idx)
            performClick()
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (values.isEmpty()) return
        val labelH = Ui.dp(context, 24).toFloat()
        val chartH = height - labelH
        val maxVal = max(1L, values.max())
        gridPaint.color = Ui.BORDER
        for (i in 0..3) {
            val y = chartH * i / 3f
            canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
        }
        val slot = width.toFloat() / values.size
        val barW = (slot * 0.52f).coerceAtMost(Ui.dp(context, 38).toFloat())
        labelPaint.textSize = Ui.dp(context, 12).toFloat()
        labelPaint.typeface = Ui.font(context)
        values.forEachIndexed { i, value ->
            val cx = slot * i + slot / 2
            val h = max(Ui.dp(context, 6).toFloat(), chartH * (value.toFloat() / maxVal))
            barPaint.color = when {
                i == selectedIndex -> Ui.ORANGE
                value == 0L -> Ui.TILE
                else -> Ui.ELEVATED
            }
            val r = barW / 2
            canvas.drawRoundRect(RectF(cx - barW / 2, chartH - h, cx + barW / 2, chartH), r, r, barPaint)
            if (i < labels.size) {
                labelPaint.color = if (i == selectedIndex) Ui.ORANGE else Ui.MUTED
                canvas.drawText(labels[i], cx, (height - Ui.dp(context, 6)).toFloat(), labelPaint)
            }
        }
    }
}
