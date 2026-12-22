package com.miskatul.blockon

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.TimePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.Calendar

class MainActivity : Activity() {

    private var tab = 0 // 0 Timer, 1 Bag, 2 Routine, 3 Stats
    private lateinit var content: FrameLayout
    private lateinit var navRow: LinearLayout
    private val handler = Handler(Looper.getMainLooper())

    // Timer selections
    private var selectedMinutes = 45
    private var pomoOn = false
    private var pomoCycles = 4

    private var wasActive = false
    private var timerBig: TextView? = null
    private val ticker = object : Runnable {
        override fun run() {
            Prefs.tick(this@MainActivity)
            val active = Prefs.activeUntil(this@MainActivity) > System.currentTimeMillis()
            if (tab == 0 && active != wasActive) {
                wasActive = active
                showTab(0, rebuildNav = false)
            } else if (tab == 0 && active) {
                timerBig?.text = Ui.fmtDuration(Prefs.remainingMs(this@MainActivity))
            }
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        navRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Ui.CARD)
            val pad = Ui.dp(this@MainActivity, 8)
            setPadding(pad, pad, pad, pad)
        }
        root.addView(content)
        root.addView(navRow)
        setContentView(root)
        showTab(0)
    }

    override fun onResume() {
        super.onResume()
        Prefs.tick(this)
        Prefs.scheduleAlarms(this)
        showTab(tab)
        handler.removeCallbacks(ticker)
        handler.postDelayed(ticker, 1000)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(ticker)
    }

    private fun accessibilityOn(): Boolean {
        return try {
            val enabled = Settings.Secure.getString(
                contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: ""
            enabled.contains(packageName)
        } catch (_: Exception) { false }
    }

    private fun showTab(t: Int, rebuildNav: Boolean = true) {
        tab = t
        content.removeAllViews()
        val scroll = ScrollView(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(this@MainActivity, 20)
            setPadding(pad, pad, pad, Ui.dp(this@MainActivity, 28))
        }
        when (t) {
            0 -> buildTimer(page)
            1 -> buildBag(page)
            2 -> buildRoutine(page)
            else -> buildStats(page)
        }
        scroll.addView(page)
        content.addView(scroll)
        if (rebuildNav) buildNav()
    }

    private fun buildNav() {
        navRow.removeAllViews()
        val labels = listOf("⏱ Timer", "🎒 Bag", "🔁 Routine", "📊 Stats")
        for (i in labels.indices) {
            val item = TextView(this).apply {
                text = labels[i]
                textSize = 14f
                gravity = Gravity.CENTER
                setTypeface(typeface, if (i == tab) Typeface.BOLD else Typeface.NORMAL)
                setTextColor(if (i == tab) Ui.ORANGE else Ui.MUTED)
                val py = Ui.dp(this@MainActivity, 12)
                setPadding(0, py, 0, py)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                isClickable = true
                setOnClickListener { showTab(i) }
            }
            navRow.addView(item)
        }
    }

    private fun header(page: LinearLayout, title: String, sub: String? = null) {
        page.addView(Ui.text(this, title, 28f, Ui.CREAM, bold = true))
        if (sub != null) {
            page.addView(Ui.spacer(this, 2))
            page.addView(Ui.text(this, sub, 14f, Ui.MUTED))
        }
        page.addView(Ui.spacer(this, 18))
    }

    // ---------------- Timer ----------------
    private fun buildTimer(page: LinearLayout) {
        header(page, "BlockOn", "Break your addiction")

        if (!accessibilityOn()) {
            val card = Ui.card(this)
            card.addView(Ui.text(this, "⚠️ Permission needed", 17f, Ui.ORANGE, bold = true))
            card.addView(Ui.spacer(this, 6))
            card.addView(Ui.text(this, "Turn on BlockOn in Accessibility settings so blocking works. If greyed out: Settings → Apps → BlockOn → ⋮ → Allow restricted settings.", 14f, Ui.MUTED))
            card.addView(Ui.spacer(this, 12))
            card.addView(Ui.pillButton(this, "Open Accessibility Settings", filled = true) {
                try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                catch (_: Exception) { Toast.makeText(this, "Open Settings → Accessibility", Toast.LENGTH_LONG).show() }
            })
            page.addView(card)
        }

        val active = Prefs.activeUntil(this) > System.currentTimeMillis()
        wasActive = active
        val phase = Prefs.pomoPhase(this)

        val timerCard = Ui.card(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
        val big = TextView(this).apply {
            timerBig = this
            typeface = Typeface.MONOSPACE
            setTypeface(Typeface.MONOSPACE, Typeface.BOLD)
            textSize = 58f
            setTextColor(Ui.CREAM)
            gravity = Gravity.CENTER
            text = if (active) Ui.fmtDuration(Prefs.remainingMs(this@MainActivity))
                   else Ui.fmtDuration(selectedMinutes * 60_000L)
        }
        timerCard.addView(big)
        val status = when {
            active && phase == "break" -> "Break — ${Prefs.pomoCyclesLeft(this)} rounds left"
            active && phase == "block" -> "Focus — ${Prefs.pomoCyclesLeft(this)} rounds left"
            active -> "Blocking now"
            pomoOn -> "Pomodoro 25 + 5"
            else -> "Ready"
        }
        timerCard.addView(Ui.text(this, status, 14f, Ui.ORANGE_LIGHT).apply { gravity = Gravity.CENTER })
        page.addView(timerCard)

        if (active) {
            val bagApps = Prefs.bag(this)
            if (bagApps.isNotEmpty()) {
                page.addView(Ui.text(this, "In your bag", 16f, Ui.CREAM, bold = true))
                page.addView(Ui.spacer(this, 8))
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                for (pkg in bagApps) {
                    val btn = Ui.pillButton(this, appLabel(pkg), filled = false) {
                        val launch = packageManager.getLaunchIntentForPackage(pkg)
                        if (launch != null) startActivity(launch)
                    }
                    btn.layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply { rightMargin = Ui.dp(this@MainActivity, 8) }
                    row.addView(btn)
                }
                page.addView(row)
                page.addView(Ui.spacer(this, 18))
            }
            page.addView(Ui.pillButton(this, "🪂 Parachute (${Prefs.parachutes(this)})", filled = false) {
                if (Prefs.useParachute(this)) {
                    Toast.makeText(this, "Session ended", Toast.LENGTH_SHORT).show()
                    showTab(0)
                } else Toast.makeText(this, "No parachute left", Toast.LENGTH_SHORT).show()
            })
            return
        }

        // Presets
        val presets = listOf(15 to "15 min", 45 to "45 min", 180 to "3 hours")
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((mins, label) in presets) {
            val chip = Ui.pillButton(this, label, filled = !pomoOn && selectedMinutes == mins) {
                selectedMinutes = mins; pomoOn = false; showTab(0)
            }
            chip.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = Ui.dp(this@MainActivity, 8) }
            presetRow.addView(chip)
        }
        val custom = Ui.pillButton(this, "Custom", filled = false) { customTimeDialog() }
        custom.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        presetRow.addView(custom)
        page.addView(presetRow)
        page.addView(Ui.spacer(this, 14))

        // Pomodoro
        val pomoCard = Ui.card(this)
        val pomoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        pomoRow.addView(Ui.text(this, "🍅 Pomodoro", 16f, Ui.CREAM, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        pomoRow.addView(Switch(this).apply {
            isChecked = pomoOn
            setOnCheckedChangeListener { _, v -> pomoOn = v; showTab(0) }
        })
        pomoCard.addView(pomoRow)
        if (pomoOn) {
            pomoCard.addView(Ui.spacer(this, 10))
            pomoCard.addView(Ui.text(this, "Block 25m · Break 5m · Cycles", 14f, Ui.MUTED))
            pomoCard.addView(Ui.spacer(this, 8))
            val cycleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (n in listOf(2, 4, 6, 8)) {
                val chip = Ui.pillButton(this, "$n", filled = pomoCycles == n) {
                    pomoCycles = n; showTab(0)
                }
                chip.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = Ui.dp(this@MainActivity, 8) }
                cycleRow.addView(chip)
            }
            pomoCard.addView(cycleRow)
        }
        page.addView(pomoCard)

        // Slide to start
        page.addView(Ui.spacer(this, 6))
        page.addView(Ui.text(this, "Slide to start →", 15f, Ui.ORANGE, bold = true).apply {
            gravity = Gravity.CENTER
        })
        val seek = SeekBar(this).apply {
            max = 100
            progress = 0
            progressTintList = android.content.res.ColorStateList.valueOf(Ui.ORANGE)
            thumbTintList = android.content.res.ColorStateList.valueOf(Ui.ORANGE)
            setPadding(Ui.dp(this@MainActivity, 24), Ui.dp(this@MainActivity, 16),
                Ui.dp(this@MainActivity, 24), Ui.dp(this@MainActivity, 16))
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    if (fromUser && p >= 95) {
                        sb?.progress = 0
                        startFocus()
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    if ((sb?.progress ?: 0) < 95) sb?.progress = 0
                }
            })
        }
        page.addView(seek)
        page.addView(Ui.text(this, "🪂 Parachutes: ${Prefs.parachutes(this)}", 13f, Ui.MUTED).apply {
            gravity = Gravity.CENTER
        })
    }

    private fun startFocus() {
        if (!accessibilityOn()) {
            Toast.makeText(this, "Turn on Accessibility first", Toast.LENGTH_LONG).show()
            try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (_: Exception) { }
            return
        }
        if (pomoOn) Prefs.startPomodoro(this, 25, 5, pomoCycles)
        else Prefs.startSession(this, selectedMinutes)
        Toast.makeText(this, "Focus started", Toast.LENGTH_SHORT).show()
        showTab(0)
    }

    private fun customTimeDialog() {
        val input = EditText(this).apply {
            hint = "Minutes (1–720)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(selectedMinutes.toString())
            setSelection(text.length)
        }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Custom time")
            .setView(input)
            .setPositiveButton("OK") { _, _ ->
                val v = input.text.toString().toIntOrNull()
                if (v != null && v in 1..720) {
                    selectedMinutes = v; pomoOn = false; showTab(0)
                } else Toast.makeText(this, "1–720 minutes", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg.substringAfterLast('.') }

    // ---------------- Bag ----------------
    private fun buildBag(page: LinearLayout) {
        val bag = Prefs.bag(this)
        header(page, "🎒 Bag", "Only these 3 apps stay open · ${bag.size}/3")

        // Websites
        val webCard = Ui.card(this)
        webCard.addView(Ui.text(this, "🌐 Blocked websites", 16f, Ui.CREAM, bold = true))
        webCard.addView(Ui.spacer(this, 8))
        val sites = Prefs.websites(this)
        if (sites.isEmpty()) {
            webCard.addView(Ui.text(this, "No website blocked yet", 14f, Ui.MUTED))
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
                Prefs.setWebsites(this, l); showTab(1)
            })
            webCard.addView(row)
            webCard.addView(Ui.spacer(this, 6))
        }
        webCard.addView(Ui.spacer(this, 4))
        webCard.addView(Ui.pillButton(this, "+ Add website", filled = true) { addWebsiteDialog() })
        page.addView(webCard)

        // Apps
        page.addView(Ui.text(this, "Apps", 16f, Ui.CREAM, bold = true))
        page.addView(Ui.spacer(this, 8))
        val apps = launchableApps()
        for ((pkg, label) in apps) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = Ui.rounded(Ui.CARD, 16, this@MainActivity)
                val pad = Ui.dp(this@MainActivity, 12)
                setPadding(pad, pad, pad, pad)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = Ui.dp(this@MainActivity, 8) }
            }
            val icon = ImageView(this).apply {
                val size = Ui.dp(this@MainActivity, 40)
                layoutParams = LinearLayout.LayoutParams(size, size)
                    .apply { rightMargin = Ui.dp(this@MainActivity, 12) }
                try { setImageDrawable(packageManager.getApplicationIcon(pkg)) } catch (_: Exception) { }
            }
            row.addView(icon)
            row.addView(Ui.text(this, label, 16f, Ui.CREAM).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            val check = CheckBox(this).apply {
                isChecked = pkg in bag
                setOnCheckedChangeListener { _, checked ->
                    val current = Prefs.bag(this@MainActivity)
                    if (checked) {
                        if (current.size >= 3) {
                            isChecked = false
                            Toast.makeText(this@MainActivity, "Bag full — max 3 apps", Toast.LENGTH_SHORT).show()
                            return@setOnCheckedChangeListener
                        }
                        current.add(pkg)
                    } else current.remove(pkg)
                    Prefs.setBag(this@MainActivity, current)
                    if (checked) Toast.makeText(this@MainActivity, "Bag ${current.size}/3", Toast.LENGTH_SHORT).show()
                }
            }
            row.addView(check)
            row.setOnClickListener { check.isChecked = !check.isChecked }
            page.addView(row)
        }
    }

    private fun launchableApps(): List<Pair<String, String>> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try { packageManager.queryIntentActivities(intent, 0) } catch (_: Exception) { emptyList() }
        val seen = mutableSetOf<String>()
        val out = mutableListOf<Pair<String, String>>()
        for (ri in resolved) {
            val pkg = ri.activityInfo.packageName
            if (pkg == packageName || pkg in seen) continue
            seen.add(pkg)
            out.add(pkg to ri.loadLabel(packageManager).toString())
        }
        return out.sortedBy { it.second.lowercase() }
    }

    private fun addWebsiteDialog() {
        val input = EditText(this).apply {
            hint = "facebook.com"
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Block website")
            .setView(input)
            .setPositiveButton("Add") { _, _ ->
                val site = Prefs.normalizeSite(input.text.toString())
                if (site.contains(".")) {
                    val l = Prefs.websites(this)
                    if (site !in l) l.add(site)
                    Prefs.setWebsites(this, l)
                    showTab(1)
                } else Toast.makeText(this, "Write like facebook.com", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------------- Routine ----------------
    private fun buildRoutine(page: LinearLayout) {
        header(page, "🔁 Routine", "Starts automatically")
        val routines = Prefs.routines(this)
        if (routines.isEmpty()) {
            val card = Ui.card(this)
            card.addView(Ui.text(this, "No routine yet", 15f, Ui.MUTED))
            page.addView(card)
        }
        val dayNames = mapOf(1 to "Sun", 2 to "Mon", 3 to "Tue", 4 to "Wed", 5 to "Thu", 6 to "Fri", 7 to "Sat")
        routines.forEachIndexed { index, r ->
            val card = Ui.card(this)
            val top = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(Ui.text(this, r.name, 17f, Ui.CREAM, bold = true).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            top.addView(Switch(this).apply {
                isChecked = r.on
                setOnCheckedChangeListener { _, v ->
                    val list = Prefs.routines(this@MainActivity)
                    if (index in list.indices) { list[index].on = v; Prefs.setRoutines(this@MainActivity, list) }
                }
            })
            card.addView(top)
            card.addView(Ui.spacer(this, 6))
            val days = r.days.sorted().joinToString(" ") { dayNames[it] ?: "" }
            card.addView(Ui.text(this, "$days · ${fmtClock(r.startMin)} – ${fmtClock(r.endMin)}", 14f, Ui.MUTED))
            card.addView(Ui.spacer(this, 10))
            val btnRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            btnRow.addView(Ui.pillButton(this, "Edit", filled = false) { routineDialog(index) }.apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = Ui.dp(this@MainActivity, 8) }
            })
            btnRow.addView(Ui.pillButton(this, "Delete", filled = false) {
                val list = Prefs.routines(this)
                if (index in list.indices) { list.removeAt(index); Prefs.setRoutines(this, list) }
                showTab(2)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            card.addView(btnRow)
            page.addView(card)
        }
        page.addView(Ui.pillButton(this, "+ New routine", filled = true) { routineDialog(-1) })
    }

    private fun fmtClock(min: Int): String {
        val h24 = min / 60; val m = min % 60
        val ampm = if (h24 < 12) "AM" else "PM"
        val h = when { h24 == 0 -> 12; h24 > 12 -> h24 - 12; else -> h24 }
        return String.format("%d:%02d %s", h, m, ampm)
    }

    private fun routineDialog(editIndex: Int) {
        val existing = if (editIndex >= 0) Prefs.routines(this).getOrNull(editIndex) else null
        val nameInput = EditText(this).apply {
            hint = "Name (Study, Sleep…)"
            setText(existing?.name ?: "")
        }
        val days = (existing?.days ?: mutableSetOf(2, 3, 4, 5, 6)).toMutableSet()
        var startMin = existing?.startMin ?: 21 * 60
        var endMin = existing?.endMin ?: 23 * 60

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(this@MainActivity, 20)
            setPadding(pad, pad, pad, 0)
        }
        container.addView(nameInput)
        container.addView(Ui.spacer(this, 12))

        val dayRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val dayOrder = listOf(2 to "M", 3 to "T", 4 to "W", 5 to "T", 6 to "F", 7 to "S", 1 to "S")
        for ((day, label) in dayOrder) {
            lateinit var chip: TextView
            chip = Ui.pillButton(this, label, filled = day in days) {
                if (day in days) days.remove(day) else days.add(day)
                chip.background = Ui.rounded(if (day in days) Ui.ORANGE else Ui.CARD2, 999, this)
                chip.setTextColor(if (day in days) android.graphics.Color.parseColor("#1D1208") else Ui.CREAM)
            }
            chip.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = Ui.dp(this@MainActivity, 4) }
            dayRow.addView(chip)
        }
        container.addView(dayRow)
        container.addView(Ui.spacer(this, 14))

        lateinit var startBtn: TextView
        lateinit var endBtn: TextView
        startBtn = Ui.pillButton(this, "Start ${fmtClock(startMin)}", filled = false) {
            TimePickerDialog(this, { _, h, m ->
                startMin = h * 60 + m
                startBtn.text = "Start ${fmtClock(startMin)}"
            }, startMin / 60, startMin % 60, false).show()
        }
        endBtn = Ui.pillButton(this, "End ${fmtClock(endMin)}", filled = false) {
            TimePickerDialog(this, { _, h, m ->
                endMin = h * 60 + m
                endBtn.text = "End ${fmtClock(endMin)}"
            }, endMin / 60, endMin % 60, false).show()
        }
        val timeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        startBtn.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            .apply { rightMargin = Ui.dp(this@MainActivity, 8) }
        endBtn.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        timeRow.addView(startBtn); timeRow.addView(endBtn)
        container.addView(timeRow)

        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle(if (existing == null) "New routine" else "Edit routine")
            .setView(container)
            .setPositiveButton("Save") { _, _ ->
                if (days.isEmpty()) {
                    Toast.makeText(this, "Select at least one day", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                if (startMin == endMin) {
                    Toast.makeText(this, "Start and end cannot be same", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val name = nameInput.text.toString().trim().ifEmpty { "Routine" }
                val list = Prefs.routines(this)
                val routine = Routine(name, days, startMin, endMin, existing?.on ?: true)
                if (editIndex in list.indices) list[editIndex] = routine else list.add(routine)
                Prefs.setRoutines(this, list)
                showTab(2)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------------- Stats ----------------
    private fun buildStats(page: LinearLayout) {
        header(page, "📊 Stats")
        val now = System.currentTimeMillis()
        val today = Prefs.statsForDay(this, now)
        val cal = Calendar.getInstance()
        cal.set(Calendar.DAY_OF_MONTH, 1)
        val month = Prefs.statsSince(this, cal.timeInMillis)
        cal.set(Calendar.DAY_OF_YEAR, 1)
        val year = Prefs.statsSince(this, cal.timeInMillis)
        val streak = Prefs.streak(this)

        val summary = Ui.card(this)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((label, value) in listOf("Day" to today, "Month" to month, "Year" to year)) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(Ui.text(this, Ui.fmtMinutes(value), 22f, Ui.ORANGE, bold = true).apply { gravity = Gravity.CENTER })
            col.addView(Ui.text(this, label, 13f, Ui.MUTED).apply { gravity = Gravity.CENTER })
            row.addView(col)
        }
        summary.addView(row)
        page.addView(summary)

        // Tower
        val towerCard = Ui.card(this)
        towerCard.addView(Ui.text(this, "🗼 Tower · 🔥 $streak day streak", 16f, Ui.CREAM, bold = true))
        towerCard.addView(Ui.spacer(this, 12))
        val floors = streak.coerceIn(0, 14)
        if (floors == 0) {
            towerCard.addView(Ui.text(this, "Finish a session to build floor 1", 14f, Ui.MUTED))
        } else {
            for (i in floors downTo 1) {
                val floor = View(this).apply {
                    background = Ui.rounded(if (i == floors) Ui.ORANGE else Ui.CARD2, 6, this@MainActivity)
                    layoutParams = LinearLayout.LayoutParams(
                        Ui.dp(this@MainActivity, 60 + i * 8), Ui.dp(this@MainActivity, 16)
                    ).apply {
                        gravity = Gravity.CENTER_HORIZONTAL
                        bottomMargin = Ui.dp(this@MainActivity, 4)
                    }
                }
                towerCard.addView(floor)
            }
        }
        page.addView(towerCard)

        // Last 7 days
        val weekCard = Ui.card(this)
        weekCard.addView(Ui.text(this, "Last 7 days", 16f, Ui.CREAM, bold = true))
        weekCard.addView(Ui.spacer(this, 12))
        val days = (6 downTo 0).map { offset ->
            val c = Calendar.getInstance(); c.add(Calendar.DAY_OF_YEAR, -offset)
            c to Prefs.statsForDay(this, c.timeInMillis)
        }
        val maxVal = days.maxOf { it.second }.coerceAtLeast(1)
        val barRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
        }
        val dayLetters = arrayOf("S", "M", "T", "W", "T", "F", "S")
        for ((c, value) in days) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            col.addView(Ui.text(this, Ui.fmtMinutes(value), 11f, Ui.MUTED).apply { gravity = Gravity.CENTER })
            col.addView(Ui.spacer(this, 4))
            val barH = (8 + (value.toFloat() / maxVal) * 90).toInt()
            col.addView(View(this).apply {
                background = Ui.rounded(Ui.ORANGE, 6, this@MainActivity)
                layoutParams = LinearLayout.LayoutParams(Ui.dp(this@MainActivity, 22), Ui.dp(this@MainActivity, barH))
                    .apply { gravity = Gravity.CENTER_HORIZONTAL }
            })
            col.addView(Ui.spacer(this, 4))
            col.addView(Ui.text(this, dayLetters[c.get(Calendar.DAY_OF_WEEK) - 1], 12f, Ui.MUTED).apply {
                gravity = Gravity.CENTER
            })
            barRow.addView(col)
        }
        weekCard.addView(barRow)
        page.addView(weekCard)

        page.addView(Ui.text(this, "BlockOn v1.0.0 · Free forever", 12f, Ui.MUTED).apply {
            gravity = Gravity.CENTER
        })
    }
}
