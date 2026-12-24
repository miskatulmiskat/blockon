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
 * The one and only block surface: the default Session page.
 * Whatever the block reason (session, routine, limit, reels, website)
 * the same Session design is shown — logo + "Focus mode on", the big
 * session countdown, locked-until, progress, and the Bag pinned to the
 * bottom. There is no separate block page and no "Back to focus" page;
 * Back returns to the Session page in MainActivity.
 */
class BlockActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The reason/key extras are accepted for compatibility with the
        // blocking service but never change what is shown.
        @Suppress("UNUSED_VARIABLE") val reason = intent.getStringExtra("reason") ?: "session"
        @Suppress("UNUSED_VARIABLE") val key = intent.getStringExtra("key") ?: ""
        Prefs.reconcileSession(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Ocean.Orange, background = Ocean.Bg)) {
                var now by remember { mutableStateOf(System.currentTimeMillis()) }
                LaunchedEffect(Unit) {
                    while (true) {
                        delay(500)
                        Prefs.reconcileSession(this@BlockActivity)
                        now = System.currentTimeMillis()
                    }
                }
                val end = Prefs.sessionEnd(this@BlockActivity)
                val planned = Prefs.getInt(this@BlockActivity, "sessionMinutes", 25)
                val start = Prefs.getLong(this@BlockActivity, "sessionStartMs")
                val leftMs = (end - now).coerceAtLeast(0)
                val frac = if (planned > 0 && start > 0 && end > 0)
                    ((now - start).toFloat() / (planned * 60000f)).coerceIn(0f, 1f) else 0f
                OceanBg {
                    Column(Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        // Header: logo + Focus mode on
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            LogoImage(42)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                T("BlockOn", 18, Ocean.Text, true)
                                T("Focus mode on", 14, Ocean.Orange, true)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        // Logo fills the middle gap above the countdown
                        LogoImage(112)
                        Spacer(Modifier.height(20.dp))
                        T("Focus mode on", 20, Ocean.Orange, true)
                        Spacer(Modifier.height(10.dp))
                        val sec = leftMs / 1000
                        T(String.format(java.util.Locale.US, "%02d:%02d:%02d",
                            sec / 3600, sec / 60 % 60, sec % 60), 72, Ocean.Text, true)
                        Spacer(Modifier.height(8.dp))
                        T(if (end > now) "Locked until ${clock(end)}" else "Stay focused",
                            17, Ocean.Muted, true)
                        Spacer(Modifier.height(20.dp))
                        Box(Modifier.fillMaxWidth().height(8.dp)
                            .clip(RoundedCornerShape(99.dp)).background(Ocean.Card)) {
                            Box(Modifier.fillMaxWidth(frac).fillMaxHeight()
                                .clip(RoundedCornerShape(99.dp))
                                .background(Brush.horizontalGradient(
                                    listOf(Color(0xFFFFB36E), Ocean.Orange))))
                        }
                        Spacer(Modifier.weight(1f))
                        // Bag pinned to the bottom, centred full width
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            BagCard(launch = true, slot = 50)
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
