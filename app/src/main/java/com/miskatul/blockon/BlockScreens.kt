package com.miskatul.blockon

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.miskatul.blockon.ui.*
import kotlinx.coroutines.delay

@Composable fun ShieldBadge() { LogoImage(104) }

/**
 * Block surface. Session/routine/limit blocks use the default Session
 * design with its countdown. Reels and website blocks use the same
 * beautiful card and Bag, but deliberately show no timer at all — only
 * what was blocked, so a content block never looks like a dead session.
 */
class BlockActivity : ComponentActivity() {
    // singleTop: a Reels/website hit can arrive while this screen is
    // already open, so reason/key are state and update in onNewIntent.
    private val blockReason = mutableStateOf("session")
    private val blockKey = mutableStateOf("")

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        blockReason.value = intent.getStringExtra("reason") ?: "session"
        blockKey.value = intent.getStringExtra("key") ?: ""
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        blockReason.value = intent.getStringExtra("reason") ?: "session"
        blockKey.value = intent.getStringExtra("key") ?: ""
        // Capture the session before reconciling: if it already ended,
        // this screen must still show Congratulations + Exit reliably
        // instead of a dead 00:00:00. A block with no session at all
        // (routine/limit/reels/website) never shows Congratulations.
        val initialEnd = Prefs.sessionEnd(this)
        val initialPlanned = Prefs.getInt(this, "sessionMinutes", 25)
        val initialPomodoro = Prefs.getBool(this, "sessionPomodoro")
        val initialStudyMode = Prefs.getBool(this, "sessionStudy")
        val plannedTotal = if (initialPomodoro)
            Prefs.getInt(this, "pomoFocus", initialPlanned).coerceIn(1, 240) *
                Prefs.getInt(this, "pomoCycles", 4).coerceIn(1, 12)
        else initialPlanned
        val savedStudyBefore = sessionStudySavedTotal(this)
        Prefs.reconcileSession(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Ocean.Orange, background = Ocean.Bg)) {
                var now by remember { mutableStateOf(System.currentTimeMillis()) }
                var trackedEnd by remember { mutableStateOf(
                    if (Prefs.sessionEnd(this@BlockActivity) > 0)
                        Prefs.sessionEnd(this@BlockActivity) else initialEnd) }
                var finished by remember { mutableStateOf<Int?>(null) }
                var finishedStudy by remember { mutableStateOf(0) }
                var finishHandled by remember { mutableStateOf(false) }
                fun exitToMain() {
                    startActivity(Intent(this@BlockActivity, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                    finish()
                }
                LaunchedEffect(Unit) {
                    while (true) { delay(500); now = System.currentTimeMillis() }
                }
                LaunchedEffect(now) {
                    if (finished != null || finishHandled || initialEnd <= 0) return@LaunchedEffect
                    val currentEnd = Prefs.sessionEnd(this@BlockActivity)
                    when {
                        currentEnd == 0L -> {
                            finishHandled = true
                            val finalStudy = if (initialStudyMode) {
                                Prefs.clearStudyTimer(this@BlockActivity); 0
                            } else if (Prefs.getBool(this@BlockActivity, "tablePomoRunning"))
                                autoSaveStudyKeepingRunning(this@BlockActivity, now)
                            else saveStudyFinal(this@BlockActivity, now)
                            finishedStudy = savedStudyBefore + finalStudy
                            Prefs.setBool(this@BlockActivity,
                                "suppressNextSessionCongrats", true)
                            finished = plannedTotal
                        }
                        now >= trackedEnd -> {
                            if (Prefs.reconcileSession(this@BlockActivity)) {
                                trackedEnd = Prefs.sessionEnd(this@BlockActivity)
                            } else {
                                finishHandled = true
                                val finalStudy = if (initialStudyMode) {
                                    Prefs.clearStudyTimer(this@BlockActivity); 0
                                } else if (Prefs.getBool(this@BlockActivity, "tablePomoRunning"))
                                    autoSaveStudyKeepingRunning(this@BlockActivity, now)
                                else saveStudyFinal(this@BlockActivity, now)
                                finishedStudy = savedStudyBefore + finalStudy
                                Prefs.setBool(this@BlockActivity,
                                    "suppressNextSessionCongrats", true)
                                finished = plannedTotal
                            }
                        }
                        currentEnd != trackedEnd -> trackedEnd = currentEnd
                    }
                }
                val end = Prefs.sessionEnd(this@BlockActivity)
                val planned = Prefs.getInt(this@BlockActivity, "sessionMinutes", 25)
                val start = Prefs.getLong(this@BlockActivity, "sessionStartMs")
                val leftMs = (end - now).coerceAtLeast(0)
                val frac = if (planned > 0 && start > 0 && end > start)
                    ((now - start).toFloat() / (end - start).toFloat()).coerceIn(0f, 1f) else 0f
                val onBreak = Prefs.isPomodoroBreak(this@BlockActivity)
                OceanBg {
                    if (finished != null) {
                        Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Spacer(Modifier.weight(1f))
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp))
                                .background(Brush.verticalGradient(
                                    listOf(Ocean.Orange.copy(alpha = .18f), Ocean.Card)))
                                .border(1.dp, Ocean.Orange.copy(alpha = .55f),
                                    RoundedCornerShape(32.dp))
                                .padding(horizontal = 24.dp, vertical = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                LogoImage(84)
                                Spacer(Modifier.height(16.dp))
                                T("Congratulations! 🎉", 30, Ocean.Text, true)
                                Spacer(Modifier.height(8.dp))
                                T("${finished} min added.", 17, Ocean.Aqua, true)
                                if (finishedStudy > 0) {
                                    Spacer(Modifier.height(4.dp))
                                    T("Study: $finishedStudy min saved", 15, Ocean.Aqua)
                                }
                                Spacer(Modifier.height(4.dp))
                                T("Streak: ${Prefs.streak(this@BlockActivity)} " +
                                    (if (Prefs.streak(this@BlockActivity) == 1) "day" else "days"),
                                    15, Ocean.Muted)
                            }
                            Spacer(Modifier.weight(1f))
                            PrimaryBtn("Exit", Modifier.fillMaxWidth()) { exitToMain() }
                            Spacer(Modifier.height(8.dp))
                        }
                    } else if (blockReason.value == "reels" || blockReason.value == "website") {
                        // Content block: no timer, no locked-until, no
                        // progress — just what was blocked, beautifully.
                        val isReels = blockReason.value == "reels"
                        Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                LogoImage(42)
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    T("BlockOn", 18, Ocean.Text, true)
                                    T("Focus mode on", 14, Ocean.Orange, true)
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp))
                                .background(Brush.verticalGradient(
                                    listOf(Ocean.Orange.copy(alpha = .18f), Ocean.Card, Ocean.Bg)))
                                .border(1.dp, Ocean.Orange.copy(alpha = .5f),
                                    RoundedCornerShape(32.dp))
                                .padding(horizontal = 24.dp, vertical = 30.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(104.dp).clip(CircleShape)
                                    .background(Ocean.Orange.copy(alpha = .14f))
                                    .border(1.dp, Ocean.Orange.copy(alpha = .45f), CircleShape),
                                    contentAlignment = Alignment.Center) {
                                    LogoImage(72)
                                }
                                Spacer(Modifier.height(18.dp))
                                Box(Modifier.clip(RoundedCornerShape(999.dp))
                                    .background(Ocean.Orange.copy(alpha = .16f))
                                    .border(1.dp, Ocean.Orange.copy(alpha = .55f),
                                        RoundedCornerShape(999.dp))
                                    .padding(horizontal = 14.dp, vertical = 5.dp)) {
                                    T(if (isReels) "Reels / Shorts" else "Website",
                                        14, Ocean.Orange, true)
                                }
                                Spacer(Modifier.height(14.dp))
                                T(if (isReels) "Reels blocked for focus" else "Website blocked",
                                    29, Ocean.Text, true)
                                Spacer(Modifier.height(8.dp))
                                T(if (isReels) "Stay focused" else blockKey.value,
                                    16, Ocean.Orange, true)
                            }
                            Spacer(Modifier.weight(1f))
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                BagCard(launch = true, slot = 50)
                            }
                        }
                    } else {
                        Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                LogoImage(42)
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    T("BlockOn", 18, Ocean.Text, true)
                                    T(if (onBreak) "Break time" else "Focus mode on",
                                        14, Ocean.Orange, true)
                                }
                                Spacer(Modifier.weight(1f))
                                if (initialPomodoro && end > 0) Box(
                                    Modifier.clip(RoundedCornerShape(999.dp)).background(Ocean.Card)
                                        .border(1.dp, Ocean.Orange.copy(alpha = .5f),
                                            RoundedCornerShape(999.dp))
                                        .padding(horizontal = 12.dp, vertical = 6.dp)) {
                                    T("Cycle ${Prefs.getInt(this@BlockActivity, "pomoCycle", 1)} of " +
                                        "${Prefs.getInt(this@BlockActivity, "pomoCycles", 4)}",
                                        13, Ocean.Orange, true)
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp))
                                .background(Brush.verticalGradient(
                                    listOf(Ocean.Orange.copy(alpha = .16f), Ocean.Card, Ocean.Bg)))
                                .border(1.dp, Ocean.Orange.copy(alpha = .45f),
                                    RoundedCornerShape(32.dp))
                                .padding(horizontal = 22.dp, vertical = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally) {
                                LogoImage(68)
                                Spacer(Modifier.height(10.dp))
                                Box(Modifier.clip(RoundedCornerShape(999.dp))
                                    .background(Ocean.Orange.copy(alpha = .16f))
                                    .border(1.dp, Ocean.Orange.copy(alpha = .55f),
                                        RoundedCornerShape(999.dp))
                                    .padding(horizontal = 14.dp, vertical = 5.dp)) {
                                    T(if (onBreak) "Break · apps open" else "Focus mode on",
                                        14, Ocean.Orange, true)
                                }
                                Spacer(Modifier.height(14.dp))
                                val sec = leftMs / 1000
                                T(String.format(java.util.Locale.US, "%02d:%02d:%02d",
                                    sec / 3600, sec / 60 % 60, sec % 60), 64, Ocean.Text, true)
                                Spacer(Modifier.height(6.dp))
                                T(if (end > now) "Locked until ${clock(end)}" else "Stay focused",
                                    16, Ocean.Orange, true)
                                Spacer(Modifier.height(18.dp))
                                Box(Modifier.fillMaxWidth().height(9.dp)
                                    .clip(RoundedCornerShape(99.dp)).background(Ocean.Bg)) {
                                    Box(Modifier.fillMaxWidth(frac).fillMaxHeight()
                                        .clip(RoundedCornerShape(99.dp))
                                        .background(Brush.horizontalGradient(
                                            listOf(Color(0xFFFFB36E), Ocean.Orange))))
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                BagCard(launch = true, slot = 50)
                            }
                        }
                    }
                }
            }
        }
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        startActivity(Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }
}

class PauseActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = intent.getStringExtra("pkg") ?: ""
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Ocean.Orange, background = Ocean.Bg)) {
                var secondsLeft by remember { mutableStateOf(5) }
                LaunchedEffect(Unit) { while (secondsLeft > 0) { delay(1000); secondsLeft-- } }
                val scale by rememberInfiniteTransition(label = "breath").animateFloat(0.85f, 1.15f,
                    infiniteRepeatable(tween(2500), RepeatMode.Reverse), label = "b")
                OceanBg {
                    Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        ShieldBadge()
                        Spacer(Modifier.height(20.dp))
                        T("Take a breath", 28, Ocean.Text, true)
                        Spacer(Modifier.height(6.dp))
                        T("Opening ${Apps.label(this@PauseActivity, pkg)} in $secondsLeft…", 16, Ocean.Muted)
                        Spacer(Modifier.height(24.dp))
                        Box(Modifier.size(130.dp).scale(scale).clip(CircleShape)
                            .background(Ocean.Orange.copy(alpha = .22f))
                            .border(2.dp, Ocean.Orange, CircleShape),
                            contentAlignment = Alignment.Center) { T("$secondsLeft", 40, Ocean.Orange, true) }
                        Spacer(Modifier.height(28.dp))
                        if (secondsLeft <= 0) {
                            PrimaryBtn("Close", Modifier.fillMaxWidth()) {
                                Prefs.setLong(this@PauseActivity, "pauseCooldown_$pkg", System.currentTimeMillis() + 60000)
                                startActivity(Intent(this@PauseActivity, MainActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                                finish()
                            }
                            Spacer(Modifier.height(12.dp))
                            GhostBtn("Open anyway", color = Ocean.Orange) {
                                Prefs.setLong(this@PauseActivity, "pauseCooldown_$pkg", System.currentTimeMillis() + 5 * 60000)
                                packageManager.getLaunchIntentForPackage(pkg)?.let { startActivity(it) }
                                finish()
                            }
                        }
                    }
                }
            }
        }
    }
}
