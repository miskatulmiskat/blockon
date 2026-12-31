package com.miskatul.blockon

import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Coffee
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import com.miskatul.blockon.ui.*
import kotlinx.coroutines.delay
import java.util.*
import kotlin.math.roundToInt
import kotlin.math.sin

/* ---------------- Compact bag row (local: equal slots, no stray bar) ---------------- */

/**
 * Phone + up to 4 bag apps / dashed empty slots, every slot exactly the
 * same size, spread edge to edge with no trailing empty space. Empty
 * slots show "+" and open the editor only where editing is possible
 * ([onEdit] != null); on launch screens they are plain empty slots,
 * never a dead button.
 */
@Composable private fun CompactBagRow(bag: List<String>, launch: Boolean, slot: Int = 60, onEdit: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    // requiredSize/height: on the no-scroll Focus page the weighted
    // spacers must shrink, never the bag slots (they used to squash
    // into short wide pills when the permission banner appeared).
    Row(Modifier.fillMaxWidth().height(slot.dp), horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically) {
        var phoneMod = Modifier.requiredSize(slot.dp).clip(RoundedCornerShape(Ocean.RadiusChip))
            .semantics { contentDescription = "Phone, always allowed" }
        if (launch || onEdit != null) phoneMod = phoneMod.clickable {
            if (launch) try { ctx.startActivity(Intent(Intent.ACTION_DIAL)) } catch (_: Exception) {}
            else onEdit?.invoke()
        }
        Box(phoneMod, contentAlignment = Alignment.Center) {
            DialerIcon(Modifier.size((slot - 6).dp))
        }
        bag.forEach { pkg ->
            var appMod = Modifier.requiredSize(slot.dp).clip(RoundedCornerShape(Ocean.RadiusChip)).background(Ocean.Bg)
                .semantics { contentDescription = Apps.label(ctx, pkg) }
            if (launch || onEdit != null) appMod = appMod.clickable {
                if (launch) ctx.packageManager.getLaunchIntentForPackage(pkg)?.let { ctx.startActivity(it) }
                else onEdit?.invoke()
            }
            Box(appMod, contentAlignment = Alignment.Center) { AppIcon(pkg, slot - 6) }
        }
        repeat((4 - bag.size).coerceAtLeast(0)) {
            var emptyMod = Modifier.requiredSize(slot.dp).clip(RoundedCornerShape(Ocean.RadiusChip))
                .drawBehind {
                    drawRoundRect(Ocean.Muted.copy(alpha = .55f), Offset(1f, 1f),
                        Size(size.width - 2f, size.height - 2f), CornerRadius(Ocean.RadiusChip.toPx()),
                        style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f))))
                }
            if (onEdit != null) emptyMod = emptyMod
                .clickable { onEdit() }
                .semantics { contentDescription = "Add app to bag" }
            Box(emptyMod, contentAlignment = Alignment.Center) {
                if (onEdit != null) T("+", 26, Ocean.Orange, true)
            }
        }
    }
}

/**
 * [bagVersion] must change after the bag is edited: reading prefs
 * imperatively inside a skippable composable meant Compose could skip
 * this card (unchanged params) after the editor sheet closed, so a
 * saved bag never showed on Dive. Keying the read on the version —
 * bumped by the caller on editor Done/dismiss — forces a fresh read.
 */
@Composable fun BagCard(launch: Boolean, slot: Int = 60, bagVersion: Int = 0, onEdit: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val bag = remember(bagVersion) { Prefs.bag(ctx).toList() }
    // No Bag box: header + slots directly on the page, full width.
    Column(Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("Your bag", 13, Ocean.Text, true)
            Spacer(Modifier.width(8.dp))
            T("Phone + ${bag.size}/4", 12, Ocean.Muted)
            if (onEdit != null) {
                Spacer(Modifier.weight(1f))
                T("Edit", 13, Ocean.Orange, true,
                    Modifier.heightIn(min = 40.dp).clickable { onEdit() }
                        .semantics { contentDescription = "Edit bag" }
                        .padding(horizontal = 12.dp, vertical = 11.dp))
            }
        }
        Spacer(Modifier.height(6.dp))
        CompactBagRow(bag, launch, slot, onEdit)
    }
}

/* ---------------- Shared study / local-Pomodoro state ----------------
 * Study counting is separate from blocking. A Study Pomodoro is only
 * this local (landscape) Pomodoro plus the study stopwatch: it never
 * creates a blocking session. The helpers below are the single place
 * that auto-saves study minutes, so Back, Pause, Save, a Pomodoro
 * break and a session ending cannot double-count the same minutes.
 * Whole minutes are saved to history/daily totals; leftover seconds
 * stay in the study timer and keep counting (Back) or stay paused
 * (Pause) instead of being lost. */

internal fun clearLockedStudySegment(ctx: Context) {
    Prefs.setLong(ctx, "lockedStudyStartMs", 0)
    Prefs.setLong(ctx, "lockedStudySessionEndMs", 0)
    Prefs.setStr(ctx, "lockedStudySubject", "")
}

private fun addSavedStudyCounters(ctx: Context, saved: Int, at: Long) {
    if (saved <= 0) return
    if (Prefs.getBool(ctx, "tablePomoRunning"))
        Prefs.setInt(ctx, "tablePomoStudySavedMin",
            Prefs.getInt(ctx, "tablePomoStudySavedMin") + saved)
    // Reset when a dive starts (see DiveTab/PomodoroSection); not keyed
    // to sessionStartMs because that changes at every Pomodoro phase.
    if (Prefs.sessionEnd(ctx) > at)
        Prefs.setInt(ctx, "sessionStudySavedMin",
            Prefs.getInt(ctx, "sessionStudySavedMin") + saved)
}

internal fun sessionStudySavedTotal(ctx: Context): Int =
    Prefs.getInt(ctx, "sessionStudySavedMin")

/** Auto-save whole study minutes and keep the leftover seconds counting. */
internal fun autoSaveStudyKeepingRunning(ctx: Context, at: Long = System.currentTimeMillis()): Int {
    val wasRunning = Prefs.studyTimerRunning(ctx)
    val saved = Prefs.saveStudyTimer(ctx, stop = false, at = at)
    addSavedStudyCounters(ctx, saved, at)
    clearLockedStudySegment(ctx)
    val pomoBreak = Prefs.getBool(ctx, "tablePomoRunning") &&
        Prefs.getStr(ctx, "tablePomoPhase", "Focus") == "Break" &&
        !Prefs.getBool(ctx, "tablePomoPaused")
    if (wasRunning && !pomoBreak) Prefs.startStudyTimer(ctx, at)
    if (pomoBreak) Prefs.setBool(ctx, "tablePomoStudyHeld", true)
    return saved
}

/** Pause study (auto-saving whole minutes) and any local Pomodoro. */
internal fun pauseStudyAndLocalPomodoro(ctx: Context, at: Long = System.currentTimeMillis()): Int {
    val saved = Prefs.saveStudyTimer(ctx, stop = false, at = at)
    addSavedStudyCounters(ctx, saved, at)
    clearLockedStudySegment(ctx)
    if (Prefs.getBool(ctx, "tablePomoRunning") && !Prefs.getBool(ctx, "tablePomoPaused")) {
        val remaining = (Prefs.getLong(ctx, "tablePomoEndsAtMs") - at).coerceAtLeast(0)
        Prefs.p(ctx).edit().putBoolean("tablePomoPaused", true)
            .putLong("tablePomoRemainingMs", remaining)
            .putBoolean("tablePomoStudyHeld", false).apply()
    }
    return saved
}

/** Resume a paused local Pomodoro / study timer, or start study fresh. */
internal fun resumeStudyAndLocalPomodoro(ctx: Context, at: Long = System.currentTimeMillis()) {
    if (Prefs.getBool(ctx, "tablePomoRunning")) {
        if (Prefs.getBool(ctx, "tablePomoPaused")) {
            val remaining = Prefs.getLong(ctx, "tablePomoRemainingMs")
                .coerceAtLeast(1000)
            Prefs.p(ctx).edit().putBoolean("tablePomoPaused", false)
                .putLong("tablePomoEndsAtMs", at + remaining)
                .putLong("tablePomoRemainingMs", 0)
                .putBoolean("tablePomoStudyHeld", false).apply()
        }
        if (Prefs.getStr(ctx, "tablePomoPhase", "Focus") == "Focus")
            Prefs.startStudyTimer(ctx, at)
    } else {
        Prefs.startStudyTimer(ctx, at)
    }
}

/** Final study save: whole minutes recorded, timer fully stopped. */
internal fun saveStudyFinal(ctx: Context, at: Long = System.currentTimeMillis()): Int {
    val saved = Prefs.saveStudyTimer(ctx, stop = true, at = at)
    addSavedStudyCounters(ctx, saved, at)
    clearLockedStudySegment(ctx)
    return saved
}

/** Stop studying: the only way out of study focus. Saves whole
 *  minutes, clears the local Pomodoro and breaks the lock. */
internal fun stopStudying(ctx: Context): Int {
    // Pomodoro running: Study may pause/off and restart, but Focus
    // cannot be turned off until the cycles finish. Bag only.
    if (Prefs.getBool(ctx, "tablePomoRunning")) {
        val saved = pauseStudyAndLocalPomodoro(ctx)
        if (!Prefs.studyTimerOnly(ctx)) Prefs.setStudyFocusOn(ctx, true)
        toast(ctx, "Study paused · Focus stays on until Pomodoro ends")
        return saved
    }
    val saved = saveStudyFinal(ctx)
    Prefs.p(ctx).edit().putBoolean("tablePomoRunning", false)
        .putBoolean("tablePomoPaused", false)
        .putString("tablePomoPhase", "Focus").putInt("tablePomoCycle", 1)
        .putLong("tablePomoEndsAtMs", 0).putLong("tablePomoRemainingMs", 0)
        .putBoolean("tablePomoStudyHeld", false).apply()
    Prefs.setStudyFocusOn(ctx, false)
    return saved
}


/** Permanent lock needs Accessibility + Usage access + Display over
 *  other apps. Without them Home can escape, so never start a fake lock:
 *  open the first missing permission instead. */
/** Essential lock permissions present? No side effects. */
internal fun lockPermsReady(ctx: Context): Boolean =
    Perms.accessibility(ctx) && Perms.usage(ctx) && Perms.overlay(ctx)

internal fun lockReady(ctx: Context): Boolean {
    val missing = when {
        !Perms.accessibility(ctx) -> 0 to "Allow Accessibility so the focus lock can hold"
        !Perms.usage(ctx) -> 1 to "Allow Usage access so the focus lock can hold"
        !Perms.overlay(ctx) -> 2 to "Allow \"Display over other apps\" so the focus lock can hold"
        else -> null
    }
    if (missing != null) { toast(ctx, missing.second); openPermission(ctx, missing.first); return false }
    return true
}

/** Open the permanent study focus page (Bag only, Stop studying). */
internal fun openStudyFocus(ctx: Context) {
    try {
        ctx.startActivity(Intent(ctx, BlockActivity::class.java)
            .putExtra("reason", "study")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
    } catch (_: Exception) {}
}

/**
 * Permanent study focus page: big study time, Bag apps only, Study
 * Table, and Stop studying — the only exit. No Home, no tabs, Back
 * does nothing here; leaving a Bag app returns to this page.
 */
@Composable fun StudyFocusScreen(onStop: () -> Unit) {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var completed by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(Unit) {
        while (completed == null) {
            now = System.currentTimeMillis()
            val done = advanceLocalPomodoro(ctx, now)
            if (done != null) { completed = done; break }
            delay(500)
        }
    }
    if (completed != null) {
        Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Ocean.RadiusCard))
                .background(Ocean.Card)
                .border(1.dp, Ocean.Border, RoundedCornerShape(Ocean.RadiusCard))
                .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                LogoImage(84); Spacer(Modifier.height(16.dp))
                T("Congratulations", 30, Ocean.Text, true)
                Spacer(Modifier.height(8.dp))
                T("${completed} min Pomodoro complete. Study time saved.",
                    16, Ocean.Orange, true)
            }
            Spacer(Modifier.weight(1f))
            PrimaryBtn("Exit", Modifier.fillMaxWidth()) { onStop() }
            Spacer(Modifier.height(8.dp))
        }
        return
    }
    val pomoRunning = Prefs.getBool(ctx, "tablePomoRunning")
    val pomoPhase = Prefs.getStr(ctx, "tablePomoPhase", "Focus")
    val pomoCycle = Prefs.getInt(ctx, "tablePomoCycle", 1).coerceAtLeast(1)
    val pomoCycles = Prefs.getInt(ctx, "pomoCycles", 4).coerceIn(1, BlockOnLogic.POMODORO_MAX_CYCLES)
    val elapsedSec = Prefs.studyTimerElapsedMs(ctx, now) / 1000
    val pomoLeftSec = if (pomoRunning)
        ((Prefs.getLong(ctx, "tablePomoEndsAtMs") - now).coerceAtLeast(0) + 999) / 1000 else 0
    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            LogoImage(42); Spacer(Modifier.width(12.dp))
            Column {
                T("BlockOn", 18, Ocean.Text, true)
                T("Study focus on", 14, Ocean.Orange, true)
            }
            Spacer(Modifier.weight(1f))
            if (pomoRunning) Box(Modifier.clip(RoundedCornerShape(999.dp))
                .background(Ocean.Card)
                .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp)) {
                T("$pomoPhase · ${minOf(pomoCycle, pomoCycles)} of $pomoCycles", 13, Ocean.Orange, true)
            }
        }
        Spacer(Modifier.weight(1f))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Ocean.RadiusCard))
            .background(Ocean.Card)
            .border(1.dp, Ocean.Border, RoundedCornerShape(Ocean.RadiusCard))
            .padding(horizontal = 22.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            LogoImage(68)
            Spacer(Modifier.height(12.dp))
            Box(Modifier.clip(RoundedCornerShape(999.dp))
                .background(Ocean.Card)
                .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                .padding(horizontal = 14.dp, vertical = 5.dp)) {
                T(if (pomoRunning && pomoPhase == "Break") "Break · Bag apps only"
                  else "Focus mode on · Bag apps only", 14, Ocean.Orange, true)
            }
            Spacer(Modifier.height(16.dp))
            T(String.format(java.util.Locale.US, "%02d:%02d:%02d",
                elapsedSec / 3600, elapsedSec / 60 % 60, elapsedSec % 60),
                62, Ocean.Text, true)
            Spacer(Modifier.height(6.dp))
            T(if (pomoRunning)
                "$pomoPhase ends in ${pomoLeftSec / 60}:${(pomoLeftSec % 60).toString().padStart(2, '0')}"
              else "Studying · Stop studying to finish", 16, Ocean.Orange, true)
        }
        Spacer(Modifier.weight(1f))
        GhostBtn("Study Table", Modifier.fillMaxWidth()) {
            ctx.startActivity(Intent(ctx,
                com.miskatul.blockon.ui.TableTimerActivity::class.java)
                .putExtra("mode", "study"))
        }
        Spacer(Modifier.height(10.dp))
        PrimaryBtn(if (pomoRunning) "Pause study" else "Stop studying", Modifier.fillMaxWidth()) {
            val saved = stopStudying(ctx)
            toast(ctx, if (saved >= 1) "Stopped · saved $saved min study" else "Stopped")
            onStop()
        }
        Spacer(Modifier.height(14.dp))
        BagCard(launch = true, slot = 58)
    }
}

/**
 * Advance the local Study Pomodoro through any phases that ended by
 * [at], anchored to their scheduled ends. A break pauses study at the
 * scheduled moment; the next focus resumes it. Returns the total
 * focus minutes when the last cycle completes (study already
 * auto-saved), otherwise null. Safe to call repeatedly / after the
 * phone was off: phases are caught up in order, never skipped.
 */
internal fun advanceLocalPomodoro(ctx: Context, at: Long = System.currentTimeMillis()): Int? {
    var guard = 0
    while (Prefs.getBool(ctx, "tablePomoRunning") &&
        !Prefs.getBool(ctx, "tablePomoPaused") &&
        Prefs.getLong(ctx, "tablePomoEndsAtMs") in 1..at && guard++ < 32) {
        val end = Prefs.getLong(ctx, "tablePomoEndsAtMs")
        val phase = Prefs.getStr(ctx, "tablePomoPhase", "Focus")
        val cycle = Prefs.getInt(ctx, "tablePomoCycle", 1).coerceAtLeast(1)
        val cycles = Prefs.getInt(ctx, "pomoCycles", 4).coerceIn(1, BlockOnLogic.POMODORO_MAX_CYCLES)
        if (phase == "Focus") {
            if (cycle >= cycles) {
                if (Prefs.studyTimerRunning(ctx)) Prefs.pauseStudyTimer(ctx, end)
                val saved = Prefs.saveStudyTimer(ctx, stop = true, at = end)
                addSavedStudyCounters(ctx, saved, end)
                clearLockedStudySegment(ctx)
                Prefs.p(ctx).edit().putBoolean("tablePomoRunning", false)
                    .putBoolean("tablePomoPaused", false)
                    .putString("tablePomoPhase", "Focus")
                    .putInt("tablePomoCycle", 1)
                    .putLong("tablePomoEndsAtMs", 0)
                    .putLong("tablePomoRemainingMs", 0)
                    .putBoolean("tablePomoStudyHeld", false).apply()
                return Prefs.getInt(ctx, "pomoFocus", 25).coerceIn(1, 240) * cycles
            }
            val longEvery = Prefs.getInt(ctx, "pomoLongEvery", 4).coerceAtLeast(1)
            val breakMin = if (cycle % longEvery == 0)
                Prefs.getInt(ctx, "pomoLong", 15).coerceIn(1, 120)
            else Prefs.getInt(ctx, "pomoShort", 5).coerceIn(1, 60)
            val held = Prefs.studyTimerRunning(ctx)
            if (held) Prefs.pauseStudyTimer(ctx, end)
            Prefs.p(ctx).edit().putString("tablePomoPhase", "Break")
                .putLong("tablePomoEndsAtMs", end + breakMin * 60000L)
                .putBoolean("tablePomoStudyHeld", held).apply()
        } else {
            val focusMin = Prefs.getInt(ctx, "pomoFocus", 25).coerceIn(1, 240)
            val held = Prefs.getBool(ctx, "tablePomoStudyHeld")
            Prefs.p(ctx).edit().putString("tablePomoPhase", "Focus")
                .putInt("tablePomoCycle", cycle + 1)
                .putLong("tablePomoEndsAtMs", end + focusMin * 60000L)
                .putBoolean("tablePomoStudyHeld", false).apply()
            if (held) Prefs.startStudyTimer(ctx, end)
        }
    }
    return null
}

/** Permission note: only when an essential blocking permission
 *  (Accessibility / Usage / overlay) is missing — optional ones
 *  (notifications, alarms, battery, device admin) never nag here;
 *  the app simply runs without those features. One slim line,
 *  dismissible for the day. */
@Composable private fun PermissionBanner(onPage: (String) -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    OnResumeEffect { tick++ }
    val coreMissing = remember(tick) {
        !Perms.accessibility(ctx) || !Perms.usage(ctx) || !Perms.overlay(ctx)
    }
    val today = remember(tick) {
        java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
    }
    var dismissed by remember(tick) {
        mutableStateOf(Prefs.getStr(ctx, "permBannerDay") == today)
    }
    if (!coreMissing || dismissed) return
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp)
        .clip(RoundedCornerShape(Ocean.RadiusChip)).background(Ocean.Card)
        .border(1.dp, Ocean.Border, RoundedCornerShape(Ocean.RadiusChip))
        .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        T("⚠", 14, Ocean.Orange, true)
        Spacer(Modifier.width(8.dp))
        T("Blocking may not hold", 13, Ocean.Text, true,
            Modifier.weight(1f).clickable { onPage("Settings") }
                .semantics { contentDescription = "Fix permissions" }
                .padding(vertical = 10.dp))
        T("Fix ›", 13, Ocean.Orange, true,
            Modifier.clickable { onPage("Settings") }.padding(8.dp))
        T("✕", 14, Ocean.Muted, true,
            Modifier.clickable {
                Prefs.setStr(ctx, "permBannerDay", today); dismissed = true
            }.semantics { contentDescription = "Dismiss" }.padding(8.dp))
    }
    Spacer(Modifier.height(8.dp))
}

/* ---------------- Focus (Home): one compact page, no scroll ---------------- */

/**
 * Merged Focus section (Dive + Study in one): Timer (focus dive),
 * Pomodoro (ring, Study screenshot style; study on = focus mode) and
 * Stopwatch (study). One header, one segment, Bag in
 * Timer, Add time + Study Table in Pomodoro/Stopwatch.
 */
@Composable fun FocusTab(refresh: Int, onPage: (String) -> Unit,
                       onTab: (String) -> Unit, onSession: () -> Unit) {
    var mode by remember { mutableStateOf("Timer") }
    Column(Modifier.fillMaxSize()) {
        Header("BlockOn", onPage, heart = true)
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            SegSmall(listOf("Timer", "Pomodoro", "Stopwatch"), mode,
                Modifier.fillMaxWidth()) { mode = it }
        }
        Spacer(Modifier.height(6.dp))
        PermissionBanner(onPage)
        Box(Modifier.weight(1f)) {
            key(mode) {
                when (mode) {
                    "Timer" -> DiveTab(refresh, onPage, onTab, onSession,
                        initialMode = "Timer", embedded = true)
                    "Pomodoro" -> StudyTab(refresh, onPage, onTab, onSession,
                        initialMode = "Pomodoro", embedded = true)
                    else -> StudyTab(refresh, onPage, onTab, onSession,
                        initialMode = "Stopwatch", embedded = true)
                }
            }
        }
    }
}

@Composable fun DiveTab(refresh: Int, onPage: (String) -> Unit, onTab: (String) -> Unit, onSession: () -> Unit,
                      initialMode: String = "Timer", embedded: Boolean = false) {
    val ctx = LocalContext.current
    // Home mode is independent of Study and is never persisted: Home
    // always opens on Timer, Study always opens on Stopwatch.
    var mode by remember { mutableStateOf(initialMode) }
    var minutes by remember { mutableStateOf(BlockOnLogic.clampSessionMinutes(Prefs.getInt(ctx, "focusMinutes", 25))) }
    var showPicker by remember { mutableStateOf(false) }
    var showBag by remember { mutableStateOf(false) }
    var bagVersion by remember { mutableStateOf(0) }
    var confirm by remember { mutableStateOf(false) }
    // Live Ends-at: tick so the clock time never goes stale on screen.
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(10000); now = System.currentTimeMillis() } }
    OnResumeEffect {
        now = System.currentTimeMillis()
        if (!showPicker && !confirm)
            minutes = BlockOnLogic.clampSessionMinutes(Prefs.getInt(ctx, "focusMinutes", 25))
        bagVersion++
    }
    fun startDive() {
        if (!lockReady(ctx)) return
        Prefs.setInt(ctx, "focusMinutes", minutes)
        Prefs.setBool(ctx, "diveStrict", true)
        // always strict: locked until the session ends
        Prefs.startSession(ctx, minutes, false, "", true, false)
        Prefs.setInt(ctx, "sessionStudySavedMin", 0)
        onSession()
    }
    Column(Modifier.fillMaxSize()) {
        if (!embedded) {
            Header("BlockOn", onPage, heart = true)
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                SegSmall(listOf("Timer", "Pomodoro"), mode, Modifier.width(264.dp)) { mode = it }
            }
        }
        if (mode == "Pomodoro") {
            PomodoroSection(study = false, onSession = onSession,
                modifier = Modifier.weight(1f).padding(horizontal = 18.dp), fillHeight = true,
                footer = {
                    BagCard(launch = false, slot = 54, bagVersion = bagVersion + refresh) { showBag = true }
                })
        } else {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                // Small screen: the whole column scrolls (dial at a
                // readable size, Bag + HOLD reachable) instead of
                // squashing/cutting Bag or the button. Tall screen:
                // one page, no scroll, weight spacers centre it.
                val small = maxHeight < 540.dp
                val dialSize = if (small) 220.dp.coerceAtMost(maxWidth - 24.dp)
                    else (maxHeight - 310.dp).coerceIn(148.dp, 244.dp)
                        .coerceAtMost(maxWidth - 24.dp)
                val body: @Composable ColumnScope.() -> Unit = {
                    if (small) Spacer(Modifier.height(8.dp))
                    else Spacer(Modifier.weight(1f))
                    Box(contentAlignment = Alignment.Center) {
                        DepthDial(minutes, { minutes = it }, { showPicker = true },
                            modifier = Modifier.size(dialSize),
                            maxMinutes = BlockOnLogic.SESSION_MAX_MINUTES,
                            haptics = Prefs.getBool(ctx, "haptics", true),
                            animate = true)
                    }
                    Spacer(Modifier.height(8.dp))
                    T("Ends ${clock(now + minutes * 60000L)}", 14, Ocean.Muted)
                    Spacer(Modifier.height(12.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(25 to "25 min", 45 to "45 min", 60 to "1 hour", 120 to "2 hours", 180 to "3 hours")
                            .forEach { (m, label) ->
                                Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(Ocean.RadiusChip))
                                    .background(if (minutes == m) Ocean.Orange else Ocean.Card)
                                    .border(1.dp, if (minutes == m) Ocean.Orange else Ocean.Border, RoundedCornerShape(Ocean.RadiusChip))
                                    .clickable { minutes = m }.padding(vertical = 10.dp),
                                    contentAlignment = Alignment.Center) {
                                    T(label, 12, if (minutes == m) Ocean.OnOrange else Ocean.Text, minutes == m)
                                }
                            }
                    }
                    Spacer(Modifier.height(12.dp))
                    BagCard(launch = false, slot = 54, bagVersion = bagVersion + refresh) { showBag = true }
                    if (small) {
                        Spacer(Modifier.height(16.dp))
                        HoldButton("HOLD TO FOCUS", 1, onShortTap = { toast(ctx, "Press and hold to start") }) { confirm = true }
                        Spacer(Modifier.height(16.dp))
                    } else {
                        // Fixed clearance for the HOLD button below.
                        Spacer(Modifier.height(90.dp))
                    }
                }
                if (small) Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    content = body)
                else Column(Modifier.fillMaxSize().padding(horizontal = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    content = body)
                if (!small) Column(Modifier.align(Alignment.BottomCenter)
                    .padding(horizontal = 18.dp).padding(bottom = 14.dp)) {
                    HoldButton("HOLD TO FOCUS", 1, onShortTap = { toast(ctx, "Press and hold to start") }) { confirm = true }
                }
            }
        }
    }
    // Set focus time (max 240, the session cap): wave slider sheet only.
    if (showPicker) WaveSelectSheet("Set focus time", minutes, 1,
        BlockOnLogic.SESSION_MAX_MINUTES, "min", Ocean.Orange,
        listOf(25, 45, 60, 120, 180, 240), { showPicker = false }) {
        minutes = it; Prefs.setInt(ctx, "focusMinutes", it); showPicker = false
    }
    if (showBag) FullScreenSheet({ showBag = false; bagVersion++ }) {
        BagEditor { showBag = false; bagVersion++ }
    }
    if (confirm) StrictConfirm(minutes, "focus", onCancel = { confirm = false }) {
        confirm = false; startDive()
    }
}

@Composable fun StrictConfirm(minutes: Int, what: String, onCancel: () -> Unit,
                               breakBagOnly: Boolean = false, onStart: () -> Unit) {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(10000); now = System.currentTimeMillis() } }
    // Routine overlap check: starting focus while a routine is
    // already locking must be a knowing choice, never silent —
    // the routine and its end are named before Start.
    val routine = remember(now / 60000) { Prefs.routineActiveNow(ctx) }
    AlertDialog(onDismissRequest = onCancel, containerColor = Ocean.Card,
        title = { T("Start $what?", 20, Ocean.Text, true) },
        text = {
            T("${fmtMin(minutes)} · Ends ${clock(now + minutes * 60000L)}. " +
                "No pause, no early end. Calls + bag work." +
                if (breakBagOnly) " Breaks: bag only." else "" +
                if (routine != null)
                    "\n\n${routine.name} routine is on until " +
                        "${fmtClockMin(routine.endMin)} — focus adds on top."
                else "", 15, Ocean.Muted)
        },
        confirmButton = { PrimaryBtn("Start $what") { onStart() } },
        dismissButton = { GhostBtn("Cancel") { onCancel() } })
}

/* ---------------- Pomodoro (shared by Dive and Study) ---------------- */

/**
 * Pomodoro, identical on Home and Study: a total box at the top
 * (total time including breaks, focus total, and the clock time it
 * ends), then compact Focus / Break / Cycles cards in one row. Every
 * card shows only a pen mark and opens its wave-slider sheet.
 * Home starts a blocking session with HOLD TO FOCUS. Study starts with
 * Start Study and never blocks: it only counts study time in the
 * landscape timer (local Pomodoro phases pause/resume the study
 * stopwatch, breaks do not count as study).
 */
@Composable fun PomodoroSection(study: Boolean, onSession: () -> Unit,
                             modifier: Modifier = Modifier, fillHeight: Boolean = false,
                             onAddManual: (() -> Unit)? = null,
                             studyActive: Boolean = false,
                             studyActionLabel: String = "Start Study",
                             onStudyPause: (() -> Unit)? = null,
                             onStudyTable: (() -> Unit)? = null,
                             footer: @Composable () -> Unit = {}) {
    val ctx = LocalContext.current
    var focus by remember { mutableStateOf(Prefs.getInt(ctx, "pomoFocus", 25).coerceIn(5, 240)) }
    var breakMin by remember { mutableStateOf(Prefs.getInt(ctx, "pomoShort", 5).coerceIn(1, 60)) }
    val longMin = Prefs.getInt(ctx, "pomoLong", 15).coerceIn(1, 120)
    var cycles by remember { mutableStateOf(Prefs.getInt(ctx, "pomoCycles", 4).coerceIn(1, BlockOnLogic.POMODORO_MAX_CYCLES)) }
    var sheet by remember { mutableStateOf<String?>(null) }
    var confirm by remember { mutableStateOf(false) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(study) { while (true) { delay(if (study) 1000 else 10000); now = System.currentTimeMillis() } }
    OnResumeEffect {
        if (sheet == null && !confirm) {
            focus = Prefs.getInt(ctx, "pomoFocus", 25).coerceIn(5, 240)
            breakMin = Prefs.getInt(ctx, "pomoShort", 5).coerceIn(1, 60)
            cycles = Prefs.getInt(ctx, "pomoCycles", 4).coerceIn(1, BlockOnLogic.POMODORO_MAX_CYCLES)
        }
    }
    val longEvery = Prefs.getInt(ctx, "pomoLongEvery", 4).coerceAtLeast(1)
    // Config locked while a Pomodoro is running (study or session,
    // paused included): changing focus/break/cycles mid-run would
    // move the phase ends under the running timer. Tiles/presets
    // dim and stop responding until it finishes or is stopped.
    val configLocked = remember(now) {
        Prefs.getBool(ctx, "tablePomoRunning") ||
            (Prefs.sessionRunning(ctx) && Prefs.getBool(ctx, "sessionPomodoro"))
    }
    LaunchedEffect(configLocked) { if (configLocked) sheet = null }
    val totalFocus = focus * cycles
    val totalElapsed = totalFocus + (1 until cycles).sumOf { i -> if (i % longEvery == 0) longMin else breakMin }
    fun start() {
        if (!lockReady(ctx)) return
        if (!configLocked) {
            Prefs.setInt(ctx, "pomoFocus", focus); Prefs.setInt(ctx, "pomoShort", breakMin)
            Prefs.setInt(ctx, "pomoCycles", cycles)
        }
        // Routine overlap: named, not silent (study start has no
        // confirm dialog; focus start names it in StrictConfirm).
        if (study) Prefs.routineActiveNow(ctx)?.let {
            toast(ctx, "${it.name} routine until ${fmtClockMin(it.endMin)}")
        }
        if (study) {
            // Study on = Focus mode (Bag only, no Home); Table timer
            // stays the study face, floating pill over Bag apps.
            // counting in landscape. Resume a paused Study Pomodoro
            // instead of resetting it; otherwise save any previous
            // study minutes and start this Pomodoro fresh.
            val at = System.currentTimeMillis()
            if (Prefs.getBool(ctx, "tablePomoRunning")) {
                resumeStudyAndLocalPomodoro(ctx, at)
            } else {
                saveStudyFinal(ctx, at)
                Prefs.setInt(ctx, "tablePomoStudySavedMin", 0)
                Prefs.p(ctx).edit().putBoolean("tablePomoRunning", true)
                    .putBoolean("tablePomoPaused", false)
                    .putString("tablePomoPhase", "Focus")
                    .putInt("tablePomoCycle", 1)
                    .putLong("tablePomoEndsAtMs", at + focus * 60000L)
                    .putLong("tablePomoRemainingMs", 0)
                    .putBoolean("tablePomoStudyHeld", false).apply()
                Prefs.startStudyTimer(ctx, at)
            }
            Prefs.setStudyFocusOn(ctx, true)
            openStudyFocus(ctx)
        } else {
            // A blocking Pomodoro session replaces any local Study
            // Pomodoro so the two phase timers never fight.
            if (Prefs.getBool(ctx, "tablePomoRunning")) pauseStudyAndLocalPomodoro(ctx)
            Prefs.startSession(ctx, focus, false, "", true, true)
            Prefs.setInt(ctx, "sessionStudySavedMin", 0)
            onSession()
        }
    }
    Column(modifier.fillMaxWidth()) {
        if (study) {
            // Supplied Study Pomodoro: ring timer, cycle dots,
            // Today/Goal bar, Focus/Break/Cycles tiles, presets,
            // Add time + Study Table, one Start Study button.
            val pomoRunning = Prefs.getBool(ctx, "tablePomoRunning")
            val pomoPaused = Prefs.getBool(ctx, "tablePomoPaused")
            val pomoPhase = Prefs.getStr(ctx, "tablePomoPhase", "Focus")
            val pomoCycle = Prefs.getInt(ctx, "tablePomoCycle", 1).coerceAtLeast(1)
            val leftMs = when {
                pomoRunning && pomoPaused -> Prefs.getLong(ctx, "tablePomoRemainingMs")
                pomoRunning -> (Prefs.getLong(ctx, "tablePomoEndsAtMs") - now).coerceAtLeast(0)
                else -> focus * 60000L
            }
            val phaseTotalMs = (if (pomoRunning && pomoPhase == "Break") breakMin else focus) * 60000L
            val leftSec = (leftMs + 999) / 1000
            val todayMsStudy = Prefs.dailyMs(ctx, Prefs.dayKey(now), true)
            val goalMinStudy = Prefs.getInt(ctx, "dailyGoalMin", 0)
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                BoxWithConstraints(contentAlignment = Alignment.Center) {
                    val ringSize = minOf(maxWidth, maxHeight - 76.dp, 340.dp).coerceAtLeast(200.dp)
                    StudyRing(
                        phase = if (pomoPaused) "Paused" else if (pomoRunning) pomoPhase else "Focus",
                        time = "%02d:%02d".format(leftSec / 60, leftSec % 60),
                        sub = "Cycle ${if (pomoRunning) minOf(pomoCycle, cycles) else 1} of $cycles",
                        arcFrac = if (pomoRunning) 1f - leftMs.toFloat() / phaseTotalMs.coerceAtLeast(1)
                                  else 0f,
                        waterFrac = if (goalMinStudy > 0)
                            todayMsStudy.toFloat() / (goalMinStudy * 60000f) else 0f,
                        size = ringSize)
                }
            }
            Row(Modifier.align(Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically) {
                repeat(cycles) { i ->
                    if (i > 0) Box(Modifier.width(if (cycles > 8) 10.dp else 22.dp)
                        .height(2.dp).background(Ocean.Border))
                    val done = pomoRunning && i + 1 < pomoCycle
                    val cur = pomoRunning && i + 1 == pomoCycle
                    Box(Modifier.size(12.dp).clip(CircleShape)
                        .background(if (done || cur) Ocean.Orange else Ocean.Card)
                        .border(1.5.dp, Ocean.Orange, CircleShape))
                }
            }
            Spacer(Modifier.height(10.dp))
            StudyGoalBar(todayMsStudy, goalMinStudy)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Triple("FOCUS", fmtMin(focus), "focus"),
                       Triple("BREAK", fmtMin(breakMin), "break"),
                       Triple("CYCLES", "$cycles", "cycles")).forEach { (label, value, key) ->
                    Column(Modifier.weight(1f).height(62.dp).clip(RoundedCornerShape(Ocean.RadiusCard))
                        .background(Ocean.Card).border(1.dp, Ocean.Border, RoundedCornerShape(Ocean.RadiusCard))
                        .alpha(if (configLocked) .5f else 1f)
                        .clickable(enabled = !configLocked) { sheet = key }.padding(vertical = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        T(label, 11, Ocean.Orange, true)
                        T(value, 20, Ocean.Text, true)
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Triple(25, 5, 4), Triple(45, 10, 3), Triple(60, 10, 2), Triple(90, 15, 2))
                    .forEach { (f, b, c) ->
                        val sel = focus == f && breakMin == b && cycles == c
                        Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(Ocean.RadiusChip))
                            .background(if (sel) Ocean.Orange else Ocean.Card)
                            .border(1.dp, if (sel) Ocean.Orange else Ocean.Border,
                                RoundedCornerShape(Ocean.RadiusChip))
                            .alpha(if (configLocked) .5f else 1f)
                            .clickable(enabled = !configLocked) {
                                focus = f; breakMin = b; cycles = c
                                Prefs.setInt(ctx, "pomoFocus", f)
                                Prefs.setInt(ctx, "pomoShort", b)
                                Prefs.setInt(ctx, "pomoCycles", c)
                            }, contentAlignment = Alignment.Center) {
                            T("$f·$b·$c", 13, if (sel) Ocean.OnOrange else Ocean.Text, sel)
                        }
                    }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(999.dp))
                    .background(Ocean.Card).border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                    .clickable { onAddManual?.invoke() }, contentAlignment = Alignment.Center) {
                    T("+ Add time", 15, Ocean.Orange, true)
                }
                Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(999.dp))
                    .background(Ocean.Card).border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                    .clickable { onStudyTable?.invoke() }, contentAlignment = Alignment.Center) {
                    T("Study Table", 15, Ocean.Orange, true)
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(999.dp))
                .background(Ocean.Orange)
                .clickable { if (studyActive && onStudyPause != null) onStudyPause() else start() },
                contentAlignment = Alignment.Center) {
                T(studyActionLabel, 17, Ocean.OnOrange, true)
            }
            Spacer(Modifier.height(12.dp))
        } else {
        // Small screen: scroll, so Bag + HOLD are never cut.
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
        val small = fillHeight && maxHeight < 560.dp
        val body: @Composable ColumnScope.() -> Unit = {
        Spacer(Modifier.height(10.dp))
        // Total box at the top: total + ends, before the cards.
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(Ocean.RadiusCard))
            .background(Ocean.Card)
            .border(1.dp, Ocean.Border, RoundedCornerShape(Ocean.RadiusCard))
            .padding(horizontal = 18.dp, vertical = if (fillHeight) 16.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T("TOTAL", 12, Ocean.Orange, true)
                T(fmtMin(totalElapsed), if (fillHeight) 34 else 30, Ocean.Text, true)
                Spacer(Modifier.height(7.dp))
                // One dot per cycle, joined by a thin line.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    repeat(cycles) { i ->
                        if (i > 0) Box(Modifier.width(11.dp).height(2.dp)
                            .background(Ocean.Orange.copy(alpha = .45f)))
                        Box(Modifier.size(9.dp).clip(CircleShape).background(Ocean.Orange))
                    }
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                T("ENDS", 12, Ocean.Muted, true)
                T(clock(now + totalElapsed * 60000L), if (fillHeight) 24 else 22, Ocean.Text, true)
                T("$cycles cycles", 12, Ocean.Muted)
            }
        }
        Spacer(Modifier.height(10.dp))
        // Compact Focus / Break / Cycles cards, same normal height on
        // Home and Study (never stretched full-page).
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val cardMod = Modifier.weight(1f).height(if (fillHeight) 146.dp else 122.dp)
            PomoCard("FOCUS", fmtMin(focus), Icons.Filled.CenterFocusStrong, Ocean.Orange, fillHeight, cardMod, configLocked) { sheet = "focus" }
            PomoCard("BREAK", fmtMin(breakMin), Icons.Filled.Coffee, Ocean.Orange, fillHeight, cardMod, configLocked) { sheet = "break" }
            PomoCard("CYCLES", "$cycles", Icons.Filled.Repeat, Ocean.Orange, fillHeight, cardMod, configLocked) { sheet = "cycles" }
        }
        if (fillHeight) {
            // One ready preset line fills the middle; Bag sits at the
            // bottom, just above HOLD TO FOCUS.
            if (small) Spacer(Modifier.height(12.dp))
            else Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Triple(25, 5, 4), Triple(45, 10, 3), Triple(60, 10, 2), Triple(90, 15, 2))
                    .forEach { (f, b, c) ->
                        val sel = focus == f && breakMin == b && cycles == c
                        Box(Modifier.weight(1f).height(50.dp).clip(RoundedCornerShape(Ocean.RadiusChip))
                            .background(if (sel) Ocean.Orange else Ocean.Card)
                            .border(1.dp, if (sel) Ocean.Orange else Ocean.Border,
                                RoundedCornerShape(Ocean.RadiusChip))
                            .alpha(if (configLocked) .5f else 1f)
                            .clickable(enabled = !configLocked) {
                                focus = f; breakMin = b; cycles = c
                                Prefs.setInt(ctx, "pomoFocus", f)
                                Prefs.setInt(ctx, "pomoShort", b)
                                Prefs.setInt(ctx, "pomoCycles", c)
                            }, contentAlignment = Alignment.Center) {
                            T("$f·$b·$c", 13, if (sel) Ocean.OnOrange else Ocean.Text, sel)
                        }
                    }
            }
            Spacer(Modifier.height(12.dp))
            footer()
            Spacer(Modifier.height(12.dp))
        } else Spacer(Modifier.height(10.dp))
        HoldButton("HOLD TO FOCUS", 1, onShortTap = { toast(ctx, "Press and hold to start") }) { confirm = true }
        Spacer(Modifier.height(12.dp))
        }
        if (small) Column(Modifier.fillMaxSize()
            .verticalScroll(rememberScrollState()), content = body)
        else Column(Modifier.fillMaxSize(), content = body)
        }
        }
    }
    when (sheet) {
        "focus" -> WaveSelectSheet("Focus", focus, 5, 240, "min", Ocean.DeepOrange,
            listOf(15, 25, 30, 45, 60, 90), { sheet = null }) {
            focus = it; Prefs.setInt(ctx, "pomoFocus", it); sheet = null
        }
        "break" -> WaveSelectSheet("Break", breakMin, 1, 60, "min", Ocean.DeepOrange,
            listOf(3, 5, 10, 15, 20, 30), { sheet = null }) {
            breakMin = it; Prefs.setInt(ctx, "pomoShort", it); sheet = null
        }
        "cycles" -> WaveSelectSheet("Cycles", cycles, 1, BlockOnLogic.POMODORO_MAX_CYCLES, "",
            Ocean.DeepOrange, listOf(2, 4, 6, 8, 10, 12), { sheet = null }) {
            cycles = it; Prefs.setInt(ctx, "pomoCycles", it); sheet = null
        }
    }
    if (confirm) StrictConfirm(totalElapsed, "focus",
        onCancel = { confirm = false }, breakBagOnly = true) { confirm = false; start() }
}

/**
 * One Pomodoro card (Home + Study, all three the same size):
 * label top-left, pen mark top-right, a small meaningful icon
 * (focus frame / coffee break / repeat cycles) and the value
 * under it. The whole card is the edit target.
 */
@Composable private fun PomoCard(label: String, value: String, icon: ImageVector,
                               accent: Color, big: Boolean,
                               modifier: Modifier = Modifier,
                               locked: Boolean = false, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(Ocean.RadiusCard))
        .background(Ocean.Card)
        .border(1.dp, Ocean.Border, RoundedCornerShape(Ocean.RadiusCard))
        .alpha(if (locked) .5f else 1f)
        .clickable(enabled = !locked) { onClick() }
        .padding(horizontal = 10.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            T(label, 11, accent, true)
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(24.dp).clip(CircleShape)
                .background(Ocean.Card)
                .border(1.dp, Ocean.Border, CircleShape),
                contentAlignment = Alignment.Center) {
                if (locked) Icon(Icons.Filled.Lock, "Locked while running",
                    tint = accent, modifier = Modifier.size(13.dp))
                else T("✎", 12, accent, true)
            }
        }
        Spacer(Modifier.weight(0.55f))
        Box(Modifier.size(if (big) 50.dp else 42.dp).clip(CircleShape)
            .background(accent.copy(alpha = .13f))
            .border(1.dp, Ocean.Border, CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = accent,
                modifier = Modifier.size(if (big) 27.dp else 23.dp))
        }
        Spacer(Modifier.height(if (big) 12.dp else 9.dp))
        T(value, if (big) 30 else 26, Ocean.Text, true)
        Spacer(Modifier.weight(0.45f))
    }
}

/**
 * Card sheet: Custom first — an animated wave slider you drag (water
 * wave, rising bubbles, glowing thumb, haptic ticks; no keyboard) —
 * then one row of suggestion presets, then Done.
 */
@Composable fun WaveSelectSheet(title: String, initial: Int, min: Int, max: Int,
                                      unit: String, color: Color, suggestions: List<Int>,
                                      onDismiss: () -> Unit, onDone: (Int) -> Unit) {
    var value by remember { mutableStateOf(initial.coerceIn(min, max)) }
    var typed by remember { mutableStateOf(value.toString()) }
    // Slider/preset changes sync the typed field. An out-of-range typed
    // value stays visible with a hint (never silently ignored) while
    // the actual value clamps into range.
    LaunchedEffect(value) {
        val t = typed.toIntOrNull()
        if (t != null && t in min..max && t != value) typed = value.toString()
    }
    val typedNum = typed.toIntOrNull()
    val typedBad = typed.isNotEmpty() && (typedNum == null || typedNum !in min..max)
    Sheet(title, onDismiss) {
        T(if (unit.isBlank()) "$value" else "$value $unit", 44, Ocean.Text, true,
            Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(6.dp))
        T("Custom · type exact or drag", 13, Ocean.Muted, true,
            Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(8.dp))
        NumField(if (unit.isBlank()) "Type exact number" else "Type exact $unit",
            typed) { raw ->
            typed = raw.filter { it.isDigit() }.take(4)
            typed.toIntOrNull()?.let { value = it.coerceIn(min, max) }
        }
        if (typedBad) {
            Spacer(Modifier.height(4.dp))
            T("Type $min–$max${if (unit.isBlank()) "" else " $unit"} — using $value for now",
                13, Ocean.Orange, true, Modifier.align(Alignment.CenterHorizontally))
        }
        WaveSlider(value, min, max, color) { value = it }
        Row(Modifier.fillMaxWidth()) {
            T("$min", 12, Ocean.Muted)
            Spacer(Modifier.weight(1f))
            T(if (unit.isBlank()) "$max" else "$max $unit", 12, Ocean.Muted)
        }
        Spacer(Modifier.height(16.dp))
        T("Suggestion", 13, Ocean.Muted, true, Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(10.dp))
        suggestions.chunked(3).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { n ->
                    Box(Modifier.weight(1f).height(54.dp).clip(RoundedCornerShape(Ocean.RadiusChip))
                        .background(if (value == n) Ocean.Orange else Ocean.Bg)
                        .border(1.dp, if (value == n) Ocean.Orange else Ocean.Muted.copy(alpha = .25f),
                            RoundedCornerShape(Ocean.RadiusChip))
                        .clickable { value = n }, contentAlignment = Alignment.Center) {
                        T(if (unit.isBlank()) "$n" else "$n $unit", 16,
                            if (value == n) Ocean.OnOrange else Ocean.Text, true)
                    }
                }
                repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
            }
            Spacer(Modifier.height(10.dp))
        }
        Spacer(Modifier.height(6.dp))
        PrimaryBtn("Done", Modifier.fillMaxWidth()) { onDone(value) }
    }
}

/** Animated wave slider: drag or tap; the wave flows, bubbles rise. */
@Composable private fun WaveSlider(value: Int, min: Int, max: Int, color: Color,
                                 onChange: (Int) -> Unit) {
    val ctx = LocalContext.current
    val haptics = Prefs.getBool(ctx, "haptics", true)
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "wave")
    val phase by transition.animateFloat(0f, (2 * Math.PI).toFloat(),
        androidx.compose.animation.core.infiniteRepeatable(
            androidx.compose.animation.core.tween(2600,
                easing = androidx.compose.animation.core.LinearEasing)), label = "phase")
    val frac = (value - min).toFloat() / (max - min).coerceAtLeast(1)
    fun setFromX(x: Float, width: Float) {
        if (width <= 0) return
        val v = (min + (x / width).coerceIn(0f, 1f) * (max - min)).roundToInt()
            .coerceIn(min, max)
        if (v != value) {
            onChange(v)
            if (haptics) try {
                (ctx.getSystemService(Context.VIBRATOR_SERVICE) as? android.os.Vibrator)
                    ?.vibrate(android.os.VibrationEffect.createOneShot(8,
                        android.os.VibrationEffect.DEFAULT_AMPLITUDE))
            } catch (_: Exception) {}
        }
    }
    Canvas(Modifier.fillMaxWidth().height(84.dp)
        .pointerInput(min, max) {
            detectTapGestures { setFromX(it.x, size.width.toFloat()) }
        }
        .pointerInput(min, max) {
            detectDragGestures { change, _ ->
                change.consume(); setFromX(change.position.x, size.width.toFloat())
            }
        }) {
        val midY = size.height / 2f
        val amp = 9.dp.toPx()
        fun wavePath(upTo: Float): Path {
            val path = Path()
            var x = 0f
            while (x <= upTo) {
                val y = midY + amp * sin(x / 52.dp.toPx() + phase).toFloat()
                if (x == 0f) path.moveTo(x, y) else path.lineTo(x, y)
                x += 6f
            }
            return path
        }
        // track wave, then the filled wave up to the thumb
        drawPath(wavePath(size.width), Ocean.Muted.copy(alpha = .28f),
            style = Stroke(15.dp.toPx(), cap = StrokeCap.Round))
        drawPath(wavePath(size.width * frac), color,
            style = Stroke(15.dp.toPx(), cap = StrokeCap.Round))
        // bubbles rising along the filled part
        for (i in 0 until 6) {
            val bx = size.width * frac * (0.12f + i * 0.15f)
            val rise = ((phase / (2 * Math.PI).toFloat()) + i * 0.17f) % 1f
            val by = midY + amp * sin(bx / 52.dp.toPx() + phase).toFloat() -
                rise * 22.dp.toPx()
            drawCircle(Ocean.Text.copy(alpha = .55f * (1f - rise)),
                (2f + i % 3 * 1.4f).dp.toPx() / 2f, Offset(bx, by),
                style = Stroke(1.3f))
        }
        // glowing thumb
        val tx = (size.width * frac).coerceIn(16.dp.toPx(), size.width - 16.dp.toPx())
        val ty = midY + amp * sin(tx / 52.dp.toPx() + phase).toFloat()
        drawCircle(Ocean.Orange.copy(alpha = .35f), 24.dp.toPx(), Offset(tx, ty))
        drawCircle(Ocean.Orange, 16.dp.toPx(), Offset(tx, ty))
        drawCircle(Ocean.Text, 7.dp.toPx(), Offset(tx, ty))
    }
}


/** Supplied Study ring: deep-orange progress arc + water, light time. */
@Composable private fun StudyRing(phase: String, time: String, sub: String,
                                arcFrac: Float, waterFrac: Float, size: androidx.compose.ui.unit.Dp) {
    // Static wave: an infinite transition here redrew the whole ring
    // every frame for as long as the Focus tab was open (3GB phone).
    val wavePhase = 0f
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val ring = 10.dp.toPx(); val r = size.toPx() / 2 - ring
            val inner = r - ring * 0.7f
            drawCircle(Ocean.Card, inner)
            clipPath(Path().apply { addOval(androidx.compose.ui.geometry.Rect(center, inner)) }) {
                val level = waterFrac.coerceIn(0f, 1f)
                val top = center.y + inner - 2 * inner * level
                val water = Path().apply {
                    moveTo(center.x - inner, center.y + inner); var x = center.x - inner
                    while (x <= center.x + inner + 8f) {
                        lineTo(x, top + 5.dp.toPx() * sin(x / 34.dp.toPx() + wavePhase)); x += 8f
                    }
                    lineTo(center.x + inner, center.y + inner); close()
                }
                if (level > 0f) drawPath(water, Ocean.DeepOrange.copy(alpha = .28f))
            }
            drawCircle(Ocean.Border, r, style = Stroke(ring))
            val sweep = arcFrac.coerceIn(0f, 1f) * 360f
            if (sweep > 0f) drawArc(Ocean.DeepOrange, -90f, sweep, false,
                topLeft = Offset(center.x - r, center.y - r),
                size = Size(2 * r, 2 * r), style = Stroke(ring, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            T(phase, 15, Ocean.Orange, true)
            T(time, if (time.length > 5) 40 else 50, Ocean.Text, true)
            if (sub.isNotEmpty()) T(sub, 13, Ocean.Muted)
        }
    }
}

@Composable private fun StudyGoalBar(todayMs: Long, goalMin: Int) {
    val frac = if (goalMin > 0) (todayMs.toFloat() / (goalMin * 60000f)).coerceIn(0f, 1f) else 0f
    Row(Modifier.fillMaxWidth()) {
        T("Today ", 13, Ocean.Muted); T(fmtMs(todayMs), 13, Ocean.Text, true)
        Spacer(Modifier.weight(1f))
        T(if (goalMin > 0) "Goal ${fmtMin(goalMin)}" else "Set a daily goal in Settings",
            13, Ocean.Muted)
    }
    Spacer(Modifier.height(5.dp))
    Box(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(99.dp))
        .background(Ocean.Bg).border(1.dp, Ocean.Border, RoundedCornerShape(99.dp))) {
        if (frac > 0f) Box(Modifier.fillMaxWidth(frac).fillMaxHeight()
            .clip(RoundedCornerShape(99.dp)).background(Ocean.DeepOrange))
    }
}

/* ---------------- Study: one page, no scroll, one start button ---------------- */

@Composable fun StudyTab(refresh: Int, onPage: (String) -> Unit, onTab: (String) -> Unit, onSession: () -> Unit,
                         initialMode: String = "Stopwatch", embedded: Boolean = false) {
    val ctx = LocalContext.current
    var showManual by remember { mutableStateOf(false) }
    var manualTick by remember { mutableStateOf(0) }
    var resumeTick by remember { mutableStateOf(0) }
    var resumed by remember { mutableStateOf(true) }
    var completedPomo by remember { mutableStateOf<Int?>(null) }
    // Study mode is independent of Home and is never persisted: Study
    // always opens on Stopwatch, Home always opens on Timer.
    var mode by remember { mutableStateOf(initialMode) }
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    // Returning from the landscape timer must refresh today/sessions
    // and the Start Study / Pause button, and a Study Pomodoro left
    // running after Back must keep rolling through break/focus here.
    DisposableEffect(ctx) {
        val activity = ctx as? ComponentActivity
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> { resumed = true; resumeTick++ }
                Lifecycle.Event.ON_PAUSE -> resumed = false
                else -> {}
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(resumed) {
        if (resumed) while (true) {
            now = System.currentTimeMillis()
            val completed = advanceLocalPomodoro(ctx, now)
            if (completed != null) { completedPomo = completed; resumeTick++ }
            delay(1000)
        }
    }
    val todayBaseMs = remember(refresh, manualTick, resumeTick) {
        Prefs.dailyMs(ctx, Prefs.dayKey(System.currentTimeMillis()), true)
    }
    val todayMs = todayBaseMs +
        if (Prefs.studyTimerRunning(ctx)) Prefs.studyTimerElapsedMs(ctx, now) else 0L
    val goalMin = Prefs.getInt(ctx, "dailyGoalMin", 0)
    val goalFrac = if (goalMin > 0) (todayMs.toFloat() / (goalMin * 60000f)).coerceIn(0f, 1f) else 0f
    // Live study state, re-read every tick so Back from landscape
    // immediately shows Pause (study kept counting, minutes saved).
    val studyRunning = Prefs.studyTimerRunning(ctx)
    val studyElapsedMs = Prefs.studyTimerElapsedMs(ctx, now)
    val pomoRunning = Prefs.getBool(ctx, "tablePomoRunning")
    val pomoPaused = Prefs.getBool(ctx, "tablePomoPaused")
    val studyActive = studyRunning || (pomoRunning && !pomoPaused)
    val stopwatchLabel = when {
        studyActive -> "Stop studying"
        studyElapsedMs > 0 || (pomoRunning && pomoPaused) -> "Resume Study"
        else -> "Start Study"
    }
    val pomoLabel = when {
        studyActive -> "Stop studying"
        pomoRunning && pomoPaused -> "Resume Study"
        else -> "Start Study"
    }
    /** Stop & Save: study fully stops, whole minutes are saved and
     *  any local Pomodoro is cleared too — no Resume afterwards. */
    fun stopStudy() {
        val saved = stopStudying(ctx)
        manualTick++
        toast(ctx, if (saved >= 1) "Stopped · saved $saved min study" else "Stopped")
    }
    fun startStudy() {
        if (!lockReady(ctx)) return
        Prefs.routineActiveNow(ctx)?.let {
            toast(ctx, "${it.name} routine until ${fmtClockMin(it.endMin)}")
        }
        // Start Study = permanent focus page: Bag apps only, no
        // Home/tabs/Back, until Stop studying. Study Table is a
        // separate button on that page.
        resumeStudyAndLocalPomodoro(ctx)
        Prefs.setStudyFocusOn(ctx, true)
        openStudyFocus(ctx)
    }
    fun openTable() {
        // Study Table runs without permission: the timer always
        // works; only the lock-hold needs Accessibility + Usage +
        // overlay. Without them it counts in timer-only mode.
        resumeStudyAndLocalPomodoro(ctx)
        if (lockPermsReady(ctx)) Prefs.setStudyFocusOn(ctx, true)
        else {
            Prefs.setStudyTimerOnly(ctx, true)
            toast(ctx, "Timer on · lock needs Accessibility, Usage & overlay")
        }
        ctx.startActivity(Intent(ctx,
            com.miskatul.blockon.ui.TableTimerActivity::class.java)
            .putExtra("mode", "study"))
    }
    Column(Modifier.fillMaxSize()) {
        // No streak/settings header: streak is in Stats, exam is
        // the header pill on Focus, Settings opens from Stats.
        if (!embedded) Row(Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically) {
            LogoImage(32); Spacer(Modifier.width(9.dp))
            T("Study", 24, Ocean.Text, true, Modifier.weight(1f))
        }
        Column(Modifier.weight(1f).padding(horizontal = 18.dp)) {
            if (!embedded) {
                SegSmall(listOf("Stopwatch", "Pomodoro"), mode, Modifier.fillMaxWidth()) { mode = it }
                Spacer(Modifier.height(10.dp))
            }
            if (mode == "Pomodoro") {
                // Supplied Study Pomodoro ring layout.
                PomodoroSection(study = true, onSession = onSession,
                    modifier = Modifier.weight(1f), fillHeight = true,
                    onAddManual = { showManual = true },
                    studyActive = studyActive, studyActionLabel = pomoLabel,
                    onStudyPause = { stopStudy() },
                    onStudyTable = { openTable() })
            } else {
                // Exam card removed: exam days live in the header
                // pill (tap for animated details). Ring timer,
                // Today/Goal bar, Add time + Study Table, Start.
                Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    BoxWithConstraints(contentAlignment = Alignment.Center) {
                        val ringSize = minOf(maxWidth, maxHeight - 76.dp, 340.dp).coerceAtLeast(200.dp)
                        val elapsedSec = studyElapsedMs / 1000
                        StudyRing(
                            phase = when {
                                studyActive -> "Studying"
                                studyElapsedMs > 0 || pomoRunning -> "Paused"
                                else -> "Stopwatch"
                            },
                            time = fmtHms(elapsedSec),
                            sub = "",
                            arcFrac = 1f - (elapsedSec % 60) / 60f,
                            waterFrac = goalFrac,
                            size = ringSize)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val tiles = listOf(
                        Triple("Today", fmtMs(todayMs), null as (() -> Unit)?),
                        Triple("Goal",
                            if (goalMin > 0) "${goalMin} min ›" else "Set goal ›",
                            { onPage("Settings") } as (() -> Unit)?),
                        Triple("State",
                            if (studyActive) "Studying"
                            else if (studyElapsedMs > 0) "Paused" else "Ready",
                            null as (() -> Unit)?))
                    tiles.forEach { (label, value, action) ->
                        var tileMod = Modifier.weight(1f).clip(RoundedCornerShape(Ocean.RadiusCard))
                            .background(Ocean.Card)
                            .border(1.dp, Ocean.Border, RoundedCornerShape(Ocean.RadiusCard))
                        if (action != null) tileMod = tileMod.clickable { action() }
                            .semantics { contentDescription = "Daily goal, open Settings" }
                        Column(tileMod.padding(vertical = 10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            T(label.uppercase(), 10, Ocean.Orange, true)
                            Spacer(Modifier.height(3.dp))
                            T(value, 15, Ocean.Text, true)
                        }
                    }
                }
                StudyGoalBar(todayMs, goalMin)
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(999.dp))
                        .background(Ocean.Card).border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                        .clickable { showManual = true }, contentAlignment = Alignment.Center) {
                        T("+ Add time", 15, Ocean.Orange, true)
                    }
                    Box(Modifier.weight(1f).height(48.dp).clip(RoundedCornerShape(999.dp))
                        .background(Ocean.Card).border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                        .clickable { openTable() }, contentAlignment = Alignment.Center) {
                        T("Study Table", 15, Ocean.Orange, true)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(54.dp).clip(RoundedCornerShape(999.dp))
                    .background(Ocean.Orange)
                    .clickable { if (studyActive) stopStudy() else startStudy() },
                    contentAlignment = Alignment.Center) {
                    T(stopwatchLabel, 17, Ocean.OnOrange, true)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
    if (completedPomo != null) {
        AlertDialog(onDismissRequest = { completedPomo = null }, containerColor = Ocean.Card,
            title = { T("Congratulations", 22, Ocean.Text, true) },
            text = { T("${completedPomo} min Pomodoro complete. Study time saved.", 15, Ocean.Muted) },
            confirmButton = {
                PrimaryBtn("Exit") { completedPomo = null; resumeTick++ }
            })
    }
    if (showManual) ManualSheet { showManual = false; manualTick++ }
}

private fun fmtHms(totalSec: Long): String =
    "%d:%02d:%02d".format(totalSec / 3600, (totalSec / 60) % 60, totalSec % 60)

/* ---------------- Legacy locked-study segment ---------------- */

/**
 * Older versions recorded study during a dive as a separate segment.
 * Study now counts only through the study stopwatch (auto-saved on
 * Back/Pause/session end), so a legacy segment is recorded here only
 * when the stopwatch holds nothing — never both for the same minutes.
 */
private fun recordLockedStudy(ctx: Context): Int {
    val start = Prefs.getLong(ctx, "lockedStudyStartMs")
    if (start <= 0) return 0
    if (Prefs.studyTimerElapsedMs(ctx) > 0) { clearLockedStudySegment(ctx); return 0 }
    val subject = Prefs.getStr(ctx, "lockedStudySubject")
    val cap = Prefs.getLong(ctx, "lockedStudySessionEndMs")
    val end = if (cap > start) minOf(System.currentTimeMillis(), cap) else System.currentTimeMillis()
    clearLockedStudySegment(ctx)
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

/* ---------------- Session (always strict) ---------------- */

@Composable fun SessionScreen(refresh: Int, onDone: () -> Unit, onSupport: () -> Unit = onDone) {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var resumed by remember { mutableStateOf(true) }
    var studyTick by remember { mutableStateOf(0) }
    // The session this screen is showing, tracked across Pomodoro
    // phases. Finishing is driven from these tracked values, not from
    // a one-shot effect keyed on "time left", so the Congratulations
    // screen shows reliably when the timer reaches 00:00 — including
    // when the service, landscape timer or block screen finished the
    // session first, or the phase rolled into a break/next cycle.
    var trackedEnd by remember { mutableStateOf(Prefs.sessionEnd(ctx)) }
    var trackedStart by remember { mutableStateOf(Prefs.getLong(ctx, "sessionStartMs")) }
    val initialPlanned = remember { Prefs.getInt(ctx, "sessionMinutes", 25) }
    val initialPomodoro = remember { Prefs.getBool(ctx, "sessionPomodoro") }
    val initialStudyMode = remember { Prefs.getBool(ctx, "sessionStudy") }
    val plannedTotal = if (initialPomodoro)
        Prefs.getInt(ctx, "pomoFocus", initialPlanned).coerceIn(1, 240) *
            Prefs.getInt(ctx, "pomoCycles", 4).coerceIn(1, BlockOnLogic.POMODORO_MAX_CYCLES)
    else initialPlanned
    var finished by remember { mutableStateOf<Int?>(null) }
    var finishedStudy by remember { mutableStateOf(0) }
    var finishHandled by remember { mutableStateOf(false) }

    DisposableEffect(ctx) {
        val activity = ctx as? ComponentActivity
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> resumed = true
                Lifecycle.Event.ON_PAUSE -> resumed = false
                else -> {}
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(resumed) {
        if (resumed) while (true) { now = System.currentTimeMillis(); delay(500) }
    }
    // Mounted with no session at all (already congratulated elsewhere
    // or nothing running): record any legacy study segment, go Home.
    LaunchedEffect(Unit) {
        if (trackedEnd == 0L) {
            recordLockedStudy(ctx)
            // Already congratulated elsewhere: consume the pending flag
            // too. Otherwise leave it — MainShell shows it on resume.
            if (Prefs.getBool(ctx, "suppressNextSessionCongrats")) {
                Prefs.setBool(ctx, "suppressNextSessionCongrats", false)
                Prefs.clearSessionFinishedPending(ctx)
            }
            onDone()
        }
    }
    LaunchedEffect(now, resumed) {
        if (!resumed || finished != null || finishHandled || trackedEnd <= 0) return@LaunchedEffect
        // A Study Pomodoro running during the session keeps rolling here.
        if (advanceLocalPomodoro(ctx, now) != null) studyTick++
        val currentEnd = Prefs.sessionEnd(ctx)
        when {
            currentEnd == 0L -> {
                // Finished elsewhere. If landscape/block already showed
                // Congratulations, go straight Home instead of twice.
                finishHandled = true
                if (Prefs.getBool(ctx, "suppressNextSessionCongrats")) {
                    Prefs.setBool(ctx, "suppressNextSessionCongrats", false)
                    Prefs.clearSessionFinishedPending(ctx)
                    recordLockedStudy(ctx)
                    onDone()
                } else {
                    val savedBefore = sessionStudySavedTotal(ctx)
                    val legacy = recordLockedStudy(ctx)
                    val finalStudy = if (initialStudyMode) { Prefs.clearStudyTimer(ctx); 0 }
                        else if (Prefs.getBool(ctx, "tablePomoRunning"))
                            autoSaveStudyKeepingRunning(ctx, now)
                        else saveStudyFinal(ctx, now)
                    finishedStudy = savedBefore + legacy + finalStudy
                    finished = plannedTotal
                }
            }
            now >= trackedEnd -> {
                val savedBefore = sessionStudySavedTotal(ctx)
                if (Prefs.reconcileSession(ctx)) {
                    // Break or next cycle: track the new phase end.
                    trackedEnd = Prefs.sessionEnd(ctx)
                    trackedStart = Prefs.getLong(ctx, "sessionStartMs")
                } else {
                    finishHandled = true
                    val legacy = recordLockedStudy(ctx)
                    val finalStudy = if (initialStudyMode) { Prefs.clearStudyTimer(ctx); 0 }
                        else if (Prefs.getBool(ctx, "tablePomoRunning"))
                            autoSaveStudyKeepingRunning(ctx, now)
                        else saveStudyFinal(ctx, now)
                    finishedStudy = savedBefore + legacy + finalStudy
                    finished = plannedTotal
                }
            }
            currentEnd != trackedEnd -> {
                trackedEnd = currentEnd
                trackedStart = Prefs.getLong(ctx, "sessionStartMs")
            }
        }
    }

    if (finished != null) {
        Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Ocean.RadiusCard))
                .background(Ocean.Card)
                .border(1.dp, Ocean.Border, RoundedCornerShape(Ocean.RadiusCard))
                .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                LogoImage(84)
                Spacer(Modifier.height(16.dp))
                T("Congratulations", 30, Ocean.Text, true)
                Spacer(Modifier.height(8.dp))
                T("${finished} min added.", 17, Ocean.Orange, true)
                if (finishedStudy > 0) {
                    Spacer(Modifier.height(4.dp))
                    T("Study: $finishedStudy min saved", 15, Ocean.Orange)
                }
                Spacer(Modifier.height(4.dp))
                T("Streak: ${StreakFreeze.streakWithFreeze(ctx)} ${if (StreakFreeze.streakWithFreeze(ctx) == 1) "day" else "days"}",
                    15, Ocean.Muted)
            }
            Spacer(Modifier.weight(1f))
            PrimaryBtn("Exit", Modifier.fillMaxWidth()) {
                Prefs.clearSessionFinishedPending(ctx); onDone()
            }
            Spacer(Modifier.height(10.dp))
            GhostBtn("Share", Modifier.fillMaxWidth()) {
                shareText(ctx, "I just finished a ${finished} min ${if (initialStudyMode) "study" else "focus"} session with BlockOn — Break your addiction. blockon.pages.dev")
            }
            val lastSupport = Prefs.getLong(ctx, "supportCardAt")
            if (System.currentTimeMillis() - lastSupport > 7 * 86400000L) {
                Spacer(Modifier.height(14.dp))
                OceanCard {
                    T("BlockOn is free. A small support keeps it free.", 14, Ocean.Muted)
                    Row { GhostBtn("Support") { Prefs.setLong(ctx, "supportCardAt", System.currentTimeMillis()); onSupport() }
                        Spacer(Modifier.width(10.dp)); GhostBtn("Dismiss") { Prefs.setLong(ctx, "supportCardAt", System.currentTimeMillis()) } }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        return
    }

    val end = if (trackedEnd > 0) trackedEnd else Prefs.sessionEnd(ctx)
    val studyMode = Prefs.getBool(ctx, "sessionStudy")
    val pomodoro = Prefs.getBool(ctx, "sessionPomodoro")
    val onBreak = Prefs.getBool(ctx, "pomoBreak") || Prefs.getBool(ctx, "pomodoroBreak")
    val planned = Prefs.getInt(ctx, "sessionMinutes", 25)
    val start = if (trackedStart > 0) trackedStart else Prefs.getLong(ctx, "sessionStartMs")
    val leftMs = (end - now).coerceAtLeast(0)
    val elapsedFrac = if (planned > 0 && start > 0 && end > start)
        ((now - start).toFloat() / (end - start).toFloat()).coerceIn(0f, 1f) else 0f
    // Live study state: after Back from landscape the study timer is
    // still counting (minutes auto-saved), so this shows Pause.
    val studyRunning = Prefs.studyTimerRunning(ctx)
    val studyElapsedMs = Prefs.studyTimerElapsedMs(ctx, now)
    val pomoRunning = Prefs.getBool(ctx, "tablePomoRunning")
    val pomoPaused = Prefs.getBool(ctx, "tablePomoPaused")
    val studyActive = studyRunning || (pomoRunning && !pomoPaused)
    val studyLabel = when {
        Prefs.studyFocusOn(ctx) || studyActive -> "Stop studying"
        studyElapsedMs > 0 || (pomoRunning && pomoPaused) -> "Resume Study"
        else -> "Start Study"
    }
    val s = leftMs / 1000

    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            LogoImage(38); Spacer(Modifier.width(10.dp))
            T(when {
                onBreak -> "Break time"
                studyMode -> "Study focus"
                else -> "Focus session"
            }, 15, Ocean.Orange, true)
            Spacer(Modifier.weight(1f))
            if (pomodoro) Box(Modifier.clip(RoundedCornerShape(999.dp))
                .background(Ocean.Card)
                .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                .padding(horizontal = 12.dp, vertical = 6.dp)) {
                val cyclesTotal = Prefs.getInt(ctx, "pomoCycles", 4).coerceIn(1, BlockOnLogic.POMODORO_MAX_CYCLES)
                T("Cycle ${minOf(Prefs.getInt(ctx, "pomoCycle", 1), cyclesTotal)} of $cyclesTotal",
                    13, Ocean.Orange, true)
            }
        }
        Spacer(Modifier.weight(1f))
        // Beautiful session card: logo, status, big countdown,
        // locked-until, progress and the live study line in one place.
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Ocean.RadiusCard))
            .background(Ocean.Card)
            .border(1.dp, Ocean.Border, RoundedCornerShape(Ocean.RadiusCard))
            .padding(horizontal = 22.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            LogoImage(68)
            Spacer(Modifier.height(10.dp))
            Box(Modifier.clip(RoundedCornerShape(999.dp))
                .background(Ocean.Card)
                .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                .padding(horizontal = 14.dp, vertical = 5.dp)) {
                T(if (onBreak) "Break · bag apps only" else "Focus mode on", 14, Ocean.Orange, true)
            }
            Spacer(Modifier.height(14.dp))
            // Tapping the big time opens the landscape countdown.
            Box(Modifier.clickable(remember { MutableInteractionSource() }, null) {
                ctx.startActivity(Intent(ctx, com.miskatul.blockon.ui.TableTimerActivity::class.java)
                    .putExtra("mode", if (pomodoro) "pomodoro" else "focus"))
            }) {
                T(String.format(Locale.US, "%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60),
                    64, Ocean.Text, true)
            }
            Spacer(Modifier.height(6.dp))
            T(if (onBreak) "Break until ${clock(end)} · bag apps only"
              else "Locked until ${clock(end)}", 16, Ocean.Orange, true)
            when {
                studyRunning -> {
                    val es = studyElapsedMs / 1000
                    T("Studying · " + String.format(Locale.US, "%02d:%02d:%02d",
                        es / 3600, es / 60 % 60, es % 60),
                        13, Ocean.Orange, true, Modifier.padding(top = 6.dp))
                }
                pomoRunning && !pomoPaused ->
                    T("Study Pomodoro · break", 13, Ocean.Orange, true, Modifier.padding(top = 6.dp))
                studyElapsedMs > 0 -> {
                    val es = studyElapsedMs / 1000
                    T("Study paused · " + String.format(Locale.US, "%02d:%02d:%02d",
                        es / 3600, es / 60 % 60, es % 60),
                        13, Ocean.Muted, true, Modifier.padding(top = 6.dp))
                }
                studyMode ->
                    T("Studying", 13, Ocean.Orange, true, Modifier.padding(top = 6.dp))
            }
            Spacer(Modifier.height(18.dp))
            Box(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(99.dp)).background(Ocean.Bg)) {
                Box(Modifier.fillMaxWidth(elapsedFrac).fillMaxHeight()
                    .clip(RoundedCornerShape(99.dp))
                    .background(SolidColor(Ocean.DeepOrange)))
            }
        }
        Spacer(Modifier.weight(1f))
        // Start Study opens the landscape study timer; while study is
        // counting (including after Back from landscape) it is Pause,
        // which auto-saves the study minutes. No Landscape button.
        PrimaryBtn(studyLabel, Modifier.fillMaxWidth()) {
            if (Prefs.studyFocusOn(ctx) || studyActive) {
                val saved = stopStudying(ctx)
                studyTick++
                toast(ctx, if (saved >= 1) "Stopped · saved $saved min study" else "Stopped")
            } else if (!lockReady(ctx)) {
                // permission screen opened by lockReady
            } else {
                // Already on the permanent focus page: study joins it.
                resumeStudyAndLocalPomodoro(ctx)
                Prefs.setStudyFocusOn(ctx, true)
                studyTick++
            }
        }
        if (Prefs.studyFocusOn(ctx)) {
            Spacer(Modifier.height(10.dp))
            GhostBtn("Study Table", Modifier.fillMaxWidth()) {
                ctx.startActivity(Intent(ctx,
                    com.miskatul.blockon.ui.TableTimerActivity::class.java)
                    .putExtra("mode", "study"))
            }
        }
        Spacer(Modifier.height(12.dp))
        BagCard(launch = true, slot = 58, bagVersion = refresh + studyTick)
    }
}

fun shareText(ctx: android.content.Context, text: String) {
    val i = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
    ctx.startActivity(Intent.createChooser(i, "Share"))
}
