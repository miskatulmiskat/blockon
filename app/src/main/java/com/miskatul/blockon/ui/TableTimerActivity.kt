package com.miskatul.blockon.ui

import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.miskatul.blockon.Prefs
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

/**
 * Landscape flip timer (immersive, black).
 * Extras: mode = "study" (stopwatch with Start / Pause / Save, no subject),
 * "pomodoro" / "focus" (countdown to the running session end).
 * The subject extra is accepted for call-site compatibility and ignored —
 * there is no subject UI anywhere.
 *
 * Face: two charcoal cards on a black background, big white hour/minute
 * digits, the date inside the top of the hour card, the weekday inside
 * the top of the minute card, small orange seconds inside the
 * bottom-right of the minute card, a thin seam across each card and a
 * flip animation whenever a digit changes.
 *
 * Controls auto-hide after 3 s; tap anywhere to show them again:
 * Exit top-left, Pomodoro bottom-left, Save + Start/Pause bottom-right.
 *
 * The study stopwatch and the local Pomodoro are timestamp-persisted
 * (see Prefs study-timer API): leaving the app does not stop them, and
 * elapsed/remaining time is rebuilt from stored timestamps on return.
 * Exit stops and saves the study time; Save saves whole minutes and
 * pauses, keeping leftover seconds; Pause freezes the elapsed time.
 */
class TableTimerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        val mode = intent?.getStringExtra("mode") ?: "focus"
        setContent { TableTimerScreen(mode) { finish() } }
    }
}

// Black face, charcoal cards, white digits, orange accent — no green/aqua.
private val CardTop = Color(0xFF232323)
private val CardBottom = Color(0xFF141414)
private val FaceGray = Color(0xFF9A9A9A)
private val ControlBg = Color(0xFF1C1C1C)

/** One charcoal flip card; [topLabel] sits inside its top, [seconds] inside its bottom-right. */
@Composable
private fun FlipCard(value: String, fontSize: Int, topLabel: String, topEnd: Boolean,
                     seconds: String?, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(28.dp))
        .background(Brush.verticalGradient(listOf(CardTop, CardBottom)))
        .border(1.dp, Color.White.copy(alpha = .10f), RoundedCornerShape(28.dp))) {
        AnimatedContent(targetState = value, label = "flip", modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                (slideInVertically(tween(420)) { -it / 2 } + fadeIn(tween(420)) +
                    scaleIn(tween(420), initialScale = .96f))
                    .togetherWith(slideOutVertically(tween(420)) { it / 2 } + fadeOut(tween(420)) +
                    scaleOut(tween(420), targetScale = .96f))
            }) { v ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(v, color = Color.White, fontSize = fontSize.sp, fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.SansSerif, maxLines = 1, softWrap = false,
                    style = TextStyle(fontFeatureSettings = "tnum",
                        letterSpacing = (-fontSize * 0.03f).sp),
                    modifier = Modifier.graphicsLayer(scaleX = 0.82f))
            }
        }
        // thin flip seam across the middle, with a faint highlight under it
        Box(Modifier.fillMaxWidth().height(2.dp).background(Ocean.Orange.copy(alpha = .55f))
            .align(Alignment.Center))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = .06f))
            .align(Alignment.Center).offset(y = 2.dp))
        Text(topLabel, color = FaceGray, fontSize = 17.sp, fontFamily = SpaceGrotesk, maxLines = 1,
            modifier = Modifier.align(if (topEnd) Alignment.TopEnd else Alignment.TopStart)
                .padding(horizontal = 22.dp, vertical = 16.dp))
        if (seconds != null) {
            Text(seconds, color = Ocean.Orange, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.SansSerif, maxLines = 1,
                style = TextStyle(fontFeatureSettings = "tnum"),
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 22.dp, bottom = 14.dp))
        }
    }
}

@Composable
private fun ControlPill(text: String, highlighted: Boolean = false, filled: Boolean = false,
                        onClick: () -> Unit) {
    Box(Modifier.height(46.dp).clip(RoundedCornerShape(999.dp))
        .background(if (filled) Ocean.Orange else ControlBg)
        .border(1.dp, when {
            filled -> Ocean.Orange
            highlighted -> Ocean.Orange.copy(alpha = .85f)
            else -> Color.White.copy(alpha = .16f)
        }, RoundedCornerShape(999.dp))
        .clickable { onClick() }.padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center) {
        Text(text, color = when {
            filled -> Color(0xFF1A0E00)
            highlighted -> Ocean.Orange
            else -> Color.White
        }, fontSize = 15.sp, fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk, maxLines = 1)
    }
}

@Composable
private fun PomoStepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 15.sp, fontFamily = SpaceGrotesk,
            modifier = Modifier.weight(1f))
        Box(Modifier.size(38.dp).clip(CircleShape).background(Color.Black)
            .clickable { onMinus() }, contentAlignment = Alignment.Center) {
            Text("−", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                fontFamily = SpaceGrotesk)
        }
        Text(value, color = Ocean.Orange, fontSize = 17.sp, fontWeight = FontWeight.Bold,
            fontFamily = SpaceGrotesk, maxLines = 1,
            modifier = Modifier.width(86.dp).wrapContentWidth(Alignment.CenterHorizontally))
        Box(Modifier.size(38.dp).clip(CircleShape).background(Color.Black)
            .clickable { onPlus() }, contentAlignment = Alignment.Center) {
            Text("+", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                fontFamily = SpaceGrotesk)
        }
    }
}

@Composable
fun TableTimerScreen(mode: String = "focus", subject: String = "", onExit: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val ignoredSubject = subject // no subject UI
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var controls by remember { mutableStateOf(true) }
    var taps by remember { mutableStateOf(0) }
    var panel by remember { mutableStateOf(false) } // Pomodoro panel open

    // ---- local Pomodoro, timestamp-persisted so it survives leaving ----
    var pomoRunning by remember { mutableStateOf(Prefs.getBool(ctx, "tablePomoRunning")) }
    var pomoPaused by remember { mutableStateOf(Prefs.getBool(ctx, "tablePomoPaused")) }
    var pomoPhase by remember { mutableStateOf(Prefs.getStr(ctx, "tablePomoPhase", "Focus")) }
    var pomoCycle by remember { mutableStateOf(Prefs.getInt(ctx, "tablePomoCycle", 1).coerceAtLeast(1)) }
    var pomoEndsAt by remember { mutableStateOf(Prefs.getLong(ctx, "tablePomoEndsAtMs")) }
    var pomoRemainingMs by remember { mutableStateOf(Prefs.getLong(ctx, "tablePomoRemainingMs")) }
    // Study timer held (auto-paused) by a Pomodoro break/pause; resumed after.
    var studyHeld by remember { mutableStateOf(Prefs.getBool(ctx, "tablePomoStudyHeld")) }
    var focusInput by remember { mutableStateOf(Prefs.getInt(ctx, "pomoFocus", 25).coerceIn(5, 120)) }
    var breakInput by remember { mutableStateOf(Prefs.getInt(ctx, "pomoShort", 5).coerceIn(1, 30)) }
    var cycleInput by remember { mutableStateOf(Prefs.getInt(ctx, "pomoCycles", 4).coerceIn(1, 8)) }

    fun poke() { controls = true; taps++ }
    fun persistPomo() {
        Prefs.p(ctx).edit()
            .putBoolean("tablePomoRunning", pomoRunning)
            .putBoolean("tablePomoPaused", pomoPaused)
            .putString("tablePomoPhase", pomoPhase)
            .putInt("tablePomoCycle", pomoCycle)
            .putLong("tablePomoEndsAtMs", pomoEndsAt)
            .putLong("tablePomoRemainingMs", pomoRemainingMs)
            .putBoolean("tablePomoStudyHeld", studyHeld)
            .apply()
    }
    fun clearPomo() {
        pomoRunning = false; pomoPaused = false; pomoPhase = "Focus"; pomoCycle = 1
        pomoEndsAt = 0; pomoRemainingMs = 0; studyHeld = false
        persistPomo()
    }
    /** Exit stops and saves the study time, and stops the local Pomodoro. */
    fun stopAndExit() {
        if (mode == "study") {
            val saved = Prefs.saveStudyTimer(ctx, stop = true)
            if (saved >= 1) Toast.makeText(ctx, "Saved $saved min study", Toast.LENGTH_SHORT).show()
        }
        clearPomo()
        onExit()
    }
    fun saveStudy() {
        val saved = Prefs.saveStudyTimer(ctx, stop = false)
        studyHeld = false; persistPomo() // saved: do not auto-resume after a break
        Toast.makeText(ctx,
            if (saved >= 1) "Saved $saved min study" else "Study at least 1 minute to save",
            Toast.LENGTH_SHORT).show()
        poke()
    }
    fun toggleStartPause() {
        val t = System.currentTimeMillis()
        if (pomoRunning) {
            if (pomoPaused) {
                pomoEndsAt = t + pomoRemainingMs; pomoPaused = false
                if (mode == "study" && pomoPhase == "Focus" && studyHeld) {
                    Prefs.startStudyTimer(ctx, t); studyHeld = false
                }
            } else {
                pomoRemainingMs = (pomoEndsAt - t).coerceAtLeast(0); pomoPaused = true
                if (mode == "study" && Prefs.studyTimerRunning(ctx)) {
                    Prefs.pauseStudyTimer(ctx, t); studyHeld = true
                }
            }
            persistPomo()
        } else if (mode == "study") {
            if (Prefs.studyTimerRunning(ctx)) Prefs.pauseStudyTimer(ctx, t)
            else Prefs.startStudyTimer(ctx, t)
        }
        poke()
    }
    fun startPomodoro() {
        Prefs.setInt(ctx, "pomoFocus", focusInput)
        Prefs.setInt(ctx, "pomoShort", breakInput)
        Prefs.setInt(ctx, "pomoCycles", cycleInput)
        pomoRunning = true; pomoPaused = false; pomoPhase = "Focus"; pomoCycle = 1
        pomoEndsAt = System.currentTimeMillis() + focusInput * 60000L
        pomoRemainingMs = 0; studyHeld = false
        if (mode == "study") Prefs.startStudyTimer(ctx)
        persistPomo()
        panel = false; poke()
    }
    fun stopPomodoro() {
        val resume = mode == "study" && studyHeld
        clearPomo()
        if (resume) Prefs.startStudyTimer(ctx)
        panel = false; poke()
    }

    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(200) } }
    LaunchedEffect(taps, panel) { if (!panel) { delay(3000); controls = false } }
    // Local Pomodoro phase changes, anchored to scheduled ends so time
    // away from the app lands in the correct phase. A break auto-pauses
    // the study stopwatch at the scheduled moment; focus resumes it.
    LaunchedEffect(now) {
        var guard = 0
        while (pomoRunning && !pomoPaused && pomoEndsAt in 1..now && guard++ < 32) {
            val at = pomoEndsAt
            if (pomoPhase == "Focus") {
                if (pomoCycle >= cycleInput) {
                    if (mode == "study" && Prefs.studyTimerRunning(ctx))
                        Prefs.pauseStudyTimer(ctx, at)
                    clearPomo()
                    controls = true; taps++
                    Toast.makeText(ctx, "Pomodoro complete", Toast.LENGTH_SHORT).show()
                } else {
                    pomoPhase = "Break"; pomoEndsAt = at + breakInput * 60000L
                    if (mode == "study" && Prefs.studyTimerRunning(ctx)) {
                        Prefs.pauseStudyTimer(ctx, at); studyHeld = true
                    }
                    persistPomo()
                }
            } else {
                pomoPhase = "Focus"; pomoCycle++
                pomoEndsAt = at + focusInput * 60000L
                if (mode == "study" && studyHeld) {
                    Prefs.startStudyTimer(ctx, at); studyHeld = false
                }
                persistPomo()
            }
        }
    }
    BackHandler { if (panel) panel = false else stopAndExit() }

    // ---- what the face shows ----
    val sessionEnd = Prefs.sessionEnd(ctx)
    val sessionActive = sessionEnd > now
    val sessionPomodoro = sessionActive && Prefs.getBool(ctx, "sessionPomodoro")
    val sessionOnBreak = sessionPomodoro && Prefs.isPomodoroBreak(ctx)
    val studyRunning = Prefs.studyTimerRunning(ctx)
    val elapsedMs = Prefs.studyTimerElapsedMs(ctx, now)
    val pomoLeftMs = if (pomoPaused) pomoRemainingMs else (pomoEndsAt - now).coerceAtLeast(0)
    val totalSeconds = when {
        pomoRunning -> (pomoLeftMs + 999) / 1000
        mode == "study" -> elapsedMs / 1000
        // focus/pomodoro count down to the session end; with no session, show the clock
        sessionActive -> (sessionEnd - now) / 1000
        else -> { val c = Calendar.getInstance(); (c.get(Calendar.HOUR_OF_DAY) * 3600 +
            c.get(Calendar.MINUTE) * 60 + c.get(Calendar.SECOND)).toLong() }
    }
    val hh = (totalSeconds / 3600).toString().padStart(2, '0')
    val mm = ((totalSeconds / 60) % 60).toString().padStart(2, '0')
    val ss = (totalSeconds % 60).toString().padStart(2, '0')
    val onBreak = (pomoRunning && pomoPhase == "Break") || sessionOnBreak
    val running = if (pomoRunning) !pomoPaused else studyRunning
    val showStartPause = mode == "study" || pomoRunning
    // Pomodoro can be set here unless a strict session is already running
    val canSetPomodoro = !sessionActive

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)
        .clickable(remember { MutableInteractionSource() }, null) { poke() }) {
        val gap = 14.dp
        val cardW = (maxWidth - gap - 28.dp) / 2
        val cardH = maxHeight * 0.92f
        val fontSize = minOf(cardW.value * 0.92f, cardH.value * 0.98f).toInt().coerceIn(72, 360)

        // two charcoal flip cards on black: date inside the hour card,
        // weekday and small seconds inside the minute card
        Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(gap)) {
            FlipCard(hh, fontSize,
                SimpleDateFormat("d MMMM yyyy", Locale.US).format(Date(now)),
                topEnd = false, seconds = null, modifier = Modifier.size(cardW, cardH))
            FlipCard(mm, fontSize,
                SimpleDateFormat("EEEE", Locale.US).format(Date(now)),
                topEnd = true, seconds = ss, modifier = Modifier.size(cardW, cardH))
        }

        // Break indicator stays visible even while controls are hidden
        if (onBreak) {
            Box(Modifier.align(Alignment.TopCenter).padding(top = 14.dp)
                .clip(RoundedCornerShape(999.dp)).background(Ocean.Orange)
                .padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text("Break", color = Color(0xFF1A0E00), fontSize = 14.sp,
                    fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk)
            }
        }

        // Pomodoro panel
        AnimatedVisibility(panel, Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp),
            enter = fadeIn() + slideInVertically { it / 3 },
            exit = fadeOut() + slideOutVertically { it / 3 }) {
            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth(0.72f)
                .clip(RoundedCornerShape(22.dp)).background(ControlBg)
                .border(1.dp, Color.White.copy(alpha = .14f), RoundedCornerShape(22.dp))
                .clickable(remember { MutableInteractionSource() }, null) { poke() }
                .padding(horizontal = 20.dp, vertical = 16.dp)) {
                Text("Pomodoro", color = Color.White, fontSize = 17.sp,
                    fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk)
                if (pomoRunning) {
                    Spacer(Modifier.height(8.dp))
                    Text("$pomoPhase · Cycle $pomoCycle of $cycleInput · $mm:$ss left",
                        color = Ocean.Orange, fontSize = 15.sp, fontFamily = SpaceGrotesk)
                    Spacer(Modifier.height(14.dp))
                    Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(999.dp))
                        .background(Color.Black).clickable { stopPomodoro() },
                        contentAlignment = Alignment.Center) {
                        Text("Stop Pomodoro", color = Color.White, fontSize = 15.sp,
                            fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk)
                    }
                } else {
                    PomoStepper("Focus", "$focusInput min",
                        { focusInput = (focusInput - 5).coerceAtLeast(5); poke() },
                        { focusInput = (focusInput + 5).coerceAtMost(120); poke() })
                    PomoStepper("Break", "$breakInput min",
                        { breakInput = (breakInput - 1).coerceAtLeast(1); poke() },
                        { breakInput = (breakInput + 1).coerceAtMost(30); poke() })
                    PomoStepper("Cycle", "$cycleInput",
                        { cycleInput = (cycleInput - 1).coerceAtLeast(1); poke() },
                        { cycleInput = (cycleInput + 1).coerceAtMost(8); poke() })
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(999.dp))
                        .background(Ocean.Orange).clickable { startPomodoro() },
                        contentAlignment = Alignment.Center) {
                        Text("Start Pomodoro", color = Color(0xFF1A0E00), fontSize = 15.sp,
                            fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk)
                    }
                }
            }
        }

        // controls: tap to show, hide after 3 s
        AnimatedVisibility(controls || panel, Modifier.fillMaxSize(),
            enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                // Exit top-left: stops and saves study time
                Row(Modifier.align(Alignment.TopStart).padding(20.dp).height(46.dp)
                    .clip(RoundedCornerShape(999.dp)).background(ControlBg)
                    .border(1.dp, Color.White.copy(alpha = .16f), RoundedCornerShape(999.dp))
                    .clickable { stopAndExit() }.padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Close, "Exit", tint = Color.White,
                        modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Exit", color = Color.White, fontSize = 15.sp,
                        fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk)
                }
                // Pomodoro phase/cycle top-right while one is running
                if (pomoRunning || sessionPomodoro) {
                    Box(Modifier.align(Alignment.TopEnd).padding(20.dp).height(46.dp)
                        .clip(RoundedCornerShape(999.dp)).background(ControlBg)
                        .border(1.dp, Ocean.Orange.copy(alpha = .6f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                        Text(
                            if (pomoRunning) "$pomoPhase · Cycle $pomoCycle of $cycleInput"
                            else if (sessionOnBreak) "Break" else "Focus",
                            color = Ocean.Orange, fontSize = 14.sp,
                            fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk)
                    }
                }
                // Pomodoro bottom-left
                Row(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (canSetPomodoro) ControlPill("Pomodoro", highlighted = pomoRunning) {
                        panel = !panel; poke()
                    }
                    if (pomoRunning) ControlPill("Stop Pomodoro") { stopPomodoro() }
                }
                // Save + Start/Pause bottom-right
                Row(Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (mode == "study") ControlPill("Save") { saveStudy() }
                    if (showStartPause) ControlPill(
                        if (running) "Pause" else "Start", filled = true
                    ) { toggleStartPause() }
                }
            }
        }
    }
}
