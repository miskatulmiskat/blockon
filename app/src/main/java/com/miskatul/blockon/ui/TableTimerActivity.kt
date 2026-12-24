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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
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
import com.miskatul.blockon.advanceLocalPomodoro
import com.miskatul.blockon.autoSaveStudyKeepingRunning
import com.miskatul.blockon.clearLockedStudySegment
import com.miskatul.blockon.pauseStudyAndLocalPomodoro
import com.miskatul.blockon.saveStudyFinal
import com.miskatul.blockon.sessionStudySavedTotal
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

/**
 * Landscape flip timer (immersive, warm black ember face).
 * Extras: mode = "study" (stopwatch with Start / Pause / Save, no subject),
 * "pomodoro" / "focus" (countdown to the running session end).
 * The subject extra is accepted for call-site compatibility and ignored —
 * there is no subject UI anywhere.
 *
 * Face: two ember cards on a warm-black glow, big white hour/minute
 * digits, the date inside the top of the hour card, the weekday inside
 * the top of the minute card, small orange seconds inside the
 * bottom-right of the minute card, a thin seam across each card and a
 * flip animation whenever a digit changes.
 *
 * Controls auto-hide after 3 s; tap anywhere to show them again:
 * Exit top-centre, Pomodoro bottom-left, Save + Start/Pause bottom-right
 * (clear of the seconds pill).
 *
 * The study stopwatch and the local Pomodoro are timestamp-persisted
 * (see Prefs study-timer API): leaving the app does not stop them, and
 * elapsed/remaining time is rebuilt from stored timestamps on return.
 * Exit stops and saves the study time; Save saves whole minutes and
 * pauses, keeping leftover seconds; Pause auto-saves and freezes.
 * Back auto-saves whole study minutes and keeps study counting, so
 * the Study/Session button behind shows Pause. When a Pomodoro or a
 * blocking session timer reaches 00:00, a Congratulations card with
 * an Exit button shows reliably (also after time away from the app).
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
        hideSystemBars()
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

// Brand-new landscape face: warm black, ember glow, white digits,
// orange accent only — calm and focus-first, no green/aqua.
private val CardTop = Color(0xFF4A2A12)
private val CardBottom = Color(0xFF201106)
private val FaceGray = Color(0xFFE8C9A8)
private val ControlBg = Color(0xFF241407)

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
            Box(Modifier.width((fontSize * 0.58f).dp).fillMaxHeight(),
                contentAlignment = Alignment.Center) {
                Box(Modifier.graphicsLayer { scaleX = 1.05f; scaleY = 1.33f },
                    contentAlignment = Alignment.Center) {
                    // Stroke layer under the fill: demo-heavy weight.
                    Text("$digit", color = Color.White, fontSize = fontSize.sp,
                        lineHeight = fontSize.sp,
                        fontWeight = FontWeight.Black, fontFamily = FontFamily.SansSerif,
                        maxLines = 1, softWrap = false,
                        style = TextStyle(fontFeatureSettings = "tnum",
                            drawStyle = androidx.compose.ui.graphics.drawscope.Stroke(
                                width = strokePx),
                            platformStyle = PlatformTextStyle(includeFontPadding = false)))
                    Text("$digit", color = Color.White, fontSize = fontSize.sp,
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
 * One ember flip card; [topLabel] pill inside its top, [seconds] pill
 * bottom-right. On a value change it split-flaps around the middle
 * seam line: the old top half folds down to the seam, then the new
 * bottom half unfolds from the seam.
 */
@Composable
private fun FlipCard(value: String, fontSize: Int, topLabel: String, topEnd: Boolean,
                     seconds: String?, modifier: Modifier = Modifier) {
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
        .background(Brush.verticalGradient(listOf(CardTop, CardBottom)))
        .border(1.dp, Ocean.Orange.copy(alpha = .55f), RoundedCornerShape(30.dp))) {
        // soft ember glow behind the digits
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(Brush.radialGradient(
                listOf(Ocean.Orange.copy(alpha = .26f), Color.Transparent)),
                radius = size.minDimension * .62f, center = center)
            drawCircle(Ocean.Orange.copy(alpha = .10f), radius = size.minDimension * .46f,
                center = center, style = Stroke(1.5f))
        }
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
                .background(Color.Black.copy(alpha = 0.28f * shade)))
        }
        // thin flip seam across the middle, ember line with faint highlight
        Box(Modifier.fillMaxWidth().height(1.5.dp)
            .background(Ocean.Orange.copy(alpha = .60f))
            .align(Alignment.Center))
        Box(Modifier.align(if (topEnd) Alignment.TopEnd else Alignment.TopStart)
            .padding(horizontal = 12.dp, vertical = 9.dp)
            .clip(RoundedCornerShape(999.dp)).background(Color.Black.copy(alpha = .38f))
            .border(1.dp, Ocean.Orange.copy(alpha = .30f), RoundedCornerShape(999.dp))
            .padding(horizontal = 9.dp, vertical = 3.dp)) {
            Text(topLabel, color = FaceGray, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                fontFamily = SpaceGrotesk, maxLines = 1)
        }
        if (seconds != null) {
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 10.dp, bottom = 9.dp)
                .clip(RoundedCornerShape(999.dp)).background(Ocean.Orange)
                .padding(horizontal = 8.dp, vertical = 3.dp)) {
                Text(seconds, color = Color(0xFF1A0E00), fontSize = 14.sp, fontWeight = FontWeight.Black,
                    fontFamily = FontFamily.SansSerif, maxLines = 1,
                    style = TextStyle(fontFeatureSettings = "tnum"))
            }
        }
    }
}

@Composable
private fun ControlPill(text: String, highlighted: Boolean = false, filled: Boolean = false,
                        onClick: () -> Unit) {
    Box(Modifier.height(36.dp).clip(RoundedCornerShape(999.dp))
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
    var focusInput by remember { mutableStateOf(Prefs.getInt(ctx, "pomoFocus", 25).coerceIn(5, 180)) }
    var breakInput by remember { mutableStateOf(Prefs.getInt(ctx, "pomoShort", 5).coerceIn(1, 60)) }
    var cycleInput by remember { mutableStateOf(Prefs.getInt(ctx, "pomoCycles", 4).coerceIn(1, 12)) }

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
    fun reloadPomoState() {
        pomoRunning = Prefs.getBool(ctx, "tablePomoRunning")
        pomoPaused = Prefs.getBool(ctx, "tablePomoPaused")
        pomoPhase = Prefs.getStr(ctx, "tablePomoPhase", "Focus")
        pomoCycle = Prefs.getInt(ctx, "tablePomoCycle", 1).coerceAtLeast(1)
        pomoEndsAt = Prefs.getLong(ctx, "tablePomoEndsAtMs")
        pomoRemainingMs = Prefs.getLong(ctx, "tablePomoRemainingMs")
        studyHeld = Prefs.getBool(ctx, "tablePomoStudyHeld")
        focusInput = Prefs.getInt(ctx, "pomoFocus", 25).coerceIn(5, 180)
        breakInput = Prefs.getInt(ctx, "pomoShort", 5).coerceIn(1, 60)
        cycleInput = Prefs.getInt(ctx, "pomoCycles", 4).coerceIn(1, 12)
    }
    fun clearPomo() {
        pomoRunning = false; pomoPaused = false; pomoPhase = "Focus"; pomoCycle = 1
        pomoEndsAt = 0; pomoRemainingMs = 0; studyHeld = false
        persistPomo()
    }
    /** Exit stops and saves the study time, and stops the local Pomodoro. */
    fun stopAndExit() {
        if (congratulations == null) {
            // Only stop study that this landscape was counting; a
            // paused leftover from elsewhere is left untouched.
            if (mode == "study" || Prefs.studyTimerRunning(ctx)) {
                val saved = saveStudyFinal(ctx)
                if (saved >= 1) Toast.makeText(ctx, "Saved $saved min study", Toast.LENGTH_SHORT).show()
            }
            clearPomo()
        }
        onExit()
    }
    /**
     * Back auto-saves whole study minutes and keeps study counting
     * (leftover seconds included), so the Study/Session button behind
     * shows Pause. Exit is the stop-and-save action; Back is not.
     */
    fun backToApp() {
        if (congratulations != null) { onExit(); return }
        val saved = autoSaveStudyKeepingRunning(ctx)
        reloadPomoState()
        if (saved >= 1) Toast.makeText(ctx, "Saved $saved min study", Toast.LENGTH_SHORT).show()
        onExit()
    }
    fun saveStudy() {
        val saved = Prefs.saveStudyTimer(ctx, stop = false)
        if (saved > 0 && pomoRunning)
            Prefs.setInt(ctx, "tablePomoStudySavedMin",
                Prefs.getInt(ctx, "tablePomoStudySavedMin") + saved)
        if (saved > 0 && Prefs.sessionEnd(ctx) > System.currentTimeMillis())
            Prefs.setInt(ctx, "sessionStudySavedMin",
                Prefs.getInt(ctx, "sessionStudySavedMin") + saved)
        clearLockedStudySegment(ctx)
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
                if (pomoPhase == "Focus" && (mode == "study" ||
                        Prefs.studyTimerElapsedMs(ctx, t) > 0 ||
                        Prefs.getInt(ctx, "tablePomoStudySavedMin") > 0))
                    Prefs.startStudyTimer(ctx, t)
                studyHeld = false
            } else {
                // Pause auto-saves whole study minutes, keeps leftover.
                val saved = pauseStudyAndLocalPomodoro(ctx, t)
                reloadPomoState()
                if (saved >= 1) Toast.makeText(ctx,
                    "Paused · saved $saved min study", Toast.LENGTH_SHORT).show()
            }
            persistPomo()
        } else if (mode == "study") {
            if (Prefs.studyTimerRunning(ctx)) {
                val saved = pauseStudyAndLocalPomodoro(ctx, t)
                if (saved >= 1) Toast.makeText(ctx,
                    "Paused · saved $saved min study", Toast.LENGTH_SHORT).show()
            } else Prefs.startStudyTimer(ctx, t)
        }
        poke()
    }
    fun startPomodoro() {
        Prefs.setInt(ctx, "pomoFocus", focusInput)
        Prefs.setInt(ctx, "pomoShort", breakInput)
        Prefs.setInt(ctx, "pomoCycles", cycleInput)
        val at = System.currentTimeMillis()
        if (mode == "study") saveStudyFinal(ctx, at)
        Prefs.setInt(ctx, "tablePomoStudySavedMin", 0)
        pomoRunning = true; pomoPaused = false; pomoPhase = "Focus"; pomoCycle = 1
        pomoEndsAt = at + focusInput * 60000L
        pomoRemainingMs = 0; studyHeld = false
        if (mode == "study") Prefs.startStudyTimer(ctx, at)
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
    LaunchedEffect(taps, panel, congratulations) {
        if (!panel && congratulations == null) { delay(3000); controls = false }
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
                controls = true; panel = false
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
                    controls = true; panel = false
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
                        controls = true; panel = false
                    }
                }
                currentEnd != sessionTrackedEnd -> sessionTrackedEnd = currentEnd
            }
        }
    }
    BackHandler { if (panel) panel = false else backToApp() }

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
    val hh = (totalSeconds / 3600).toString().padStart(2, '0')
    val mm = ((totalSeconds / 60) % 60).toString().padStart(2, '0')
    val ss = (totalSeconds % 60).toString().padStart(2, '0')
    val onBreak = congratulations == null && ((pomoRunning && pomoPhase == "Break") || sessionOnBreak)
    val running = if (pomoRunning) !pomoPaused else studyRunning
    val showStartPause = congratulations == null && (mode == "study" || pomoRunning)
    // Pomodoro can be set here unless a strict session is already running
    val canSetPomodoro = congratulations == null && !sessionActive

    // Progress for the slim ember line under the cards (focus stays
    // on the digits; the line is quiet). Study stopwatch fills toward
    // the daily goal when one is set, otherwise it stays full-dim.
    val progressFrac = when {
        congratulations != null -> 1f
        pomoRunning -> {
            val phaseMin = if (pomoPhase == "Break") breakInput else focusInput
            1f - (pomoLeftMs.toFloat() / (phaseMin * 60000f).coerceAtLeast(1f))
        }
        sessionActive -> 1f - ((sessionEnd - now).toFloat() /
            (sessionPlannedTotal * 60000f).coerceAtLeast(1f))
        mode == "study" -> {
            val goal = Prefs.getInt(ctx, "dailyGoalMin", 0)
            if (goal > 0) (Prefs.dailyMs(ctx, Prefs.dayKey(now), true).toFloat() /
                (goal * 60000f)) else 0f
        }
        else -> 0f
    }.coerceIn(0f, 1f)
    val pulse = rememberInfiniteTransition(label = "pulse")
    val pulseAlpha by pulse.animateFloat(.35f, 1f,
        infiniteRepeatable(tween(1000), RepeatMode.Reverse), label = "pulseAlpha")

    BoxWithConstraints(Modifier.fillMaxSize()
        .background(Brush.radialGradient(
            listOf(Color(0xFF2B1708), Color(0xFF0D0703), Color.Black)))
        .clickable(remember { MutableInteractionSource() }, null) { poke() }) {
        // faint ember dust, static and calm
        Canvas(Modifier.fillMaxSize()) {
            for (i in 0 until 26) {
                val x = size.width * ((i * 37 % 97) / 97f)
                val y = size.height * ((i * 53 % 89) / 89f)
                drawCircle(Ocean.Orange.copy(alpha = .10f + (i % 4) * .035f),
                    radius = 1.6f + (i % 3) * 1.1f, center = Offset(x, y))
            }
        }
        // Same-to-same demo geometry: 12dp margins all round and
        // a 24dp gap between the cards, so the cards fill the
        // screen exactly like the demo. Controls overlay the
        // empty corners/centre gap (never the date, weekday or
        // seconds pills) and auto-hide; nothing shifts.
        val gap = 24.dp
        val cardW = (maxWidth - gap - 24.dp) / 2
        val cardH = (maxHeight - 24.dp).coerceAtLeast(160.dp)
        // Demo digit ink: ~71% of card height, ~38% of card
        // width each. With the stroke layer + tall stretch in
        // DigitRow, font 0.80 x cardH (0.735 x cardW at the demo
        // card aspect) lands on those proportions, fitting BOTH
        // flip halves with the date/weekday and seconds clear.
        val fontSize = minOf(cardW.value * 0.735f, cardH.value * 0.80f)
            .toInt().coerceIn(64, 420)

        // two ember flip cards: date inside the hour card,
        // weekday and small seconds inside the minute card
        Row(Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(gap),
            verticalAlignment = Alignment.CenterVertically) {
            FlipCard(hh, fontSize,
                SimpleDateFormat("d MMMM yyyy", Locale.US).format(Date(now)),
                topEnd = false, seconds = null, modifier = Modifier.size(cardW, cardH))
            FlipCard(mm, fontSize,
                SimpleDateFormat("EEEE", Locale.US).format(Date(now)),
                topEnd = true, seconds = ss, modifier = Modifier.size(cardW, cardH))
        }

        // pulsing colon dots between the cards
        Column(Modifier.align(Alignment.Center),
            verticalArrangement = Arrangement.spacedBy(48.dp)) {
            repeat(2) {
                Box(Modifier.size(12.dp).clip(CircleShape)
                    .background(Ocean.Orange.copy(alpha = pulseAlpha)))
            }
        }
        // slim progress line in the reserved bottom bar, clear of buttons
        Box(Modifier.align(Alignment.BottomCenter)
            .padding(bottom = 4.dp)
            .fillMaxWidth(0.28f).height(5.dp).clip(RoundedCornerShape(99.dp))
            .background(Color.White.copy(alpha = .10f))) {
            if (progressFrac > 0f) Box(Modifier.fillMaxWidth(progressFrac).fillMaxHeight()
                .clip(RoundedCornerShape(99.dp))
                .background(Brush.horizontalGradient(
                    listOf(Color(0xFFFFB36E), Ocean.Orange))))
        }

        // Break indicator stays visible even while controls are hidden
        if (onBreak) {
            Box(Modifier.align(Alignment.TopCenter).padding(top = 44.dp)
                .clip(RoundedCornerShape(999.dp)).background(Ocean.Orange)
                .padding(horizontal = 16.dp, vertical = 6.dp)) {
                Text("Break", color = Color(0xFF1A0E00), fontSize = 14.sp,
                    fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk)
            }
        }

        // Pomodoro panel
        AnimatedVisibility(panel, Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp),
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
                        { focusInput = (focusInput + 5).coerceAtMost(180); poke() })
                    PomoStepper("Break", "$breakInput min",
                        { breakInput = (breakInput - 1).coerceAtLeast(1); poke() },
                        { breakInput = (breakInput + 1).coerceAtMost(60); poke() })
                    PomoStepper("Cycle", "$cycleInput",
                        { cycleInput = (cycleInput - 1).coerceAtLeast(1); poke() },
                        { cycleInput = (cycleInput + 1).coerceAtMost(12); poke() })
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
                Row(Modifier.align(Alignment.TopCenter).padding(top = 2.dp).height(36.dp)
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
                // Pomodoro bottom-left
                Row(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (canSetPomodoro) ControlPill(
                        if (pomoRunning) "$pomoPhase · Cycle $pomoCycle of $cycleInput"
                        else if (sessionPomodoro) if (sessionOnBreak) "Break" else "Focus"
                        else "Pomodoro", highlighted = pomoRunning) {
                        panel = !panel; poke()
                    }
                    if (pomoRunning) ControlPill("Stop Pomodoro") { stopPomodoro() }
                }
                // Save + Start/Pause bottom-right
                Row(Modifier.align(Alignment.BottomEnd).padding(end = 84.dp, bottom = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (mode == "study" || studyRunning || elapsedMs > 0) ControlPill("Save") { saveStudy() }
                    if (showStartPause) ControlPill(
                        if (running) "Pause" else "Start", filled = true
                    ) { toggleStartPause() }
                }
            }
        }

        // Congratulations + Exit at 00:00, over the flip face.
        AnimatedVisibility(congratulations != null, Modifier.fillMaxSize(),
            enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .78f))
                .clickable(remember { MutableInteractionSource() }, null) { },
                contentAlignment = Alignment.Center) {
                Column(Modifier.widthIn(max = 520.dp).fillMaxWidth(0.78f)
                    .clip(RoundedCornerShape(32.dp))
                    .background(Brush.verticalGradient(
                        listOf(Ocean.Orange.copy(alpha = .20f), ControlBg)))
                    .border(1.dp, Ocean.Orange.copy(alpha = .6f), RoundedCornerShape(32.dp))
                    .padding(horizontal = 28.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    LogoImage(64)
                    Spacer(Modifier.height(12.dp))
                    Text("Congratulations! 🎉", color = Color.White, fontSize = 30.sp,
                        fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk, maxLines = 1)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (congratulationsIsSession) "${congratulations} min added."
                        else "${congratulations} min Pomodoro complete.",
                        color = Ocean.Aqua, fontSize = 17.sp,
                        fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk)
                    if (congratulationsStudy > 0) {
                        Spacer(Modifier.height(4.dp))
                        Text("Study: $congratulationsStudy min saved",
                            color = Ocean.Aqua, fontSize = 15.sp, fontFamily = SpaceGrotesk)
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("Streak: ${Prefs.streak(ctx)} " +
                        (if (Prefs.streak(ctx) == 1) "day" else "days"),
                        color = FaceGray, fontSize = 15.sp, fontFamily = SpaceGrotesk)
                    Spacer(Modifier.height(20.dp))
                    Box(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(999.dp))
                        .background(Brush.horizontalGradient(
                            listOf(Color(0xFFFFB36E), Ocean.Orange)))
                        .clickable { stopAndExit() }, contentAlignment = Alignment.Center) {
                        Text("Exit", color = Color(0xFF1A0E00), fontSize = 18.sp,
                            fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk)
                    }
                }
            }
        }
    }
}
