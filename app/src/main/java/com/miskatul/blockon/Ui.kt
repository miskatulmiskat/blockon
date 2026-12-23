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
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Locale

object Ui {
    // Fixed identity: original dark brown + orange only (v2.0.0).
    // No dark/light toggle, no accent/theme color choices anywhere;
    // Home, Study, fullscreen and every other section share this look.
    var BG = Color.parseColor("#1D1917")
    var CARD = Color.parseColor("#322925")
    var TILE = Color.parseColor("#28221F")
    var ELEVATED = Color.parseColor("#3A2F2A")
    var CREAM = Color.parseColor("#FCEBDD") // primary text
    var MUTED = Color.parseColor("#B9A89C") // secondary text
    var PEACH = Color.parseColor("#FFB36F") // big timer / highlight text
    var BORDER = Color.parseColor("#453932")
    val ORANGE = Color.parseColor("#FF8A2A")
    val DEEP_ORANGE = Color.parseColor("#F47719")
    val ACCENT_LIGHT = Color.parseColor("#FFB36F")
    val ACCENT_DARK = Color.parseColor("#F47719")
    val SUCCESS = Color.parseColor("#55C878")
    val WARNING = Color.parseColor("#E9A23B")
    val ERROR = Color.parseColor("#E65F5F")

    /** Always the original dark brown / orange theme. */
    fun applyTheme(c: Context) {
        BG = Color.parseColor("#1D1917"); CARD = Color.parseColor("#322925")
        TILE = Color.parseColor("#28221F"); ELEVATED = Color.parseColor("#3A2F2A")
        CREAM = Color.parseColor("#FCEBDD"); MUTED = Color.parseColor("#B9A89C")
        PEACH = Color.parseColor("#FFB36F"); BORDER = Color.parseColor("#453932")
    }

    fun font(c: Context): Typeface = when (Prefs.fontName(c)) {
        "Serif" -> Typeface.SERIF
        "Mono" -> Typeface.MONOSPACE
        "Condensed" -> Typeface.create("sans-serif-condensed", Typeface.NORMAL)
        else -> Typeface.SANS_SERIF
    }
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
            textSize = size * Prefs.fontScale(c)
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
            textSize = 15f * Prefs.fontScale(c)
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
            textSize = 17f * Prefs.fontScale(c)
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

    /** Gentle entrance for empty-state / highlight cards. */
    fun entrance(v: View, delayMs: Long = 0) {
        v.alpha = 0f
        v.translationY = dp(v.context, 16).toFloat()
        v.animate().alpha(1f).translationY(0f).setStartDelay(delayMs)
            .setDuration(320)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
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
        labelPaint.textSize = Ui.dp(context, 13).toFloat()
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

/**
 * Vertical drag bar for choosing focus time (Home). Drag up = more time,
 * drag down = less. Log scale so short times are easy to hit exactly;
 * ticks labelled 15m..8h. Value snaps to 5 minutes; presets and +/-
 * on Home give exact values. Same brown/orange theme as everything else.
 */
class VerticalTimeBar(c: Context) : View(c) {
    var minutes: Int = 45
        set(v) { field = v.coerceIn(MIN_MIN, MAX_MIN); invalidate() }
    /** (minutes, finished) — finished=true on finger up. */
    var onChange: ((Int, Boolean) -> Unit)? = null

    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Ui.ORANGE }
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Ui.ORANGE }
    private val thumbCore = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = Ui.DARK_TEXT }
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.RIGHT }

    init { contentDescription = "Drag up or down to set focus time" }

    private fun fracFor(m: Int): Float =
        ((ln(m.toDouble()) - ln(MIN_MIN.toDouble())) /
            (ln(MAX_MIN.toDouble()) - ln(MIN_MIN.toDouble()))).toFloat().coerceIn(0f, 1f)

    private fun minutesFor(frac: Float): Int {
        val v = exp(ln(MIN_MIN.toDouble()) +
            frac.coerceIn(0f, 1f) * (ln(MAX_MIN.toDouble()) - ln(MIN_MIN.toDouble())))
        return ((v / 5.0).roundToInt() * 5).coerceIn(MIN_MIN, MAX_MIN)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val pad = Ui.dp(context, 18).toFloat()
        val usable = (height - pad * 2).coerceAtLeast(1f)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                val frac = 1f - ((event.y - pad) / usable).coerceIn(0f, 1f)
                val next = minutesFor(frac)
                if (next != minutes) {
                    minutes = next
                    if (Prefs.hapticsOn(context))
                        performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                    onChange?.invoke(minutes, false)
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                onChange?.invoke(minutes, true)
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val pad = Ui.dp(context, 18).toFloat()
        val top = pad
        val bottom = height - pad
        val cx = width * 0.72f
        val trackW = Ui.dp(context, 16).toFloat()
        // track
        trackPaint.color = Ui.TILE
        canvas.drawRoundRect(RectF(cx - trackW / 2, top, cx + trackW / 2, bottom),
            trackW / 2, trackW / 2, trackPaint)
        // ticks + labels
        tickPaint.color = Ui.BORDER
        tickPaint.strokeWidth = Ui.dp(context, 2).toFloat()
        labelPaint.color = Ui.MUTED
        labelPaint.textSize = Ui.dp(context, 13).toFloat()
        labelPaint.typeface = Ui.font(context)
        for (m in intArrayOf(15, 30, 45, 60, 120, 240, 480)) {
            val y = bottom - fracFor(m) * (bottom - top)
            canvas.drawLine(cx - trackW / 2 - Ui.dp(context, 7), y, cx - trackW / 2 - Ui.dp(context, 2), y, tickPaint)
            val label = if (m < 60) "${m}m" else "${m / 60}h"
            canvas.drawText(label, cx - trackW / 2 - Ui.dp(context, 10), y + Ui.dp(context, 4), labelPaint)
        }
        // filled part + thumb
        val thumbY = bottom - fracFor(minutes) * (bottom - top)
        canvas.drawRoundRect(RectF(cx - trackW / 2, thumbY, cx + trackW / 2, bottom),
            trackW / 2, trackW / 2, fillPaint)
        canvas.drawCircle(cx, thumbY, Ui.dp(context, 18).toFloat(), thumbPaint)
        canvas.drawCircle(cx, thumbY, Ui.dp(context, 7).toFloat(), thumbCore)
    }

    companion object {
        const val MIN_MIN = 5
        const val MAX_MIN = 480
    }
}


/**
 * Guided-tour highlight: dims the screen, cuts a clear rounded window
 * around the target control, and draws a pulsing orange ring with a
 * "Tap here" label. The overlay never consumes touches, so the real
 * control underneath stays fully tappable during the tour.
 */
class HighlightView(c: Context) : View(c) {
    var target: View? = null
        set(v) { field = v; visibility = if (v == null) GONE else VISIBLE; invalidate() }
    var label: String = "Tap here"

    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL; color = Color.argb(150, 0, 0, 0)
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; color = Ui.ORANGE
    }
    private val pillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL; color = Ui.ORANGE
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.DARK_TEXT; textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
    }

    init { isClickable = false; isFocusable = false; visibility = GONE }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val v = target ?: return
        if (!v.isShown || v.width == 0 || v.height == 0) return
        val targetLoc = IntArray(2); v.getLocationInWindow(targetLoc)
        val ownLoc = IntArray(2); getLocationInWindow(ownLoc)
        val pad = Ui.dp(context, 6).toFloat()
        val rect = RectF(
            targetLoc[0] - ownLoc[0] - pad, targetLoc[1] - ownLoc[1] - pad,
            targetLoc[0] - ownLoc[0] + v.width + pad,
            targetLoc[1] - ownLoc[1] + v.height + pad
        )
        val radius = Ui.dp(context, 20).toFloat()
        val path = android.graphics.Path().apply {
            fillType = android.graphics.Path.FillType.EVEN_ODD
            addRect(0f, 0f, width.toFloat(), height.toFloat(), android.graphics.Path.Direction.CW)
            addRoundRect(rect, radius, radius, android.graphics.Path.Direction.CW)
        }
        canvas.drawPath(path, dimPaint)
        // Pulsing ring so the eye lands on the control.
        val phase = (System.currentTimeMillis() % 1200L) / 1200f
        val pulse = 0.55f + 0.45f * kotlin.math.sin(phase * 2 * Math.PI).toFloat()
        ringPaint.alpha = (140 + 115 * pulse).toInt().coerceIn(0, 255)
        ringPaint.strokeWidth = Ui.dp(context, 3).toFloat() + pulse * Ui.dp(context, 2)
        canvas.drawRoundRect(rect, radius, radius, ringPaint)
        // "Tap here" pill above the target, or below if there is no room.
        labelPaint.textSize = Ui.dp(context, 13).toFloat()
        val textW = labelPaint.measureText(label)
        val pillW = textW + Ui.dp(context, 28)
        val pillH = Ui.dp(context, 30).toFloat()
        val cx = rect.centerX().coerceIn(pillW / 2 + Ui.dp(context, 8), width - pillW / 2 - Ui.dp(context, 8))
        val pillTop = if (rect.top - pillH - Ui.dp(context, 12) > 0)
            rect.top - pillH - Ui.dp(context, 12) else rect.bottom + Ui.dp(context, 12)
        val pill = RectF(cx - pillW / 2, pillTop, cx + pillW / 2, pillTop + pillH)
        canvas.drawRoundRect(pill, pillH / 2, pillH / 2, pillPaint)
        canvas.drawText(label, cx, pill.centerY() + Ui.dp(context, 5), labelPaint)
        // Keep tracking the target (scrolling, layout changes) and pulsing.
        postInvalidateDelayed(50)
    }
}
