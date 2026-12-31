package com.miskatul.blockon.ui

import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.miskatul.blockon.LogoImage
import com.miskatul.blockon.Prefs
import com.miskatul.blockon.StreakFreeze
import com.miskatul.blockon.advanceLocalPomodoro
import com.miskatul.blockon.autoSaveStudyKeepingRunning
import com.miskatul.blockon.saveStudyFinal
import com.miskatul.blockon.sessionStudySavedTotal
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

/**
 * Landscape Study Table flip timer (immersive).
 * Extras: mode = "study" (stopwatch), "pomodoro" / "focus"
 * (countdown to the running session end). No subject anywhere.
 *
 * Face: two flat theme cards filling the screen, huge fitted
 * hour/minute digits, date pill inside the hour card, weekday
 * pill inside the minute card, orange seconds pill, flip
 * animation on digit change, and the 60-tick seconds line.
 *
 * Only ONE control: Stop & Save (tap to show, auto-hides).
 * No Pause, Save, Reset, Clock or Dim — study keeps counting
 * until Stop & Save. Back returns to the app and study keeps
 * counting there. At 00:00 a Congratulations card with Exit
 * shows reliably, even after time away.
 */
class TableTimerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_FULLSCREEN)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        hideSystemBars()
        val mode = intent?.getStringExtra("mode") ?: "focus"
        setContent { TableTimerScreen(mode) { finish() } }
    }

    override fun onResume() {
        super.onResume()
        Prefs.setBool(this, "tableTimerFg", true)
        Prefs.setOwnForeground(this, true)
        hideSystemBars()
    }

    override fun onPause() {
        Prefs.setBool(this, "tableTimerFg", false)
        Prefs.setOwnForeground(this, false)
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars()
    }

    /** Full immersive: no status bar (clock/Wi-Fi/battery) and no nav bar. */
    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.statusBars())
            hide(WindowInsetsCompat.Type.navigationBars())
            hide(WindowInsetsCompat.Type.systemBars())
        }
        // Legacy flags as well: some OEM builds (e.g. Huawei) keep the
        // status bar visible with the insets controller alone.
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
            View.SYSTEM_UI_FLAG_FULLSCREEN or
            View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
            View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE
    }
}

// Supplied table-timer face in the one theme: black background,
// flat theme cards, light digits, deep-orange seconds/ticks.
private val FaceGray = Ocean.Muted
private val ControlBg = Ocean.Card

/**
 * Same-to-same demo digits (measured on the demo image): each
 * digit's ink is ~38% of the card width and ~71% of its height,
 * the pair almost touching (~1.4% of card width between them),
 * with a very heavy stroke (~15% of card width). Android's
 * SansSerif Black ink is only ~0.43em wide / ~0.61em tall with a
 * ~0.125em stroke, so the glyph is drawn twice — a white stroke
 * layer under the fill, thickening it to the demo weight — then
 * stretched tall (scaleY 1.33, scaleX 1.05) to the demo's
 * condensed extra-bold shape. Font is 0.80 x card height (see
 * TableTimerScreen), stroke 0.0625em, digit centres 0.54em
 * apart. Centred in the FULL card; the text box is exactly one
 * line tall (lineHeight == fontSize, no font padding), so the
 * glyphs can never drift into one half.
 */
@Composable
private fun DigitRow(value: String, fontSize: Int) {
    val strokePx = with(androidx.compose.ui.platform.LocalDensity.current) {
        (fontSize * 0.0625f).dp.toPx()
    }
    Row(Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(
            (-fontSize * 0.04f).dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        value.padStart(2, '0').takeLast(2).forEach { digit ->
            Box(Modifier.width((fontSize * 0.56f).dp).fillMaxHeight(),
                contentAlignment = Alignment.Center) {
                Box(Modifier.graphicsLayer { scaleX = 1.05f; scaleY = 1.33f },
                    contentAlignment = Alignment.Center) {
                    // Stroke layer under the fill: demo-heavy weight.
                    Text("$digit", color = Ocean.Text, fontSize = fontSize.sp,
                        lineHeight = fontSize.sp,
                        fontWeight = FontWeight.Black, fontFamily = FontFamily.SansSerif,
                        maxLines = 1, softWrap = false,
                        style = TextStyle(fontFeatureSettings = "tnum",
                            drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(
                                width = strokePx),
                            platformStyle = PlatformTextStyle(includeFontPadding = false)))
                    Text("$digit", color = Ocean.Text, fontSize = fontSize.sp,
                        lineHeight = fontSize.sp,
                        fontWeight = FontWeight.Black, fontFamily = FontFamily.SansSerif,
                        maxLines = 1, softWrap = false,
                        style = TextStyle(fontFeatureSettings = "tnum",
                            platformStyle = PlatformTextStyle(includeFontPadding = false)))
                }
            }
        }
    }
}

/**
 * One half of the full-card digits, clipped exactly at the middle
 * seam. No offset/requiredHeight tricks: the same full-size DigitRow
 * is drawn and only the top or bottom half is kept, so both halves
 * always line up and neither can vanish.
 */
@Composable
private fun DigitHalf(value: String, fontSize: Int, top: Boolean,
                      rotationX: Float = 0f) {
    val halfClip = remember(top) {
        GenericShape { size, _ ->
            addRect(Rect(0f, if (top) 0f else size.height / 2f,
                size.width, if (top) size.height / 2f else size.height))
        }
    }
    Box(Modifier.fillMaxSize().clip(halfClip).graphicsLayer {
        this.rotationX = rotationX
        // Hinge on the middle seam (centre of the full card).
        transformOrigin = TransformOrigin(0.5f, 0.5f)
        cameraDistance = 18f * density
    }) { DigitRow(value, fontSize) }
}

/**
 * One flat theme flip card; [bottomLabel] (hours/minutes) bottom-left,
 * [seconds] bottom-right. On a value change it split-flaps around
 * the middle seam: old top folds down, new bottom unfolds.
 */
@Composable
private fun FlipCard(value: String, fontSize: Int, topChip: String,
                     chipAtEnd: Boolean, seconds: String?,
                     modifier: Modifier = Modifier) {
    var shown by remember { mutableStateOf(value) }
    val flip = remember { Animatable(1f) }
    LaunchedEffect(value) {
        if (value != shown) {
            flip.snapTo(0f)
            flip.animateTo(1f, tween(620, easing = FastOutSlowInEasing))
            shown = value
        }
    }
    val progress = flip.value
    val flipping = progress < 1f && value != shown
    Box(modifier.clip(RoundedCornerShape(30.dp))
        .background(Ocean.Card)
        .border(1.dp, Ocean.Border, RoundedCornerShape(30.dp))) {
        // Static halves underneath: new top is revealed as the old top
        // folds away; old bottom stays until the new bottom unfolds.
        DigitHalf(value, fontSize, top = true)
        DigitHalf(if (flipping) shown else value, fontSize, top = false)
        if (flipping) {
            if (progress < 0.5f) {
                // Old top half folds down toward the seam.
                DigitHalf(shown, fontSize, top = true,
                    rotationX = -90f * (progress * 2f))
            } else {
                // New bottom half unfolds from the seam.
                DigitHalf(value, fontSize, top = false,
                    rotationX = 90f * (1f - (progress - 0.5f) * 2f))
            }
            // Shading on the folding flap so the fold reads clearly.
            val shade = if (progress < 0.5f) progress * 2f else 1f - (progress - 0.5f) * 2f
            Box(Modifier.fillMaxWidth().fillMaxHeight(0.5f)
                .align(if (progress < 0.5f) Alignment.TopCenter else Alignment.BottomCenter)
                .background(Ocean.Black.copy(alpha = 0.28f * shade)))
        }
        // thin flip seam across the middle
        Box(Modifier.fillMaxWidth().height(2.dp)
            .background(Ocean.Black)
            .align(Alignment.Center))
        // Date / weekday pill inside the top of the card (previous face).
        Box(Modifier.align(if (chipAtEnd) Alignment.TopEnd else Alignment.TopStart)
            .padding(14.dp).clip(RoundedCornerShape(999.dp))
            .background(Ocean.Black.copy(alpha = .55f))
            .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
            .padding(horizontal = 14.dp, vertical = 6.dp)) {
            Text(topChip, color = Ocean.Text, fontSize = 15.sp,
                fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk, maxLines = 1)
        }
        if (seconds != null) {
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 10.dp)
                .clip(RoundedCornerShape(999.dp)).background(Ocean.Orange)
                .padding(horizontal = 12.dp, vertical = 2.dp)) {
                Text(seconds, color = Ocean.OnOrange, fontSize = 26.sp, fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.SansSerif, maxLines = 1,
                    style = TextStyle(fontFeatureSettings = "tnum"))
            }
        }
    }
}

@Composable
private fun ControlPill(text: String, highlighted: Boolean = false, filled: Boolean = false,
                        onClick: () -> Unit) {
    Box(Modifier.height(48.dp).clip(RoundedCornerShape(999.dp))
        .background(if (filled) Ocean.Orange else ControlBg)
        .border(1.dp, if (filled) Ocean.Orange else Ocean.Border, RoundedCornerShape(999.dp))
        .semantics { contentDescription = text; role = Role.Button }
        .clickable(role = Role.Button) { onClick() }.padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center) {
        Text(text, color = when {
            filled -> Ocean.OnOrange
            highlighted -> Ocean.Orange
            else -> Ocean.Text
        }, fontSize = 15.sp, fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk, maxLines = 1)
    }
}

@Composable
fun TableTimerScreen(mode: String = "focus", subject: String = "", onExit: () -> Unit) {
    @Suppress("UNUSED_VARIABLE") val ignoredSubject = subject // no subject UI
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var controls by remember { mutableStateOf(true) }
    var taps by remember { mutableStateOf(0) }
    var lastPokeAt by remember { mutableStateOf(System.currentTimeMillis()) }

    // ---- local Pomodoro, timestamp-persisted so it survives leaving ----
    var pomoRunning by remember { mutableStateOf(Prefs.getBool(ctx, "tablePomoRunning")) }
    var pomoPaused by remember { mutableStateOf(Prefs.getBool(ctx, "tablePomoPaused")) }
    var pomoPhase by remember { mutableStateOf(Prefs.getStr(ctx, "tablePomoPhase", "Focus")) }
    var pomoCycle by remember { mutableStateOf(Prefs.getInt(ctx, "tablePomoCycle", 1).coerceAtLeast(1)) }
    var pomoEndsAt by remember { mutableStateOf(Prefs.getLong(ctx, "tablePomoEndsAtMs")) }
    var pomoRemainingMs by remember { mutableStateOf(Prefs.getLong(ctx, "tablePomoRemainingMs")) }
    // Study timer held (auto-paused) by a Pomodoro break/pause; resumed after.
    var studyHeld by remember { mutableStateOf(Prefs.getBool(ctx, "tablePomoStudyHeld")) }

    // ---- blocking session tracked for a reliable 00:00 finish ----
    var sessionTrackedEnd by remember { mutableStateOf(Prefs.sessionEnd(ctx)) }
    val sessionInitialPlanned = remember { Prefs.getInt(ctx, "sessionMinutes", 25) }
    val sessionInitialPomodoro = remember { Prefs.getBool(ctx, "sessionPomodoro") }
    val sessionInitialStudyMode = remember { Prefs.getBool(ctx, "sessionStudy") }
    val sessionPlannedTotal = if (sessionInitialPomodoro)
        Prefs.getInt(ctx, "pomoFocus", sessionInitialPlanned).coerceIn(1, 240) *
            Prefs.getInt(ctx, "pomoCycles", 4).coerceIn(1, 12)
    else sessionInitialPlanned
    var congratulations by remember { mutableStateOf<Int?>(null) }
    var congratulationsStudy by remember { mutableStateOf(0) }
    var congratulationsIsSession by remember { mutableStateOf(false) }

    fun poke() { controls = true; taps++; lastPokeAt = System.currentTimeMillis() }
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
    fun reloadPomoState() {
        pomoRunning = Prefs.getBool(ctx, "tablePomoRunning")
        pomoPaused = Prefs.getBool(ctx, "tablePomoPaused")
        pomoPhase = Prefs.getStr(ctx, "tablePomoPhase", "Focus")
        pomoCycle = Prefs.getInt(ctx, "tablePomoCycle", 1).coerceAtLeast(1)
        pomoEndsAt = Prefs.getLong(ctx, "tablePomoEndsAtMs")
        pomoRemainingMs = Prefs.getLong(ctx, "tablePomoRemainingMs")
        studyHeld = Prefs.getBool(ctx, "tablePomoStudyHeld")
    }
    fun clearPomo() {
        pomoRunning = false; pomoPaused = false; pomoPhase = "Focus"; pomoCycle = 1
        pomoEndsAt = 0; pomoRemainingMs = 0; studyHeld = false
        persistPomo()
    }
    /** Stop & Save: stops and saves the study time, stops the local Pomodoro. */
    fun stopAndExit() {
        // Only THIS session's congratulations is consumed here. A
        // pending congratulations from another session/routine must
        // survive a Study Table exit untouched.
        if (congratulations != null && congratulationsIsSession)
            Prefs.clearSessionFinishedPending(ctx)
        if (congratulations == null) {
            // Only stop study that this landscape was counting; a
            // paused leftover from elsewhere is left untouched.
            if (mode == "study" || Prefs.studyTimerRunning(ctx)) {
                val saved = saveStudyFinal(ctx)
                if (saved >= 1) Toast.makeText(ctx, "Saved $saved min study", Toast.LENGTH_SHORT).show()
            }
            clearPomo()
        } else if (!congratulationsIsSession) {
            // Pomodoro complete: counting must be fully stopped
            // (advance already saved it; this is the guarantee).
            if (Prefs.studyTimerRunning(ctx)) saveStudyFinal(ctx)
            clearPomo()
        }
        onExit()
    }
    /**
     * Back auto-saves whole study minutes and keeps study counting
     * (leftover seconds included). Stop & Save is the only stop.
     */
    fun backToApp() {
        // Back on the congratulations card = Exit (same cleanup,
        // so it cannot show again behind in the app).
        if (congratulations != null) { stopAndExit(); return }
        val saved = autoSaveStudyKeepingRunning(ctx)
        reloadPomoState()
        if (saved >= 1) Toast.makeText(ctx, "Saved $saved min study", Toast.LENGTH_SHORT).show()
        onExit()
    }
    // 1s tick aligned to the second boundary (was 200ms): the face
    // only changes once a second, so wake/recompose once a second.
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay((1000 - now % 1000).coerceIn(50L, 1000L))
        }
    }
    LaunchedEffect(taps, congratulations) {
        if (congratulations == null) { delay(3500); controls = false }
    }
    // Phase changes and session finish, anchored to scheduled ends so
    // time away lands in the correct phase. Reaching 00:00 on the last
    // Pomodoro cycle or on the blocking session reliably shows the
    // Congratulations card with Exit, even if another surface (service,
    // block screen) finished the session first.
    LaunchedEffect(now) {
        val completedPomo = advanceLocalPomodoro(ctx, now)
        if (completedPomo != null) {
            reloadPomoState()
            if (congratulations == null) {
                congratulationsStudy = Prefs.getInt(ctx, "tablePomoStudySavedMin")
                congratulationsIsSession = false
                congratulations = completedPomo
                controls = true
            }
        } else if (pomoRunning && !pomoPaused && pomoEndsAt in 1..now) {
            reloadPomoState() // break/focus phase rolled over
        }
        if (sessionTrackedEnd > 0 && congratulations == null) {
            val currentEnd = Prefs.sessionEnd(ctx)
            when {
                currentEnd == 0L -> {
                    val savedBefore = sessionStudySavedTotal(ctx)
                    val finalStudy = if (sessionInitialStudyMode) {
                        Prefs.clearStudyTimer(ctx); 0
                    } else if (Prefs.getBool(ctx, "tablePomoRunning"))
                        autoSaveStudyKeepingRunning(ctx, now)
                    else saveStudyFinal(ctx, now)
                    congratulationsStudy = savedBefore + finalStudy
                    congratulationsIsSession = true
                    Prefs.setBool(ctx, "suppressNextSessionCongrats", true)
                    congratulations = sessionPlannedTotal
                    controls = true
                }
                now >= sessionTrackedEnd -> {
                    val savedBefore = sessionStudySavedTotal(ctx)
                    if (Prefs.reconcileSession(ctx)) {
                        sessionTrackedEnd = Prefs.sessionEnd(ctx)
                    } else {
                        val finalStudy = if (sessionInitialStudyMode) {
                            Prefs.clearStudyTimer(ctx); 0
                        } else if (Prefs.getBool(ctx, "tablePomoRunning"))
                            autoSaveStudyKeepingRunning(ctx, now)
                        else saveStudyFinal(ctx, now)
                        congratulationsStudy = savedBefore + finalStudy
                        congratulationsIsSession = true
                        Prefs.setBool(ctx, "suppressNextSessionCongrats", true)
                        congratulations = sessionPlannedTotal
                        controls = true
                    }
                }
                currentEnd != sessionTrackedEnd -> sessionTrackedEnd = currentEnd
            }
        }
    }
    LaunchedEffect(Unit) {
        if (congratulations == null && Prefs.sessionEnd(ctx) <= 0 &&
            Prefs.sessionFinishedPending(ctx)) {
            congratulations = Prefs.lastSessionFinishedMinutes(ctx).coerceAtLeast(1)
            congratulationsIsSession = true
            Prefs.clearSessionFinishedPending(ctx)
            controls = true
        }
    }
    BackHandler { backToApp() }

    // ---- what the face shows ----
    val sessionEnd = Prefs.sessionEnd(ctx)
    val sessionActive = sessionEnd > now
    val sessionPomodoro = sessionActive && Prefs.getBool(ctx, "sessionPomodoro")
    val sessionOnBreak = sessionPomodoro && Prefs.isPomodoroBreak(ctx)
    val studyRunning = Prefs.studyTimerRunning(ctx)
    val elapsedMs = Prefs.studyTimerElapsedMs(ctx, now)
    val pomoLeftMs = if (pomoPaused) pomoRemainingMs else (pomoEndsAt - now).coerceAtLeast(0)
    val totalSeconds = when {
        congratulations != null -> 0L
        pomoRunning -> (pomoLeftMs + 999) / 1000
        mode == "study" -> elapsedMs / 1000
        // focus/pomodoro count down to the session end; with no session, show the clock
        sessionActive -> (sessionEnd - now) / 1000
        else -> { val c = Calendar.getInstance(); (c.get(Calendar.HOUR_OF_DAY) * 3600 +
            c.get(Calendar.MINUTE) * 60 + c.get(Calendar.SECOND)).toLong() }
    }
    val hh = (totalSeconds / 3600).coerceAtMost(99).toString().padStart(2, '0')
    val mm = ((totalSeconds / 60) % 60).toString().padStart(2, '0')
    val ss = (totalSeconds % 60).toString().padStart(2, '0')
    val secValue = ss.toIntOrNull() ?: 0
    val stateLabel = when {
        pomoRunning && pomoPaused -> "Paused"
        pomoRunning -> pomoPhase
        sessionOnBreak -> "Break"
        sessionActive -> "Focus"
        studyRunning -> "Studying"
        elapsedMs > 0 -> "Paused"
        else -> "Studying"
    }
    val onBreak = congratulations == null && ((pomoRunning && pomoPhase == "Break") || sessionOnBreak)
    val running = if (pomoRunning) !pomoPaused else studyRunning

    // Static dots: an infinite pulse recomposed the face forever
    // (battery + OLED wear) for no information.
    val pulseAlpha = .8f
    // OLED burn-in: shift the whole face a few dp each minute and
    // dim it after 2 minutes untouched; a tap restores full bright.
    val shiftMin = (now / 60000L).toInt()
    val shiftX = listOf(0, 2, -2, 1, -1)[shiftMin % 5].dp
    val shiftY = listOf(0, -2, 2, -1, 1)[shiftMin % 5].dp
    val dimmed = congratulations == null && now - lastPokeAt > 120000L
    // Keep-screen-on only while counting / congratulating: a paused
    // face may let the screen sleep.
    DisposableEffect(running, congratulations) {
        val window = (ctx as? android.app.Activity)?.window
        if (running || congratulations != null)
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { }
    }

    BoxWithConstraints(Modifier.fillMaxSize()
        .background(Ocean.Black)
        .semantics { contentDescription =
            "Study table $hh:$mm:$ss $stateLabel. Tap to show controls." }
        .clickable(remember { MutableInteractionSource() }, null) { poke() }) {
        // Previous table face: two full-height flip cards filling
        // the screen, date/weekday pills inside the cards, huge
        // digits almost touching, orange seconds pill, thin
        // progress line under the cards. Controls overlay/auto-hide.
        val gap = 14.dp
        val cardW = (maxWidth - gap - 24.dp) / 2
        val cardH = (maxHeight - 52.dp).coerceAtLeast(150.dp)
        val fontSize = minOf(cardW.value * 0.76f, cardH.value * 0.80f)
            .toInt().coerceIn(64, 460)
        Column(Modifier.fillMaxSize().offset(shiftX, shiftY)
            .graphicsLayer { alpha = if (dimmed) .72f else 1f }
            .padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 10.dp)) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap),
                    verticalAlignment = Alignment.CenterVertically) {
                    val dateFmt = remember { SimpleDateFormat("d MMMM yyyy", Locale.US) }
                    val dayFmt = remember { SimpleDateFormat("EEEE", Locale.US) }
                    FlipCard(hh, fontSize,
                        dateFmt.format(Date(now)),
                        chipAtEnd = false, seconds = null,
                        modifier = Modifier.size(cardW, cardH))
                    FlipCard(mm, fontSize,
                        dayFmt.format(Date(now)),
                        chipAtEnd = true, seconds = ss,
                        modifier = Modifier.size(cardW, cardH))
                }
                Column(verticalArrangement = Arrangement.spacedBy(52.dp)) {
                    repeat(2) {
                        Box(Modifier.size(13.dp).clip(CircleShape)
                            .background(Ocean.DeepOrange.copy(alpha = pulseAlpha)))
                    }
                }
                // Small state pill over the centre seam.
                Row(Modifier.align(Alignment.TopCenter).padding(top = 14.dp)
                    .clip(RoundedCornerShape(999.dp)).background(Ocean.Black.copy(alpha = .55f))
                    .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(8.dp).clip(CircleShape)
                        .background(if (running)
                            Ocean.DeepOrange.copy(alpha = pulseAlpha) else Ocean.Orange))
                    Spacer(Modifier.width(7.dp))
                    Text(stateLabel, color = Ocean.Muted, fontSize = 13.sp,
                        fontFamily = SpaceGrotesk, maxLines = 1)
                }
            }
            Spacer(Modifier.height(8.dp))
            // Supplied HTML seconds line: 60 segmented ticks,
            // filled before now, current tick taller/brighter.
            Row(Modifier.fillMaxWidth().height(12.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically) {
                repeat(60) { i ->
                    Box(Modifier.weight(1f)
                        .height(if (i == secValue) 11.dp else 6.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(when {
                            i == secValue -> Ocean.Orange
                            i < secValue -> Ocean.DeepOrange
                            else -> Ocean.Card
                        }))
                }
            }
        }

        // The only control: Stop & Save. Tap to show, auto-hides.
        AnimatedVisibility(controls && congratulations == null,
            Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp),
            enter = fadeIn(), exit = fadeOut()) {
            ControlPill("Stop & Save", filled = true) { stopAndExit() }
        }

        // Congratulations + Exit at 00:00, over the flip face.
        AnimatedVisibility(congratulations != null, Modifier.fillMaxSize(),
            enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().background(Ocean.Black.copy(alpha = .78f))
                .clickable(remember { MutableInteractionSource() }, null) { },
                contentAlignment = Alignment.Center) {
                Column(Modifier.widthIn(max = 520.dp).fillMaxWidth(0.78f)
                    .clip(RoundedCornerShape(32.dp))
                    .background(Ocean.Card)
                    .border(1.dp, Ocean.Border, RoundedCornerShape(32.dp))
                    .padding(horizontal = 28.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    LogoImage(64)
                    Spacer(Modifier.height(12.dp))
                    Text("Congratulations!", color = Ocean.Text, fontSize = 30.sp,
                        fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk, maxLines = 1)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (congratulationsIsSession) "${congratulations} min added."
                        else "${congratulations} min Pomodoro complete.",
                        color = Ocean.DeepOrange, fontSize = 17.sp,
                        fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk)
                    if (congratulationsStudy > 0) {
                        Spacer(Modifier.height(4.dp))
                        Text("Study: $congratulationsStudy min saved",
                            color = Ocean.DeepOrange, fontSize = 15.sp, fontFamily = SpaceGrotesk)
                    }
                    Spacer(Modifier.height(4.dp))
                    val streakDays = StreakFreeze.streakWithFreeze(ctx)
                    Text("Streak: $streakDays " +
                        (if (streakDays == 1) "day" else "days"),
                        color = FaceGray, fontSize = 15.sp, fontFamily = SpaceGrotesk)
                    Spacer(Modifier.height(20.dp))
                    Box(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(999.dp))
                        .background(SolidColor(Ocean.Orange))
                        .semantics { contentDescription = "Exit"; role = Role.Button }
                        .clickable(role = Role.Button) { stopAndExit() },
                        contentAlignment = Alignment.Center) {
                        Text("Exit", color = Ocean.OnOrange, fontSize = 18.sp,
                            fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk)
                    }
                }
            }
        }
    }
}
