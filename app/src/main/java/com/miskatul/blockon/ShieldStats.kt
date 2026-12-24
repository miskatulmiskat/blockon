package com.miskatul.blockon

import android.app.DatePickerDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import androidx.core.content.FileProvider
import com.miskatul.blockon.ui.*
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

@Composable fun ShieldTab(refresh: Int, onPage: (String) -> Unit, bump: () -> Unit) {
    val ctx = LocalContext.current
    var showBag by remember { mutableStateOf(false) }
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
            OceanCard {
                val active = Prefs.sessionActive(ctx); val routine = Prefs.routineActiveNow(ctx)
                T(if (active) "🛡 Protection on — dive running" else if (routine != null) "🛡 Routine active: ${routine.name}" else "Shield ready", 16, Ocean.Aqua, true)
                T("Permissions ${Perms.count(ctx)}/6 · ${limits.size} limits · ${websites.size} websites · ${routines.count { it.on }} routines on", 13, Ocean.Muted)
            }
            OceanCard(onClick = { showBag = true }) {
                T("Bag · Phone + ${Prefs.bag(ctx).size}/4", 16, Ocean.Text, true); T("Apps allowed during a dive. Tap to choose.", 13, Ocean.Muted)
            }
            T("App limits", 18, Ocean.Text, true)
            if (limits.isEmpty()) OceanCard { Misku(Mood.HAPPY, Modifier.size(80.dp)); T("No limits yet. Add your first limit.", 14, Ocean.Muted) }
            limits.forEach { (pkg, limitMin) ->
                val usedMin = (Apps.usageTodayMs(ctx, pkg) / 60000).toInt()
                val frac = if (limitMin > 0) (usedMin.toFloat() / limitMin).coerceIn(0f, 1f) else 0f
                OceanCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(progress = { frac }, modifier = Modifier.size(56.dp),
                                color = if (frac >= 1f) Ocean.Danger else Ocean.Aqua, trackColor = Ocean.Bg)
                            T("${(frac * 100).toInt()}%", 11, Ocean.Text, true)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            T(Apps.label(ctx, pkg), 16, Ocean.Text, true)
                            T("$usedMin / $limitMin min today · opens ${Prefs.opensToday(ctx, pkg)}${Prefs.openLimits(ctx)[pkg]?.let { "/$it" } ?: ""}", 13, Ocean.Muted)
                        }
                        GhostBtn("Edit") { editLimit = pkg }
                    }
                    Row { GhostBtn("Delete", color = Ocean.Danger) {
                        deletedLimit = pkg to limitMin
                        limits = limits.toMutableMap().apply { remove(pkg) }; Prefs.setLimits(ctx, limits)
                    } }
                }
            }
            if (deletedLimit != null) OceanCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("Limit deleted", 14, Ocean.Muted, modifier = Modifier.weight(1f))
                    GhostBtn("Undo") { limits = limits.toMutableMap().apply { put(deletedLimit!!.first, deletedLimit!!.second) }; Prefs.setLimits(ctx, limits); deletedLimit = null }
                }
            }
            PrimaryBtn("+ Add app limit", Modifier.fillMaxWidth()) { showAddLimit = true }
            T("Routines", 18, Ocean.Text, true)
            if (routines.isEmpty()) OceanCard { Misku(Mood.HAPPY, Modifier.size(80.dp)); T("No routines yet.", 14, Ocean.Muted) }
            routines.forEach { r ->
                OceanCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            T(r.name, 16, Ocean.Text, true)
                            T("${fmtClockMin(r.startMin)} – ${fmtClockMin(r.endMin)} · ${r.days.sorted().joinToString(" ") { dayName(it) }}", 13, Ocean.Muted)
                        }
                        OceanSwitch(r.on) { v ->
                            routines = routines.map { if (it.id == r.id) it.copy(on = v) else it }.toMutableList()
                            Prefs.setRoutines(ctx, routines)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        GhostBtn("Edit") { showRoutine = r }
                        GhostBtn("Delete", color = Ocean.Danger) {
                            routines = routines.filter { it.id != r.id }.toMutableList(); Prefs.setRoutines(ctx, routines)
                        }
                    }
                }
            }
            PrimaryBtn("+ Add routine", Modifier.fillMaxWidth()) { newRoutine = true }
            T("Websites", 18, Ocean.Text, true)
            OceanCard {
                SettingRow("Block websites", "Best effort — some browsers/WebViews may hide the address") {
                    var on by remember { mutableStateOf(Prefs.getBool(ctx, "websiteBlock", true)) }
                    OceanSwitch(on) { on = it; Prefs.setBool(ctx, "websiteBlock", it) }
                }
                websites.forEach { site ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        T(site, 15, modifier = Modifier.weight(1f))
                        GhostBtn("Delete", color = Ocean.Danger) {
                            websites = websites - site; Prefs.setSet(ctx, "websites", websites)
                        }
                    }
                }
                TextFieldOcean("example.com", newSite) { newSite = it }
                Spacer(Modifier.height(8.dp))
                PrimaryBtn("Add website", Modifier.fillMaxWidth()) {
                    val s = Prefs.normalizeSite(newSite)
                    if (!s.contains(".") || s.contains(" ")) toast(ctx, "Enter a valid website like facebook.com")
                    else { websites = (websites + s).distinct().sorted(); Prefs.setSet(ctx, "websites", websites); newSite = "" }
                }
            }
            OceanCard {
                var reels by remember { mutableStateOf(Prefs.getBool(ctx, "reelsBlock")) }
                SettingRow("Block Reels / Shorts", "Detection may vary by app version") {
                    OceanSwitch(reels) { reels = it; Prefs.setBool(ctx, "reelsBlock", it) }
                }
                var pause by remember { mutableStateOf(Prefs.getBool(ctx, "pauseOn")) }
                SettingRow("5-second pause", "Breathing pause before chosen apps open") {
                    OceanSwitch(pause) { pause = it; Prefs.setBool(ctx, "pauseOn", it) }
                }
                if (pause) PauseAppsEditor()
            }
            Spacer(Modifier.height(20.dp))
        }
    }
    if (showBag) Sheet("Your bag", { showBag = false }) { BagEditor { showBag = false; bump() } }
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
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                DepthDial(minutes, { minutes = it }, {}, maxMinutes = 720, haptics = Prefs.getBool(ctx, "haptics", true), animate = false)
            }
            NumField("Open-count limit (optional)", opens) { opens = it }
            Spacer(Modifier.height(12.dp))
            PrimaryBtn("Save limit", Modifier.fillMaxWidth()) {
                val m = Prefs.limits(ctx); m[pkg!!] = minutes; Prefs.setLimits(ctx, m)
                val om = Prefs.openLimits(ctx)
                val o = opens.toIntOrNull(); if (o != null && o > 0) om[pkg!!] = o else om.remove(pkg!!)
                Prefs.setOpenLimits(ctx, om); onDone()
            }
            if (existingPkg == null) GhostBtn("Choose another app") { pkg = null }
        }
    }
}

@Composable fun RoutineSheet(existing: Routine?, all: List<Routine>, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var start by remember { mutableStateOf(existing?.startMin ?: 21 * 60) }
    var end by remember { mutableStateOf(existing?.endMin ?: 23 * 60) }
    var days by remember { mutableStateOf(existing?.days ?: setOf(2, 3, 4, 5, 6)) }
    var appsSel by remember { mutableStateOf(existing?.apps ?: emptySet()) }
    var pickApps by remember { mutableStateOf(false) }
    val overlap = all.any { it.id != existing?.id && it.on && it.days.intersect(days).isNotEmpty() &&
        rangesOverlap(start, end, it.startMin, it.endMin) }
    Sheet(if (existing == null) "New routine" else "Edit routine", onDone) {
        TextFieldOcean("Routine name", name) { name = it }
        Spacer(Modifier.height(12.dp))
        T("Start ${fmtClockMin(start)}", 15, Ocean.Aqua, true)
        TimeRing(start) { start = it }
        T("End ${fmtClockMin(end)}", 15, Ocean.Aqua, true)
        TimeRing(end) { end = it }
        Spacer(Modifier.height(8.dp)); T("Days", 14, Ocean.Muted, true)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..7).forEach { d ->
                Chip(dayName(d), d in days, Ocean.Aqua) { days = if (d in days) days - d else days + d }
            }
        }
        if (overlap) { Spacer(Modifier.height(8.dp)); T("⚠ Overlaps another routine — both will apply.", 14, Ocean.Danger, true) }
        Spacer(Modifier.height(10.dp))
        GhostBtn("Apps to block: ${if (appsSel.isEmpty()) "all non-bag apps" else "${appsSel.size} chosen"}", Modifier.fillMaxWidth()) { pickApps = !pickApps }
        if (pickApps) {
            val apps = remember { Apps.launchable(ctx) }
            apps.take(25).forEach { app ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(app.pkg, 32); Spacer(Modifier.width(8.dp)); T(app.label, 14, modifier = Modifier.weight(1f))
                    OceanSwitch(app.pkg in appsSel) { v -> appsSel = if (v) appsSel + app.pkg else appsSel - app.pkg }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        PrimaryBtn("Save routine", Modifier.fillMaxWidth()) {
            val r = Routine(existing?.id ?: System.currentTimeMillis(), name.ifBlank { "Routine" }, start, end, days, existing?.on ?: true, appsSel)
            val list = if (existing == null) all + r else all.map { if (it.id == r.id) r else it }
            Prefs.setRoutines(ctx, list); onDone()
        }
    }
}
fun rangesOverlap(a1: Int, a2: Int, b1: Int, b2: Int): Boolean {
    fun norm(s: Int, e: Int) = if (s <= e) listOf(s..e) else listOf(s..1439, 0..e)
    return norm(a1, a2).any { x -> norm(b1, b2).any { y -> x.first <= y.last && y.first <= x.last } }
}
@Composable fun TimeRing(mins: Int, onChange: (Int) -> Unit) {
    // 24h ring style using DepthDial-like slider: hour/minute steppers with ring visual
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        GhostBtn("-1h") { onChange((mins - 60 + 1440) % 1440) }
        GhostBtn("-5m") { onChange((mins - 5 + 1440) % 1440) }
        T(fmtClockMin(mins), 20, Ocean.Text, true, Modifier.weight(1f))
        GhostBtn("+5m") { onChange((mins + 5) % 1440) }
        GhostBtn("+1h") { onChange((mins + 60) % 1440) }
    }
    Slider(value = mins.toFloat(), onValueChange = { onChange((it / 5).toInt() * 5) }, valueRange = 0f..1435f,
        colors = SliderDefaults.colors(thumbColor = Ocean.Orange, activeTrackColor = Ocean.Aqua, inactiveTrackColor = Ocean.Card))
}

@Composable fun StatsTab(refresh: Int, onPage: (String) -> Unit, bump: () -> Unit) {
    val ctx = LocalContext.current
    var period by remember { mutableStateOf("Week") }
    var showManual by remember { mutableStateOf(false) }
    var selectedDay by remember { mutableStateOf<String?>(null) }
    val today = Calendar.getInstance()
    fun dayMs(offset: Int, study: Boolean): Long {
        val c = Calendar.getInstance().apply { add(Calendar.DATE, offset) }
        return Prefs.dailyMs(ctx, Prefs.dayKey(c.timeInMillis), study)
    }
    val daysCount = when (period) { "Day" -> 1; "Week" -> 7; else -> 30 }
    val studyTotal = (0 until daysCount).sumOf { dayMs(-it, true) }
    val focusTotal = (0 until daysCount).sumOf { dayMs(-it, false) }
    val goal = Prefs.getInt(ctx, "dailyGoalMin", 0)
    val todayStudy = dayMs(0, true)
    val weekStudy = (0 until 7).sumOf { dayMs(-it, true) }
    val lastWeek = (7 until 14).sumOf { dayMs(-it, true) }
    val bestDay = (0 until 30).maxOfOrNull { dayMs(-it, true) } ?: 0
    val subjectMin = Prefs.subjectMinutes(ctx)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header("Stats", onPage)
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Seg(listOf("Day", "Week", "Month"), period) { period = it }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OceanCard(Modifier.weight(1f)) { T("Study", 14, Ocean.Aqua, true); T(fmtMs(studyTotal), 28, Ocean.Text, true); T(period.lowercase(), 12, Ocean.Muted) }
                OceanCard(Modifier.weight(1f)) { T("Focus", 14, Ocean.Orange, true); T(fmtMs(focusTotal), 28, Ocean.Text, true); T(period.lowercase(), 12, Ocean.Muted) }
            }
            OceanCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(contentAlignment = Alignment.Center) {
                        val frac = if (goal > 0) (todayStudy.toFloat() / (goal * 60000f)).coerceIn(0f, 1f) else 0f
                        CircularProgressIndicator(progress = { frac }, modifier = Modifier.size(84.dp), color = Ocean.Aqua, trackColor = Ocean.Bg)
                        T(if (goal > 0) "${(frac * 100).toInt()}%" else "—", 16, Ocean.Text, true)
                    }
                    Spacer(Modifier.width(16.dp))
                    Column {
                        T("Today ${fmtMs(todayStudy)}", 18, Ocean.Text, true)
                        T(if (goal > 0) "Goal ${fmtMin(goal)}" else "No daily goal set", 14, Ocean.Muted)
                        T("Streak ${Prefs.streak(ctx)} ${if (Prefs.streak(ctx) == 1) "day" else "days"} · Best day ${fmtMs(bestDay)}", 14, Ocean.Muted)
                        val diff = weekStudy - lastWeek
                        T("This week ${fmtMs(weekStudy)} (${if (diff >= 0) "+" else "-"}${fmtMs(kotlin.math.abs(diff))} vs last week)", 14, Ocean.Aqua)
                    }
                }
            }
            ExamRow()
            OceanCard {
                T("Last 7 days study", 16, Ocean.Text, true); Spacer(Modifier.height(12.dp))
                val vals = (6 downTo 0).map { dayMs(-it, true) }
                val maxV = (vals.maxOrNull() ?: 1).coerceAtLeast(60000)
                Row(Modifier.fillMaxWidth().height(130.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.Bottom) {
                    vals.forEachIndexed { i, v ->
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            T(fmtMs(v), 10, Ocean.Muted)
                            Box(Modifier.width(28.dp).height((90 * v / maxV).toInt().coerceAtLeast(4).dp)
                                .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                                .background(if (i == 6) Ocean.Orange else Ocean.Aqua))
                            val c = Calendar.getInstance().apply { add(Calendar.DATE, i - 6) }
                            T(SimpleDateFormat("EEE", Locale.US).format(c.time), 11, Ocean.Muted)
                        }
                    }
                }
            }
            if (subjectMin.isNotEmpty()) OceanCard {
                T("Subjects", 16, Ocean.Text, true); Spacer(Modifier.height(8.dp))
                val total = subjectMin.values.sum().coerceAtLeast(1)
                subjectMin.entries.sortedByDescending { it.value }.forEach { (name, min) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        T(name, 14, modifier = Modifier.weight(1f)); T(fmtMin(min), 14, Ocean.Aqua, true)
                    }
                    LinearProgressIndicator(progress = { min.toFloat() / total }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(99.dp)),
                        color = Ocean.Aqua, trackColor = Ocean.Bg)
                    Spacer(Modifier.height(8.dp))
                }
            }
            CalendarHeatmap(selectedDay) { selectedDay = it }
            if (selectedDay != null) OceanCard {
                T(selectedDay!!, 16, Ocean.Text, true)
                T("Study ${fmtMs(Prefs.dailyMs(ctx, selectedDay!!, true))} · Focus ${fmtMs(Prefs.dailyMs(ctx, selectedDay!!, false))}", 14, Ocean.Muted)
                Prefs.history(ctx).filter { Prefs.dayKey(it.start) == selectedDay }.forEach {
                    T("${clock(it.start)} · ${it.type}${if (it.subject.isNotBlank()) " · ${it.subject}" else ""} · ${it.minutes} min${if (it.manual) " (manual)" else ""}", 13, Ocean.Muted)
                }
            }
            PrimaryBtn("+ Add time", Modifier.fillMaxWidth()) { showManual = true }
            GhostBtn("Share weekly report card", Modifier.fillMaxWidth()) { shareWeeklyReport(ctx) }
            T("Sessions", 18, Ocean.Text, true)
            val hist = Prefs.history(ctx)
            if (hist.isEmpty()) OceanCard { Misku(Mood.HAPPY, Modifier.size(90.dp)); T("No sessions yet. Your first dive will appear here.", 14, Ocean.Muted) }
            hist.take(30).forEach { r ->
                OceanCard {
                    T("${r.type}${if (r.subject.isNotBlank()) " · ${r.subject}" else ""} · ${r.minutes} min", 15, Ocean.Text, true)
                    T("${SimpleDateFormat("d MMM, h:mm a", Locale.US).format(Date(r.start))} – ${clock(r.end)}${if (r.manual) " · manual" else ""}", 13, Ocean.Muted)
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
    if (showManual) ManualSheet { showManual = false; bump() }
}

@Composable fun CalendarHeatmap(selected: String?, onSelect: (String) -> Unit) {
    val ctx = LocalContext.current
    var monthOffset by remember { mutableStateOf(0) }
    val cal = Calendar.getInstance().apply { add(Calendar.MONTH, monthOffset); set(Calendar.DAY_OF_MONTH, 1) }
    val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val firstDow = cal.get(Calendar.DAY_OF_WEEK) - 1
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
                        val isToday = key == Prefs.dayKey(System.currentTimeMillis())
                        val alpha = when { ms <= 0 -> 0f; ms < 3600000 -> .35f; ms < 7200000 -> .6f; else -> 1f }
                        Box(Modifier.size(38.dp).clip(CircleShape)
                            .background(if (ms > 0) Ocean.Aqua.copy(alpha = alpha) else Color.Transparent)
                            .border(if (isToday || selected == key) 2.dp else 1.dp,
                                if (isToday) Ocean.Orange else if (selected == key) Ocean.Aqua else Ocean.Muted.copy(alpha = .3f), CircleShape)
                            .clickable { onSelect(key) }, contentAlignment = Alignment.Center) {
                            T("$day", 13, if (ms > 0) Color(0xFF06231C) else Ocean.Muted, ms > 0)
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        T("Teal = studied · orange ring = today", 12, Ocean.Muted)
    }
}

@Composable fun ManualSheet(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var minutes by remember { mutableStateOf("") }
    var dateMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var subject by remember { mutableStateOf("") }
    Sheet("Add study time", onDone) {
        NumField("Minutes", minutes) { minutes = it }
        Spacer(Modifier.height(10.dp))
        GhostBtn("Date: ${SimpleDateFormat("d MMM yyyy", Locale.US).format(Date(dateMs))}", Modifier.fillMaxWidth()) {
            val cal = Calendar.getInstance().apply { timeInMillis = dateMs }
            DatePickerDialog(ctx, { _, y, m, d ->
                dateMs = Calendar.getInstance().apply { set(y, m, d, 12, 0, 0) }.timeInMillis
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
        }
        Spacer(Modifier.height(10.dp))
        val subjects = Prefs.subjects(ctx)
        if (subjects.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            subjects.forEach { (name, _) -> Chip(name, subject == name, Ocean.Aqua) { subject = if (subject == name) "" else name } }
        }
        Spacer(Modifier.height(14.dp))
        PrimaryBtn("Save manual time", Modifier.fillMaxWidth()) {
            val m = minutes.toIntOrNull() ?: 0
            if (m <= 0) toast(ctx, "Enter minutes first")
            else { Prefs.addManual(ctx, dateMs, m, subject); toast(ctx, "Added $m min"); onDone() }
        }
    }
}

fun shareWeeklyReport(ctx: android.content.Context) {
    try {
        val bmp = Bitmap.createBitmap(1080, 1350, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val bg = Paint().apply { color = android.graphics.Color.rgb(4, 8, 20) }
        canvas.drawRect(0f, 0f, 1080f, 1350f, bg)
        val title = Paint().apply { color = android.graphics.Color.rgb(234, 244, 255); textSize = 72f; isFakeBoldText = true }
        val aqua = Paint().apply { color = android.graphics.Color.rgb(62, 242, 208); textSize = 48f }
        val muted = Paint().apply { color = android.graphics.Color.rgb(143, 176, 204); textSize = 40f }
        val orange = Paint().apply { color = android.graphics.Color.rgb(255, 138, 43) }
        canvas.drawText("BlockOn", 80f, 150f, title)
        canvas.drawText("Weekly study report", 80f, 220f, aqua)
        val weekMs = (0 until 7).sumOf { off ->
            val c = Calendar.getInstance().apply { add(Calendar.DATE, -off) }
            Prefs.dailyMs(ctx, Prefs.dayKey(c.timeInMillis), true)
        }
        canvas.drawText("Study: ${fmtMs(weekMs)}", 80f, 340f, title)
        canvas.drawText("Streak: ${Prefs.streak(ctx)} days", 80f, 430f, aqua)
        val top = Prefs.subjectMinutes(ctx).maxByOrNull { it.value }
        canvas.drawText("Top subject: ${top?.key ?: "—"}", 80f, 520f, muted)
        // bars
        val vals = (6 downTo 0).map { off ->
            val c = Calendar.getInstance().apply { add(Calendar.DATE, -off) }
            Prefs.dailyMs(ctx, Prefs.dayKey(c.timeInMillis), true)
        }
        val maxV = (vals.maxOrNull() ?: 1).coerceAtLeast(60000)
        vals.forEachIndexed { i, v ->
            val h = 420f * v / maxV
            canvas.drawRoundRect(80f + i * 135f, 1050f - h, 170f + i * 135f, 1050f, 24f, 24f, if (i == 6) orange else aqua)
        }
        canvas.drawText("BlockOn by Miskatul Miskat", 80f, 1180f, muted)
        canvas.drawText("blockon.pages.dev", 80f, 1250f, aqua)
        val file = File(ctx.cacheDir, "blockon-weekly.png")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(ctx, "com.miskatul.blockon.files", file)
        val i = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, "Share weekly report"))
    } catch (e: Exception) { toast(ctx, "Could not create report card") }
}
