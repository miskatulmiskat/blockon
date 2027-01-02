package com.miskatul.blockon

import android.app.DatePickerDialog
import android.content.Intent
import android.net.Uri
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
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.miskatul.blockon.ui.*
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.clearUrgeLock(this) // Urge feature removed
        Prefs.scheduleRoutines(this)
        Prefs.scheduleRearm(this)
        TaskScheduler.scheduleAll(this)
        Habit.scheduleCheckIn(this)
        Pinned.scheduleAll(this) // re-arm water after an OEM kill
        Features433.onAppOpen(this)
        UpdateChecker.checkOnLaunch(this)
        TaskStats.daySummary(this).let {
            MorningReport.setTaskSnapshot(this, it.total, it.done,
                it.topTitles.firstOrNull() ?: it.coachingTitles.firstOrNull() ?: "")
        }
        FocusService.syncGuard(this)
        BlockerHeartbeat.backupEnforce(this, force = true)
        setContent { MaterialTheme(colorScheme = darkColorScheme(primary = Ocean.Orange, secondary = Ocean.DeepOrange, background = Ocean.Bg, surface = Ocean.Card)) { App() } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent) }
    override fun onResume() { super.onResume(); Prefs.setOwnForeground(this, true); FocusService.syncGuard(this) }
    override fun onPause() { Prefs.setOwnForeground(this, false); super.onPause() }
}

@Composable fun App() {
    val ctx = LocalContext.current
    var splash by remember { mutableStateOf(true) }
    var refresh by remember { mutableStateOf(0) }
    // Onboarding completion MUST be Compose state read here. Previously
    // finish() only wrote the pref and did refresh++, but `refresh` is not
    // read on the onboarding branch, so nothing recomposed and the final
    // Continue / Skip setup appeared to do nothing (stuck on Permission 6/6).
    var onboardDone by remember { mutableStateOf(Prefs.getBool(ctx, "onboardDone")) }
    LaunchedEffect(Unit) { delay(350); splash = false } // minimal splash
    // No 1s global tick: it recomposed the whole tree (incl. open sheets /
    // text fields) every second and made the keyboard lag. SessionScreen
    // ticks itself; other screens refresh via bump() after actions.
    if (splash) { Splash(); return }
    if (!onboardDone) { Onboarding { onboardDone = true; refresh++ }; return }
    MainShell(refresh) { refresh++ }
}

@Composable fun Splash() {
    OceanBg {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            LogoImage(110); Spacer(Modifier.height(18.dp))
            T("BlockOn", 38, Ocean.Text, true); T("Break your addiction", 16, Ocean.DeepOrange)
            Spacer(Modifier.height(24.dp)); T("by Miskatul Miskat", 13, Ocean.Muted)
        }
    }
}

/**
 * Onboarding: welcome → 3 short slides → 6 permission guideline steps →
 * one optional uninstall-protection (Device Admin) step → Home.
 * No bag choice, no first-dive step. "Skip setup" (small, themed) goes
 * straight Home from anywhere; each permission can be skipped on its own.
 */
@Composable fun Onboarding(done: () -> Unit) {
    val ctx = LocalContext.current
    var step by remember { mutableStateOf(Prefs.getInt(ctx, "onboardStep", 0).coerceIn(0, 10)) }
    var backwards by remember { mutableStateOf(false) }
    fun go(n: Int) { backwards = n < step; step = n; Prefs.setInt(ctx, "onboardStep", n) }
    fun finish() { Prefs.setBool(ctx, "onboardDone", true); Prefs.setInt(ctx, "onboardStep", 0); done() }
    var confirmSkip by remember { mutableStateOf(false) }
    fun skipSetup() {
        val states = Perms.all(ctx)
        // Essential missing: say plainly what will not work first.
        if (!states[0] || !states[1] || !states[2]) confirmSkip = true else finish()
    }
    OceanBg {
        Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (step > 0) SmallBtn("← Back", Ocean.Muted) { go(step - 1) }
                Spacer(Modifier.weight(1f))
                SmallBtn("Skip setup") { skipSetup() }
            }
            Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Spacer(Modifier.height(if (step in 4..10) 10.dp else 56.dp))
                when {
                    step == 0 -> {
                        LogoImage(104); Spacer(Modifier.height(18.dp))
                        T("Welcome to BlockOn", 29, Ocean.Text, true)
                        Spacer(Modifier.height(8.dp))
                        T("Block distractions, focus deep, and watch your study grow.", 15, Ocean.Muted)
                    }
                    step in 1..3 -> {
                        val slides = listOf(
                            Triple(Icons.Filled.Shield, "Block distractions", "Start a focus session and distracting apps stay blocked until it ends. Calls and your bag apps always work."),
                            Triple(Icons.Filled.MenuBook, "Track your study", "Streaks, an exam countdown and a flip table timer for study sessions."),
                            Triple(Icons.Filled.BarChart, "See your progress", "Study, streak and screen time in Stats."))
                        val s = slides[step - 1]
                        Box(Modifier.size(104.dp).clip(CircleShape).background(Ocean.Card)
                            .border(1.dp, Ocean.Border, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(s.first, null, tint = Ocean.DeepOrange, modifier = Modifier.size(50.dp))
                        }
                        Spacer(Modifier.height(18.dp))
                        T(s.second, 27, Ocean.Text, true); Spacer(Modifier.height(8.dp)); T(s.third, 15, Ocean.Muted)
                        Spacer(Modifier.height(20.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            repeat(3) { i -> Box(Modifier.size(if (i == step - 1) 22.dp else 8.dp, 8.dp).clip(RoundedCornerShape(99.dp)).background(if (i == step - 1) Ocean.Orange else Ocean.Muted.copy(alpha = .4f))) }
                        }
                    }
                    else -> PermissionStep(
                        listOf(0, 1, 2, 4, 3, 5, 6)[step - 4], step - 3,
                        autoAdvance = !backwards,
                        onNext = { if (step >= 10) finish() else go(step + 1) })
                }
            }
            when {
                step == 0 -> PrimaryBtn("Let's start", Modifier.fillMaxWidth()) { go(1) }
                step in 1..3 -> PrimaryBtn(if (step == 3) "Set up permissions" else "Continue", Modifier.fillMaxWidth()) { go(step + 1) }
                else -> { /* permission steps carry their own Allow / Skip */ }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
    if (confirmSkip) {
        val states = Perms.all(ctx)
        val missing = listOf(0 to "Accessibility", 1 to "Usage access",
            2 to "Display over other apps").filter { !states[it.first] }
            .joinToString(", ") { it.second }
        AlertDialog(onDismissRequest = { confirmSkip = false },
            containerColor = Ocean.Card,
            title = { T("Skip setup?", 20, Ocean.Text, true) },
            text = { T("Blocking won't work without $missing. " +
                "Timer and Study Table still work. " +
                "Allow later in Settings → Permissions.", 14, Ocean.Muted) },
            confirmButton = { PrimaryBtn("Continue setup") { confirmSkip = false } },
            dismissButton = { GhostBtn("Skip anyway") {
                confirmSkip = false; finish()
            } })
    }
}

@Composable fun PermissionStep(index: Int, position: Int, autoAdvance: Boolean, onNext: () -> Unit) {
    val ctx = LocalContext.current
    val names = listOf("Accessibility", "Usage access", "Display over other apps", "Notifications", "Alarms and reminders", "Battery unrestricted", "Uninstall protection")
    val reasons = listOf(
        "BlockOn reads which app or website is on screen so it can block distractions. Nothing leaves your phone.",
        "See how long you use apps, so daily limits work.",
        "Show the calm block screen over distracting apps.",
        "Session, routine and break alerts.",
        "Routines and sessions end on time, even when the phone sleeps.",
        "Keep BlockOn running in the background so blocking does not stop.",
        "Optional: stops BlockOn being uninstalled during focus. You can switch it off in Settings any time outside a session.")
    val guides = listOf(
        listOf("Tap Allow below.", "Tap Installed apps, then BlockOn.", "Turn the switch on and confirm Allow.", "Come back here — this step finishes by itself."),
        listOf("Tap Allow below.", "Find BlockOn in the list and tap it.", "Turn on Allow usage access.", "Come back here — this step finishes by itself."),
        listOf("Tap Allow below.", "Turn on Allow display over other apps for BlockOn.", "Come back here — this step finishes by itself."),
        listOf("Tap Allow below.", "Turn on Allow notifications for BlockOn.", "Come back here — this step finishes by itself."),
        listOf("Tap Allow below.", "Turn on Allow setting alarms and reminders for BlockOn.", "Come back here — this step finishes by itself."),
        listOf("Tap Allow below.", "In the system dialog, tap Allow so BlockOn can run unrestricted.", "Come back here — this step finishes by itself."),
        listOf("Tap Allow below.", "Tap Activate this device admin app.", "Come back here — this step finishes by itself. Skipping is fine too."))
    var granted by remember(index) { mutableStateOf(
        if (index == 6) Perms.deviceAdmin(ctx) else Perms.all(ctx)[index]) }
    var awaitingReturn by remember(index) { mutableStateOf(false) }
    var advanced by remember(index) { mutableStateOf(false) }
    val next by rememberUpdatedState(onNext)
    fun checkAndAdvance() {
        granted = if (index == 6) Perms.deviceAdmin(ctx) else Perms.all(ctx)[index]
        if (granted && !advanced && (awaitingReturn || autoAdvance)) { advanced = true; next() }
    }
    // Auto-next on return: lifecycle resume + short polling while waiting.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, index) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) checkAndAdvance()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(index) {
        delay(600); checkAndAdvance() // already allowed before onboarding: skip ahead
        while (!advanced) { delay(700); checkAndAdvance() }
    }
    val skipConsequences = listOf(
        "Skip: apps, websites & Reels won't block.",
        "Skip: app limits & screen time won't work.",
        "Skip: lock screen can't cover other apps.",
        "Skip: no session or routine alerts.",
        "Skip: routines may start or end late.",
        "Skip: phone may stop BlockOn in background.",
        "Skip: BlockOn can be uninstalled anytime.")
    ShieldMark(Modifier.size(84.dp), if (granted) Ocean.DeepOrange else Ocean.Orange)
    Spacer(Modifier.height(14.dp))
    T(names[index], 26, Ocean.Text, true)
    Spacer(Modifier.height(6.dp)); T(reasons[index], 15, Ocean.Muted)
    Spacer(Modifier.height(16.dp))
    OceanCard {
        T("How to allow", 14, Ocean.DeepOrange, true)
        Spacer(Modifier.height(8.dp))
        guides[index].forEachIndexed { i, line ->
            Row(Modifier.padding(vertical = 4.dp)) {
                Box(Modifier.size(22.dp).clip(CircleShape).background(Ocean.Orange), contentAlignment = Alignment.Center) {
                    T("${i + 1}", 12, Ocean.OnOrange, true)
                }
                Spacer(Modifier.width(10.dp)); T(line, 14, Ocean.Text, modifier = Modifier.weight(1f))
            }
        }
        if (index == 0) {
            Spacer(Modifier.height(8.dp))
            T("Greyed out (Android 13+ APK install)? Tap the switch once, then App info → ⋮ → Allow restricted settings, then come back.", 13, Ocean.DeepOrange)
        }
        val brand = android.os.Build.MANUFACTURER.lowercase()
        if (index == 5 && brand in listOf("xiaomi", "oppo", "vivo", "huawei", "samsung", "redmi", "realme")) {
            Spacer(Modifier.height(8.dp))
            T("On ${android.os.Build.MANUFACTURER}: also allow Autostart / background running for BlockOn in battery settings.", 13, Ocean.DeepOrange)
        }
    }
    Spacer(Modifier.height(18.dp))
    if (granted) {
        T("✓ Allowed", 18, Ocean.DeepOrange, true); Spacer(Modifier.height(12.dp))
        // Manual Continue always works on the last step: auto-advance may
        // already have set `advanced`, and finish() is idempotent, so a tap
        // here must never be a dead button.
        PrimaryBtn("Continue", Modifier.fillMaxWidth()) {
            if (!advanced || position >= 6) { advanced = true; onNext() }
        }
    } else {
        PrimaryBtn(if (index == 6) "Allow (optional)" else "Allow", Modifier.fillMaxWidth()) { awaitingReturn = true; openPermission(ctx, index) }
        Spacer(Modifier.height(12.dp))
        SmallBtn(if (index == 6) "Skip — optional" else "Skip this permission", Ocean.Muted) {
            if (!advanced || position >= 6) { advanced = true; onNext() }
        }
        Spacer(Modifier.height(8.dp))
        T(skipConsequences[index], 13, Ocean.DeepOrange, true)
    }
    Spacer(Modifier.height(12.dp))
    T(when {
        index < 3 -> "Essential · Permission $position of 6"
        index < 6 -> "Optional · Permission $position of 6"
        else -> "Optional last step"
    }, 13, Ocean.Muted)
}

fun openPermission(ctx: android.content.Context, index: Int) {
    val uri = Uri.parse("package:${ctx.packageName}")
    val intent = when (index) {
        0 -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        1 -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        2 -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, uri)
        3 -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
        4 -> if (android.os.Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, uri) else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)
        // direct system dialog: "Let BlockOn run in background?" — needs
        // REQUEST_IGNORE_BATTERY_OPTIMIZATIONS (already in the manifest)
        5 -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, uri)
        else -> Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
            .putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                android.content.ComponentName(ctx, BlockOnDeviceAdminReceiver::class.java))
            .putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "Stops BlockOn being uninstalled during focus. You can switch it off here any time outside a session.")
    }
    // Device-admin add screen silently finishes on some OEMs when
    // launched with FLAG_ACTIVITY_NEW_TASK; launch it directly.
    try {
        if (index != 6 || ctx !is android.app.Activity)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ctx.startActivity(intent)
    } catch (_: Exception) {
        try {
            val fallback = when (index) {
                5 -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
                6 -> Intent(Settings.ACTION_SECURITY_SETTINGS)
                else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri)
            }
            ctx.startActivity(fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {}
    }
}

@Composable fun BagEditor(onDone: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    var bag by remember { mutableStateOf(Prefs.bag(ctx)) }
    var query by remember { mutableStateOf("") }
    // Most-used today first, with today's usage beside the name.
    val apps = remember { Apps.byUsageToday(ctx, Apps.launchable(ctx)) }
    val phone = Apps.defaultPhone(ctx)
    // Commit synchronously (not apply): select + Done must persist even
    // if the process dies right after, and Dive re-reads on close.
    var lockTick by remember { mutableStateOf(0) }
    OnResumeEffect { lockTick++ }
    val bagLocked = remember(lockTick) { lockRunning(ctx) }
    fun saveBag(next: MutableSet<String>) {
        // Bag cannot change while a routine/focus/study lock runs:
        // adding a blocked app mid-lock would defeat the lock.
        if (lockRunning(ctx)) {
            toast(ctx, "Bag is locked while focus or a routine is running")
            return
        }
        // Ordered save: bag order stays as picked, across restarts.
        if (Prefs.setBag(ctx, next)) bag = next
        else toast(ctx, "Bag is locked while focus or a routine is running")
    }
    if (onDone != null) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            T("Your bag · ${bag.size}/4", 17, Ocean.Text, true, Modifier.weight(1f))
            GhostBtn("Done") { saveBag(bag); onDone() }
        }
        Spacer(Modifier.height(12.dp))
    }
    if (bagLocked) {
        T("Bag is locked while focus or a routine is running", 14, Ocean.DeepOrange, true)
        Spacer(Modifier.height(10.dp))
    }
    // No card box: full-screen Bag page, previous layout.
    Row(verticalAlignment = Alignment.CenterVertically) {
        DialerIcon(Modifier.size(48.dp))
        Spacer(Modifier.width(12.dp)); Column { T("Phone", 17, Ocean.Text, true); T("Always allowed", 13, Ocean.Muted) }
    }
    Spacer(Modifier.height(10.dp))
    T(if (bag.size >= 4) "Bag full — remove one to add another" else "Add up to ${4 - bag.size} more apps",
        14, Ocean.DeepOrange, true)
    // Bag exempt warnings: a browser/TWA in the Bag makes the
    // hosting browser (all websites) usable in a lock, and Bag
    // apps skip their app limit / cycle / 10s pause.
    if (bag.any { Apps.isBrowser(ctx, it) || Apps.isTwaLike(it) })
        T("Browser in Bag — all websites stay open during focus",
            13, Ocean.DeepOrange, true)
    val bagLimited = bag.filter {
        Prefs.limits(ctx).containsKey(it) ||
            (Prefs.getBool(ctx, "pauseOn") &&
                it in Prefs.getSet(ctx, "pauseApps")) }
    if (bagLimited.isNotEmpty())
        T("In Bag, limit/pause off: " +
            bagLimited.joinToString(", ") { Apps.label(ctx, it) },
            13, Ocean.DeepOrange, true)
    bag.forEach { pkg ->
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(pkg, 42); Spacer(Modifier.width(12.dp)); T(Apps.label(ctx, pkg), 16, modifier = Modifier.weight(1f))
            GhostBtn("Remove", color = Ocean.Danger) { saveBag((bag - pkg).toMutableSet()) }
        }
    }
    Spacer(Modifier.height(10.dp))
    TextFieldOcean("Search apps", query) { query = it }
    Spacer(Modifier.height(8.dp))
    val debounced = rememberDebounced(query)
    val shown = remember(debounced, apps, bag) {
        apps.filter { it.first.label.contains(debounced, true) &&
            it.first.pkg !in bag && it.first.pkg != phone }.take(30)
    }
    shown.forEach { (app, usageMs) ->
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable {
            if (bag.size >= 4) toast(ctx, "Bag is full (4 apps)")
            else {
                saveBag((bag + app.pkg).toMutableSet())
                when {
                    Apps.isBrowser(ctx, app.pkg) || Apps.isTwaLike(app.pkg) ->
                        toast(ctx, "Browser in Bag — all websites stay open during focus")
                    Prefs.limits(ctx).containsKey(app.pkg) ||
                        app.pkg in Prefs.getSet(ctx, "pauseApps") ->
                        toast(ctx, "${app.label} in Bag — its limit/pause will not apply")
                }
            }
        }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(app.pkg, 42); Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                T(app.label, 16)
                val u = usageTodayLabel(usageMs)
                if (u.isNotEmpty()) T(u.removePrefix(" · "), 12, Ocean.Orange, true)
            }
            T("+ Add", 14, Ocean.DeepOrange, true)
        }
        Spacer(Modifier.height(6.dp))
    }
    if (shown.isEmpty()) {
        T(if (query.isBlank()) "No more apps to add." else "No apps match \"$query\".",
            14, Ocean.Muted, modifier = Modifier.padding(vertical = 12.dp))
    }
    if (onDone != null) { Spacer(Modifier.height(6.dp)); PrimaryBtn("Done", Modifier.fillMaxWidth()) { saveBag(bag); onDone() } }
}

@Composable fun MainShell(refresh: Int, bump: () -> Unit) {
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf((ctx as? MainActivity)?.intent?.getStringExtra("openTab") ?: "Focus") }
    var page by remember { mutableStateOf<String?>(null) } // Support, About, Settings, Guide
    var resumeTick by remember { mutableStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    // Re-read on every resume: returning from a Bag app must not leave
    // a stale session/lock state on screen.
    val sessionRunning = remember(resumeTick, refresh) { Prefs.sessionRunning(ctx) }
    var lockTick by remember { mutableStateOf(0) }
    val studyLock = remember(lockTick, refresh, resumeTick) { Prefs.studyFocusBlocking(ctx) }
    var showSession by remember { mutableStateOf(sessionRunning) }
    // Congratulations that finished while user was in Bag/Home:
    // rechecked on every resume and whenever a lock ends, shown once,
    // and cleared only after it has actually been shown (Exit/dismiss)
    // — never before, so it cannot be lost behind a lock screen.
    // Pair is (text, isRoutine).
    var pendingCongrats by remember { mutableStateOf<Pair<String, Boolean>?>(null) }
    fun checkPendingCongrats() {
        if (pendingCongrats != null) return
        pendingCongrats = when {
            Prefs.sessionFinishedPending(ctx) -> {
                val m = Prefs.lastSessionFinishedMinutes(ctx)
                (if (m > 0) "$m min complete. Well done!"
                 else "Session complete. Well done!") to false
            }
            Prefs.routineFinishedPending(ctx) -> {
                val n = Prefs.routineFinishedName(ctx).trim()
                (if (n.isNotEmpty()) "$n routine complete. Well done!"
                 else "Routine complete. Well done!") to true
            }
            else -> null
        }
    }
    fun dismissCongrats() {
        val p = pendingCongrats ?: return
        if (p.second) Prefs.clearRoutineFinishedPending(ctx)
        else { Prefs.clearSessionFinishedPending(ctx); TaskSession.onSessionFinished(ctx) }
        TaskScheduler.recheckDeferred(ctx)
        QuickFocusTileService.requestUpdate(ctx)
        pendingCongrats = null
        checkPendingCongrats() // a second pending one shows next
    }
    // Sleep routine: no homepage. Block screen (emergency key) instead.
    // State, not a tick: an unchanged routine does not recompose the
    // whole shell every 5 seconds.
    var sleepRoutine by remember { mutableStateOf(Prefs.sleepRoutineActiveNow(ctx)) }
    LaunchedEffect(resumeTick) {
        while (true) {
            sleepRoutine = Prefs.sleepRoutineActiveNow(ctx)
            delay(5000)
        }
    }
    LaunchedEffect(resumeTick, refresh, sessionRunning, studyLock, sleepRoutine?.id) {
        checkPendingCongrats()
    }
    val sleepNow = sleepRoutine
    if (sleepNow != null && Prefs.sleepLocked(ctx)) {
        LaunchedEffect(sleepNow.id) {
            try {
                ctx.startActivity(Intent(ctx, BlockActivity::class.java)
                    .putExtra("reason", "routine").putExtra("key", ctx.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
            } catch (_: Exception) {}
        }
        OceanBg {
            Column(Modifier.fillMaxSize().padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                LogoImage(84); Spacer(Modifier.height(16.dp))
                T(sleepNow.name, 26, Ocean.Text, true)
                Spacer(Modifier.height(8.dp))
                T("Sleep mode", 15, Ocean.Muted)
            }
        }
        return
    }
    LaunchedEffect(resumeTick) {
        val wanted = (ctx as? MainActivity)?.intent?.getStringExtra("openTab")
        if (wanted in listOf("Focus", "Task", "Shield", "Stats")) {
            tab = wanted!!; (ctx as? MainActivity)?.intent?.removeExtra("openTab")
        }
    }
    LaunchedEffect(sessionRunning) { if (sessionRunning) showSession = true }
    // Permanent focus: Back does nothing while a session/study lock
    // is on — BlockOn itself shows only the focus page.
    BackHandler {
        when {
            sessionRunning || studyLock -> Unit
            page != null -> page = null
            showSession -> showSession = false
            tab != "Focus" -> tab = "Focus"
        }
    }
    OceanBg {
        Column(Modifier.fillMaxSize()) {
            if (page == null && !showSession && !sessionRunning && !studyLock) UpdateCard()
            Box(Modifier.weight(1f)) {
                when {
                    page == "Support" -> SupportPage { page = null }
                    page == "About" -> AboutPage(onBack = { page = null }, onSupport = { page = "Support" })
                    page == "Settings" -> SettingsPage(onBack = { page = null }, onPage = { page = it }, bump = bump)
                    page == "Guide" -> GuidePage { page = null }
                    // stay on the session screen after it ends so Congratulations can show
                    showSession || sessionRunning -> SessionScreen(refresh, onDone = { TaskSession.onSessionFinished(ctx); TaskScheduler.recheckDeferred(ctx); QuickFocusTileService.requestUpdate(ctx); showSession = false; lockTick++; bump() }, onSupport = { showSession = false; page = "Support" })
                    studyLock -> StudyFocusScreen(onStop = { lockTick++; bump() })
                    tab == "Focus" -> FocusTab(refresh, onPage = { page = it }, onTab = { tab = it }, onSession = { showSession = true; bump() })
                    tab == "Task" -> TaskTab(refresh, onPage = { page = it }, bump = bump, onSession = { showSession = true; bump() })
                    tab == "Shield" -> ShieldTab(refresh, onPage = { page = it }, bump = bump)
                    tab == "Stats" -> StatsTab(refresh, onPage = { page = it }, bump = bump)
                    else -> StatsTab(refresh, onPage = { page = it }, bump = bump)
                }
            }
            // Hide bottom bar while keyboard is up: no jump, field stays visible
            val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
            if (page == null && !showSession && !sessionRunning && !studyLock && !imeVisible) BottomBar(tab) { tab = it }
        }
    }
    if (pendingCongrats != null && !sessionRunning && !studyLock) {
        AlertDialog(onDismissRequest = { dismissCongrats() }, containerColor = Ocean.Card,
            title = { T("Congratulations", 22, Ocean.Text, true) },
            text = { T(pendingCongrats!!.first, 15, Ocean.Muted) },
            confirmButton = { PrimaryBtn("Exit") { dismissCongrats(); bump() } })
    }
}

/**
 * Bottom nav: four tabs (Focus, Task, Shield, Stats) in a floating
 * pill; the selected tab is a filled orange pill.
 */
@Composable fun BottomBar(tab: String, onTab: (String) -> Unit) {
    val tabs = listOf("Focus" to Icons.Filled.CenterFocusStrong, "Task" to Icons.Filled.Checklist, "Shield" to Icons.Filled.Shield, "Stats" to Icons.Filled.BarChart)
    Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth().height(62.dp).clip(RoundedCornerShape(999.dp)).background(Ocean.Card)
            .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp)).padding(5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            tabs.forEach { (name, icon) ->
                val sel = tab == name
                Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(999.dp))
                    .background(if (sel) SolidColor(Ocean.Orange) else SolidColor(Ocean.Black.copy(alpha = 0f)))
                    .clickable { onTab(name) }
                    .semantics { contentDescription = name; selected = sel },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Icon(icon, name, tint = if (sel) Ocean.OnOrange else Ocean.Muted, modifier = Modifier.size(22.dp))
                    T(name, 11, if (sel) Ocean.OnOrange else Ocean.Muted, sel)
                }
            }
        }
    }
}

/**
 * App header: logo + BlockOn (or the tab title). On Focus, right side
 * is Support (heart + text), then a small Exam days pill, then the
 * bell at the far right. No settings and no streak in the header:
 * streak lives in Stats, Settings opens from Stats. Tapping the Exam
 * pill opens animated exam details (name, date, days left, edit).
 */
@Composable fun Header(title: String, onPage: (String) -> Unit, heart: Boolean = false,
                       streak: Int? = null, settings: Boolean = false,
                       onReport: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    var unread by remember { mutableStateOf(InboxStore.unread(ctx)) }
    var showInbox by remember { mutableStateOf(false) }
    var inboxItems by remember { mutableStateOf<List<InboxItem>>(emptyList()) }
    var expandedId by remember { mutableStateOf<String?>(null) }
    var showExam by remember { mutableStateOf(false) }
    var examMs by remember { mutableStateOf(Prefs.study(ctx).getLong("examDateMs", 0)) }
    var examName by remember { mutableStateOf(Prefs.getStr(ctx, "examName", "Exam").ifBlank { "Exam" }) }
    // Refresh on resume: unread dot and exam pill must not go stale
    // after Settings changes or a notification arriving in the background.
    val headerLifecycle = LocalLifecycleOwner.current
    DisposableEffect(headerLifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                unread = InboxStore.unread(ctx)
                examMs = Prefs.study(ctx).getLong("examDateMs", 0)
                examName = Prefs.getStr(ctx, "examName", "Exam").ifBlank { "Exam" }
            }
        }
        headerLifecycle.lifecycle.addObserver(observer)
        onDispose { headerLifecycle.lifecycle.removeObserver(observer) }
    }
    Row(Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        if (title == "BlockOn") { LogoImage(27); Spacer(Modifier.width(7.dp)) }
        T(title, 22, Ocean.Text, true, Modifier.weight(1f))
        if (heart) {
            // No heart pulse: static icon (less animation).
            Row(Modifier.height(40.dp).clip(RoundedCornerShape(999.dp)).background(Ocean.Card)
                .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                .clickable(role = androidx.compose.ui.semantics.Role.Button) { onPage("Support") }
                .semantics { contentDescription = "Support" }
                .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Favorite, "Support", tint = Ocean.Orange,
                    modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp)); T("Support", 12, Ocean.Orange, true)
            }
            Spacer(Modifier.width(7.dp))
            // Exam days pill, just left of the bell.
            val pillScale by animateFloatAsState(if (showExam) 1.08f else 1f,
                tween(220), label = "examPill")
            Row(Modifier.height(40.dp).graphicsLayer(scaleX = pillScale, scaleY = pillScale)
                .clip(RoundedCornerShape(999.dp)).background(Ocean.Card)
                .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                .clickable { showExam = true }
                .semantics { contentDescription = "Exam countdown" }
                .padding(horizontal = 11.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.DateRange, null, tint = Ocean.Orange, modifier = Modifier.size(14.dp)); Spacer(Modifier.width(4.dp))
                T(if (examMs <= 0) "Exam" else {
                    val d = examDaysLeft(examMs)
                    when { d < 0 -> "Passed"; d == 0 -> "Today"; else -> "${d}d" }
                }, 12, Ocean.Orange, true)
            }
            Spacer(Modifier.width(5.dp))
        }
        if (streak != null) {
            Row(Modifier.height(36.dp).clip(RoundedCornerShape(999.dp)).background(Ocean.Card)
                .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.Whatshot, "Streak", tint = Ocean.Orange,
                    modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                T("$streak", 14, Ocean.Text, true)
            }
            Spacer(Modifier.width(7.dp))
        }
        if (settings) {
            Box(Modifier.size(48.dp).clip(CircleShape).background(Ocean.Card)
                .border(1.dp, Ocean.Border, CircleShape)
                .clickable(role = androidx.compose.ui.semantics.Role.Button) { onPage("Settings") }
                .semantics { contentDescription = "Settings" },
                contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Settings, "Settings", tint = Ocean.Orange,
                    modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(2.dp))
        }
        if (onReport != null) {
            Box(Modifier.size(48.dp).clickable { onReport() }
                .semantics { contentDescription = "Report" },
                contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.BarChart, "Report", tint = Ocean.Text,
                    modifier = Modifier.size(24.dp))
            }
        }
        Box(Modifier.size(48.dp).clickable {
            // Preview first: opening shows previews, nothing is marked
            // read until a notification (or its link) is tapped open.
            inboxItems = InboxStore.items(ctx); expandedId = null; showInbox = true
            unread = inboxItems.count { !it.read }
        }.semantics {
            contentDescription =
                if (unread > 0) "Notifications, $unread unread" else "Notifications"
        }, contentAlignment = Alignment.Center) {
            BellIcon(Modifier.size(24.dp))
            if (unread > 0) Box(Modifier.size(9.dp).clip(CircleShape).background(Ocean.Orange)
                .align(Alignment.TopEnd).offset(x = (-4).dp, y = 4.dp))
        }
    }
    if (showExam) {
        var name by remember { mutableStateOf(examName) }
        var dateMs by remember { mutableStateOf(examMs) }
        var shown by remember { mutableStateOf(false) }
        LaunchedEffect(Unit) { shown = true }
        val pop by animateFloatAsState(if (shown) 1f else .82f,
            spring(dampingRatio = .62f, stiffness = 260f), label = "examPop")
        val fade by animateFloatAsState(if (shown) 1f else 0f, tween(260), label = "examFade")
        Sheet("Exam", { showExam = false }) {
            Column(Modifier.fillMaxWidth().graphicsLayer(scaleX = pop, scaleY = pop, alpha = fade),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(112.dp).clip(CircleShape).background(Ocean.Card)
                    .border(3.dp, Ocean.DeepOrange, CircleShape),
                    contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        val dLeft = if (dateMs <= 0) 0 else examDaysLeft(dateMs)
                        T(when { dateMs <= 0 -> "—"; dLeft < 0 -> "—"; else -> "$dLeft" },
                            if (dateMs <= 0) 34 else 38, Ocean.Orange, true)
                        T(when {
                            dateMs <= 0 -> "set date"
                            dLeft < 0 -> "date passed"
                            dLeft == 0 -> "today!"
                            dLeft == 1 -> "day left"
                            else -> "days left"
                        }, 12, Ocean.Muted, true)
                    }
                }
                Spacer(Modifier.height(12.dp))
                T(name.ifBlank { "Exam" }, 22, Ocean.Text, true)
                T(if (dateMs <= 0) "No exam date set yet"
                  else SimpleDateFormat("EEEE, d MMMM yyyy", Locale.US).format(Date(dateMs)),
                    13, Ocean.Muted)
            }
            Spacer(Modifier.height(16.dp))
            TextFieldOcean("Exam name", name) { name = it }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    T("Exam date", 15, Ocean.Text, true)
                    T(if (dateMs <= 0) "Tap Pick date"
                      else SimpleDateFormat("EEE, MMM d, yyyy", Locale.US).format(Date(dateMs)),
                        13, Ocean.Muted)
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
    if (showInbox) {
        Sheet("Notifications", { showInbox = false; unread = InboxStore.unread(ctx) }) {
            if (inboxItems.isEmpty()) T("No notifications yet.", 15, Ocean.Muted)
            fun markItemRead(item: InboxItem) {
                if (item.read) return
                InboxStore.markRead(ctx, item.id)
                inboxItems = inboxItems.map { if (it.id == item.id) it.copy(read = true) else it }
                unread = inboxItems.count { !it.read }
            }
            inboxItems.forEach { item ->
                val expanded = expandedId == item.id
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
                    .background(if (item.read) Ocean.Black.copy(alpha = 0f) else Ocean.Orange.copy(alpha = .07f))
                    .clickable {
                        expandedId = if (expanded) null else item.id
                        markItemRead(item)
                    }.padding(horizontal = 12.dp, vertical = 12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(9.dp).clip(CircleShape)
                            .background(if (item.read) Ocean.Muted.copy(alpha = .35f) else Ocean.Orange))
                        Spacer(Modifier.width(10.dp))
                        T(item.title, 16, Ocean.Text, true, Modifier.weight(1f))
                        T(if (expanded) "\u2303" else "\u2304", 16, Ocean.Muted, true)
                    }
                    Spacer(Modifier.height(5.dp))
                    // Preview (first part) until tapped, then the full text.
                    val preview = item.body.replace("\n", " ").let {
                        if (it.length > 96) it.take(96).trimEnd() + "\u2026" else it }
                    T(if (expanded) item.body else preview, 14, Ocean.Muted)
                    if (item.link.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        // Link card: tap opens the link (e.g. WhatsApp Channel).
                        val isWhatsApp = item.link.contains("whatsapp.com")
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(Ocean.Bg).border(1.dp, Ocean.Border, RoundedCornerShape(16.dp))
                            .clickable {
                                markItemRead(item)
                                try { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.link))) }
                                catch (_: Exception) {}
                            }.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(42.dp).clip(CircleShape)
                                .background(if (isWhatsApp) Ocean.WhatsApp else Ocean.Orange),
                                contentAlignment = Alignment.Center) {
                                Icon(if (isWhatsApp) Icons.Filled.Chat else Icons.Filled.Link,
                                    null, tint = Ocean.Text, modifier = Modifier.size(22.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                T(item.linkTitle.ifBlank { item.link }, 15, Ocean.Text, true)
                                T(if (isWhatsApp) "WhatsApp Channel \u00B7 Tap to join" else "Tap to open",
                                    12, Ocean.Muted)
                            }
                            T("\u203A", 24, Ocean.Orange, true)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    T(SimpleDateFormat("d MMM yyyy", Locale.US).format(Date(item.at)), 12, Ocean.Muted)
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}
