package com.miskatul.blockon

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
                    Misku(Mood.HAPPY, Modifier.size(90.dp), animate = !Prefs.getBool(ctx, "reduceMotion"))
                    Column { T("Misku's ocean", 20, Ocean.Text, true); T("$hours study hours collected", 14, Ocean.Aqua) }
                }
                Spacer(Modifier.height(12.dp))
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
                        Modifier.size(64.dp).clip(CircleShape))
                    Spacer(Modifier.width(14.dp))
                    Column { T("Meet the creator", 19, Ocean.Text, true); T("Miskatul Islam Miskat", 14, Ocean.Muted) }
                }
            }
            OceanCard(onClick = { onPage("Support") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Misku(Mood.LOVE, Modifier.size(76.dp), animate = false)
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
        Misku(Mood.LOVE, Modifier.size(150.dp))
        T("BlockOn is free for everyone. No ads, no locked features, no account. A small donation keeps it free.", 16, Ocean.Muted)
        Spacer(Modifier.height(16.dp))
        SupportCard("bKash", "*247#", "com.bKash.customerapp")
        Spacer(Modifier.height(12.dp))
        SupportCard("Nagad", "*167#", "com.konasl.nagad")
        // Rocket card hidden: no Rocket number given
        Spacer(Modifier.height(16.dp))
        T("BlockOn never asks for your PIN or OTP.", 14, Ocean.Danger, true)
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
        Box(Modifier.fillMaxWidth().height(150.dp).background(
            androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Ocean.BgTop, Ocean.Aqua.copy(alpha = .35f), Ocean.Bg)))) {
            Icon(Icons.Filled.ArrowBack, "Back", tint = Ocean.Text,
                modifier = Modifier.padding(16.dp).size(28.dp).clickable { onBack() })
            LogoImage(56)
        }
        Column(Modifier.padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(painterResource(R.drawable.developer_photo), "Miskatul Islam Miskat", Modifier.size(110.dp).clip(CircleShape))
            T("Miskatul Islam Miskat", 24, Ocean.Text, true)
            T("Student · Learner · Tech Enthusiast", 15, Ocean.Aqua)
            T("I build simple, useful apps for students — BlockOn for focus and study, MCQix for HSC preparation.", 15, Ocean.Muted)
            PrimaryBtn("miskatulmiskat.pages.dev", Modifier.fillMaxWidth()) { openUrl(ctx, "https://miskatulmiskat.pages.dev/") }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostBtn("Facebook", Modifier.weight(1f)) { openUrl(ctx, "https://www.facebook.com/miskatulmiskatt") }
                GhostBtn("Instagram", Modifier.weight(1f)) { openUrl(ctx, "https://www.instagram.com/miskat_insta") }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GhostBtn("TikTok", Modifier.weight(1f)) { openUrl(ctx, "https://www.tiktok.com/@miskatul_miskat") }
                GhostBtn("Email", Modifier.weight(1f)) {
                    try { ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:mail.miskatt@gmail.com"))) }
                    catch (_: Exception) { copyText(ctx, "mail.miskatt@gmail.com", "Email copied") }
                }
            }
            OceanCard(onClick = { openUrl(ctx, "https://mcqix.pages.dev/") }) {
                T("📚 MCQix – HSC Prep App", 17, Ocean.Text, true)
                T("HSC MCQ + CQ practice, subjects and exam tests — free. Tap to open.", 14, Ocean.Muted)
            }
            OceanCard(onClick = { openUrl(ctx, "https://whatsapp.com/channel/0029Vb9hs0ZAInPjTiDNqH3X") }) {
                T("WhatsApp Channel", 17, Ocean.Text, true)
                T("BlockOn and app updates. Tap to join.", 14, Ocean.Muted)
            }
            OceanCard {
                T("What's new in 4.1.0", 17, Ocean.Text, true)
                T("Study now has its own section. Dive is focus only. Dive / Study / Shield / Stats / Ocean, subjects, daily goal, exam countdown and manual study time live in Study.", 14, Ocean.Muted)
            }
            PrimaryBtn("Support BlockOn ❤️", Modifier.fillMaxWidth()) { onSupport() }
            T("BlockOn 4.1.0 · Break your addiction", 13, Ocean.Muted)
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable fun GuidePage(onBack: () -> Unit) {
    val steps = listOf(
        "Dive" to "Focus only. Turn the Depth Dial and hold Hold to Dive for 1 second.",
        "Study" to "Subjects, goal, exam countdown and manual time live here. Only Study sessions count as study time.",
        "Bag" to "Phone is always allowed. Add up to 4 apps that stay open during a dive.",
        "Shield" to "App limits, routines, website blocking, Reels/Shorts and the 5-second pause live here.",
        "Stats" to "Study and Focus are counted separately. Tap a calendar day to see its sessions.",
        "Ocean" to "Study hours unlock sea creatures. Meet the creator and Support live here.",
        "Table timer" to "Landscape clock for your desk. Controls hide after 3 seconds; tap to show them.")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.ArrowBack, "Back", tint = Ocean.Aqua, modifier = Modifier.size(28.dp).clickable { onBack() })
            Spacer(Modifier.width(12.dp)); T("App guide", 24, Ocean.Text, true)
        }
        Misku(Mood.HAPPY, Modifier.size(120.dp).align(Alignment.CenterHorizontally))
        steps.forEach { (t, d) -> OceanCard { T(t, 17, Ocean.Aqua, true); T(d, 14, Ocean.Muted) } }
    }
}

@Composable fun SettingsPage(onBack: () -> Unit, onPage: (String) -> Unit, bump: () -> Unit) {
    val ctx = LocalContext.current
    var pinUnlocked by remember { mutableStateOf(Prefs.pinHash(ctx).isEmpty()) }
    var showPin by remember { mutableStateOf<String?>(null) } // unlock, set, remove
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
    if (!pinUnlocked) {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Misku(Mood.HAPPY, Modifier.size(130.dp))
            T("Settings locked", 24, Ocean.Text, true)
            Spacer(Modifier.height(16.dp))
            PrimaryBtn("Enter PIN", Modifier.fillMaxWidth()) { showPin = "unlock" }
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
            T("Focus", 18, Ocean.Aqua, true)
            OceanCard {
                var strictDefault by remember { mutableStateOf(Prefs.getBool(ctx, "diveStrict")) }
                SettingRow("Default Strict mode") { OceanSwitch(strictDefault) { strictDefault = it; Prefs.setBool(ctx, "diveStrict", it) } }
                var goal by remember { mutableStateOf(Prefs.getInt(ctx, "dailyGoalMin", 0).toString()) }
                NumField("Daily study goal minutes", goal) { goal = it }
                Spacer(Modifier.height(8.dp))
                PrimaryBtn("Save goal", Modifier.fillMaxWidth()) { Prefs.setInt(ctx, "dailyGoalMin", goal.toIntOrNull() ?: 0); toast(ctx, "Goal saved") }
                Spacer(Modifier.height(8.dp)); ExamRow()
            }
            T("Security", 18, Ocean.Aqua, true)
            OceanCard {
                if (Prefs.pinHash(ctx).isEmpty()) PrimaryBtn("Set 4-digit PIN", Modifier.fillMaxWidth()) { showPin = "set" }
                else {
                    PrimaryBtn("Change PIN", Modifier.fillMaxWidth()) { showPin = "set" }
                    Spacer(Modifier.height(8.dp))
                    GhostBtn("Remove PIN", Modifier.fillMaxWidth(), Ocean.Danger) { showPin = "remove" }
                }
                T("PIN protects Settings and blocking rules.", 13, Ocean.Muted)
            }
            T("Reminders", 18, Ocean.Aqua, true)
            OceanCard {
                var routine by remember { mutableStateOf(Prefs.getBool(ctx, "remindRoutine", true)) }
                SettingRow("Routine alerts") { OceanSwitch(routine) { routine = it; Prefs.setBool(ctx, "remindRoutine", it) } }
                var done by remember { mutableStateOf(Prefs.getBool(ctx, "remindDone", true)) }
                SettingRow("Session done alert") { OceanSwitch(done) { done = it; Prefs.setBool(ctx, "remindDone", it) } }
            }
            T("Feel", 18, Ocean.Aqua, true)
            OceanCard {
                var haptics by remember { mutableStateOf(Prefs.getBool(ctx, "haptics", true)) }
                SettingRow("Haptics") { OceanSwitch(haptics) { haptics = it; Prefs.setBool(ctx, "haptics", it) } }
                var reduce by remember { mutableStateOf(Prefs.getBool(ctx, "reduceMotion")) }
                SettingRow("Reduce motion", "Calm animations") { OceanSwitch(reduce) { reduce = it; Prefs.setBool(ctx, "reduceMotion", it) } }
                var sound by remember { mutableStateOf(Prefs.getStr(ctx, "focusSound", "Off")) }
                T("Focus sound", 15, Ocean.Text, true)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Off", "Rain", "Waves", "Underwater").forEach { s ->
                        Chip(s, sound == s, Ocean.Aqua) { sound = s; Prefs.setStr(ctx, "focusSound", s) }
                    }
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
                if (Prefs.sessionActive(ctx) && Prefs.getBool(ctx, "sessionStrict")) T("Reset is not available during a Strict dive.", 14, Ocean.Danger)
                else {
                    T("Reset all data — hold to confirm", 14, Ocean.Danger, true)
                    Spacer(Modifier.height(8.dp))
                    HoldButton("HOLD TO RESET", 3) {
                        Prefs.resetAll(ctx); SoundPlayer.stop(); toast(ctx, "All data reset"); bump(); onBack()
                    }
                }
            }
            T("More", 18, Ocean.Aqua, true)
            OceanCard {
                SettingRow("App guide") { GhostBtn("Open") { onPage("Guide") } }
                SettingRow("About developer") { GhostBtn("Open") { onPage("About") } }
                SettingRow("Support BlockOn") { GhostBtn("Open") { onPage("Support") } }
                SettingRow("Version", "4.1.0") {}
                SettingRow("Licenses", "Space Grotesk — SIL Open Font License (bundled)") {}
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
