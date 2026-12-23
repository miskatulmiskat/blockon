package com.miskatul.blockon

import android.Manifest
import android.app.Activity
import android.app.DatePickerDialog
import android.app.Dialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.content.SharedPreferences
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {

    // Bottom nav order: Home(0), Study(9), Limit(1), Routine(2), Stats(3).
    // Internal indices kept from v1.4.1 so every existing return path stays
    // correct: 4 Settings, 5 Bag edit, 6 Limit picker, 7 Pause picker,
    // 8 First-run setup, 9 Study.
    private var tab = 0
    private var returnTab = 0
    private lateinit var rootView: LinearLayout
    private lateinit var content: FrameLayout
    private lateinit var navRow: LinearLayout
    private lateinit var startBar: FrameLayout
    private lateinit var guideBar: FrameLayout
    private lateinit var highlight: HighlightView
    private val tourTargets = mutableMapOf<String, View>()
    private var tourStep = -1
    private val handler = Handler(Looper.getMainLooper())

    private var selectedMinutes = 0
    private var durationChosen = false
    private fun bn(): Boolean = Prefs.language(this) == "bn"
    private fun t(en: String, bnText: String): String = if (bn()) bnText else en
    private var pomoOn = false
    private var wasActive = false
    private var timerBig: TextView? = null
    private var homeRing: RingView? = null
    private var homeTree: TreeView? = null
    private var gateShownThisLaunch = false
    private var wellDoneShowing = false
    private var settingsUnlocked = false
    private var statsPeriod = 1 // 0 Today, 1 This Week, 2 This Month
    private var studyTimerBig: TextView? = null
    private var studyTodayText: TextView? = null

    private val ticker = object : Runnable {
        override fun run() {
            val events = Prefs.tick(this@MainActivity)
            FocusService.handleEvents(this@MainActivity, events)
            val active = Prefs.activeUntil(this@MainActivity) > System.currentTimeMillis()
            if (events and Prefs.EV_COMPLETED != 0) maybeShowWellDone()
            if (tab == 0 && active != wasActive) {
                wasActive = active
                showTab(0, rebuildNav = false)
            } else if (tab == 0 && active) {
                timerBig?.text = Ui.fmtDuration(Prefs.remainingMs(this@MainActivity))
                val until = Prefs.activeUntil(this@MainActivity)
                val since = Prefs.activeSince(this@MainActivity)
                val total = (until - since).coerceAtLeast(1)
                val frac = (Prefs.remainingMs(this@MainActivity).toFloat() / total).coerceIn(0f, 1f)
                homeRing?.fraction = frac
                homeTree?.growth = 1f - frac
            }
            if (tab == 9) {
                studyTimerBig?.text = Ui.fmtDuration(studyElapsedMs())
                studyTodayText?.text =
                    "Today ${Ui.fmtMinutes(studyTodayMinutes())} studied"
            }
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.applyTheme(this)
        Notify.ensureChannels(this)
        // Migration: Phone always allowed; chosen bag is max 4.
        Prefs.setBag(this, Prefs.bag(this) - Prefs.alwaysAllowed(this) - packageName)
        durationChosen = true
        selectedMinutes = if (Prefs.focusChosen(this))
            Prefs.lastMinutes(this).coerceIn(5, 480) else 60
        pomoOn = Prefs.pomoMode(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        val root = LinearLayout(this).apply {
            this@MainActivity.rootView = this
            orientation = LinearLayout.VERTICAL
            background = Ui.deepSeaBackground(this@MainActivity)
        }
        content = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        // HOLD TO DIVE fixed just above the bottom nav (no scroll needed).
        startBar = FrameLayout(this).apply {
            val m = Ui.dp(this@MainActivity, 16)
            setPadding(m, Ui.dp(this@MainActivity, 4), m, Ui.dp(this@MainActivity, 10))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Ui.rounded(Color.argb(210, 8, 28, 58), 999, this@MainActivity)
            val pad = Ui.dp(this@MainActivity, 6)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                val m = Ui.dp(this@MainActivity, 16)
                setMargins(m, 0, m, m)
            }
        }
        guideBar = FrameLayout(this).apply {
            visibility = View.GONE
            val m = Ui.dp(this@MainActivity, 16)
            setPadding(m, Ui.dp(this@MainActivity, 4), m, Ui.dp(this@MainActivity, 8))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        root.addView(content)
        root.addView(guideBar)
        root.addView(startBar)
        root.addView(navRow)
        highlight = HighlightView(this)
        val wrapper = FrameLayout(this).apply {
            addView(root, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
            addView(highlight, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            ))
        }
        setContentView(wrapper)
        showTab(if (Prefs.language(this).isEmpty()) 10 else if (Prefs.setupDone(this)) 0 else 8)
    }

    override fun onResume() {
        super.onResume()
        Ui.applyTheme(this)
        val events = Prefs.tick(this)
        FocusService.handleEvents(this, events)
        Prefs.scheduleAlarms(this)
        FocusService.startIfNeeded(this)
        Perms.checkTurnedOff(this)
        showTab(tab)
        if (!gateShownThisLaunch && !Perms.allOn(this) && tab != 8 && tab != 10) {
            gateShownThisLaunch = true
            showPermissionGate()
        }
        Inbox.refresh(this, { r -> handler.post(r) }) { changed ->
            if (changed && !isFinishing) showTab(tab, rebuildNav = false)
        }
        maybeShowWellDone()
        if (Prefs.setupDone(this) && !Prefs.tourDone(this) && tourStep < 0 && tab != 8 && tab != 10) startTour()
        else if (tourStep >= 0) renderGuide()
        handler.removeCallbacks(ticker)
        handler.postDelayed(ticker, 1000)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    private fun maybeShowWellDone() {
        val minutes = Prefs.pendingWellDoneMin(this)
        if (minutes <= 0 || wellDoneShowing) return
        if (Prefs.isBlocking(this)) return
        wellDoneShowing = true
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        box.addView(TreeView(this).apply {
            growth = 1f
            val size = Ui.dp(this@MainActivity, 130)
            layoutParams = LinearLayout.LayoutParams(size, size)
        })
        val (badgeIcon, badgeLabel) = Prefs.badge(this)
        box.addView(Ui.text(this, "$badgeIcon  $badgeLabel", 16f, Ui.PEACH, bold = true).apply {
            gravity = Gravity.CENTER
        })
        box.addView(Ui.spacer(this, 8))
        box.addView(Ui.text(
            this,
            "You focused ${Ui.fmtMinutes(minutes.toLong())} · ${Prefs.streak(this)} day streak",
            15f, Ui.MUTED
        ).apply { gravity = Gravity.CENTER })
        bottomSheet("Well done", box, "Done", {
            Prefs.clearWellDone(this)
            wellDoneShowing = false
            true
        }, secondaryLabel = null)
    }

    // ---------------- Bottom sheet (all popups use this style) ----------------
    private fun bottomSheet(
        title: String,
        body: View,
        primaryLabel: String? = null,
        onPrimary: (() -> Boolean)? = null,
        secondaryLabel: String? = "Cancel",
        onSecondary: (() -> Unit)? = null
    ): Dialog {
        val dialog = Dialog(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Ui.CARD)
                val r = Ui.dp(this@MainActivity, 28).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            val pad = Ui.dp(this@MainActivity, 22)
            setPadding(pad, pad, pad, Ui.dp(this@MainActivity, 26))
        }
        // drag handle
        container.addView(View(this).apply {
            background = Ui.rounded(Ui.MUTED, 999, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(
                Ui.dp(this@MainActivity, 44), Ui.dp(this@MainActivity, 5)
            ).apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = Ui.dp(this@MainActivity, 16) }
        })
        container.addView(Ui.text(this, title, 20f, Ui.CREAM, bold = true))
        container.addView(Ui.spacer(this, 14))
        container.addView(body)
        if (primaryLabel != null) {
            container.addView(Ui.spacer(this, 18))
            container.addView(Ui.bigButton(this, primaryLabel) {
                val ok = onPrimary?.invoke() ?: true
                if (ok) dialog.dismiss()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                )
            })
        }
        if (secondaryLabel != null) {
            container.addView(Ui.text(this, secondaryLabel, 15f, Ui.MUTED, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(0, Ui.dp(this@MainActivity, 12), 0, Ui.dp(this@MainActivity, 4))
                isClickable = true
                setOnClickListener { onSecondary?.invoke(); dialog.dismiss() }
            })
        }
        val scroll = ScrollView(this).apply { addView(container) }
        dialog.setContentView(scroll)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
            setGravity(Gravity.BOTTOM)
        }
        dialog.show()
        container.translationY = Ui.dp(this, 60).toFloat()
        container.alpha = 0f
        container.animate().translationY(0f).alpha(1f).setDuration(260)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        return dialog
    }

    // ---------------- Wheel pickers (no typing for time) ----------------
    private fun wheel(labels: List<String>, initialIndex: Int): NumberPicker =
        NumberPicker(this).apply {
            minValue = 0
            maxValue = labels.size - 1
            displayedValues = labels.toTypedArray()
            value = initialIndex.coerceIn(0, labels.size - 1)
            wrapSelectorWheel = false
            descendantFocusability = NumberPicker.FOCUS_BLOCK_DESCENDANTS
            try {
                val paintField = NumberPicker::class.java.getDeclaredField("mSelectorWheelPaint")
                paintField.isAccessible = true
                (paintField.get(this) as? android.graphics.Paint)?.color = Ui.ORANGE
            } catch (_: Exception) { }
            setOnValueChangedListener { v, _, _ ->
                v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            }
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }

    private fun wheelRow(wheels: List<Pair<NumberPicker, String>>): LinearLayout {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((picker, label) in wheels) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(picker)
            col.addView(Ui.text(this, label, 13f, Ui.MUTED, bold = true).apply {
                gravity = Gravity.CENTER
            })
            row.addView(col)
        }
        return row
    }

    /**
     * Wheel duration picker (report STEP 2): hour + minute wheels in a
     * bottom sheet, no typing. Result in minutes. allowOff adds an
     * Off choice for daily limits (0 = off).
     */
    private fun durationSheet(
        title: String,
        initialMin: Int,
        maxMin: Int,
        allowOff: Boolean = false,
        onDone: (Int) -> Unit
    ) {
        val start = if (initialMin == 0) 45 else initialMin.coerceIn(1, maxMin)
        val maxHour = maxMin / 60
        val hourWheel = wheel((0..maxHour).map { "$it" }, (start / 60).coerceAtMost(maxHour))
        val minWheel = wheel((0..59).map { "%02d".format(it) }, start % 60)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val summary = Ui.text(this, "", 34f, Ui.PEACH, bold = true).apply { gravity = Gravity.CENTER }
        var off = allowOff && initialMin == 0
        lateinit var offBtn: TextView
        fun current() = (hourWheel.value * 60 + minWheel.value).coerceAtMost(maxMin)
        fun refresh() {
            summary.text = if (off) "Off" else Ui.fmtMinutes(current().toLong())
            if (allowOff) {
                offBtn.text = if (off) "✓ Off" else "Off"
                offBtn.background = if (off) Ui.orangeGradient(999, this) else Ui.rounded(Ui.TILE, 999, this)
                offBtn.setTextColor(if (off) Ui.DARK_TEXT else Ui.CREAM)
            }
        }
        val listener = NumberPicker.OnValueChangeListener { v, _, _ ->
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            off = false
            refresh()
        }
        hourWheel.setOnValueChangedListener(listener)
        minWheel.setOnValueChangedListener(listener)
        box.addView(summary)
        box.addView(Ui.spacer(this, 6))
        box.addView(wheelRow(listOf(hourWheel to "Hour", minWheel to "Minute")))
        if (allowOff) {
            offBtn = Ui.pillButton(this, "Off", filled = off) { off = !off; refresh() }
            box.addView(Ui.spacer(this, 8))
            box.addView(offBtn)
        }
        refresh()
        bottomSheet(title, box, "Done", {
            val mins = if (off) 0 else current()
            if (mins < 1 && !allowOff) {
                Toast.makeText(this, "Choose at least 1 minute", Toast.LENGTH_SHORT).show()
                false
            } else { onDone(mins); true }
        })
    }

    /** Clock wheel: hour + minute + AM/PM. Result minutes from midnight. */
    private fun clockSheet(title: String, initialMin: Int, onDone: (Int) -> Unit) {
        val h24 = initialMin / 60
        val h12 = when { h24 == 0 -> 12; h24 > 12 -> h24 - 12; else -> h24 }
        val hourWheel = wheel((1..12).map { "$it" }, h12 - 1)
        val minWheel = wheel((0..59).map { "%02d".format(it) }, initialMin % 60)
        val ampmWheel = wheel(listOf("AM", "PM"), if (h24 < 12) 0 else 1)
        bottomSheet(
            title,
            wheelRow(listOf(hourWheel to "Hour", minWheel to "Minute", ampmWheel to "")),
            "Done", {
                var h = hourWheel.value + 1
                if (ampmWheel.value == 0 && h == 12) h = 0
                if (ampmWheel.value == 1 && h != 12) h += 12
                onDone(h * 60 + minWheel.value)
                true
            }
        )
    }

    /** Pomodoro wheel picker: focus / rest / cycles, no typing. */
    private fun pomoSheet() {
        val focusValues = (5..120 step 5).toList()
        val restValues = (1..30).toList()
        val cycleValues = (2..8).toList()
        val focusWheel = wheel(focusValues.map { "$it" },
            focusValues.indexOf(Prefs.pomoFocus(this)).coerceAtLeast(0))
        val restWheel = wheel(restValues.map { "$it" },
            restValues.indexOf(Prefs.pomoRest(this)).coerceAtLeast(0))
        val cycleWheel = wheel(cycleValues.map { "$it" },
            cycleValues.indexOf(Prefs.pomoCycles(this)).coerceAtLeast(0))
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val summary = Ui.text(this, "", 16f, Ui.PEACH, bold = true).apply { gravity = Gravity.CENTER }
        fun refresh() {
            val f = focusValues[focusWheel.value]
            val r = restValues[restWheel.value]
            val cy = cycleValues[cycleWheel.value]
            val total = cy * f + (cy - 1) * r
            summary.text = "$f focus · $r rest · $cy cycles · ${Ui.fmtMinutes(total.toLong())} total"
        }
        val listener = NumberPicker.OnValueChangeListener { v, _, _ ->
            v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
            refresh()
        }
        focusWheel.setOnValueChangedListener(listener)
        restWheel.setOnValueChangedListener(listener)
        cycleWheel.setOnValueChangedListener(listener)
        box.addView(summary)
        box.addView(Ui.spacer(this, 6))
        box.addView(wheelRow(listOf(
            focusWheel to "🍅 Focus min", restWheel to "☕ Rest min", cycleWheel to "🔁 Cycles"
        )))
        refresh()
        bottomSheet("Pomodoro", box, "Done", {
            Prefs.setPomo(
                this, focusValues[focusWheel.value],
                restValues[restWheel.value], cycleValues[cycleWheel.value]
            )
            Prefs.setPomoConfigured(this, true)
            showTab(0)
            true
        })
    }

    private fun pinSheet(title: String, onDone: (String) -> Boolean) {
        val wheels = (1..4).map { wheel((0..9).map { "$it" }, 0) }
        bottomSheet(title, wheelRow(wheels.map { it to "" }), "Done", {
            onDone(wheels.joinToString("") { it.value.toString() })
        })
    }

    /** Settings lock gate for settings + edits. */
    private fun requireUnlock(action: () -> Unit) {
        if (Prefs.settingsPinHash(this).isEmpty() || settingsUnlocked) { action(); return }
        pinSheet("Enter PIN") { pin ->
            if (Prefs.checkSettingsPin(this, pin)) {
                settingsUnlocked = true
                action()
                true
            } else {
                Toast.makeText(this, "Wrong PIN", Toast.LENGTH_SHORT).show()
                false
            }
        }
    }

    // ---------------- Permission gate ----------------
    private fun permissionListView(): LinearLayout {
        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        for (item in Perms.items(this)) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                background = Ui.rounded(Ui.TILE, 16, this@MainActivity)
                val pad = Ui.dp(this@MainActivity, 14)
                setPadding(pad, pad, pad, pad)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = Ui.dp(this@MainActivity, 10) }
                isClickable = true
                setOnClickListener { openPerm(item) }
            }
            row.addView(Ui.text(
                this,
                (if (item.on) "✓ " else "○ ") + item.title,
                16f, if (item.on) Ui.ORANGE else Ui.CREAM, bold = true
            ))
            row.addView(Ui.spacer(this, 4))
            row.addView(Ui.text(this, item.why, 13f, Ui.MUTED))
            container.addView(row)
        }
        return container
    }


    /** Full permission preview: 6 boxes, tick when on. Tap a box to fix it. */
    private fun permissionBoxesView(): LinearLayout {
        val items = Perms.items(this)
        val onCount = items.count { it.on }
        val wrap = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val head = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Ui.dp(this@MainActivity, 10) }
        }
        head.addView(Ui.text(this, "Permissions", 16f, Ui.CREAM, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        head.addView(Ui.text(
            this, "$onCount/${items.size} ✓", 15f,
            if (onCount == items.size) Ui.ORANGE else Ui.RED, bold = true
        ))
        wrap.addView(head)
        var i = 0
        while (i < items.size) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = Ui.dp(this@MainActivity, 8) }
            }
            for (j in 0..1) {
                if (i + j >= items.size) break
                val item = items[i + j]
                val box = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = Ui.rounded(Ui.TILE, 16, this@MainActivity)
                    val pad = Ui.dp(this@MainActivity, 12)
                    setPadding(pad, pad, pad, pad)
                    minimumHeight = Ui.dp(this@MainActivity, 62)
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { if (j == 0) rightMargin = Ui.dp(this@MainActivity, 8) }
                    isClickable = true
                    contentDescription = item.title + if (item.on) ", on" else ", off. Tap to turn on."
                    Ui.pressFeedback(this)
                    setOnClickListener { openPerm(item) }
                }
                box.addView(Ui.text(
                    this, if (item.on) "✓" else "○", 20f,
                    if (item.on) Ui.ORANGE else Ui.RED, bold = true
                ))
                box.addView(Ui.text(this, item.title, 13f, Ui.CREAM, bold = true).apply {
                    maxLines = 2
                })
                row.addView(box)
            }
            wrap.addView(row)
            i += 2
        }
        return wrap
    }

    private fun showPermissionGate() {
        if (Perms.allOn(this)) return
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(Ui.text(
            this,
            "Accessibility lets BlockOn see which app is open, so it can show the lock screen. It does not read your messages. Features stay off until all permissions are on. Notifications are never blocked.",
            14f, Ui.MUTED
        ))
        if (Perms.accessibility(this) && Prefs.serviceAliveAt(this) == 0L) {
            box.addView(Ui.spacer(this, 8))
            box.addView(Ui.text(
                this,
                "Accessibility appears to be on, but BlockOn is not receiving it yet. Turn it off and on again in Accessibility settings.",
                13f, Ui.RED, bold = true
            ))
        }
        box.addView(Ui.spacer(this, 14))
        box.addView(permissionListView())
        bottomSheet("Permissions needed", box, primaryLabel = null, secondaryLabel = "Later")
    }

    private fun openPerm(item: PermItem) {
        try { startActivity(item.intent) } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                    .setData(android.net.Uri.parse("package:$packageName")))
            } catch (_: Exception) {
                Toast.makeText(this, "Open Settings → Apps → BlockOn", Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun requirePerms(): Boolean {
        if (Perms.allOn(this)) return true
        showPermissionGate()
        return false
    }

    private fun sessionRunning(): Boolean =
        Prefs.activeUntil(this) > System.currentTimeMillis()

    // ---------------- Shell ----------------
    private fun showTab(t: Int, rebuildNav: Boolean = true) {
        tab = t
        tourTargets.clear()
        content.removeAllViews()
        val scroll = ScrollView(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(this@MainActivity, 18)
            setPadding(pad, Ui.dp(this@MainActivity, 14), pad, Ui.dp(this@MainActivity, 10))
        }
        when (t) {
            0 -> buildHome(page)
            1 -> buildLimit(page)
            2 -> buildRoutine(page)
            3 -> buildStats(page)
            4 -> buildSettings(page)
            5 -> buildBagEdit(page)
            6 -> buildLimitPicker(page)
            7 -> buildPausePicker(page)
            9 -> buildStudy(page)
            10 -> buildLanguage(page)
            else -> buildSetup(page)
        }
        scroll.addView(page)
        content.addView(scroll)
        page.alpha = 0f
        page.translationY = Ui.dp(this, 14).toFloat()
        page.animate().alpha(1f).translationY(0f).setDuration(240)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        updateStartBar()
        navRow.visibility = if (t == 10) View.GONE else View.VISIBLE
        if (t == 10) startBar.visibility = View.GONE
        if (rebuildNav) buildNav()
    }

    private fun updateStartBar() {
        startBar.removeAllViews()
        if (tab == 0 && !sessionRunning()) {
            startBar.visibility = View.VISIBLE
            val startBtn = holdToDiveButton()
            tourTargets["start"] = startBtn
            startBar.addView(startBtn)
        } else {
            startBar.visibility = View.GONE
        }
    }

    /** HOLD TO DIVE: ~1s press with progress; TalkBack tap (performClick) also works. */
    private fun holdToDiveButton(): FrameLayout {
        val label = Ui.text(this, t("HOLD TO DIVE", "ডাইভ দিতে চেপে ধরুন"), 17f, Ui.DARK_TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            letterSpacing = 0.18f
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        val progress = View(this).apply {
            setBackgroundColor(Ui.GLOW_TEAL)
            alpha = 0.55f
            layoutParams = FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT)
        }
        val btn = FrameLayout(this).apply {
            background = Ui.orangeGradient(999, this@MainActivity)
            minimumHeight = Ui.dp(this@MainActivity, 60)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this@MainActivity, 60))
                .apply { bottomMargin = Ui.dp(this@MainActivity, 6) }
            isClickable = true
            contentDescription = t("Hold to dive. Press and hold for one second to start focus.",
                "ডাইভ দিতে এক সেকেন্ড চেপে ধরুন।")
            addView(progress); addView(label)
        }
        var downAt = 0L
        var fired = false
        val tick = object : Runnable {
            override fun run() {
                if (downAt == 0L || fired) return
                val frac = ((System.currentTimeMillis() - downAt) / 1000f).coerceIn(0f, 1f)
                progress.layoutParams = FrameLayout.LayoutParams(
                    (btn.width * frac).toInt(), FrameLayout.LayoutParams.MATCH_PARENT)
                if (frac >= 1f) {
                    fired = true
                    if (Prefs.hapticsOn(this@MainActivity))
                        btn.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    confirmStart()
                } else handler.postDelayed(this, 30)
            }
        }
        btn.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                android.view.MotionEvent.ACTION_DOWN -> {
                    downAt = System.currentTimeMillis(); fired = false
                    handler.post(tick); true
                }
                android.view.MotionEvent.ACTION_UP, android.view.MotionEvent.ACTION_CANCEL -> {
                    val held = System.currentTimeMillis() - downAt
                    downAt = 0L; handler.removeCallbacks(tick)
                    progress.layoutParams = FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT)
                    if (!fired && held in 1..999) {
                        Toast.makeText(this, t("Hold for 1 second to dive", "ডাইভ দিতে ১ সেকেন্ড চেপে ধরুন"),
                            Toast.LENGTH_SHORT).show()
                    }
                    true
                }
                else -> false
            }
        }
        // Accessibility (TalkBack double-tap) goes through performClick: no hold required.
        btn.setOnClickListener { confirmStart() }
        return btn
    }

    private fun buildNav() {
        navRow.removeAllViews()
        // Nav order differs from internal tab indices (see tab comment).
        val navTabs = listOf(0, 9, 1, 2, 3)
        val labels = listOf(t("Home","হোম"), t("Study","পড়া"), t("Limits","লিমিট"), t("Routines","রুটিন"), t("Stats","পরিসংখ্যান"))
        val icons = listOf(R.drawable.ic_dock_home, R.drawable.ic_dock_study,
            R.drawable.ic_dock_limit, R.drawable.ic_dock_routine, R.drawable.ic_dock_stats)
        for (i in labels.indices) {
            val target = navTabs[i]
            val selected = target == tab || (tab == 5 && target == 0) ||
                (tab == 6 && target == 1) || (tab == 7 && target == 0)
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = if (selected) Ui.rounded(Ui.ORANGE, 999, this@MainActivity) else null
                setPadding(0, Ui.dp(this@MainActivity, 7), 0, Ui.dp(this@MainActivity, 7))
                minimumHeight = Ui.dp(this@MainActivity, 56)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                isClickable = true
                contentDescription = labels[i] + if (selected) ", selected" else ""
                Ui.pressFeedback(this)
                setOnClickListener {
                    if (Prefs.hapticsOn(this@MainActivity))
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    showTab(target)
                }
            }
            item.addView(ImageView(this).apply {
                val sz = Ui.dp(this@MainActivity, 24)
                layoutParams = LinearLayout.LayoutParams(sz, sz).apply { gravity = Gravity.CENTER_HORIZONTAL }
                setImageResource(icons[i])
                setColorFilter(if (selected) Ui.DARK_TEXT else Ui.MUTED)
                contentDescription = null
            })
            item.addView(Ui.text(this, labels[i], 12f, if (selected) Ui.DARK_TEXT else Ui.MUTED, bold = selected).apply {
                gravity = Gravity.CENTER
                maxLines = 1
            })
            navRow.addView(item)
        }
    }

    private fun header(page: LinearLayout, title: String, pill: String, back: Boolean = false) {
        // One-line header (reference): BlockOn text, orange Donate pill,
        // bell circle, settings circle. Info lives in Settings now.
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(Ui.text(this, title, if (title == "BlockOn") 28f else 23f, Ui.CREAM, bold = true).apply {
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        row.addView(Ui.text(this, t("Donate", "দান করুন"), 15f, Ui.DARK_TEXT, bold = true).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            background = Ui.orangeGradient(999, this@MainActivity)
            setPadding(Ui.dp(this@MainActivity, 20), Ui.dp(this@MainActivity, 11),
                Ui.dp(this@MainActivity, 20), Ui.dp(this@MainActivity, 11))
            minHeight = Ui.dp(this@MainActivity, 44)
            isClickable = true
            contentDescription = "Donate. Help us keep BlockOn free."
            Ui.pressFeedback(this)
            setOnClickListener { showDonateSheet() }
        })
        fun headerIcon(iconRes: Int, desc: String, badge: Int = 0, action: () -> Unit): FrameLayout =
            FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.argb(90, 18, 58, 99))
                    setStroke(Ui.dp(this@MainActivity, 1), Ui.BORDER)
                }
                val size = Ui.dp(this@MainActivity, 46)
                layoutParams = LinearLayout.LayoutParams(size, size)
                    .apply { leftMargin = Ui.dp(this@MainActivity, 9) }
                isClickable = true
                contentDescription = desc
                Ui.pressFeedback(this)
                setOnClickListener { action() }
                addView(ImageView(this@MainActivity).apply {
                    val sz = Ui.dp(this@MainActivity, 23)
                    layoutParams = FrameLayout.LayoutParams(sz, sz, Gravity.CENTER)
                    setImageResource(iconRes)
                    setColorFilter(Ui.CREAM)
                })
                if (badge > 0) addView(Ui.text(this@MainActivity, "$badge", 11f, Ui.DARK_TEXT, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = Ui.rounded(Ui.GLOW_TEAL, 999, this@MainActivity)
                    val sz = Ui.dp(this@MainActivity, 18)
                    layoutParams = FrameLayout.LayoutParams(sz, sz, Gravity.TOP or Gravity.END)
                })
            }
        val unread = Inbox.unreadCount(this)
        row.addView(headerIcon(R.drawable.ic_header_bell,
            if (unread > 0) "Notifications, $unread unread" else "Notifications", unread) {
            showInboxSheet()
        })
        val gearIcon = headerIcon(
            if (back) R.drawable.ic_header_back else R.drawable.ic_header_settings,
            if (back) "Back" else "Settings") {
            if (back) showTab(0) else requireUnlock { showTab(4) }
        }
        tourTargets["settings"] = gearIcon
        row.addView(gearIcon)
        page.addView(row)
        // Non-Home pages keep their small status line under the header;
        // Home shows streak + exam there instead (built in buildHome).
        if (pill.isNotEmpty()) {
            page.addView(Ui.text(this, pill, 13f, Ui.MUTED, bold = true).apply {
                maxLines = 1
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = Ui.dp(this@MainActivity, 6) }
            })
        }
        page.addView(Ui.spacer(this, 10))
    }

    // ---------------- First-run language (mandatory choice) ----------------
    private fun buildLanguage(page: LinearLayout) {
        page.addView(Ui.spacer(this, 48))
        page.addView(OceanHeroView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this@MainActivity, 190))
        })
        page.addView(Ui.spacer(this, 24))
        page.addView(Ui.text(this, "Choose your language", 26f, Ui.CREAM, bold = true).apply { gravity = Gravity.CENTER })
        page.addView(Ui.text(this, "আপনার ভাষা বেছে নিন", 20f, Ui.MUTED, bold = true).apply { gravity = Gravity.CENTER })
        page.addView(Ui.spacer(this, 24))
        page.addView(Ui.bigButton(this, "English") {
            Prefs.setLanguage(this, "en")
            showTab(if (Prefs.setupDone(this)) 0 else 8)
        })
        page.addView(Ui.bigButton(this, "বাংলা") {
            Prefs.setLanguage(this, "bn")
            showTab(if (Prefs.setupDone(this)) 0 else 8)
        })
    }

    // ---------------- First-run setup (3 steps) ----------------
    private fun buildSetup(page: LinearLayout) {
        header(page, "BlockOn", "Setup")
        page.addView(Ui.text(this, "Welcome to BlockOn", 24f, Ui.CREAM, bold = true))
        page.addView(Ui.spacer(this, 6))
        page.addView(Ui.text(
            this,
            "Control your time. Protect your focus. Build your discipline.\nStart a focus session and only your Bag apps stay open. 3 quick steps:",
            15f, Ui.MUTED
        ))
        page.addView(Ui.spacer(this, 16))

        val step1 = Ui.card(this)
        step1.addView(Ui.text(this, "1 · Permissions", 17f, Ui.CREAM, bold = true))
        step1.addView(Ui.spacer(this, 10))
        step1.addView(permissionBoxesView())
        page.addView(step1)

        val step2 = Ui.card(this)
        step2.addView(Ui.text(this, "2 · Bag", 17f, Ui.CREAM, bold = true))
        step2.addView(Ui.spacer(this, 6))
        step2.addView(Ui.text(
            this, "Phone stays open. Choose up to ${Prefs.MAX_BAG} more apps.",
            14f, Ui.MUTED
        ))
        step2.addView(Ui.spacer(this, 12))
        step2.addView(Ui.pillButton(this, "Choose Bag apps (${Prefs.bag(this).size}/${Prefs.MAX_BAG})", filled = true) {
            returnTab = 8; showTab(5)
        })
        page.addView(step2)

        val step3 = Ui.card(this)
        step3.addView(Ui.text(this, "3 · Focus time", 17f, Ui.CREAM, bold = true))
        step3.addView(Ui.spacer(this, 6))
        step3.addView(Ui.text(
            this, "Pick a focus time on Home with the porthole ring.",
            14f, Ui.MUTED
        ))
        step3.addView(Ui.spacer(this, 12))
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (preset in listOf(25, 45, 60, 90)) {
            presetRow.addView(Ui.pillButton(
                this, "${preset}m", filled = preset == selectedMinutes
            ) {
                selectedMinutes = preset; durationChosen = true
                Prefs.setLastMinutes(this, preset); Prefs.setFocusChosen(this, true)
                showTab(8)
            }.apply {
                setPadding(0, Ui.dp(this@MainActivity, 13), 0, Ui.dp(this@MainActivity, 13))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = Ui.dp(this@MainActivity, 6) }
            })
        }
        step3.addView(presetRow)
        page.addView(step3)

        page.addView(Ui.bigButton(this, "Finish setup") {
            Prefs.setSetupDone(this)
            showTab(0)
            startTour()
        })
    }


    // ---------------- First-time guided tour ----------------
    // Interactive highlight tour: each step opens the real section,
    // dims the screen and rings the exact control with a "Tap here"
    // label. The control stays tappable. Next/Back/Skip in the guide
    // bar. Shown once after setup (and once for existing users on
    // v2.0.2); replay anytime from Settings -> App guide.
    private data class TourStep(
        val tab: Int, val title: String, val body: String,
        val target: String, val label: String
    )

    private val tourSteps = listOf(
        TourStep(0, "Welcome to BlockOn",
            "Drag the glowing knob around the porthole ring to set your focus time.",
            "timer", "Drag here"),
        TourStep(0, "Your Bag",
            "Tap Edit in this card and choose up to 4 apps. Phone always stays open; every other app is blocked during a session.",
            "bag", "Tap Edit here"),
        TourStep(9, "Study",
            "Turn this Study switch on only when you are studying. Blocking alone does not count as study time.",
            "studySwitch", "Tap here"),
        TourStep(1, "Limit",
            "Tap Add app limit to set a daily limit. You can also block websites below, including links inside other apps.",
            "limitAdd", "Tap here"),
        TourStep(2, "Routine",
            "Tap New routine, pick the days and times, and BlockOn will block apps automatically.",
            "routineNew", "Tap here"),
        TourStep(3, "Stats",
            "Tap any bar in this chart to see that day. Your streak, badges and history are on this tab.",
            "statsChart", "Tap a bar"),
        TourStep(0, "Settings and About",
            "Tap the sliders icon at the top right for Settings. About Developer lives inside Settings.",
            "settings", "Tap here"),
        TourStep(0, "You are ready",
            "Set your time, check your Bag, then hold HOLD TO DIVE. Replay this guide anytime from Settings, then App guide.",
            "start", "Tap here")
    )

    private fun startTour() {
        tourStep = 0
        renderGuide()
    }

    private fun endTour() {
        tourStep = -1
        Prefs.setTourDone(this)
        highlight.target = null
        guideBar.visibility = View.GONE
        guideBar.removeAllViews()
        showTab(0)
    }

    private fun renderGuide() {
        if (tourStep !in tourSteps.indices) { endTour(); return }
        val step = tourSteps[tourStep]
        if (tab != step.tab) showTab(step.tab)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(Ui.CARD, 24, this@MainActivity)
            val pad = Ui.dp(this@MainActivity, 18)
            setPadding(pad, pad, pad, pad)
        }
        card.addView(Ui.text(
            this, "Step ${tourStep + 1} of ${tourSteps.size} · ${step.title}",
            16f, Ui.ORANGE, bold = true
        ))
        card.addView(Ui.spacer(this, 6))
        card.addView(Ui.text(this, step.body, 14f, Ui.CREAM))
        card.addView(Ui.spacer(this, 14))
        // Back | Skip (middle) | Next on every step.
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (tourStep > 0) {
            row.addView(Ui.pillButton(this, "Back", filled = false) {
                tourStep--; renderGuide()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = Ui.dp(this@MainActivity, 8) }
            })
        } else {
            row.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = Ui.dp(this@MainActivity, 8) }
            })
        }
        row.addView(Ui.pillButton(this, "Skip", filled = false) { endTour() }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = Ui.dp(this@MainActivity, 8) }
        })
        val last = tourStep == tourSteps.lastIndex
        row.addView(Ui.pillButton(this, if (last) "Done" else "Next", filled = true) {
            if (last) endTour() else { tourStep++; renderGuide() }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(row)
        guideBar.removeAllViews()
        guideBar.addView(card)
        guideBar.visibility = View.VISIBLE
        // Highlight after layout so the target has real bounds. If the
        // target is missing (e.g. routines already full), no ring.
        highlight.label = step.label
        highlight.target = null
        guideBar.post {
            if (tourStep in tourSteps.indices && tourSteps[tourStep] == step) {
                highlight.target = tourTargets[step.target]
            }
        }
    }

    // ---------------- Home: THE DEEP night ocean surface ----------------
    private fun buildHome(page: LinearLayout) {
        header(page, "BlockOn", "")
        // Home scene row: streak left, exam countdown right (tap to set).
        val streak = Prefs.streak(this)
        val sceneRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        sceneRow.addView(Ui.text(this,
            t("Streak: $streak ${if (streak == 1) "day" else "days"}", "স্ট্রিক: $streak দিন"),
            14f, Ui.MUTED).apply {
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val examMs = studyPrefs().getLong("examDateMs", 0L)
        val examText = if (examMs <= 0L) {
            t("Set exam date", "পরীক্ষার তারিখ সেট করুন")
        } else {
            val today = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val daysLeft = ((examMs - today.timeInMillis) / 86_400_000L).toInt()
            when {
                daysLeft > 1 -> t("Exam in $daysLeft days", "পরীক্ষা $daysLeft দিন বাকি")
                daysLeft == 1 -> t("Exam in 1 day", "পরীক্ষা ১ দিন বাকি")
                daysLeft == 0 -> t("Exam today", "আজ পরীক্ষা")
                else -> t("Set exam date", "পরীক্ষার তারিখ সেট করুন")
            }
        }
        sceneRow.addView(Ui.text(this, examText, 14f, Ui.MUTED).apply {
            maxLines = 1
            isClickable = true
            contentDescription = "Exam countdown. Tap to set your exam date."
            setPadding(Ui.dp(this@MainActivity, 8), Ui.dp(this@MainActivity, 4), 0, Ui.dp(this@MainActivity, 4))
            setOnClickListener { pickExamDate() }
        })
        page.addView(sceneRow)

        // Readiness: only shown when a permission is missing (tap to fix).
        val permItems = Perms.items(this)
        val onCount = permItems.count { it.on }
        if (onCount < permItems.size) {
            page.addView(Ui.text(this,
                t("● $onCount/${permItems.size} ready — tap to fix",
                    "● $onCount/${permItems.size} প্রস্তুত — ঠিক করতে ট্যাপ করুন"),
                13f, Ui.CORAL, bold = true).apply {
                gravity = Gravity.CENTER
                isClickable = true
                contentDescription = "Permissions $onCount of ${permItems.size} ready. Tap to fix."
                setPadding(0, Ui.dp(this@MainActivity, 6), 0, Ui.dp(this@MainActivity, 2))
                setOnClickListener { showPermissionGate() }
            })
        }
        page.addView(Ui.spacer(this, 10))

        val active = sessionRunning()
        wasActive = active
        val phase = Prefs.pomoPhase(this)

        if (active) {
            val ringSize = Ui.dp(this, 214)
            val ringBox = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, ringSize)
            }
            homeRing = RingView(this).apply {
                layoutParams = FrameLayout.LayoutParams(ringSize, ringSize, Gravity.CENTER)
                val until = Prefs.activeUntil(this@MainActivity)
                val since = Prefs.activeSince(this@MainActivity)
                fraction = (Prefs.remainingMs(this@MainActivity).toFloat() /
                    (until - since).coerceAtLeast(1)).coerceIn(0f, 1f)
            }
            ringBox.addView(homeRing)
            val center = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(ringSize, ringSize, Gravity.CENTER)
            }
            val big = Ui.text(this, Ui.fmtDuration(Prefs.remainingMs(this)), 52f, Ui.PEACH, bold = true)
                .apply { gravity = Gravity.CENTER }
            timerBig = big
            center.addView(big)
            center.addView(Ui.text(this,
                if (phase == "break") "Break · ${Prefs.pomoCyclesLeft(this)} rounds left"
                else "ends ${Ui.fmtClockTime(Prefs.activeUntil(this))}",
                13f, Ui.MUTED).apply { gravity = Gravity.CENTER })
            homeTree = TreeView(this).apply {
                val size = Ui.dp(this@MainActivity, 74)
                layoutParams = LinearLayout.LayoutParams(size, size)
                    .apply { gravity = Gravity.CENTER_HORIZONTAL }
                val until = Prefs.activeUntil(this@MainActivity)
                val since = Prefs.activeSince(this@MainActivity)
                growth = (1f - Prefs.remainingMs(this@MainActivity).toFloat() /
                    (until - since).coerceAtLeast(1)).coerceIn(0f, 1f)
            }
            center.addView(homeTree)
            ringBox.addView(center)
            tourTargets["timer"] = ringBox
            page.addView(ringBox)
            page.addView(Ui.spacer(this, 16))
            page.addView(bagRowCard(editable = false))
            page.addView(Ui.text(this,
                if (phase == "break")
                    "Break time · ${Prefs.pomoCyclesLeft(this)} rounds left. Blocking resumes automatically."
                else "Session running · ends ${Ui.fmtClockTime(Prefs.activeUntil(this))}. Bag and routines cannot be edited until it ends.",
                13f, Ui.MUTED).apply { gravity = Gravity.CENTER })
            return
        }

        // Timer / Pomodoro segmented control (reference).
        val toggleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Ui.rounded(Color.argb(170, 10, 33, 64), 999, this@MainActivity)
            val pad = Ui.dp(this@MainActivity, 5)
            setPadding(pad, pad, pad, pad)
        }
        fun segment(label: String, selected: Boolean, action: () -> Unit): TextView =
            Ui.text(this, label, 16f, if (selected) Ui.DARK_TEXT else Ui.CREAM, bold = true).apply {
                gravity = Gravity.CENTER
                maxLines = 1
                if (selected) background = Ui.orangeGradient(999, this@MainActivity)
                setPadding(0, Ui.dp(this@MainActivity, 13), 0, Ui.dp(this@MainActivity, 13))
                minHeight = Ui.dp(this@MainActivity, 48)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                isClickable = true
                contentDescription = label + if (selected) ", selected" else ""
                Ui.pressFeedback(this)
                setOnClickListener {
                    if (Prefs.hapticsOn(this@MainActivity))
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    action()
                }
            }
        toggleRow.addView(segment(t("Timer", "টাইমার"), !pomoOn) {
            pomoOn = false; Prefs.setPomoMode(this, false); showTab(0)
        })
        toggleRow.addView(segment(t("Pomodoro", "পোমোডোরো"), pomoOn) {
            if (pomoOn) pomoSheet()
            else { pomoOn = true; Prefs.setPomoMode(this, true); showTab(0) }
        })
        page.addView(toggleRow)
        page.addView(Ui.spacer(this, 8))

        if (pomoOn) {
            // Existing Pomodoro selector preserved (tap to set/edit).
            val configured = Prefs.pomoConfigured(this)
            val card = Ui.card(this)
            card.isClickable = true
            card.contentDescription = "Pomodoro settings"
            card.setOnClickListener { pomoSheet() }
            card.addView(Ui.text(this, "🍅 Pomodoro", 20f, Ui.CREAM, bold = true).apply {
                gravity = Gravity.CENTER
            })
            card.addView(Ui.spacer(this, 8))
            card.addView(Ui.text(this,
                if (configured)
                    "${Prefs.pomoFocus(this)} focus · ${Prefs.pomoRest(this)} rest · ${Prefs.pomoCycles(this)} rounds — tap to edit"
                else t("Tap to set focus, rest and cycles", "ফোকাস, বিশ্রাম ও সাইকেল সেট করতে ট্যাপ করুন"),
                16f, Ui.PEACH, bold = true).apply { gravity = Gravity.CENTER })
            tourTargets["timer"] = card
            page.addView(card)
        } else {
            // Submarine porthole selector with -5 / +5 side circles.
            fun setMinutes(mins: Int, rebuild: Boolean) {
                selectedMinutes = mins.coerceIn(5, 480)
                durationChosen = true
                Prefs.setLastMinutes(this, selectedMinutes)
                Prefs.setFocusChosen(this, true)
                if (rebuild) showTab(0)
            }
            fun stepButton(label: String, delta: Int): TextView =
                Ui.text(this, label, 17f, Ui.CREAM, bold = true).apply {
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.argb(110, 18, 58, 99))
                        setStroke(Ui.dp(this@MainActivity, 1), Ui.BORDER)
                    }
                    val size = Ui.dp(this@MainActivity, 52)
                    layoutParams = LinearLayout.LayoutParams(size, size)
                        .apply { gravity = Gravity.CENTER_VERTICAL }
                    isClickable = true
                    contentDescription = if (delta < 0) "Minus 5 minutes" else "Plus 5 minutes"
                    Ui.pressFeedback(this)
                    setOnClickListener {
                        if (Prefs.hapticsOn(this@MainActivity))
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        setMinutes(selectedMinutes + delta, rebuild = true)
                    }
                }
            val heightDp = resources.displayMetrics.heightPixels /
                resources.displayMetrics.density
            val portholeSize = Ui.dp(this, (heightDp * 0.36f).toInt().coerceIn(232, 308))
            val porthole = PortholeView(this).apply {
                minutes = selectedMinutes.coerceIn(PortholeView.MIN_MIN, PortholeView.MAX_MIN)
                layoutParams = LinearLayout.LayoutParams(0, portholeSize, 1f)
                onChange = { mins, finished ->
                    selectedMinutes = mins
                    durationChosen = true
                    Prefs.setLastMinutes(this@MainActivity, mins)
                    Prefs.setFocusChosen(this@MainActivity, true)
                    if (finished) showTab(0)
                }
                onTapNumber = { exactMinutesSheet { mins -> setMinutes(mins, rebuild = true) } }
            }
            tourTargets["timer"] = porthole
            val selectorRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            selectorRow.addView(stepButton("−5", -5))
            selectorRow.addView(porthole)
            selectorRow.addView(stepButton("+5", 5))
            page.addView(selectorRow)
            page.addView(Ui.spacer(this, 8))

            // Preset cards: 25 Shallow / 45 Reef / 90 Deep / 120 Abyss.
            val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val presets = listOf(25 to "Shallow", 45 to "Reef", 90 to "Deep", 120 to "Abyss")
            presets.forEachIndexed { index, (mins, level) ->
                val selected = selectedMinutes == mins
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = GradientDrawable().apply {
                        setColor(if (selected) Color.argb(200, 18, 58, 99)
                            else Color.argb(120, 10, 33, 64))
                        cornerRadius = Ui.dp(this@MainActivity, 18).toFloat()
                        setStroke(Ui.dp(this@MainActivity, if (selected) 2 else 1),
                            if (selected) Ui.GLOW_TEAL else Ui.BORDER)
                    }
                    setPadding(0, Ui.dp(this@MainActivity, 9), 0, Ui.dp(this@MainActivity, 9))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { if (index < presets.lastIndex) rightMargin = Ui.dp(this@MainActivity, 9) }
                    isClickable = true
                    contentDescription = "$mins minutes, $level dive"
                    Ui.pressFeedback(this)
                    setOnClickListener {
                        if (Prefs.hapticsOn(this@MainActivity))
                            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        setMinutes(mins, rebuild = true)
                    }
                }
                card.addView(Ui.text(this, "$mins", 20f, Ui.CREAM, bold = true).apply {
                    gravity = Gravity.CENTER
                })
                card.addView(Ui.text(this, level, 12f, Ui.MUTED).apply {
                    gravity = Gravity.CENTER
                })
                presetRow.addView(card)
            }
            page.addView(presetRow)
            page.addView(Ui.spacer(this, 10))
        }
        page.addView(bagRowCard(editable = true))
    }

    /** Tap the porthole number: type exact minutes (5-480, keeps 8h). */
    private fun exactMinutesSheet(onDone: (Int) -> Unit) {
        val input = EditText(this).apply {
            hint = "Minutes, e.g. 75"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText("$selectedMinutes")
            setSelection(text.length)
            setTextColor(Ui.CREAM)
            setHintTextColor(Ui.MUTED)
            textSize = 22f
            gravity = Gravity.CENTER
            background = Ui.rounded(Ui.TILE, 16, this@MainActivity)
            val pad = Ui.dp(this@MainActivity, 16)
            setPadding(pad, pad, pad, pad)
        }
        bottomSheet("Exact minutes", input, "Set", {
            val mins = input.text.toString().trim().toIntOrNull()
            if (mins == null || mins !in 5..480) {
                Toast.makeText(this, "Type 5 to 480 minutes", Toast.LENGTH_SHORT).show()
                false
            } else {
                onDone(mins)
                true
            }
        })
    }

    /** Your bag · Phone + 0/4: real dialer icon + chosen apps, dashed + slots. */
    private fun bagRowCard(editable: Boolean): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.argb(150, 10, 33, 64))
                cornerRadius = Ui.dp(this@MainActivity, 22).toFloat()
                setStroke(Ui.dp(this@MainActivity, 1), Ui.BORDER)
            }
            val pad = Ui.dp(this@MainActivity, 14)
            setPadding(pad, Ui.dp(this@MainActivity, 12), pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        tourTargets["bag"] = card
        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headerRow.addView(Ui.text(this,
            "Your bag · Phone + ${Prefs.bag(this).size}/${Prefs.MAX_BAG}",
            15f, Ui.CREAM, bold = true).apply {
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (editable) {
            headerRow.addView(Ui.text(this, "Edit", 14f, Ui.GLOW_TEAL, bold = true).apply {
                isClickable = true
                contentDescription = "Edit your Bag apps"
                setPadding(Ui.dp(this@MainActivity, 12), Ui.dp(this@MainActivity, 6),
                    Ui.dp(this@MainActivity, 4), Ui.dp(this@MainActivity, 6))
                setOnClickListener {
                    if (sessionRunning()) {
                        Toast.makeText(this@MainActivity, "Bag cannot be edited during a session", Toast.LENGTH_SHORT).show()
                    } else if (requirePerms()) requireUnlock { returnTab = 0; showTab(5) }
                }
            })
        }
        card.addView(headerRow)
        card.addView(Ui.spacer(this, 10))

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val cells = mutableListOf<String?>()
        cells.add(Apps.defaultPhonePackage(this))
        val chosen = Prefs.bag(this).sortedBy { Apps.label(this, it).lowercase() }
            .take(Prefs.MAX_BAG)
        cells.addAll(chosen)
        while (cells.size < 5) cells.add(null)
        val phonePkg = Apps.defaultPhonePackage(this)
        cells.take(5).forEachIndexed { index, pkg ->
            val cell = if (pkg != null) appCell(pkg, isPhone = pkg == phonePkg)
                else emptyBagCell(editable)
            (cell.layoutParams as LinearLayout.LayoutParams).apply {
                if (index < 4) rightMargin = Ui.dp(this@MainActivity, 9)
            }
            row.addView(cell)
        }
        card.addView(row)
        return card
    }

    private fun appCell(pkg: String, isPhone: Boolean = false): LinearLayout {
        val label = if (isPhone) "Phone" else Apps.label(this, pkg)
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            isClickable = true
            contentDescription = label
            setOnClickListener {
                if (sessionRunning()) Apps.launch(this@MainActivity, pkg)
            }
        }
        val tile = FrameLayout(this).apply {
            background = if (isPhone) GradientDrawable().apply {
                setColor(Color.parseColor("#14B8A6"))
                cornerRadius = Ui.dp(this@MainActivity, 16).toFloat()
            } else Ui.rounded(Ui.TILE, 16, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this@MainActivity, 56))
        }
        val icon = Apps.icon(this, pkg)
        if (icon != null) {
            // Real app icon — for Phone this is the real dialer icon.
            tile.addView(ImageView(this).apply {
                val size = Ui.dp(this@MainActivity, 36)
                layoutParams = FrameLayout.LayoutParams(size, size, Gravity.CENTER)
                setImageDrawable(icon)
                contentDescription = null
            })
        } else {
            tile.addView(Ui.text(this, if (isPhone) "☎" else label.take(1), 26f,
                if (isPhone) Ui.FOAM else Ui.ORANGE, bold = true).apply {
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            })
        }
        cell.addView(tile)
        return cell
    }

    /** Empty Bag slot: dashed tile with + to add an app right from Home. */
    private fun emptyBagCell(editable: Boolean): LinearLayout {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            isClickable = editable
            contentDescription = "Add an app to your Bag"
            Ui.pressFeedback(this)
            setOnClickListener {
                if (sessionRunning()) {
                    Toast.makeText(this@MainActivity, "Bag cannot be edited during a session", Toast.LENGTH_SHORT).show()
                } else if (requirePerms()) requireUnlock { returnTab = 0; showTab(5) }
            }
        }
        val tile = FrameLayout(this).apply {
            background = GradientDrawable().apply {
                setColor(Color.argb(70, 18, 58, 99))
                cornerRadius = Ui.dp(this@MainActivity, 16).toFloat()
                setStroke(Ui.dp(this@MainActivity, 1), Ui.MUTED,
                    Ui.dp(this@MainActivity, 5).toFloat(),
                    Ui.dp(this@MainActivity, 4).toFloat())
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this@MainActivity, 56))
        }
        tile.addView(Ui.text(this, "+", 26f, Ui.ORANGE, bold = true).apply {
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        })
        cell.addView(tile)
        return cell
    }

    private fun confirmStart() {
        if (!pomoOn && (!durationChosen || selectedMinutes < 1)) {
            Toast.makeText(this, t("Choose a duration", "সময় বেছে নিন"), Toast.LENGTH_LONG).show()
            return
        }
        if (pomoOn && !Prefs.pomoConfigured(this)) {
            Toast.makeText(this, t("Set your Pomodoro first", "আগে পোমোডোরো সেট করুন"), Toast.LENGTH_LONG).show()
            pomoSheet(); return
        }
        if (!requirePerms()) return
        val focus = Prefs.pomoFocus(this); val rest = Prefs.pomoRest(this); val cycles = Prefs.pomoCycles(this)
        val totalMin = if (pomoOn) cycles * focus + (cycles - 1) * rest else selectedMinutes
        val endAt = System.currentTimeMillis() + totalMin * 60_000L
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        container.addView(Ui.text(this, "YOU ARE ABOUT TO LOCK", 13f, Ui.MUTED, bold = true).apply {
            gravity = Gravity.CENTER; letterSpacing = 0.15f
        })
        container.addView(Ui.spacer(this, 10))
        container.addView(Ui.text(
            this, Ui.fmtDuration(totalMin * 60_000L), 52f, Ui.PEACH, bold = true
        ).apply { gravity = Gravity.CENTER })
        container.addView(Ui.spacer(this, 10))
        container.addView(Ui.text(
            this,
            "Ends at ${Ui.fmtClockTime(endAt)}.\nYou cannot pause or stop this session.",
            15f, Ui.CREAM
        ).apply { gravity = Gravity.CENTER })
        bottomSheet("Start focus", container, "Lock now", {
            startFocus()
            true
        })
    }

    private fun startFocus() {
        if (pomoOn) Prefs.startPomodoro(this, Prefs.pomoFocus(this), Prefs.pomoRest(this), Prefs.pomoCycles(this))
        else Prefs.startSession(this, selectedMinutes)
        FocusService.startIfNeeded(this)
        Toast.makeText(this, "Focus started", Toast.LENGTH_SHORT).show()
        try {
            startActivity(Intent(this, BlockActivity::class.java))
        } catch (_: Exception) { showTab(0) }
    }

    // ---------------- Bag edit / Pause picker ----------------
    private fun searchField(hintText: String): EditText = EditText(this).apply {
        hint = hintText
        setTextColor(Ui.CREAM)
        setHintTextColor(Ui.MUTED)
        background = Ui.rounded(Ui.TILE, 16, this@MainActivity)
        val pad = Ui.dp(this@MainActivity, 16)
        setPadding(pad, pad, pad, pad)
    }

    private fun appCategory(pkg: String): String = try {
        when (packageManager.getApplicationInfo(pkg, 0).category) {
            android.content.pm.ApplicationInfo.CATEGORY_SOCIAL -> "Communication"
            android.content.pm.ApplicationInfo.CATEGORY_PRODUCTIVITY -> "Productivity"
            android.content.pm.ApplicationInfo.CATEGORY_GAME,
            android.content.pm.ApplicationInfo.CATEGORY_VIDEO,
            android.content.pm.ApplicationInfo.CATEGORY_AUDIO,
            android.content.pm.ApplicationInfo.CATEGORY_IMAGE -> "Entertainment"
            android.content.pm.ApplicationInfo.CATEGORY_NEWS,
            android.content.pm.ApplicationInfo.CATEGORY_MAPS -> "Education"
            else -> "Other"
        }
    } catch (_: Exception) { "Other" }

    private fun buildBagEdit(page: LinearLayout) {
        val bagSnapshot = Prefs.bag(this).toSet()
        header(page, "Bag", "${Prefs.bag(this).size}/${Prefs.MAX_BAG} chosen")
        page.addView(Ui.text(
            this,
            "Phone always stays open. Choose up to ${Prefs.MAX_BAG} more apps.",
            14f, Ui.MUTED
        ))
        page.addView(Ui.spacer(this, 14))
        val always = mutableListOf<String>()
        Apps.defaultPhonePackage(this)?.let { always.add(it) }
        for (pkg in always) page.addView(appRow(pkg, trailing = "Always"))
        page.addView(Ui.spacer(this, 8))

        val search = searchField("Search apps")
        page.addView(search)
        page.addView(Ui.spacer(this, 12))
        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(listBox)
        val allApps = Apps.launchable(this).filter { it.first !in always }

        fun render(query: String) {
            listBox.removeAllViews()
            val bag = Prefs.bag(this)
            val filtered = allApps.filter {
                query.isEmpty() || it.second.lowercase().contains(query.lowercase())
            }
            if (filtered.isEmpty()) listBox.addView(Ui.text(this, "No app found", 14f, Ui.MUTED))
            var lastCategory = ""
            for ((pkg, label) in filtered) {
                if (query.isEmpty()) {
                    val cat = appCategory(pkg)
                    if (cat != lastCategory) {
                        lastCategory = cat
                        listBox.addView(Ui.text(this, cat.uppercase(), 12f, Ui.MUTED, bold = true).apply {
                            letterSpacing = 0.14f
                            setPadding(0, Ui.dp(this@MainActivity, 14), 0, Ui.dp(this@MainActivity, 8))
                        })
                    }
                }
                val check = CheckBox(this).apply {
                    isChecked = pkg in bag
                    setOnCheckedChangeListener { _, checked ->
                        if (sessionRunning()) {
                            isChecked = pkg in Prefs.bag(this@MainActivity)
                            Toast.makeText(this@MainActivity, "Bag cannot be edited during a session", Toast.LENGTH_SHORT).show()
                            return@setOnCheckedChangeListener
                        }
                        val current = Prefs.bag(this@MainActivity)
                        if (checked) {
                            if (current.size >= Prefs.MAX_BAG) {
                                isChecked = false
                                Toast.makeText(this@MainActivity, "Bag is full — maximum ${Prefs.MAX_BAG} chosen apps", Toast.LENGTH_SHORT).show()
                                return@setOnCheckedChangeListener
                            }
                            current.add(pkg)
                        } else current.remove(pkg)
                        Prefs.setBag(this@MainActivity, current)
                    }
                }
                listBox.addView(appRow(pkg, labelOverride = label, trailingView = check) {
                    check.isChecked = !check.isChecked
                })
            }
        }
        render("")
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { render(s?.toString()?.trim() ?: "") }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        page.addView(Ui.spacer(this, 8))
        val actionRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        actionRow.addView(Ui.pillButton(this, "Cancel", filled = false) {
            Prefs.setBag(this, bagSnapshot)
            showTab(returnTab)
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = Ui.dp(this@MainActivity, 10) }
        })
        actionRow.addView(Ui.pillButton(this, "Save bag", filled = true) { showTab(returnTab) }.apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        page.addView(actionRow)
    }

    private fun buildPausePicker(page: LinearLayout) {
        header(page, "5-second pause", "${Prefs.pauseApps(this).size} apps")
        page.addView(Ui.text(
            this,
            "These apps wait 5 seconds before opening. Notifications are never paused.",
            14f, Ui.MUTED
        ))
        page.addView(Ui.spacer(this, 14))
        val search = searchField("Search apps")
        page.addView(search)
        page.addView(Ui.spacer(this, 12))
        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(listBox)
        val always = Prefs.alwaysAllowed(this)
        val allApps = Apps.launchable(this).filter { it.first !in always }
        fun render(query: String) {
            listBox.removeAllViews()
            val chosen = Prefs.pauseApps(this)
            val filtered = allApps.filter {
                query.isEmpty() || it.second.lowercase().contains(query.lowercase())
            }
            if (filtered.isEmpty()) listBox.addView(Ui.text(this, "No app found", 14f, Ui.MUTED))
            for ((pkg, label) in filtered) {
                val check = CheckBox(this).apply {
                    isChecked = pkg in chosen
                    setOnCheckedChangeListener { _, checked ->
                        val current = Prefs.pauseApps(this@MainActivity)
                        if (checked) current.add(pkg) else current.remove(pkg)
                        Prefs.setPauseApps(this@MainActivity, current)
                    }
                }
                listBox.addView(appRow(pkg, labelOverride = label, trailingView = check) {
                    check.isChecked = !check.isChecked
                })
            }
        }
        render("")
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { render(s?.toString()?.trim() ?: "") }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
        page.addView(Ui.spacer(this, 8))
        page.addView(Ui.pillButton(this, "Done", filled = true) { showTab(4) })
    }

    private fun appRow(
        pkg: String,
        labelOverride: String? = null,
        trailing: String? = null,
        trailingView: View? = null,
        onClick: (() -> Unit)? = null
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(Ui.CARD, 20, this@MainActivity)
            val pad = Ui.dp(this@MainActivity, 14)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Ui.dp(this@MainActivity, 10) }
            if (onClick != null) {
                isClickable = true
                setOnClickListener { onClick() }
            }
        }
        row.addView(ImageView(this).apply {
            val size = Ui.dp(this@MainActivity, 42)
            layoutParams = LinearLayout.LayoutParams(size, size)
                .apply { rightMargin = Ui.dp(this@MainActivity, 14) }
            Apps.icon(this@MainActivity, pkg)?.let { setImageDrawable(it) }
        })
        row.addView(Ui.text(this, labelOverride ?: Apps.label(this, pkg), 16f, Ui.CREAM).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            maxLines = 1
        })
        if (trailingView != null) row.addView(trailingView)
        else if (trailing != null) row.addView(Ui.text(this, trailing, 13f, Ui.ORANGE, bold = true))
        return row
    }

    // ---------------- Daily limit + open count ----------------
    private fun buildLimit(page: LinearLayout) {
        header(page, "Daily limit", java.text.SimpleDateFormat("EEE, d MMM", java.util.Locale.US).format(java.util.Date()))
        val limits = Prefs.limits(this)
        val openLimits = Prefs.openLimits(this)
        val allPkgs = (limits.keys + openLimits.keys).toSet()
        var usedTotal = 0L
        var limitTotal = 0L
        for ((pkg, mins) in limits) {
            usedTotal += Prefs.usedTodayMin(this, pkg).coerceAtLeast(0)
            limitTotal += mins
        }
        val summary = Ui.card(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
        summary.addView(Ui.text(this, "USED TODAY", 13f, Ui.MUTED, bold = true).apply {
            gravity = Gravity.CENTER; letterSpacing = 0.18f
        })
        summary.addView(Ui.spacer(this, 8))
        summary.addView(Ui.text(this, "$usedTotal min", 56f, Ui.PEACH, bold = true).apply {
            gravity = Gravity.CENTER
        })
        summary.addView(Ui.text(
            this,
            if (limitTotal > 0) "of $limitTotal min total" else "No app limit yet",
            14f, Ui.MUTED
        ).apply { gravity = Gravity.CENTER })
        page.addView(summary)

        if (allPkgs.isEmpty()) {
            val empty = Ui.card(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
            empty.addView(Ui.text(this, "◔", 52f, Ui.ORANGE, bold = true).apply { gravity = Gravity.CENTER })
            empty.addView(Ui.spacer(this, 8))
            empty.addView(Ui.text(this, "No limits yet", 18f, Ui.CREAM, bold = true).apply { gravity = Gravity.CENTER })
            empty.addView(Ui.spacer(this, 4))
            empty.addView(Ui.text(
                this, "Add a daily time or open-count limit for an app. When it runs out, the app stays blocked until midnight.",
                14f, Ui.MUTED
            ).apply { gravity = Gravity.CENTER })
            Ui.entrance(empty)
            page.addView(empty)
        }
        for (pkg in allPkgs.sortedBy { Apps.label(this, it).lowercase() }) {
            val mins = limits[pkg] ?: 0
            val openLimit = openLimits[pkg] ?: 0
            val usedRaw = Prefs.usedTodayMin(this, pkg)
            val used = usedRaw.coerceAtLeast(0)
            val usageUnavailable = usedRaw < 0
            val approaching = mins > 0 && !usageUnavailable && used >= mins * 0.8 && used < mins
            val opens = Prefs.opensToday(this, pkg)
            val reached = (mins > 0 && used >= mins) || (openLimit > 0 && opens > openLimit)
            val card = Ui.card(this)
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(ImageView(this).apply {
                val size = Ui.dp(this@MainActivity, 36)
                layoutParams = LinearLayout.LayoutParams(size, size)
                    .apply { rightMargin = Ui.dp(this@MainActivity, 12) }
                Apps.icon(this@MainActivity, pkg)?.let { setImageDrawable(it) }
            })
            top.addView(Ui.text(this, Apps.label(this, pkg), 17f, Ui.CREAM, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                maxLines = 1
            })
            top.addView(Ui.text(
                this,
                when {
                    reached -> "Blocked today"
                    usageUnavailable && mins > 0 -> "Usage unavailable"
                    approaching -> "Almost there · ${mins - used} min left"
                    mins > 0 -> "${mins - used} min left"
                    else -> "${(openLimit - opens).coerceAtLeast(0)} opens left"
                },
                13f, when { reached -> Ui.RED; approaching -> Ui.WARNING; else -> Ui.MUTED },
                bold = reached || approaching
            ))
            card.addView(top)
            if (mins > 0) {
                card.addView(Ui.spacer(this, 12))
                card.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = mins.coerceAtLeast(1)
                    progress = used.toInt().coerceAtMost(max)
                    progressTintList = android.content.res.ColorStateList.valueOf(
                        when { reached -> Ui.RED; approaching -> Ui.WARNING; else -> Ui.ORANGE }
                    )
                    progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Ui.TILE)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this@MainActivity, 10)
                    )
                })
                card.addView(Ui.spacer(this, 8))
                card.addView(Ui.text(this, "$used of $mins min", 13f, Ui.MUTED))
            }
            if (openLimit > 0) {
                card.addView(Ui.spacer(this, 4))
                card.addView(Ui.text(this, "Opened $opens of $openLimit times today", 13f, Ui.MUTED))
            }
            card.isClickable = true
            card.setOnClickListener {
                if (reached) {
                    Toast.makeText(this, "Limit reached — cannot change it today", Toast.LENGTH_SHORT).show()
                } else requireUnlock { limitSheet(pkg) }
            }
            page.addView(card)
        }

        val addLimitBtn = Ui.bigButton(this, "+  Add app limit") {
            if (requirePerms()) requireUnlock { showTab(6) }
        }
        tourTargets["limitAdd"] = addLimitBtn
        page.addView(addLimitBtn)
        page.addView(websiteCard(refreshTab = 1))
    }

    /** Blocked websites: same card in Limit and Settings. */
    private fun websiteCard(refreshTab: Int): LinearLayout {
        val webCard = Ui.card(this)
        webCard.addView(Ui.text(this, "Blocked websites", 17f, Ui.CREAM, bold = true))
        webCard.addView(Ui.spacer(this, 6))
        webCard.addView(settingRow("Block websites", "", toggle = Switch(this).apply {
            isChecked = Prefs.websiteBlockOn(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setWebsiteBlockOn(this@MainActivity, v) }
        }))
        webCard.addView(Ui.text(
            this,
            "Blocked everywhere — browsers and links inside apps, even without a focus session.",
            13f, Ui.MUTED
        ))
        webCard.addView(Ui.spacer(this, 12))
        val sites = Prefs.websites(this)
        if (sites.isEmpty()) {
            webCard.addView(Ui.text(this, "No websites blocked yet", 14f, Ui.MUTED))
            webCard.addView(Ui.spacer(this, 10))
        }
        for (site in sites) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(Ui.text(this, site, 15f, Ui.CREAM).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            row.addView(Ui.pillButton(this, "✕", filled = false) {
                val l = Prefs.websites(this); l.remove(site)
                Prefs.setWebsites(this, l); showTab(refreshTab)
            }.apply {
                minHeight = Ui.dp(this@MainActivity, 40)
                setPadding(Ui.dp(this@MainActivity, 14), Ui.dp(this@MainActivity, 8),
                    Ui.dp(this@MainActivity, 14), Ui.dp(this@MainActivity, 8))
            })
            webCard.addView(row)
            webCard.addView(Ui.spacer(this, 8))
        }
        webCard.addView(Ui.pillButton(this, "+ Add website", filled = true) {
            addWebsiteSheet(refreshTab)
        })
        return webCard
    }

    private fun buildLimitPicker(page: LinearLayout) {
        header(page, "Add limit", "Pick app")
        val search = searchField("Search apps")
        page.addView(search)
        page.addView(Ui.spacer(this, 12))
        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        page.addView(listBox)
        val always = Prefs.alwaysAllowed(this)
        val allApps = Apps.launchable(this).filter { it.first !in always }
        fun render(query: String) {
            listBox.removeAllViews()
            val filtered = allApps.filter {
                query.isEmpty() || it.second.lowercase().contains(query.lowercase())
            }
            for ((pkg, label) in filtered) {
                val existing = Prefs.limitFor(this, pkg)
                val openExisting = Prefs.openLimitFor(this, pkg)
                listBox.addView(appRow(
                    pkg, labelOverride = label,
                    trailing = when {
                        existing > 0 && openExisting > 0 -> "$existing min · $openExisting opens"
                        existing > 0 -> "$existing min"
                        openExisting > 0 -> "$openExisting opens"
                        else -> null
                    }
                ) { limitSheet(pkg) })
            }
            if (filtered.isEmpty()) listBox.addView(Ui.text(this, "No app found", 14f, Ui.MUTED))
        }
        render("")
        search.addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) { render(s?.toString()?.trim() ?: "") }
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })
    }

    /** Limit sheet: wheel picker for daily time + open count. 0 = off. */
    private fun limitSheet(pkg: String) {
        val existing = Prefs.limitFor(this, pkg)
        val openExisting = Prefs.openLimitFor(this, pkg)
        var mins = existing
        val openValues = listOf(0, 3, 5, 8, 10, 15, 20, 30, 50)
        val openWheel = wheel(
            openValues.map { if (it == 0) "Off" else "$it" },
            openValues.indexOf(openExisting).coerceAtLeast(0)
        )
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: Dialog
        box.addView(Ui.text(this, "Daily time limit", 14f, Ui.MUTED, bold = true))
        box.addView(Ui.spacer(this, 8))
        lateinit var timeBtn: TextView
        timeBtn = Ui.pillButton(
            this,
            if (mins == 0) "Set daily time" else "Daily time · ${Ui.fmtMinutes(mins.toLong())}",
            filled = mins > 0
        ) {
            durationSheet("${Apps.label(this, pkg)} daily limit", mins, 480, allowOff = true) { v ->
                mins = v
                timeBtn.text = if (mins == 0) "Set daily time" else "Daily time · ${Ui.fmtMinutes(mins.toLong())}"
                timeBtn.background = if (mins > 0) Ui.orangeGradient(999, this) else Ui.rounded(Ui.TILE, 999, this)
                timeBtn.setTextColor(if (mins > 0) Ui.DARK_TEXT else Ui.CREAM)
            }
        }
        timeBtn.contentDescription = "Set daily time limit with wheel picker"
        box.addView(timeBtn)
        box.addView(Ui.spacer(this, 14))
        box.addView(Ui.text(this, "Opens per day", 14f, Ui.MUTED, bold = true))
        box.addView(wheelRow(listOf(openWheel to "Opens")))
        box.addView(Ui.text(
            this, "When the limit runs out, ${Apps.label(this, pkg)} stays blocked until midnight.",
            13f, Ui.MUTED
        ))
        if (existing > 0 || openExisting > 0) {
            box.addView(Ui.spacer(this, 12))
            box.addView(Ui.pillButton(this, "Remove limit", filled = false) {
                Prefs.setLimit(this, pkg, 0)
                Prefs.setOpenLimit(this, pkg, 0)
                dialog.dismiss()
                showTab(1)
            })
        }
        dialog = bottomSheet("${Apps.label(this, pkg)} limit", box, "Save", {
            val opens = openValues[openWheel.value]
            if (mins == 0 && opens == 0) {
                Toast.makeText(this, "Set a time or open limit", Toast.LENGTH_SHORT).show()
                false
            } else {
                Prefs.setLimit(this, pkg, mins.coerceAtMost(480))
                Prefs.setOpenLimit(this, pkg, opens)
                showTab(1)
                true
            }
        })
    }

    // ---------------- Routine ----------------
    private fun buildRoutine(page: LinearLayout) {
        val routines = Prefs.routines(this)
        val onCount = routines.count { it.on }
        header(page, "Routines", "$onCount / ${routines.size} on")
        page.addView(Ui.text(this, "Apps are blocked automatically at these times.", 14f, Ui.MUTED))
        page.addView(Ui.spacer(this, 14))

        if (routines.isNotEmpty()) {
            fun routineMinutes(r: Routine): Long =
                (if (r.endMin > r.startMin) r.endMin - r.startMin
                else r.endMin - r.startMin + 1440).toLong()
            val weeklyMin = routines.filter { it.on }
                .sumOf { routineMinutes(it) * it.days.size }
            val summaryRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = Ui.dp(this@MainActivity, 14) }
            }
            val summaryStats = listOf(
                "$onCount" to "on now",
                "${routines.size}" to "routines",
                Ui.fmtMinutes(weeklyMin) to "blocked / week"
            )
            for ((value, label) in summaryStats) {
                val col = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = Ui.rounded(Ui.TILE, 20, this@MainActivity)
                    setPadding(0, Ui.dp(this@MainActivity, 14), 0, Ui.dp(this@MainActivity, 14))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { rightMargin = Ui.dp(this@MainActivity, 8) }
                }
                col.addView(Ui.text(this, value, 20f, Ui.PEACH, bold = true).apply {
                    gravity = Gravity.CENTER
                })
                col.addView(Ui.text(this, label, 12f, Ui.MUTED).apply {
                    gravity = Gravity.CENTER
                })
                summaryRow.addView(col)
            }
            page.addView(summaryRow)
        }

        val next = Prefs.nextRoutine(this)
        if (next != null) {
            val nextCard = Ui.card(this, Ui.ELEVATED)
            nextCard.addView(Ui.text(this, "NEXT ROUTINE", 12f, Ui.ORANGE, bold = true).apply {
                letterSpacing = 0.16f
            })
            nextCard.addView(Ui.spacer(this, 6))
            nextCard.addView(Ui.text(
                this, "${next.third} · ${Ui.fmtClockTime(next.first)}",
                19f, Ui.CREAM, bold = true
            ))
            val inMin = ((next.first - System.currentTimeMillis()) / 60_000L)
                .coerceAtLeast(0)
            nextCard.addView(Ui.text(
                this,
                "Starts in ${Ui.fmtMinutes(inMin)} · blocks until " +
                    "${Ui.fmtClockTime(next.second)} · warning 5 min before",
                13f, Ui.MUTED
            ))
            page.addView(nextCard)
        }

        if (routines.isEmpty()) {
            val card = Ui.card(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
            card.addView(TreeView(this).apply {
                growth = 0.35f
                val size = Ui.dp(this@MainActivity, 96)
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
            })
            card.addView(Ui.text(this, "No routine yet", 18f, Ui.CREAM, bold = true).apply {
                gravity = Gravity.CENTER
            })
            card.addView(Ui.spacer(this, 4))
            card.addView(Ui.text(
                this, "Create a routine and BlockOn will block apps automatically — class time, study time, sleep.",
                14f, Ui.MUTED
            ).apply { gravity = Gravity.CENTER })
            Ui.entrance(card)
            page.addView(card)
        }
        routines.forEachIndexed { index, r ->
            val card = Ui.card(this)
            val topRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            topRow.addView(Ui.text(this, r.name, 18f, Ui.CREAM, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            })
            topRow.addView(Ui.text(
                this, if (r.on) "Active" else "Off", 12f,
                if (r.on) Ui.ORANGE else Ui.MUTED, bold = true
            ).apply {
                background = Ui.rounded(Ui.TILE, 999, this@MainActivity)
                setPadding(Ui.dp(this@MainActivity, 10), Ui.dp(this@MainActivity, 5),
                    Ui.dp(this@MainActivity, 10), Ui.dp(this@MainActivity, 5))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = Ui.dp(this@MainActivity, 8) }
            })
            topRow.addView(Switch(this).apply {
                isChecked = r.on
                contentDescription = "${r.name} routine on or off"
                setOnCheckedChangeListener { _, v ->
                    if (sessionRunning()) {
                        isChecked = r.on
                        Toast.makeText(this@MainActivity, "Routines cannot be edited during a session", Toast.LENGTH_SHORT).show()
                        return@setOnCheckedChangeListener
                    }
                    val list = Prefs.routines(this@MainActivity)
                    if (index in list.indices) {
                        list[index].on = v
                        Prefs.setRoutines(this@MainActivity, list)
                        showTab(2)
                    }
                }
            })
            card.addView(topRow)
            card.addView(Ui.spacer(this, 6))
            card.addView(Ui.text(
                this,
                "${Ui.fmtClockMin(r.startMin)} - ${Ui.fmtClockMin(r.endMin)}",
                26f, Ui.PEACH, bold = true
            ))
            card.addView(Ui.spacer(this, 10))
            // Day chips Sa Su Mo Tu We Th Fr (edit days in the sheet).
            val dayRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            val dayOrder = listOf(7 to "Sa", 1 to "Su", 2 to "Mo", 3 to "Tu",
                4 to "We", 5 to "Th", 6 to "Fr")
            for ((day, label) in dayOrder) {
                val on = day in r.days
                dayRow.addView(Ui.text(
                    this, label, 12f, if (on) Ui.DARK_TEXT else Ui.MUTED, bold = on
                ).apply {
                    gravity = Gravity.CENTER
                    background = if (on) Ui.orangeGradient(999, this@MainActivity)
                        else Ui.rounded(Ui.TILE, 999, this@MainActivity)
                    setPadding(0, Ui.dp(this@MainActivity, 8), 0, Ui.dp(this@MainActivity, 8))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        .apply { rightMargin = Ui.dp(this@MainActivity, 4) }
                })
            }
            card.addView(dayRow)
            card.addView(Ui.spacer(this, 10))
            val durationMin = (if (r.endMin > r.startMin) r.endMin - r.startMin
                else r.endMin - r.startMin + 1440).toLong()
            card.addView(Ui.text(
                this,
                "${Ui.fmtMinutes(durationMin)} block · ${daysLabel(r.days)}",
                13f, Ui.MUTED
            ))
            card.addView(Ui.spacer(this, 12))
            val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            btnRow.addView(Ui.pillButton(this, "Edit", filled = false) {
                if (sessionRunning()) {
                    Toast.makeText(this, "Routines cannot be edited during a session", Toast.LENGTH_SHORT).show()
                } else requireUnlock { routineSheet(index) }
            }.apply {
                minHeight = Ui.dp(this@MainActivity, 44)
                setPadding(0, Ui.dp(this@MainActivity, 11), 0, Ui.dp(this@MainActivity, 11))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = Ui.dp(this@MainActivity, 8) }
            })
            btnRow.addView(Ui.pillButton(this, "Delete", filled = false) {
                if (sessionRunning()) {
                    Toast.makeText(this, "Routines cannot be edited during a session", Toast.LENGTH_SHORT).show()
                    return@pillButton
                }
                requireUnlock {
                    val list = Prefs.routines(this)
                    if (index in list.indices) {
                        list.removeAt(index)
                        Prefs.setRoutines(this, list)
                    }
                    showTab(2)
                }
            }.apply {
                minHeight = Ui.dp(this@MainActivity, 44)
                setPadding(0, Ui.dp(this@MainActivity, 11), 0, Ui.dp(this@MainActivity, 11))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            card.addView(btnRow)
            page.addView(card)
        }

        if (routines.size < Prefs.MAX_ROUTINES) {
            val newRoutineBtn = Ui.bigButton(this, "+  New routine") {
                if (sessionRunning()) {
                    Toast.makeText(this, "Routines cannot be edited during a session", Toast.LENGTH_SHORT).show()
                } else if (requirePerms()) requireUnlock { routineSheet(-1) }
            }
            tourTargets["routineNew"] = newRoutineBtn
            page.addView(newRoutineBtn)
        } else {
            page.addView(Ui.text(this, "Maximum ${Prefs.MAX_ROUTINES} routines", 13f, Ui.MUTED).apply {
                gravity = Gravity.CENTER
            })
        }
    }

    private fun rangesOverlap(aStart: Int, aEnd: Int, bStart: Int, bEnd: Int): Boolean {
        fun segments(start: Int, end: Int): List<IntRange> =
            if (end > start) listOf(start until end) else listOf(start until 1440, 0 until end)
        return segments(aStart, aEnd).any { a ->
            segments(bStart, bEnd).any { b -> a.first < b.last + 1 && b.first < a.last + 1 }
        }
    }

    private fun daysLabel(days: Set<Int>): String {
        if (days.size == 7) return "Every day"
        val names = mapOf(1 to "Su", 2 to "Mo", 3 to "Tu", 4 to "We", 5 to "Th", 6 to "Fr", 7 to "Sa")
        val order = listOf(7, 1, 2, 3, 4, 5, 6) // Sa Su Mo Tu We Th Fr
        return order.filter { it in days }.joinToString(" ") { names[it] ?: "" }
    }

    private fun routineSheet(editIndex: Int) {
        val existing = if (editIndex >= 0) Prefs.routines(this).getOrNull(editIndex) else null
        val nameInput = EditText(this).apply {
            hint = "Name (Morning Study, Sleep…)"
            setText(existing?.name ?: "")
            setTextColor(Ui.CREAM)
            setHintTextColor(Ui.MUTED)
            background = Ui.rounded(Ui.TILE, 16, this@MainActivity)
            val pad = Ui.dp(this@MainActivity, 16)
            setPadding(pad, pad, pad, pad)
        }
        val days = (existing?.days ?: mutableSetOf(1, 2, 3, 4, 5, 6, 7)).toMutableSet()
        var startMin = existing?.startMin ?: 21 * 60
        var endMin = existing?.endMin ?: 23 * 60

        val container = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(nameInput)
        container.addView(Ui.spacer(this, 14))

        // Day buttons with full labels: Sa Su Mo Tu We Th Fr
        val dayRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val dayOrder = listOf(7 to "Sa", 1 to "Su", 2 to "Mo", 3 to "Tu", 4 to "We", 5 to "Th", 6 to "Fr")
        for ((day, label) in dayOrder) {
            lateinit var chip: TextView
            chip = Ui.pillButton(this, label, filled = day in days) {
                if (day in days) days.remove(day) else days.add(day)
                chip.background = if (day in days) Ui.orangeGradient(999, this)
                    else Ui.rounded(Ui.TILE, 999, this)
                chip.setTextColor(if (day in days) Ui.DARK_TEXT else Ui.CREAM)
            }
            chip.textSize = 13f
            chip.setPadding(0, Ui.dp(this@MainActivity, 13), 0, Ui.dp(this@MainActivity, 13))
            chip.minimumHeight = Ui.dp(this@MainActivity, 48)
            chip.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = Ui.dp(this@MainActivity, 4) }
            dayRow.addView(chip)
        }
        container.addView(dayRow)
        container.addView(Ui.spacer(this, 16))

        lateinit var startBtn: TextView
        lateinit var endBtn: TextView
        startBtn = Ui.pillButton(this, "Start ${Ui.fmtClockMin(startMin)}", filled = false) {
            clockSheet("Routine start", startMin) { v ->
                startMin = v
                startBtn.text = "Start ${Ui.fmtClockMin(startMin)}"
            }
        }
        endBtn = Ui.pillButton(this, "End ${Ui.fmtClockMin(endMin)}", filled = false) {
            clockSheet("Routine end", endMin) { v ->
                endMin = v
                endBtn.text = "End ${Ui.fmtClockMin(endMin)}"
            }
        }
        val timeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        startBtn.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            .apply { rightMargin = Ui.dp(this@MainActivity, 8) }
        endBtn.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        timeRow.addView(startBtn); timeRow.addView(endBtn)
        container.addView(timeRow)
        container.addView(Ui.spacer(this, 8))
        container.addView(Ui.text(this, "End before start = crosses midnight.", 12f, Ui.MUTED))

        bottomSheet(
            if (existing == null) "New routine" else "Edit routine",
            container, "Save", {
                if (days.isEmpty()) {
                    Toast.makeText(this, "Select at least one day", Toast.LENGTH_SHORT).show()
                    false
                } else if (startMin == endMin) {
                    Toast.makeText(this, "Start and end cannot be the same", Toast.LENGTH_SHORT).show()
                    false
                } else {
                    val name = nameInput.text.toString().trim().ifEmpty { "Routine" }
                    // Overlap warning: overlapping routines are merged automatically.
                    val overlaps = Prefs.routines(this).withIndex().any { (i, other) ->
                        i != editIndex && other.on && other.days.intersect(days).isNotEmpty() &&
                            rangesOverlap(startMin, endMin, other.startMin, other.endMin)
                    }
                    if (overlaps) Toast.makeText(
                        this, "Overlaps another routine — they will merge into one block",
                        Toast.LENGTH_LONG
                    ).show()
                    val list = Prefs.routines(this)
                    val routine = Routine(name, days, startMin, endMin, existing?.on ?: true)
                    if (editIndex in list.indices) list[editIndex] = routine
                    else if (list.size < Prefs.MAX_ROUTINES) list.add(routine)
                    Prefs.setRoutines(this, list)
                    showTab(2)
                    true
                }
            }
        )
    }

    // ---------------- Stats (all analytics live here, not Home) ----------------
    private fun buildStats(page: LinearLayout) {
        val periodNames = listOf("Today", "This Week", "This Month")
        header(page, "Stats", periodNames[statsPeriod])

        // Period selector
        val periodRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Ui.rounded(Ui.TILE, 999, this@MainActivity)
            val pad = Ui.dp(this@MainActivity, 5)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Ui.dp(this@MainActivity, 14) }
        }
        periodNames.forEachIndexed { i, name ->
            periodRow.addView(Ui.pillButton(this, name, filled = i == statsPeriod) {
                statsPeriod = i
                showTab(3)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = Ui.dp(this@MainActivity, 4) }
                contentDescription = "Show $name statistics"
            })
        }
        page.addView(periodRow)

        val days = when (statsPeriod) { 0 -> 1; 1 -> 7; else -> 30 }
        val series = Prefs.dailySeries(this, if (days == 1) 7 else days)
        val periodTotal = if (days == 1) Prefs.statsForDay(this, System.currentTimeMillis())
            else series.sumOf { it.second }
        val streak = Prefs.streak(this)
        val sessions = Prefs.completions(this)
        val history = Prefs.history(this)
        val avgMin = if (history.isNotEmpty()) history.map { it.minutes }.average().toLong() else 0L

        val card = Ui.card(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
        card.addView(Ui.text(
            this,
            when (statsPeriod) { 0 -> "FOCUSED TODAY"; 1 -> "FOCUSED THIS WEEK"; else -> "FOCUSED THIS MONTH" },
            13f, Ui.MUTED, bold = true
        ).apply { gravity = Gravity.CENTER; letterSpacing = 0.18f })
        card.addView(Ui.spacer(this, 8))
        card.addView(Ui.text(this, Ui.fmtMinutes(periodTotal), 54f, Ui.CREAM, bold = true).apply {
            gravity = Gravity.CENTER
        })
        card.addView(Ui.spacer(this, 16))

        val dayLetters = arrayOf("S", "M", "T", "W", "T", "F", "S")
        val chartValues = series.map { it.second }
        val chartLabels = series.map { (ts, _) ->
            val c = Calendar.getInstance(); c.timeInMillis = ts
            if (days == 30) "${c.get(Calendar.DAY_OF_MONTH)}"
            else dayLetters[c.get(Calendar.DAY_OF_WEEK) - 1]
        }
        val selectedLabel = Ui.text(this, "Tap a bar to see that day", 13f, Ui.MUTED).apply {
            gravity = Gravity.CENTER
        }
        val chart = BarChartView(this).apply {
            values = chartValues
            labels = chartLabels
            selectedIndex = chartValues.lastIndex
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this@MainActivity, 190)
            )
            onSelect = { idx ->
                val (ts, value) = series[idx]
                val date = java.text.SimpleDateFormat("EEE, d MMM", java.util.Locale.US)
                    .format(java.util.Date(ts))
                selectedLabel.text = "$date · ${Ui.fmtMinutes(value)} focused"
                selectedLabel.setTextColor(Ui.ORANGE)
            }
        }
        tourTargets["statsChart"] = chart
        if (periodTotal == 0L) {
            selectedLabel.text = "No focus yet in this period. Finish a session and it will show here."
        }
        card.addView(chart)
        card.addView(Ui.spacer(this, 8))
        card.addView(selectedLabel)
        Ui.entrance(card)
        page.addView(card)

        val statsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val statCards = listOf(
            Triple("$streak", "Day streak", true),
            Triple("$sessions", "sessions", false),
            Triple(if (avgMin > 0) Ui.fmtMinutes(avgMin) else "—", "Average session", false)
        )
        for ((value, label, highlight) in statCards) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = Ui.rounded(if (highlight) Ui.ORANGE else Ui.TILE, 24, this@MainActivity)
                setPadding(0, Ui.dp(this@MainActivity, 18), 0, Ui.dp(this@MainActivity, 18))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = Ui.dp(this@MainActivity, 10) }
            }
            col.addView(Ui.text(
                this, value, 25f, if (highlight) Ui.DARK_TEXT else Ui.CREAM, bold = true
            ).apply { gravity = Gravity.CENTER })
            col.addView(Ui.text(
                this, label, 13f, if (highlight) Ui.DARK_TEXT else Ui.MUTED
            ).apply { gravity = Gravity.CENTER })
            statsRow.addView(col)
        }
        page.addView(statsRow)
        page.addView(Ui.spacer(this, 14))

        // Badge + tree (achievements)
        val badgeCard = Ui.card(this)
        val (badgeIcon, badgeLabel) = Prefs.badge(this)
        val badgeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        badgeRow.addView(TreeView(this).apply {
            growth = when {
                sessions >= 25 -> 1f
                sessions >= 10 -> 0.8f
                sessions >= 5 -> 0.55f
                sessions >= 1 -> 0.3f
                else -> 0.05f
            }
            val size = Ui.dp(this@MainActivity, 72)
            layoutParams = LinearLayout.LayoutParams(size, size)
                .apply { rightMargin = Ui.dp(this@MainActivity, 14) }
        })
        val badgeTexts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        badgeTexts.addView(Ui.text(this, "$badgeIcon  Achievement", 17f, Ui.CREAM, bold = true))
        badgeTexts.addView(Ui.text(this, badgeLabel, 14f, Ui.MUTED))
        badgeRow.addView(badgeTexts)
        badgeCard.addView(badgeRow)
        page.addView(badgeCard)

        // Most blocked (blocked attempts, not usage)
        val most = Prefs.mostBlocked(this, days)
        val mostCard = Ui.card(this)
        mostCard.addView(Ui.text(this, "Most blocked", 17f, Ui.CREAM, bold = true))
        mostCard.addView(Ui.spacer(this, 4))
        if (most != null) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(ImageView(this).apply {
                val size = Ui.dp(this@MainActivity, 38)
                layoutParams = LinearLayout.LayoutParams(size, size)
                    .apply { rightMargin = Ui.dp(this@MainActivity, 12) }
                Apps.icon(this@MainActivity, most.first)?.let { setImageDrawable(it) }
            })
            row.addView(Ui.text(
                this,
                "${Apps.label(this, most.first)} · ${most.second} blocked ${if (most.second == 1) "try" else "tries"}",
                15f, Ui.MUTED
            ))
            mostCard.addView(row)
        } else {
            mostCard.addView(Ui.text(this, "Nothing blocked in this period yet", 14f, Ui.MUTED))
        }
        page.addView(mostCard)

        // Focus history (real recorded sessions)
        val historyCard = Ui.card(this)
        historyCard.addView(Ui.text(this, "Focus history", 17f, Ui.CREAM, bold = true))
        historyCard.addView(Ui.spacer(this, 8))
        if (history.isEmpty()) {
            historyCard.addView(Ui.text(
                this,
                "No completed session recorded yet. Finish a session and it will appear here.",
                14f, Ui.MUTED
            ))
        } else {
            for (entry in history.take(10)) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, Ui.dp(this@MainActivity, 9), 0, Ui.dp(this@MainActivity, 9))
                }
                val dateText = java.text.SimpleDateFormat("EEE, d MMM · h:mm a", java.util.Locale.US)
                    .format(java.util.Date(entry.startTs))
                row.addView(Ui.text(this, dateText, 14f, Ui.CREAM).apply {
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                })
                row.addView(Ui.text(
                    this, "${entry.type} · ${Ui.fmtMinutes(entry.minutes.toLong())} ✓",
                    13f, Ui.ORANGE, bold = true
                ))
                historyCard.addView(row)
            }
        }
        page.addView(historyCard)
    }


    // ---------------- About Developer ----------------
    private fun openLink(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(this, "Could not open link", Toast.LENGTH_SHORT).show()
        }
    }

    private fun linkButton(label: String, url: String, filled: Boolean = false): TextView =
        Ui.pillButton(this, label, filled = filled) { openLink(url) }.apply {
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply {
                leftMargin = Ui.dp(this@MainActivity, 4)
                rightMargin = Ui.dp(this@MainActivity, 4)
                bottomMargin = Ui.dp(this@MainActivity, 8)
            }
        }


    private fun copyDonateNumber(method: String) {
        val number = Prefs.DONATION_NUMBER
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("BlockOn donate number", number))
        Toast.makeText(this, "Number copied — Send Money via $method", Toast.LENGTH_LONG).show()
    }

    /** Clean WhatsApp Channel card: join for updates. Shown in About and the Donate sheet. */
    private fun whatsappUpdatesView(): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(Ui.TILE, 20, this@MainActivity)
            val pad = Ui.dp(this@MainActivity, 16)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(this@MainActivity, 12) }
        }
        card.addView(Ui.text(this, "🔔 Get updates", 16f, Ui.CREAM, bold = true))
        card.addView(Ui.spacer(this, 4))
        card.addView(Ui.text(
            this,
            "Join our WhatsApp Channel for BlockOn updates, new features and release news.",
            13f, Ui.MUTED
        ))
        card.addView(Ui.spacer(this, 12))
        card.addView(Ui.pillButton(this, "Join WhatsApp Channel", filled = true) {
            openLink("https://whatsapp.com/channel/0029Vb9hs0ZAInPjTiDNqH3X")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
            contentDescription = "Join WhatsApp Channel for BlockOn updates"
        })
        return card
    }

    /** Clean Donate card: shown in Settings About. */
    private fun donateView(): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(Ui.TILE, 20, this@MainActivity)
            val pad = Ui.dp(this@MainActivity, 16)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(this@MainActivity, 12) }
        }
        card.addView(Ui.text(this, "❤️ Support BlockOn", 16f, Ui.CREAM, bold = true))
        card.addView(Ui.spacer(this, 4))
        card.addView(Ui.text(
            this,
            "BlockOn is completely free for everyone — no ads, no locked features, no account. We give this service for free to help you break phone addiction and protect your focus. Your small donation helps keep BlockOn free and supports new features for students.",
            13f, Ui.MUTED
        ))
        card.addView(Ui.spacer(this, 8))
        card.addView(Ui.text(
            this,
            "Send Money via bKash, Nagad or Rocket to this number:",
            13f, Ui.CREAM
        ))
        card.addView(Ui.spacer(this, 10))
        card.addView(Ui.pillButton(this, "${Prefs.DONATION_NUMBER}  ·  Tap to copy", filled = true) {
            copyDonateNumber("bKash, Nagad or Rocket")
        }.apply {
            textSize = 19f
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
            contentDescription = "Donate number ${Prefs.DONATION_NUMBER}. Tap to copy."
        })
        card.addView(Ui.spacer(this, 10))
        val methods = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (method in listOf("bKash", "Nagad", "Rocket")) {
            methods.addView(Ui.pillButton(this, method, filled = false) {
                copyDonateNumber(method)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
                ).apply {
                    leftMargin = Ui.dp(this@MainActivity, 4)
                    rightMargin = Ui.dp(this@MainActivity, 4)
                }
                contentDescription = "Copy number for $method Send Money"
            })
        }
        card.addView(methods)
        card.addView(Ui.spacer(this, 8))
        card.addView(Ui.text(
            this, "Tap a method to copy the number, then use Send Money in that app. Thank you!",
            12f, Ui.MUTED
        ).apply { gravity = Gravity.CENTER })
        return card
    }

    /** Full About Developer block: used in Settings. */
    private fun aboutDeveloperView(): LinearLayout {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        box.addView(ImageView(this).apply {
            contentDescription = "Miskatul Islam Miskat"
            setImageResource(R.drawable.developer_photo)
            scaleType = ImageView.ScaleType.CENTER_CROP
            val size = Ui.dp(this@MainActivity, 108)
            layoutParams = LinearLayout.LayoutParams(size, size)
                .apply { gravity = Gravity.CENTER_HORIZONTAL; bottomMargin = Ui.dp(this@MainActivity, 12) }
        })
        box.addView(Ui.text(this, "Miskatul Islam Miskat", 21f, Ui.CREAM, bold = true).apply {
            gravity = Gravity.CENTER
        })
        box.addView(Ui.spacer(this, 4))
        box.addView(Ui.text(this, "Student · Learner · Tech Enthusiast", 13f, Ui.ORANGE, bold = true).apply {
            gravity = Gravity.CENTER
        })
        box.addView(Ui.spacer(this, 8))
        box.addView(Ui.text(
            this,
            "I build simple, useful apps for students — BlockOn for focus and study, MCQix for HSC preparation.",
            14f, Ui.MUTED
        ).apply { gravity = Gravity.CENTER })
        box.addView(Ui.spacer(this, 16))
        box.addView(Ui.pillButton(this, "🌐 miskatulmiskat.pages.dev", filled = true) {
            openLink("https://miskatulmiskat.pages.dev/")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Ui.dp(this@MainActivity, 8) }
            contentDescription = "Open Miskatul Miskat website"
        })
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row1.addView(linkButton("Facebook", "https://www.facebook.com/miskatulmiskatt"))
        row1.addView(linkButton("Instagram", "https://www.instagram.com/miskat_insta"))
        box.addView(row1)
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        row2.addView(linkButton("TikTok", "https://www.tiktok.com/@miskatul_miskat"))
        row2.addView(linkButton("Email", "mailto:mail.miskatt@gmail.com"))
        box.addView(row2)

        // Small, quiet MCQix promotion — only here, never a popup.
        val mcqix = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = Ui.rounded(Ui.TILE, 20, this@MainActivity)
            val pad = Ui.dp(this@MainActivity, 16)
            setPadding(pad, pad, pad, pad)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(this@MainActivity, 8) }
        }
        mcqix.addView(Ui.text(this, "📚 MCQix – HSC Prep App", 16f, Ui.CREAM, bold = true))
        mcqix.addView(Ui.spacer(this, 4))
        mcqix.addView(Ui.text(
            this, "HSC MCQ + CQ practice, subjects and exam tests — free.",
            13f, Ui.MUTED
        ))
        mcqix.addView(Ui.spacer(this, 12))
        mcqix.addView(Ui.pillButton(this, "Open MCQix", filled = true) {
            openLink("https://mcqix.pages.dev/")
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        })
        box.addView(mcqix)
        box.addView(whatsappUpdatesView())
        box.addView(donateView())
        return box
    }


    // ---------------- Notification inbox (remote announcements) ----------------
    private fun showInboxSheet() {
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val status = Ui.text(this, "Checking for updates…", 13f, Ui.MUTED)
        body.addView(status)
        body.addView(Ui.spacer(this, 10))
        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(listBox)
        lateinit var dialog: Dialog
        fun render() {
            listBox.removeAllViews()
            val items = Inbox.cached(this)
            val read = Inbox.readIds(this)
            if (items.isEmpty()) {
                listBox.addView(Ui.text(this, "No notifications yet. New BlockOn updates will appear here.", 14f, Ui.MUTED))
            }
            for (item in items) {
                val isRead = item.id in read
                val card = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    background = Ui.rounded(Ui.TILE, 18, this@MainActivity)
                    val pad = Ui.dp(this@MainActivity, 14)
                    setPadding(pad, pad, pad, pad)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = Ui.dp(this@MainActivity, 10) }
                    isClickable = true
                    contentDescription = item.title + if (isRead) "" else ", unread"
                    Ui.pressFeedback(this)
                    setOnClickListener {
                        Inbox.markRead(this@MainActivity, item.id)
                        dialog.dismiss()
                        showInboxDetail(item)
                    }
                }
                card.addView(Ui.text(
                    this, (if (isRead) "" else "● ") + item.title, 15f,
                    if (isRead) Ui.MUTED else Ui.CREAM, bold = !isRead
                ).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
                if (item.body.isNotEmpty()) {
                    card.addView(Ui.spacer(this, 3))
                    card.addView(Ui.text(this, item.body, 13f, Ui.MUTED).apply {
                        maxLines = 2; ellipsize = TextUtils.TruncateAt.END
                    })
                }
                if (item.date.isNotEmpty()) {
                    card.addView(Ui.spacer(this, 3))
                    card.addView(Ui.text(this, item.date, 11f, Ui.MUTED))
                }
                listBox.addView(card)
            }
            if (items.isNotEmpty()) {
                listBox.addView(Ui.pillButton(this, "Mark all as read", filled = false) {
                    Inbox.markAllRead(this); render(); showTab(tab, rebuildNav = false)
                })
            }
        }
        render()
        dialog = bottomSheet("🔔 Notifications", body, primaryLabel = null, secondaryLabel = "Close")
        Inbox.refresh(this, { r -> handler.post(r) }) { changed ->
            status.text = if (Inbox.cached(this).isEmpty()) "You are up to date." else "Tap a notification to read it."
            if (changed) render()
        }
    }

    private fun showInboxDetail(item: Inbox.Item) {
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        if (item.date.isNotEmpty()) {
            body.addView(Ui.text(this, item.date, 12f, Ui.MUTED))
            body.addView(Ui.spacer(this, 8))
        }
        // Full text with clickable links.
        val tv = Ui.text(this, item.body, 15f, Ui.CREAM)
        tv.setLineSpacing(0f, 1.35f)
        val spannable = android.text.SpannableString(item.body)
        val matcher = android.util.Patterns.WEB_URL.matcher(item.body)
        while (matcher.find()) {
            val url = matcher.group()
            val href = if (url.startsWith("http")) url else "https://$url"
            spannable.setSpan(object : android.text.style.ClickableSpan() {
                override fun onClick(widget: View) { openLink(href) }
                override fun updateDrawState(ds: android.text.TextPaint) {
                    ds.color = Ui.ORANGE; ds.isUnderlineText = true
                }
            }, matcher.start(), matcher.end(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        tv.text = spannable
        tv.movementMethod = android.text.method.LinkMovementMethod.getInstance()
        body.addView(tv)
        if (item.link.isNotEmpty()) {
            body.addView(Ui.spacer(this, 16))
            body.addView(Ui.pillButton(this, "Open link", filled = true) { openLink(item.link) }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                )
                contentDescription = "Open link: ${item.link}"
            })
        }
        bottomSheet(item.title, body, primaryLabel = null, secondaryLabel = "Close")
        showTab(tab, rebuildNav = false)
    }

    private fun showAboutSheet() {
        bottomSheet(
            "About Developer", aboutDeveloperView(),
            primaryLabel = null, secondaryLabel = "Close"
        )
    }

    private fun showDonateSheet() {
        val body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(donateView())
        body.addView(whatsappUpdatesView())
        bottomSheet(
            "Help us keep BlockOn free", body,
            primaryLabel = null, secondaryLabel = "Close"
        )
    }

    // ---------------- Settings ----------------
    private fun settingRow(
        title: String,
        value: String,
        toggle: Switch? = null,
        onClick: (() -> Unit)? = null
    ): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, Ui.dp(this@MainActivity, 13), 0, Ui.dp(this@MainActivity, 13))
            minimumHeight = Ui.dp(this@MainActivity, 52)
            if (onClick != null) {
                isClickable = true
                setOnClickListener { onClick() }
            }
        }
        row.addView(Ui.text(this, title, 16f, Ui.CREAM).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (toggle != null) row.addView(toggle)
        else row.addView(Ui.text(this, value, 14f, Ui.MUTED, bold = true))
        return row
    }

    private fun buildSettings(page: LinearLayout) {
        header(page, "Settings", "v3.0.0-phase2", back = true)

        // Full permission preview boxes with ticks.
        val permCard = Ui.card(this)
        permCard.addView(permissionBoxesView())
        page.addView(permCard)

        // General (original brown + orange theme only)
        val look = Ui.card(this)
        look.addView(Ui.text(this, "General", 17f, Ui.CREAM, bold = true))
        look.addView(settingRow("App guide", "Replay") { startTour() })
        look.addView(settingRow("About developer", "Info") { showAboutSheet() })
        look.addView(settingRow(t("Language", "ভাষা"), if (bn()) "বাংলা" else "English") {
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            lateinit var dlg: Dialog
            box.addView(Ui.pillButton(this, "English", filled = !bn()) {
                Prefs.setLanguage(this, "en"); dlg.dismiss(); showTab(4)
            })
            box.addView(Ui.spacer(this, 10))
            box.addView(Ui.pillButton(this, "বাংলা", filled = bn()) {
                Prefs.setLanguage(this, "bn"); dlg.dismiss(); showTab(4)
            })
            dlg = bottomSheet(t("Language", "ভাষা"), box, primaryLabel = null, secondaryLabel = "Close")
        })
        look.addView(settingRow("Haptic feedback", "", toggle = Switch(this).apply {
            isChecked = Prefs.hapticsOn(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setHapticsOn(this@MainActivity, v) }
        }))
        look.addView(settingRow(
            "Motivation line",
            Prefs.motivation(this).ifEmpty { "Not set" }
        ) {
            val input = EditText(this).apply {
                hint = "e.g. I want an A+ in HSC"
                setText(Prefs.motivation(this@MainActivity))
                setTextColor(Ui.CREAM)
                setHintTextColor(Ui.MUTED)
                background = Ui.rounded(Ui.TILE, 16, this@MainActivity)
                val pad = Ui.dp(this@MainActivity, 16)
                setPadding(pad, pad, pad, pad)
            }
            bottomSheet("Motivation line", input, "Save", {
                Prefs.setMotivation(this, input.text.toString())
                showTab(4)
                true
            })
        })
        page.addView(look)

        // Blocking extras
        val extras = Ui.card(this)
        extras.addView(Ui.text(this, "Focus", 17f, Ui.CREAM, bold = true))
        extras.addView(settingRow("5-second pause", "", toggle = Switch(this).apply {
            isChecked = Prefs.pauseOn(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setPauseOn(this@MainActivity, v) }
        }))
        extras.addView(settingRow("Pause apps", "${Prefs.pauseApps(this).size} apps") {
            showTab(7)
        })
        extras.addView(settingRow("Block Reels / Shorts", "", toggle = Switch(this).apply {
            isChecked = Prefs.reelsBlockOn(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setReelsBlockOn(this@MainActivity, v) }
        }))
        page.addView(extras)

        // Blocked websites (same card as in the Limit tab)
        page.addView(websiteCard(refreshTab = 4))

        // Settings lock
        val lockCard = Ui.card(this)
        lockCard.addView(Ui.text(this, "Settings lock", 17f, Ui.CREAM, bold = true))
        lockCard.addView(Ui.spacer(this, 6))
        lockCard.addView(Ui.text(
            this,
            if (Prefs.settingsPinHash(this).isEmpty())
                "Set a 4-digit PIN so settings and edits need the PIN."
            else "PIN is on. Settings and edits ask for it once per app open.",
            13f, Ui.MUTED
        ))
        lockCard.addView(Ui.spacer(this, 12))
        if (Prefs.settingsPinHash(this).isEmpty()) {
            lockCard.addView(Ui.pillButton(this, "Set PIN", filled = true) {
                pinSheet("Set 4-digit PIN") { pin ->
                    Prefs.setSettingsPin(this, pin)
                    settingsUnlocked = true
                    Toast.makeText(this, "Settings lock on", Toast.LENGTH_SHORT).show()
                    showTab(4)
                    true
                }
            })
        } else {
            lockCard.addView(Ui.pillButton(this, "Remove PIN", filled = false) {
                pinSheet("Enter PIN to remove") { pin ->
                    if (Prefs.checkSettingsPin(this, pin)) {
                        Prefs.setSettingsPin(this, "")
                        settingsUnlocked = false
                        Toast.makeText(this, "Settings lock off", Toast.LENGTH_SHORT).show()
                        showTab(4)
                        true
                    } else {
                        Toast.makeText(this, "Wrong PIN", Toast.LENGTH_SHORT).show()
                        false
                    }
                }
            })
        }
        page.addView(lockCard)

        // Notifications (real toggles; notifications are never blocked)
        val notif = Ui.card(this)
        notif.addView(Ui.text(this, "Reminders", 17f, Ui.CREAM, bold = true))
        notif.addView(settingRow("Routine alerts", "", toggle = Switch(this).apply {
            isChecked = Prefs.notifyRoutine(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setNotifyRoutine(this@MainActivity, v) }
        }))
        notif.addView(settingRow("Session done alert", "", toggle = Switch(this).apply {
            isChecked = Prefs.notifyDone(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setNotifyDone(this@MainActivity, v) }
        }))
        page.addView(notif)

        // Privacy & data
        val privacy = Ui.card(this)
        privacy.addView(Ui.text(this, "Privacy & data", 17f, Ui.CREAM, bold = true))
        privacy.addView(Ui.spacer(this, 6))
        privacy.addView(Ui.text(
            this,
            "No account. Bag, routines, limits, stats and history stay only on this device. Nothing is collected or sent anywhere.",
            13f, Ui.MUTED
        ))
        privacy.addView(Ui.spacer(this, 12))
        privacy.addView(Ui.pillButton(this, "Reset all BlockOn data", filled = false) {
            if (sessionRunning()) {
                Toast.makeText(this, "Cannot reset during a session", Toast.LENGTH_SHORT).show()
                return@pillButton
            }
            val confirmBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            confirmBox.addView(Ui.text(
                this,
                "This deletes your Bag, routines, limits, stats, history and settings on this device. This cannot be undone.",
                15f, Ui.CREAM
            ))
            bottomSheet("Reset everything?", confirmBox, "Yes, reset", {
                Prefs.resetAll(this)
                selectedMinutes = 0; durationChosen = false
                pomoOn = false
                settingsUnlocked = false
                Ui.applyTheme(this)
                Toast.makeText(this, "BlockOn data reset", Toast.LENGTH_SHORT).show()
                showTab(8)
                true
            })
        })
        page.addView(privacy)

        val about = Ui.card(this)
        about.addView(Ui.text(this, "About Developer", 17f, Ui.CREAM, bold = true))
        about.addView(Ui.spacer(this, 14))
        about.addView(aboutDeveloperView())
        about.addView(Ui.spacer(this, 14))
        about.addView(Ui.text(
            this,
            "BlockOn v3.0.0-phase2",
            13f, Ui.MUTED
        ).apply { gravity = Gravity.CENTER })
        page.addView(about)
    }

    // ---------------- Study (separate section, no subjects) ----------------
    // Study state is kept in its own SharedPreferences file so it is fully
    // separate from blocking: a block session never counts as study unless
    // the Study switch is on. There is no subject select: just the timer.
    // Keys: studyOn, runningSince, accumulatedMs, examDateMs,
    // daily_<yyyy-MM-dd> (JSON total map, old per-subject data still sums),
    // manualEntries (JSON array).
    private fun studyPrefs(): SharedPreferences =
        getSharedPreferences("blockon_study", MODE_PRIVATE)

    private fun studyOn(): Boolean = studyPrefs().getBoolean("studyOn", false)

    private fun studyRunning(): Boolean =
        studyPrefs().getLong("runningSince", 0L) > 0L

    /** Current (not yet saved) study session length. */
    private fun studyElapsedMs(): Long {
        val p = studyPrefs()
        val since = p.getLong("runningSince", 0L)
        val live = if (since > 0L) (System.currentTimeMillis() - since).coerceAtLeast(0L) else 0L
        return p.getLong("accumulatedMs", 0L) + live
    }

    private fun studyDayKey(ts: Long): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ts))

    /** Saved study ms for one day key (sums old per-subject entries too). */
    private fun studyDayTotalMs(dayKey: String): Long {
        var total = 0L
        try {
            val o = JSONObject(studyPrefs().getString("daily_$dayKey", "{}") ?: "{}")
            val keys = o.keys()
            while (keys.hasNext()) total += o.optLong(keys.next(), 0L)
        } catch (_: Exception) { }
        return total
    }

    /** Save finished study time into today's total. */
    private fun studyCredit(ms: Long, kind: String) {
        if (ms <= 0L) return
        val key = "daily_" + studyDayKey(System.currentTimeMillis())
        val daily = try {
            JSONObject(studyPrefs().getString(key, "{}") ?: "{}")
        } catch (_: Exception) { JSONObject() }
        daily.put("Study", daily.optLong("Study", 0L) + ms)
        val entries = try {
            JSONArray(studyPrefs().getString("manualEntries", "[]") ?: "[]")
        } catch (_: Exception) { JSONArray() }
        entries.put(JSONObject().apply {
            put("ts", System.currentTimeMillis())
            put("minutes", ms / 60_000L)
            put("kind", kind)
        })
        while (entries.length() > 200) entries.remove(0)
        studyPrefs().edit()
            .putString(key, daily.toString())
            .putString("manualEntries", entries.toString())
            .apply()
    }

    private fun studyTodayTotalMs(): Long =
        studyDayTotalMs(studyDayKey(System.currentTimeMillis())) + studyElapsedMs()

    private fun studyTodayMinutes(): Long = studyTodayTotalMs() / 60_000L

    private fun studyStart() {
        val p = studyPrefs()
        val edit = p.edit().putBoolean("studyOn", true)
        if (p.getLong("runningSince", 0L) == 0L) {
            edit.putLong("runningSince", System.currentTimeMillis())
        }
        edit.apply()
    }

    private fun studyPause() {
        val p = studyPrefs()
        val since = p.getLong("runningSince", 0L)
        if (since > 0L) {
            val accumulated = p.getLong("accumulatedMs", 0L) +
                (System.currentTimeMillis() - since).coerceAtLeast(0L)
            p.edit().putLong("accumulatedMs", accumulated)
                .putLong("runningSince", 0L).apply()
        }
    }

    /** Stop and save the current session into today's total. */
    private fun studyStop() {
        val elapsed = studyElapsedMs()
        if (elapsed > 0L) studyCredit(elapsed, "stopwatch")
        studyPrefs().edit()
            .putBoolean("studyOn", false)
            .putLong("runningSince", 0L)
            .putLong("accumulatedMs", 0L)
            .apply()
    }

    /** Exam countdown card at the very top of Study. Tap to set the date. */
    private fun examCountdownCard(): LinearLayout {
        val card = Ui.card(this, Ui.ELEVATED).apply {
            isClickable = true
            contentDescription = "Exam countdown. Tap to set your exam date."
            Ui.pressFeedback(this)
            setOnClickListener { pickExamDate() }
        }
        val examMs = studyPrefs().getLong("examDateMs", 0L)
        card.addView(Ui.text(this, "🎯 EXAM COUNTDOWN", 12f, Ui.ORANGE, bold = true).apply {
            gravity = Gravity.CENTER; letterSpacing = 0.16f
        })
        card.addView(Ui.spacer(this, 6))
        if (examMs <= 0L) {
            card.addView(Ui.text(this, "Set your exam date", 24f, Ui.CREAM, bold = true).apply {
                gravity = Gravity.CENTER
            })
            card.addView(Ui.text(
                this, "Tap here and see exactly how many days are left.",
                14f, Ui.MUTED
            ).apply { gravity = Gravity.CENTER })
        } else {
            val today = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val daysLeft = ((examMs - today.timeInMillis) / 86_400_000L).toInt()
            card.addView(Ui.text(
                this,
                when {
                    daysLeft > 1 -> "$daysLeft days left"
                    daysLeft == 1 -> "1 day left"
                    daysLeft == 0 -> "Exam is today"
                    else -> "Exam date passed"
                },
                34f, Ui.PEACH, bold = true
            ).apply { gravity = Gravity.CENTER })
            val dateText = SimpleDateFormat("EEEE, d MMMM yyyy", Locale.US).format(Date(examMs))
            card.addView(Ui.text(
                this,
                if (daysLeft >= 0) "Exam on $dateText · tap to change"
                else "$dateText · tap to set a new date",
                14f, Ui.MUTED
            ).apply { gravity = Gravity.CENTER })
        }
        Ui.entrance(card)
        return card
    }

    private fun pickExamDate() {
        val cal = Calendar.getInstance()
        val saved = studyPrefs().getLong("examDateMs", 0L)
        if (saved > 0L) cal.timeInMillis = saved
        else cal.add(Calendar.DAY_OF_YEAR, 30)
        DatePickerDialog(
            this,
            { _, year, month, day ->
                val picked = Calendar.getInstance().apply {
                    set(year, month, day, 0, 0, 0)
                    set(Calendar.MILLISECOND, 0)
                }
                studyPrefs().edit().putLong("examDateMs", picked.timeInMillis).apply()
                showTab(9)
            },
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)
        ).show()
    }

    /**
     * This month at the bottom of Study: small date cells, days you
     * studied filled dark blue (darker = more study), today in orange.
     */
    private fun studyMonthCard(): LinearLayout {
        val card = Ui.card(this)
        val now = Calendar.getInstance()
        val monthName = SimpleDateFormat("MMMM yyyy", Locale.US).format(now.time)
        card.addView(Ui.text(this, monthName, 17f, Ui.CREAM, bold = true))
        card.addView(Ui.spacer(this, 4))
        card.addView(Ui.text(
            this, "Dark blue days are days you studied.",
            13f, Ui.MUTED
        ))
        card.addView(Ui.spacer(this, 12))

        val first = Calendar.getInstance().apply {
            set(Calendar.DAY_OF_MONTH, 1)
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val daysInMonth = first.getActualMaximum(Calendar.DAY_OF_MONTH)
        val leadBlanks = first.get(Calendar.DAY_OF_WEEK) - 1 // Sunday first
        val todayDay = now.get(Calendar.DAY_OF_MONTH)

        val headerRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (label in listOf("S", "M", "T", "W", "T", "F", "S")) {
            headerRow.addView(Ui.text(this, label, 12f, Ui.MUTED, bold = true).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        card.addView(headerRow)
        card.addView(Ui.spacer(this, 6))

        val cells = mutableListOf<Int?>()
        repeat(leadBlanks) { cells.add(null) }
        for (d in 1..daysInMonth) cells.add(d)
        while (cells.size % 7 != 0) cells.add(null)

        for (week in cells.chunked(7)) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (day in week) {
                if (day == null) {
                    row.addView(View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, Ui.dp(this@MainActivity, 38), 1f)
                    })
                    continue
                }
                val dayCal = Calendar.getInstance().apply {
                    timeInMillis = first.timeInMillis
                    set(Calendar.DAY_OF_MONTH, day)
                }
                var ms = studyDayTotalMs(studyDayKey(dayCal.timeInMillis))
                if (day == todayDay) ms += studyElapsedMs()
                val studied = ms > 0L
                val bg = when {
                    ms >= 180 * 60_000L -> Color.parseColor("#172554")
                    ms >= 60 * 60_000L -> Color.parseColor("#1E40AF")
                    studied -> Color.parseColor("#2563EB")
                    else -> Ui.TILE
                }
                row.addView(Ui.text(
                    this, "$day", 13f,
                    when {
                        studied -> Color.WHITE
                        day == todayDay -> Ui.ORANGE
                        day > todayDay -> Ui.MUTED
                        else -> Ui.CREAM
                    },
                    bold = studied || day == todayDay
                ).apply {
                    gravity = Gravity.CENTER
                    background = Ui.rounded(bg, 10, this@MainActivity)
                    contentDescription = if (studied)
                        "$day $monthName, studied ${Ui.fmtMinutes(ms / 60_000L)}"
                    else "$day $monthName"
                    layoutParams = LinearLayout.LayoutParams(0, Ui.dp(this@MainActivity, 38), 1f)
                        .apply {
                            rightMargin = Ui.dp(this@MainActivity, 4)
                            bottomMargin = Ui.dp(this@MainActivity, 4)
                        }
                })
            }
            card.addView(row)
        }
        Ui.entrance(card, 120)
        return card
    }

    private fun buildStudy(page: LinearLayout) {
        header(page, "Study", Ui.fmtMinutes(studyTodayMinutes()))
        // Exam countdown first, timer in the middle, month at the bottom.
        page.addView(examCountdownCard())

        val running = studyRunning()
        val on = studyOn()
        val card = Ui.card(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
        val switchRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        switchRow.addView(Ui.text(this, "Study timer", 17f, Ui.CREAM, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        switchRow.addView(Ui.text(
            this,
            when { running -> "Running"; on -> "Paused"; else -> "Off" },
            13f, if (running) Ui.ORANGE else Ui.MUTED, bold = true
        ).apply {
            background = Ui.rounded(Ui.TILE, 999, this@MainActivity)
            setPadding(Ui.dp(this@MainActivity, 12), Ui.dp(this@MainActivity, 6),
                Ui.dp(this@MainActivity, 12), Ui.dp(this@MainActivity, 6))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = Ui.dp(this@MainActivity, 10) }
        })
        switchRow.addView(Switch(this).apply {
            isChecked = on
            contentDescription = "Study on or off"
            setOnCheckedChangeListener { _, v ->
                if (v) studyStart()
                else {
                    studyPause()
                    studyPrefs().edit().putBoolean("studyOn", false).apply()
                }
                showTab(9)
            }
        })
        tourTargets["studySwitch"] = switchRow
        card.addView(switchRow)
        card.addView(Ui.spacer(this, 16))
        val big = Ui.text(this, Ui.fmtDuration(studyElapsedMs()), 64f, Ui.PEACH, bold = true)
            .apply { gravity = Gravity.CENTER }
        studyTimerBig = big
        card.addView(big)
        val today = Ui.text(
            this,
            "Today ${Ui.fmtMinutes(studyTodayMinutes())} studied",
            15f, Ui.MUTED
        ).apply { gravity = Gravity.CENTER }
        studyTodayText = today
        card.addView(today)
        card.addView(Ui.spacer(this, 18))
        val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow.addView(Ui.pillButton(
            this,
            when { running -> "❚❚ Pause"; studyElapsedMs() > 0L -> "▶ Resume"; else -> "▶ Start" },
            filled = true
        ) {
            if (studyRunning()) studyPause() else studyStart()
            showTab(9)
        }.apply {
            textSize = 17f
            minHeight = Ui.dp(this@MainActivity, 56)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = Ui.dp(this@MainActivity, 8) }
        })
        btnRow.addView(Ui.pillButton(this, "Stop", filled = false) {
            if (studyElapsedMs() > 0L) {
                studyStop()
                Toast.makeText(this, "Study saved", Toast.LENGTH_SHORT).show()
            } else {
                studyPrefs().edit().putBoolean("studyOn", false).apply()
            }
            showTab(9)
        }.apply {
            textSize = 17f
            minHeight = Ui.dp(this@MainActivity, 56)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(btnRow)
        card.addView(Ui.spacer(this, 10))
        val btnRow2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        btnRow2.addView(Ui.pillButton(this, "+ Manual", filled = false) {
            durationSheet("Add study time", 30, 480) { mins ->
                studyCredit(mins * 60_000L, "manual")
                showTab(9)
            }
        }.apply {
            minHeight = Ui.dp(this@MainActivity, 52)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = Ui.dp(this@MainActivity, 8) }
        })
        btnRow2.addView(Ui.pillButton(this, "⛶ Full screen", filled = false) {
            fullscreenStudy()
        }.apply {
            minHeight = Ui.dp(this@MainActivity, 52)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(btnRow2)
        Ui.entrance(card, 60)
        page.addView(card)

        page.addView(Ui.text(
            this,
            "Blocking alone does not count as study. Turn the Study switch on when you study.",
            13f, Ui.MUTED
        ).apply { gravity = Gravity.CENTER })
        page.addView(Ui.spacer(this, 14))

        // Month calendar last, at the very bottom of Study.
        page.addView(studyMonthCard())
    }

    /**
     * Full-screen Study clock, landscape, Study Cracker style: two big
     * charcoal flip cards side by side on black, date on the left card
     * and weekday on the right card (top, inside), a thin seam through
     * the middle of the digits with a flip animation, small seconds at
     * the bottom-right of the minute card, big play/pause below.
     * Stopwatch / Countdown / Pomodoro; screen stays on. Finished
     * countdown / Pomodoro focus time is saved when Study is on.
     */
    private fun fullscreenStudy() {
        val dialog = Dialog(this)
        var mode = 0 // 0 Stopwatch, 1 Countdown, 2 Pomodoro
        var countdownMin = 25
        var countdownLeftMs = countdownMin * 60_000L
        var countdownEnd = 0L
        var countdownRunning = false
        var pomoPhaseFs = "focus"
        var pomoCyclesLeftFs = Prefs.pomoCycles(this)
        var pomoLeftMs = Prefs.pomoFocus(this) * 60_000L
        var pomoEnd = 0L
        var pomoRunning = false

        lateinit var hourBox: TextView
        lateinit var minBox: TextView
        lateinit var secText: TextView
        lateinit var statusText: TextView
        lateinit var primaryBtn: TextView
        lateinit var adjustRow: LinearLayout
        val modeChips = mutableListOf<TextView>()

        fun setFlip(tv: TextView, value: String) {
            if (tv.text.toString() != value) {
                tv.text = value
                tv.rotationX = 70f
                tv.animate().rotationX(0f).setDuration(300)
                    .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
            }
        }
        fun showMs(ms: Long) {
            val totalSec = (ms / 1000L).coerceAtLeast(0L)
            setFlip(hourBox, "%02d".format(totalSec / 3600L))
            setFlip(minBox, "%02d".format((totalSec % 3600L) / 60L))
            secText.text = ":%02d".format(totalSec % 60L)
        }
        fun paintModes() {
            modeChips.forEachIndexed { i, chip ->
                chip.background = if (i == mode) Ui.orangeGradient(999, this)
                    else Ui.rounded(Ui.TILE, 999, this)
                chip.setTextColor(if (i == mode) Ui.DARK_TEXT else Ui.CREAM)
            }
        }
        fun refresh() {
            val now = System.currentTimeMillis()
            when (mode) {
                0 -> {
                    showMs(studyElapsedMs())
                    statusText.text = "Study" + when {
                        studyRunning() -> " · running"
                        studyOn() -> " · paused"
                        else -> " · off"
                    }
                    primaryBtn.text = if (studyRunning()) "❚❚ Pause" else "▶ Play"
                }
                1 -> {
                    showMs(if (countdownRunning) countdownEnd - now else countdownLeftMs)
                    statusText.text = "Countdown · ${countdownMin}m"
                    primaryBtn.text = if (countdownRunning) "❚❚ Pause" else "▶ Play"
                }
                else -> {
                    showMs(if (pomoRunning) pomoEnd - now else pomoLeftMs)
                    statusText.text = (if (pomoPhaseFs == "focus") "🍅 Focus" else "☕ Rest") +
                        " · $pomoCyclesLeftFs rounds left"
                    primaryBtn.text = if (pomoRunning) "❚❚ Pause" else "▶ Play"
                }
            }
            adjustRow.visibility = if (mode == 1) View.VISIBLE else View.GONE
        }

        val tickFs = object : Runnable {
            override fun run() {
                val now = System.currentTimeMillis()
                if (mode == 1 && countdownRunning && now >= countdownEnd) {
                    countdownRunning = false
                    countdownLeftMs = 0L
                    if (studyOn()) studyCredit(countdownMin * 60_000L, "countdown")
                    Toast.makeText(this@MainActivity, "Countdown done", Toast.LENGTH_LONG).show()
                }
                if (mode == 2 && pomoRunning && now >= pomoEnd) {
                    if (pomoPhaseFs == "focus") {
                        if (studyOn()) {
                            studyCredit(Prefs.pomoFocus(this@MainActivity) * 60_000L, "pomodoro")
                        }
                        if (pomoCyclesLeftFs > 1) {
                            pomoPhaseFs = "rest"
                            pomoLeftMs = Prefs.pomoRest(this@MainActivity) * 60_000L
                            pomoEnd = now + pomoLeftMs
                            Toast.makeText(this@MainActivity, "Rest time", Toast.LENGTH_LONG).show()
                        } else {
                            pomoRunning = false
                            pomoPhaseFs = "focus"
                            pomoCyclesLeftFs = Prefs.pomoCycles(this@MainActivity)
                            pomoLeftMs = Prefs.pomoFocus(this@MainActivity) * 60_000L
                            Toast.makeText(this@MainActivity, "Pomodoro done", Toast.LENGTH_LONG).show()
                        }
                    } else {
                        pomoPhaseFs = "focus"
                        pomoCyclesLeftFs -= 1
                        pomoLeftMs = Prefs.pomoFocus(this@MainActivity) * 60_000L
                        pomoEnd = now + pomoLeftMs
                        Toast.makeText(this@MainActivity, "Focus time", Toast.LENGTH_LONG).show()
                    }
                }
                refresh()
                handler.postDelayed(this, 250L)
            }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundColor(Color.BLACK)
            val pad = Ui.dp(this@MainActivity, 18)
            setPadding(pad, Ui.dp(this@MainActivity, 12), pad, Ui.dp(this@MainActivity, 12))
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        topRow.addView(Ui.text(this, "Study", 22f, Ui.CREAM, bold = true).apply {
            maxLines = 1
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        val modeRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Ui.rounded(Ui.TILE, 999, this@MainActivity)
            val pad = Ui.dp(this@MainActivity, 4)
            setPadding(pad, pad, pad, pad)
        }
        for ((i, label) in listOf("Stopwatch", "Countdown", "Pomodoro").withIndex()) {
            val chip = Ui.pillButton(this, label, filled = i == 0) {
                mode = i
                paintModes()
                refresh()
            }.apply {
                textSize = 13f
                minHeight = Ui.dp(this@MainActivity, 40)
                setPadding(Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 8),
                    Ui.dp(this@MainActivity, 16), Ui.dp(this@MainActivity, 8))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { rightMargin = Ui.dp(this@MainActivity, 4) }
            }
            modeChips.add(chip)
            modeRow.addView(chip)
        }
        topRow.addView(modeRow)
        topRow.addView(Ui.pillButton(this, "✕ Exit", filled = false) {
            dialog.dismiss()
        }.apply {
            minHeight = Ui.dp(this@MainActivity, 44)
            setPadding(Ui.dp(this@MainActivity, 18), Ui.dp(this@MainActivity, 9),
                Ui.dp(this@MainActivity, 18), Ui.dp(this@MainActivity, 9))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = Ui.dp(this@MainActivity, 10) }
        })
        root.addView(topRow)
        root.addView(Ui.spacer(this, 12))

        // Two flip cards filling the landscape screen.
        fun flipCard(topLabel: String, withSeconds: Boolean): Pair<FrameLayout, TextView> {
            val card = FrameLayout(this).apply {
                background = Ui.rounded(Color.parseColor("#232323"), 28, this@MainActivity)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            }
            val digits = Ui.text(this, "00", 120f, Color.WHITE, bold = true).apply {
                gravity = Gravity.CENTER
                typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            }
            card.addView(digits)
            // Thin seam through the middle of the digits (flip line).
            card.addView(View(this).apply {
                setBackgroundColor(Color.BLACK)
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, Ui.dp(this@MainActivity, 3),
                    Gravity.CENTER_VERTICAL
                )
            })
            card.addView(Ui.text(this, topLabel, 16f, Color.WHITE, bold = true).apply {
                gravity = Gravity.CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP
                ).apply { topMargin = Ui.dp(this@MainActivity, 14) }
            })
            if (withSeconds) {
                secText = Ui.text(this, ":00", 30f, Color.WHITE, bold = true).apply {
                    layoutParams = FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        FrameLayout.LayoutParams.WRAP_CONTENT,
                        Gravity.BOTTOM or Gravity.END
                    ).apply {
                        rightMargin = Ui.dp(this@MainActivity, 18)
                        bottomMargin = Ui.dp(this@MainActivity, 12)
                    }
                }
                card.addView(secText)
            }
            return card to digits
        }
        val today = Date()
        val (hourCard, hourDigits) = flipCard(
            SimpleDateFormat("yyyy/MM/dd", Locale.US).format(today), withSeconds = false
        )
        val (minCard, minDigits) = flipCard(
            SimpleDateFormat("EEEE", Locale.US).format(today), withSeconds = true
        )
        hourBox = hourDigits
        minBox = minDigits
        val boxRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        boxRow.addView(hourCard)
        boxRow.addView(View(this).apply {
            layoutParams = LinearLayout.LayoutParams(Ui.dp(this@MainActivity, 16), 1)
        })
        boxRow.addView(minCard)
        root.addView(boxRow)
        root.addView(Ui.spacer(this, 10))

        statusText = Ui.text(this, "", 15f, Ui.MUTED).apply { gravity = Gravity.CENTER }
        root.addView(statusText)
        root.addView(Ui.spacer(this, 8))

        adjustRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        fun adjustChip(label: String, action: () -> Unit) {
            adjustRow.addView(Ui.pillButton(this, label, filled = false) {
                action()
                countdownRunning = false
                countdownLeftMs = countdownMin * 60_000L
                refresh()
            }.apply {
                textSize = 13f
                setPadding(0, Ui.dp(this@MainActivity, 10), 0, Ui.dp(this@MainActivity, 10))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = Ui.dp(this@MainActivity, 6) }
            })
        }
        adjustChip("-5") { countdownMin = (countdownMin - 5).coerceIn(1, 480) }
        adjustChip("25m") { countdownMin = 25 }
        adjustChip("45m") { countdownMin = 45 }
        adjustChip("60m") { countdownMin = 60 }
        adjustChip("+5") { countdownMin = (countdownMin + 5).coerceIn(1, 480) }
        root.addView(adjustRow)
        root.addView(Ui.spacer(this, 10))

        val controlRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        primaryBtn = Ui.pillButton(this, "▶ Play", filled = true) {
            val now = System.currentTimeMillis()
            when (mode) {
                0 -> if (studyRunning()) studyPause() else studyStart()
                1 -> if (countdownRunning) {
                    countdownLeftMs = (countdownEnd - now).coerceAtLeast(0L)
                    countdownRunning = false
                } else {
                    if (countdownLeftMs <= 0L) countdownLeftMs = countdownMin * 60_000L
                    countdownEnd = now + countdownLeftMs
                    countdownRunning = true
                }
                else -> if (pomoRunning) {
                    pomoLeftMs = (pomoEnd - now).coerceAtLeast(0L)
                    pomoRunning = false
                } else {
                    pomoEnd = now + pomoLeftMs
                    pomoRunning = true
                }
            }
            refresh()
        }.apply {
            textSize = 18f
            minHeight = Ui.dp(this@MainActivity, 58)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = Ui.dp(this@MainActivity, 10) }
        }
        controlRow.addView(primaryBtn)
        controlRow.addView(Ui.pillButton(this, "Reset", filled = false) {
            when (mode) {
                0 -> {
                    if (studyElapsedMs() > 0L) {
                        studyStop()
                        Toast.makeText(this, "Study saved", Toast.LENGTH_SHORT).show()
                    }
                }
                1 -> {
                    countdownRunning = false
                    countdownLeftMs = countdownMin * 60_000L
                }
                else -> {
                    pomoRunning = false
                    pomoPhaseFs = "focus"
                    pomoCyclesLeftFs = Prefs.pomoCycles(this)
                    pomoLeftMs = Prefs.pomoFocus(this) * 60_000L
                }
            }
            refresh()
        }.apply {
            textSize = 16f
            minHeight = Ui.dp(this@MainActivity, 58)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        root.addView(controlRow)

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.BLACK))
            setLayout(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT
            )
            addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        // Landscape while the flip clock is open, back to normal after.
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        dialog.setOnDismissListener {
            handler.removeCallbacks(tickFs)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            if (tab == 9) showTab(9)
        }
        dialog.show()
        Ui.entrance(boxRow)
        paintModes()
        refresh()
        handler.post(tickFs)
    }

    private fun addWebsiteSheet(refreshTab: Int = 4) {
        val input = EditText(this).apply {
            hint = "facebook.com"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            setTextColor(Ui.CREAM)
            setHintTextColor(Ui.MUTED)
            background = Ui.rounded(Ui.TILE, 16, this@MainActivity)
            val pad = Ui.dp(this@MainActivity, 16)
            setPadding(pad, pad, pad, pad)
        }
        bottomSheet("Block website", input, "Add", {
            val site = Prefs.normalizeSite(input.text.toString())
            if (site.contains(".")) {
                val l = Prefs.websites(this)
                if (site !in l) l.add(site)
                Prefs.setWebsites(this, l)
                showTab(refreshTab)
                true
            } else {
                Toast.makeText(this, "For example: facebook.com", Toast.LENGTH_SHORT).show()
                false
            }
        })
    }
}
