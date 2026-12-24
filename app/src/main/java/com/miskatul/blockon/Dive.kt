package com.miskatul.blockon

import android.app.DatePickerDialog
import android.content.Intent
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.*
import com.miskatul.blockon.ui.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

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
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            SegSmall(listOf("Timer", "Pomodoro"), mode, Modifier.width(252.dp)) {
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
                val dialSize = (maxHeight - 196.dp).coerceIn(176.dp, 248.dp)
                Column(Modifier.fillMaxSize().padding(horizontal = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Spacer(Modifier.weight(1f))
                    DepthDial(minutes, { minutes = it }, { showPicker = true },
                        modifier = Modifier.size(dialSize), maxMinutes = 720,
                        haptics = Prefs.getBool(ctx, "haptics", true),
                        animate = true)
                    Spacer(Modifier.height(6.dp))
                    T("Ends at ${clock(System.currentTimeMillis() + minutes * 60000L)}", 14, Ocean.Muted)
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(25 to "25min", 45 to "45min", 60 to "1hour", 120 to "2hours", 180 to "3hours")
                            .forEach { (m, label) ->
                                Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                                    .background(if (minutes == m) Ocean.Aqua.copy(alpha = .18f) else Ocean.Card)
                                    .border(1.dp, if (minutes == m) Ocean.Aqua else Ocean.Muted.copy(alpha = .25f), RoundedCornerShape(14.dp))
                                    .clickable { minutes = m }.padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center) {
                                    T(label, 13, if (minutes == m) Ocean.Aqua else Ocean.Text, minutes == m)
                                }
                            }
                    }
                    Spacer(Modifier.height(12.dp))
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ocean.Card)
                        .border(1.dp, Ocean.Muted.copy(alpha = .18f), RoundedCornerShape(20.dp))
                        .padding(horizontal = 14.dp, vertical = 10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            T("Your bag", 13, Ocean.Text, true)
                            Spacer(Modifier.width(8.dp))
                            T("Phone + ${Prefs.bag(ctx).size}/4 · always allowed", 12, Ocean.Muted)
                        }
                        Spacer(Modifier.height(8.dp))
                        BagRow(launch = false) { showBag = true }
                    }
                    Spacer(Modifier.weight(1f))
                }
            }
            Column(Modifier.padding(horizontal = 18.dp).padding(bottom = 12.dp)) {
                HoldButton("HOLD TO DIVE", 1) { confirm = true }
                T("Hold to start · locked until ${clock(System.currentTimeMillis() + minutes * 60000L)}",
                    12, Ocean.Muted, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp))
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
 * Only: Focus h/m, Break h/m, Cycle 2/4/6/8 + custom, total focus,
 * long-break edit, and the HOLD button. Always strict.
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
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                T("Focus", 15, Ocean.Aqua, true); Spacer(Modifier.height(6.dp))
                HourMinuteFields(focus, maxMinutes = 240, minMinutes = 5) { focus = it }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                T("Break", 15, Ocean.Orange, true); Spacer(Modifier.height(6.dp))
                HourMinuteFields(breakMin, maxMinutes = 60, minMinutes = 1) { breakMin = it }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            T("Cycle", 15, Ocean.Text, true)
            listOf(2, 4, 6, 8).forEach { n ->
                Box(Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                    .background(if (!customCycle && cycles == n) Ocean.Aqua else Ocean.Card)
                    .border(1.dp, if (!customCycle && cycles == n) Ocean.Aqua else Ocean.Muted.copy(alpha = .3f), RoundedCornerShape(999.dp))
                    .clickable { cycles = n; customCycle = false }.padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center) {
                    T("$n", 14, if (!customCycle && cycles == n) Color(0xFF10131A) else Ocean.Text, !customCycle && cycles == n)
                }
            }
            Box(Modifier.weight(1.4f).clip(RoundedCornerShape(999.dp))
                .background(if (customCycle) Ocean.Aqua else Ocean.Card)
                .border(1.dp, if (customCycle) Ocean.Aqua else Ocean.Muted.copy(alpha = .3f), RoundedCornerShape(999.dp))
                .clickable { customCycle = true }.padding(vertical = 9.dp),
                contentAlignment = Alignment.Center) {
                T("Custom", 14, if (customCycle) Color(0xFF10131A) else Ocean.Text, customCycle)
            }
        }
        if (customCycle) {
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center) {
                SmallBtn("−", Ocean.Muted) { cycles = (cycles - 1).coerceAtLeast(1) }
                T("$cycles cycles", 16, Ocean.Text, true, Modifier.padding(horizontal = 18.dp))
                SmallBtn("+", Ocean.Aqua) { cycles = (cycles + 1).coerceAtMost(24) }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ocean.Card)
            .border(1.dp, Ocean.Muted.copy(alpha = .18f), RoundedCornerShape(18.dp))
            .clickable { showLong = true }.padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T("Long break", 15, Ocean.Text, true)
                T("After every $longEvery cycles · tap to edit", 12, Ocean.Muted)
            }
            T(fmtMin(longMin), 17, Ocean.Aqua, true)
        }
        Spacer(Modifier.height(12.dp))
        T("Total focus: ${fmtMin(totalFocus)}", 16, Ocean.Aqua, true,
            Modifier.align(Alignment.CenterHorizontally))
        T("Ends around ${clock(System.currentTimeMillis() + totalElapsed * 60000L)} with breaks",
            13, Ocean.Muted, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 3.dp))
        if (fillHeight) Spacer(Modifier.weight(1f)) else Spacer(Modifier.height(16.dp))
        HoldButton(if (study) "HOLD TO STUDY" else "HOLD TO DIVE", 1) { confirm = true }
        T("Hold to start · locked until ${clock(System.currentTimeMillis() + totalElapsed * 60000L)}",
            12, Ocean.Muted, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 6.dp, bottom = 10.dp))
    }
    if (showLong) HourMinutePicker("Long break", longMin, maxMinutes = 120,
        onDismiss = { showLong = false }) { longMin = it; Prefs.setInt(ctx, "pomoLong", it) }
    if (confirm) StrictConfirm(totalElapsed, if (study) "study" else "dive",
        onCancel = { confirm = false }) { confirm = false; start() }
}

/* ---------------- Study ---------------- */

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
    val streak = Prefs.streak(ctx)
    val todayMs = Prefs.dailyMs(ctx, Prefs.dayKey(System.currentTimeMillis()), true)
    val goalMin = Prefs.getInt(ctx, "dailyGoalMin", 0)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header("Study", onPage)
        Column(Modifier.padding(horizontal = 18.dp)) {
            // small streak
            Row(verticalAlignment = Alignment.CenterVertically) {
                T("🔥", 14)
                Spacer(Modifier.width(5.dp))
                T("$streak ${if (streak == 1) "day" else "days"} streak", 13, Ocean.Aqua, true,
                    Modifier.clickable { onTab("Stats") })
            }
            Spacer(Modifier.height(12.dp))
            // exam card: big name + days, whole card taps to edit, no buttons inside
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Ocean.Card)
                .border(1.dp, Ocean.Muted.copy(alpha = .18f), RoundedCornerShape(24.dp))
                .clickable { showExam = true }.padding(horizontal = 20.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T(examName, 30, Ocean.Text, true)
                    Spacer(Modifier.height(4.dp))
                    T(if (examMs <= 0) "Tap to set exam date"
                      else SimpleDateFormat("EEEE, d MMMM yyyy", Locale.US).format(Date(examMs)),
                        13, Ocean.Muted)
                }
                if (examMs > 0) {
                    val days = examDaysLeft(examMs)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        T(when { days < 0 -> "0"; else -> "$days" }, 44, Ocean.Orange, true)
                        T(when { days < 0 -> "passed"; days == 0 -> "today"; days == 1 -> "day left"; else -> "days left" },
                            12, Ocean.Muted)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            // today total, big
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Ocean.Card)
                .border(1.dp, Ocean.Muted.copy(alpha = .18f), RoundedCornerShape(24.dp))
                .padding(horizontal = 20.dp, vertical = 16.dp)) {
                T("Today", 14, Ocean.Aqua, true)
                T(fmtMs(todayMs), 42, Ocean.Text, true)
                if (goalMin > 0) T("Goal ${fmtMin(goalMin)}", 13, Ocean.Muted)
            }
            Spacer(Modifier.height(16.dp))
            T("Subject", 15, Ocean.Text, true)
            Spacer(Modifier.height(10.dp))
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
            Spacer(Modifier.height(18.dp))
            PrimaryBtn("START STUDY", Modifier.fillMaxWidth()) {
                ctx.startActivity(Intent(ctx, com.miskatul.blockon.ui.TableTimerActivity::class.java)
                    .putExtra("mode", "study").putExtra("subject", subject))
            }
            T(if (subject.isBlank()) "Flip table timer · time is saved when you stop"
              else "Flip table timer · $subject · saved when you stop",
                12, Ocean.Muted, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 7.dp))
            Spacer(Modifier.height(20.dp))
            T("Pomodoro", 17, Ocean.Text, true)
            PomodoroSection(study = true, subject = subject, onSession = onSession)
            Spacer(Modifier.height(18.dp))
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

/* ---------------- Session (always strict) ---------------- */

@Composable fun SessionScreen(refresh: Int, onDone: () -> Unit, onSupport: () -> Unit = onDone) {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(500); now = System.currentTimeMillis() } }
    // mounted after the session already ended elsewhere: go back Home
    LaunchedEffect(Unit) { if (Prefs.sessionEnd(ctx) == 0L) onDone() }
    val end = Prefs.sessionEnd(ctx)
    val studyMode = Prefs.getBool(ctx, "sessionStudy")
    val pomodoro = Prefs.getBool(ctx, "sessionPomodoro")
    val onBreak = Prefs.getBool(ctx, "pomoBreak") || Prefs.getBool(ctx, "pomodoroBreak")
    val subject = Prefs.getStr(ctx, "sessionSubject")
    val planned = Prefs.getInt(ctx, "sessionMinutes", 25)
    val start = Prefs.getLong(ctx, "sessionStartMs")
    val leftMs = end - now
    val elapsedFrac = if (planned > 0 && start > 0)
        ((now - start).toFloat() / (planned * 60000f)).coerceIn(0f, 1f) else 0f
    var finished by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(end > 0 && leftMs <= 0) {
        if (end > 0 && leftMs <= 0 && finished == null) {
            if (!pomodoro) { finished = Prefs.finishSession(ctx, true);  }
            else {
                // FocusService rolls cycles/breaks and finishes the last one;
                // give it a moment, then show the completed total focus.
                delay(2000)
                if (Prefs.sessionEnd(ctx) == 0L)
                    finished = Prefs.getInt(ctx, "pomoFocus", planned) * Prefs.getInt(ctx, "pomoCycles", 4)
                else if (Prefs.sessionEnd(ctx) <= System.currentTimeMillis()) {
                    finished = Prefs.finishSession(ctx, true); 
                }
            }
        }
    }
    if (finished != null) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            LogoImage(88); Spacer(Modifier.height(16.dp))
            T("Dive complete!", 30, Ocean.Text, true)
            Spacer(Modifier.height(6.dp))
            T("${finished} min added${if (subject.isNotBlank()) " to $subject" else ""}.", 16, Ocean.Aqua)
            T("Streak: ${Prefs.streak(ctx)} ${if (Prefs.streak(ctx) == 1) "day" else "days"}", 15, Ocean.Muted)
            val hours = (Prefs.totalStudyMs(ctx) / 3600000).toInt()
            val unlock = listOf(1, 5, 10, 25, 50, 100).lastOrNull { hours >= it }
            if (unlock != null) T("Ocean creature unlocked at $unlock study hours 🐠", 15, Ocean.Aqua)
            Spacer(Modifier.height(22.dp))
            PrimaryBtn("Dive again", Modifier.fillMaxWidth()) { onDone() }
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
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            LogoImage(34); Spacer(Modifier.width(9.dp))
            T("BlockOn", 22, Ocean.Text, true)
            Spacer(Modifier.weight(1f))
            if (pomodoro) T("Cycle ${Prefs.getInt(ctx, "pomoCycle", 1)} of ${Prefs.getInt(ctx, "pomoCycles", 4)}",
                13, Ocean.Muted, true)
        }
        Spacer(Modifier.weight(1f))
        T(when {
            onBreak -> "It's break time"
            subject.isNotBlank() -> subject
            studyMode -> "Study dive"
            else -> "Focus dive"
        }, 16, Ocean.Aqua, true)
        Spacer(Modifier.height(10.dp))
        // hidden tap: tapping the big time opens the flip table timer
        val s = (leftMs.coerceAtLeast(0)) / 1000
        Box(Modifier.clickable(remember { MutableInteractionSource() }, null) {
            ctx.startActivity(Intent(ctx, com.miskatul.blockon.ui.TableTimerActivity::class.java)
                .putExtra("mode", if (pomodoro) "pomodoro" else "focus")
                .putExtra("subject", subject))
        }) {
            T(String.format(Locale.US, "%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60), 58, Ocean.Text, true)
        }
        Spacer(Modifier.height(8.dp))
        T("Locked until ${clock(end)}", 16, Ocean.Orange, true)
        T("No pause, no early end. Calls and bag apps always work.", 13, Ocean.Muted)
        Spacer(Modifier.height(18.dp))
        LinearProgressIndicator(progress = { elapsedFrac },
            modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(99.dp)),
            color = Ocean.Aqua, trackColor = Ocean.Card)
        Spacer(Modifier.weight(1f))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ocean.Card)
            .border(1.dp, Ocean.Muted.copy(alpha = .18f), RoundedCornerShape(20.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)) {
            T("Your bag", 13, Ocean.Text, true)
            Spacer(Modifier.height(9.dp))
            BagRow(launch = true)
        }
        Spacer(Modifier.height(6.dp))
    }
}

fun shareText(ctx: android.content.Context, text: String) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    ctx.startActivity(Intent.createChooser(i, "Share"))
}
