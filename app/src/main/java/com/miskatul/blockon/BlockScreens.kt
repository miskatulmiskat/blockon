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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import com.miskatul.blockon.ui.*
import kotlinx.coroutines.delay

@Composable fun ShieldBadge() {
    Box(contentAlignment = Alignment.Center) {
        LogoImage(150)
        Box(Modifier.align(Alignment.BottomEnd).size(52.dp).clip(CircleShape)
            .background(Ocean.Card).border(2.dp, Ocean.Aqua, CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Shield, "Strict shield", tint = Ocean.Aqua, modifier = Modifier.size(30.dp))
        }
    }
}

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
                        ShieldBadge()
                        Spacer(Modifier.height(22.dp))
                        val left = ((Prefs.sessionEnd(this@BlockActivity) - System.currentTimeMillis()) / 60000).toInt().coerceAtLeast(0)
                        val (title, sub) = when (reason) {
                            "limit" -> "Limit reached" to "${Apps.label(this@BlockActivity, key)} resets at midnight. Strict limit is on."
                            "reels" -> "Short videos are off" to "Reels / Shorts are Strict-blocked by Shield."
                            "website" -> "Website blocked" to "$key is on your Strict blocked list."
                            "routine" -> "Routine time" to "This app is Strict-blocked during your routine."
                            else -> "Strict dive running" to "$left min left. Strict mode is always on — back to focus."
                        }
                        T(title, 30, Ocean.Text, true)
                        Spacer(Modifier.height(6.dp))
                        T(sub, 16, Ocean.Muted)
                        if (reason == "limit") {
                            Spacer(Modifier.height(20.dp))
                            val limit = Prefs.limits(this@BlockActivity)[key] ?: 0
                            val used = (Apps.usageTodayMs(this@BlockActivity, key) / 60000).toInt()
                            val frac = if (limit > 0) (used.toFloat() / limit).coerceIn(0f, 1f) else 1f
                            T("Used ${fmtMin(used)} of ${fmtMin(limit)} today · opens ${Prefs.opensToday(this@BlockActivity, key)}${Prefs.openLimits(this@BlockActivity)[key]?.let { "/$it" } ?: ""}",
                                14, Ocean.Muted)
                            Spacer(Modifier.height(8.dp))
                            Box(Modifier.fillMaxWidth().height(12.dp).clip(RoundedCornerShape(99.dp)).background(Ocean.Card)) {
                                Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(99.dp))
                                    .background(Brush.horizontalGradient(listOf(Ocean.Danger, Ocean.Orange))))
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
                        ShieldBadge()
                        Spacer(Modifier.height(20.dp))
                        T("Take a breath", 28, Ocean.Text, true)
                        Spacer(Modifier.height(6.dp))
                        T("Opening ${Apps.label(this@PauseActivity, pkg)} in $secondsLeft…", 16, Ocean.Muted)
                        Spacer(Modifier.height(24.dp))
                        Box(Modifier.size(130.dp).scale(scale).clip(CircleShape).background(Ocean.Aqua.copy(alpha = .25f))
                            .border(2.dp, Ocean.Aqua, CircleShape),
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
