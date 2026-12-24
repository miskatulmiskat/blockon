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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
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
 * Flip table timer (landscape, immersive).
 * Extras: mode = "study" (stopwatch, records study time on stop),
 * "pomodoro" / "focus" (countdown to the running session end), subject.
 *
 * Face, matching the flip-clock reference exactly: two charcoal cards on
 * black, the date inside the top of the left (hour) card, the weekday
 * inside the top of the right (minute) card, seconds small inside the
 * bottom-right of the minute card, bold condensed digits, a thin seam
 * across each card and a flip animation when the minute changes.
 * No subject text on the face.
 *
 * Controls (tap to show, hide after 3 s): X top-left, Subject / Pomodoro /
 * Stop bottom-left, green play-pause bottom-right. Subject switching saves
 * the finished segment first. Pomodoro can be set and run right here; its
 * phase/cycle and the "It's break time" rest animation show only while a
 * Pomodoro (local or session) is actually running.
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
        val subject = intent?.getStringExtra("subject") ?: ""
        setContent { TableTimerScreen(mode, subject) { finish() } }
    }
}

private val CardTop = Color(0xFF262626)
private val CardBottom = Color(0xFF161616)
private val FaceGray = Color(0xFF9A9A9A)
private val ControlBg = Color(0xFF262626)

/** One charcoal flip card; [topLabel] sits inside its top, [seconds] inside its bottom-right. */
@Composable
private fun FlipCard(value: String, fontSize: Int, topLabel: String, topEnd: Boolean,
                     seconds: String?, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(26.dp))
        .background(Brush.verticalGradient(listOf(CardTop, CardBottom)))) {
        AnimatedContent(targetState = value, label = "flip", modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                (slideInVertically(tween(380)) { -it / 3 } + fadeIn(tween(380)))
                    .togetherWith(slideOutVertically(tween(380)) { it / 3 } + fadeOut(tween(380)))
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
        Box(Modifier.fillMaxWidth().height(2.dp).background(Color.Black.copy(alpha = .9f))
            .align(Alignment.Center))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = .06f))
            .align(Alignment.Center).offset(y = 2.dp))
        Text(topLabel, color = FaceGray, fontSize = 17.sp, fontFamily = SpaceGrotesk, maxLines = 1,
            modifier = Modifier.align(if (topEnd) Alignment.TopEnd else Alignment.TopStart)
                .padding(horizontal = 22.dp, vertical = 16.dp))
        if (seconds != null) {
            Text(seconds, color = FaceGray, fontSize = 26.sp, fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.SansSerif, maxLines = 1,
                style = TextStyle(fontFeatureSettings = "tnum"),
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 22.dp, bottom = 14.dp))
        }
    }
}

@Composable
private fun ControlPill(text: String, highlighted: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.height(44.dp).clip(RoundedCornerShape(999.dp)).background(ControlBg)
        .border(1.dp, if (highlighted) Ocean.Aqua.copy(alpha = .8f) else Color.White.copy(alpha = .14f),
            RoundedCornerShape(999.dp))
        .clickable { onClick() }.padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center) {
        Text(text, color = if (highlighted) Ocean.Aqua else Color.White, fontSize = 14.sp,
            fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk, maxLines = 1)
    }
}

@Composable
private fun PanelChip(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(999.dp))
        .background(if (selected) Ocean.Aqua else Color(0xFF2E2E2E))
        .clickable { onClick() }.padding(horizontal = 16.dp, vertical = 9.dp),
        contentAlignment = Alignment.Center) {
        Text(text, color = if (selected) Color(0xFF10131A) else Color.White, fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            fontFamily = SpaceGrotesk, maxLines = 1)
    }
}

@Composable
private fun PomoStepper(label: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White, fontSize = 15.sp, fontFamily = SpaceGrotesk,
            modifier = Modifier.weight(1f))
        Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0xFF2E2E2E))
            .clickable { onMinus() }, contentAlignment = Alignment.Center) {
            Text("−", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                fontFamily = SpaceGrotesk)
        }
        Text(value, color = Ocean.Aqua, fontSize = 17.sp, fontWeight = FontWeight.Bold,
            fontFamily = SpaceGrotesk, maxLines = 1,
            modifier = Modifier.width(86.dp).wrapContentWidth(Alignment.CenterHorizontally))
        Box(Modifier.size(38.dp).clip(CircleShape).background(Color(0xFF2E2E2E))
            .clickable { onPlus() }, contentAlignment = Alignment.Center) {
            Text("+", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                fontFamily = SpaceGrotesk)
        }
    }
}

@Composable
fun TableTimerScreen(mode: String = "focus", subject: String = "", onExit: () -> Unit) {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var controls by remember { mutableStateOf(true) }
    var taps by remember { mutableStateOf(0) }
    var panel by remember { mutableStateOf<String?>(null) } // "subject" | "pomodoro"

    // ---- study stopwatch (records on stop, as before) ----
    var currentSubject by remember { mutableStateOf(subject) }
    var startedAt by remember { mutableStateOf(if (mode == "study") System.currentTimeMillis() else 0L) }
    var savedMs by remember { mutableStateOf(0L) }
    var segmentBaseMs by remember { mutableStateOf(0L) } // elapsed already saved in earlier segments
    var recorded by remember { mutableStateOf(false) }
    var studyPaused by remember { mutableStateOf(false) } // manual pause
    var breakPaused by remember { mutableStateOf(false) } // auto-pause during a Pomodoro break

    // ---- local Pomodoro, set and run inside the table timer ----
    var pomoRunning by remember { mutableStateOf(false) }
    var pomoPaused by remember { mutableStateOf(false) }
    var pomoPhase by remember { mutableStateOf("Focus") } // "Focus" | "Break"
    var pomoCycle by remember { mutableStateOf(1) }
    var pomoEndsAt by remember { mutableStateOf(0L) }
    var pomoRemainingMs by remember { mutableStateOf(0L) }
    var focusInput by remember { mutableStateOf(Prefs.getInt(ctx, "pomoFocus", 25).coerceIn(5, 120)) }
    var breakInput by remember { mutableStateOf(Prefs.getInt(ctx, "pomoShort", 5).coerceIn(1, 30)) }
    var cycleInput by remember { mutableStateOf(Prefs.getInt(ctx, "pomoCycles", 4).coerceIn(1, 8)) }

    fun poke() { controls = true; taps++ }
    fun currentElapsedMs(): Long =
        savedMs + if (startedAt > 0) (System.currentTimeMillis() - startedAt).coerceAtLeast(0) else 0
    /** Stopwatch runs only in study mode, unpaused, and not on a Pomodoro break. */
    fun syncStopwatch() {
        val shouldRun = mode == "study" && !studyPaused && !breakPaused
        if (shouldRun && startedAt == 0L) startedAt = System.currentTimeMillis()
        if (!shouldRun && startedAt > 0L) { savedMs = currentElapsedMs(); startedAt = 0L }
    }
    /**
     * Save the unsaved segment to [creditSubject] via the existing Data API.
     * Only whole minutes are saved; the leftover seconds carry into the next
     * segment so no study time is lost when switching subject.
     */
    fun saveSegment(creditSubject: String) {
        val segmentMs = (currentElapsedMs() - segmentBaseMs).coerceAtLeast(0)
        val minutes = (segmentMs / 60000).toInt()
        if (minutes >= 1) {
            Prefs.addManual(ctx, System.currentTimeMillis() - minutes * 60000L, minutes, creditSubject)
            Prefs.bumpStreak(ctx)
            segmentBaseMs += minutes * 60000L
        }
    }
    fun stopAndExit() {
        if (mode == "study" && !recorded) { recorded = true; saveSegment(currentSubject) }
        onExit()
    }
    fun togglePause() {
        if (pomoRunning) {
            if (pomoPaused) { pomoEndsAt = System.currentTimeMillis() + pomoRemainingMs; pomoPaused = false }
            else { pomoRemainingMs = (pomoEndsAt - System.currentTimeMillis()).coerceAtLeast(0); pomoPaused = true }
        }
        if (mode == "study") studyPaused = !studyPaused
        syncStopwatch(); poke()
    }
    fun startPomodoro() {
        Prefs.setInt(ctx, "pomoFocus", focusInput)
        Prefs.setInt(ctx, "pomoShort", breakInput)
        Prefs.setInt(ctx, "pomoCycles", cycleInput)
        pomoRunning = true; pomoPaused = false; pomoPhase = "Focus"; pomoCycle = 1
        pomoEndsAt = System.currentTimeMillis() + focusInput * 60000L
        studyPaused = false; breakPaused = false; syncStopwatch()
        panel = null; poke()
    }
    fun stopPomodoro() {
        pomoRunning = false; pomoPaused = false; pomoPhase = "Focus"
        breakPaused = false; syncStopwatch()
        panel = null; poke()
    }

    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(200) } }
    LaunchedEffect(taps, panel) { if (panel == null) { delay(3000); controls = false } }
    // local Pomodoro phase changes (break auto-pauses the study stopwatch)
    LaunchedEffect(now) {
        var guard = 0
        while (pomoRunning && !pomoPaused && pomoEndsAt in 1..now && guard++ < 32) {
            if (pomoPhase == "Focus") {
                if (pomoCycle >= cycleInput) {
                    pomoRunning = false; breakPaused = false; syncStopwatch()
                    controls = true; taps++
                    Toast.makeText(ctx, "Pomodoro complete", Toast.LENGTH_SHORT).show()
                } else {
                    pomoPhase = "Break"; pomoEndsAt += breakInput * 60000L
                    breakPaused = true; syncStopwatch()
                }
            } else {
                pomoPhase = "Focus"; pomoCycle++
                pomoEndsAt += focusInput * 60000L
                breakPaused = false; syncStopwatch()
            }
        }
    }
    BackHandler { if (panel != null) panel = null else stopAndExit() }

    // ---- what the face shows ----
    val sessionEnd = Prefs.sessionEnd(ctx)
    val sessionActive = sessionEnd > now
    val sessionPomodoro = sessionActive && Prefs.getBool(ctx, "sessionPomodoro")
    val sessionOnBreak = sessionPomodoro && Prefs.isPomodoroBreak(ctx)
    val elapsedMs = savedMs + if (startedAt > 0) (now - startedAt).coerceAtLeast(0) else 0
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
    val paused = (mode == "study" && studyPaused) || (pomoRunning && pomoPaused)
    val showPlayPause = mode == "study" || pomoRunning
    // Pomodoro can be set here unless a strict session is already running
    val canSetPomodoro = !sessionActive

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)
        .clickable(remember { MutableInteractionSource() }, null) { poke() }) {
        val gap = 18.dp
        val cardW = (maxWidth - gap - 36.dp) / 2
        val cardH = maxHeight * 0.78f
        val fontSize = minOf(cardW.value * 0.92f, cardH.value * 1.05f).toInt().coerceIn(72, 340)

        // two charcoal flip cards: date inside the hour card, weekday and
        // seconds inside the minute card, no subject text anywhere
        Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(gap)) {
            FlipCard(hh, fontSize,
                SimpleDateFormat("d MMMM yyyy", Locale.US).format(Date(now)),
                topEnd = false, seconds = null, modifier = Modifier.size(cardW, cardH))
            FlipCard(mm, fontSize,
                SimpleDateFormat("EEEE", Locale.US).format(Date(now)),
                topEnd = true, seconds = ss, modifier = Modifier.size(cardW, cardH))
        }

        // Pomodoro phase/cycle — only while a Pomodoro is running
        if (pomoRunning || sessionPomodoro) {
            val label = if (pomoRunning) "$pomoPhase · Cycle $pomoCycle of $cycleInput"
                else "${if (sessionOnBreak) "Break" else "Focus"} · Cycle " +
                    "${Prefs.getInt(ctx, "pomoCycle", 1)} of ${Prefs.getInt(ctx, "pomoCycles", 4)}"
            Box(Modifier.align(Alignment.TopCenter).padding(top = 14.dp)
                .clip(RoundedCornerShape(999.dp)).background(ControlBg)
                .border(1.dp, Ocean.Aqua.copy(alpha = .5f), RoundedCornerShape(999.dp))
                .padding(horizontal = 16.dp, vertical = 7.dp)) {
                Text(label, color = Ocean.Aqua, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    fontFamily = SpaceGrotesk, maxLines = 1)
            }
        }

        // break rest animation — only while a Pomodoro break is running
        if (onBreak) {
            val breathe by rememberInfiniteTransition(label = "rest").animateFloat(0.85f, 1.12f,
                infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
                label = "breathe")
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .78f)),
                contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(Modifier.size(120.dp).scale(breathe).clip(CircleShape)
                        .background(Ocean.Aqua.copy(alpha = .22f)), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(64.dp).clip(CircleShape).background(Ocean.Aqua.copy(alpha = .5f)))
                    }
                    Spacer(Modifier.height(26.dp))
                    Text("It's break time", color = Color.White, fontSize = 40.sp,
                        fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk)
                    Spacer(Modifier.height(8.dp))
                    Text("Rest your eyes. Breathe in, breathe out.", color = Color(0xFFBDBDBD),
                        fontSize = 18.sp, fontFamily = SpaceGrotesk)
                    Spacer(Modifier.height(10.dp))
                    Text("$mm:$ss left", color = Ocean.Aqua, fontSize = 20.sp,
                        fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk)
                }
            }
        }

        // small panel: subject change / Pomodoro set
        AnimatedVisibility(panel != null, Modifier.align(Alignment.BottomCenter).padding(bottom = 88.dp),
            enter = fadeIn() + slideInVertically { it / 3 },
            exit = fadeOut() + slideOutVertically { it / 3 }) {
            Column(Modifier.widthIn(max = 520.dp).fillMaxWidth(0.72f)
                .clip(RoundedCornerShape(22.dp)).background(Color(0xFF1C1C1C))
                .border(1.dp, Color.White.copy(alpha = .14f), RoundedCornerShape(22.dp))
                .clickable(remember { MutableInteractionSource() }, null) { poke() }
                .padding(horizontal = 20.dp, vertical = 16.dp)) {
                when (panel) {
                    "subject" -> {
                        Text("Subject", color = Color.White, fontSize = 17.sp,
                            fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk)
                        Spacer(Modifier.height(12.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            item {
                                PanelChip("No subject", currentSubject.isBlank()) {
                                    if (currentSubject.isNotBlank()) {
                                        saveSegment(currentSubject); currentSubject = ""
                                        Prefs.setStr(ctx, "diveSubject", "")
                                    }
                                    panel = null; poke()
                                }
                            }
                            items(Prefs.subjects(ctx)) { (name, _) ->
                                PanelChip(name, currentSubject == name) {
                                    if (currentSubject != name) {
                                        saveSegment(currentSubject); currentSubject = name
                                        Prefs.setStr(ctx, "diveSubject", name)
                                    }
                                    panel = null; poke()
                                }
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("Time so far is saved to the current subject when you switch.",
                            color = FaceGray, fontSize = 12.sp, fontFamily = SpaceGrotesk)
                    }
                    else -> {
                        Text("Pomodoro", color = Color.White, fontSize = 17.sp,
                            fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk)
                        if (pomoRunning) {
                            Spacer(Modifier.height(8.dp))
                            Text("$pomoPhase · Cycle $pomoCycle of $cycleInput · $mm:$ss left",
                                color = Ocean.Aqua, fontSize = 15.sp, fontFamily = SpaceGrotesk)
                            Spacer(Modifier.height(14.dp))
                            Box(Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(999.dp))
                                .background(Color(0xFF2E2E2E)).clickable { stopPomodoro() },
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
                                .background(Color(0xFF22C55E)).clickable { startPomodoro() },
                                contentAlignment = Alignment.Center) {
                                Text("Start Pomodoro", color = Color.White, fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk)
                            }
                        }
                    }
                }
            }
        }

        // controls: tap to show, hide after 3 s
        AnimatedVisibility(controls || panel != null, Modifier.fillMaxSize(),
            enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                // X top-left: stop (saving study time) and exit
                Box(Modifier.align(Alignment.TopStart).padding(20.dp).size(46.dp)
                    .clip(CircleShape).background(ControlBg)
                    .clickable { stopAndExit() }, contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Close, "Stop and exit", tint = Color.White,
                        modifier = Modifier.size(24.dp))
                }
                // Subject / Pomodoro / Stop bottom-left
                Row(Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (mode == "study") ControlPill("Subject") {
                        panel = if (panel == "subject") null else "subject"; poke()
                    }
                    if (canSetPomodoro) ControlPill("Pomodoro", highlighted = pomoRunning) {
                        panel = if (panel == "pomodoro") null else "pomodoro"; poke()
                    }
                    ControlPill(when {
                        pomoRunning -> "Stop Pomodoro"
                        mode == "study" -> "Stop"
                        else -> "Exit"
                    }) { if (pomoRunning) stopPomodoro() else stopAndExit() }
                }
                // green play/pause bottom-right
                if (showPlayPause) {
                    Box(Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 20.dp)
                        .size(58.dp).clip(CircleShape).background(Color(0xFF22C55E))
                        .clickable { togglePause() }, contentAlignment = Alignment.Center) {
                        Icon(if (paused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                            if (paused) "Resume" else "Pause",
                            tint = Color.White, modifier = Modifier.size(30.dp))
                    }
                }
            }
        }
    }
}
