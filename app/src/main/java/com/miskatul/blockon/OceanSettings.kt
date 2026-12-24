package com.miskatul.blockon

import android.app.DatePickerDialog
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import com.miskatul.blockon.ui.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

@Composable fun OceanTab(onPage: (String) -> Unit) {
    val ctx = LocalContext.current
    val hours = (Prefs.totalStudyMs(ctx) / 3600000).toInt()
    val creatures = listOf(
        Triple(1, "🐠", "Clownfish"), Triple(5, "🐢", "Sea turtle"), Triple(10, "🦑", "Squid"),
        Triple(25, "🐙", "Octopus"), Triple(50, "🦈", "Shark"), Triple(100, "🐋", "Whale"))
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header("Ocean", onPage)
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            OceanCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LogoImage(84); Spacer(Modifier.width(14.dp))
                    Column { T("BlockOn ocean", 20, Ocean.Text, true); T("$hours study hours collected", 14, Ocean.Aqua) }
                }
                Spacer(Modifier.height(16.dp))
                creatures.chunked(3).forEach { row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        row.forEach { (need, emoji, name) ->
                            val unlocked = hours >= need
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(76.dp).clip(CircleShape)
                                    .background(if (unlocked) Ocean.Aqua.copy(alpha = .18f) else Ocean.Bg)
                                    .border(1.dp, if (unlocked) Ocean.Aqua else Ocean.Muted.copy(alpha = .3f), CircleShape),
                                    contentAlignment = Alignment.Center) {
                                    T(if (unlocked) emoji else "?", 34, if (unlocked) Ocean.Text else Ocean.Muted)
                                }
                                T(if (unlocked) name else "${need}h", 12, if (unlocked) Ocean.Aqua else Ocean.Muted, unlocked)
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
                val next = creatures.firstOrNull { hours < it.first }
                T(if (next == null) "Every creature unlocked. Amazing! 🐋" else "Next: ${next.third} at ${next.first} study hours", 14, Ocean.Muted)
            }
            OceanCard(onClick = { onPage("About") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.developer_photo), "Miskatul Islam Miskat",
                        Modifier.size(64.dp).clip(CircleShape).border(2.dp, Ocean.Aqua, CircleShape))
                    Spacer(Modifier.width(14.dp))
                    Column { T("Meet the creator", 19, Ocean.Text, true); T("Miskatul Islam Miskat", 14, Ocean.Muted) }
                }
            }
            OceanCard(onClick = { onPage("Support") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LogoImage(64); Spacer(Modifier.width(14.dp))
                    Column { T("Support BlockOn ❤️", 19, Ocean.Text, true); T("Free for everyone. No ads, no locked features.", 14, Ocean.Muted) }
                }
            }
            GhostBtn("App guide", Modifier.fillMaxWidth()) { onPage("Guide") }
            GhostBtn("Settings", Modifier.fillMaxWidth()) { onPage("Settings") }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable fun SupportPage(onBack: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.ArrowBack, "Back", tint = Ocean.Aqua, modifier = Modifier.size(28.dp).clickable { onBack() })
            Spacer(Modifier.width(12.dp)); T("Support BlockOn", 24, Ocean.Text, true)
        }
        Spacer(Modifier.height(16.dp))
        LogoImage(130)
        Spacer(Modifier.height(12.dp))
        T("BlockOn is free for everyone. No ads, no locked features, no account. A small donation keeps it free.", 16, Ocean.Muted)
        Spacer(Modifier.height(16.dp))
        SupportCard("bKash", "*247#", "com.bKash.customerapp")
        Spacer(Modifier.height(12.dp))
        SupportCard("Nagad", "*167#", "com.konasl.nagad")
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Shield, null, tint = Ocean.Danger, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(8.dp))
            T("BlockOn never asks for your PIN or OTP.", 14, Ocean.Danger, true)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable fun SupportCard(method: String, code: String, pkg: String) {
    val ctx = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    OceanCard {
        T(method, 20, Ocean.Text, true)
        T("Send Money · $code", 14, Ocean.Muted)
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ocean.Bg)
            .clickable { copyText(ctx, Prefs.DONATION); copied = true }.padding(16.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                T(Prefs.DONATION, 28, Ocean.Aqua, true)
                T(if (copied) "✓ Number copied" else "Tap to copy", 13, Ocean.Muted)
            }
        }
        Spacer(Modifier.height(10.dp))
        T("1. Copy the number\n2. Open $method or dial $code\n3. Choose Send Money\n4. Paste the number\n5. Enter an amount\n6. Confirm with your PIN there", 14, Ocean.Muted)
        val launch = ctx.packageManager.getLaunchIntentForPackage(pkg)
        if (launch != null) {
            Spacer(Modifier.height(10.dp))
            GhostBtn("Open $method app", Modifier.fillMaxWidth()) { ctx.startActivity(launch) }
        }
    }
}

@Composable fun AboutPage(onBack: () -> Unit, onSupport: () -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Box(Modifier.fillMaxWidth().height(140.dp).background(
            androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Ocean.BgTop, Ocean.Aqua.copy(alpha = .35f), Ocean.Bg)))) {
            Icon(Icons.Filled.ArrowBack, "Back", tint = Ocean.Text,
                modifier = Modifier.padding(16.dp).size(28.dp).clickable { onBack() })
            Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                LogoImage(54); Spacer(Modifier.width(12.dp))
                Column { T("About developer", 22, Ocean.Text, true); T("BlockOn · Break your addiction", 13, Ocean.Muted) }
            }
        }
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // 1) Profile
            OceanCard {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(painterResource(R.drawable.developer_photo), "Miskatul Islam Miskat",
                        Modifier.size(118.dp).clip(CircleShape).border(3.dp, Ocean.Aqua, CircleShape))
                    Spacer(Modifier.height(12.dp))
                    T("Miskatul Islam Miskat", 24, Ocean.Text, true)
                    T("Student · Learner · Tech Enthusiast", 15, Ocean.Aqua, true)
                    Spacer(Modifier.height(8.dp))
                    T("I build simple, useful apps for students — BlockOn for focus and study, MCQix for HSC preparation.", 15, Ocean.Muted)
                }
            }
            // 2) Website + social
            T("Connect", 18, Ocean.Text, true)
            OceanCard {
                PrimaryBtn("miskatulmiskat.pages.dev", Modifier.fillMaxWidth()) { openUrl(ctx, "https://miskatulmiskat.pages.dev/") }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostBtn("Facebook", Modifier.weight(1f)) { openUrl(ctx, "https://www.facebook.com/miskatulmiskatt") }
                    GhostBtn("Instagram", Modifier.weight(1f)) { openUrl(ctx, "https://www.instagram.com/miskat_insta") }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GhostBtn("TikTok", Modifier.weight(1f)) { openUrl(ctx, "https://www.tiktok.com/@miskatul_miskat") }
                    GhostBtn("Email", Modifier.weight(1f)) {
                        try { ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:mail.miskatt@gmail.com"))) }
                        catch (_: Exception) { copyText(ctx, "mail.miskatt@gmail.com", "Email copied") }
                    }
                }
            }
            // 3) MCQix
            T("More from me", 18, Ocean.Text, true)
            OceanCard(onClick = { openUrl(ctx, "https://mcqix.pages.dev/") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.MenuBook, null, tint = Ocean.Aqua, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        T("MCQix – HSC Prep App", 17, Ocean.Text, true)
                        T("HSC MCQ + CQ practice, subjects and exam tests — free. Tap to open.", 14, Ocean.Muted)
                    }
                }
            }
            // 4) WhatsApp Channel
            OceanCard(onClick = { openUrl(ctx, "https://whatsapp.com/channel/0029Vb9hs0ZAInPjTiDNqH3X") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Campaign, null, tint = Ocean.Aqua, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        T("WhatsApp Channel", 17, Ocean.Text, true)
                        T("BlockOn and app updates. Tap to join.", 14, Ocean.Muted)
                    }
                }
            }
            // 5) Support
            T("Support", 18, Ocean.Text, true)
            OceanCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LogoImage(52); Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        T("Support BlockOn ❤️", 17, Ocean.Text, true)
                        T("Free for everyone. No ads, no locked features.", 14, Ocean.Muted)
                    }
                }
                Spacer(Modifier.height(12.dp))
                PrimaryBtn("Support BlockOn", Modifier.fillMaxWidth()) { onSupport() }
            }
            T("BlockOn 4.2.0 · Break your addiction", 13, Ocean.Muted, modifier = Modifier.align(Alignment.CenterHorizontally))
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable fun GuidePage(onBack: () -> Unit) {
    val steps = listOf(
        "Dive" to "Focus only, always Strict. Turn the Depth Dial and hold Hold to Dive for 1 second. A Strict dive cannot be paused or ended early.",
        "Study" to "Subjects, goal, exam countdown and manual time live here. Only Study sessions count as study time. Study dives are always Strict too.",
        "Bag" to "Phone is always allowed. Add up to 4 apps that stay open during a dive.",
        "Shield" to "Routines first, then app limits, websites, Reels/Shorts and the 5-second pause. Routines, websites and Reels/Shorts block in Strict mode, even outside a dive.",
        "Stats" to "Study time, goal chart, calendar and sessions. Download or share your weekly report card.",
        "Ocean" to "Study hours unlock sea creatures. Meet the creator and Support live here.",
        "Landscape timer" to "Flip clock for study and focus. Controls hide; tap to show them.")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.ArrowBack, "Back", tint = Ocean.Aqua, modifier = Modifier.size(28.dp).clickable { onBack() })
            Spacer(Modifier.width(12.dp)); T("App guide", 24, Ocean.Text, true)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { LogoImage(110) }
        steps.forEach { (t, d) -> OceanCard { T(t, 17, Ocean.Aqua, true); T(d, 14, Ocean.Muted) } }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable fun SettingsPage(onBack: () -> Unit, onPage: (String) -> Unit, bump: () -> Unit) {
    val ctx = LocalContext.current
    var pinUnlocked by remember { mutableStateOf(Prefs.pinHash(ctx).isEmpty()) }
    var showPin by remember { mutableStateOf<String?>(null) } // unlock, set, remove
    if (!pinUnlocked) {
        var tick by remember { mutableStateOf(0) }
        LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            LogoImage(120)
            Spacer(Modifier.height(14.dp))
            T("Settings locked", 24, Ocean.Text, true)
            Spacer(Modifier.height(16.dp))
            PrimaryBtn("Enter PIN", Modifier.fillMaxWidth()) { showPin = "unlock" }
            Spacer(Modifier.height(10.dp))
            GhostBtn("Back") { onBack() }
            val waitUntil = Prefs.getLong(ctx, "pinResetAt")
            Spacer(Modifier.height(16.dp))
            if (waitUntil > System.currentTimeMillis()) T("PIN reset available in ${((waitUntil - System.currentTimeMillis()) / 3600000) + 1} hours", 14, Ocean.Danger)
            else if (waitUntil > 0) PrimaryBtn("Reset PIN now", Modifier.fillMaxWidth()) {
                Prefs.setPin(ctx, ""); Prefs.setLong(ctx, "pinResetAt", 0); pinUnlocked = true; toast(ctx, "PIN removed")
            } else GhostBtn("Forgot PIN") {
                Prefs.setLong(ctx, "pinResetAt", System.currentTimeMillis() + 24 * 3600000L)
                toast(ctx, "PIN can be reset after 24 hours")
            }
            if (tick < 0) T("", 1) // keep tick read so the countdown refreshes
        }
        if (showPin != null) PinSheet(showPin!!, onDone = { ok -> showPin = null; if (ok) pinUnlocked = true })
        return
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) try {
            ctx.contentResolver.openOutputStream(uri)?.use { it.write(Prefs.exportJson(ctx).toByteArray()) }
            toast(ctx, "Backup exported")
        } catch (_: Exception) { toast(ctx, "Export failed") }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: ""
            if (Prefs.importJson(ctx, text)) { toast(ctx, "Backup imported"); bump() } else toast(ctx, "Invalid backup file")
        } catch (_: Exception) { toast(ctx, "Import failed") }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.ArrowBack, "Back", tint = Ocean.Aqua, modifier = Modifier.size(28.dp).clickable { onBack() })
            Spacer(Modifier.width(12.dp)); T("Settings", 26, Ocean.Text, true)
        }
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            OceanCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Shield, null, tint = Ocean.Orange, modifier = Modifier.size(32.dp))
                    Spacer(Modifier.width(12.dp))
                    Column {
                        T("Always Strict", 16, Ocean.Text, true)
                        T("Every dive is Strict — no pause, no early exit.", 13, Ocean.Muted)
                    }
                }
            }

            T("Permissions", 18, Ocean.Aqua, true)
            OceanCard {
                val names = listOf("Accessibility", "Usage access", "Display over other apps", "Notifications", "Alarms and reminders", "Battery unrestricted")
                val states = Perms.all(ctx)
                names.forEachIndexed { i, name ->
                    SettingRow(name, if (states[i]) "Allowed ✓" else "Not allowed") {
                        if (!states[i]) GhostBtn("Fix") { openPermission(ctx, i) }
                        else Icon(Icons.Filled.CheckCircle, null, tint = Ocean.Aqua)
                    }
                }
            }

            T("Daily study goal", 18, Ocean.Aqua, true)
            OceanCard {
                var goal by remember { mutableStateOf(Prefs.getInt(ctx, "dailyGoalMin", 0)) }
                DurationPicker(goal, maxHours = 16) { goal = it }
                Spacer(Modifier.height(12.dp))
                PrimaryBtn("Save goal", Modifier.fillMaxWidth()) {
                    Prefs.setInt(ctx, "dailyGoalMin", goal)
                    toast(ctx, if (goal > 0) "Goal saved: ${fmtMin(goal)} a day" else "Goal cleared"); bump()
                }
            }

            T("Exam", 18, Ocean.Aqua, true)
            OceanCard {
                var examName by remember { mutableStateOf(Prefs.getStr(ctx, "examName")) }
                var examMs by remember { mutableStateOf(Prefs.study(ctx).getLong("examDateMs", 0)) }
                TextFieldOcean("Exam name", examName) { examName = it }
                Spacer(Modifier.height(10.dp))
                GhostBtn(if (examMs > 0) "Date: ${SimpleDateFormat("d MMM yyyy", Locale.US).format(Date(examMs))}" else "Pick exam date",
                    Modifier.fillMaxWidth()) {
                    val cal = Calendar.getInstance(); if (examMs > 0) cal.timeInMillis = examMs
                    DatePickerDialog(ctx, { _, y, m, d ->
                        examMs = Calendar.getInstance().apply { set(y, m, d, 9, 0, 0) }.timeInMillis
                    }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
                }
                if (examMs > 0) {
                    Spacer(Modifier.height(8.dp))
                    val days = ((examMs - System.currentTimeMillis()) / 86400000).toInt()
                    T(when {
                        days < 0 -> "Exam date passed"
                        days == 0 -> "${examName.ifBlank { "Exam" }} is today"
                        days == 1 -> "${examName.ifBlank { "Exam" }} in 1 day"
                        else -> "${examName.ifBlank { "Exam" }} in $days days"
                    }, 14, Ocean.Aqua, true)
                }
                Spacer(Modifier.height(12.dp))
                PrimaryBtn("Save exam", Modifier.fillMaxWidth()) {
                    if (examMs <= 0) toast(ctx, "Pick the exam date first")
                    else {
                        Prefs.setStr(ctx, "examName", examName.trim()); Prefs.study(ctx).edit().putLong("examDateMs", examMs).apply()
                        toast(ctx, "Exam saved"); bump()
                    }
                }
                if (examMs > 0 || examName.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    GhostBtn("Remove exam", Modifier.fillMaxWidth(), Ocean.Danger) {
                        examName = ""; examMs = 0
                        Prefs.setStr(ctx, "examName", ""); Prefs.study(ctx).edit().remove("examDateMs").apply(); bump()
                    }
                }
            }

            T("Security", 18, Ocean.Aqua, true)
            OceanCard {
                if (Prefs.pinHash(ctx).isEmpty()) PrimaryBtn("Set 4-digit PIN", Modifier.fillMaxWidth()) { showPin = "set" }
                else {
                    PrimaryBtn("Change PIN", Modifier.fillMaxWidth()) { showPin = "set" }
                    Spacer(Modifier.height(8.dp))
                    GhostBtn("Remove PIN", Modifier.fillMaxWidth(), Ocean.Danger) { showPin = "remove" }
                }
                Spacer(Modifier.height(8.dp))
                T("PIN protects Settings and blocking rules.", 13, Ocean.Muted)
            }

            T("Reminders", 18, Ocean.Aqua, true)
            OceanCard {
                var routine by remember { mutableStateOf(Prefs.getBool(ctx, "remindRoutine", true)) }
                SettingRow("Routine alerts") { OceanSwitch(routine) { routine = it; Prefs.setBool(ctx, "remindRoutine", it) } }
                var done by remember { mutableStateOf(Prefs.getBool(ctx, "remindDone", true)) }
                SettingRow("Session done alert") { OceanSwitch(done) { done = it; Prefs.setBool(ctx, "remindDone", it) } }
            }

            T("Haptics", 18, Ocean.Aqua, true)
            OceanCard {
                var haptics by remember { mutableStateOf(Prefs.getBool(ctx, "haptics", true)) }
                SettingRow("Haptics", "Vibration while turning the dial and holding buttons") {
                    OceanSwitch(haptics) { haptics = it; Prefs.setBool(ctx, "haptics", it) }
                }
            }

            T("Data", 18, Ocean.Aqua, true)
            OceanCard {
                T("Your data stays on this phone. No account, no ads, no tracking. Accessibility only sees the app or website on screen to block distractions.", 14, Ocean.Muted)
                Spacer(Modifier.height(10.dp))
                GhostBtn("Export backup", Modifier.fillMaxWidth()) { exportLauncher.launch("blockon-backup.json") }
                Spacer(Modifier.height(8.dp))
                GhostBtn("Import backup", Modifier.fillMaxWidth()) { importLauncher.launch(arrayOf("application/json", "text/plain")) }
                Spacer(Modifier.height(14.dp))
                if (Prefs.sessionActive(ctx)) T("Reset is not available during a Strict dive.", 14, Ocean.Danger, true)
                else {
                    T("Reset all data — hold to confirm", 14, Ocean.Danger, true)
                    Spacer(Modifier.height(8.dp))
                    HoldButton("HOLD TO RESET", 3) {
                        Prefs.resetAll(ctx); toast(ctx, "All data reset"); bump(); onBack()
                    }
                }
            }

            T("More", 18, Ocean.Aqua, true)
            OceanCard {
                SettingRow("App guide") { GhostBtn("Open") { onPage("Guide") } }
                SettingRow("About developer") { GhostBtn("Open") { onPage("About") } }
                SettingRow("Support BlockOn") { GhostBtn("Open") { onPage("Support") } }
                SettingRow("Version", "4.2.0") {}
            }
            Spacer(Modifier.height(24.dp))
        }
    }
    if (showPin != null) PinSheet(showPin!!, onDone = { showPin = null; bump() })
}

@Composable fun PinSheet(mode: String, onDone: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    Sheet(when (mode) { "set" -> "Set 4-digit PIN"; "remove" -> "Enter PIN to remove"; else -> "Enter PIN" }, { onDone(false) }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            repeat(4) { i ->
                Box(Modifier.size(18.dp).clip(CircleShape).background(if (i < pin.length) Ocean.Orange else Ocean.Muted.copy(alpha = .35f)))
                Spacer(Modifier.width(14.dp))
            }
        }
        if (error.isNotEmpty()) T(error, 14, Ocean.Danger, true, Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(16.dp))
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "⌫")).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { d ->
                    Box(Modifier.size(72.dp).clip(CircleShape).background(if (d.isEmpty()) Color.Transparent else Ocean.Bg)
                        .clickable(enabled = d.isNotEmpty()) {
                            when (d) {
                                "⌫" -> pin = pin.dropLast(1)
                                else -> if (pin.length < 4) {
                                    pin += d
                                    if (pin.length == 4) {
                                        when (mode) {
                                            "set" -> { Prefs.setPin(ctx, pin); toast(ctx, "PIN set"); onDone(true) }
                                            "remove" -> if (Prefs.checkPin(ctx, pin)) { Prefs.setPin(ctx, ""); toast(ctx, "PIN removed"); onDone(true) }
                                                else { error = "Wrong PIN"; pin = "" }
                                            else -> if (Prefs.checkPin(ctx, pin)) onDone(true) else { error = "Wrong PIN"; pin = "" }
                                        }
                                    }
                                }
                            }
                        }, contentAlignment = Alignment.Center) { T(d, 26, Ocean.Text, true) }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
