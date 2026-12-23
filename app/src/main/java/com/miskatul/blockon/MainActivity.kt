package com.miskatul.blockon

import android.Manifest
import android.app.Activity
import android.app.Dialog
import android.content.Intent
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
import android.text.InputType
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
import java.util.Calendar

class MainActivity : Activity() {

    // 0 Home, 1 Limit, 2 Routine, 3 Stats, 4 Settings, 5 Bag edit,
    // 6 Limit picker, 7 Pause apps picker, 8 First-run setup
    private var tab = 0
    private var returnTab = 0
    private lateinit var content: FrameLayout
    private lateinit var navRow: LinearLayout
    private lateinit var startBar: FrameLayout
    private val handler = Handler(Looper.getMainLooper())

    private var selectedMinutes = 45
    private var pomoOn = false
    private var wasActive = false
    private var timerBig: TextView? = null
    private var homeRing: RingView? = null
    private var homeTree: TreeView? = null
    private var gateShownThisLaunch = false
    private var wellDoneShowing = false
    private var permExpanded = false
    private var settingsUnlocked = false
    private var statsPeriod = 1 // 0 Today, 1 This Week, 2 This Month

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
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.applyTheme(this)
        Notify.ensureChannels(this)
        // Migration: Phone/Messages always allowed; chosen bag is now max 4.
        Prefs.setBag(this, Prefs.bag(this) - Prefs.alwaysAllowed(this) - packageName)
        selectedMinutes = Prefs.lastMinutes(this)
        pomoOn = Prefs.pomoMode(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Ui.BG)
        }
        content = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        // START FOCUS fixed just above the bottom nav (no scroll needed).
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
            background = Ui.rounded(Ui.ELEVATED, 999, this@MainActivity)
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
        root.addView(content)
        root.addView(startBar)
        root.addView(navRow)
        setContentView(root)
        showTab(if (Prefs.setupDone(this)) 0 else 8)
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
        if (!gateShownThisLaunch && !Perms.allOn(this) && tab != 8) {
            gateShownThisLaunch = true
            showPermissionGate()
        }
        maybeShowWellDone()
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
     * Signature vertical drag-to-set duration selector (v1.3.0).
     * Drag up = more time, drag down = less. Presets 25/45/60/90,
     * exact +/- controls, Done applies, Cancel discards.
     */
    private fun verticalDurationSheet(
        title: String,
        initialMin: Int,
        maxMin: Int,
        allowOff: Boolean = false,
        onDone: (Int) -> Unit
    ) {
        var selected = initialMin.coerceIn(0, maxMin)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        val bigLabel = Ui.text(this, "", 54f, Ui.CREAM, bold = true).apply {
            gravity = Gravity.CENTER
        }
        val subLabel = Ui.text(this, "Drag up for more · drag down for less", 13f, Ui.MUTED).apply {
            gravity = Gravity.CENTER
        }
        lateinit var selector: VerticalTimerView
        fun refresh() {
            bigLabel.text = if (selected == 0) "Off" else Ui.fmtMinutes(selected.toLong())
            bigLabel.contentDescription = "Selected duration ${bigLabel.text}"
        }
        selector = VerticalTimerView(this).apply {
            minMinutes = 5
            maxMinutes = maxMin
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this@MainActivity, 330)
            )
            onChange = { mins -> selected = mins; refresh() }
        }
        selector.setMinutes(if (selected == 0) 45 else selected, notify = false)
        if (selected == 0) { /* keep Off until user drags or picks a preset */ }
        refresh()
        box.addView(bigLabel)
        box.addView(subLabel)
        box.addView(selector)

        // Quick presets
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val presets = if (allowOff) listOf(0, 25, 45, 60, 90) else listOf(25, 45, 60, 90)
        for (preset in presets) {
            val chip = Ui.pillButton(
                this, if (preset == 0) "Off" else "$preset min", filled = preset == selected
            ) {
                selected = preset
                if (preset > 0) selector.setMinutes(preset, notify = false)
                refresh()
                showTabRefreshPresets(presetRow, presets, selected)
            }
            chip.contentDescription = if (preset == 0) "Turn off" else "Set $preset minutes"
            chip.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = Ui.dp(this@MainActivity, 6) }
            presetRow.addView(chip)
        }
        box.addView(presetRow)
        box.addView(Ui.spacer(this, 10))

        // Exact adjustment (accessible alternative to dragging)
        val exactRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (delta in listOf(-5, -1, 1, 5)) {
            val btn = Ui.pillButton(this, if (delta > 0) "+$delta" else "$delta", filled = false) {
                if (selected == 0 && delta < 0) return@pillButton
                if (selected == 0) selected = 5
                selector.setExact(selected)
                selector.adjustExact(delta)
                selected = selector.minutes
                refresh()
            }
            btn.contentDescription = if (delta > 0) "Add $delta minutes" else "Remove ${-delta} minutes"
            btn.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = Ui.dp(this@MainActivity, 6) }
            exactRow.addView(btn)
        }
        box.addView(exactRow)

        bottomSheet(title, box, "Done", {
            if (selected < 1 && !allowOff) {
                Toast.makeText(this, "Choose at least 1 minute", Toast.LENGTH_SHORT).show()
                false
            } else { onDone(selected); true }
        })
    }

    private fun showTabRefreshPresets(row: LinearLayout, presets: List<Int>, selected: Int) {
        for (i in presets.indices) {
            val chip = row.getChildAt(i) as? TextView ?: continue
            val active = presets[i] == selected
            chip.background = if (active) Ui.orangeGradient(999, this) else Ui.rounded(Ui.TILE, 999, this)
            chip.setTextColor(if (active) Ui.DARK_TEXT else Ui.CREAM)
        }
    }

    /** Duration selection: signature vertical selector. Result in minutes. */
    private fun durationSheet(
        title: String,
        initialMin: Int,
        maxMin: Int,
        onDone: (Int) -> Unit
    ) = verticalDurationSheet(title, initialMin, maxMin, allowOff = false, onDone = onDone)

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

    /** Pomodoro setup: focus / rest / cycles with steppers + summary. */
    private fun pomoSheet() {
        var focus = Prefs.pomoFocus(this)
        var rest = Prefs.pomoRest(this)
        var cycles = Prefs.pomoCycles(this)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val summary = Ui.text(this, "", 15f, Ui.PEACH, bold = true).apply { gravity = Gravity.CENTER }
        fun refresh() {
            val total = cycles * focus + (cycles - 1) * rest
            summary.text = "$cycles rounds · ${Ui.fmtMinutes(total.toLong())} total"
        }
        fun stepper(label: String, value: () -> Int, unit: String, onDelta: (Int) -> Unit): LinearLayout {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = Ui.rounded(Ui.TILE, 20, this@MainActivity)
                val pad = Ui.dp(this@MainActivity, 14)
                setPadding(pad, pad, pad, pad)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = Ui.dp(this@MainActivity, 10) }
            }
            row.addView(Ui.text(this, label, 16f, Ui.CREAM, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            val valueLabel = Ui.text(this, "${value()} $unit", 17f, Ui.ORANGE, bold = true).apply {
                gravity = Gravity.CENTER
                minWidth = Ui.dp(this@MainActivity, 86)
            }
            row.addView(Ui.pillButton(this, "−", filled = false) {
                onDelta(-1); valueLabel.text = "${value()} $unit"; refresh()
            }.apply { contentDescription = "Decrease $label" })
            row.addView(valueLabel)
            row.addView(Ui.pillButton(this, "+", filled = true) {
                onDelta(1); valueLabel.text = "${value()} $unit"; refresh()
            }.apply { contentDescription = "Increase $label" })
            return row
        }
        box.addView(stepper("🍅 Focus", { focus }, "min") { d -> focus = (focus + d * 5).coerceIn(5, 120) })
        box.addView(stepper("☕ Rest", { rest }, "min") { d -> rest = (rest + d).coerceIn(1, 30) })
        box.addView(stepper("🔁 Cycles", { cycles }, "rounds") { d -> cycles = (cycles + d).coerceIn(2, 8) })
        box.addView(Ui.spacer(this, 6))
        box.addView(summary)
        refresh()
        bottomSheet("Pomodoro", box, "Done", {
            Prefs.setPomo(this, focus, rest, cycles)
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

    private fun showPermissionGate() {
        if (Perms.allOn(this)) return
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        box.addView(Ui.text(
            this,
            "BlockOn needs these to block apps. Features stay off until all are on. Notifications are never blocked.",
            14f, Ui.MUTED
        ))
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

    /** One-line permission row: "Permissions 6/6 ✓" or red "1 baki". */
    private fun permissionRow(): LinearLayout {
        val items = Perms.items(this)
        val onCount = items.count { it.on }
        val missing = items.size - onCount
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Ui.rounded(Ui.TILE, 999, this@MainActivity)
            setPadding(Ui.dp(this@MainActivity, 18), Ui.dp(this@MainActivity, 13),
                Ui.dp(this@MainActivity, 18), Ui.dp(this@MainActivity, 13))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = Ui.dp(this@MainActivity, 14) }
            isClickable = true
            setOnClickListener { showPermissionGate() }
        }
        row.addView(Ui.text(this, "Permissions", 15f, Ui.CREAM, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        row.addView(Ui.text(
            this,
            if (missing == 0) "$onCount/${items.size} ✓" else "$missing baki",
            15f, if (missing == 0) Ui.ORANGE else Ui.RED, bold = true
        ))
        return row
    }

    // ---------------- Shell ----------------
    private fun showTab(t: Int, rebuildNav: Boolean = true) {
        tab = t
        content.removeAllViews()
        val scroll = ScrollView(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(this@MainActivity, 20)
            setPadding(pad, pad, pad, Ui.dp(this@MainActivity, 16))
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
            else -> buildSetup(page)
        }
        scroll.addView(page)
        content.addView(scroll)
        page.alpha = 0f
        page.translationY = Ui.dp(this, 14).toFloat()
        page.animate().alpha(1f).translationY(0f).setDuration(240)
            .setInterpolator(android.view.animation.DecelerateInterpolator()).start()
        updateStartBar()
        if (rebuildNav) buildNav()
    }

    private fun updateStartBar() {
        startBar.removeAllViews()
        if (tab == 0 && !sessionRunning()) {
            startBar.visibility = View.VISIBLE
            startBar.addView(Ui.bigButton(this, "START FOCUS") { confirmStart() }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                )
            })
        } else {
            startBar.visibility = View.GONE
        }
    }

    private fun buildNav() {
        navRow.removeAllViews()
        val labels = listOf("Home", "Limit", "Routine", "Stats")
        val icons = listOf("⌂", "◔", "↻", "▥")
        for (i in labels.indices) {
            val selected = i == tab || (tab == 5 && i == 0) || (tab == 6 && i == 1) ||
                (tab == 7 && i == 0)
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
                    showTab(i)
                }
            }
            item.addView(Ui.text(this, icons[i], 17f, if (selected) Ui.DARK_TEXT else Ui.MUTED, bold = true).apply {
                gravity = Gravity.CENTER
            })
            item.addView(Ui.text(this, labels[i], 12f, if (selected) Ui.DARK_TEXT else Ui.MUTED, bold = selected).apply {
                gravity = Gravity.CENTER
            })
            navRow.addView(item)
        }
    }

    private fun header(page: LinearLayout, title: String, pill: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(ImageView(this).apply {
            contentDescription = "BlockOn logo"
            val size = Ui.dp(this@MainActivity, 44)
            layoutParams = LinearLayout.LayoutParams(size, size)
                .apply { rightMargin = Ui.dp(this@MainActivity, 12) }
            setImageResource(R.drawable.logo_flat)
        })
        row.addView(Ui.text(this, title, 27f, Ui.CREAM, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        row.addView(Ui.text(this, pill, 13f, Ui.CREAM, bold = true).apply {
            background = Ui.rounded(Ui.TILE, 999, this@MainActivity)
            setPadding(Ui.dp(this@MainActivity, 14), Ui.dp(this@MainActivity, 9),
                Ui.dp(this@MainActivity, 14), Ui.dp(this@MainActivity, 9))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = Ui.dp(this@MainActivity, 10) }
        })
        row.addView(Ui.text(this, "⚙", 20f, Ui.CREAM, bold = true).apply {
            gravity = Gravity.CENTER
            background = Ui.rounded(Ui.TILE, 999, this@MainActivity)
            val size = Ui.dp(this@MainActivity, 48)
            layoutParams = LinearLayout.LayoutParams(size, size)
            isClickable = true
            contentDescription = "Settings"
            Ui.pressFeedback(this)
            setOnClickListener { requireUnlock { showTab(4) } }
        })
        page.addView(row)
        page.addView(Ui.spacer(this, 16))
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
        step1.addView(permissionRow())
        page.addView(step1)

        val step2 = Ui.card(this)
        step2.addView(Ui.text(this, "2 · Bag", 17f, Ui.CREAM, bold = true))
        step2.addView(Ui.spacer(this, 6))
        step2.addView(Ui.text(
            this, "Phone stays open. Choose up to ${Prefs.MAX_BAG} more apps.",
            14f, Ui.MUTED
        ))
        step2.addView(Ui.spacer(this, 12))
        step2.addView(Ui.pillButton(this, "Choose bag apps (${Prefs.bag(this).size}/${Prefs.MAX_BAG})", filled = true) {
            returnTab = 8; showTab(5)
        })
        page.addView(step2)

        val step3 = Ui.card(this)
        step3.addView(Ui.text(this, "3 · Focus time", 17f, Ui.CREAM, bold = true))
        step3.addView(Ui.spacer(this, 12))
        step3.addView(Ui.pillButton(this, "Time · ${Ui.fmtMinutes(selectedMinutes.toLong())}", filled = true) {
            durationSheet("Focus time", selectedMinutes, Prefs.MAX_CUSTOM_MIN) { mins ->
                selectedMinutes = mins
                Prefs.setLastMinutes(this, mins)
                showTab(8)
            }
        })
        page.addView(step3)

        page.addView(Ui.bigButton(this, "Finish setup") {
            Prefs.setSetupDone(this)
            showTab(0)
        })
    }

    // ---------------- Home (compact, no preset cards) ----------------
    private fun buildHome(page: LinearLayout) {
        header(page, "BlockOn", "🔥 ${Prefs.streak(this)}")
        if (!Perms.allOn(this)) page.addView(permissionRow())

        val active = sessionRunning()
        wasActive = active
        val phase = Prefs.pomoPhase(this)
        val heightDp = resources.displayMetrics.heightPixels / resources.displayMetrics.density
        val ringSize = Ui.dp(this@MainActivity, if (heightDp < 640) 190 else 248)

        // Ring with time in the middle; tap = wheel picker.
        val ringBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ringSize, ringSize).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            isClickable = !active
            setOnClickListener {
                if (active) return@setOnClickListener
                if (pomoOn) pomoSheet()
                else durationSheet("Focus time", selectedMinutes, Prefs.MAX_CUSTOM_MIN) { mins ->
                    selectedMinutes = mins
                    Prefs.setLastMinutes(this@MainActivity, mins)
                    showTab(0)
                }
            }
        }
        homeRing = RingView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
            fraction = when {
                active -> {
                    val until = Prefs.activeUntil(this@MainActivity)
                    val since = Prefs.activeSince(this@MainActivity)
                    (Prefs.remainingMs(this@MainActivity).toFloat() / (until - since).coerceAtLeast(1))
                        .coerceIn(0f, 1f)
                }
                pomoOn -> 1f
                else -> (selectedMinutes.toFloat() / Prefs.MAX_CUSTOM_MIN).coerceIn(0.04f, 1f)
            }
        }
        ringBox.addView(homeRing)
        val center = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        val big = Ui.text(
            this,
            if (active) Ui.fmtDuration(Prefs.remainingMs(this))
            else if (pomoOn) Ui.fmtDuration(Prefs.pomoFocus(this) * 60_000L)
            else Ui.fmtDuration(selectedMinutes * 60_000L),
            52f, Ui.PEACH, bold = true
        ).apply { gravity = Gravity.CENTER }
        timerBig = big
        center.addView(big)
        center.addView(Ui.text(
            this,
            when {
                active && phase == "break" -> "Break · ${Prefs.pomoCyclesLeft(this)} rounds left"
                active -> "ends ${Ui.fmtClockTime(Prefs.activeUntil(this))}"
                else -> "tap ring to set time"
            },
            13f, Ui.MUTED
        ).apply { gravity = Gravity.CENTER })
        if (active) {
            homeTree = TreeView(this).apply {
                val size = Ui.dp(this@MainActivity, 74)
                layoutParams = LinearLayout.LayoutParams(size, size).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
                val until = Prefs.activeUntil(this@MainActivity)
                val since = Prefs.activeSince(this@MainActivity)
                growth = (1f - Prefs.remainingMs(this@MainActivity).toFloat() /
                    (until - since).coerceAtLeast(1)).coerceIn(0f, 1f)
            }
            center.addView(homeTree)
        }
        ringBox.addView(center)
        page.addView(ringBox)
        page.addView(Ui.spacer(this, 16))

        if (active) {
            page.addView(bagRowCard(editable = false))
            page.addView(Ui.text(
                this,
                if (Prefs.pomoPhase(this) == "break")
                    "Break time · ${Prefs.pomoCyclesLeft(this)} rounds left. Blocking resumes automatically."
                else "Session running · ends ${Ui.fmtClockTime(Prefs.activeUntil(this))}. Bag and routines cannot be edited until it ends.",
                13f, Ui.MUTED
            ).apply { gravity = Gravity.CENTER })
            return
        }

        // Timer / Pomodoro segmented control
        val toggleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = Ui.rounded(Ui.TILE, 999, this@MainActivity)
            val pad = Ui.dp(this@MainActivity, 5)
            setPadding(pad, pad, pad, pad)
        }
        val timerBtn = Ui.pillButton(this, "⏱ Timer", filled = !pomoOn) {
            pomoOn = false; Prefs.setPomoMode(this, false); showTab(0)
        }
        timerBtn.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            .apply { rightMargin = Ui.dp(this@MainActivity, 6) }
        val pomoBtn = Ui.pillButton(this, "🍅 Pomodoro", filled = pomoOn) {
            if (pomoOn) pomoSheet()
            else { pomoOn = true; Prefs.setPomoMode(this, true); showTab(0) }
        }
        pomoBtn.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        toggleRow.addView(timerBtn)
        toggleRow.addView(pomoBtn)
        page.addView(toggleRow)

        if (pomoOn) {
            page.addView(Ui.spacer(this, 12))
            page.addView(Ui.text(
                this,
                "🍅 ${Prefs.pomoFocus(this)} focus · ${Prefs.pomoRest(this)} rest · ${Prefs.pomoCycles(this)} rounds — tap to edit",
                15f, Ui.PEACH, bold = true
            ).apply {
                gravity = Gravity.CENTER
                isClickable = true
                setOnClickListener { pomoSheet() }
            })
        }
        page.addView(Ui.spacer(this, 16))
        page.addView(bagRowCard(editable = true))
    }

    /** Phone | up to 4 chosen apps, one neat row. Messages always open too. */
    private fun bagRowCard(editable: Boolean): LinearLayout {
        val card = Ui.card(this)
        val headerRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        headerRow.addView(Ui.text(this, "Your Bag · ${Prefs.bag(this).size + 2} apps", 16f, Ui.CREAM, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        if (editable) {
            headerRow.addView(Ui.text(this, "Edit", 14f, Ui.ORANGE, bold = true).apply {
                isClickable = true
                setOnClickListener {
                    if (sessionRunning()) {
                        Toast.makeText(this@MainActivity, "Bag cannot be edited during a session", Toast.LENGTH_SHORT).show()
                    } else if (requirePerms()) requireUnlock { returnTab = 0; showTab(5) }
                }
            })
        }
        card.addView(headerRow)
        card.addView(Ui.spacer(this, 12))

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        Apps.defaultPhonePackage(this)?.let { row.addView(appCell(it)) }
        row.addView(View(this).apply {
            background = Ui.rounded(Ui.TILE, 999, this@MainActivity)
            layoutParams = LinearLayout.LayoutParams(Ui.dp(this@MainActivity, 2), Ui.dp(this@MainActivity, 56))
                .apply { setMargins(Ui.dp(this@MainActivity, 4), Ui.dp(this@MainActivity, 4),
                    Ui.dp(this@MainActivity, 4), 0) }
        })
        val chosen = Prefs.bag(this).sortedBy { Apps.label(this, it).lowercase() }.take(Prefs.MAX_BAG)
        for (pkg in chosen) row.addView(appCell(pkg))
        if (editable && chosen.size < Prefs.MAX_BAG) row.addView(editCell())
        // Fill remaining slots so cells stay aligned.
        val filled = 1 + chosen.size + if (editable && chosen.size < Prefs.MAX_BAG) 1 else 0
        repeat((5 - filled).coerceAtLeast(0)) {
            row.addView(View(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
            })
        }
        card.addView(row)
        card.addView(Ui.spacer(this, 8))
        card.addView(Ui.text(this, "Messages always stays open too.", 12f, Ui.MUTED))
        return card
    }

    private fun appCell(pkg: String): LinearLayout {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            isClickable = true
            setOnClickListener {
                if (sessionRunning()) Apps.launch(this@MainActivity, pkg)
            }
        }
        val tile = FrameLayout(this).apply {
            background = Ui.rounded(Ui.TILE, 18, this@MainActivity)
            val size = Ui.dp(this@MainActivity, 56)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        tile.addView(ImageView(this).apply {
            val size = Ui.dp(this@MainActivity, 36)
            layoutParams = FrameLayout.LayoutParams(size, size, Gravity.CENTER)
            Apps.icon(this@MainActivity, pkg)?.let { setImageDrawable(it) }
        })
        cell.addView(tile)
        cell.addView(Ui.spacer(this, 6))
        cell.addView(Ui.text(this, Apps.label(this, pkg), 12f, Ui.MUTED).apply {
            gravity = Gravity.CENTER; maxLines = 1
        })
        return cell
    }

    private fun editCell(): LinearLayout {
        val cell = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            isClickable = true
            setOnClickListener {
                if (sessionRunning()) {
                    Toast.makeText(this@MainActivity, "Bag cannot be edited during a session", Toast.LENGTH_SHORT).show()
                } else if (requirePerms()) requireUnlock { returnTab = 0; showTab(5) }
            }
        }
        val tile = FrameLayout(this).apply {
            background = Ui.rounded(Ui.TILE, 18, this@MainActivity)
            val size = Ui.dp(this@MainActivity, 56)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        tile.addView(Ui.text(this, "+", 26f, Ui.CREAM, bold = true).apply {
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER
            )
        })
        cell.addView(tile)
        cell.addView(Ui.spacer(this, 6))
        cell.addView(Ui.text(this, "Add", 12f, Ui.MUTED).apply { gravity = Gravity.CENTER })
        return cell
    }

    private fun confirmStart() {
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
            "Phone and Messages always stay open. Choose up to ${Prefs.MAX_BAG} more apps.",
            14f, Ui.MUTED
        ))
        page.addView(Ui.spacer(this, 14))
        val always = mutableListOf<String>()
        Apps.defaultPhonePackage(this)?.let { always.add(it) }
        Apps.defaultSmsPackage(this)?.let { if (it !in always) always.add(it) }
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
                                Toast.makeText(this@MainActivity, "Bag full — max ${Prefs.MAX_BAG} chosen apps", Toast.LENGTH_SHORT).show()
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
        header(page, "5 second pause", "${Prefs.pauseApps(this).size} apps")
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
            empty.addView(Ui.text(this, "◔", 40f, Ui.ORANGE, bold = true).apply { gravity = Gravity.CENTER })
            empty.addView(Ui.spacer(this, 8))
            empty.addView(Ui.text(this, "No limits yet", 18f, Ui.CREAM, bold = true).apply { gravity = Gravity.CENTER })
            empty.addView(Ui.spacer(this, 4))
            empty.addView(Ui.text(
                this, "Add a daily time or open-count limit for an app. When it runs out, the app stays blocked until midnight.",
                14f, Ui.MUTED
            ).apply { gravity = Gravity.CENTER })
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

        page.addView(Ui.bigButton(this, "+  Add app limit") {
            if (requirePerms()) requireUnlock { showTab(6) }
        })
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

    /** Limit sheet: vertical selector for daily time + open count. 0 = off. */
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
            verticalDurationSheet("${Apps.label(this, pkg)} daily limit", mins, 480, allowOff = true) { v ->
                mins = v
                timeBtn.text = if (mins == 0) "Set daily time" else "Daily time · ${Ui.fmtMinutes(mins.toLong())}"
                timeBtn.background = if (mins > 0) Ui.orangeGradient(999, this) else Ui.rounded(Ui.TILE, 999, this)
                timeBtn.setTextColor(if (mins > 0) Ui.DARK_TEXT else Ui.CREAM)
            }
        }
        timeBtn.contentDescription = "Set daily time limit with vertical selector"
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
            nextCard.addView(Ui.text(
                this, "Blocks until ${Ui.fmtClockTime(next.second)} · warning 5 min before",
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
            page.addView(card)
        }
        routines.forEachIndexed { index, r ->
            val card = Ui.card(this)
            card.addView(Ui.text(this, r.name, 18f, Ui.CREAM, bold = true))
            card.addView(Ui.text(this, daysLabel(r.days) + if (r.on) " · Active" else " · Off", 13f, if (r.on) Ui.ORANGE else Ui.MUTED, bold = true))
            card.addView(Ui.spacer(this, 4))
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(Ui.text(
                this,
                "${Ui.fmtClockMin(r.startMin)} - ${Ui.fmtClockMin(r.endMin)}",
                24f, Ui.PEACH, bold = true
            ).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(Switch(this).apply {
                isChecked = r.on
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
            card.addView(row)
            card.addView(Ui.spacer(this, 10))
            val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            btnRow.addView(Ui.pillButton(this, "Edit", filled = false) {
                if (sessionRunning()) {
                    Toast.makeText(this, "Routines cannot be edited during a session", Toast.LENGTH_SHORT).show()
                } else requireUnlock { routineSheet(index) }
            }.apply {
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
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            card.addView(btnRow)
            page.addView(card)
        }

        if (routines.size < Prefs.MAX_ROUTINES) {
            page.addView(Ui.bigButton(this, "+  New routine") {
                if (sessionRunning()) {
                    Toast.makeText(this, "Routines cannot be edited during a session", Toast.LENGTH_SHORT).show()
                } else if (requirePerms()) requireUnlock { routineSheet(-1) }
            })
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
                    Toast.makeText(this, "Start and end cannot be same", Toast.LENGTH_SHORT).show()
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
        card.addView(chart)
        card.addView(Ui.spacer(this, 8))
        card.addView(selectedLabel)
        page.addView(card)

        val statsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val statCards = listOf(
            Triple("$streak", "day streak", true),
            Triple("$sessions", "sessions", false),
            Triple(if (avgMin > 0) Ui.fmtMinutes(avgMin) else "—", "avg session", false)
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

    private fun choiceSheet(title: String, options: List<String>, current: String, onPick: (String) -> Unit) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        lateinit var dialog: Dialog
        for (option in options) {
            box.addView(Ui.pillButton(this, (if (option == current) "✓ " else "") + option,
                filled = option == current) {
                onPick(option)
                dialog.dismiss()
            }.apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = Ui.dp(this@MainActivity, 10) }
            })
        }
        dialog = bottomSheet(title, box, primaryLabel = null, secondaryLabel = "Cancel")
    }

    private fun buildSettings(page: LinearLayout) {
        header(page, "Settings", "v1.3.0")

        // One-line permission row; tap expands the list.
        page.addView(permissionRow())
        page.addView(Ui.text(
            this,
            if (permExpanded) "Hide permission list" else "Show permission list",
            13f, Ui.MUTED, bold = true
        ).apply {
            gravity = Gravity.CENTER
            isClickable = true
            setOnClickListener { permExpanded = !permExpanded; showTab(4) }
        })
        page.addView(Ui.spacer(this, 14))
        if (permExpanded) page.addView(permissionListView())

        // Look customization
        val look = Ui.card(this)
        look.addView(Ui.text(this, "General", 17f, Ui.CREAM, bold = true))
        look.addView(settingRow("Accent color", "●") {
            val colors = listOf(
                "Orange" to "#FF922E", "Green" to "#55C878", "Blue" to "#42A5F5",
                "Purple" to "#AB7BE8", "Pink" to "#EC6FA5", "Teal" to "#26B8A6"
            )
            val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            lateinit var dialog: Dialog
            for ((name, hex) in colors) {
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, Ui.dp(this@MainActivity, 10), 0, Ui.dp(this@MainActivity, 10))
                    isClickable = true
                    setOnClickListener {
                        Prefs.setAccent(this@MainActivity, hex)
                        Ui.applyTheme(this@MainActivity)
                        dialog.dismiss()
                        showTab(4)
                    }
                }
                row.addView(View(this).apply {
                    background = Ui.rounded(Color.parseColor(hex), 999, this@MainActivity)
                    val size = Ui.dp(this@MainActivity, 30)
                    layoutParams = LinearLayout.LayoutParams(size, size)
                        .apply { rightMargin = Ui.dp(this@MainActivity, 14) }
                })
                row.addView(Ui.text(
                    this, name + if (Prefs.accent(this) == hex) "  ✓" else "",
                    16f, Ui.CREAM, bold = Prefs.accent(this) == hex
                ))
                box.addView(row)
            }
            dialog = bottomSheet("Accent color", box, primaryLabel = null, secondaryLabel = "Cancel")
        })
        look.addView(settingRow("Theme", Prefs.themeName(this)) {
            choiceSheet("Theme", listOf("Warm dark", "Pure black", "Deep brown"), Prefs.themeName(this)) { v ->
                Prefs.setThemeName(this, v)
                Ui.applyTheme(this)
                showTab(4)
            }
        })
        look.addView(settingRow("Font", Prefs.fontName(this)) {
            choiceSheet("Font", listOf("Default", "Serif", "Mono", "Condensed"), Prefs.fontName(this)) { v ->
                Prefs.setFontName(this, v)
                showTab(4)
            }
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
                hint = "HSC te A+ chai"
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
        extras.addView(settingRow("5 second pause", "", toggle = Switch(this).apply {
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
        extras.addView(Ui.text(
            this,
            "Reels/Shorts detection is best-effort. Notifications are never blocked.",
            12f, Ui.MUTED
        ))
        page.addView(extras)

        // Blocked websites
        val webCard = Ui.card(this)
        webCard.addView(Ui.text(this, "Blocked websites", 17f, Ui.CREAM, bold = true))
        webCard.addView(Ui.spacer(this, 6))
        webCard.addView(Ui.text(
            this, "Blocked in browsers during a session, even if the browser is in your Bag.",
            13f, Ui.MUTED
        ))
        webCard.addView(Ui.spacer(this, 12))
        val sites = Prefs.websites(this)
        if (sites.isEmpty()) {
            webCard.addView(Ui.text(this, "No website blocked yet", 14f, Ui.MUTED))
            webCard.addView(Ui.spacer(this, 10))
        }
        for (site in sites) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            row.addView(Ui.text(this, site, 15f, Ui.CREAM).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(Ui.pillButton(this, "✕", filled = false) {
                val l = Prefs.websites(this); l.remove(site)
                Prefs.setWebsites(this, l); showTab(4)
            })
            webCard.addView(row)
            webCard.addView(Ui.spacer(this, 8))
        }
        webCard.addView(Ui.pillButton(this, "+ Add website", filled = true) { addWebsiteSheet() })
        page.addView(webCard)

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

        // App management
        val appMgmt = Ui.card(this)
        appMgmt.addView(Ui.text(this, "App management", 17f, Ui.CREAM, bold = true))
        appMgmt.addView(settingRow("Allowed apps (Bag)", "${Prefs.bag(this).size}/${Prefs.MAX_BAG}") {
            if (!sessionRunning()) { returnTab = 4; showTab(5) }
            else Toast.makeText(this, "Bag cannot be edited during a session", Toast.LENGTH_SHORT).show()
        })
        appMgmt.addView(settingRow("Daily limits", "${Prefs.limits(this).size} apps") { showTab(1) })
        appMgmt.addView(settingRow("Routines", "${Prefs.routines(this).size} routines") { showTab(2) })
        page.addView(appMgmt)

        // Notifications (real toggles; notifications are never blocked)
        val notif = Ui.card(this)
        notif.addView(Ui.text(this, "Notifications", 17f, Ui.CREAM, bold = true))
        notif.addView(settingRow("Routine alerts", "", toggle = Switch(this).apply {
            isChecked = Prefs.notifyRoutine(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setNotifyRoutine(this@MainActivity, v) }
        }))
        notif.addView(settingRow("Session done alert", "", toggle = Switch(this).apply {
            isChecked = Prefs.notifyDone(this@MainActivity)
            setOnCheckedChangeListener { _, v -> Prefs.setNotifyDone(this@MainActivity, v) }
        }))
        notif.addView(Ui.text(
            this, "BlockOn never blocks your notifications or notification shade.",
            12f, Ui.MUTED
        ))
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
                selectedMinutes = Prefs.lastMinutes(this)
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
        about.addView(Ui.text(this, "About · BlockOn v1.3.0", 16f, Ui.CREAM, bold = true))
        about.addView(Ui.spacer(this, 6))
        about.addView(Ui.text(
            this,
            "Control your time. Protect your focus. Build your discipline.\nFree, offline, no account. All data stays on this device. Notifications are never blocked. The lock screen helps you keep your decision; it can still be turned off from Android Settings permissions.",
            13f, Ui.MUTED
        ))
        page.addView(about)
    }

    private fun addWebsiteSheet() {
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
                showTab(4)
                true
            } else {
                Toast.makeText(this, "Write like facebook.com", Toast.LENGTH_SHORT).show()
                false
            }
        })
    }
}
