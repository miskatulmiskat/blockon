package com.miskatul.blockon

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.draw.scale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miskatul.blockon.ui.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable fun ShieldBadge() { LogoImage(104) }

private fun fmtClockMinOfDay(minOfDay: Int): String {
    val m = ((minOfDay % 1440) + 1440) % 1440
    val h24 = m / 60; val h12 = if (h24 % 12 == 0) 12 else h24 % 12
    return "%d:%02d %s".format(h12, m % 60, if (h24 < 12) "AM" else "PM")
}
private fun routineDuration(r: Routine): Int {
    val d = r.endMin - r.startMin
    return if (d > 0) d else d + 1440
}
private fun routineIcon(name: String): androidx.compose.ui.graphics.vector.ImageVector {
    val n = name.lowercase()
    return when {
        listOf("sleep", "night", "ঘুম", "রাত").any { it in n } -> Icons.Filled.Bedtime
        listOf("study", "read", "book", "পড়া", "exam").any { it in n } -> Icons.Filled.MenuBook
        listOf("work", "office", "কাজ").any { it in n } -> Icons.Filled.Work
        listOf("gym", "exercise", "run", "walk", "sport").any { it in n } -> Icons.Filled.DirectionsRun
        listOf("family", "পরিবার").any { it in n } -> Icons.Filled.Favorite
        else -> Icons.Filled.Shield
    }
}

/** Floating animated badge (routine / content block). */
@Composable private fun AnimatedBadge(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    val transition = rememberInfiniteTransition(label = "badge")
    val t by transition.animateFloat(0f, (2 * Math.PI).toFloat(),
        infiniteRepeatable(tween(4200, easing = LinearEasing)), label = "badgeT")
    val floatY = (sin(t) * 8f).roundToInt()
    val pulse = 1f + 0.05f * sin(t * 2f)
    Box(Modifier.size(132.dp).clearAndSetSemantics { }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            for (i in 0 until 8) {
                val a = i * 2.399f + t * 0.25f
                val rad = size.minDimension * (0.38f + (i % 3) * 0.05f)
                drawCircle(Ocean.DeepOrange.copy(alpha = .35f + (i % 4) * .12f),
                    radius = 2.5f + (i % 3) * 1.6f,
                    center = Offset(center.x + rad * kotlin.math.cos(a),
                        center.y + rad * sin(a)))
            }
        }
        Box(Modifier.size(104.dp).offset { IntOffset(0, floatY) }.scale(pulse)
            .clip(CircleShape).background(Ocean.Card)
            .border(1.dp, Ocean.Border, CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Ocean.Orange, modifier = Modifier.size(52.dp))
        }
    }
}

@Composable private fun BlockHeader(sub: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        LogoImage(42)
        Spacer(Modifier.width(12.dp))
        Column {
            T("BlockOn", 18, Ocean.Text, true)
            T(sub, 14, Ocean.Orange, true)
        }
    }
}

@Composable private fun MyWhyText() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val why = Prefs.getStr(ctx, "myWhy").trim().take(80).ifEmpty { "Stay focused" }
    Text(why, color = Ocean.Orange, fontSize = 24.sp,
        fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk,
        textAlign = TextAlign.Center, lineHeight = 30.sp, maxLines = 2,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
}

@Composable private fun BlockPill(text: String) {
    Box(Modifier.clip(RoundedCornerShape(999.dp)).background(Ocean.Card)
        .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
        .padding(horizontal = 14.dp, vertical = 5.dp)) {
        T(text, 14, Ocean.Orange, true)
    }
}

/**
 * Block surface.
 * - Session: countdown card; at 00:00 (or if the session already
 *   finished before this screen opened) Congratulations + Exit.
 * - Routine: routine name, time range, duration and a matching
 *   animation; when the routine ends, Congratulations + Exit.
 * - Reels/website: beautiful card, deliberately no timer.
 * - Limit: session-style countdown card.
 */
class BlockActivity : ComponentActivity() {
    private val blockReason = mutableStateOf("session")
    private val blockKey = mutableStateOf("")
    private val intentTick = mutableStateOf(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        blockReason.value = intent.getStringExtra("reason") ?: "session"
        blockKey.value = intent.getStringExtra("key") ?: ""
        intentTick.value++
    }

    /** Close a non-permanent block card back to Home (no Bag row). */
    fun closeToHome() {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try { startActivity(home) } catch (_: Exception) {}
        finish()
    }

    override fun onResume() { super.onResume(); Prefs.setOwnForeground(this, true) }
    override fun onPause() { Prefs.setOwnForeground(this, false); super.onPause() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        blockReason.value = intent.getStringExtra("reason") ?: "session"
        blockKey.value = intent.getStringExtra("key") ?: ""
        val initialEnd = Prefs.sessionEnd(this)
        val initialPlanned = Prefs.getInt(this, "sessionMinutes", 25)
        val initialPomodoro = Prefs.getBool(this, "sessionPomodoro")
        val initialStudyMode = Prefs.getBool(this, "sessionStudy")
        val plannedTotal = if (initialPomodoro)
            Prefs.getInt(this, "pomoFocus", initialPlanned).coerceIn(1, 240) *
                Prefs.getInt(this, "pomoCycles", 4).coerceIn(1, BlockOnLogic.POMODORO_MAX_CYCLES)
        else initialPlanned
        val savedStudyBefore = sessionStudySavedTotal(this)
        // Routine that is blocking right now (captured before any
        // reconcile, so its end can be celebrated on this screen).
        val initialRoutine = Prefs.routineActiveNow(this)
        Prefs.reconcileSession(this)
        // Session already finished elsewhere but its Congratulations
        // was never shown: show it here instead of a dead 00:00:00.
        val pendingMinutes = if (initialEnd <= 0 && Prefs.sessionFinishedPending(this))
            Prefs.lastSessionFinishedMinutes(this).coerceAtLeast(1) else null
        // Pending flag is cleared on Exit, after it has been shown —
        // clearing here would lose it if the user leaves via Home.
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Ocean.Orange, background = Ocean.Bg)) {
                var now by remember { mutableStateOf(System.currentTimeMillis()) }
                var trackedEnd by remember { mutableStateOf(
                    if (Prefs.sessionEnd(this@BlockActivity) > 0)
                        Prefs.sessionEnd(this@BlockActivity) else initialEnd) }
                var finished by remember { mutableStateOf<Int?>(pendingMinutes) }
                var finishedStudy by remember { mutableStateOf(0) }
                var finishHandled by remember { mutableStateOf(pendingMinutes != null) }
                var finishedRoutine by remember { mutableStateOf<Routine?>(null) }
                var finishedRoutineName by remember { mutableStateOf<String?>(null) }
                var routineSeen by remember { mutableStateOf(initialRoutine) }
                LaunchedEffect(intentTick.value) {
                    if (intentTick.value > 0) {
                        val endNow = Prefs.sessionEnd(this@BlockActivity)
                        if (endNow > 0) {
                            finished = null; finishHandled = false; trackedEnd = endNow
                        }
                        finishedRoutine = null; finishedRoutineName = null
                        routineSeen = Prefs.routineActiveNow(this@BlockActivity)
                    }
                }
                fun exitToMain(clearCongrats: Boolean = false) {
                    if (clearCongrats) {
                        Prefs.clearSessionFinishedPending(this@BlockActivity)
                        Prefs.clearRoutineFinishedPending(this@BlockActivity)
                    }
                    startActivity(Intent(this@BlockActivity, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                    finish()
                }
                fun showSessionCongrats() {
                    finishHandled = true
                    val finalStudy = if (Prefs.getBool(this@BlockActivity, "sessionStudy")) {
                        Prefs.clearStudyTimer(this@BlockActivity); 0
                    } else if (Prefs.getBool(this@BlockActivity, "tablePomoRunning"))
                        autoSaveStudyKeepingRunning(this@BlockActivity, now)
                    else saveStudyFinal(this@BlockActivity, now)
                    finishedStudy = savedStudyBefore + finalStudy
                    Prefs.setBool(this@BlockActivity, "suppressNextSessionCongrats", true)
                    finished = if (Prefs.getBool(this@BlockActivity, "sessionPomodoro"))
                        Prefs.getInt(this@BlockActivity, "pomoFocus", plannedTotal)
                            .coerceIn(1, 240) *
                            Prefs.getInt(this@BlockActivity, "pomoCycles", 4).coerceIn(1, BlockOnLogic.POMODORO_MAX_CYCLES)
                    else Prefs.getInt(this@BlockActivity, "sessionMinutes", plannedTotal)
                }
                LaunchedEffect(Unit) {
                    while (true) { delay(500); now = System.currentTimeMillis() }
                }
                LaunchedEffect(now) {
                    if (finished == null && !finishHandled && initialEnd > 0) {
                        val currentEnd = Prefs.sessionEnd(this@BlockActivity)
                        when {
                            currentEnd == 0L -> showSessionCongrats()
                            now >= trackedEnd -> {
                                if (Prefs.reconcileSession(this@BlockActivity))
                                    trackedEnd = Prefs.sessionEnd(this@BlockActivity)
                                else showSessionCongrats()
                            }
                            currentEnd != trackedEnd -> trackedEnd = currentEnd
                        }
                    }
                    // Routine end: the routine that was blocking is
                    // no longer active -> Congratulations + Exit.
                    if (blockReason.value == "routine" && finished == null &&
                        finishedRoutine == null && finishedRoutineName == null) {
                        val active = Prefs.routineActiveNow(this@BlockActivity)
                        when {
                            active != null -> routineSeen = active
                            routineSeen != null -> finishedRoutine = routineSeen
                            Prefs.routineFinishedPending(this@BlockActivity) ->
                                finishedRoutineName =
                                    Prefs.routineFinishedName(this@BlockActivity).trim()
                                        .ifEmpty { "Routine" }
                            // Nothing is blocking and no finish is pending:
                            // leave instead of inventing a routine name.
                            // MainShell shows any pending Congratulations.
                            else -> exitToMain()
                        }
                    }
                }
                val end = Prefs.sessionEnd(this@BlockActivity)
                val planned = Prefs.getInt(this@BlockActivity, "sessionMinutes", 25)
                val start = Prefs.getLong(this@BlockActivity, "sessionStartMs")
                val leftMs = (end - now).coerceAtLeast(0)
                val frac = if (planned > 0 && start > 0 && end > start)
                    ((now - start).toFloat() / (end - start).toFloat()).coerceIn(0f, 1f) else 0f
                val onBreak = Prefs.isPomodoroBreak(this@BlockActivity)
                val activeRoutine = if (blockReason.value == "routine")
                    Prefs.routineActiveNow(this@BlockActivity) else null
                OceanBg {
                    when {
                        blockReason.value == "study" && Prefs.studyFocusBlocking(this@BlockActivity) &&
                            finished == null -> {
                            StudyFocusScreen(onStop = { exitToMain() })
                        }
                        finished != null || finishedRoutine != null || finishedRoutineName != null -> {
                            Column(Modifier.fillMaxSize()
                                .padding(horizontal = 22.dp, vertical = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Spacer(Modifier.weight(1f))
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp))
                                    .background(Ocean.Card)
                                    .border(1.dp, Ocean.Border, RoundedCornerShape(32.dp))
                                    .padding(horizontal = 24.dp, vertical = 28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    AnimatedBadge(Icons.Filled.CheckCircle)
                                    Spacer(Modifier.height(10.dp))
                                    Text("Congratulations!", color = Ocean.Text, fontSize = 30.sp,
                                        fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk,
                                        textAlign = TextAlign.Center)
                                    Spacer(Modifier.height(8.dp))
                                    val r = finishedRoutine
                                    if (finished == null && r == null &&
                                        finishedRoutineName != null) {
                                        Text("$finishedRoutineName complete",
                                            color = Ocean.Orange, fontSize = 18.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = SpaceGrotesk,
                                            textAlign = TextAlign.Center)
                                    } else if (r != null && finished == null) {
                                        Text("${r.name} complete", color = Ocean.Orange,
                                            fontSize = 18.sp, fontWeight = FontWeight.Bold,
                                            fontFamily = SpaceGrotesk, textAlign = TextAlign.Center)
                                        Spacer(Modifier.height(4.dp))
                                        T("${fmtClockMinOfDay(r.startMin)} – ${fmtClockMinOfDay(r.endMin)} · " +
                                            "${fmtMin(routineDuration(r))} blocked",
                                            15, Ocean.Muted)
                                    } else {
                                        T("${finished} min added.", 17, Ocean.Orange, true)
                                        if (finishedStudy > 0) {
                                            Spacer(Modifier.height(4.dp))
                                            T("Study: $finishedStudy min saved", 15, Ocean.Muted)
                                        }
                                    }
                                    Spacer(Modifier.height(4.dp))
                                    val streakDays = StreakFreeze.streakWithFreeze(this@BlockActivity)
                                    T("Streak: $streakDays " +
                                        if (streakDays == 1) "day" else "days",
                                        15, Ocean.Muted)
                                }
                                Spacer(Modifier.weight(1f))
                                PrimaryBtn("Exit", Modifier.fillMaxWidth()) { exitToMain(clearCongrats = true) }
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                        blockReason.value == "routine" && activeRoutine != null -> {
                            val r = activeRoutine
                            val cal = Calendar.getInstance().apply { timeInMillis = now }
                            val minsNow = cal.get(Calendar.HOUR_OF_DAY) * 60 +
                                cal.get(Calendar.MINUTE)
                            val elapsed = if (r.startMin <= r.endMin) minsNow - r.startMin
                                else if (minsNow >= r.startMin) minsNow - r.startMin
                                else minsNow + 1440 - r.startMin
                            val rFrac = (elapsed.toFloat() /
                                routineDuration(r).coerceAtLeast(1)).coerceIn(0f, 1f)
                            Column(Modifier.fillMaxSize()
                                .padding(horizontal = 22.dp, vertical = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                BlockHeader("Routine on")
                                Spacer(Modifier.weight(1f))
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp))
                                    .background(Ocean.Card)
                                    .border(1.dp, Ocean.Border, RoundedCornerShape(32.dp))
                                    .padding(horizontal = 24.dp, vertical = 26.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    AnimatedBadge(routineIcon(r.name))
                                    Spacer(Modifier.height(12.dp))
                                    BlockPill("Routine")
                                    Spacer(Modifier.height(12.dp))
                                    Text(r.name, color = Ocean.Text, fontSize = 30.sp,
                                        fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk,
                                        textAlign = TextAlign.Center)
                                    Spacer(Modifier.height(8.dp))
                                    T("${fmtClockMinOfDay(r.startMin)} – ${fmtClockMinOfDay(r.endMin)}",
                                        18, Ocean.Orange, true)
                                    Spacer(Modifier.height(4.dp))
                                    T("${fmtMin(routineDuration(r))} blocked · " +
                                        "until ${fmtClockMinOfDay(r.endMin)}", 15, Ocean.Muted)
                                    Spacer(Modifier.height(18.dp))
                                    Box(Modifier.fillMaxWidth().height(9.dp)
                                        .clip(RoundedCornerShape(99.dp)).background(Ocean.Bg)
                                        .border(1.dp, Ocean.Border, RoundedCornerShape(99.dp))) {
                                        Box(Modifier.fillMaxWidth(rFrac).fillMaxHeight()
                                            .clip(RoundedCornerShape(99.dp))
                                            .background(Ocean.DeepOrange))
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    MyWhyText()
                                }
                                Spacer(Modifier.weight(1f))
                                // ONE emergency key only: Sleeping routine
                                // shows its Sleeping key, every other
                                // routine the weekly key. Small corner
                                // icon, hold 3s, no big button.
                                if (Prefs.isSleepRoutine(this@BlockActivity, r)) {
                                    if (!Prefs.sleepEmergencyUnlocked(this@BlockActivity) &&
                                        !Prefs.dailyEmergencyUnlocked(this@BlockActivity) &&
                                        Prefs.emergencyKeysLeft(this@BlockActivity) > 0)
                                        EmergencyKeyIcon {
                                            if (Prefs.useSleepEmergencyKey(this@BlockActivity))
                                                closeToHome()
                                        }
                                } else {
                                    DailyEmergencyBtn { closeToHome() }
                                    GhostBtn("Close", Modifier.fillMaxWidth()) { closeToHome() }
                                    Spacer(Modifier.height(8.dp))
                                }
                            }
                        }
                        blockReason.value == "limit" || blockReason.value == "cycle" -> {
                            val isCycle = blockReason.value == "cycle"
                            val cycleKey = if (blockKey.value == "reels") "reels"
                                else "app:" + blockKey.value
                            val until = if (isCycle)
                                Prefs.cycleBlockedUntil(this@BlockActivity, cycleKey) else 0L
                            val full = isCycle &&
                                Prefs.cycleTotalMinToday(this@BlockActivity, cycleKey) >=
                                    Prefs.cycleCapMinFor(this@BlockActivity, cycleKey)
                            val pauseOver = isCycle && !full && until <= now
                            Column(Modifier.fillMaxSize()
                                .padding(horizontal = 22.dp, vertical = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                BlockHeader(if (isCycle) "Cycle limit" else "Daily limit reached")
                                Spacer(Modifier.weight(1f))
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp))
                                    .background(Ocean.Card)
                                    .border(1.dp, Ocean.Border, RoundedCornerShape(32.dp))
                                    .padding(horizontal = 24.dp, vertical = 28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    AnimatedBadge(Icons.Filled.HourglassEmpty)
                                    Spacer(Modifier.height(12.dp))
                                    BlockPill(if (blockKey.value == "reels") "Reels / Shorts"
                                              else "App limit")
                                    Spacer(Modifier.height(14.dp))
                                    Text(when {
                                            full -> "Done for today"
                                            pauseOver -> "Break over"
                                            isCycle -> "Take a break"
                                            else -> "Daily limit reached"
                                        }, color = Ocean.Text, fontSize = 29.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = SpaceGrotesk,
                                        textAlign = TextAlign.Center)
                                    Spacer(Modifier.height(10.dp))
                                    T(when {
                                            full -> "${Prefs.cycleCapMinFor(this@BlockActivity, cycleKey)} min total reached · fully off till tomorrow"
                                            pauseOver -> "You can open it again now"
                                            isCycle -> "Opens again at ${clock(until)} · " +
                                                "${Prefs.cycleUseMinFor(this@BlockActivity, cycleKey)} min use / " +
                                                "${Prefs.cyclePauseMinFor(this@BlockActivity, cycleKey)} min pause"
                                            else -> Apps.label(this@BlockActivity, blockKey.value) +
                                                " opens again tomorrow"
                                        }, 15, Ocean.Muted)
                                    Spacer(Modifier.height(10.dp))
                                    MyWhyText()
                                }
                                Spacer(Modifier.weight(1f))
                                DailyEmergencyBtn { closeToHome() }
                                GhostBtn("Close", Modifier.fillMaxWidth()) { closeToHome() }
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                        blockReason.value == "reels" || blockReason.value == "website" || blockReason.value == "adult" -> {
                            val isReels = blockReason.value == "reels"
                            val isAdult = blockReason.value == "adult"
                            Column(Modifier.fillMaxSize()
                                .padding(horizontal = 22.dp, vertical = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                BlockHeader("Focus mode on")
                                Spacer(Modifier.weight(1f))
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp))
                                    .background(Ocean.Card)
                                    .border(1.dp, Ocean.Border, RoundedCornerShape(32.dp))
                                    .padding(horizontal = 24.dp, vertical = 28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    AnimatedBadge(if (isReels) Icons.Filled.PlayCircle else Icons.Filled.Shield)
                                    Spacer(Modifier.height(12.dp))
                                    BlockPill(if (isReels) "Reels / Shorts" else if (isAdult) "Adult Shield" else "Website")
                                    Spacer(Modifier.height(14.dp))
                                    Text(if (isReels) "Reels blocked\nfor focus"
                                         else if (isAdult) "Blocked.\nYou are stronger."
                                         else "Website blocked",
                                        color = Ocean.Text, fontSize = 29.sp,
                                        fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk,
                                        textAlign = TextAlign.Center, lineHeight = 34.sp)
                                    Spacer(Modifier.height(10.dp))
                                    if (isAdult) {
                                        Text("চোখ বাঁচাও, মন বাঁচাও। তুমি এর চেয়ে বড়।",
                                            color = Ocean.Text, fontSize = 16.sp,
                                            fontWeight = FontWeight.Bold,
                                            textAlign = TextAlign.Center)
                                        Spacer(Modifier.height(4.dp))
                                        T("Guard your eyes, guard your heart. You are bigger than this.",
                                            13, Ocean.Muted)
                                        Spacer(Modifier.height(10.dp))
                                    }
                                    if (!isReels && !isAdult && blockKey.value.isNotBlank()) {
                                        BlockPill(blockKey.value)
                                        Spacer(Modifier.height(10.dp))
                                    }
                                    MyWhyText()
                                }
                                Spacer(Modifier.weight(1f))
                                DailyEmergencyBtn { closeToHome() }
                                GhostBtn("Close", Modifier.fillMaxWidth()) { closeToHome() }
                                Spacer(Modifier.height(8.dp))
                            }
                        }
                        else -> {
                            Column(Modifier.fillMaxSize()
                                .padding(horizontal = 22.dp, vertical = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Row(Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    LogoImage(42)
                                    Spacer(Modifier.width(12.dp))
                                    Column {
                                        T("BlockOn", 18, Ocean.Text, true)
                                        T(if (onBreak) "Break time" else "Focus mode on",
                                            14, Ocean.Orange, true)
                                    }
                                    Spacer(Modifier.weight(1f))
                                    if (Prefs.getBool(this@BlockActivity, "sessionPomodoro") &&
                                        end > 0) {
                                        val cyclesTotal = Prefs.getInt(
                                            this@BlockActivity, "pomoCycles", 4).coerceIn(1, BlockOnLogic.POMODORO_MAX_CYCLES)
                                        BlockPill("Cycle " +
                                            "${minOf(Prefs.getInt(this@BlockActivity, "pomoCycle", 1), cyclesTotal)} " +
                                            "of $cyclesTotal")
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp))
                                    .background(Ocean.Card)
                                    .border(1.dp, Ocean.Border, RoundedCornerShape(32.dp))
                                    .padding(horizontal = 22.dp, vertical = 24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally) {
                                    LogoImage(68)
                                    Spacer(Modifier.height(10.dp))
                                    BlockPill(if (onBreak) "Break · bag apps only" else "Focus mode on")
                                    Spacer(Modifier.height(14.dp))
                                    val studyFocus = end <= 0 &&
                                        Prefs.studyTimerRunning(this@BlockActivity)
                                    val sec = if (studyFocus)
                                        Prefs.studyTimerElapsedMs(this@BlockActivity, now) / 1000
                                        else leftMs / 1000
                                    T(String.format(java.util.Locale.US, "%02d:%02d:%02d",
                                        sec / 3600, sec / 60 % 60, sec % 60), 64, Ocean.Text, true)
                                    Spacer(Modifier.height(6.dp))
                                    T(when {
                                            studyFocus -> "Study focus · Bag apps only"
                                            end > now && onBreak ->
                                                "Break until ${clock(end)} · bag apps only"
                                            end > now -> "Locked until ${clock(end)}"
                                            else -> "Stay focused"
                                        }, 16, Ocean.Orange, true)
                                    Spacer(Modifier.height(18.dp))
                                    Box(Modifier.fillMaxWidth().height(9.dp)
                                        .clip(RoundedCornerShape(99.dp)).background(Ocean.Bg)
                                        .border(1.dp, Ocean.Border, RoundedCornerShape(99.dp))) {
                                        Box(Modifier.fillMaxWidth(frac).fillMaxHeight()
                                            .clip(RoundedCornerShape(99.dp))
                                            .background(Ocean.DeepOrange))
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                if (Prefs.studyFocusOn(this@BlockActivity)) {
                                    GhostBtn("Study Table", Modifier.fillMaxWidth()) {
                                        startActivity(Intent(this@BlockActivity,
                                            com.miskatul.blockon.ui.TableTimerActivity::class.java)
                                            .putExtra("mode", "study"))
                                    }
                                    Spacer(Modifier.height(10.dp))
                                    PrimaryBtn(if (Prefs.getBool(this@BlockActivity, "tablePomoRunning")) "Pause study" else "Stop studying", Modifier.fillMaxWidth()) {
                                        stopStudying(this@BlockActivity)
                                        exitToMain()
                                    }
                                    Spacer(Modifier.height(14.dp))
                                }
                                DailyEmergencyBtn { closeToHome() }
                                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    BagCard(launch = true, slot = 58)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Permanent focus / sleep / routine: Back does nothing. The
        // focus page stays until the session ends or Stop studying.
        if (Prefs.sessionEnd(this) > 0 || Prefs.studyFocusBlocking(this) ||
            Prefs.routineActiveNow(this) != null) return
        if (blockReason.value in listOf("limit", "cycle", "reels", "website", "adult")) {
            closeToHome(); return
        }
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }
}

/** Small corner emergency key: hold 3s, out of sight, no big
 *  button to tempt a tap. Releasing early cancels, key not used. */
@Composable fun EmergencyKeyIcon(onUsed: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf(0f) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Box(Modifier.size(44.dp).clip(CircleShape)
            .background(Ocean.Card.copy(alpha = .55f))
            .border(1.dp, Ocean.Border.copy(alpha = .6f), CircleShape)
            .pointerInput(Unit) {
                detectTapGestures(onPress = {
                    val job = scope.launch {
                        val start = System.currentTimeMillis()
                        while (true) {
                            progress = ((System.currentTimeMillis() - start) / 3000f)
                                .coerceIn(0f, 1f)
                            if (progress >= 1f) break
                            delay(16)
                        }
                    }
                    tryAwaitRelease(); job.cancel()
                    if (progress >= 1f) {
                        progress = 0f
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onUsed()
                    } else progress = 0f
                })
            }, contentAlignment = Alignment.Center) {
            if (progress > 0f) Box(Modifier.fillMaxHeight()
                .fillMaxWidth(progress).align(Alignment.CenterStart)
                .background(Ocean.Orange.copy(alpha = .35f)))
            Icon(Icons.Filled.Key, "Emergency key", tint = Ocean.Muted,
                modifier = Modifier.size(18.dp))
        }
    }
    Spacer(Modifier.height(6.dp))
}

/** Weekly emergency key: 1/week, 15 min free, small corner icon. */
@Composable fun DailyEmergencyBtn(onUsed: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    if (Prefs.dailyEmergencyUnlocked(ctx)) return
    if (Prefs.dailyEmergencyLeft(ctx) <= 0) return
    EmergencyKeyIcon { if (Prefs.useDailyEmergencyKey(ctx)) onUsed() }
}

class PauseActivity : ComponentActivity() {
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Abandoning the pause grants NO cooldown: reopening the
        // app pauses again (the old 60s cooldown was the bypass).
        Prefs.clearPauseGuard(this)
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }

    @Deprecated("Deprecated in Java")
    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean) {
        super.onMultiWindowModeChanged(isInMultiWindowMode)
        // Split-screen during the pause: back to full screen (the
        // accessibility split guard also exits split).
        val pkg = Prefs.pauseGuardPkg(this)
        if (isInMultiWindowMode && pkg.isNotEmpty()) {
            try {
                startActivity(Intent(this, PauseActivity::class.java)
                    .putExtra("pkg", pkg)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP))
            } catch (_: Exception) {}
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = intent.getStringExtra("pkg") ?: ""
        // Countdown runs from the persisted guard end, so Home /
        // recents / split relaunches never restart the 10 seconds
        // and never shorten it either.
        if (Prefs.pauseGuardPkg(this) != pkg)
            Prefs.setPauseGuard(this, pkg,
                System.currentTimeMillis() + 10000L)
        FocusService.start(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Ocean.Orange, background = Ocean.Bg)) {
                var secondsLeft by remember { mutableStateOf(10) }
                LaunchedEffect(Unit) {
                    while (true) {
                        val leftMs = Prefs.pauseGuardUntilMs(this@PauseActivity) -
                            System.currentTimeMillis()
                        secondsLeft = ((leftMs + 999) / 1000).toInt()
                            .coerceIn(0, 10)
                        if (leftMs <= 0) break
                        delay(100)
                    }
                }
                val scale by rememberInfiniteTransition(label = "breath").animateFloat(0.85f, 1.15f,
                    infiniteRepeatable(tween(2500), RepeatMode.Reverse), label = "b")
                OceanBg {
                    Column(Modifier.fillMaxSize().padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        ShieldBadge()
                        Spacer(Modifier.height(20.dp))
                        T("Take a breath", 28, Ocean.Text, true)
                        Spacer(Modifier.height(6.dp))
                        T("Opening ${Apps.label(this@PauseActivity, pkg)} in $secondsLeft…",
                            16, Ocean.Muted)
                        Spacer(Modifier.height(24.dp))
                        Box(Modifier.size(130.dp).scale(scale).clip(CircleShape)
                            .background(Ocean.Card)
                            .border(2.dp, Ocean.Border, CircleShape),
                            contentAlignment = Alignment.Center) {
                            T("$secondsLeft", 40, Ocean.Orange, true)
                        }
                        Spacer(Modifier.height(28.dp))
                        if (secondsLeft <= 0) {
                            PrimaryBtn("Close", Modifier.fillMaxWidth()) {
                                // No cooldown: reopening pauses again.
                                Prefs.clearPauseGuard(this@PauseActivity)
                                startActivity(Intent(this@PauseActivity, MainActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                                        Intent.FLAG_ACTIVITY_CLEAR_TOP))
                                finish()
                            }
                            Spacer(Modifier.height(12.dp))
                            GhostBtn("Open anyway", color = Ocean.Orange) {
                                Prefs.clearPauseGuard(this@PauseActivity)
                                Prefs.setLong(this@PauseActivity, "pauseCooldown_$pkg",
                                    System.currentTimeMillis() + 5 * 60000)
                                packageManager.getLaunchIntentForPackage(pkg)
                                    ?.let { startActivity(it) }
                                finish()
                            }
                        }
                    }
                }
            }
        }
    }
}
