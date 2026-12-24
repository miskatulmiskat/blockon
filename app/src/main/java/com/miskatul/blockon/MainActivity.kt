package com.miskatul.blockon

import android.app.DatePickerDialog
import android.content.Intent
import android.media.*
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.miskatul.blockon.ui.*
import kotlinx.coroutines.delay
import java.util.*
import kotlin.math.*

object SoundPlayer {
    private var track: AudioTrack? = null
    private var thread: Thread? = null
    @Volatile private var running = false
    fun play(kind: String) {
        stop(); if (kind == "Off") return
        running = true
        thread = Thread {
            try {
                val rate = 22050
                val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT)
                val t = AudioTrack.Builder()
                    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(maxOf(minBuf, 8192)).build()
                track = t; t.play()
                var last = 0.0; var phase = 0.0; val rnd = Random(42)
                val buf = ShortArray(2048)
                while (running) {
                    for (i in buf.indices) {
                        phase += 1.0 / rate
                        val white = rnd.nextDouble() * 2 - 1
                        val alpha = when (kind) { "Rain" -> 0.25; "Waves" -> 0.03; else -> 0.008 }
                        last += alpha * (white - last)
                        val swell = when (kind) {
                            "Waves" -> 0.5 + 0.5 * sin(2 * PI * 0.12 * phase)
                            "Underwater" -> 0.6 + 0.4 * sin(2 * PI * 0.05 * phase)
                            else -> 1.0
                        }
                        val amp = when (kind) { "Rain" -> 9000; "Waves" -> 16000; else -> 20000 }
                        buf[i] = (last * amp * swell).toInt().coerceIn(-32767, 32767).toShort()
                    }
                    if (t.write(buf, 0, buf.size) < 0) break
                }
                t.stop(); t.release()
            } catch (_: Exception) {}
        }.apply { isDaemon = true; start() }
    }
    fun stop() { running = false; try { track?.stop() } catch (_: Exception) {}; track = null; thread = null }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.scheduleRoutines(this)
        if (Prefs.sessionRunning(this)) FocusService.start(this)
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Ocean.Orange, background = Ocean.Bg, surface = Ocean.Card)) { App() } }
    }
    override fun onResume() { super.onResume(); if (Prefs.sessionRunning(this)) FocusService.start(this) }
}

@Composable fun App() {
    val ctx = LocalContext.current
    var splash by remember { mutableStateOf(true) }
    var refresh by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { delay(if (Prefs.getBool(ctx, "reduceMotion")) 500 else 1400); splash = false }
    LaunchedEffect(Unit) { while (true) { delay(1000); refresh++ } }
    if (splash) { Splash(); return }
    if (!Prefs.getBool(ctx, "onboardDone")) { Onboarding { refresh++ }; return }
    MainShell(refresh) { refresh++ }
}

@Composable fun Splash() {
    val ctx = LocalContext.current
    OceanBg {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            LogoImage(96); Spacer(Modifier.height(16.dp))
            Misku(Mood.HAPPY, Modifier.size(130.dp), animate = !Prefs.getBool(ctx, "reduceMotion"))
            T("BlockOn", 36, Ocean.Text, true); T("Break your addiction", 16, Ocean.Aqua)
            Spacer(Modifier.height(24.dp)); T("by Miskatul Miskat", 13, Ocean.Muted)
        }
    }
}

@Composable fun Onboarding(done: () -> Unit) {
    val ctx = LocalContext.current
    var step by remember { mutableStateOf(Prefs.getInt(ctx, "onboardStep", 0)) }
    fun go(n: Int) { step = n; Prefs.setInt(ctx, "onboardStep", n) }
    fun finish() { Prefs.setBool(ctx, "onboardDone", true); done() }
    OceanBg {
        Column(Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(24.dp))
            when {
                step == 0 -> {
                    Misku(Mood.HAPPY, Modifier.size(170.dp))
                    T("Hi, I'm Misku!", 30, Ocean.Text, true)
                    T("Welcome to BlockOn. Let's dive together.", 16, Ocean.Muted)
                    Spacer(Modifier.height(28.dp))
                    PrimaryBtn("Let's dive", Modifier.fillMaxWidth()) { go(1) }
                    GhostBtn("Skip setup") { finish() }
                }
                step in 1..3 -> {
                    val slides = listOf(
                        Triple(Mood.HAPPY, "Block distractions", "Dive into focus. Distracting apps stay on the surface."),
                        Triple(Mood.CHEER, "Track your study", "Subjects, streaks and a calendar that grows with you."),
                        Triple(Mood.LOVE, "Grow your ocean", "Study hours unlock sea creatures in your Ocean."))
                    val s = slides[step - 1]
                    Misku(s.first, Modifier.size(170.dp))
                    T(s.second, 28, Ocean.Text, true); T(s.third, 16, Ocean.Muted)
                    Spacer(Modifier.height(20.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        repeat(3) { i -> Box(Modifier.size(if (i == step - 1) 22.dp else 8.dp, 8.dp).clip(RoundedCornerShape(99.dp)).background(if (i == step - 1) Ocean.Orange else Ocean.Muted.copy(alpha = .4f))) }
                    }
                    Spacer(Modifier.height(28.dp))
                    PrimaryBtn(if (step == 3) "Set up permissions" else "Continue", Modifier.fillMaxWidth()) { go(step + 1) }
                    Row { GhostBtn("Back") { go(step - 1) }; Spacer(Modifier.width(12.dp)); GhostBtn("Skip") { go(10) } }
                }
                step in 4..9 -> PermissionStep(step - 4, onNext = { go(step + 1) }, onSkip = { go(step + 1) })
                step == 10 -> {
                    T("Choose your bag", 26, Ocean.Text, true)
                    T("Phone is always allowed. Add up to 4 apps.", 15, Ocean.Muted)
                    Spacer(Modifier.height(14.dp)); BagEditor()
                    Spacer(Modifier.height(16.dp))
                    PrimaryBtn("Continue", Modifier.fillMaxWidth()) { go(11) }
                    GhostBtn("Skip") { go(11) }
                }
                step == 11 -> {
                    var goal by remember { mutableStateOf(Prefs.getInt(ctx, "dailyGoalMin", 0).toString()) }
                    T("Your study goal", 26, Ocean.Text, true)
                    T("Daily goal in minutes. You can skip and set it later.", 15, Ocean.Muted)
                    Spacer(Modifier.height(14.dp)); NumField("Daily goal minutes", goal) { goal = it }
                    Spacer(Modifier.height(12.dp)); ExamRow()
                    Spacer(Modifier.height(16.dp))
                    PrimaryBtn("Save and continue", Modifier.fillMaxWidth()) { Prefs.setInt(ctx, "dailyGoalMin", goal.toIntOrNull() ?: 0); go(12) }
                    GhostBtn("Skip") { go(12) }
                }
                else -> {
                    Misku(Mood.CHEER, Modifier.size(170.dp))
                    T("Ready for a first dive?", 26, Ocean.Text, true)
                    T("A gentle 5-minute dive to feel how it works.", 15, Ocean.Muted)
                    Spacer(Modifier.height(24.dp))
                    PrimaryBtn("Start 5-minute dive", Modifier.fillMaxWidth()) {
                        Prefs.startSession(ctx, 5, false, "", false, false); finish()
                    }
                    GhostBtn("Skip for now") { finish() }
                }
            }
        }
    }
}

@Composable fun PermissionStep(index: Int, onNext: () -> Unit, onSkip: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(800); tick++ } }
    val names = listOf("Accessibility", "Usage access", "Display over other apps", "Notifications", "Alarms and reminders", "Battery unrestricted")
    val reasons = listOf(
        "BlockOn reads which app or website is on screen so it can block distractions. Nothing leaves your phone.",
        "See how long you use apps, so daily limits work.",
        "Show the calm block screen over distracting apps.",
        "Session, routine and break alerts.",
        "Routines and sessions end on time, even when the phone sleeps.",
        "Keep BlockOn running in the background so blocking does not stop.")
    val granted = Perms.all(ctx)[index]
    Misku(if (granted) Mood.CHEER else Mood.HAPPY, Modifier.size(130.dp))
    T(names[index], 26, Ocean.Text, true)
    T(reasons[index], 15, Ocean.Muted)
    if (index == 0) {
        Spacer(Modifier.height(10.dp))
        OceanCard { T("If Accessibility is greyed out (Android 13+ APK install): tap the switch once, then App info → ⋮ → Allow restricted settings, then come back here.", 14, Ocean.Aqua) }
    }
    val brand = android.os.Build.MANUFACTURER.lowercase()
    if (index == 5 && brand in listOf("xiaomi", "oppo", "vivo", "huawei", "samsung", "redmi", "realme")) {
        Spacer(Modifier.height(10.dp))
        OceanCard { T("On ${android.os.Build.MANUFACTURER}: also allow Autostart / background running for BlockOn in battery settings, so ${brand} does not stop it.", 14, Ocean.Aqua) }
    }
    Spacer(Modifier.height(16.dp))
    if (granted) { T("✓ Allowed", 18, Ocean.Aqua, true); Spacer(Modifier.height(12.dp)) }
    else PrimaryBtn("Allow", Modifier.fillMaxWidth()) { openPermission(ctx, index) }
    Spacer(Modifier.height(10.dp))
    PrimaryBtn(if (granted) "Continue" else "Continue anyway", Modifier.fillMaxWidth()) { onNext() }
    GhostBtn("Skip") { onSkip() }
    T("Step ${index + 1} of 6", 13, Ocean.Muted)
}

fun openPermission(ctx: android.content.Context, index: Int) {
    val uri = android.net.Uri.parse("package:${ctx.packageName}")
    val intent = when (index) {
        0 -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        1 -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        2 -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, uri)
        3 -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
        4 -> if (android.os.Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, uri) else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)
        else -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    }
    try { ctx.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {
        try { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
    }
}

@Composable fun ExamRow() {
    val ctx = LocalContext.current
    var examMs by remember { mutableStateOf(Prefs.study(ctx).getLong("examDateMs", 0)) }
    OceanCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T("Exam countdown", 16, Ocean.Text, true)
                T(if (examMs <= 0) "No exam date set" else {
                    val days = ((examMs - System.currentTimeMillis()) / 86400000).toInt()
                    when { days < 0 -> "Exam date passed"; days == 0 -> "Exam is today"; days == 1 -> "Exam in 1 day"; else -> "Exam in $days days" }
                }, 14, Ocean.Muted)
            }
            GhostBtn(if (examMs <= 0) "Set date" else "Change") {
                val cal = Calendar.getInstance(); if (examMs > 0) cal.timeInMillis = examMs
                DatePickerDialog(ctx, { _, y, m, d ->
                    val c = Calendar.getInstance().apply { set(y, m, d, 9, 0, 0) }
                    examMs = c.timeInMillis; Prefs.study(ctx).edit().putLong("examDateMs", examMs).apply()
                }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
            }
            if (examMs > 0) { Spacer(Modifier.width(8.dp)); GhostBtn("Remove", color = Ocean.Danger) { examMs = 0; Prefs.study(ctx).edit().remove("examDateMs").apply() } }
        }
    }
}

@Composable fun BagEditor(onDone: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    var bag by remember { mutableStateOf(Prefs.bag(ctx)) }
    var query by remember { mutableStateOf("") }
    val apps = remember { Apps.launchable(ctx) }
    val phone = Apps.defaultPhone(ctx)
    OceanCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (phone != null) AppIcon(phone) else Icon(Icons.Filled.Phone, null, tint = Ocean.Aqua)
            Spacer(Modifier.width(12.dp)); Column { T("Phone", 16, Ocean.Text, true); T("Always allowed", 13, Ocean.Muted) }
        }
        Spacer(Modifier.height(8.dp)); T("Your bag · ${bag.size}/4", 14, Ocean.Aqua, true)
        bag.forEach { pkg ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                AppIcon(pkg, 38); Spacer(Modifier.width(10.dp)); T(Apps.label(ctx, pkg), 15, modifier = Modifier.weight(1f))
                GhostBtn("Remove", color = Ocean.Danger) { bag = (bag - pkg).toMutableSet(); Prefs.setSet(ctx, "bagApps", bag) }
            }
        }
    }
    Spacer(Modifier.height(10.dp))
    TextFieldOcean("Search apps", query) { query = it }
    Spacer(Modifier.height(8.dp))
    apps.filter { it.label.contains(query, true) && it.pkg !in bag && it.pkg != phone }.take(30).forEach { app ->
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Ocean.Card).clickable {
            if (bag.size >= 4) toast(ctx, "Bag is full (4 apps)")
            else { bag = (bag + app.pkg).toMutableSet(); Prefs.setSet(ctx, "bagApps", bag) }
        }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(app.pkg, 38); Spacer(Modifier.width(10.dp)); T(app.label, 15, modifier = Modifier.weight(1f)); T("+ Add", 14, Ocean.Aqua, true)
        }
        Spacer(Modifier.height(6.dp))
    }
    if (onDone != null) PrimaryBtn("Done", Modifier.fillMaxWidth()) { onDone() }
}

@Composable fun MainShell(refresh: Int, bump: () -> Unit) {
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf("Dive") }
    var page by remember { mutableStateOf<String?>(null) } // Support, About, Settings, Guide
    val sessionRunning = Prefs.sessionRunning(ctx)
    var showSession by remember { mutableStateOf(sessionRunning) }
    LaunchedEffect(sessionRunning) { if (sessionRunning) showSession = true }
    BackHandler {
        when { page != null -> page = null; showSession && !sessionRunning -> showSession = false; tab != "Dive" -> tab = "Dive" }
    }
    OceanBg {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) {
                when {
                    page == "Support" -> SupportPage { page = null }
                    page == "About" -> AboutPage(onBack = { page = null }, onSupport = { page = "Support" })
                    page == "Settings" -> SettingsPage(onBack = { page = null }, onPage = { page = it }, bump = bump)
                    page == "Guide" -> GuidePage { page = null }
                    showSession && sessionRunning -> SessionScreen(refresh, onDone = { showSession = false; bump() }, onSupport = { showSession = false; page = "Support" })
                    tab == "Study" -> StudyTab(refresh, onPage = { page = it }, onTab = { tab = it }, onSession = { showSession = true; bump() })
                    tab == "Dive" -> DiveTab(refresh, onPage = { page = it }, onTab = { tab = it }, onSession = { showSession = true; bump() })
                    tab == "Shield" -> ShieldTab(refresh, onPage = { page = it }, bump = bump)
                    tab == "Stats" -> StatsTab(refresh, onPage = { page = it }, bump = bump)
                    else -> OceanTab(onPage = { page = it })
                }
            }
            if (page == null && !(showSession && sessionRunning)) BottomBar(tab) { tab = it }
        }
    }
}

@Composable fun BottomBar(tab: String, onTab: (String) -> Unit) {
    val tabs = listOf("Dive" to Icons.Filled.Waves, "Study" to Icons.Filled.MenuBook, "Shield" to Icons.Filled.Shield, "Stats" to Icons.Filled.BarChart, "Ocean" to Icons.Filled.Water)
    Box(Modifier.fillMaxWidth().padding(14.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp)).background(Ocean.Card)
            .border(1.dp, Ocean.Muted.copy(alpha = .2f), RoundedCornerShape(999.dp)).padding(6.dp)) {
            tabs.forEach { (name, icon) ->
                val sel = tab == name
                Column(Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                    .background(if (sel) Brush.horizontalGradient(listOf(Color(0xFFFFB36E), Ocean.Orange)) else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent)))
                    .clickable { onTab(name) }.padding(vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(icon, name, tint = if (sel) Color(0xFF1A0E00) else Ocean.Muted, modifier = Modifier.size(22.dp))
                    T(name, 12, if (sel) Color(0xFF1A0E00) else Ocean.Muted, sel)
                }
            }
        }
    }
}

@Composable fun Header(title: String, onPage: (String) -> Unit, heart: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        if (title == "BlockOn") { LogoImage(36); Spacer(Modifier.width(10.dp)) }
        T(title, 26, Ocean.Text, true, Modifier.weight(1f))
        if (heart) {
            val scale by rememberInfiniteTransition(label = "heart").animateFloat(1f, 1.18f,
                infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "beat")
            Icon(Icons.Filled.Favorite, "Support", tint = Ocean.Danger,
                modifier = Modifier.size(28.dp).graphicsLayer(scaleX = scale, scaleY = scale).clickable { onPage("Support") })
            Spacer(Modifier.width(16.dp))
        }
        Icon(Icons.Filled.Settings, "Settings", tint = Ocean.Aqua, modifier = Modifier.size(28.dp).clickable { onPage("Settings") })
    }
}
