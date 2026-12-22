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
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.util.Calendar

class MainActivity : Activity() {

    // 0 Home, 1 Limit, 2 Routine, 3 Stats, 4 Settings, 5 Bag edit, 6 Limit picker
    private var tab = 0
    private lateinit var content: FrameLayout
    private lateinit var navRow: LinearLayout
    private val handler = Handler(Looper.getMainLooper())

    private var selectedMinutes = 25
    private var pomoOn = false
    private var pomoCycles = 4

    private var wasActive = false
    private var timerBig: TextView? = null
    private var gateShownThisLaunch = false
    private var wellDoneShowing = false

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
            }
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Notify.ensureChannels(this)
        // Migration: Phone/Messages are always allowed now, so they no
        // longer count against the 5 chosen bag apps.
        Prefs.setBag(this, Prefs.bag(this) - Prefs.alwaysAllowed(this) - packageName)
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
            background = Ui.rounded(Ui.CARD, 999, this@MainActivity)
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
        root.addView(navRow)
        setContentView(root)
        showTab(0)
    }

    override fun onResume() {
        super.onResume()
        val events = Prefs.tick(this)
        FocusService.handleEvents(this, events)
        Prefs.scheduleAlarms(this)
        FocusService.startIfNeeded(this)
        Perms.checkTurnedOff(this)
        showTab(tab)
        if (!gateShownThisLaunch && !Perms.allOn(this)) {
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
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Well done")
            .setMessage("You focused ${Ui.fmtMinutes(minutes.toLong())} · ${Prefs.streak(this)} day streak")
            .setPositiveButton("Done") { _, _ -> Prefs.clearWellDone(this) }
            .setOnDismissListener { wellDoneShowing = false; Prefs.clearWellDone(this) }
            .show()
    }

    // ---------------- Permission gate ----------------
    private fun showPermissionGate() {
        val missing = Perms.missing(this)
        if (missing.isEmpty()) return
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(this@MainActivity, 20)
            setPadding(pad, pad, pad, 0)
        }
        container.addView(Ui.text(
            this,
            "BlockOn needs these permissions to block apps. Features stay off until all are on.",
            14f, Ui.MUTED
        ))
        container.addView(Ui.spacer(this, 14))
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
        val scroll = ScrollView(this).apply { addView(container) }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Permissions needed")
            .setView(scroll)
            .setPositiveButton("Later", null)
            .show()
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

    /** Returns true if features may run; otherwise shows the gate. */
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
        content.removeAllViews()
        val scroll = ScrollView(this)
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = Ui.dp(this@MainActivity, 20)
            setPadding(pad, pad, pad, Ui.dp(this@MainActivity, 24))
        }
        when (t) {
            0 -> buildHome(page)
            1 -> buildLimit(page)
            2 -> buildRoutine(page)
            3 -> buildStats(page)
            4 -> buildSettings(page)
            5 -> buildBagEdit(page)
            else -> buildLimitPicker(page)
        }
        scroll.addView(page)
        content.addView(scroll)
        if (rebuildNav) buildNav()
    }

    private fun buildNav() {
        navRow.removeAllViews()
        val labels = listOf("Home", "Limit", "Routine", "Stats")
        for (i in labels.indices) {
            val selected = i == tab || (tab == 5 && i == 0) || (tab == 6 && i == 1)
            val item = TextView(this).apply {
                text = labels[i]
                textSize = 15f
                gravity = Gravity.CENTER
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(if (selected) Ui.DARK_TEXT else Ui.MUTED)
                background = if (selected) Ui.rounded(Ui.ORANGE, 999, this@MainActivity) else null
                val py = Ui.dp(this@MainActivity, 13)
                setPadding(0, py, 0, py)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                isClickable = true
                setOnClickListener { showTab(i) }
            }
            navRow.addView(item)
        }
    }

    private fun header(page: LinearLayout, title: String, pill: String) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(ImageView(this).apply {
            val size = Ui.dp(this@MainActivity, 44)
            layoutParams = LinearLayout.LayoutParams(size, size)
                .apply { rightMargin = Ui.dp(this@MainActivity, 12) }
            setImageResource(R.drawable.logo_flat)
        })
        row.addView(Ui.text(this, title, 26f, Ui.CREAM, bold = true).apply {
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
            val size = Ui.dp(this@MainActivity, 44)
            layoutParams = LinearLayout.LayoutParams(size, size)
            isClickable = true
            setOnClickListener { showTab(4) }
        })
        page.addView(row)
        page.addView(Ui.spacer(this, 18))
    }

    // ---------------- Home ----------------
    private fun buildHome(page: LinearLayout) {
        header(page, "BlockOn", "${Prefs.streak(this)} day streak")

        if (!Perms.allOn(this)) {
            val card = Ui.card(this)
            card.addView(Ui.text(this, "Permissions needed", 17f, Ui.ORANGE, bold = true))
            card.addView(Ui.spacer(this, 6))
            val missing = Perms.missing(this).joinToString(", ") { it.title }
            card.addView(Ui.text(this, "Still off: $missing", 14f, Ui.MUTED))
            card.addView(Ui.spacer(this, 12))
            card.addView(Ui.pillButton(this, "Fix permissions", filled = true) { showPermissionGate() })
            page.addView(card)
        }

        val active = sessionRunning()
        wasActive = active
        val phase = Prefs.pomoPhase(this)

        val timerCard = Ui.card(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
        timerCard.addView(Ui.text(this, "FOCUS TIMER", 13f, Ui.MUTED, bold = true).apply {
            gravity = Gravity.CENTER; letterSpacing = 0.18f
        })
        timerCard.addView(Ui.spacer(this, 10))
        val big = Ui.text(
            this,
            if (active) Ui.fmtDuration(Prefs.remainingMs(this))
            else Ui.fmtDuration(selectedMinutes * 60_000L),
            72f, Ui.PEACH, bold = true
        ).apply { gravity = Gravity.CENTER }
        timerBig = big
        timerCard.addView(big)
        val status = when {
            active && phase == "break" -> "Break — ${Prefs.pomoCyclesLeft(this)} rounds left"
            active && phase == "block" -> "Focus — ${Prefs.pomoCyclesLeft(this)} rounds left · ends ${Ui.fmtClockTime(Prefs.activeUntil(this))}"
            active -> "Blocking now · ends ${Ui.fmtClockTime(Prefs.activeUntil(this))}"
            pomoOn -> "Pomodoro 25 + 5 · $pomoCycles cycles"
            else -> "Pick a time, then start"
        }
        timerCard.addView(Ui.spacer(this, 6))
        timerCard.addView(Ui.text(this, status, 14f, Ui.MUTED).apply { gravity = Gravity.CENTER })
        page.addView(timerCard)

        if (active) {
            page.addView(bagCard(editable = false))
            page.addView(Ui.text(
                this,
                "Session running. Bag and routines cannot be edited until it ends.",
                13f, Ui.MUTED
            ).apply { gravity = Gravity.CENTER })
            return
        }

        // Presets 15 / 25 / 45 / 3h
        val presets = listOf(15 to "15" to "min", 25 to "25" to "min", 45 to "45" to "min", 180 to "3" to "hours")
        val presetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for ((pair, unit) in presets) {
            val (mins, num) = pair
            val selected = !pomoOn && selectedMinutes == mins
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = Ui.rounded(if (selected) Ui.CREAM else Ui.TILE, 22, this@MainActivity)
                setPadding(0, Ui.dp(this@MainActivity, 16), 0, Ui.dp(this@MainActivity, 16))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = Ui.dp(this@MainActivity, 10) }
                isClickable = true
                setOnClickListener { selectedMinutes = mins; pomoOn = false; showTab(0) }
            }
            tile.addView(Ui.text(this, num, 26f, if (selected) Ui.DARK_TEXT else Ui.CREAM, bold = true)
                .apply { gravity = Gravity.CENTER })
            tile.addView(Ui.text(this, unit, 13f, if (selected) Ui.DARK_TEXT else Ui.MUTED)
                .apply { gravity = Gravity.CENTER })
            presetRow.addView(tile)
        }
        page.addView(presetRow)
        page.addView(Ui.spacer(this, 12))
        val customSelected = !pomoOn && selectedMinutes !in listOf(15, 25, 45, 180)
        page.addView(Ui.pillButton(
            this,
            if (customSelected) "Custom · ${Ui.fmtMinutes(selectedMinutes.toLong())}" else "Custom time (max 8h)",
            filled = customSelected
        ) { customTimeDialog() })
        page.addView(Ui.spacer(this, 14))

        page.addView(bagCard(editable = true))

        // Pomodoro card
        val pomoCard = Ui.card(this)
        val pomoRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val pomoText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        pomoText.addView(Ui.text(this, "Pomodoro", 17f, Ui.CREAM, bold = true))
        pomoText.addView(Ui.text(this, "25 min focus + 5 min break", 14f, Ui.MUTED))
        pomoRow.addView(pomoText)
        pomoRow.addView(Switch(this).apply {
            isChecked = pomoOn
            setOnCheckedChangeListener { _, v -> pomoOn = v; showTab(0) }
        })
        pomoCard.addView(pomoRow)
        if (pomoOn) {
            pomoCard.addView(Ui.spacer(this, 12))
            pomoCard.addView(Ui.text(this, "Cycles", 14f, Ui.MUTED))
            pomoCard.addView(Ui.spacer(this, 8))
            val cycleRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (n in 2..8) {
                val chip = Ui.pillButton(this, "$n", filled = pomoCycles == n) {
                    pomoCycles = n; showTab(0)
                }
                chip.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = Ui.dp(this@MainActivity, 6) }
                cycleRow.addView(chip)
            }
            pomoCard.addView(cycleRow)
        }
        page.addView(pomoCard)

        page.addView(Ui.bigButton(this, "⏻  START FOCUS") { confirmStart() })
    }

    private fun allowedApps(): List<String> {
        val out = mutableListOf<String>()
        Apps.defaultPhonePackage(this)?.let { out.add(it) }
        Apps.defaultSmsPackage(this)?.let { if (it !in out) out.add(it) }
        for (pkg in Prefs.bag(this).sortedBy { Apps.label(this, it).lowercase() }) {
            if (pkg !in out) out.add(pkg)
        }
        return out
    }

    private fun bagCard(editable: Boolean): LinearLayout {
        val card = Ui.card(this)
        val allowed = allowedApps()
        val headerRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        headerRow.addView(Ui.text(this, "Bag", 17f, Ui.CREAM, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        headerRow.addView(Ui.text(this, "${allowed.size} apps", 14f, Ui.ORANGE, bold = true))
        card.addView(headerRow)
        card.addView(Ui.spacer(this, 14))

        val cells = allowed.map { it to false } + if (editable) listOf("" to true) else emptyList()
        var i = 0
        while (i < cells.size) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (j in 0 until 4) {
                val idx = i + j
                when {
                    idx < cells.size && cells[idx].second -> row.addView(editCell())
                    idx < cells.size -> row.addView(appCell(cells[idx].first))
                    else -> row.addView(View(this).apply {
                        layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
                    })
                }
            }
            card.addView(row)
            if (i + 4 < cells.size) card.addView(Ui.spacer(this, 14))
            i += 4
        }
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
            val size = Ui.dp(this@MainActivity, 60)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        tile.addView(ImageView(this).apply {
            val size = Ui.dp(this@MainActivity, 38)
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
                } else if (requirePerms()) showTab(5)
            }
        }
        val tile = FrameLayout(this).apply {
            background = Ui.rounded(Ui.TILE, 18, this@MainActivity)
            val size = Ui.dp(this@MainActivity, 60)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
        }
        tile.addView(Ui.text(this, "+", 28f, Ui.CREAM, bold = true).apply {
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER
            )
        })
        cell.addView(tile)
        cell.addView(Ui.spacer(this, 6))
        cell.addView(Ui.text(this, "Edit", 12f, Ui.MUTED).apply { gravity = Gravity.CENTER })
        return cell
    }

    private fun customTimeDialog() {
        val input = EditText(this).apply {
            hint = "Minutes (1–480)"
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(selectedMinutes.toString())
            setSelection(text.length)
        }
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Custom time")
            .setView(input)
            .setPositiveButton("OK") { _, _ ->
                val v = input.text.toString().toIntOrNull()
                if (v != null && v in 1..Prefs.MAX_CUSTOM_MIN) {
                    selectedMinutes = v; pomoOn = false; showTab(0)
                } else Toast.makeText(this, "1–480 minutes (max 8h)", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmStart() {
        if (!requirePerms()) return
        val totalMin = if (pomoOn) pomoCycles * 25 + (pomoCycles - 1) * 5 else selectedMinutes
        val endAt = System.currentTimeMillis() + totalMin * 60_000L
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            val pad = Ui.dp(this@MainActivity, 24)
            setPadding(pad, pad, pad, 0)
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
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setView(container)
            .setPositiveButton("Lock now") { _, _ -> startFocus() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun startFocus() {
        if (pomoOn) Prefs.startPomodoro(this, 25, 5, pomoCycles)
        else Prefs.startSession(this, selectedMinutes)
        FocusService.startIfNeeded(this)
        Toast.makeText(this, "Focus started", Toast.LENGTH_SHORT).show()
        try {
            startActivity(Intent(this, BlockActivity::class.java))
        } catch (_: Exception) { showTab(0) }
    }

    // ---------------- Bag edit ----------------
    private fun buildBagEdit(page: LinearLayout) {
        header(page, "Bag", "${Prefs.bag(this).size}/${Prefs.MAX_BAG} chosen")
        page.addView(Ui.text(
            this,
            "Phone and Messages always stay open. Choose up to ${Prefs.MAX_BAG} more apps.",
            14f, Ui.MUTED
        ))
        page.addView(Ui.spacer(this, 14))

        // Always allowed pinned rows
        val always = mutableListOf<String>()
        Apps.defaultPhonePackage(this)?.let { always.add(it) }
        Apps.defaultSmsPackage(this)?.let { if (it !in always) always.add(it) }
        for (pkg in always) {
            page.addView(appRow(pkg, trailing = "Always"))
        }
        page.addView(Ui.spacer(this, 8))

        val search = EditText(this).apply {
            hint = "Search apps"
            setTextColor(Ui.CREAM)
            setHintTextColor(Ui.MUTED)
            background = Ui.rounded(Ui.TILE, 16, this@MainActivity)
            val pad = Ui.dp(this@MainActivity, 16)
            setPadding(pad, pad, pad, pad)
        }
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
            if (filtered.isEmpty()) {
                listBox.addView(Ui.text(this, "No app found", 14f, Ui.MUTED))
            }
            for ((pkg, label) in filtered) {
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
        page.addView(Ui.pillButton(this, "Done", filled = true) { showTab(0) })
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

    // ---------------- Daily limit ----------------
    private fun buildLimit(page: LinearLayout) {
        header(page, "Daily limit", "Today")
        val limits = Prefs.limits(this)
        var usedTotal = 0L
        var limitTotal = 0L
        for ((pkg, mins) in limits) {
            val used = Prefs.usedTodayMin(this, pkg).coerceAtLeast(0)
            usedTotal += used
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

        for ((pkg, mins) in limits.entries.sortedBy { Apps.label(this, it.key).lowercase() }) {
            val used = Prefs.usedTodayMin(this, pkg).coerceAtLeast(0)
            val reached = used >= mins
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
                if (reached) "Blocked today" else "${mins - used} min left",
                13f, if (reached) Ui.RED else Ui.MUTED, bold = reached
            ))
            card.addView(top)
            card.addView(Ui.spacer(this, 12))
            card.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = mins.coerceAtLeast(1)
                progress = used.toInt().coerceAtMost(max)
                progressTintList = android.content.res.ColorStateList.valueOf(
                    if (reached) Ui.RED else Ui.ORANGE
                )
                progressBackgroundTintList = android.content.res.ColorStateList.valueOf(Ui.TILE)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(this@MainActivity, 10)
                )
            })
            card.addView(Ui.spacer(this, 8))
            card.addView(Ui.text(this, "$used of $mins min", 13f, Ui.MUTED))
            card.isClickable = true
            card.setOnClickListener {
                if (reached) {
                    Toast.makeText(this, "Limit reached — cannot change it today", Toast.LENGTH_SHORT).show()
                } else limitDialog(pkg, mins)
            }
            page.addView(card)
        }

        page.addView(Ui.bigButton(this, "+  Add app limit") {
            if (requirePerms()) showTab(6)
        })
    }

    private fun buildLimitPicker(page: LinearLayout) {
        header(page, "Add limit", "Pick app")
        val search = EditText(this).apply {
            hint = "Search apps"
            setTextColor(Ui.CREAM)
            setHintTextColor(Ui.MUTED)
            background = Ui.rounded(Ui.TILE, 16, this@MainActivity)
            val pad = Ui.dp(this@MainActivity, 16)
            setPadding(pad, pad, pad, pad)
        }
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
                listBox.addView(appRow(
                    pkg, labelOverride = label,
                    trailing = if (existing > 0) "$existing min" else null
                ) { limitDialog(pkg, existing) })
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

    private fun limitDialog(pkg: String, existing: Int) {
        val input = EditText(this).apply {
            hint = "Minutes per day (5–480)"
            inputType = InputType.TYPE_CLASS_NUMBER
            if (existing > 0) {
                setText(existing.toString())
                setSelection(text.length)
            }
        }
        val builder = AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("${Apps.label(this, pkg)} daily limit")
            .setView(input)
            .setPositiveButton("Save") { _, _ ->
                val v = input.text.toString().toIntOrNull()
                if (v != null && v in 5..480) {
                    Prefs.setLimit(this, pkg, v)
                    showTab(1)
                } else Toast.makeText(this, "5–480 minutes", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
        if (existing > 0) {
            builder.setNeutralButton("Remove") { _, _ ->
                Prefs.setLimit(this, pkg, 0)
                showTab(1)
            }
        }
        builder.show()
    }

    // ---------------- Routine ----------------
    private fun buildRoutine(page: LinearLayout) {
        val routines = Prefs.routines(this)
        val onCount = routines.count { it.on }
        header(page, "Routines", "$onCount / ${routines.size} on")
        page.addView(Ui.text(this, "Apps are blocked automatically at these times.", 14f, Ui.MUTED))
        page.addView(Ui.spacer(this, 14))

        if (routines.isEmpty()) {
            val card = Ui.card(this)
            card.addView(Ui.text(this, "No routine yet", 15f, Ui.MUTED))
            page.addView(card)
        }
        routines.forEachIndexed { index, r ->
            val card = Ui.card(this)
            card.addView(Ui.text(
                this, "${r.name} · ${daysLabel(r.days)}", 14f, Ui.MUTED
            ))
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
                } else routineDialog(index)
            }.apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = Ui.dp(this@MainActivity, 8) }
            })
            btnRow.addView(Ui.pillButton(this, "Delete", filled = false) {
                if (sessionRunning()) {
                    Toast.makeText(this, "Routines cannot be edited during a session", Toast.LENGTH_SHORT).show()
                    return@pillButton
                }
                val list = Prefs.routines(this)
                if (index in list.indices) {
                    list.removeAt(index)
                    Prefs.setRoutines(this, list)
                }
                showTab(2)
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
                } else if (requirePerms()) routineDialog(-1)
            })
        } else {
            page.addView(Ui.text(this, "Maximum ${Prefs.MAX_ROUTINES} routines", 13f, Ui.MUTED).apply {
                gravity = Gravity.CENTER
            })
        }
    }

    private fun daysLabel(days: Set<Int>): String {
        if (days.size == 7) return "Every day"
        val names = mapOf(1 to "Sun", 2 to "Mon", 3 to "Tue", 4 to "Wed", 5 to "Thu", 6 to "Fri", 7 to "Sat")
        val order = listOf(7, 1, 2, 3, 4, 5, 6) // Sat-first week
        return order.filter { it in days }.joinToString(", ") { names[it] ?: "" }
    }

    private fun routineDialog(editIndex: Int) {
        val existing = if (editIndex >= 0) Prefs.routines(this).getOrNull(editIndex) else null
        val nameInput = EditText(this).apply {
            hint = "Name (Morning Study, Sleep…)"
            setText(existing?.name ?: "")
        }
        val days = (existing?.days ?: mutableSetOf(1, 2, 3, 4, 5, 6, 7)).toMutableSet()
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
        val dayOrder = listOf(7 to "S", 1 to "S", 2 to "M", 3 to "T", 4 to "W", 5 to "T", 6 to "F")
        for ((day, label) in dayOrder) {
            lateinit var chip: TextView
            chip = Ui.pillButton(this, label, filled = day in days) {
                if (day in days) days.remove(day) else days.add(day)
                chip.background = if (day in days) Ui.orangeGradient(999, this)
                    else Ui.rounded(Ui.TILE, 999, this)
                chip.setTextColor(if (day in days) Ui.DARK_TEXT else Ui.CREAM)
            }
            chip.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { rightMargin = Ui.dp(this@MainActivity, 4) }
            dayRow.addView(chip)
        }
        container.addView(dayRow)
        container.addView(Ui.spacer(this, 14))

        lateinit var startBtn: TextView
        lateinit var endBtn: TextView
        startBtn = Ui.pillButton(this, "Start ${Ui.fmtClockMin(startMin)}", filled = false) {
            TimePickerDialog(this, { _, h, m ->
                startMin = h * 60 + m
                startBtn.text = "Start ${Ui.fmtClockMin(startMin)}"
            }, startMin / 60, startMin % 60, false).show()
        }
        endBtn = Ui.pillButton(this, "End ${Ui.fmtClockMin(endMin)}", filled = false) {
            TimePickerDialog(this, { _, h, m ->
                endMin = h * 60 + m
                endBtn.text = "End ${Ui.fmtClockMin(endMin)}"
            }, endMin / 60, endMin % 60, false).show()
        }
        val timeRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        startBtn.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            .apply { rightMargin = Ui.dp(this@MainActivity, 8) }
        endBtn.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        timeRow.addView(startBtn); timeRow.addView(endBtn)
        container.addView(timeRow)
        container.addView(Ui.spacer(this, 8))
        container.addView(Ui.text(this, "End before start = crosses midnight.", 12f, Ui.MUTED))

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
                if (editIndex in list.indices) list[editIndex] = routine
                else if (list.size < Prefs.MAX_ROUTINES) list.add(routine)
                Prefs.setRoutines(this, list)
                showTab(2)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------------- Stats ----------------
    private fun buildStats(page: LinearLayout) {
        header(page, "Stats", "This week")
        val now = System.currentTimeMillis()
        val today = Prefs.statsForDay(this, now)
        val weekCal = Calendar.getInstance()
        weekCal.add(Calendar.DAY_OF_YEAR, -6)
        val week = Prefs.statsSince(this, weekCal.timeInMillis)
        val streak = Prefs.streak(this)

        val card = Ui.card(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
        card.addView(Ui.text(this, "FOCUSED TODAY", 13f, Ui.MUTED, bold = true).apply {
            gravity = Gravity.CENTER; letterSpacing = 0.18f
        })
        card.addView(Ui.spacer(this, 8))
        card.addView(Ui.text(this, Ui.fmtMinutes(today), 56f, Ui.PEACH, bold = true).apply {
            gravity = Gravity.CENTER
        })
        card.addView(Ui.spacer(this, 18))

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
        for ((index, pair) in days.withIndex()) {
            val (c, value) = pair
            val isToday = index == days.lastIndex
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val barH = (14 + (value.toFloat() / maxVal) * 110).toInt()
            col.addView(View(this).apply {
                background = Ui.rounded(
                    if (isToday) Ui.ORANGE else android.graphics.Color.parseColor("#8A7364"),
                    999, this@MainActivity
                )
                layoutParams = LinearLayout.LayoutParams(
                    Ui.dp(this@MainActivity, 34), Ui.dp(this@MainActivity, barH)
                ).apply { gravity = Gravity.CENTER_HORIZONTAL }
            })
            col.addView(Ui.spacer(this, 6))
            col.addView(Ui.text(this, dayLetters[c.get(Calendar.DAY_OF_WEEK) - 1], 13f, Ui.MUTED).apply {
                gravity = Gravity.CENTER
            })
            barRow.addView(col)
        }
        card.addView(barRow)
        page.addView(card)

        val statsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val statCards = listOf(
            Triple("$streak", "day streak", true),
            Triple(Ui.fmtMinutes(week), "this week", false),
            Triple("${Prefs.completions(this)}", "sessions", false)
        )
        for ((value, label, highlight) in statCards) {
            val col = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = Ui.rounded(if (highlight) Ui.CREAM else Ui.TILE, 24, this@MainActivity)
                setPadding(0, Ui.dp(this@MainActivity, 18), 0, Ui.dp(this@MainActivity, 18))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    .apply { rightMargin = Ui.dp(this@MainActivity, 10) }
            }
            col.addView(Ui.text(
                this, value, 26f, if (highlight) Ui.DARK_TEXT else Ui.CREAM, bold = true
            ).apply { gravity = Gravity.CENTER })
            col.addView(Ui.text(
                this, label, 13f, if (highlight) Ui.DARK_TEXT else Ui.MUTED
            ).apply { gravity = Gravity.CENTER })
            statsRow.addView(col)
        }
        page.addView(statsRow)
        page.addView(Ui.spacer(this, 14))

        val most = Prefs.mostBlockedToday(this)
        val mostCard = Ui.card(this)
        mostCard.addView(Ui.text(this, "Most blocked", 17f, Ui.CREAM, bold = true))
        mostCard.addView(Ui.spacer(this, 4))
        mostCard.addView(Ui.text(
            this,
            if (most != null) "${Apps.label(this, most.first)}, ${most.second} tries today"
            else "Nothing blocked yet today",
            14f, Ui.MUTED
        ))
        page.addView(mostCard)
    }

    // ---------------- Settings ----------------
    private fun buildSettings(page: LinearLayout) {
        header(page, "Settings", "v1.1.0")

        val permCard = Ui.card(this)
        permCard.addView(Ui.text(this, "Permissions", 17f, Ui.CREAM, bold = true))
        permCard.addView(Ui.spacer(this, 12))
        for (item in Perms.items(this)) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = Ui.rounded(Ui.TILE, 16, this@MainActivity)
                val pad = Ui.dp(this@MainActivity, 14)
                setPadding(pad, pad, pad, pad)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = Ui.dp(this@MainActivity, 10) }
                isClickable = true
                setOnClickListener { openPerm(item) }
            }
            val texts = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            texts.addView(Ui.text(this, item.title, 15f, Ui.CREAM, bold = true))
            texts.addView(Ui.text(this, item.why, 12f, Ui.MUTED))
            row.addView(texts)
            row.addView(Ui.text(
                this, if (item.on) "On" else "Off", 14f,
                if (item.on) Ui.ORANGE else Ui.RED, bold = true
            ))
            permCard.addView(row)
        }
        page.addView(permCard)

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
        webCard.addView(Ui.pillButton(this, "+ Add website", filled = true) { addWebsiteDialog() })
        page.addView(webCard)

        val about = Ui.card(this)
        about.addView(Ui.text(this, "BlockOn — Break your addiction", 16f, Ui.CREAM, bold = true))
        about.addView(Ui.spacer(this, 6))
        about.addView(Ui.text(
            this,
            "All data stays on this device. No account. The lock screen helps you keep your decision; it can still be turned off from Android Settings permissions.",
            13f, Ui.MUTED
        ))
        page.addView(about)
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
                    showTab(4)
                } else Toast.makeText(this, "Write like facebook.com", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
