package com.miskatul.blockon

import android.app.DatePickerDialog
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.core.content.FileProvider
import com.miskatul.blockon.ui.*
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

// ---------- Wheel pickers (hour / minute / AM-PM, no +/- buttons, no sliders) ----------

@Composable fun WheelColumn(options: List<Int>, selected: Int, format: (Int) -> String,
                          modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    val startIndex = (options.indexOf(selected) - 2).coerceAtLeast(0)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = startIndex)
    LazyColumn(state = state, modifier = modifier.height(176.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        items(options) { v ->
            val sel = v == selected
            Box(Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(14.dp))
                .background(if (sel) Ocean.Aqua else Color.Transparent)
                .clickable { onSelect(v) }, contentAlignment = Alignment.Center) {
                T(format(v), if (sel) 21 else 16, if (sel) Color(0xFF06231C) else Ocean.Muted, sel)
            }
        }
    }
}

@Composable fun PickerLabels(labels: List<String>) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEach { T(it, 12, Ocean.Muted, true, Modifier.weight(1f)) }
    }
    Spacer(Modifier.height(6.dp))
}

/** Clock picker: hour 1-12, minute 0-59, AM/PM. Value is minutes from midnight. */
@Composable fun TimeOfDayPicker(mins: Int, onChange: (Int) -> Unit) {
    val h24 = (mins / 60).coerceIn(0, 23); val minute = mins % 60
    val pm = h24 >= 12; val h12 = if (h24 % 12 == 0) 12 else h24 % 12
    fun emit(h: Int, m: Int, isPm: Boolean) {
        val hh = (h % 12) + if (isPm) 12 else 0
        onChange(hh * 60 + m)
    }
    PickerLabels(listOf("Hour", "Minute", "AM / PM"))
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ocean.Bg).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WheelColumn((1..12).toList(), h12, { "$it" }, Modifier.weight(1f)) { emit(it, minute, pm) }
        T(":", 22, Ocean.Aqua, true)
        WheelColumn((0..59).toList(), minute, { String.format(Locale.US, "%02d", it) }, Modifier.weight(1f)) { emit(h12, it, pm) }
        WheelColumn(listOf(0, 1), if (pm) 1 else 0, { if (it == 1) "PM" else "AM" }, Modifier.weight(1f)) { emit(h12, minute, it == 1) }
    }
}

/** Duration picker: hours + minutes. Value is total minutes. */
@Composable fun DurationPicker(totalMin: Int, maxHours: Int, onChange: (Int) -> Unit) {
    val hours = (totalMin / 60).coerceIn(0, maxHours); val minute = totalMin % 60
    PickerLabels(listOf("Hours", "Minutes"))
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ocean.Bg).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WheelColumn((0..maxHours).toList(), hours, { "$it h" }, Modifier.weight(1f)) { onChange(it * 60 + minute) }
        T(":", 22, Ocean.Aqua, true)
        WheelColumn((0..59).toList(), minute, { String.format(Locale.US, "%02d m", it) }, Modifier.weight(1f)) { onChange(hours * 60 + it) }
    }
    Spacer(Modifier.height(8.dp))
    T(if (totalMin > 0) "Selected: ${fmtMin(totalMin)}" else "Selected: none", 14, Ocean.Aqua, true)
}

@Composable fun EmptyState(text: String) {
    OceanCard {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            LogoImage(72); Spacer(Modifier.height(10.dp)); T(text, 14, Ocean.Muted)
        }
    }
}

// ---------- Shield ----------

@Composable fun ShieldTab(refresh: Int, onPage: (String) -> Unit, bump: () -> Unit) {
    val ctx = LocalContext.current
    var showAddLimit by remember { mutableStateOf(false) }
    var editLimit by remember { mutableStateOf<String?>(null) }
    var showRoutine by remember { mutableStateOf<Routine?>(null) }
    var newRoutine by remember { mutableStateOf(false) }
    var websites by remember { mutableStateOf(Prefs.websites(ctx)) }
    var newSite by remember { mutableStateOf("") }
    var limits by remember { mutableStateOf(Prefs.limits(ctx)) }
    var routines by remember { mutableStateOf(Prefs.routines(ctx)) }
    var deletedLimit by remember { mutableStateOf<Pair<String, Int>?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header("Shield", onPage)
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // 1) Routines first
            T("Routines", 18, Ocean.Text, true)
            T("Routines always block in Strict mode.", 13, Ocean.Muted)
            if (routines.isEmpty()) EmptyState("No routines yet. Add your first routine.")
            routines.forEach { r ->
                val activeNow = Prefs.routineActiveNow(ctx)?.id == r.id
                OceanCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Shield, null, tint = if (r.on) Ocean.Aqua else Ocean.Muted, modifier = Modifier.size(30.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            T(r.name, 16, Ocean.Text, true)
                            T("${fmtClockMin(r.startMin)} – ${fmtClockMin(r.endMin)}", 14, Ocean.Aqua, true)
                            T(r.days.sorted().joinToString("  ") { dayName(it) }, 13, Ocean.Muted)
                            if (activeNow) T("Active now · Strict", 13, Ocean.Orange, true)
                        }
                        OceanSwitch(r.on) { v ->
                            routines = routines.map { if (it.id == r.id) it.copy(on = v) else it }.toMutableList()
                            Prefs.setRoutines(ctx, routines)
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GhostBtn("Edit") { showRoutine = r }
                        GhostBtn("Delete", color = Ocean.Danger) {
                            routines = routines.filter { it.id != r.id }.toMutableList(); Prefs.setRoutines(ctx, routines)
                        }
                    }
                }
            }
            PrimaryBtn("+ Add routine", Modifier.fillMaxWidth()) { newRoutine = true }

            // 2) App limits
            T("App limits", 18, Ocean.Text, true)
            if (limits.isEmpty()) EmptyState("No limits yet. Add your first limit.")
            limits.forEach { (pkg, limitMin) ->
                val usedMin = (Apps.usageTodayMs(ctx, pkg) / 60000).toInt()
                val frac = if (limitMin > 0) (usedMin.toFloat() / limitMin).coerceIn(0f, 1f) else 0f
                val openLimit = Prefs.openLimits(ctx)[pkg]
                OceanCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(pkg, 44); Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            T(Apps.label(ctx, pkg), 16, Ocean.Text, true)
                            T("Used ${fmtMin(usedMin)} of ${fmtMin(limitMin)} today", 13, Ocean.Muted)
                            T("Opens today: ${Prefs.opensToday(ctx, pkg)}${openLimit?.let { " / $it" } ?: ""}", 13, Ocean.Muted)
                        }
                        T("${(frac * 100).toInt()}%", 15, if (frac >= 1f) Ocean.Danger else Ocean.Aqua, true)
                    }
                    Spacer(Modifier.height(10.dp))
                    Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(99.dp)).background(Ocean.Bg)) {
                        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(99.dp))
                            .background(if (frac >= 1f) Brush.horizontalGradient(listOf(Ocean.Danger, Ocean.Orange))
                                        else Brush.horizontalGradient(listOf(Ocean.Aqua, Ocean.Orange))))
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GhostBtn("Edit") { editLimit = pkg }
                        GhostBtn("Delete", color = Ocean.Danger) {
                            deletedLimit = pkg to limitMin
                            limits = limits.toMutableMap().apply { remove(pkg) }; Prefs.setLimits(ctx, limits)
                        }
                    }
                }
            }
            if (deletedLimit != null) OceanCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("Limit deleted", 14, Ocean.Muted, modifier = Modifier.weight(1f))
                    GhostBtn("Undo") { limits = limits.toMutableMap().apply { put(deletedLimit!!.first, deletedLimit!!.second) }; Prefs.setLimits(ctx, limits); deletedLimit = null }
                }
            }
            PrimaryBtn("+ Add app limit", Modifier.fillMaxWidth()) { showAddLimit = true }

            // 3) Websites
            T("Websites", 18, Ocean.Text, true)
            OceanCard {
                SettingRow("Block websites", "Strict blocking, even outside a dive. Best effort — some browsers/WebViews may hide the address") {
                    var on by remember { mutableStateOf(Prefs.getBool(ctx, "websiteBlock", true)) }
                    OceanSwitch(on) { on = it; Prefs.setBool(ctx, "websiteBlock", it) }
                }
                if (websites.isEmpty()) T("No websites blocked yet.", 13, Ocean.Muted)
                websites.forEach { site ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Language, null, tint = Ocean.Aqua, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        T(site, 15, modifier = Modifier.weight(1f))
                        GhostBtn("Delete", color = Ocean.Danger) {
                            websites = websites - site; Prefs.setSet(ctx, "websites", websites)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                TextFieldOcean("example.com", newSite) { newSite = it }
                Spacer(Modifier.height(8.dp))
                PrimaryBtn("Add website", Modifier.fillMaxWidth()) {
                    val s = Prefs.normalizeSite(newSite)
                    if (!s.contains(".") || s.contains(" ")) toast(ctx, "Enter a valid website like facebook.com")
                    else { websites = (websites + s).distinct().sorted(); Prefs.setSet(ctx, "websites", websites); newSite = "" }
                }
            }

            // 4) Reels / Shorts
            T("Reels / Shorts", 18, Ocean.Text, true)
            OceanCard {
                var reels by remember { mutableStateOf(Prefs.getBool(ctx, "reelsBlock")) }
                SettingRow("Block Reels / Shorts", "Strict blocking, even outside a dive. Detection may vary by app version") {
                    OceanSwitch(reels) { reels = it; Prefs.setBool(ctx, "reelsBlock", it) }
                }
            }

            // 5) 5-second pause
            T("5-second pause", 18, Ocean.Text, true)
            OceanCard {
                var pause by remember { mutableStateOf(Prefs.getBool(ctx, "pauseOn")) }
                SettingRow("5-second pause", "Breathing pause before chosen apps open") {
                    OceanSwitch(pause) { pause = it; Prefs.setBool(ctx, "pauseOn", it) }
                }
                if (pause) PauseAppsEditor()
            }
            Spacer(Modifier.height(20.dp))
        }
    }
    if (showAddLimit) LimitSheet(null) { showAddLimit = false; limits = Prefs.limits(ctx); bump() }
    if (editLimit != null) LimitSheet(editLimit) { editLimit = null; limits = Prefs.limits(ctx); bump() }
    if (newRoutine) RoutineSheet(null, routines) { newRoutine = false; routines = Prefs.routines(ctx); bump() }
    if (showRoutine != null) RoutineSheet(showRoutine, routines) { showRoutine = null; routines = Prefs.routines(ctx); bump() }
}

fun fmtClockMin(mins: Int): String {
    val h24 = mins / 60; val m = mins % 60
    val ampm = if (h24 < 12) "AM" else "PM"; val h = if (h24 % 12 == 0) 12 else h24 % 12
    return String.format(Locale.US, "%d:%02d %s", h, m, ampm)
}
fun dayName(dow: Int) = listOf("", "Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")[dow.coerceIn(1, 7)]

@Composable fun PauseAppsEditor() {
    val ctx = LocalContext.current
    var selected by remember { mutableStateOf(Prefs.getSet(ctx, "pauseApps")) }
    var query by remember { mutableStateOf("") }
    val apps = remember { Apps.launchable(ctx) }
    Spacer(Modifier.height(8.dp))
    TextFieldOcean("Search pause apps", query) { query = it }
    apps.filter { it.label.contains(query, true) }.take(12).forEach { app ->
        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(app.pkg, 34); Spacer(Modifier.width(10.dp)); T(app.label, 14, modifier = Modifier.weight(1f))
            OceanSwitch(app.pkg in selected) { v ->
                selected = if (v) (selected + app.pkg).toMutableSet() else (selected - app.pkg).toMutableSet()
                Prefs.setSet(ctx, "pauseApps", selected)
            }
        }
    }
}

@Composable fun LimitSheet(existingPkg: String?, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var pkg by remember { mutableStateOf(existingPkg) }
    var minutes by remember { mutableStateOf(existingPkg?.let { Prefs.limits(ctx)[it] } ?: 60) }
    var opens by remember { mutableStateOf(existingPkg?.let { Prefs.openLimits(ctx)[it]?.toString() } ?: "") }
    var query by remember { mutableStateOf("") }
    val apps = remember { Apps.launchable(ctx) }
    Sheet(if (existingPkg == null) "Add app limit" else "Edit limit", onDone) {
        if (pkg == null) {
            TextFieldOcean("Search apps", query) { query = it }; Spacer(Modifier.height(8.dp))
            apps.filter { it.label.contains(query, true) }.take(25).forEach { app ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ocean.Bg).clickable { pkg = app.pkg }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(app.pkg, 36); Spacer(Modifier.width(10.dp)); T(app.label, 15, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) { AppIcon(pkg!!, 44); Spacer(Modifier.width(12.dp)); T(Apps.label(ctx, pkg!!), 18, Ocean.Text, true) }
            Spacer(Modifier.height(14.dp))
            T("Daily time limit", 15, Ocean.Text, true); Spacer(Modifier.height(8.dp))
            DurationPicker(minutes, maxHours = 12) { minutes = it }
            Spacer(Modifier.height(12.dp))
            NumField("Open-count limit (optional)", opens) { opens = it }
            T("Opens today: ${Prefs.opensToday(ctx, pkg!!)}", 13, Ocean.Muted)
            Spacer(Modifier.height(14.dp))
            PrimaryBtn("Save limit", Modifier.fillMaxWidth()) {
                if (minutes <= 0) toast(ctx, "Pick a time limit first")
                else {
                    val m = Prefs.limits(ctx); m[pkg!!] = minutes; Prefs.setLimits(ctx, m)
                    val om = Prefs.openLimits(ctx)
                    val o = opens.toIntOrNull(); if (o != null && o > 0) om[pkg!!] = o else om.remove(pkg!!)
                    Prefs.setOpenLimits(ctx, om); onDone()
                }
            }
            if (existingPkg == null) { Spacer(Modifier.height(8.dp)); GhostBtn("Choose another app") { pkg = null } }
        }
    }
}

@Composable fun RoutineSheet(existing: Routine?, all: List<Routine>, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var start by remember { mutableStateOf(existing?.startMin ?: 21 * 60) }
    var end by remember { mutableStateOf(existing?.endMin ?: 23 * 60) }
    var days by remember { mutableStateOf(existing?.days ?: setOf(2, 3, 4, 5, 6)) }
    Sheet(if (existing == null) "New routine" else "Edit routine", onDone) {
        TextFieldOcean("Routine name", name) { name = it }
        Spacer(Modifier.height(16.dp))
        T("Start · ${fmtClockMin(start)}", 15, Ocean.Aqua, true); Spacer(Modifier.height(8.dp))
        TimeOfDayPicker(start) { start = it }
        Spacer(Modifier.height(16.dp))
        T("End · ${fmtClockMin(end)}", 15, Ocean.Aqua, true); Spacer(Modifier.height(8.dp))
        TimeOfDayPicker(end) { end = it }
        Spacer(Modifier.height(16.dp)); T("Days", 15, Ocean.Text, true); Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..7).forEach { d ->
                val sel = d in days
                Box(Modifier.weight(1f).height(42.dp).clip(CircleShape)
                    .background(if (sel) Ocean.Aqua else Ocean.Bg)
                    .border(1.dp, if (sel) Ocean.Aqua else Ocean.Muted.copy(alpha = .35f), CircleShape)
                    .clickable { days = if (d in days) days - d else days + d },
                    contentAlignment = Alignment.Center) {
                    T(dayName(d), 12, if (sel) Color(0xFF06231C) else Ocean.Muted, sel)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        PrimaryBtn("Save routine", Modifier.fillMaxWidth()) {
            when {
                days.isEmpty() -> toast(ctx, "Pick at least one day")
                start == end -> toast(ctx, "Start and end cannot be the same")
                else -> {
                    // Only name / start / end / days are edited here; existing app scope is preserved.
                    val r = Routine(existing?.id ?: System.currentTimeMillis(), name.ifBlank { "Routine" },
                        start, end, days, existing?.on ?: true, existing?.apps ?: emptySet())
                    val list = if (existing == null) all + r else all.map { if (it.id == r.id) r else it }
                    Prefs.setRoutines(ctx, list); onDone()
                }
            }
        }
    }
}
fun rangesOverlap(a1: Int, a2: Int, b1: Int, b2: Int): Boolean {
    fun norm(s: Int, e: Int) = if (s <= e) listOf(s..e) else listOf(s..1439, 0..e)
    return norm(a1, a2).any { x -> norm(b1, b2).any { y -> x.first <= y.last && y.first <= x.last } }
}

// ---------- Stats (study only) ----------

@Composable fun StatsTab(refresh: Int, onPage: (String) -> Unit, bump: () -> Unit) {
    val ctx = LocalContext.current
    var period by remember { mutableStateOf("Week") }
    var showManual by remember { mutableStateOf(false) }
    var selectedDay by remember { mutableStateOf<String?>(null) }
    fun dayMs(offset: Int): Long {
        val c = Calendar.getInstance().apply { add(Calendar.DATE, offset) }
        return Prefs.dailyMs(ctx, Prefs.dayKey(c.timeInMillis), true)
    }
    val daysCount = when (period) { "Day" -> 1; "Week" -> 7; else -> 30 }
    val studyTotal = (0 until daysCount).sumOf { dayMs(-it) }
    val goal = Prefs.getInt(ctx, "dailyGoalMin", 0)
    val periodGoalMin = goal * daysCount
    val goalFrac = if (periodGoalMin > 0) (studyTotal.toFloat() / (periodGoalMin * 60000f)).coerceIn(0f, 1f) else 0f
    val todayStudy = dayMs(0)
    val weekStudy = (0 until 7).sumOf { dayMs(-it) }
    val lastWeek = (7 until 14).sumOf { dayMs(-it) }
    val bestDay = (0 until 30).maxOfOrNull { dayMs(-it) } ?: 0
    val subjectMin = Prefs.subjectMinutes(ctx)
    val studySessions = Prefs.history(ctx).filter { it.type == "Study" }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header("Stats", onPage)
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Seg(listOf("Day", "Week", "Month"), period) { period = it }

            // Study + goal hero
            OceanCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LogoImage(52); Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        T("Study · ${period.lowercase()}", 14, Ocean.Aqua, true)
                        T(fmtMs(studyTotal), 34, Ocean.Text, true)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        T("🔥 ${Prefs.streak(ctx)}", 20, Ocean.Orange, true)
                        T(if (Prefs.streak(ctx) == 1) "day streak" else "day streak", 12, Ocean.Muted)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Box(Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(99.dp)).background(Ocean.Bg)) {
                    if (goalFrac > 0f) Box(Modifier.fillMaxWidth(goalFrac).fillMaxHeight().clip(RoundedCornerShape(99.dp))
                        .background(Brush.horizontalGradient(listOf(Ocean.Aqua, Ocean.Orange))))
                }
                Spacer(Modifier.height(8.dp))
                Row(Modifier.fillMaxWidth()) {
                    T(if (goal > 0) "Goal ${fmtMin(periodGoalMin)} · ${(goalFrac * 100).toInt()}%" else "No daily goal set — set it in Settings",
                        13, Ocean.Muted, modifier = Modifier.weight(1f))
                    if (goal > 0 && goalFrac >= 1f) T("Goal reached ✓", 13, Ocean.Aqua, true)
                }
                Spacer(Modifier.height(6.dp))
                T("Today ${fmtMs(todayStudy)} · Best day ${fmtMs(bestDay)}", 13, Ocean.Muted)
                val diff = weekStudy - lastWeek
                T("This week ${fmtMs(weekStudy)} (${if (diff >= 0) "+" else "-"}${fmtMs(kotlin.math.abs(diff))} vs last week)", 13, Ocean.Aqua)
            }

            StudyChart(period, goal, studySessions) { dayMs(it) }

            if (subjectMin.isNotEmpty()) OceanCard {
                T("Subjects", 16, Ocean.Text, true); Spacer(Modifier.height(10.dp))
                val total = subjectMin.values.sum().coerceAtLeast(1)
                subjectMin.entries.sortedByDescending { it.value }.forEach { (name, min) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        T(name, 14, modifier = Modifier.weight(1f)); T(fmtMin(min), 14, Ocean.Aqua, true)
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(99.dp)).background(Ocean.Bg)) {
                        Box(Modifier.fillMaxWidth((min.toFloat() / total).coerceIn(0f, 1f)).fillMaxHeight()
                            .clip(RoundedCornerShape(99.dp))
                            .background(Brush.horizontalGradient(listOf(Ocean.Aqua, Ocean.Orange))))
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }

            CalendarHeatmap(selectedDay) { selectedDay = it }
            if (selectedDay != null) OceanCard {
                val label = try {
                    val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(selectedDay!!)
                    SimpleDateFormat("EEEE, d MMMM yyyy", Locale.US).format(d!!)
                } catch (_: Exception) { selectedDay!! }
                T(label, 16, Ocean.Text, true)
                T("Study ${fmtMs(Prefs.dailyMs(ctx, selectedDay!!, true))}", 14, Ocean.Aqua, true)
                val daySessions = studySessions.filter { Prefs.dayKey(it.start) == selectedDay }
                if (daySessions.isEmpty()) T("No study sessions this day.", 13, Ocean.Muted)
                daySessions.forEach {
                    T("${clock(it.start)} · ${if (it.subject.isNotBlank()) it.subject else "Study"} · ${fmtMin(it.minutes)}${if (it.manual) " · manual" else ""}", 13, Ocean.Muted)
                }
            }

            PrimaryBtn("+ Add time", Modifier.fillMaxWidth()) { showManual = true }

            // Weekly report: Download (MediaStore) + Share
            OceanCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LogoImage(44); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        T("Weekly report", 16, Ocean.Text, true)
                        T("Study ${fmtMs(weekStudy)} this week · streak ${Prefs.streak(ctx)} days", 13, Ocean.Muted)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryBtn("Download", Modifier.weight(1f)) { downloadWeeklyReport(ctx) }
                    GhostBtn("Share", Modifier.weight(1f)) { shareWeeklyReport(ctx) }
                }
            }

            T("Sessions", 18, Ocean.Text, true)
            if (studySessions.isEmpty()) EmptyState("No study sessions yet. Your first study dive will appear here.")
            studySessions.take(30).forEach { r ->
                OceanCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.MenuBook, null, tint = Ocean.Aqua, modifier = Modifier.size(26.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            T("${if (r.subject.isNotBlank()) r.subject else "Study"} · ${fmtMin(r.minutes)}", 15, Ocean.Text, true)
                            T("${SimpleDateFormat("d MMM, h:mm a", Locale.US).format(Date(r.start))} – ${clock(r.end)}${if (r.manual) " · manual" else ""}", 13, Ocean.Muted)
                        }
                    }
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
    if (showManual) ManualSheet { showManual = false; bump() }
}

@Composable fun StudyChart(period: String, goalMin: Int, studySessions: List<SessionRec>, dayMs: (Int) -> Long) {
    // Bar values in ms + labels, per period.
    val (title, values, labels) = when (period) {
        "Day" -> {
            val todayKey = Prefs.dayKey(System.currentTimeMillis())
            val blocks = LongArray(6)
            studySessions.filter { Prefs.dayKey(it.start) == todayKey }.forEach { s ->
                val hour = Calendar.getInstance().apply { timeInMillis = s.start }.get(Calendar.HOUR_OF_DAY)
                blocks[(hour / 4).coerceIn(0, 5)] += s.minutes * 60000L
            }
            Triple("Today by time of day", blocks.toList(), listOf("12a", "4a", "8a", "12p", "4p", "8p"))
        }
        "Week" -> Triple("Last 7 days",
            (6 downTo 0).map { dayMs(-it) },
            (6 downTo 0).map { val c = Calendar.getInstance().apply { add(Calendar.DATE, -it) }
                SimpleDateFormat("EEE", Locale.US).format(c.time) })
        else -> Triple("Last 30 days",
            (29 downTo 0).map { dayMs(-it) },
            (29 downTo 0).map { val c = Calendar.getInstance().apply { add(Calendar.DATE, -it) }
                if (it % 7 == 0 || it == 29) "${c.get(Calendar.DAY_OF_MONTH)}" else "" })
    }
    val goalMs = goalMin * 60000L
    val maxV = maxOf(values.maxOrNull() ?: 0L, if (period == "Day") 0L else goalMs, 3600000L)
    val chartH = 150
    OceanCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            T(title, 16, Ocean.Text, true, Modifier.weight(1f))
            if (goalMin > 0 && period != "Day") T("— goal ${fmtMin(goalMin)}/day", 12, Ocean.Orange, true)
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth().height((chartH + 34).dp)) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(if (period == "Month") 3.dp else 8.dp),
                verticalAlignment = Alignment.Bottom) {
                values.forEachIndexed { i, v ->
                    val isLast = i == values.lastIndex
                    val barH = (chartH * v / maxV).toInt().coerceAtLeast(if (v > 0) 6 else 3)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom) {
                        if (period != "Month") T(if (v > 0) fmtMs(v) else "", 10, Ocean.Muted)
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.fillMaxWidth().height(barH.dp)
                            .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                            .background(when {
                                v <= 0 -> Brush.verticalGradient(listOf(Ocean.Muted.copy(alpha = .25f), Ocean.Muted.copy(alpha = .12f)))
                                isLast -> Brush.verticalGradient(listOf(Color(0xFFFFB36E), Ocean.Orange))
                                else -> Brush.verticalGradient(listOf(Ocean.Aqua, Color(0xFF1B7F74)))
                            }))
                        Spacer(Modifier.height(5.dp))
                        T(labels[i], if (period == "Month") 9 else 11, if (isLast) Ocean.Orange else Ocean.Muted, isLast)
                    }
                }
            }
            if (goalMin > 0 && period != "Day" && goalMs in 1..maxV) {
                val y = (chartH - (chartH * goalMs / maxV).toInt() + 18).coerceAtLeast(0)
                Box(Modifier.fillMaxWidth().offset(y = y.dp).height(2.dp)
                    .background(Ocean.Orange.copy(alpha = .85f)))
            }
        }
    }
}

@Composable fun CalendarHeatmap(selected: String?, onSelect: (String) -> Unit) {
    val ctx = LocalContext.current
    var monthOffset by remember { mutableStateOf(0) }
    val cal = Calendar.getInstance().apply { add(Calendar.MONTH, monthOffset); set(Calendar.DAY_OF_MONTH, 1) }
    val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val firstDow = cal.get(Calendar.DAY_OF_WEEK) - 1
    val todayKey = Prefs.dayKey(System.currentTimeMillis())
    OceanCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GhostBtn("‹") { monthOffset-- }
            T(SimpleDateFormat("MMMM yyyy", Locale.US).format(cal.time), 16, Ocean.Text, true, Modifier.weight(1f))
            GhostBtn("›") { if (monthOffset < 0) monthOffset++ }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("S", "M", "T", "W", "T", "F", "S").forEach { T(it, 11, Ocean.Muted, true) }
        }
        Spacer(Modifier.height(6.dp))
        val cells = firstDow + daysInMonth
        val rows = (cells + 6) / 7
        for (row in 0 until rows) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                for (col in 0 until 7) {
                    val day = row * 7 + col - firstDow + 1
                    if (day !in 1..daysInMonth) Box(Modifier.size(38.dp))
                    else {
                        val c = Calendar.getInstance().apply { add(Calendar.MONTH, monthOffset); set(Calendar.DAY_OF_MONTH, day) }
                        val key = Prefs.dayKey(c.timeInMillis)
                        val ms = Prefs.dailyMs(ctx, key, true)
                        val isToday = key == todayKey
                        val future = key > todayKey
                        val alpha = when { ms <= 0 -> 0f; ms < 3600000 -> .35f; ms < 7200000 -> .65f; else -> 1f }
                        Box(Modifier.size(38.dp).clip(CircleShape)
                            .background(if (ms > 0) Ocean.Aqua.copy(alpha = alpha) else Color.Transparent)
                            .border(if (isToday || selected == key) 2.dp else 1.dp,
                                if (isToday) Ocean.Orange else if (selected == key) Ocean.Aqua else Ocean.Muted.copy(alpha = .3f), CircleShape)
                            .clickable(enabled = !future) { onSelect(key) }, contentAlignment = Alignment.Center) {
                            T("$day", 13, when { future -> Ocean.Muted.copy(alpha = .35f); ms > 0 -> Color(0xFF06231C); else -> Ocean.Muted }, ms > 0)
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        T("Teal = studied · orange ring = today · tap a day for its sessions", 12, Ocean.Muted)
    }
}

@Composable fun ManualSheet(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var minutes by remember { mutableStateOf(60) }
    var dateMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var subject by remember { mutableStateOf("") }
    Sheet("Add study time", onDone) {
        T("How long did you study?", 15, Ocean.Text, true); Spacer(Modifier.height(8.dp))
        DurationPicker(minutes, maxHours = 12) { minutes = it }
        Spacer(Modifier.height(12.dp))
        GhostBtn("Date: ${SimpleDateFormat("d MMM yyyy", Locale.US).format(Date(dateMs))}", Modifier.fillMaxWidth()) {
            val cal = Calendar.getInstance().apply { timeInMillis = dateMs }
            DatePickerDialog(ctx, { _, y, m, d ->
                dateMs = Calendar.getInstance().apply { set(y, m, d, 12, 0, 0) }.timeInMillis
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
        }
        Spacer(Modifier.height(12.dp))
        val subjects = Prefs.subjects(ctx)
        if (subjects.isNotEmpty()) {
            T("Subject (optional)", 14, Ocean.Muted, true); Spacer(Modifier.height(8.dp))
            subjects.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (name, _) -> Chip(name, subject == name, Ocean.Aqua) { subject = if (subject == name) "" else name } }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        PrimaryBtn("Save manual time", Modifier.fillMaxWidth()) {
            if (minutes <= 0) toast(ctx, "Pick hours / minutes first")
            else { Prefs.addManual(ctx, dateMs, minutes, subject); toast(ctx, "Added ${fmtMin(minutes)}"); onDone() }
        }
    }
}

// ---------- Weekly report: build / Download (MediaStore) / Share ----------

fun buildWeeklyReportBitmap(ctx: android.content.Context): Bitmap {
    val bmp = Bitmap.createBitmap(1080, 1350, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val bg = Paint().apply { color = android.graphics.Color.rgb(4, 8, 20) }
    canvas.drawRect(0f, 0f, 1080f, 1350f, bg)
    val card = Paint().apply { color = android.graphics.Color.rgb(12, 31, 61) }
    canvas.drawRoundRect(50f, 50f, 1030f, 1300f, 48f, 48f, card)
    try {
        ctx.getDrawable(R.drawable.logo_flat)?.apply { setBounds(90, 90, 230, 230); draw(canvas) }
    } catch (_: Exception) {}
    val title = Paint().apply { color = android.graphics.Color.rgb(234, 244, 255); textSize = 74f; isFakeBoldText = true }
    val aqua = Paint().apply { color = android.graphics.Color.rgb(62, 242, 208); textSize = 48f }
    val muted = Paint().apply { color = android.graphics.Color.rgb(143, 176, 204); textSize = 40f }
    val orange = Paint().apply { color = android.graphics.Color.rgb(255, 138, 43) }
    canvas.drawText("BlockOn", 270f, 165f, title)
    canvas.drawText("Weekly study report", 270f, 228f, aqua)
    val vals = (6 downTo 0).map { off ->
        val c = Calendar.getInstance().apply { add(Calendar.DATE, -off) }
        Prefs.dailyMs(ctx, Prefs.dayKey(c.timeInMillis), true)
    }
    val weekMs = vals.sum()
    val goal = Prefs.getInt(ctx, "dailyGoalMin", 0)
    canvas.drawText("Study: ${fmtMs(weekMs)}", 90f, 360f, title)
    canvas.drawText("Streak: ${Prefs.streak(ctx)} days", 90f, 445f, aqua)
    if (goal > 0) canvas.drawText("Daily goal: ${fmtMin(goal)} · week goal ${fmtMin(goal * 7)}", 90f, 520f, muted)
    val top = Prefs.subjectMinutes(ctx).maxByOrNull { it.value }
    canvas.drawText("Top subject: ${top?.key ?: "—"}", 90f, if (goal > 0) 595f else 520f, muted)
    val maxV = maxOf(vals.maxOrNull() ?: 0L, goal * 60000L, 3600000L)
    val baseY = 1080f; val chartH = 380f
    if (goal > 0) {
        val gy = baseY - chartH * (goal * 60000L) / maxV
        canvas.drawRect(90f, gy - 2f, 990f, gy + 2f, orange)
        canvas.drawText("goal", 90f, gy - 16f, muted)
    }
    vals.forEachIndexed { i, v ->
        val h = (chartH * v / maxV).coerceAtLeast(if (v > 0) 18f else 6f)
        canvas.drawRoundRect(90f + i * 132f, baseY - h, 182f + i * 132f, baseY, 24f, 24f, if (i == 6) orange else aqua)
        val c = Calendar.getInstance().apply { add(Calendar.DATE, i - 6) }
        canvas.drawText(SimpleDateFormat("EEE", Locale.US).format(c.time), 96f + i * 132f, baseY + 58f, muted)
    }
    canvas.drawText("BlockOn by Miskatul Miskat", 90f, 1225f, muted)
    canvas.drawText("blockon.pages.dev", 90f, 1285f, aqua)
    return bmp
}

@Suppress("DEPRECATION")
fun downloadWeeklyReport(ctx: android.content.Context) {
    try {
        val bmp = buildWeeklyReportBitmap(ctx)
        val name = "blockon-weekly-${Prefs.dayKey(System.currentTimeMillis())}.png"
        val resolver = ctx.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "image/png")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/BlockOn")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("insert failed")
            resolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                ?: throw IllegalStateException("open failed")
            values.clear(); values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "BlockOn")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, name)
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.DATA, file.absolutePath)
            }
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        }
        toast(ctx, "Saved to Downloads/BlockOn")
    } catch (e: Exception) { toast(ctx, "Could not save report") }
}

fun shareWeeklyReport(ctx: android.content.Context) {
    try {
        val bmp = buildWeeklyReportBitmap(ctx)
        val file = File(ctx.cacheDir, "blockon-weekly.png")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(ctx, "com.miskatul.blockon.files", file)
        val i = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, "Share weekly report"))
    } catch (e: Exception) { toast(ctx, "Could not create report card") }
}
