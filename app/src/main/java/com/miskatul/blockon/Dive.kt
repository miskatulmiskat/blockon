package com.miskatul.blockon

import android.content.Intent
import androidx.compose.foundation.*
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
import java.util.*

@Composable fun DiveTab(refresh: Int, onPage: (String) -> Unit, onTab: (String) -> Unit, onSession: () -> Unit) =
    SessionSetupTab(false, onPage, onTab, onSession)

@Composable fun StudyTab(refresh: Int, onPage: (String) -> Unit, onTab: (String) -> Unit, onSession: () -> Unit) =
    SessionSetupTab(true, onPage, onTab, onSession)

@Composable fun SessionSetupTab(studySection: Boolean, onPage: (String) -> Unit, onTab: (String) -> Unit, onSession: () -> Unit) {
    val ctx = LocalContext.current
    val studyMode = studySection
    var mode by remember { mutableStateOf(Prefs.getStr(ctx, if (studySection) "studyTimerMode" else "diveMode", "Timer")) }
    var minutes by remember { mutableStateOf(Prefs.getInt(ctx, if (studySection) "diveMinutes" else "focusMinutes", 25).coerceIn(1, 720)) }
    var strict by remember { mutableStateOf(Prefs.getBool(ctx, if (studySection) "studyStrict" else "diveStrict")) }
    var sound by remember { mutableStateOf(Prefs.getStr(ctx, if (studySection) "studySound" else "focusSound", "Off")) }
    var subject by remember { mutableStateOf(Prefs.getStr(ctx, "diveSubject")) }
    var subjects by remember { mutableStateOf(Prefs.subjects(ctx)) }
    var showExact by remember { mutableStateOf(false) }
    var showBag by remember { mutableStateOf(false) }
    var showSubject by remember { mutableStateOf(false) }
    var showPomo by remember { mutableStateOf(false) }
    var showManual by remember { mutableStateOf(false) }
    var showGoal by remember { mutableStateOf(false) }
    var confirmStrict by remember { mutableStateOf(false) }
    val maxMin = if (strict) 240 else 720
    val bag = Prefs.bag(ctx); val phone = Apps.defaultPhone(ctx)
    val streak = Prefs.streak(ctx)
    val examMs = Prefs.study(ctx).getLong("examDateMs", 0)
    val examText = if (examMs <= 0) "Set exam date" else {
        val d = ((examMs - System.currentTimeMillis()) / 86400000).toInt()
        when { d < 0 -> "Exam passed"; d == 0 -> "Exam today"; d == 1 -> "Exam in 1 day"; else -> "Exam in $d days" }
    }
    fun startDive() {
        val mins = if (mode == "Pomodoro") Prefs.getInt(ctx, "pomoFocus", 25) else minutes.coerceAtMost(maxMin)
        Prefs.setInt(ctx, if (studySection) "diveMinutes" else "focusMinutes", minutes)
        Prefs.setStr(ctx, if (studySection) "studyTimerMode" else "diveMode", mode)
        Prefs.setBool(ctx, if (studySection) "studyStrict" else "diveStrict", strict)
        Prefs.setStr(ctx, if (studySection) "studySound" else "focusSound", sound)
        if (studySection) Prefs.setStr(ctx, "diveSubject", subject)
        Prefs.startSession(ctx, mins, studyMode, if (studyMode) subject else "", strict, mode == "Pomodoro")
        SoundPlayer.play(sound); onSession()
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header(if (studySection) "Study" else "BlockOn", onPage, heart = !studySection)
        if (studySection) {
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Chip("🔥 Streak: $streak ${if (streak == 1) "day" else "days"}", false, Ocean.Aqua) { onTab("Stats") }
                Chip("🎯 $examText", false, Ocean.Aqua) { onTab("Stats") }
            }
            Spacer(Modifier.height(12.dp))
            val todayMs = Prefs.dailyMs(ctx, Prefs.dayKey(System.currentTimeMillis()), true)
            val weekMs = (0 until 7).sumOf { off ->
                val c = Calendar.getInstance(); c.add(Calendar.DATE, -off)
                Prefs.dailyMs(ctx, Prefs.dayKey(c.timeInMillis), true)
            }
            val goalMin = Prefs.getInt(ctx, "dailyGoalMin", 0)
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OceanCard(Modifier.weight(1f)) { T("Today", 14, Ocean.Aqua, true); T(fmtMs(todayMs), 26, Ocean.Text, true); T(if (goalMin > 0) "Goal ${fmtMin(goalMin)}" else "No daily goal", 12, Ocean.Muted) }
                OceanCard(Modifier.weight(1f)) { T("This week", 14, Ocean.Aqua, true); T(fmtMs(weekMs), 26, Ocean.Text, true); T("Last 7 days", 12, Ocean.Muted) }
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.padding(horizontal = 20.dp)) { ExamRow() }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostBtn("+ Add time", Modifier.weight(1f)) { showManual = true }
                GhostBtn(if (goalMin > 0) "Edit goal" else "Set goal", Modifier.weight(1f)) { showGoal = true }
            }
        }
        if (Perms.count(ctx) < 6) {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.padding(horizontal = 20.dp)) {
                OceanCard(onClick = { onPage("Settings") }) {
                    T("Permissions ${Perms.count(ctx)}/6 ready — tap to fix", 14, Ocean.Danger, true)
                }
            }
        }
        if (studySection) {
            Spacer(Modifier.height(14.dp))
            Spacer(Modifier.height(10.dp))
            LazyRow(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Chip("No subject", subject.isBlank()) { subject = "" } }
                items(subjects) { (name, colorIdx) ->
                    val colors = listOf(Ocean.Orange, Ocean.Aqua, Ocean.Danger, Color(0xFF9B8CFF), Color(0xFFFFD166))
                    Chip(name, subject == name, colors[colorIdx % colors.size]) { subject = name }
                }
                item { Chip("+ Subject", false, Ocean.Aqua) { showSubject = true } }
            }
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.padding(horizontal = 20.dp)) { Seg(listOf("Timer", "Pomodoro"), mode) { mode = it } }
        if (mode == "Pomodoro") {
            Spacer(Modifier.height(10.dp))
            Box(Modifier.padding(horizontal = 20.dp)) {
                OceanCard(onClick = { showPomo = true }) {
                    T("Pomodoro · ${Prefs.getInt(ctx, "pomoFocus", 25)} focus · ${Prefs.getInt(ctx, "pomoShort", 5)} break · ${Prefs.getInt(ctx, "pomoLong", 15)} long · ${Prefs.getInt(ctx, "pomoCycles", 4)} cycles", 14, Ocean.Aqua, true)
                    T("Tap to edit. Apps ${if (Prefs.getBool(ctx, "pomoAppsOpenBreak", true)) "open" else "stay blocked"} during breaks.", 13, Ocean.Muted)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            DepthDial(minutes, { minutes = it }, { showExact = true }, maxMinutes = maxMin,
                haptics = Prefs.getBool(ctx, "haptics", true), animate = !Prefs.getBool(ctx, "reduceMotion"))
        }
        T("Ends at ${clock(System.currentTimeMillis() + (if (mode == "Pomodoro") Prefs.getInt(ctx, "pomoFocus", 25) else minutes) * 60000L)}",
            15, Ocean.Muted, modifier = Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(12.dp))
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(25 to "Shallow", 45 to "Reef", 90 to "Deep", 120 to "Abyss").forEach { (m, label) ->
                Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                    .background(if (minutes == m) Ocean.Aqua.copy(alpha = .18f) else Ocean.Card)
                    .border(1.dp, if (minutes == m) Ocean.Aqua else Ocean.Muted.copy(alpha = .25f), RoundedCornerShape(18.dp))
                    .clickable { minutes = m }.padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    T("$m", 20, Ocean.Text, true); T(label, 12, Ocean.Muted)
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.padding(horizontal = 20.dp)) {
            OceanCard(onClick = { showBag = true }) {
                T("Your bag · Phone + ${bag.size}/4", 15, Ocean.Text, true)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Ocean.Aqua.copy(alpha = .2f)), contentAlignment = Alignment.Center) {
                        if (phone != null) AppIcon(phone, 40) else Icon(Icons.Filled.Phone, null, tint = Ocean.Aqua)
                    }
                    bag.forEach { pkg -> Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Ocean.Bg), contentAlignment = Alignment.Center) { AppIcon(pkg, 40) } }
                    repeat(4 - bag.size) {
                        Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).border(1.dp, Ocean.Muted.copy(alpha = .5f), RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                            T("+", 22, Ocean.Aqua, true)
                        }
                    }
                }
                T("Tap to edit bag apps", 13, Ocean.Muted)
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(Modifier.padding(horizontal = 20.dp)) { Seg(listOf("Normal", "Strict"), if (strict) "Strict" else "Normal") { strict = it == "Strict"; if (strict && minutes > 240) minutes = 240 } }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Off", "Rain", "Waves", "Underwater").forEach { s ->
                Chip(if (s == "Off") "Sound off" else s, sound == s, Ocean.Aqua) { sound = s }
            }
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.padding(horizontal = 20.dp)) {
            GhostBtn("🕐 Table timer", Modifier.fillMaxWidth()) { ctx.startActivity(Intent(ctx, com.miskatul.blockon.ui.TableTimerActivity::class.java)) }
        }
        Spacer(Modifier.height(16.dp))
        Box(Modifier.padding(horizontal = 20.dp)) {
            HoldButton(if (studySection) "HOLD TO STUDY" else "HOLD TO DIVE", 1) { if (strict) confirmStrict = true else startDive() }
        }
        T("Hold 1 second to start", 13, Ocean.Muted, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp))
        Spacer(Modifier.height(24.dp))
    }
    if (showExact) {
        var exact by remember { mutableStateOf(minutes.toString()) }
        Sheet("Exact minutes", { showExact = false }) {
            NumField("Minutes (1–$maxMin)", exact) { exact = it }
            Spacer(Modifier.height(12.dp))
            PrimaryBtn("Set time", Modifier.fillMaxWidth()) {
                minutes = (exact.toIntOrNull() ?: minutes).coerceIn(1, maxMin); showExact = false
            }
        }
    }
    if (showBag) Sheet("Your bag", { showBag = false }) { BagEditor { showBag = false } }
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
                }
                showSubject = false
            }
        }
    }
    if (showPomo) PomodoroSheet { showPomo = false }
    if (showManual) ManualSheet { showManual = false }
    if (showGoal) {
        var goal by remember { mutableStateOf(Prefs.getInt(ctx, "dailyGoalMin", 0).toString()) }
        Sheet("Daily study goal", { showGoal = false }) {
            NumField("Goal minutes (0 = no goal)", goal) { goal = it }
            Spacer(Modifier.height(12.dp))
            PrimaryBtn("Save goal", Modifier.fillMaxWidth()) {
                Prefs.setInt(ctx, "dailyGoalMin", (goal.toIntOrNull() ?: 0).coerceIn(0, 1440)); showGoal = false
            }
        }
    }
    if (confirmStrict) {
        AlertDialog(onDismissRequest = { confirmStrict = false },
            containerColor = Ocean.Card,
            title = { T(if (studySection) "Strict study" else "Strict dive", 20, Ocean.Text, true) },
            text = { T("Locked until ${clock(System.currentTimeMillis() + minutes * 60000L)}. No pause and no early end. Calls always work.", 15, Ocean.Muted) },
            confirmButton = { PrimaryBtn(if (studySection) "Start strict study" else "Start strict dive") { confirmStrict = false; startDive() } },
            dismissButton = { GhostBtn("Cancel") { confirmStrict = false } })
    }
}

@Composable fun PomodoroSheet(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var focus by remember { mutableStateOf(Prefs.getInt(ctx, "pomoFocus", 25).toString()) }
    var short by remember { mutableStateOf(Prefs.getInt(ctx, "pomoShort", 5).toString()) }
    var long by remember { mutableStateOf(Prefs.getInt(ctx, "pomoLong", 15).toString()) }
    var cycles by remember { mutableStateOf(Prefs.getInt(ctx, "pomoCycles", 4).toString()) }
    var every by remember { mutableStateOf(Prefs.getInt(ctx, "pomoLongEvery", 4).toString()) }
    var appsOpen by remember { mutableStateOf(Prefs.getBool(ctx, "pomoAppsOpenBreak", true)) }
    Sheet("Pomodoro", onDone) {
        NumField("Focus minutes", focus) { focus = it }; Spacer(Modifier.height(8.dp))
        NumField("Short break minutes", short) { short = it }; Spacer(Modifier.height(8.dp))
        NumField("Long break minutes", long) { long = it }; Spacer(Modifier.height(8.dp))
        NumField("Cycles (1–8)", cycles) { cycles = it }; Spacer(Modifier.height(8.dp))
        NumField("Long break every N cycles", every) { every = it }
        SettingRow("Apps open during breaks") { OceanSwitch(appsOpen) { appsOpen = it } }
        Spacer(Modifier.height(10.dp))
        PrimaryBtn("Save Pomodoro", Modifier.fillMaxWidth()) {
            Prefs.setInt(ctx, "pomoFocus", (focus.toIntOrNull() ?: 25).coerceIn(1, 240))
            Prefs.setInt(ctx, "pomoShort", (short.toIntOrNull() ?: 5).coerceIn(1, 60))
            Prefs.setInt(ctx, "pomoLong", (long.toIntOrNull() ?: 15).coerceIn(1, 120))
            Prefs.setInt(ctx, "pomoCycles", (cycles.toIntOrNull() ?: 4).coerceIn(1, 8))
            Prefs.setInt(ctx, "pomoLongEvery", (every.toIntOrNull() ?: 4).coerceIn(1, 8))
            Prefs.setBool(ctx, "pomoAppsOpenBreak", appsOpen); onDone()
        }
    }
}

@Composable fun SessionScreen(refresh: Int, onDone: () -> Unit, onSupport: () -> Unit = onDone) {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(500); now = System.currentTimeMillis() } }
    val end = Prefs.sessionEnd(ctx)
    val paused = Prefs.getBool(ctx, "sessionPaused")
    val strict = Prefs.getBool(ctx, "sessionStrict")
    val studyMode = Prefs.getBool(ctx, "sessionStudy")
    val subject = Prefs.getStr(ctx, "sessionSubject")
    val planned = Prefs.getInt(ctx, "sessionMinutes", 25)
    val start = Prefs.getLong(ctx, "sessionStartMs")
    val leftMs = if (paused) end - Prefs.getLong(ctx, "sessionPausedAt") else end - now
    val elapsedFrac = if (planned > 0) ((now - start).toFloat() / (planned * 60000f)).coerceIn(0f, 1f) else 0f
    var finished by remember { mutableStateOf<Int?>(null) }
    var confirmEnd by remember { mutableStateOf(false) }
    LaunchedEffect(leftMs <= 0 && !paused) {
        if (leftMs <= 0 && !paused && end > 0 && !Prefs.getBool(ctx, "sessionPomodoro")) {
            finished = Prefs.finishSession(ctx, true); SoundPlayer.stop()
        }
    }
    if (finished != null) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Misku(Mood.CHEER, Modifier.size(170.dp))
            T("Dive complete!", 30, Ocean.Text, true)
            T("${finished} min added${if (subject.isNotBlank()) " to $subject" else ""}.", 16, Ocean.Aqua)
            T("Streak: ${Prefs.streak(ctx)} ${if (Prefs.streak(ctx) == 1) "day" else "days"}", 15, Ocean.Muted)
            val hours = (Prefs.totalStudyMs(ctx) / 3600000).toInt()
            val unlock = listOf(1, 5, 10, 25, 50, 100).lastOrNull { hours >= it }
            if (unlock != null) T("Ocean creature unlocked at $unlock study hours 🐠", 15, Ocean.Aqua)
            Spacer(Modifier.height(20.dp))
            PrimaryBtn("Dive again", Modifier.fillMaxWidth()) { onDone() }
            Spacer(Modifier.height(10.dp))
            GhostBtn("Take a break", Modifier.fillMaxWidth()) { onDone() }
            Spacer(Modifier.height(10.dp))
            GhostBtn("Share", Modifier.fillMaxWidth()) { shareText(ctx, "I just finished a ${finished} min ${if (studyMode) "study" else "focus"} dive with BlockOn — Break your addiction. blockon.pages.dev") }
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
    val zone = when { planned < 45 -> "Shallow"; planned < 90 -> "Reef"; planned < 120 -> "Deep"; else -> "Abyss" }
    val bag = Prefs.bag(ctx); val phone = Apps.defaultPhone(ctx)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(20.dp))
        T(if (Prefs.getBool(ctx, "pomoBreak")) "Break time" else "$zone dive", 16, Ocean.Aqua, true)
        if (subject.isNotBlank()) T(subject, 15, Ocean.Muted)
        Misku(Mood.HAPPY, Modifier.size(120.dp), animate = !Prefs.getBool(ctx, "reduceMotion"))
        val s = (leftMs.coerceAtLeast(0)) / 1000
        T(String.format(Locale.US, "%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60), 56, Ocean.Text, true)
        T("Ends at ${clock(end)}${if (paused) " · Paused" else ""}${if (strict) " · Strict" else ""}", 15, Ocean.Muted)
        Spacer(Modifier.height(14.dp))
        LinearProgressIndicator(progress = { elapsedFrac }, modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(99.dp)),
            color = Ocean.Aqua, trackColor = Ocean.Card)
        Spacer(Modifier.height(18.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Ocean.Aqua.copy(alpha = .2f)).clickable {
                try { ctx.startActivity(Intent(Intent.ACTION_DIAL)) } catch (_: Exception) {}
            }, contentAlignment = Alignment.Center) { if (phone != null) AppIcon(phone, 40) else Icon(Icons.Filled.Phone, null, tint = Ocean.Aqua) }
            bag.forEach { pkg ->
                Box(Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(Ocean.Card).clickable {
                    ctx.packageManager.getLaunchIntentForPackage(pkg)?.let { ctx.startActivity(it) }
                }, contentAlignment = Alignment.Center) { AppIcon(pkg, 40) }
            }
        }
        Spacer(Modifier.height(20.dp))
        GhostBtn("🕐 Table timer", Modifier.fillMaxWidth()) { ctx.startActivity(Intent(ctx, com.miskatul.blockon.ui.TableTimerActivity::class.java)) }
        Spacer(Modifier.height(12.dp))
        if (!strict) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PrimaryBtn(if (paused) "Resume" else "Pause", Modifier.weight(1f)) {
                    if (paused) Prefs.resumeSession(ctx) else Prefs.pauseSession(ctx)
                }
            }
            Spacer(Modifier.height(14.dp))
            T("End early: hold 5 seconds", 13, Ocean.Muted)
            Spacer(Modifier.height(8.dp))
            HoldButton("HOLD TO END", 5) { confirmEnd = true }
        } else {
            T("Strict dive — no pause, no early end. Calls always work.", 14, Ocean.Danger, true)
        }
        Spacer(Modifier.height(24.dp))
    }
    if (confirmEnd) {
        AlertDialog(onDismissRequest = { confirmEnd = false }, containerColor = Ocean.Card,
            title = { Misku(Mood.WORRIED, Modifier.size(90.dp)) },
            text = { T("End this dive early? Studied time so far is still saved.", 15, Ocean.Muted) },
            confirmButton = { PrimaryBtn("End dive") { confirmEnd = false; finished = Prefs.finishSession(ctx, false); SoundPlayer.stop() } },
            dismissButton = { GhostBtn("Keep diving") { confirmEnd = false } })
    }
}

fun shareText(ctx: android.content.Context, text: String) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    ctx.startActivity(Intent.createChooser(i, "Share"))
}
