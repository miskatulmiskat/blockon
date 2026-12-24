package com.miskatul.blockon.ui

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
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

class TableTimerActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        setContent { TableTimerScreen(onExit = { finish() }) }
    }
}

@Composable
fun TableTimerScreen(onExit: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    var controls by remember { mutableStateOf(true) }
    var taps by remember { mutableStateOf(0) }
    var mode by remember { mutableStateOf(Prefs.getStr(ctx, "tableMode", "Study")) }
    var style by remember { mutableStateOf(Prefs.getStr(ctx, "tableStyle", "Ocean")) }
    var dim by remember { mutableStateOf(Prefs.getBool(ctx, "tableDim")) }
    // study stopwatch state persisted
    var startedAt by remember { mutableStateOf(Prefs.getLong(ctx, "tableStartedAt")) }
    var savedMs by remember { mutableStateOf(Prefs.getLong(ctx, "tableSavedMs")) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(200) } }
    LaunchedEffect(taps) { delay(3000); controls = false }
    val shift = (now / 60000 % 5).toInt() - 2
    val elapsed = savedMs + if (startedAt > 0) now - startedAt else 0
    val sessionLeft = Prefs.sessionEnd(ctx) - now
    val time = when (mode) {
        "Clock" -> SimpleDateFormat("hh:mm:ss", Locale.US).format(Date(now))
        "Pomodoro" -> {
            val s = (sessionLeft.coerceAtLeast(0)) / 1000
            String.format(Locale.US, "%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
        }
        else -> { val s = elapsed / 1000; String.format(Locale.US, "%02d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) }
    }
    val bg = when (style) { "Pure black" -> Color.Black; "Neon" -> Color(0xFF050510); "Flip" -> Color(0xFF0A0A0A); else -> Ocean.Bg }
    val fg = when (style) { "Neon" -> Ocean.Aqua; "Flip" -> Color.White; else -> Ocean.Text }
    val width = LocalConfiguration.current.screenWidthDp
    val big = with(LocalDensity.current) { (width / 6).dp.toSp() }
    Box(Modifier.fillMaxSize().background(bg)
        .clickable(remember { MutableInteractionSource() }, null) { controls = true; taps++ },
        contentAlignment = Alignment.Center) {
        Column(Modifier.offset((shift * 4).dp, (shift * 3).dp), horizontalAlignment = Alignment.CenterHorizontally) {
            if (style == "Flip") {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    time.split(":").forEach { part ->
                        Box(Modifier.background(Color(0xFF1C1C1C), androidx.compose.foundation.shape.RoundedCornerShape(16.dp)).padding(horizontal = 18.dp, vertical = 8.dp)) {
                            Text(part, color = fg.copy(alpha = if (dim) .55f else 1f), fontSize = big, fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk, maxLines = 1)
                        }
                    }
                }
            } else {
                Text(time, color = fg.copy(alpha = if (dim) .55f else 1f), fontSize = big, fontWeight = FontWeight.Bold,
                    fontFamily = SpaceGrotesk, maxLines = 1, softWrap = false, style = TextStyle(fontFeatureSettings = "tnum"))
            }
            Text(SimpleDateFormat("EEEE, d MMMM yyyy", Locale.US).format(Date(now)), color = Ocean.Muted, fontSize = 22.sp, fontFamily = SpaceGrotesk)
            Text(mode, color = Ocean.Aqua, fontSize = 14.sp, fontFamily = SpaceGrotesk)
        }
        AnimatedVisibility(controls, Modifier.align(Alignment.BottomCenter).padding(16.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row {
                    listOf("Study", "Pomodoro", "Clock").forEach { m ->
                        TextButton(onClick = { mode = m; Prefs.setStr(ctx, "tableMode", m) }) { Text(m, color = if (mode == m) Ocean.Orange else Ocean.Muted) }
                    }
                    listOf("Flip", "Neon", "Ocean", "Pure black").forEach { s ->
                        TextButton(onClick = { style = s; Prefs.setStr(ctx, "tableStyle", s) }) { Text(s, color = if (style == s) Ocean.Orange else Ocean.Muted) }
                    }
                }
                Row {
                    TextButton(onClick = {
                        if (startedAt > 0) { savedMs = elapsed; startedAt = 0 } else startedAt = System.currentTimeMillis()
                        Prefs.setLong(ctx, "tableStartedAt", startedAt); Prefs.setLong(ctx, "tableSavedMs", savedMs)
                    }) { Text(if (startedAt > 0) "Pause" else "Start", color = Ocean.Aqua) }
                    TextButton(onClick = {
                        if (elapsed > 60000) Prefs.addManual(ctx, System.currentTimeMillis() - elapsed, (elapsed / 60000).toInt(), Prefs.getStr(ctx, "sessionSubject"))
                        savedMs = 0; startedAt = 0; Prefs.setLong(ctx, "tableStartedAt", 0); Prefs.setLong(ctx, "tableSavedMs", 0)
                    }) { Text("Stop", color = Ocean.Orange) }
                    TextButton(onClick = { dim = !dim; Prefs.setBool(ctx, "tableDim", dim) }) { Text("Dim", color = Ocean.Muted) }
                    TextButton(onClick = onExit) { Text("Exit", color = Ocean.Muted) }
                }
            }
        }
    }
}
