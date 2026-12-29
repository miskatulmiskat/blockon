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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.miskatul.blockon.ui.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

// ---------- Compact shared bits (Achievement / About / Settings) ----------

@Composable private fun CompactCardO(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null,
                                   content: @Composable ColumnScope.() -> Unit) {
    var m = modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ocean.Card)
        .border(1.dp, Ocean.Border, RoundedCornerShape(20.dp))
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
            focusedBorderColor = Ocean.Orange, unfocusedBorderColor = Ocean.Border,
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

/** Compact badge label: 30m, 1.5h, 365h. */
private fun badgeLabel(min: Int): String = when {
    min < 60 -> "${min}m"
    min % 60 == 0 -> "${min / 60}h"
    else -> String.format(Locale.US, "%.1fh", min / 60f).replace(".0h", "h")
}

@Composable private fun AchievementBadge(label: String, needMin: Int, unlocked: Boolean, tier: Int) {
    val ring = listOf(Ocean.Muted, Ocean.Text, Ocean.Orange, Ocean.DeepOrange)[tier]
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(48.dp).clip(CircleShape)
            .background(if (unlocked) Ocean.Orange else Ocean.Card)
            .border(2.dp, if (unlocked) ring else Ocean.Border, CircleShape),
            contentAlignment = Alignment.Center) {
            Box(Modifier.size(37.dp).clip(CircleShape)
                .border(1.dp, Ocean.Border, CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(if (unlocked) Icons.Filled.EmojiEvents else Icons.Filled.Lock,
                    if (unlocked) "$label badge unlocked" else "$label badge locked",
                    tint = if (unlocked) Ocean.OnOrange else Ocean.Muted.copy(alpha = .75f),
                    modifier = Modifier.size(if (unlocked) 21.dp else 17.dp))
            }
        }
        Spacer(Modifier.height(3.dp))
        T(badgeLabel(needMin), 10, if (unlocked) Ocean.Orange else Ocean.Muted, true)
    }
}

@Composable fun OceanTab(onPage: (String) -> Unit) {
    // Achievement: Daily / Weekly / Monthly badges, full page.
    // The highest Daily badge IS the daily target; every badge is a
    // proportion of it (1/4, 1/2, 3/4, 1x), scaled by 7 for Weekly
    // and 30 for Monthly. No goal -> 2h/day fallback, said plainly.
    // Meet the creator is the focus card; Support stays below it.
    val ctx = LocalContext.current
    var resumeTick by remember { mutableStateOf(0) }
    OnResumeEffect { resumeTick++ }
    val goalMin = Prefs.getInt(ctx, "dailyGoalMin", 0)
    val targetMin = if (goalMin > 0) goalMin else 120
    val rows = remember(targetMin, resumeTick) {
        fun studySum(days: Int): Long = (0 until days).sumOf { offset ->
            val c = Calendar.getInstance().apply { add(Calendar.DATE, -offset) }
            Prefs.dailyMs(ctx, Prefs.dayKey(c.timeInMillis), true)
        }
        listOf("Daily" to 1, "Weekly" to 7, "Monthly" to 30).map { (label, days) ->
            Triple(label, studySum(days),
                listOf(0.25, 0.5, 0.75, 1.0).map { f ->
                    Math.round(targetMin * days * f).toInt().coerceAtLeast(1)
                })
        }
    }
    // Earned badges stay earned: Daily/Weekly/Monthly totals are
    // rolling windows, so persist unlocked badge ids ("Daily-0"...)
    // in "achievementUnlocked" and union with what totals earn now.
    var persistedBadges by remember(resumeTick) {
        mutableStateOf(Prefs.getSet(ctx, "achievementUnlocked"))
    }
    val earnedNow = rows.flatMap { (label, totalMs, thresholds) ->
        thresholds.mapIndexedNotNull { tier, need ->
            if (totalMs >= need * 60000L) "$label-$tier" else null
        }
    }.toSet()
    LaunchedEffect(earnedNow) {
        val merged = persistedBadges + earnedNow
        if (merged.size != persistedBadges.size) {
            Prefs.setSet(ctx, "achievementUnlocked", merged)
            persistedBadges = merged.toMutableSet()
        }
    }
    val unlockedBadges = persistedBadges + earnedNow
    val unlockedCount = unlockedBadges.size.coerceAtMost(12)
    val periodIcons = listOf(Icons.Filled.Whatshot, Icons.Filled.DateRange,
        Icons.Filled.CalendarMonth)
    Column(Modifier.fillMaxSize()) {
        Header("Achievement", onPage)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp).padding(bottom = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Summary hero
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                .background(Ocean.Card)
                .border(1.dp, Ocean.Border, RoundedCornerShape(22.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(56.dp).clip(CircleShape)
                    .background(SolidColor(Ocean.Orange)),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.EmojiEvents, null, tint = Ocean.OnOrange,
                        modifier = Modifier.size(30.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    T("$unlockedCount / 12 badges", 21, Ocean.Text, true)
                    T(if (goalMin > 0) "From your daily goal · ${fmtMin(goalMin)}/day"
                      else "Set a daily goal in Settings · showing ${fmtMin(targetMin)}/day",
                        12, Ocean.Muted)
                    Spacer(Modifier.height(7.dp))
                    Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(999.dp))
                        .background(Ocean.Text.copy(alpha = .12f))) {
                        Box(Modifier.fillMaxWidth(unlockedCount / 12f).fillMaxHeight()
                            .clip(RoundedCornerShape(999.dp))
                            .background(Ocean.DeepOrange))
                    }
                }
            }
            // One compact card per period: label + progress left, medals right.
            rows.forEachIndexed { index, (label, totalMs, thresholds) ->
                val nextNeed = thresholds.withIndex()
                    .firstOrNull { (tier, need) ->
                        totalMs < need * 60000L && "$label-$tier" !in unlockedBadges
                    }?.value
                val progress = if (nextNeed == null) 1f
                    else (totalMs.toFloat() / (nextNeed * 60000f)).coerceIn(0f, 1f)
                Row(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(20.dp))
                    .background(Ocean.Card)
                    .border(1.dp, Ocean.Border, RoundedCornerShape(20.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.width(84.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(periodIcons[index], null, tint = Ocean.Orange,
                                modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            T(label, 15, Ocean.Text, true)
                        }
                        Spacer(Modifier.height(3.dp))
                        T(fmtMs(totalMs), 12, Ocean.Orange, true)
                        Spacer(Modifier.height(6.dp))
                        Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(999.dp))
                            .background(Ocean.Text.copy(alpha = .1f))) {
                            Box(Modifier.fillMaxWidth(progress).fillMaxHeight()
                                .clip(RoundedCornerShape(999.dp)).background(Ocean.DeepOrange))
                        }
                        Spacer(Modifier.height(4.dp))
                        T(if (nextNeed == null) "All unlocked 🎉" else "Next ${badgeLabel(nextNeed)}",
                            10, Ocean.Muted, true)
                    }
                    Spacer(Modifier.width(8.dp))
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        thresholds.forEachIndexed { tier, needMin ->
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                AchievementBadge(label, needMin,
                                    "$label-$tier" in unlockedBadges, tier)
                            }
                        }
                    }
                }
            }
            // Meet the creator is the focus card; Support below it,
            // same page. Together with the three period cards
            // (weight-filled) the page is full, no scroll, no gap.
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))
                .background(Ocean.Card)
                .border(1.dp, Ocean.Border, RoundedCornerShape(22.dp))
                .padding(horizontal = 16.dp, vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth().clickable { onPage("About") }.padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    DeveloperPhoto(64, 3)
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        T("Meet the creator", 19, Ocean.Text, true)
                        Spacer(Modifier.height(2.dp))
                        T("Miskatul Islam Miskat", 14, Ocean.Orange, true)
                        T("Student · Learner · Tech Enthusiast", 12, Ocean.Muted)
                    }
                    Box(Modifier.size(34.dp).clip(CircleShape)
                        .background(Ocean.Card)
                        .border(1.dp, Ocean.Border, CircleShape),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.ChevronRight, null, tint = Ocean.Orange,
                            modifier = Modifier.size(22.dp))
                    }
                }
                Box(Modifier.fillMaxWidth().height(1.dp).background(Ocean.Card))
                Row(Modifier.fillMaxWidth().clickable { onPage("Support") }.padding(vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp).clip(CircleShape)
                        .background(Ocean.Card),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Favorite, null, tint = Ocean.Orange, modifier = Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        T("Support BlockOn ❤️", 16, Ocean.Text, true)
                        T("Free for everyone. No ads.", 12, Ocean.Muted)
                    }
                    Icon(Icons.Filled.ChevronRight, null, tint = Ocean.Orange, modifier = Modifier.size(22.dp))
                }
            }
        }
    }
}

@Composable fun SupportPage(onBack: () -> Unit) {
    // Compact donation page: why, how, then bKash / Nagad / Rocket —
    // every method uses the same number, Prefs.DONATION (01788576615).
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clickable { onBack() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.ArrowBack, "Back", tint = Ocean.Orange, modifier = Modifier.size(28.dp))
            }
            Spacer(Modifier.width(12.dp)); T("Support BlockOn", 24, Ocean.Text, true)
        }
        CompactCardO {
            Row(verticalAlignment = Alignment.CenterVertically) {
                LogoImage(44); Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    T("Why donate?", 16, Ocean.Text, true)
                    Text("BlockOn is free for everyone — no ads, no locked features. " +
                        "A small donation helps keep it free and updated ❤️",
                        color = Ocean.Muted, fontSize = 13.sp, fontFamily = SpaceGrotesk, lineHeight = 18.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            T("How: 1. Copy the number  2. Open the app or dial the code  3. Send Money, paste, enter any amount, confirm.",
                13, Ocean.Orange, true)
        }
        SupportCard("bKash", "*247#", "com.bKash.customerapp")
        SupportCard("Nagad", "*167#", "com.konasl.nagad")
        SupportCard("Rocket", "*322#", "com.dbbl.mbs.apps.main")
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
            .background(Ocean.Card)
            .border(1.dp, Ocean.Border, RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Shield, null, tint = Ocean.Orange, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(9.dp))
            T("BlockOn never asks for your PIN or OTP.", 14, Ocean.Orange, true)
        }
    }
}

@Composable fun SupportCard(method: String, code: String, pkg: String?) {
    val ctx = LocalContext.current
    var copied by remember { mutableStateOf(false) }
    CompactCardO {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T(method, 17, Ocean.Text, true)
                T("Send Money · $code", 12, Ocean.Orange, true)
            }
            T(Prefs.DONATION, 21, Ocean.Orange, true)
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SmallBtn(if (copied) "✓ Copied" else "Copy number", Ocean.Orange) {
                copyText(ctx, Prefs.DONATION); copied = true
            }
            val launch = pkg?.let { ctx.packageManager.getLaunchIntentForPackage(it) }
            if (launch != null) SmallBtn("Open $method app", Ocean.Orange) { ctx.startActivity(launch) }
            // USSD is a real control: opens the dialer with the code filled.
            SmallBtn("Dial $code", Ocean.Orange) {
                try {
                    ctx.startActivity(Intent(Intent.ACTION_DIAL,
                        Uri.parse("tel:" + Uri.encode(code))))
                } catch (_: Exception) { toast(ctx, "No dialer app found") }
            }
        }
    }
}

@Composable fun AboutPage(onBack: () -> Unit, onSupport: () -> Unit) {
    // Scrollable with natural card heights, so no text is clipped on
    // small screens or large font sizes.
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        .padding(horizontal = 16.dp).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clickable { onBack() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.ArrowBack, "Back", tint = Ocean.Orange, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column {
                T("About developer", 20, Ocean.Text, true)
                T("BlockOn · Break your addiction", 12, Ocean.Muted)
            }
        }
        // 1) Profile
        CompactCardO {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                DeveloperPhoto(96, 3)
                Spacer(Modifier.height(12.dp))
                Text("Miskatul Islam Miskat", color = Ocean.Text, fontSize = 22.sp,
                    fontFamily = SpaceGrotesk, fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center, lineHeight = 27.sp)
                Spacer(Modifier.height(4.dp))
                Box(Modifier.clip(RoundedCornerShape(999.dp))
                    .background(Ocean.Card)
                    .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp)) {
                    T("Student · Learner · Tech Enthusiast", 12, Ocean.Orange, true)
                }
                Spacer(Modifier.height(10.dp))
                Text("I build simple, useful apps for students — BlockOn for focus " +
                    "and study discipline, MCQix for HSC prep.",
                    color = Ocean.Muted, fontSize = 14.sp, fontFamily = SpaceGrotesk,
                    textAlign = TextAlign.Center, lineHeight = 20.sp,
                    modifier = Modifier.padding(horizontal = 8.dp))
            }
        }
        // 2) Website + social
        CompactCardO {
            T("Connect", 15, Ocean.Orange, true)
            Spacer(Modifier.height(12.dp))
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
        }
        // 3) MCQix + WhatsApp Channel + Support in one card
        CompactCardO {
            Row(Modifier.fillMaxWidth().clickable { openUrl(ctx, "https://mcqix.pages.dev/") }
                .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.MenuBook, null, tint = Ocean.Orange, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    T("MCQix – HSC Prep App", 15, Ocean.Text, true)
                    T("HSC MCQ + CQ practice — free.", 12, Ocean.Muted)
                }
                Icon(Icons.Filled.ChevronRight, null, tint = Ocean.Orange, modifier = Modifier.size(22.dp))
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Ocean.Card))
            Row(Modifier.fillMaxWidth()
                .clickable { openUrl(ctx, "https://whatsapp.com/channel/0029Vb9hs0ZAInPjTiDNqH3X") }
                .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Campaign, null, tint = Ocean.Orange, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    T("WhatsApp Channel", 15, Ocean.Text, true)
                    T("BlockOn and app updates.", 12, Ocean.Muted)
                }
                Icon(Icons.Filled.ChevronRight, null, tint = Ocean.Orange, modifier = Modifier.size(22.dp))
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Ocean.Card))
            Row(Modifier.fillMaxWidth().clickable { onSupport() }.padding(vertical = 10.dp),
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
        T("BlockOn ${BuildConfig.VERSION_NAME} · Break your addiction", 12, Ocean.Muted,
            modifier = Modifier.align(Alignment.CenterHorizontally))
    }
}

@Composable fun GuidePage(onBack: () -> Unit) {
    val steps = listOf(
        "Focus" to "Timer, Pomodoro and Stopwatch in one section. Timer is a strict focus session; Start Study opens the permanent focus page — Bag apps only, no Home/Back/Recents, Stop studying is the only exit; the floating back-to-focus pill over Bag apps returns to focus. Goal, Add time and Study Table live here; exam days are the header pill, streak and Settings are in Stats.",
        "Bag" to "Phone is always allowed. Add up to 4 apps that stay open during focus.",
        "Shield" to "Routines, app limits with unlimited Cycle hour+minute, websites, Reels/Shorts with its own Cycle, and the 10-second pause. Turning a blocker off waits 5 minutes (not Routine). Emergency: 1 key/day = 15 min fully free; Sleeping keys 2/week = 1h with Reels/Website still blocked. Routines, websites and Reels/Shorts block even outside a focus session.",
        "Stats" to "Study time, goal chart and calendar. Download or share your weekly report card.",
        "Achievement" to "Daily, weekly and monthly study badges from your daily goal — the top daily badge is your daily target. Meet the creator and Support live here.",
        "Study Table" to "Landscape flip timer for study and focus. Tap to show Stop & Save; it hides again.")
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clickable { onBack() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.ArrowBack, "Back", tint = Ocean.Orange, modifier = Modifier.size(26.dp))
            }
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
                T("PIN reset available in ${((waitUntil - System.currentTimeMillis()) / 3600000) + 1} hours", 13, Ocean.Orange)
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
        if (uri != null && lockRunning(ctx)) toast(ctx, "Locked while routine / focus is running")
        else if (uri != null) try {
            val text = ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.readText() ?: ""
            if (Prefs.importJson(ctx, text)) { toast(ctx, "Backup imported"); bump() } else toast(ctx, "Invalid backup file")
        } catch (_: Exception) { toast(ctx, "Import failed") }
    }
    var resumeTick by remember { mutableStateOf(0) }
    OnResumeEffect { resumeTick++ } // permission states refresh on return
    val settingsLocked = lockRunning(ctx)
    if (resumeTick < 0) T("", 1)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(48.dp).clickable { onBack() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.ArrowBack, "Back", tint = Ocean.Orange, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.width(12.dp)); T("Settings", 24, Ocean.Text, true)
        }
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            T("Permissions", 16, Ocean.Orange, true)
            CompactCardO {
                val names = listOf("Accessibility", "Usage access", "Display over other apps",
                    "Notifications", "Alarms and reminders", "Battery unrestricted")
                val whys = listOf("Blocks apps, websites and Reels",
                    "App limits and foreground check", "Lock cover over Home",
                    "Session and routine alerts", "Routines start and end on time",
                    "Stops the phone killing BlockOn")
                val states = Perms.all(ctx)
                val missingCritical = names.take(3).filterIndexed { i, _ -> !states[i] }
                if (missingCritical.isNotEmpty()) {
                    T("⚠ Blocking is off — allow: ${missingCritical.joinToString(", ")}",
                        14, Ocean.DeepOrange, true)
                    Spacer(Modifier.height(6.dp))
                }
                names.forEachIndexed { i, name ->
                    CompactRow(name, if (states[i]) "${whys[i]} · Allowed ✓"
                                     else "${whys[i]} · Not allowed") {
                        if (!states[i]) SmallBtn("Fix", Ocean.Orange) { openPermission(ctx, i) }
                        else Icon(Icons.Filled.CheckCircle, null, tint = Ocean.Orange, modifier = Modifier.size(20.dp))
                    }
                }
                CompactRow("Uninstall protection (Device Admin)",
                    if (Perms.deviceAdmin(ctx)) "On ✓ — cannot be uninstalled" else "Off — tap Fix to stop uninstall") {
                    if (!Perms.deviceAdmin(ctx)) SmallBtn("Fix", Ocean.Orange) { openPermission(ctx, 6) }
                    else Icon(Icons.Filled.CheckCircle, null, tint = Ocean.Orange, modifier = Modifier.size(20.dp))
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
                    }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
                        datePicker.minDate = Calendar.getInstance().apply {
                            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                        }.timeInMillis
                    }.show()
                }
                if (examMs > 0) {
                    Spacer(Modifier.height(6.dp))
                    // Same calendar-day calc as the header pill.
                    val days = examDaysLeft(examMs)
                    T(when {
                        days < 0 -> "Exam date passed"
                        days == 0 -> "${examName.ifBlank { "Exam" }} is today"
                        days == 1 -> "${examName.ifBlank { "Exam" }} in 1 day"
                        else -> "${examName.ifBlank { "Exam" }} in $days days"
                    }, 13, Ocean.Orange, true)
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GhostBtn("Save exam", Modifier.weight(1f), Ocean.Orange) {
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
                    GhostBtn("Set 4-digit PIN", Modifier.fillMaxWidth(), Ocean.Orange) { showPin = "set" }
                else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    GhostBtn("Change PIN", Modifier.weight(1f), Ocean.Orange) { showPin = "set" }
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
                if (settingsLocked) {
                    T("🔒 Import and reset are locked while routine / focus is running.",
                        13, Ocean.Orange, true)
                    Spacer(Modifier.height(10.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostBtn("Export backup", Modifier.weight(1f), Ocean.Orange) { exportLauncher.launch("blockon-backup.json") }
                    GhostBtn("Import backup", Modifier.weight(1f), Ocean.Orange) {
                        if (settingsLocked) toast(ctx, "Locked while routine / focus is running")
                        else importLauncher.launch(arrayOf("application/json", "text/plain"))
                    }
                }
                Spacer(Modifier.height(12.dp))
                if (!settingsLocked) {
                    HoldButton("Hold to reset all data", 3, danger = true, heightDp = 48) {
                        if (lockRunning(ctx)) toast(ctx, "Locked while routine / focus is running")
                        else { Prefs.resetAll(ctx); toast(ctx, "All data reset"); bump(); onBack() }
                    }
                }
            }

            T("More", 16, Ocean.Orange, true)
            CompactCardO {
                CompactRow("App guide") { SmallBtn("Open", Ocean.Orange) { onPage("Guide") } }
                CompactRow("About developer") { SmallBtn("Open", Ocean.Orange) { onPage("About") } }
                CompactRow("Support BlockOn") { SmallBtn("Open", Ocean.Orange) { onPage("Support") } }
                CompactRow("Version", BuildConfig.VERSION_NAME) {}
            }
            Spacer(Modifier.height(20.dp))
        }
    }
    if (showPin != null) PinSheet(showPin!!, onDone = { showPin = null; bump() })
}

@Composable fun PinSheet(mode: String, onDone: (Boolean) -> Unit) {
    val ctx = LocalContext.current
    var pin by remember { mutableStateOf("") }
    var firstPin by remember { mutableStateOf("") } // set mode: enter twice
    var error by remember { mutableStateOf("") }
    Sheet(when {
            mode == "set" && firstPin.isEmpty() -> "Set 4-digit PIN"
            mode == "set" -> "Confirm PIN"
            mode == "remove" -> "Enter PIN to remove"
            else -> "Enter PIN"
        }, { onDone(false) }) {
        if (mode == "set") T(
            if (firstPin.isEmpty()) "Enter a new PIN, then enter it again to confirm."
            else "Enter the same PIN again.", 13, Ocean.Muted,
            modifier = Modifier.align(Alignment.CenterHorizontally))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            repeat(4) { i ->
                Box(Modifier.size(16.dp).clip(CircleShape)
                    .background(if (i < pin.length) Ocean.Orange else Ocean.Muted.copy(alpha = .35f)))
                Spacer(Modifier.width(14.dp))
            }
        }
        if (error.isNotEmpty()) T(error, 13, Ocean.Orange, true, Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(14.dp))
        listOf(listOf("1", "2", "3"), listOf("4", "5", "6"), listOf("7", "8", "9"), listOf("", "0", "⌫")).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                row.forEach { d ->
                    Box(Modifier.size(64.dp).clip(CircleShape)
                        .background(if (d.isEmpty()) Ocean.Black.copy(alpha = 0f) else Ocean.Bg)
                        .clickable(enabled = d.isNotEmpty()) {
                            when (d) {
                                "⌫" -> pin = pin.dropLast(1)
                                else -> if (pin.length < 4) {
                                    pin += d
                                    if (pin.length == 4) {
                                        when (mode) {
                                            "set" -> when {
                                                firstPin.isEmpty() -> { firstPin = pin; pin = ""; error = "" }
                                                pin == firstPin -> {
                                                    Prefs.setPin(ctx, pin); toast(ctx, "PIN set"); onDone(true)
                                                }
                                                else -> {
                                                    error = "PINs did not match — start again"
                                                    firstPin = ""; pin = ""
                                                }
                                            }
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
