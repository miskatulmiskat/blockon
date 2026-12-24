package com.miskatul.blockon

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.dp
import com.miskatul.blockon.ui.*
import kotlinx.coroutines.delay

class BlockActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val reason = intent.getStringExtra("reason") ?: "session"
        val key = intent.getStringExtra("key") ?: ""
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Ocean.Orange, background = Ocean.Bg)) {
                OceanBg {
                    Column(Modifier.fillMaxSize().padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        Misku(Mood.SLEEPING, Modifier.size(170.dp), animate = !Prefs.getBool(this@BlockActivity, "reduceMotion"))
                        val left = ((Prefs.sessionEnd(this@BlockActivity) - System.currentTimeMillis()) / 60000).toInt().coerceAtLeast(0)
                        val (title, sub) = when (reason) {
                            "limit" -> "Limit reached" to "${Apps.label(this@BlockActivity, key)} resets at midnight."
                            "reels" -> "Short videos are off" to "Reels / Shorts are blocked by Shield."
                            "website" -> "Website blocked" to "$key is on your blocked list."
                            "routine" -> "Routine time" to "This app is blocked during your routine."
                            else -> "Shh… diving" to "$left min left. Back to focus."
                        }
                        T(title, 30, Ocean.Text, true)
                        T(sub, 16, Ocean.Muted)
                        if (reason == "limit") {
                            Spacer(Modifier.height(16.dp))
                            val limit = Prefs.limits(this@BlockActivity)[key] ?: 0
                            val used = (Apps.usageTodayMs(this@BlockActivity, key) / 60000).toInt()
                            Box(contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(progress = { if (limit > 0) (used.toFloat() / limit).coerceIn(0f, 1f) else 1f },
                                    modifier = Modifier.size(110.dp), color = Ocean.Danger, trackColor = Ocean.Card)
                                T("$used/$limit", 16, Ocean.Text, true)
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                        PrimaryBtn("Back to focus", Modifier.fillMaxWidth()) {
                            startActivity(Intent(this@BlockActivity, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                            finish()
                        }
                        Spacer(Modifier.height(12.dp))
                        GhostBtn("Go home") {
                            startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            finish()
                        }
                    }
                }
            }
        }
    }
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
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
                        Misku(Mood.HAPPY, Modifier.size(130.dp))
                        T("Take a breath", 28, Ocean.Text, true)
                        T("Opening ${Apps.label(this@PauseActivity, pkg)} in $secondsLeft…", 16, Ocean.Muted)
                        Spacer(Modifier.height(24.dp))
                        Box(Modifier.size(130.dp).scale(scale).clip(CircleShape).background(Ocean.Aqua.copy(alpha = .25f)),
                            contentAlignment = Alignment.Center) { T("$secondsLeft", 40, Ocean.Aqua, true) }
                        Spacer(Modifier.height(28.dp))
                        if (secondsLeft <= 0) {
                            PrimaryBtn("Close", Modifier.fillMaxWidth()) {
                                Prefs.setLong(this@PauseActivity, "pauseCooldown_$pkg", System.currentTimeMillis() + 60000)
                                startActivity(Intent(this@PauseActivity, MainActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
                                finish()
                            }
                            Spacer(Modifier.height(12.dp))
                            GhostBtn("Open anyway") {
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
