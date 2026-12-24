package com.miskatul.blockon

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import com.miskatul.blockon.ui.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.sin

/* ---------------- Compact bag row (local: equal slots, no stray bar) ---------------- */

/**
 * Phone + up to 4 bag apps / dashed "+" slots, every slot exactly the same
 * size, spread edge to edge with no trailing empty space and no Edit button
 * taking room in the row (editing is the "Edit" text in the card header, or
 * tapping any slot when [launch] is false).
 */
@Composable private fun CompactBagRow(launch: Boolean, slot: Int = 46, onEdit: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val bag = Prefs.bag(ctx).toList()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(slot.dp).clip(RoundedCornerShape(14.dp))
            .clickable {
                if (launch) try { ctx.startActivity(Intent(Intent.ACTION_DIAL)) } catch (_: Exception) {}
                else onEdit?.invoke()
            }, contentAlignment = Alignment.Center) {
            DialerIcon(Modifier.size(slot.dp))
        }
        bag.forEach { pkg ->
            Box(Modifier.size(slot.dp).clip(RoundedCornerShape(14.dp)).background(Ocean.Bg)
                .clickable {
                    if (launch) ctx.packageManager.getLaunchIntentForPackage(pkg)?.let { ctx.startActivity(it) }
                    else onEdit?.invoke()
                }, contentAlignment = Alignment.Center) { AppIcon(pkg, slot) }
        }
        repeat((4 - bag.size).coerceAtLeast(0)) {
            Box(Modifier.size(slot.dp).clip(RoundedCornerShape(14.dp))
                .drawBehind {
                    drawRoundRect(Ocean.Muted.copy(alpha = .55f), Offset(1f, 1f),
                        Size(size.width - 2f, size.height - 2f), CornerRadius(14.dp.toPx()),
                        style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f))))
                }
                .clickable { onEdit?.invoke() }, contentAlignment = Alignment.Center) {
                T("+", 22, Ocean.Aqua, true)
            }
        }
    }
}

@Composable private fun BagCard(launch: Boolean, slot: Int = 46, onEdit: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ocean.Card)
        .border(1.dp, Ocean.Muted.copy(alpha = .18f), RoundedCornerShape(20.dp))
        .padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("Your bag", 13, Ocean.Text, true)
            Spacer(Modifier.width(8.dp))
            T("Phone + ${Prefs.bag(ctx).size}/4 · always allowed", 12, Ocean.Muted)
            if (onEdit != null) {
                Spacer(Modifier.weight(1f))
                T("Edit", 13, Ocean.Aqua, true, Modifier.clickable { onEdit() }.padding(start = 8.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
        CompactBagRow(launch, slot, onEdit)
    }
}

/* ---------------- Dive (Home): one compact page, no scroll ---------------- */

@Composable fun DiveTab(refresh: Int, onPage: (String) -> Unit, onTab: (String) -> Unit, onSession: () -> Unit) {
    val ctx = LocalContext.current
    var mode by remember { mutableStateOf(Prefs.getStr(ctx, "diveMode", "Timer")) }
    var minutes by remember { mutableStateOf(Prefs.getInt(ctx, "focusMinutes", 25).coerceIn(1, 720)) }
    var showPicker by remember { mutableStateOf(false) }
    var showBag by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    fun startDive() {
        Prefs.setInt(ctx, "focusMinutes", minutes)
        Prefs.setStr(ctx, "diveMode", "Timer")
        Prefs.setBool(ctx, "diveStrict", true)
        // always strict: locked until the dive ends
        Prefs.startSession(ctx, minutes, false, "", true, false)
        onSession()
    }
    Column(Modifier.fillMaxSize()) {
        Header("BlockOn", onPage, heart = true)
        Spacer(Modifier.height(14.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SegSmall(listOf("Timer", "Pomodoro"), mode, Modifier.width(264.dp)) {
                mode = it; Prefs.setStr(ctx, "diveMode", it)
            }
        }
        if (Perms.count(ctx) < 6) {
            Spacer(Modifier.height(8.dp))
            T("Permissions ${Perms.count(ctx)}/6 ready — tap to fix", 12, Ocean.Danger, true,
                Modifier.align(Alignment.CenterHorizontally).clickable { onPage("Settings") })
        }
        if (mode == "Pomodoro") {
            PomodoroSection(study = false, subject = "", onSession = onSession,
                modifier = Modifier.weight(1f).padding(horizontal = 18.dp), fillHeight = true)
        } else {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val dialSize = (maxHeight - 188.dp).coerceIn(168.dp, 252.dp)
                    .coerceAtMost(maxWidth - 24.dp)
                Column(Modifier.fillMaxSize().padding(horizontal = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.weight(1f))
                    Box(contentAlignment = Alignment.Center) {
                        // Strong water backdrop inside the porthole so the
                        // level is clearly visible behind the dial face.
                        Canvas(Modifier.size((dialSize - 58.dp).coerceAtLeast(80.dp)).clip(CircleShape)) {
                            val level = (minutes / 180f).coerceIn(0.18f, 0.92f)
                            val top = size.height * (1f - level)
                            val water = Path().apply {
                                moveTo(0f, size.height)
                                var x = 0f
                                while (x <= size.width + 8f) {
                                    lineTo(x, top + 5.dp.toPx() * sin(x / 34.dp.toPx()).toFloat())
                                    x += 8f
                                }
                                lineTo(size.width, size.height); close()
                            }
                            drawPath(water, Brush.verticalGradient(
                                listOf(Ocean.Aqua.copy(alpha = .62f), Ocean.Aqua.copy(alpha = .24f)),
                                startY = top, endY = size.height))
                            for (i in 0 until 7) {
                                val bx = size.width * (0.16f + (i * 13 % 68) / 100f)
                                val by = top + (size.height - top) * (0.3f + (i * 17 % 55) / 100f)
                                if (by < size.height - 6f)
                                    drawCircle(Color.White.copy(alpha = .45f), 2.5f + i % 3 * 1.6f,
                                        Offset(bx, by), style = Stroke(1.4f))
                            }
                        }
                        DepthDial(minutes, { minutes = it }, { showPicker = true },
                            modifier = Modifier.size(dialSize), maxMinutes = 720,
                            haptics = Prefs.getBool(ctx, "haptics", true),
                            animate = true)
                    }
                    Spacer(Modifier.height(8.dp))
                    // One ends/locked line only.
                    T("Ends at ${clock(System.currentTimeMillis() + minutes * 60000L)} · locked until then",
                        14, Ocean.Muted)
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(25 to "25 min", 45 to "45 min", 60 to "1 hour", 120 to "2 hours", 180 to "3 hours")
                            .forEach { (m, label) ->
                                Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                                    .background(if (minutes == m) Ocean.Aqua.copy(alpha = .18f) else Ocean.Card)
                                    .border(1.dp, if (minutes == m) Ocean.Aqua else Ocean.Muted.copy(alpha = .25f), RoundedCornerShape(14.dp))
                                    .clickable { minutes = m }.padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center) {
                                    T(label, 12, if (minutes == m) Ocean.Aqua else Ocean.Text, minutes == m)
                                }
                            }
                    }
                    Spacer(Modifier.height(12.dp))
                    BagCard(launch = false) { showBag = true }
                    Spacer(Modifier.weight(1f))
                }
            }
            Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 14.dp)) {
                HoldButton("HOLD TO DIVE", 1) { confirm = true }
            }
        }
    }
    if (showPicker) HourMinutePicker("Set dive time", minutes, maxMinutes = 720,
        onDismiss = { showPicker = false }) { minutes = it }
    if (showBag) Sheet("Your bag", { showBag = false }) { BagEditor { showBag = false } }
    if (confirm) StrictConfirm(minutes, "dive", onCancel = { confirm = false }) {
        confirm = false; startDive()
    }
}

@Composable fun StrictConfirm(minutes: Int, what: String, onCancel: () -> Unit, onStart: () -> Unit) {
    AlertDialog(onDismissRequest = onCancel, containerColor = Ocean.Card,
        title = { T("Start $what?", 20, Ocean.Text, true) },
        text = {
            T("Locked until ${clock(System.currentTimeMillis() + minutes * 60000L)}. " +
                "No pause and no early end. Calls and bag apps always work.", 15, Ocean.Muted)
        },
        confirmButton = { PrimaryBtn("Start $what") { onStart() } },
        dismissButton = { GhostBtn("Cancel") { onCancel() } })
}

/* ---------------- Pomodoro (shared by Dive and Study) ---------------- */

/**
 * Focus + Break scroll wheels, Cycle 2/4/6/8 + custom (same-size chips,
 * custom count on a wheel), one small long-break line, one ends line, and
 * the HOLD button. Always strict. No +/- steppers.
 */
@Composable fun PomodoroSection(study: Boolean, subject: String, onSession: () -> Unit,
                             modifier: Modifier = Modifier, fillHeight: Boolean = false) {
    val ctx = LocalContext.current
    var focus by remember { mutableStateOf(Prefs.getInt(ctx, "pomoFocus", 25).coerceIn(5, 240)) }
    var breakMin by remember { mutableStateOf(Prefs.getInt(ctx, "pomoShort", 5).coerceIn(1, 60)) }
    var longMin by remember { mutableStateOf(Prefs.getInt(ctx, "pomoLong", 15).coerceIn(1, 120)) }
    var cycles by remember { mutableStateOf(Prefs.getInt(ctx, "pomoCycles", 4).coerceIn(1, 24)) }
    var customCycle by remember { mutableStateOf(cycles !in listOf(2, 4, 6, 8)) }
    var showLong by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    val longEvery = Prefs.getInt(ctx, "pomoLongEvery", 4).coerceAtLeast(1)
    val totalFocus = focus * cycles
    val totalElapsed = totalFocus + (1 until cycles).sumOf { i -> if (i % longEvery == 0) longMin else breakMin }
    fun start() {
        Prefs.setInt(ctx, "pomoFocus", focus); Prefs.setInt(ctx, "pomoShort", breakMin)
        Prefs.setInt(ctx, "pomoLong", longMin); Prefs.setInt(ctx, "pomoCycles", cycles)
        Prefs.setStr(ctx, if (study) "studyTimerMode" else "diveMode", "Pomodoro")
        Prefs.startSession(ctx, focus, study, if (study) subject else "", true, true)
        onSession()
    }
    Column(modifier.fillMaxWidth()) {
        if (fillHeight) Spacer(Modifier.weight(1f)) else Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                T("Focus", 15, Ocean.Aqua, true); Spacer(Modifier.height(4.dp))
                DurationWheel(hours = focus / 60, minutes = focus % 60, maxHours = 4,
                    onChange = { h, m -> focus = (h * 60 + m).coerceIn(5, 240) },
                    modifier = Modifier.width(152.dp))
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                T("Break", 15, Ocean.Orange, true); Spacer(Modifier.height(4.dp))
                DurationWheel(hours = breakMin / 60, minutes = breakMin % 60, maxHours = 1,
                    onChange = { h, m -> breakMin = (h * 60 + m).coerceIn(1, 60) },
                    modifier = Modifier.width(152.dp))
            }
        }
        if (fillHeight) Spacer(Modifier.weight(1f)) else Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            T("Cycles", 14, Ocean.Text, true)
            listOf(2, 4, 6, 8).forEach { n ->
                Box(Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                    .background(if (!customCycle && cycles == n) Ocean.Aqua else Ocean.Card)
                    .border(1.dp, if (!customCycle && cycles == n) Ocean.Aqua else Ocean.Muted.copy(alpha = .3f), RoundedCornerShape(999.dp))
                    .clickable { cycles = n; customCycle = false }.padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center) {
                    T("$n", 14, if (!customCycle && cycles == n) Color(0xFF10131A) else Ocean.Text, !customCycle && cycles == n)
                }
            }
            // Custom chip is exactly the same size as 2/4/6/8.
            Box(Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                .background(if (customCycle) Ocean.Aqua else Ocean.Card)
                .border(1.dp, if (customCycle) Ocean.Aqua else Ocean.Muted.copy(alpha = .3f), RoundedCornerShape(999.dp))
                .clickable { customCycle = true }.padding(vertical = 8.dp),
                contentAlignment = Alignment.Center) {
                T("Custom", 11, if (customCycle) Color(0xFF10131A) else Ocean.Text, customCycle)
            }
        }
        if (customCycle) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center) {
                WheelPicker(values = (1..24).map { "$it" }, selectedIndex = cycles - 1,
                    onSelect = { cycles = it + 1 },
                    modifier = Modifier.width(110.dp).height(76.dp))
                Spacer(Modifier.width(10.dp))
                T("cycles", 14, Ocean.Muted, true)
            }
        }
        if (fillHeight) Spacer(Modifier.weight(1f)) else Spacer(Modifier.height(14.dp))
        // Long break: one small line, tap to edit.
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ocean.Card)
            .border(1.dp, Ocean.Muted.copy(alpha = .18f), RoundedCornerShape(16.dp))
            .clickable { showLong = true }.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            T("Long break · after every $longEvery cycles", 13, Ocean.Text, true, Modifier.weight(1f))
            T(fmtMin(longMin), 15, Ocean.Aqua, true)
            T("  ›", 15, Ocean.Muted, true)
        }
        Spacer(Modifier.height(10.dp))
        // One ends line only (total focus folded into it).
        T("Total focus ${fmtMin(totalFocus)} · ends ${clock(System.currentTimeMillis() + totalElapsed * 60000L)}",
            13, Ocean.Muted, modifier = Modifier.align(Alignment.CenterHorizontally))
        if (fillHeight) Spacer(Modifier.weight(1f)) else Spacer(Modifier.height(14.dp))
        HoldButton(if (study) "HOLD TO STUDY" else "HOLD TO DIVE", 1) { confirm = true }
        Spacer(Modifier.height(14.dp))
    }
    if (showLong) HourMinutePicker("Long break", longMin, maxMinutes = 120,
        onDismiss = { showLong = false }) { longMin = it; Prefs.setInt(ctx, "pomoLong", it) }
    if (confirm) StrictConfirm(totalElapsed, if (study) "study" else "dive",
        onCancel = { confirm = false }) { confirm = false; start() }
}

/* ---------------- Study: one page, no scroll, one start button ---------------- */

private fun examDaysLeft(examMs: Long): Int {
    fun dayStart(ms: Long) = Calendar.getInstance().apply {
        timeInMillis = ms; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    return ((dayStart(examMs) - dayStart(System.currentTimeMillis())) / 86400000L).toInt()
}

@Composable fun StudyTab(refresh: Int, onPage: (String) -> Unit, onTab: (String) -> Unit, onSession: () -> Unit) {
    val ctx = LocalContext.current
    var subject by remember { mutableStateOf(Prefs.getStr(ctx, "diveSubject")) }
    var subjects by remember { mutableStateOf(Prefs.subjects(ctx)) }
    var showSubject by remember { mutableStateOf(false) }
    var showExam by remember { mutableStateOf(false) }
    var examName by remember { mutableStateOf(Prefs.getStr(ctx, "examName", "Exam").ifBlank { "Exam" }) }
    var examMs by remember { mutableStateOf(Prefs.study(ctx).getLong("examDateMs", 0)) }
    var mode by remember {
        mutableStateOf(if (Prefs.getStr(ctx, "studyTimerMode") == "Pomodoro") "Pomodoro" else "Stopwatch")
    }
    val streak = Prefs.streak(ctx)
    val todayMs = Prefs.dailyMs(ctx, Prefs.dayKey(System.currentTimeMillis()), true)
    val goalMin = Prefs.getInt(ctx, "dailyGoalMin", 0)
    Column(Modifier.fillMaxSize()) {
        Header("Study", onPage)
        Column(Modifier.weight(1f).padding(horizontal = 18.dp)) {
            // Stopwatch/Pomodoro switch left, streak top-right (where the
            // bell sits in the header above it).
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                SegSmall(listOf("Stopwatch", "Pomodoro"), mode, Modifier.width(228.dp)) {
                    mode = it; Prefs.setStr(ctx, "studyTimerMode", it)
                }
                Spacer(Modifier.weight(1f))
                Row(Modifier.clip(RoundedCornerShape(999.dp)).background(Ocean.Card)
                    .border(1.dp, Ocean.Muted.copy(alpha = .25f), RoundedCornerShape(999.dp))
                    .clickable { onTab("Stats") }.padding(horizontal = 11.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    T("🔥", 13)
                    Spacer(Modifier.width(4.dp))
                    T("$streak ${if (streak == 1) "day" else "days"}", 13, Ocean.Aqua, true)
                }
            }
            Spacer(Modifier.height(12.dp))
            // Exam + today in one compact card; tap to edit the exam.
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ocean.Card)
                .border(1.dp, Ocean.Muted.copy(alpha = .18f), RoundedCornerShape(20.dp))
                .clickable { showExam = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1.35f)) {
                    T(examName, 20, Ocean.Text, true)
                    T(if (examMs <= 0) "Tap to set exam date"
                      else SimpleDateFormat("d MMMM yyyy", Locale.US).format(Date(examMs)),
                        12, Ocean.Muted)
                }
                if (examMs > 0) {
                    val days = examDaysLeft(examMs)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        T(when { days < 0 -> "0"; else -> "$days" }, 30, Ocean.Orange, true)
                        T(when { days < 0 -> "passed"; days == 0 -> "today"; days == 1 -> "day left"; else -> "days left" },
                            11, Ocean.Muted)
                    }
                    Spacer(Modifier.width(14.dp))
                }
                Box(Modifier.width(1.dp).height(44.dp).background(Ocean.Muted.copy(alpha = .22f)))
                Spacer(Modifier.width(14.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    T(fmtMs(todayMs), 24, Ocean.Aqua, true)
                    T(if (goalMin > 0) "today · goal ${fmtMin(goalMin)}" else "today", 11, Ocean.Muted)
                }
            }
            Spacer(Modifier.height(12.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Chip("No subject", subject.isBlank()) { subject = ""; Prefs.setStr(ctx, "diveSubject", "") } }
                items(subjects) { (name, colorIdx) ->
                    val colors = listOf(Ocean.Orange, Ocean.Aqua, Ocean.Danger, Color(0xFF9B8CFF), Color(0xFFFFD166))
                    Chip(name, subject == name, colors[colorIdx % colors.size]) {
                        subject = name; Prefs.setStr(ctx, "diveSubject", name)
                    }
                }
                item { Chip("+ Subject", false, Ocean.Aqua) { showSubject = true } }
            }
            if (mode == "Pomodoro") {
                // The HOLD inside is the only start button on this page.
                PomodoroSection(study = true, subject = subject, onSession = onSession,
                    modifier = Modifier.weight(1f), fillHeight = true)
            } else {
                // Study only, no focus lock: the flip table timer records
                // the study time when stopped. One start button.
                Column(Modifier.weight(1f).fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.weight(1f))
                    T("00:00:00", 56, Ocean.Text, true)
                    Spacer(Modifier.height(6.dp))
                    T(if (subject.isBlank()) "Table timer · saved when you stop"
                      else "$subject · table timer · saved when you stop", 13, Ocean.Muted)
                    Spacer(Modifier.weight(1f))
                    PrimaryBtn("START STUDY", Modifier.fillMaxWidth()) {
                        ctx.startActivity(Intent(ctx, com.miskatul.blockon.ui.TableTimerActivity::class.java)
                            .putExtra("mode", "study").putExtra("subject", subject))
                    }
                    Spacer(Modifier.height(14.dp))
                }
            }
        }
    }
    if (showExam) {
        var name by remember { mutableStateOf(examName) }
        var dateMs by remember { mutableStateOf(examMs) }
        Sheet("Exam", { showExam = false }) {
            TextFieldOcean("Exam name", name) { name = it }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Exam date", 15, Ocean.Text, true)
                    T(if (dateMs <= 0) "No date set"
                      else SimpleDateFormat("EEEE, d MMMM yyyy", Locale.US).format(Date(dateMs)), 13, Ocean.Muted)
                }
                GhostBtn(if (dateMs <= 0) "Pick date" else "Change") {
                    val cal = Calendar.getInstance(); if (dateMs > 0) cal.timeInMillis = dateMs
                    DatePickerDialog(ctx, { _, y, m, d ->
                        dateMs = Calendar.getInstance().apply { set(y, m, d, 9, 0, 0) }.timeInMillis
                    }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
                }
            }
            if (dateMs > 0) {
                Spacer(Modifier.height(10.dp))
                GhostBtn("Remove date", color = Ocean.Danger) { dateMs = 0 }
            }
            Spacer(Modifier.height(16.dp))
            PrimaryBtn("Save exam", Modifier.fillMaxWidth()) {
                examName = name.trim().ifBlank { "Exam" }
                Prefs.setStr(ctx, "examName", examName)
                examMs = dateMs
                if (dateMs > 0) Prefs.study(ctx).edit().putLong("examDateMs", dateMs).apply()
                else Prefs.study(ctx).edit().remove("examDateMs").apply()
                showExam = false
            }
        }
    }
    if (showSubject) {
        var name by remember { mutableStateOf("") }
        var colorIdx by remember { mutableStateOf(0) }
        Sheet("New subject", { showSubject = false }) {
            TextFieldOcean("Subject name", name) { name = it }
            Spacer(Modifier.height(10.dp)); T("Colour", 14, Ocean.Muted, true)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                listOf(Ocean.Orange, Ocean.Aqua, Ocean.Danger, Color(0xFF9B8CFF), Color(0xFFFFD166)).forEachIndexed { i, c ->
                    Box(Modifier.size(40.dp).clip(CircleShape).background(c)
                        .border(if (colorIdx == i) 3.dp else 0.dp, Color.White, CircleShape).clickable { colorIdx = i })
                }
            }
            Spacer(Modifier.height(14.dp))
            PrimaryBtn("Add subject", Modifier.fillMaxWidth()) {
                if (name.isNotBlank()) {
                    subjects = (subjects + (name.trim() to colorIdx)).toMutableList()
                    Prefs.setSubjects(ctx, subjects); subject = name.trim()
                    Prefs.setStr(ctx, "diveSubject", subject)
                }
                showSubject = false
            }
        }
    }
}

/* ---------------- Study segment while locked ---------------- */

/**
 * A study segment started from the session screen during a focus dive.
 * Stored in prefs so it survives process death; recorded through the
 * existing Data APIs (daily total, history, subject minutes, streak).
 * The segment never runs past the session end it was started in.
 */
private fun recordLockedStudy(ctx: Context): Int {
    val start = Prefs.getLong(ctx, "lockedStudyStartMs")
    if (start <= 0) return 0
    val subject = Prefs.getStr(ctx, "lockedStudySubject")
    val cap = Prefs.getLong(ctx, "lockedStudySessionEndMs")
    val end = if (cap > start) minOf(System.currentTimeMillis(), cap) else System.currentTimeMillis()
    Prefs.setLong(ctx, "lockedStudyStartMs", 0)
    Prefs.setLong(ctx, "lockedStudySessionEndMs", 0)
    Prefs.setStr(ctx, "lockedStudySubject", "")
    if (end <= start) return 0
    Prefs.addDaily(ctx, start, end, true)
    val minutes = ((end - start) / 60000).toInt()
    if (minutes > 0) {
        Prefs.addHistory(ctx, SessionRec(start, end, minutes, "Study", subject))
        if (subject.isNotBlank()) Prefs.addSubjectMinutes(ctx, subject, minutes)
        Prefs.bumpStreak(ctx)
    }
    return minutes
}

private fun startLockedStudy(ctx: Context, subject: String) {
    recordLockedStudy(ctx) // close any previous segment first
    Prefs.setLong(ctx, "lockedStudyStartMs", System.currentTimeMillis())
    Prefs.setLong(ctx, "lockedStudySessionEndMs", Prefs.sessionEnd(ctx))
    Prefs.setStr(ctx, "lockedStudySubject", subject)
    Prefs.setStr(ctx, "diveSubject", subject)
}

/* ---------------- Session (always strict) ---------------- */

@Composable fun SessionScreen(refresh: Int, onDone: () -> Unit, onSupport: () -> Unit = onDone) {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(500); now = System.currentTimeMillis() } }
    // mounted after the session already ended elsewhere: record any open
    // study segment, then go back Home
    LaunchedEffect(Unit) {
        if (Prefs.sessionEnd(ctx) == 0L) { recordLockedStudy(ctx); onDone() }
    }
    val end = Prefs.sessionEnd(ctx)
    val studyMode = Prefs.getBool(ctx, "sessionStudy")
    val pomodoro = Prefs.getBool(ctx, "sessionPomodoro")
    val onBreak = Prefs.getBool(ctx, "pomoBreak") || Prefs.getBool(ctx, "pomodoroBreak")
    var subject by remember { mutableStateOf(Prefs.getStr(ctx, "sessionSubject")) }
    val planned = Prefs.getInt(ctx, "sessionMinutes", 25)
    val start = Prefs.getLong(ctx, "sessionStartMs")
    val leftMs = end - now
    val elapsedFrac = if (planned > 0 && start > 0)
        ((now - start).toFloat() / (planned * 60000f)).coerceIn(0f, 1f) else 0f
    var studyTick by remember { mutableStateOf(0) }
    val lockedStudyStart = remember(studyTick) { Prefs.getLong(ctx, "lockedStudyStartMs") }
    val lockedStudySubject = remember(studyTick) { Prefs.getStr(ctx, "lockedStudySubject") }
    var showStudySheet by remember { mutableStateOf(false) }
    var finished by remember { mutableStateOf<Int?>(null) }
    var finishedStudy by remember { mutableStateOf(0) }
    LaunchedEffect(end > 0 && leftMs <= 0) {
        if (end > 0 && leftMs <= 0 && finished == null) {
            if (!pomodoro) {
                finishedStudy = recordLockedStudy(ctx)
                finished = Prefs.finishSession(ctx, true)
            } else {
                // FocusService rolls cycles/breaks and finishes the last one;
                // give it a moment, then show the completed total focus.
                delay(2000)
                if (Prefs.sessionEnd(ctx) == 0L) {
                    finishedStudy = recordLockedStudy(ctx)
                    finished = Prefs.getInt(ctx, "pomoFocus", planned) * Prefs.getInt(ctx, "pomoCycles", 4)
                } else if (Prefs.sessionEnd(ctx) <= System.currentTimeMillis()) {
                    finishedStudy = recordLockedStudy(ctx)
                    finished = Prefs.finishSession(ctx, true)
                }
            }
        }
    }
    if (finished != null) {
        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            LogoImage(88); Spacer(Modifier.height(16.dp))
            T("Congratulations!", 30, Ocean.Text, true)
            Spacer(Modifier.height(6.dp))
            T("${finished} min added${if (subject.isNotBlank()) " to $subject" else ""}.", 16, Ocean.Aqua)
            if (finishedStudy > 0)
                T("Study: $finishedStudy min${if (lockedStudySubject.isNotBlank()) " · $lockedStudySubject" else ""}",
                    15, Ocean.Aqua)
            T("Streak: ${Prefs.streak(ctx)} ${if (Prefs.streak(ctx) == 1) "day" else "days"}", 15, Ocean.Muted)
            val hours = (Prefs.totalStudyMs(ctx) / 3600000).toInt()
            val unlock = listOf(1, 5, 10, 25, 50, 100).lastOrNull { hours >= it }
            if (unlock != null) T("Ocean creature unlocked at $unlock study hours 🐠", 15, Ocean.Aqua)
            Spacer(Modifier.weight(1f))
            PrimaryBtn("Done", Modifier.fillMaxWidth()) { onDone() }
            Spacer(Modifier.height(10.dp))
            GhostBtn("Share", Modifier.fillMaxWidth()) {
                shareText(ctx, "I just finished a ${finished} min ${if (studyMode) "study" else "focus"} dive with BlockOn — Break your addiction. blockon.pages.dev")
            }
            val lastSupport = Prefs.getLong(ctx, "supportCardAt")
            if (System.currentTimeMillis() - lastSupport > 7 * 86400000L) {
                Spacer(Modifier.height(16.dp))
                OceanCard {
                    T("BlockOn is free. A small support keeps it free ❤️", 14, Ocean.Muted)
                    Row { GhostBtn("Support") { Prefs.setLong(ctx, "supportCardAt", System.currentTimeMillis()); onSupport() }
                        Spacer(Modifier.width(10.dp)); GhostBtn("Dismiss") { Prefs.setLong(ctx, "supportCardAt", System.currentTimeMillis()) } }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            LogoImage(30); Spacer(Modifier.width(9.dp))
            T(when {
                onBreak -> "Break time"
                studyMode -> "Study dive"
                else -> "Focus dive"
            }, 15, Ocean.Aqua, true)
            Spacer(Modifier.weight(1f))
            if (pomodoro) T("Cycle ${Prefs.getInt(ctx, "pomoCycle", 1)} of ${Prefs.getInt(ctx, "pomoCycles", 4)}",
                13, Ocean.Muted, true)
        }
        Spacer(Modifier.weight(1f))
        // tapping the big time also opens the flip table timer
        val s = (leftMs.coerceAtLeast(0)) / 1000
        Box(Modifier.clickable(remember { MutableInteractionSource() }, null) {
            ctx.startActivity(Intent(ctx, com.miskatul.blockon.ui.TableTimerActivity::class.java)
                .putExtra("mode", if (pomodoro) "pomodoro" else "focus")
                .putExtra("subject", if (lockedStudyStart > 0) lockedStudySubject else subject))
        }) {
            T(String.format(Locale.US, "%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60), 62, Ocean.Text, true)
        }
        Spacer(Modifier.height(8.dp))
        T("Locked until ${clock(end)}", 16, Ocean.Orange, true)
        // Small study line while a study segment / study session runs.
        when {
            lockedStudyStart > 0 -> {
                val es = ((now - lockedStudyStart).coerceAtLeast(0)) / 1000
                T("Studying${if (lockedStudySubject.isNotBlank()) " $lockedStudySubject" else ""} · " +
                    String.format(Locale.US, "%02d:%02d", es / 60, es % 60),
                    13, Ocean.Aqua, true, Modifier.padding(top = 5.dp))
            }
            studyMode && subject.isNotBlank() ->
                T("Studying $subject", 13, Ocean.Aqua, true, Modifier.padding(top = 5.dp))
        }
        Spacer(Modifier.height(18.dp))
        // Clean progress bar: track + fill only, no end dot.
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(99.dp)).background(Ocean.Card)) {
            Box(Modifier.fillMaxWidth(elapsedFrac).fillMaxHeight()
                .clip(RoundedCornerShape(99.dp)).background(Ocean.Aqua))
        }
        Spacer(Modifier.weight(1f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            PrimaryBtn(
                when {
                    lockedStudyStart > 0 && lockedStudySubject.isNotBlank() -> "Studying · $lockedStudySubject"
                    lockedStudyStart > 0 -> "Studying"
                    studyMode && subject.isNotBlank() -> "Study · $subject"
                    else -> "Study"
                }, Modifier.weight(1f)) { showStudySheet = true }
            GhostBtn("Table timer", Modifier.weight(1f)) {
                ctx.startActivity(Intent(ctx, com.miskatul.blockon.ui.TableTimerActivity::class.java)
                    .putExtra("mode", if (pomodoro) "pomodoro" else "focus")
                    .putExtra("subject", if (lockedStudyStart > 0) lockedStudySubject else subject))
            }
        }
        Spacer(Modifier.height(12.dp))
        BagCard(launch = true, slot = 42)
    }
    if (showStudySheet) {
        val subjects = Prefs.subjects(ctx)
        Sheet("Study", { showStudySheet = false }) {
            if (lockedStudyStart > 0) {
                val es = ((System.currentTimeMillis() - lockedStudyStart).coerceAtLeast(0)) / 1000
                T("Studying${if (lockedStudySubject.isNotBlank()) " $lockedStudySubject" else ""} · " +
                    String.format(Locale.US, "%02d:%02d", es / 60, es % 60), 15, Ocean.Aqua, true)
                Spacer(Modifier.height(12.dp))
                PrimaryBtn("Stop study", Modifier.fillMaxWidth()) {
                    recordLockedStudy(ctx); studyTick++; showStudySheet = false
                }
                Spacer(Modifier.height(14.dp))
                T("Or switch subject", 13, Ocean.Muted, true)
                Spacer(Modifier.height(8.dp))
            } else {
                T("Pick a subject to start studying while locked", 14, Ocean.Muted)
                Spacer(Modifier.height(12.dp))
            }
            // Subject select: tapping one starts the study segment at once.
            // In a study session the whole session is already recorded as
            // study, so selecting only retags the session subject.
            fun pick(name: String) {
                if (studyMode) {
                    subject = name
                    Prefs.setStr(ctx, "sessionSubject", name)
                    Prefs.setStr(ctx, "diveSubject", name)
                } else {
                    startLockedStudy(ctx, name)
                    studyTick++
                }
                showStudySheet = false
            }
            val all = listOf("" to 1) + subjects
            all.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (name, colorIdx) ->
                        val colors = listOf(Ocean.Orange, Ocean.Aqua, Ocean.Danger, Color(0xFF9B8CFF), Color(0xFFFFD166))
                        Chip(if (name.isBlank()) "No subject" else name,
                            (if (studyMode) subject else lockedStudySubject) == name && (studyMode || lockedStudyStart > 0),
                            colors[colorIdx % colors.size]) { pick(name) }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            if (subjects.isEmpty())
                T("No subjects yet — add them on the Study tab.", 13, Ocean.Muted)
        }
    }
}

fun shareText(ctx: android.content.Context, text: String) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    ctx.startActivity(Intent.createChooser(i, "Share"))
}
