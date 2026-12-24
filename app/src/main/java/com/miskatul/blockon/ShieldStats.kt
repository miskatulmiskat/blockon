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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.content.FileProvider
import com.miskatul.blockon.ui.*
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

// ---------- Compact shared bits (Shield + Stats) ----------

@Composable private fun CompactCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null,
                                  content: @Composable ColumnScope.() -> Unit) {
    var m = modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Ocean.Card)
        .border(1.dp, Ocean.Muted.copy(alpha = .18f), RoundedCornerShape(24.dp))
    if (onClick != null) m = m.clickable { onClick() }
    Column(m.padding(horizontal = 18.dp, vertical = 16.dp), content = content)
}

@Composable private fun SectionTitle(text: String) = T(text, 19, Ocean.Text, true)

/** Rounded search / text field. */
@Composable private fun RoundedField(label: String, value: String, modifier: Modifier = Modifier,
                                   numeric: Boolean = false, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = if (numeric) value.filter { it.isDigit() } else value,
        onValueChange = { onChange(if (numeric) it.filter { ch -> ch.isDigit() } else it) },
        label = { Text(label, fontFamily = SpaceGrotesk) },
        singleLine = true,
        shape = RoundedCornerShape(18.dp),
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text,
            imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Ocean.Text, unfocusedTextColor = Ocean.Text,
            focusedBorderColor = Ocean.Aqua, unfocusedBorderColor = Ocean.Muted.copy(alpha = .6f),
            focusedLabelColor = Ocean.Aqua, unfocusedLabelColor = Ocean.Muted,
            focusedContainerColor = Ocean.Bg, unfocusedContainerColor = Ocean.Bg),
        modifier = modifier.fillMaxWidth())
}

@Composable fun EmptyState(text: String) {
    CompactCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            LogoImage(42); Spacer(Modifier.width(12.dp))
            T(text, 15, Ocean.Muted, modifier = Modifier.weight(1f))
        }
    }
}

// ---------- Wheel pickers (aligned hour / minute / AM-PM) ----------

/** Clock wheels: hour 1-12, minute 0-59, AM/PM. Value is minutes from midnight. */
@Composable fun TimeOfDayPicker(mins: Int, onChange: (Int) -> Unit) {
    val h24 = (mins / 60).coerceIn(0, 23); val minute = mins % 60
    val pm = h24 >= 12; val h12 = if (h24 % 12 == 0) 12 else h24 % 12
    fun emit(h: Int, m: Int, isPm: Boolean) = onChange(((h % 12) + if (isPm) 12 else 0) * 60 + m)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        T("Hour", 12, Ocean.Muted, true, Modifier.weight(1f))
        Spacer(Modifier.width(10.dp))
        T("Minute", 12, Ocean.Muted, true, Modifier.weight(1f))
        T("AM / PM", 12, Ocean.Muted, true, Modifier.weight(1f))
    }
    Spacer(Modifier.height(4.dp))
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ocean.Bg).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WheelPicker(values = (1..12).map { "$it" }, selectedIndex = h12 - 1,
            onSelect = { emit(it + 1, minute, pm) }, modifier = Modifier.weight(1f))
        T(":", 20, Ocean.Aqua, true)
        WheelPicker(values = (0..59).map { String.format(Locale.US, "%02d", it) }, selectedIndex = minute,
            onSelect = { emit(h12, it, pm) }, modifier = Modifier.weight(1f))
        WheelPicker(values = listOf("AM", "PM"), selectedIndex = if (pm) 1 else 0,
            onSelect = { emit(h12, minute, it == 1) }, modifier = Modifier.weight(1f))
    }
}

/** Duration wheels: hours + minutes. Value is total minutes. */
@Composable fun DurationPicker(totalMin: Int, maxHours: Int, onChange: (Int) -> Unit) {
    DurationWheel(hours = (totalMin / 60).coerceIn(0, maxHours), minutes = totalMin % 60,
        maxHours = maxHours, onChange = { h, m -> onChange(h * 60 + m) },
        modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    // Always a concrete value (0 min, never "none").
    T("Selected: ${fmtMin(totalMin)}", 13, Ocean.Aqua, true)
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
    var websiteBlock by remember { mutableStateOf(Prefs.getBool(ctx, "websiteBlock", true)) }
    var reelsBlock by remember { mutableStateOf(Prefs.getBool(ctx, "reelsBlock")) }
    var pauseOn by remember { mutableStateOf(Prefs.getBool(ctx, "pauseOn")) }
    var pauseExpanded by remember { mutableStateOf(false) } // app list collapsed by default
    var pauseApps by remember { mutableStateOf(Prefs.getSet(ctx, "pauseApps")) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header("Shield", onPage)
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // 1) Routines first
            SectionTitle("Routines")
            if (routines.isEmpty()) EmptyState("No routines yet.")
            routines.forEach { r ->
                val activeNow = Prefs.routineActiveNow(ctx)?.id == r.id
                CompactCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Shield, null, tint = if (r.on) Ocean.Aqua else Ocean.Muted,
                            modifier = Modifier.size(30.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            T(r.name, 15, Ocean.Text, true)
                            T("${fmtClockMin(r.startMin)} – ${fmtClockMin(r.endMin)} · " +
                                r.days.sorted().joinToString(" ") { dayName(it) } +
                                if (activeNow) " · Active now" else "",
                                12, if (activeNow) Ocean.Orange else Ocean.Muted)
                        }
                        OceanSwitch(r.on) { v ->
                            routines = routines.map { if (it.id == r.id) it.copy(on = v) else it }.toMutableList()
                            Prefs.setRoutines(ctx, routines)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Spacer(Modifier.weight(1f))
                        SmallBtn("Edit") { showRoutine = r }
                        SmallBtn("Delete", Ocean.Danger) {
                            routines = routines.filter { it.id != r.id }.toMutableList(); Prefs.setRoutines(ctx, routines)
                        }
                    }
                }
            }
            PrimaryBtn("+ Add routine", Modifier.fillMaxWidth()) { newRoutine = true }

            // 2) App limits
            SectionTitle("App limits")
            if (limits.isEmpty()) EmptyState("No limits yet.")
            limits.forEach { (pkg, limitMin) ->
                val usedMin = (Apps.usageTodayMs(ctx, pkg) / 60000).toInt()
                val frac = if (limitMin > 0) (usedMin.toFloat() / limitMin).coerceIn(0f, 1f) else 0f
                val openLimit = Prefs.openLimits(ctx)[pkg]
                CompactCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(pkg, 44); Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            T(Apps.label(ctx, pkg), 15, Ocean.Text, true)
                            T("Used ${fmtMin(usedMin)} of ${fmtMin(limitMin)} · Opens ${Prefs.opensToday(ctx, pkg)}" +
                                (openLimit?.let { "/$it" } ?: ""), 12, Ocean.Muted)
                        }
                        T("${(frac * 100).toInt()}%", 14, if (frac >= 1f) Ocean.Danger else Ocean.Aqua, true)
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(99.dp)).background(Ocean.Bg)) {
                        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(99.dp))
                            .background(if (frac >= 1f) Brush.horizontalGradient(listOf(Ocean.Danger, Ocean.Orange))
                                        else Brush.horizontalGradient(listOf(Ocean.Aqua, Ocean.Orange))))
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Spacer(Modifier.weight(1f))
                        SmallBtn("Edit") { editLimit = pkg }
                        SmallBtn("Delete", Ocean.Danger) {
                            deletedLimit = pkg to limitMin
                            limits = limits.toMutableMap().apply { remove(pkg) }; Prefs.setLimits(ctx, limits)
                        }
                    }
                }
            }
            if (deletedLimit != null) CompactCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("Limit deleted", 13, Ocean.Muted, modifier = Modifier.weight(1f))
                    SmallBtn("Undo") {
                        limits = limits.toMutableMap().apply { put(deletedLimit!!.first, deletedLimit!!.second) }
                        Prefs.setLimits(ctx, limits); deletedLimit = null
                    }
                }
            }
            PrimaryBtn("+ Add app limit", Modifier.fillMaxWidth()) { showAddLimit = true }

            // 3) Websites
            SectionTitle("Websites")
            CompactCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("Block websites", 17, modifier = Modifier.weight(1f))
                    OceanSwitch(websiteBlock) { websiteBlock = it; Prefs.setBool(ctx, "websiteBlock", it) }
                }
                if (websites.isEmpty()) T("No websites blocked yet.", 12, Ocean.Muted)
                websites.forEach { site ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Language, null, tint = Ocean.Aqua, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        T(site, 14, modifier = Modifier.weight(1f))
                        SmallBtn("Delete", Ocean.Danger) {
                            websites = websites - site; Prefs.setSet(ctx, "websites", websites)
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoundedField("example.com", newSite, Modifier.weight(1f)) { newSite = it }
                    SmallBtn("Add") {
                        val s = Prefs.normalizeSite(newSite)
                        if (!s.contains(".") || s.contains(" ")) toast(ctx, "Enter a valid website like facebook.com")
                        else { websites = (websites + s).distinct().sorted(); Prefs.setSet(ctx, "websites", websites); newSite = "" }
                    }
                }
            }

            // 4) Reels / Shorts
            SectionTitle("Reels / Shorts")
            CompactCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("Block Reels / Shorts", 17, modifier = Modifier.weight(1f))
                    OceanSwitch(reelsBlock) { reelsBlock = it; Prefs.setBool(ctx, "reelsBlock", it) }
                }
            }

            // 5) 5-second pause (app list collapsed by default, tap to expand)
            SectionTitle("5-second pause")
            CompactCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("5-second pause", 17, modifier = Modifier.weight(1f))
                    OceanSwitch(pauseOn) { pauseOn = it; Prefs.setBool(ctx, "pauseOn", it) }
                }
                if (pauseOn) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .clickable { pauseExpanded = !pauseExpanded }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        T("Apps · ${pauseApps.size} selected", 13, Ocean.Aqua, true, Modifier.weight(1f))
                        Icon(if (pauseExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            if (pauseExpanded) "Collapse" else "Expand", tint = Ocean.Aqua,
                            modifier = Modifier.size(22.dp))
                    }
                    if (pauseExpanded) PauseAppsEditor(pauseApps) { pauseApps = it }
                }
            }
            Spacer(Modifier.height(16.dp))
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

@Composable fun PauseAppsEditor(selected: Set<String>, onChange: (MutableSet<String>) -> Unit) {
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    val apps = remember { Apps.launchable(ctx) }
    RoundedField("Search pause apps", query) { query = it }
    Spacer(Modifier.height(6.dp))
    val debounced = rememberDebounced(query)
    val shown = remember(debounced, apps) { apps.filter { it.label.contains(debounced, true) }.take(12) }
    shown.forEach { app ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(app.pkg, 30); Spacer(Modifier.width(10.dp))
            T(app.label, 14, modifier = Modifier.weight(1f))
            OceanSwitch(app.pkg in selected) { v ->
                val next = if (v) (selected + app.pkg).toMutableSet() else (selected - app.pkg).toMutableSet()
                Prefs.setSet(ctx, "pauseApps", next); onChange(next)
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
            RoundedField("Search apps", query) { query = it }; Spacer(Modifier.height(8.dp))
            val debounced = rememberDebounced(query)
            val shown = remember(debounced, apps) { apps.filter { it.label.contains(debounced, true) }.take(20) }
            shown.forEach { app ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ocean.Bg)
                    .clickable { pkg = app.pkg }.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(app.pkg, 32); Spacer(Modifier.width(10.dp))
                    T(app.label, 14, modifier = Modifier.weight(1f))
                }
                Spacer(Modifier.height(6.dp))
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(pkg!!, 38); Spacer(Modifier.width(10.dp))
                T(Apps.label(ctx, pkg!!), 17, Ocean.Text, true, Modifier.weight(1f))
                if (existingPkg == null) SmallBtn("Change") { pkg = null }
            }
            Spacer(Modifier.height(12.dp))
            T("Daily time limit", 14, Ocean.Text, true); Spacer(Modifier.height(6.dp))
            DurationPicker(minutes, maxHours = 12) { minutes = it }
            Spacer(Modifier.height(10.dp))
            RoundedField("Open-count limit (optional)", opens, numeric = true) { opens = it }
            T("Opens today: ${Prefs.opensToday(ctx, pkg!!)}", 12, Ocean.Muted)
            Spacer(Modifier.height(12.dp))
            PrimaryBtn("Save limit", Modifier.fillMaxWidth()) {
                if (minutes <= 0) toast(ctx, "Pick a time limit first")
                else {
                    val m = Prefs.limits(ctx); m[pkg!!] = minutes; Prefs.setLimits(ctx, m)
                    val om = Prefs.openLimits(ctx)
                    val o = opens.toIntOrNull(); if (o != null && o > 0) om[pkg!!] = o else om.remove(pkg!!)
                    Prefs.setOpenLimits(ctx, om); onDone()
                }
            }
        }
    }
}

/**
 * Routine editor: ONE screen, no scrolling to find anything —
 * name, Start/End tabs, aligned wheels, days, Save pinned at the bottom.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun RoutineSheet(existing: Routine?, all: List<Routine>, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var start by remember { mutableStateOf(existing?.startMin ?: 21 * 60) }
    var end by remember { mutableStateOf(existing?.endMin ?: 23 * 60) }
    var days by remember { mutableStateOf(existing?.days ?: setOf(2, 3, 4, 5, 6)) }
    var editingStart by remember { mutableStateOf(true) }
    ModalBottomSheet(onDismissRequest = onDone, containerColor = Ocean.Card,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        // No fixed 0.9 height + imePadding (that shrank/jumped with keyboard):
        // natural height, scrolls, IME padding lifts Save above keyboard.
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding()
            .padding(horizontal = 20.dp).padding(bottom = 24.dp)
            .verticalScroll(rememberScrollState())) {
            T(if (existing == null) "New routine" else "Edit routine", 20, Ocean.Text, true)
            Spacer(Modifier.height(12.dp))
            RoundedField("Routine name", name) { name = it }
            Spacer(Modifier.height(14.dp))
            val startLabel = "Start · ${fmtClockMin(start)}"
            val endLabel = "End · ${fmtClockMin(end)}"
            SegSmall(listOf(startLabel, endLabel), if (editingStart) startLabel else endLabel,
                Modifier.fillMaxWidth()) { editingStart = it == startLabel }
            Spacer(Modifier.height(12.dp))
            if (editingStart) TimeOfDayPicker(start) { start = it } else TimeOfDayPicker(end) { end = it }
            Spacer(Modifier.height(14.dp))
            T("Days", 14, Ocean.Text, true); Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..7).forEach { d ->
                    val sel = d in days
                    Box(Modifier.weight(1f).height(40.dp).clip(CircleShape)
                        .background(if (sel) Ocean.Aqua else Ocean.Bg)
                        .border(1.dp, if (sel) Ocean.Aqua else Ocean.Muted.copy(alpha = .35f), CircleShape)
                        .clickable { days = if (d in days) days - d else days + d },
                        contentAlignment = Alignment.Center) {
                        T(dayName(d), 12, if (sel) Color(0xFF06231C) else Ocean.Muted, sel)
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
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
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Seg(listOf("Day", "Week", "Month"), period) { period = it }

            // Study + goal hero (no logo, summary max 2 lines)
            CompactCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T("Study · ${period.lowercase()}", 13, Ocean.Aqua, true)
                        T(fmtMs(studyTotal), 30, Ocean.Text, true)
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        T("🔥 ${Prefs.streak(ctx)}", 18, Ocean.Orange, true)
                        T("day streak", 11, Ocean.Muted)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(99.dp)).background(Ocean.Bg)) {
                    if (goalFrac > 0f) Box(Modifier.fillMaxWidth(goalFrac).fillMaxHeight().clip(RoundedCornerShape(99.dp))
                        .background(Brush.horizontalGradient(listOf(Ocean.Aqua, Ocean.Orange))))
                }
                Spacer(Modifier.height(8.dp))
                val diff = weekStudy - lastWeek
                Text(
                    (if (goal > 0) "Goal ${fmtMin(periodGoalMin)} · ${(goalFrac * 100).toInt()}%" +
                        if (goalFrac >= 1f) " · Goal reached ✓" else ""
                     else "No daily goal set — set it in Settings") +
                    "\nToday ${fmtMs(todayStudy)} · Best ${fmtMs(bestDay)} · Week ${fmtMs(weekStudy)} " +
                    "(${if (diff >= 0) "+" else "-"}${fmtMs(kotlin.math.abs(diff))})",
                    color = Ocean.Muted, fontSize = 13.sp, fontFamily = SpaceGrotesk,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }

            StudyChart(period, goal, studySessions) { dayMs(it) }

            if (subjectMin.isNotEmpty()) CompactCard {
                T("Subjects", 15, Ocean.Text, true); Spacer(Modifier.height(8.dp))
                val total = subjectMin.values.sum().coerceAtLeast(1)
                subjectMin.entries.sortedByDescending { it.value }.forEach { (name, min) ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        T(name, 13, modifier = Modifier.weight(1f)); T(fmtMin(min), 13, Ocean.Aqua, true)
                    }
                    Spacer(Modifier.height(3.dp))
                    Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(99.dp)).background(Ocean.Bg)) {
                        Box(Modifier.fillMaxWidth((min.toFloat() / total).coerceIn(0f, 1f)).fillMaxHeight()
                            .clip(RoundedCornerShape(99.dp))
                            .background(Brush.horizontalGradient(listOf(Ocean.Aqua, Ocean.Orange))))
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            CalendarHeatmap(selectedDay) { selectedDay = it }
            if (selectedDay != null) CompactCard {
                val label = try {
                    val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(selectedDay!!)
                    SimpleDateFormat("EEEE, d MMMM yyyy", Locale.US).format(d!!)
                } catch (_: Exception) { selectedDay!! }
                T(label, 15, Ocean.Text, true)
                T("Study ${fmtMs(Prefs.dailyMs(ctx, selectedDay!!, true))}", 13, Ocean.Aqua, true)
                val daySessions = studySessions.filter { Prefs.dayKey(it.start) == selectedDay }
                if (daySessions.isEmpty()) T("No study sessions this day.", 12, Ocean.Muted)
                daySessions.forEach {
                    T("${clock(it.start)} · ${if (it.subject.isNotBlank()) it.subject else "Study"} · ${fmtMin(it.minutes)}${if (it.manual) " · manual" else ""}", 12, Ocean.Muted)
                }
            }

            PrimaryBtn("+ Add time", Modifier.fillMaxWidth()) { showManual = true }

            // Weekly report: Download (MediaStore) + Share (no logo)
            CompactCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T("Weekly report", 15, Ocean.Text, true)
                        T("Study ${fmtMs(weekStudy)} this week · streak ${Prefs.streak(ctx)} days", 12, Ocean.Muted)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryBtn("Download", Modifier.weight(1f)) { downloadWeeklyReport(ctx) }
                    GhostBtn("Share", Modifier.weight(1f)) { shareWeeklyReport(ctx) }
                }
            }

            SectionTitle("Sessions")
            if (studySessions.isEmpty()) EmptyState("No study sessions yet.")
            studySessions.take(30).forEach { r ->
                CompactCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.MenuBook, null, tint = Ocean.Aqua, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            T("${if (r.subject.isNotBlank()) r.subject else "Study"} · ${fmtMin(r.minutes)}", 14, Ocean.Text, true)
                            T("${SimpleDateFormat("d MMM, h:mm a", Locale.US).format(Date(r.start))} – ${clock(r.end)}${if (r.manual) " · manual" else ""}", 12, Ocean.Muted)
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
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
    val empty = values.all { it <= 0 }
    val chartH = if (empty) 56 else 116 // smaller chart when empty
    CompactCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            T(title, 15, Ocean.Text, true, Modifier.weight(1f))
            if (goalMin > 0 && period != "Day") T("— goal ${fmtMin(goalMin)}/day", 11, Ocean.Orange, true)
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height((chartH + 30).dp)) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(if (period == "Month") 3.dp else 8.dp),
                verticalAlignment = Alignment.Bottom) {
                values.forEachIndexed { i, v ->
                    val isLast = i == values.lastIndex
                    val barH = (chartH * v / maxV).toInt().coerceAtLeast(if (v > 0) 6 else 3)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom) {
                        if (period != "Month" && !empty) T(if (v > 0) fmtMs(v) else "", 10, Ocean.Muted)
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
            if (!empty && goalMin > 0 && period != "Day" && goalMs in 1..maxV) {
                val y = (chartH - (chartH * goalMs / maxV).toInt() + 16).coerceAtLeast(0)
                Box(Modifier.fillMaxWidth().offset(y = y.dp).height(2.dp)
                    .background(Ocean.Orange.copy(alpha = .85f)))
            }
        }
    }
}

@Composable fun CalendarHeatmap(selected: String?, onSelect: (String) -> Unit) {
    // GitHub-contribution style: small squares, aqua intensity grows
    // with study time that day. Tap a square to see the day below.
    val ctx = LocalContext.current
    var monthOffset by remember { mutableStateOf(0) }
    val cal = Calendar.getInstance().apply { add(Calendar.MONTH, monthOffset); set(Calendar.DAY_OF_MONTH, 1) }
    val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val firstDow = cal.get(Calendar.DAY_OF_WEEK) - 1
    val todayKey = Prefs.dayKey(System.currentTimeMillis())
    fun level(ms: Long): Float = when {
        ms <= 0 -> .08f
        ms < 30 * 60000L -> .28f
        ms < 60 * 60000L -> .48f
        ms < 120 * 60000L -> .72f
        else -> 1f
    }
    CompactCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SmallBtn("‹") { monthOffset-- }
            T(SimpleDateFormat("MMMM yyyy", Locale.US).format(cal.time), 16, Ocean.Text, true,
                Modifier.weight(1f).padding(horizontal = 8.dp))
            SmallBtn("›") { if (monthOffset < 0) monthOffset++ }
        }
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            listOf("S", "M", "T", "W", "T", "F", "S").forEach {
                Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) { T(it, 10, Ocean.Muted, true) }
            }
        }
        Spacer(Modifier.height(4.dp))
        val cells = firstDow + daysInMonth
        val rows = (cells + 6) / 7
        for (row in 0 until rows) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                for (col in 0 until 7) {
                    val day = row * 7 + col - firstDow + 1
                    if (day !in 1..daysInMonth) Box(Modifier.size(24.dp))
                    else {
                        val c = Calendar.getInstance().apply { add(Calendar.MONTH, monthOffset); set(Calendar.DAY_OF_MONTH, day) }
                        val key = Prefs.dayKey(c.timeInMillis)
                        val ms = Prefs.dailyMs(ctx, key, true)
                        val isToday = key == todayKey
                        val future = key > todayKey
                        Box(Modifier.size(24.dp).clip(RoundedCornerShape(6.dp))
                            .background(if (future) Ocean.Muted.copy(alpha = .05f)
                                        else Ocean.Aqua.copy(alpha = level(ms)))
                            .border(when { isToday -> 2.dp; selected == key -> 2.dp; else -> 1.dp },
                                when { isToday -> Ocean.Orange; selected == key -> Color.White
                                       else -> Ocean.Muted.copy(alpha = .15f) },
                                RoundedCornerShape(6.dp))
                            .clickable(enabled = !future) { onSelect(key) })
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End) {
            T("Less", 11, Ocean.Muted); Spacer(Modifier.width(6.dp))
            listOf(.08f, .28f, .48f, .72f, 1f).forEach { a ->
                Box(Modifier.size(14.dp).clip(RoundedCornerShape(4.dp)).background(Ocean.Aqua.copy(alpha = a)))
                Spacer(Modifier.width(4.dp))
            }
            T("More", 11, Ocean.Muted)
        }
    }
}

@Composable fun ManualSheet(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var minutes by remember { mutableStateOf(60) }
    var dateMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var subject by remember { mutableStateOf("") }
    Sheet("Add study time", onDone) {
        T("How long did you study?", 14, Ocean.Text, true); Spacer(Modifier.height(6.dp))
        DurationPicker(minutes, maxHours = 12) { minutes = it }
        Spacer(Modifier.height(10.dp))
        GhostBtn("Date: ${SimpleDateFormat("d MMM yyyy", Locale.US).format(Date(dateMs))}", Modifier.fillMaxWidth()) {
            val cal = Calendar.getInstance().apply { timeInMillis = dateMs }
            DatePickerDialog(ctx, { _, y, m, d ->
                dateMs = Calendar.getInstance().apply { set(y, m, d, 12, 0, 0) }.timeInMillis
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
        }
        Spacer(Modifier.height(10.dp))
        val subjects = Prefs.subjects(ctx)
        if (subjects.isNotEmpty()) {
            T("Subject (optional)", 13, Ocean.Muted, true); Spacer(Modifier.height(6.dp))
            subjects.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (name, _) -> Chip(name, subject == name, Ocean.Aqua) { subject = if (subject == name) "" else name } }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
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
    fun paint(c:Int,size:Float=40f,bold:Boolean=false)=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=c;textSize=size;isFakeBoldText=bold;typeface=android.graphics.Typeface.create("sans-serif",if(bold)android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)}
    val white=android.graphics.Color.rgb(234,244,255); val aquaC=android.graphics.Color.rgb(62,242,208)
    val mutedC=android.graphics.Color.rgb(143,176,204); val orangeC=android.graphics.Color.rgb(255,138,43)
    // theme gradient background + card
    canvas.drawRect(0f,0f,1080f,1350f,Paint().apply{shader=android.graphics.LinearGradient(0f,0f,1080f,1350f,android.graphics.Color.rgb(14,42,79),android.graphics.Color.rgb(4,8,20),android.graphics.Shader.TileMode.CLAMP)})
    canvas.drawRoundRect(42f,42f,1038f,1308f,56f,56f,Paint(Paint.ANTI_ALIAS_FLAG).apply{shader=android.graphics.LinearGradient(0f,42f,0f,1308f,android.graphics.Color.rgb(16,48,92),android.graphics.Color.rgb(8,22,48),android.graphics.Shader.TileMode.CLAMP)})
    canvas.drawRoundRect(42f,42f,1038f,1308f,56f,56f,Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE;strokeWidth=3f;color=android.graphics.Color.argb(90,62,242,208)})
    // bubbles decoration
    val bub=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=android.graphics.Color.argb(28,62,242,208)}
    listOf(Triple(930f,150f,54f),Triple(980f,250f,28f),Triple(860f,300f,18f),Triple(130f,1210f,34f)).forEach{(x,y,r)->canvas.drawCircle(x,y,r,bub)}
    // rounded logo
    try {
        val d=ctx.getDrawable(R.drawable.logo_flat)
        if(d!=null){val save=canvas.save();val path=android.graphics.Path().apply{addRoundRect(84f,84f,244f,244f,42f,42f,android.graphics.Path.Direction.CW)};canvas.clipPath(path);d.setBounds(84,84,244,244);d.draw(canvas);canvas.restoreToCount(save)}
    } catch (_: Exception) {}
    val days=(6 downTo 0).map{off->Calendar.getInstance().apply{add(Calendar.DATE,-off)}}
    val vals=days.map{Prefs.dailyMs(ctx,Prefs.dayKey(it.timeInMillis),true)}
    val weekMs=vals.sum(); val goal=Prefs.getInt(ctx,"dailyGoalMin",0)
    val top=Prefs.subjectMinutes(ctx).maxByOrNull{it.value}
    val df=SimpleDateFormat("d MMM",Locale.US)
    canvas.drawText("BlockOn",282f,158f,paint(white,76f,true))
    canvas.drawText("Weekly study report",282f,222f,paint(aquaC,46f,true))
    canvas.drawText("${df.format(days.first().time)} – ${df.format(days.last().time)} ${SimpleDateFormat("yyyy",Locale.US).format(days.last().time)}",84f,320f,paint(mutedC,40f))
    // compact stat cards: study / streak / top subject
    val stats=listOf(Triple("STUDY",fmtMs(weekMs),aquaC),Triple("STREAK","${Prefs.streak(ctx)} days",orangeC),Triple("TOP SUBJECT",top?.key?:"—",white))
    stats.forEachIndexed{i,(label,value,col)->
        val x=84f+i*312f
        canvas.drawRoundRect(x,356f,x+288f,540f,36f,36f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=android.graphics.Color.argb(120,4,16,38)})
        canvas.drawRoundRect(x,356f,x+288f,540f,36f,36f,Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE;strokeWidth=2f;color=android.graphics.Color.argb(70,143,176,204)})
        val lp=paint(mutedC,30f,true); canvas.drawText(label,x+144f-lp.measureText(label)/2,410f,lp)
        var vs=54f; val vp=paint(col,vs,true); while(vp.measureText(value)>252f&&vs>30f){vs-=4f;vp.textSize=vs}
        canvas.drawText(value,x+144f-vp.measureText(value)/2,492f,vp)
    }
    if(goal>0){val g="Daily goal ${fmtMin(goal)}  ·  Week goal ${fmtMin(goal*7)}";val gp=paint(mutedC,36f);canvas.drawText(g,540f-gp.measureText(g)/2,606f,gp)}
    // chart filling middle
    val baseY=1088f; val chartTop=if(goal>0)690f else 650f; val chartH=baseY-chartTop
    val maxV=maxOf(vals.maxOrNull()?:0L,goal*60000L,3600000L)
    // gridlines
    val grid=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=android.graphics.Color.argb(45,143,176,204);strokeWidth=2f}
    for(k in 0..3){val y=baseY-chartH*k/3f;canvas.drawLine(84f,y,996f,y,grid)}
    if(goal>0){val gy=baseY-chartH*(goal*60000L)/maxV;canvas.drawRoundRect(84f,gy-3f,996f,gy+3f,3f,3f,paint(orangeC));canvas.drawText("goal",84f,gy-18f,paint(orangeC,32f,true))}
    vals.forEachIndexed{i,v->
        val x=96f+i*128f; val h=(chartH*v/maxV).coerceAtLeast(if(v>0)26f else 10f)
        val barPaint=Paint(Paint.ANTI_ALIAS_FLAG).apply{shader=android.graphics.LinearGradient(0f,baseY-h,0f,baseY,if(i==6)orangeC else aquaC,if(i==6)android.graphics.Color.rgb(255,92,108) else android.graphics.Color.rgb(30,160,190),android.graphics.Shader.TileMode.CLAMP)}
        canvas.drawRoundRect(x,baseY-h,x+88f,baseY,26f,26f,barPaint)
        val label=if(v>0)fmtMs(v) else "0"
        var ls=32f;val lp=paint(if(i==6)orangeC else white,ls,true);while(lp.measureText(label)>118f&&ls>22f){ls-=2f;lp.textSize=ls}
        canvas.drawText(label,x+44f-lp.measureText(label)/2,baseY-h-18f,lp)
        val day=SimpleDateFormat("EEE",Locale.US).format(days[i].time);val dp=paint(if(i==6)orangeC else mutedC,38f,i==6)
        canvas.drawText(day,x+44f-dp.measureText(day)/2,baseY+56f,dp)
    }
    canvas.drawLine(84f,1184f,996f,1184f,grid)
    canvas.drawText("BlockOn by Miskatul Miskat",84f,1248f,paint(mutedC,38f))
    val site="blockon.pages.dev";val sp=paint(aquaC,40f,true);canvas.drawText(site,996f-sp.measureText(site),1248f,sp)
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
