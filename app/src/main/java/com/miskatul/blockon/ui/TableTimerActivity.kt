package com.miskatul.blockon.ui

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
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

@Composable
private fun FlipCard(value: String, fontSize: Int, modifier: Modifier = Modifier) {
    Box(modifier.clip(RoundedCornerShape(28.dp)).background(Color(0xFF1C1C1C)),
        contentAlignment = Alignment.Center) {
        AnimatedContent(targetState = value, label = "flip",
            transitionSpec = {
                (slideInVertically(tween(420)) { -it / 2 } + fadeIn(tween(420)))
                    .togetherWith(slideOutVertically(tween(420)) { it / 2 } + fadeOut(tween(420)))
            }) { v ->
            Text(v, color = Color.White, fontSize = fontSize.sp, fontWeight = FontWeight.Bold,
                fontFamily = SpaceGrotesk, maxLines = 1, softWrap = false,
                style = TextStyle(fontFeatureSettings = "tnum"))
        }
        // flip seam across the middle of the card
        Box(Modifier.fillMaxWidth().height(3.dp).background(Color.Black.copy(alpha = .85f))
            .align(Alignment.Center))
    }
}

@Composable
fun TableTimerScreen(mode: String = "focus", subject: String = "", onExit: () -> Unit) {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var controls by remember { mutableStateOf(true) }
    var taps by remember { mutableStateOf(0) }
    // study stopwatch: runs from open, pause accumulates
    var startedAt by remember { mutableStateOf(if (mode == "study") System.currentTimeMillis() else 0L) }
    var savedMs by remember { mutableStateOf(0L) }
    var recorded by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(200) } }
    LaunchedEffect(taps) { delay(3500); controls = false }

    val elapsedMs = savedMs + if (startedAt > 0) now - startedAt else 0
    fun stopAndExit() {
        if (mode == "study" && !recorded) {
            recorded = true
            val minutes = (elapsedMs / 60000).toInt()
            if (minutes >= 1) {
                Prefs.addManual(ctx, System.currentTimeMillis() - elapsedMs, minutes, subject)
                Prefs.bumpStreak(ctx)
            }
        }
        onExit()
    }
    BackHandler { stopAndExit() }

    val onBreak = Prefs.getBool(ctx, "pomoBreak") || Prefs.getBool(ctx, "pomodoroBreak")
    val sessionEnd = Prefs.sessionEnd(ctx)
    val totalSeconds = when (mode) {
        "study" -> elapsedMs / 1000
        // focus/pomodoro count down to the session end; with no session, show the clock
        else -> if (sessionEnd > 0) ((sessionEnd - now).coerceAtLeast(0)) / 1000
                else { val c = Calendar.getInstance(); (c.get(Calendar.HOUR_OF_DAY) * 3600 +
                    c.get(Calendar.MINUTE) * 60 + c.get(Calendar.SECOND)).toLong() }
    }
    val hh = (totalSeconds / 3600).toString().padStart(2, '0')
    val mm = ((totalSeconds / 60) % 60).toString().padStart(2, '0')
    val ss = (totalSeconds % 60).toString().padStart(2, '0')

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)
        .clickable(remember { MutableInteractionSource() }, null) { controls = true; taps++ }) {
        val cardW = maxWidth * 0.40f
        val cardH = maxHeight * 0.66f
        val fontSize = (maxWidth.value * 0.30f).toInt().coerceIn(72, 280)

        // date left, weekday right
        Row(Modifier.fillMaxWidth().padding(start = 76.dp, end = 36.dp, top = 26.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(SimpleDateFormat("d MMMM yyyy", Locale.US).format(Date(now)),
                color = Color(0xFF9A9A9A), fontSize = 21.sp, fontFamily = SpaceGrotesk, maxLines = 1)
            Spacer(Modifier.weight(1f))
            Text(SimpleDateFormat("EEEE", Locale.US).format(Date(now)),
                color = Color(0xFF9A9A9A), fontSize = 21.sp, fontFamily = SpaceGrotesk, maxLines = 1)
        }
        if (mode == "study" && subject.isNotBlank()) {
            Text(subject, color = Ocean.Aqua, fontSize = 17.sp, fontFamily = SpaceGrotesk,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 26.dp), maxLines = 1)
        }

        // two charcoal flip cards
        Row(Modifier.align(Alignment.Center).padding(top = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            FlipCard(hh, fontSize, Modifier.size(cardW, cardH))
            FlipCard(mm, fontSize, Modifier.size(cardW, cardH))
        }

        // seconds, bottom-right
        Text(ss, color = Color(0xFF8A8A8A), fontSize = 30.sp, fontWeight = FontWeight.Bold,
            fontFamily = SpaceGrotesk, maxLines = 1,
            style = TextStyle(fontFeatureSettings = "tnum"),
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 36.dp, bottom = 24.dp))

        // pomodoro break overlay
        if (mode == "pomodoro" && onBreak) {
            val breathe by rememberInfiniteTransition(label = "rest").animateFloat(0.85f, 1.12f,
                infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breathe")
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

        // controls: X top-left, green play/pause bottom-right (study stopwatch)
        AnimatedVisibility(controls, Modifier.align(Alignment.TopStart).padding(20.dp),
            enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.size(46.dp).clip(CircleShape).background(Color(0xFF262626))
                .clickable { stopAndExit() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Close, "Stop and exit", tint = Color.White, modifier = Modifier.size(24.dp))
            }
        }
        if (mode == "study") {
            AnimatedVisibility(controls, Modifier.align(Alignment.BottomEnd).padding(end = 92.dp, bottom = 20.dp),
                enter = fadeIn(), exit = fadeOut()) {
                Box(Modifier.size(58.dp).clip(CircleShape).background(Color(0xFF22C55E))
                    .clickable {
                        if (startedAt > 0) { savedMs = elapsedMs; startedAt = 0 }
                        else startedAt = System.currentTimeMillis()
                    }, contentAlignment = Alignment.Center) {
                    Icon(if (startedAt > 0) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        if (startedAt > 0) "Pause" else "Play",
                        tint = Color.White, modifier = Modifier.size(30.dp))
                }
            }
        }
    }
}
