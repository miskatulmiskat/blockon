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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.*
import com.miskatul.blockon.ui.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

// ---------- Compact shared bits (Achievement / About / Settings) ----------

@Composable private fun CompactCardO(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null,
                                   content: @Composable ColumnScope.() -> Unit) {
    var m = modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color(0xFF211307))
        .border(1.dp, Ocean.Orange.copy(alpha = .22f), RoundedCornerShape(20.dp))
    if (onClick != null) m = m.clickable { onClick() }
    Column(m.padding(horizontal = 18.dp, vertical = 16.dp), content = content)
}

@Composable private fun CompactRow(title: String, sub: String = "", trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            T(title, 16)
            if (sub.isNotEmpty()) T(sub, 12, Ocean.Muted)
        }
        trailing()
    }
}

@Composable private fun RoundedFieldO(label: String, value: String, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(value, onChange, label = { Text(label, fontFamily = SpaceGrotesk) },
        singleLine = true, shape = RoundedCornerShape(18.dp),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Ocean.Text, unfocusedTextColor = Ocean.Text,
            focusedBorderColor = Ocean.Orange, unfocusedBorderColor = Ocean.Muted.copy(alpha = .6f),
            focusedLabelColor = Ocean.Orange, unfocusedLabelColor = Ocean.Muted,
            focusedContainerColor = Ocean.Bg, unfocusedContainerColor = Ocean.Bg),
        modifier = Modifier.fillMaxWidth())
}

/** Round profile photo, centre-cropped so no white sides show. */
@Composable private fun DeveloperPhoto(size: Int, borderWidth: Int = 2) {
    Image(painterResource(R.drawable.developer_photo), "Miskatul Islam Miskat",
        modifier = Modifier.size(size.dp).clip(CircleShape).background(Ocean.Bg)
            .border(borderWidth.dp, Ocean.Orange, CircleShape),
        contentScale = ContentScale.Crop)
}

@Composable fun OceanTab(onPage: (String) -> Unit) {
    // Achievement: exactly 3 rows (Daily / Weekly / Monthly), badges
    // unlocked by real study totals from Prefs.dailyMs.
    val ctx = LocalContext.current
    fun studySum(days: Int): Long = (0 until days).sumOf { offset ->
        val c = Calendar.getInstance().apply { add(Calendar.DATE, -offset) }
        Prefs.dailyMs(ctx, Prefs.dayKey(c.timeInMillis), true)
    }
    val rows = listOf(
        Triple("Daily", studySum(1), listOf(30, 60, 120, 240)),
        Triple("Weekly", studySum(7), listOf(180, 420, 840, 1680)),
        Triple("Monthly", studySum(30), listOf(600, 1500, 3000, 6000)))
    Column(Modifier.fillMaxSize()) {
        Header("Achievement", onPage)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            CompactCardO(Modifier.weight(1f)) {
                rows.forEachIndexed { index, (label, totalMs, thresholds) ->
                    Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Column(Modifier.width(64.dp)) {
                            T(label, 16, Ocean.Text, true)
                            T(fmtMs(totalMs), 12, Ocean.Orange, true)
                        }
                        thresholds.forEach { needMin ->
                            val unlocked = totalMs >= needMin * 60000L
                            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(50.dp).clip(CircleShape)
                                    .background(if (unlocked)
                                        Brush.verticalGradient(listOf(Color(0xFFFFB36E), Ocean.Orange))
                                        else Brush.verticalGradient(listOf(Color(0xFF2A1A0C), Color(0xFF2A1A0C))))
                                    .border(1.dp, if (unlocked) Color(0xFFFFB36E)
                                        else Ocean.Muted.copy(alpha = .3f), CircleShape),
                                    contentAlignment = Alignment.Center) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(if (unlocked) Icons.Filled.EmojiEvents else Icons.Filled.Lock,
                                            if (unlocked) "$label badge unlocked" else "$label badge locked",
                                            tint = if (unlocked) Color(0xFF1A0E00) else Ocean.Muted,
                                            modifier = Modifier.size(19.dp))
                                        T(if (needMin < 60) "${needMin}m" else "${needMin / 60}h", 10,
                                            if (unlocked) Color(0xFF1A0E00) else Ocean.Muted, true)
                                    }
                                }
                            }
                        }
                    }
                    if (index < rows.lastIndex)
                        Box(Modifier.fillMaxWidth().height(1.dp).background(Ocean.Orange.copy(alpha = .14f)))
                }
            }
            CompactCardO(onClick = { onPage("About") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    DeveloperPhoto(52)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        T("Meet the creator", 17, Ocean.Text, true)
                        T("Miskatul Islam Miskat", 13, Ocean.Muted)
                    }
                    Icon(Icons.Filled.ChevronRight, null, tint = Ocean.Orange, modifier = Modifier.size(24.dp))
                }
            }
            CompactCardO(onClick = { onPage("Support") }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Favorite, null, tint = Ocean.Orange, modifier = Modifier.size(34.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        T("Support BlockOn ❤️", 17, Ocean.Text, true)
                        T("Free for everyone. No ads.", 13, Ocean.Muted)
                    }
                    Icon(Icons.Filled.ChevronRight, null, tint = Ocean.Orange, modifier = Modifier.size(24.dp))
                }
            }
        }
    }
}

@Composable fun SupportPage(onBack: () -> Unit) {
    // One compact page, orange theme: both method cards stretch to fill
    // the page (no empty gap), warning pinned at the bottom.
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.ArrowBack, "Back", tint = Ocean.Orange,
                modifier = Modifier.size(28.dp).clickable { onBack() })
            Spacer(Modifier.width(12.dp)); T("Support BlockOn", 24, Ocean.Text, true)
        }
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            LogoImage(64)
            Spacer(Modifier.height(8.dp))
            T("Free for everyone — no ads, no locked features.", 14, Ocean.Muted)
            T("A small donation keeps it free ❤️", 15, Ocean.Orange, true)
        }
        SupportCard("bKash", "*247#", "com.bKash.customerapp", Modifier.weight(1f))
        SupportCard("Nagad", "*167#", "com.konasl.nagad", Modifier.weight(1f))
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(Ocean.Danger.copy(alpha = .12f))
            .border(1.dp, Ocean.Danger.copy(alpha = .4f), RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Shield, null, tint = Ocean.Danger, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(9.dp))
            T("BlockOn never asks for your PIN or OTP.", 14, Ocean.Danger, true)
        }
    }
}

@Composable fun SupportCard(method: String, code: String, pkg: String, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    CompactCardO(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T(method, 18, Ocean.Text, true, Modifier.weight(1f))
            T("Send Money · $code", 12, Ocean.Orange, true)
        }
        Spacer(Modifier.weight(1f))
        Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color(0xFF140B04))
            .border(1.dp, Ocean.Orange.copy(alpha = .35f), RoundedCornerShape(16.dp))
            .clickable { copyText(ctx, Prefs.DONATION); copied = true }.padding(vertical = 16.dp),
            contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                T(Prefs.DONATION, 32, Ocean.Orange, true)
                T(if (copied) "✓ Number copied" else "Tap to copy", 12, Ocean.Muted)
            }
        }
        Spacer(Modifier.weight(1f))
        T("Copy → $method Send Money → paste → amount", 13, Ocean.Muted)
        val launch = ctx.packageManager.getLaunchIntentForPackage(pkg)
        if (launch != null) {
            Spacer(Modifier.height(8.dp))
            SmallBtn("Open $method app", Ocean.Orange) { ctx.startActivity(launch) }
        }
    }
}

@Composable fun AboutPage(onBack: () -> Unit, onSupport: () -> Unit) {
    // Compact one page (no scroll, no empty gaps): cards stretch to fill.
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.ArrowBack, "Back", tint = Ocean.Orange,
                modifier = Modifier.size(26.dp).clickable { onBack() })
            Spacer(Modifier.width(12.dp))
            Column {
                T("About developer", 20, Ocean.Text, true)
                T("BlockOn · Break your addiction", 12, Ocean.Muted)
            }
        }
        // 1) Profile
        CompactCardO(Modifier.weight(1.15f)) {
            Column(Modifier.fillMaxWidth().weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                DeveloperPhoto(84, 3)
                Spacer(Modifier.height(10.dp))
                T("Miskatul Islam Miskat", 21, Ocean.Text, true)
                T("Student · Learner · Tech Enthusiast", 13, Ocean.Orange, true)
                Spacer(Modifier.height(6.dp))
                T("I build simple, useful apps for students — BlockOn for focus, MCQix for HSC prep.",
                    13, Ocean.Muted)
            }
        }
        // 2) Website + social
        CompactCardO(Modifier.weight(1f)) {
            T("Connect", 15, Ocean.Orange, true)
            Spacer(Modifier.weight(1f))
            PrimaryBtn("miskatulmiskat.pages.dev", Modifier.fillMaxWidth()) {
                openUrl(ctx, "https://miskatulmiskat.pages.dev/")
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostBtn("Facebook", Modifier.weight(1f), Ocean.Orange) { openUrl(ctx, "https://www.facebook.com/miskatulmiskatt") }
                GhostBtn("Instagram", Modifier.weight(1f), Ocean.Orange) { openUrl(ctx, "https://www.instagram.com/miskat_insta") }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostBtn("TikTok", Modifier.weight(1f), Ocean.Orange) { openUrl(ctx, "https://www.tiktok.com/@miskatul_miskat") }
                GhostBtn("Email", Modifier.weight(1f), Ocean.Orange) {
                    try { ctx.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:mail.miskatt@gmail.com"))) }
                    catch (_: Exception) { copyText(ctx, "mail.miskatt@gmail.com", "Email copied") }
                }
            }
            Spacer(Modifier.weight(1f))
        }
        // 3) MCQix + WhatsApp Channel + Support in one card
        CompactCardO(Modifier.weight(1.2f)) {
            Row(Modifier.fillMaxWidth().weight(1f).clickable { openUrl(ctx, "https://mcqix.pages.dev/") },
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.MenuBook, null, tint = Ocean.Orange, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    T("MCQix – HSC Prep App", 15, Ocean.Text, true)
                    T("HSC MCQ + CQ practice — free.", 12, Ocean.Muted)
                }
                Icon(Icons.Filled.ChevronRight, null, tint = Ocean.Orange, modifier = Modifier.size(22.dp))
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Ocean.Orange.copy(alpha = .14f)))
            Row(Modifier.fillMaxWidth().weight(1f)
                .clickable { openUrl(ctx, "https://whatsapp.com/channel/0029Vb9hs0ZAInPjTiDNqH3X") },
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Campaign, null, tint = Ocean.Orange, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    T("WhatsApp Channel", 15, Ocean.Text, true)
                    T("BlockOn and app updates.", 12, Ocean.Muted)
                }
                Icon(Icons.Filled.ChevronRight, null, tint = Ocean.Orange, modifier = Modifier.size(22.dp))
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Ocean.Orange.copy(alpha = .14f)))
            Row(Modifier.fillMaxWidth().weight(1f).clickable { onSupport() },
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Favorite, null, tint = Ocean.Orange, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    T("Support BlockOn ❤️", 15, Ocean.Text, true)
                    T("Free for everyone. No ads.", 12, Ocean.Muted)
                }
                Icon(Icons.Filled.ChevronRight, null, tint = Ocean.Orange, modifier = Modifier.size(22.dp))
            }
        }
        T("BlockOn 4.5.1 · Break your addiction", 12, Ocean.Muted,
            modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable fun GuidePage(onBack: () -> Unit) {
    val steps = listOf(
        "Dive" to "Focus only, always Strict. Turn the Depth Dial and hold Hold to Dive for 1 second. A Strict dive cannot be paused or ended early.",
        "Study" to "Goal, exam countdown and manual time. Only Study sessions count as study time. Study dives are always Strict too.",
        "Bag" to "Phone is always allowed. Add up to 4 apps that stay open during a dive.",
        "Shield" to "Routines, app limits, websites, Reels/Shorts and the 5-second pause. Routines, websites and Reels/Shorts block in Strict mode, even outside a dive.",
        "Stats" to "Study time, goal chart, calendar and sessions. Download or share your weekly report card.",
        "Achievement" to "Daily, weekly and monthly study badges. Meet the creator and Support live here.",
        "Landscape timer" to "Flip clock for study and focus. Controls hide; tap to show them.")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.ArrowBack, "Back", tint = Ocean.Orange,
                modifier = Modifier.size(26.dp).clickable { onBack() })
            Spacer(Modifier.width(12.dp)); T("App guide", 22, Ocean.Text, true)
        }
        steps.forEach { (t, d) -> CompactCardO { T(t, 15, Ocean.Orange, true); T(d, 13, Ocean.Muted) } }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable fun SettingsPage(onBack: () -> Unit, onPage: (String) -> Unit, bump: () -> Unit) {
    val ctx = LocalContext.current
    var pinUnlocked by remember { mutableStateOf(Prefs.pinHash(ctx).isEmpty()) }
    var showPin by remember { mutableStateOf<String?>(null) } // unlock, set, remove
    if (!pinUnlocked) {
        var tick by remember { mutableStateOf(0) }
        LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } }
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            LogoImage(56)
            Spacer(Modifier.height(12.dp))
            T("Settings locked", 22, Ocean.Text, true)
            Spacer(Modifier.height(14.dp))
            PrimaryBtn("Enter PIN", Modifier.fillMaxWidth()) { showPin = "unlock" }
            Spacer(Modifier.height(8.dp))
            GhostBtn("Back", color = Ocean.Orange) { onBack() }
            val waitUntil = Prefs.getLong(ctx, "pinResetAt")
            Spacer(Modifier.height(14.dp))
            if (waitUntil > System.currentTimeMillis())
                T("PIN reset available in ${((waitUntil - System.currentTimeMillis()) / 3600000) + 1} hours", 13, Ocean.Danger)
            else if (waitUntil > 0) PrimaryBtn("Reset PIN now", Modifier.fillMaxWidth()) {
                Prefs.setPin(ctx, ""); Prefs.setLong(ctx, "pinResetAt", 0); pinUnlocked = true; toast(ctx, "PIN removed")
            } else GhostBtn("Forgot PIN", color = Ocean.Orange) {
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
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.ArrowBack, "Back", tint = Ocean.Orange,
                modifier = Modifier.size(26.dp).clickable { onBack() })
            Spacer(Modifier.width(12.dp)); T("Settings", 24, Ocean.Text, true)
        }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            T("Permissions", 16, Ocean.Orange, true)
            CompactCardO {
                val names = listOf("Accessibility", "Usage access", "Display over other apps",
                    "Notifications", "Alarms and reminders", "Battery unrestricted")
                val states = Perms.all(ctx)
                names.forEachIndexed { i, name ->
                    CompactRow(name, if (states[i]) "Allowed ✓" else "Not allowed") {
                        if (!states[i]) SmallBtn("Fix", Ocean.Orange) { openPermission(ctx, i) }
                        else Icon(Icons.Filled.CheckCircle, null, tint = Ocean.Orange, modifier = Modifier.size(20.dp))
                    }
                }
            }

            T("Daily study goal", 16, Ocean.Orange, true)
            CompactCardO {
                var goal by remember { mutableStateOf(Prefs.getInt(ctx, "dailyGoalMin", 0)) }
                var showGoal by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().clickable { showGoal = true }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T(if (goal > 0) fmtMin(goal) + " a day" else "No daily goal set", 20, Ocean.Text, true)
                        T("Tap to change", 13, Ocean.Muted)
                    }
                    T("✎", 18, Ocean.Orange, true)
                }
                if (showGoal) WaveSelectSheet("Daily goal", goal, 0, 480, "min", Ocean.Orange,
                    listOf(60, 120, 180, 240, 300, 360), { showGoal = false }) {
                    goal = it; Prefs.setInt(ctx, "dailyGoalMin", it); showGoal = false
                    toast(ctx, if (it > 0) "Goal saved: ${fmtMin(it)} a day" else "Goal cleared"); bump()
                }
            }

            T("Exam", 16, Ocean.Orange, true)
            CompactCardO {
                var examName by remember { mutableStateOf(Prefs.getStr(ctx, "examName")) }
                var examMs by remember { mutableStateOf(Prefs.study(ctx).getLong("examDateMs", 0)) }
                RoundedFieldO("Exam name", examName) { examName = it }
                Spacer(Modifier.height(8.dp))
                GhostBtn(if (examMs > 0) "Date: ${SimpleDateFormat("d MMM yyyy", Locale.US).format(Date(examMs))}"
                         else "Pick exam date", Modifier.fillMaxWidth(), Ocean.Orange) {
                    val cal = Calendar.getInstance(); if (examMs > 0) cal.timeInMillis = examMs
                    DatePickerDialog(ctx, { _, y, m, d ->
                        examMs = Calendar.getInstance().apply { set(y, m, d, 9, 0, 0) }.timeInMillis
                    }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
                }
                if (examMs > 0) {
                    Spacer(Modifier.height(6.dp))
                    val days = ((examMs - System.currentTimeMillis()) / 86400000).toInt()
                    T(when {
                        days < 0 -> "Exam date passed"
                        days == 0 -> "${examName.ifBlank { "Exam" }} is today"
                        days == 1 -> "${examName.ifBlank { "Exam" }} in 1 day"
                        else -> "${examName.ifBlank { "Exam" }} in $days days"
                    }, 13, Ocean.Orange, true)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PrimaryBtn("Save exam", Modifier.weight(1f)) {
                        if (examMs <= 0) toast(ctx, "Pick the exam date first")
                        else {
                            Prefs.setStr(ctx, "examName", examName.trim())
                            Prefs.study(ctx).edit().putLong("examDateMs", examMs).apply()
                            toast(ctx, "Exam saved"); bump()
                        }
                    }
                    if (examMs > 0 || examName.isNotBlank()) SmallBtn("Remove", Ocean.Danger) {
                        examName = ""; examMs = 0
                        Prefs.setStr(ctx, "examName", ""); Prefs.study(ctx).edit().remove("examDateMs").apply(); bump()
                    }
                }
            }

            T("Security", 16, Ocean.Orange, true)
            CompactCardO {
                if (Prefs.pinHash(ctx).isEmpty())
                    PrimaryBtn("Set 4-digit PIN", Modifier.fillMaxWidth()) { showPin = "set" }
                else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PrimaryBtn("Change PIN", Modifier.weight(1f)) { showPin = "set" }
                    SmallBtn("Remove PIN", Ocean.Danger) { showPin = "remove" }
                }
            }

            T("Reminders & haptics", 16, Ocean.Orange, true)
            CompactCardO {
                var routine by remember { mutableStateOf(Prefs.getBool(ctx, "remindRoutine", true)) }
                CompactRow("Routine alerts") {
                    OceanSwitch(routine) { routine = it; Prefs.setBool(ctx, "remindRoutine", it) }
                }
                var done by remember { mutableStateOf(Prefs.getBool(ctx, "remindDone", true)) }
                CompactRow("Session done alert") {
                    OceanSwitch(done) { done = it; Prefs.setBool(ctx, "remindDone", it) }
                }
                var haptics by remember { mutableStateOf(Prefs.getBool(ctx, "haptics", true)) }
                CompactRow("Haptics") {
                    OceanSwitch(haptics) { haptics = it; Prefs.setBool(ctx, "haptics", it) }
                }
            }

            T("Data", 16, Ocean.Orange, true)
            CompactCardO {
                T("Everything in one file — save it to Google Drive free, import anytime.", 14, Ocean.Muted)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryBtn("Export backup", Modifier.weight(1f)) { exportLauncher.launch("blockon-backup.json") }
                    GhostBtn("Import backup", Modifier.weight(1f), Ocean.Orange) {
                        importLauncher.launch(arrayOf("application/json", "text/plain"))
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (Prefs.sessionActive(ctx)) T("Reset is not available during a Strict dive.", 13, Ocean.Danger, true)
                else {
                    HoldButton("Hold to reset all data", 3, danger = true, heightDp = 46) {
                        Prefs.resetAll(ctx); toast(ctx, "All data reset"); bump(); onBack()
                    }
                }
            }

            T("More", 16, Ocean.Orange, true)
            CompactCardO {
                CompactRow("App guide") { SmallBtn("Open", Ocean.Orange) { onPage("Guide") } }
                CompactRow("About developer") { SmallBtn("Open", Ocean.Orange) { onPage("About") } }
                CompactRow("Support BlockOn") { SmallBtn("Open", Ocean.Orange) { onPage("Support") } }
                CompactRow("Version", "4.5.1") {}
            }
            Spacer(Modifier.height(20.dp))
        }
    }
    if (showPin != null) PinSheet(showPin!!, onDone = { showPin = null; bump() })
}

@Composable fun PinSheet(mode: String, onDone: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    Sheet(when (mode) { "set" -> "Set 4-digit PIN"; "remove" -> "Enter PIN to remove"; else -> "Enter PIN" },
        { onDone(false) }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            repeat(4) { i ->
                Box(Modifier.size(16.dp).clip(CircleShape)
                    .background(if (i < pin.length) Ocean.Orange else Ocean.Muted.copy(alpha = .35f)))
                Spacer(Modifier.width(14.dp))
            }
        }
        if (error.isNotEmpty()) T(error, 13, Ocean.Danger, true, Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(14.dp))
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "⌫")).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { d ->
                    Box(Modifier.size(64.dp).clip(CircleShape)
                        .background(if (d.isEmpty()) Color.Transparent else Ocean.Bg)
                        .clickable(enabled = d.isNotEmpty()) {
                            when (d) {
                                "⌫" -> pin = pin.dropLast(1)
                                else -> if (pin.length < 4) {
                                    pin += d
                                    if (pin.length == 4) {
                                        when (mode) {
                                            "set" -> { Prefs.setPin(ctx, pin); toast(ctx, "PIN set"); onDone(true) }
                                            "remove" -> if (Prefs.checkPin(ctx, pin)) {
                                                Prefs.setPin(ctx, ""); toast(ctx, "PIN removed"); onDone(true)
                                            } else { error = "Wrong PIN"; pin = "" }
                                            else -> if (Prefs.checkPin(ctx, pin)) onDone(true)
                                                else { error = "Wrong PIN"; pin = "" }
                                        }
                                    }
                                }
                            }
                        }, contentAlignment = Alignment.Center) { T(d, 24, Ocean.Text, true) }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
