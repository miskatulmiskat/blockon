package com.miskatul.blockon

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PowerManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.miskatul.blockon.ui.Ocean

/**
 * Smart Break: after continuous phone use (30/45/60 min) a calm
 * card appears — Take a break / Start focus / 10 more min
 * (max 2/day) / I'm studying (1h pause, max 3/day). Bag apps,
 * calls and study sessions never count. UI English; motivational
 * lines Bengali + English. Offline, no INTERNET.
 */
object SmartBreak {
    fun on(c: Context) = Prefs.getBool(c, "smartBreakOn")
    fun minutes(c: Context) = Prefs.getInt(c, "smartBreakMin", 60)
        .let { if (it in listOf(30, 45, 60)) it else 60 }
    fun setOn(c: Context, v: Boolean) {
        Prefs.setBool(c, "smartBreakOn", v); reset(c)
    }
    fun setMinutes(c: Context, m: Int) {
        Prefs.setInt(c, "smartBreakMin", m); reset(c)
    }
    fun reset(c: Context) {
        Prefs.setLong(c, "sbAccumMs", 0); Prefs.setLong(c, "sbLastTickMs", 0)
        Prefs.setLong(c, "sbShowingMs", 0)
        Prefs.setLong(c, "sbRestUntilMs", 0); Prefs.setLong(c, "sbOffSinceMs", 0)
    }
    /** Rest rule: after Take a break the phone stays blocked
     *  until 30 continuous screen-off minutes are done. */
    fun restActive(c: Context) = Prefs.getLong(c, "sbRestUntilMs") > 0
    fun restOffLeftMs(c: Context): Long {
        val off = Prefs.getLong(c, "sbOffSinceMs")
        val done = if (off > 0) System.currentTimeMillis() - off else 0
        return (30 * 60000L - done).coerceAtLeast(0)
    }
    fun shownOn(c: Context, dayKey: String): Int = try {
        org.json.JSONObject(Prefs.getStr(c, "sbShownJson", "{}"))
            .optInt(dayKey)
    } catch (_: Exception) { 0 }
    private fun dayCount(c: Context, key: String): Int =
        if (Prefs.getStr(c, key + "Day") == Prefs.dayKey(System.currentTimeMillis()))
            Prefs.getInt(c, key) else 0
    private fun bumpDay(c: Context, key: String) {
        Prefs.setStr(c, key + "Day", Prefs.dayKey(System.currentTimeMillis()))
        Prefs.setInt(c, key, dayCount(c, key) + 1)
    }
    fun shownToday(c: Context) = dayCount(c, "sbShown")
    fun moreLeft(c: Context) = (2 - dayCount(c, "sbMore")).coerceAtLeast(0)
    fun studyLeft(c: Context) = (3 - dayCount(c, "sbStudy")).coerceAtLeast(0)

    fun useMore(c: Context): Boolean {
        if (moreLeft(c) <= 0) return false
        Prefs.setLong(c, "sbRestUntilMs", 0)
        bumpDay(c, "sbMore")
        // Reappear after exactly 10 more counted minutes.
        Prefs.setLong(c, "sbAccumMs",
            (minutes(c) - 10).coerceAtLeast(0) * 60000L)
        Prefs.setLong(c, "sbShowingMs", 0)
        Prefs.setLong(c, "sbLastTickMs", System.currentTimeMillis())
        return true
    }
    fun useStudying(c: Context): Boolean {
        if (studyLeft(c) <= 0) return false
        bumpDay(c, "sbStudy")
        Prefs.setLong(c, "sbPauseUntilMs",
            System.currentTimeMillis() + 60 * 60000L)
        reset(c); return true
    }
    fun takeBreak(c: Context) {
        reset(c)
        Prefs.setLong(c, "sbRestUntilMs",
            System.currentTimeMillis() + 30 * 60000L)
    }
    fun clearRest(c: Context) {
        Prefs.setLong(c, "sbRestUntilMs", 0)
        Prefs.setLong(c, "sbOffSinceMs", 0)
        Prefs.setLong(c, "sbAccumMs", 0)
    }

    /** Called from the accessibility watchdog. Throttled to 5s. */
    fun tick(c: Context, fg: String) {
        if (!on(c)) return
        val now = System.currentTimeMillis()
        val last = Prefs.getLong(c, "sbLastTickMs")
        if (now - last < 5000) return
        Prefs.setLong(c, "sbLastTickMs", now)
        val pm = c.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (pm?.isInteractive == false) {
            if (restActive(c)) {
                if (Prefs.getLong(c, "sbOffSinceMs") == 0L)
                    Prefs.setLong(c, "sbOffSinceMs", now)
            } else reset(c)
            return
        }
        // Back on screen: 30+ min off completes the rest.
        val offSince = Prefs.getLong(c, "sbOffSinceMs")
        if (offSince > 0) {
            if (now - offSince >= 30 * 60000L) clearRest(c)
            else Prefs.setLong(c, "sbOffSinceMs", 0)
        }
        // Long gap = screen was off / service dead: not continuous.
        if (last == 0L || now - last > 90000) {
            if (restActive(c) && last > 0 && now - last >= 30 * 60000L)
                clearRest(c)
            Prefs.setLong(c, "sbAccumMs", 0); return
        }
        if (now < Prefs.getLong(c, "sbPauseUntilMs")) return
        // Tracked foreground can be stale; usage stats decide.
        val fgNow = Apps.foregroundByUsage(c).ifEmpty { fg }
        val showing = Prefs.getLong(c, "sbShowingMs")
        if (showing > 0 && now - showing < 5 * 60000L) return
        if (showing > 0) Prefs.setLong(c, "sbShowingMs", 0) // stale
        val exempt = fgNow.isEmpty() || fgNow == c.packageName ||
            Apps.isLauncher(c, fgNow) || Apps.isKeyboard(c, fgNow) ||
            fgNow.startsWith("com.android.systemui") ||
            Apps.isBagExempt(c, fgNow) || CallGuard.isCallScreen(c, fgNow) ||
            Prefs.sessionBlockingNow(c) || Prefs.studyFocusBlocking(c) ||
            Prefs.sleepLocked(c) || Prefs.taskLockActive(c) ||
            Prefs.showerLockActive(c) || Prefs.urgeLockActive(c) ||
            Prayer.locked(c)
        if (exempt) return // timer pauses, does not count
        if (restActive(c)) {
            // Rest not done: stay blocked, re-show the rest card.
            if (showing == 0L || now - showing > 15000) {
                Prefs.setLong(c, "sbShowingMs", now)
                try { c.startActivity(Intent(c,
                    SmartBreakActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP))
                } catch (_: Exception) {}
            }
            return
        }
        val accum = Prefs.getLong(c, "sbAccumMs") + (now - last)
        Prefs.setLong(c, "sbAccumMs", accum)
        if (accum >= minutes(c) * 60000L) {
            Prefs.setLong(c, "sbShowingMs", now)
            bumpDay(c, "sbShown")
            val day = Prefs.dayKey(now)
            val o = try { org.json.JSONObject(
                Prefs.getStr(c, "sbShownJson", "{}")) }
                catch (_: Exception) { org.json.JSONObject() }
            o.put(day, o.optInt(day) + 1)
            Prefs.setStr(c, "sbShownJson", o.toString())
            try {
                c.startActivity(Intent(c, SmartBreakActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP))
            } catch (_: Exception) { Prefs.setLong(c, "sbShowingMs", 0) }
        }
    }

    val lines = listOf(
        "এক ঘণ্টা হয়ে গেছে, এবার একটু বিরতি নাও।" to
            "Time flies. Take a short break.",
        "ফোনটা রেখে চোখ দুটোকে বিশ্রাম দাও।" to
            "Put the phone down, rest your eyes.",
        "ছোট বিরতি, বড় মনোযোগ।" to
            "A small break brings big focus.",
        "সময়টা তোমার, ফোনের না।" to
            "Your time is yours, not the phone's.",
        "এবার নিজের কাজে ফিরে যাও, তুমি পারবে।" to
            "Back to your goal — you can do it."
    )
    fun line(c: Context): Pair<String, String> =
        lines[(shownToday(c) + minutes(c)) % lines.size]
}

@Composable
fun SmartBreakCard() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(SmartBreak.on(ctx)) }
    var mins by remember { mutableStateOf(SmartBreak.minutes(ctx)) }
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(CircleShape)
                .background(Ocean.Orange.copy(alpha = .14f)),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.SelfImprovement, "Smart Break",
                    tint = Ocean.Orange, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                T("Smart Break", 16, Ocean.Text, true)
                T(if (on) "Every $mins min · today ${SmartBreak.shownToday(ctx)}"
                  else "Off", 13, Ocean.Muted)
                T("Rest 30 min screen-off", 12, Ocean.Muted)
            }
            Switch(checked = on, onCheckedChange = {
                on = it; SmartBreak.setOn(ctx, it)
            }, colors = SwitchDefaults.colors(
                checkedThumbColor = Ocean.OnOrange,
                checkedTrackColor = Ocean.Orange,
                uncheckedThumbColor = Ocean.Muted,
                uncheckedTrackColor = Ocean.Border),
                modifier = Modifier.semantics {
                    contentDescription = "Smart Break on off" })
        }
        if (on) {
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30, 45, 60).forEach { m ->
                    val sel = mins == m
                    Box(Modifier.weight(1f).height(44.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(if (sel) Ocean.Orange else Ocean.Bg)
                        .border(1.dp, if (sel) Ocean.Orange else Ocean.Border,
                            RoundedCornerShape(14.dp))
                        .clickable { mins = m; SmartBreak.setMinutes(ctx, m) }
                        .semantics { contentDescription = "$m minutes" },
                        contentAlignment = Alignment.Center) {
                        T("$m min", 15,
                            if (sel) Ocean.OnOrange else Ocean.Text, true)
                    }
                }
            }
        }
    }
}

class SmartBreakActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Ocean.Orange, background = Ocean.Bg)) {
                val ctx = this@SmartBreakActivity
                fun goHome() {
                    SmartBreak.takeBreak(ctx)
                    try {
                        startActivity(Intent(Intent.ACTION_MAIN)
                            .addCategory(Intent.CATEGORY_HOME)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    } catch (_: Exception) {}
                    finish()
                }
                BackHandler {
                    if (SmartBreak.restActive(ctx)) {
                        try { startActivity(Intent(Intent.ACTION_MAIN)
                            .addCategory(Intent.CATEGORY_HOME)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Exception) {}
                        finish()
                    } else goHome()
                }
                OceanBg {
                    if (SmartBreak.restActive(ctx)) {
                        var nowMs by remember {
                            mutableStateOf(System.currentTimeMillis()) }
                        LaunchedEffect(Unit) {
                            while (true) {
                                kotlinx.coroutines.delay(1000)
                                nowMs = System.currentTimeMillis()
                                if (!SmartBreak.restActive(ctx)) finish()
                            }
                        }
                        Column(Modifier.fillMaxSize().padding(22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center) {
                            Icon(Icons.Filled.SelfImprovement, null,
                                tint = Ocean.Orange,
                                modifier = Modifier.size(52.dp))
                            Spacer(Modifier.height(18.dp))
                            T("Rest time", 26, Ocean.Text, true)
                            Spacer(Modifier.height(8.dp))
                            androidx.compose.material3.Text(
                                "৩০ মিনিট screen বন্ধ রাখলেই খুলবে।",
                                color = Ocean.Text,
                                textAlign = TextAlign.Center)
                            androidx.compose.material3.Text(
                                "Screen off for 30 minutes to unlock.",
                                color = Ocean.Muted,
                                textAlign = TextAlign.Center)
                            Spacer(Modifier.height(14.dp))
                            val left = SmartBreak.restOffLeftMs(ctx)
                            T("%d:%02d".format(left / 60000,
                                (left % 60000) / 1000), 34, Ocean.Orange, true)
                            if (nowMs < 0) T("", 1)
                            Spacer(Modifier.height(26.dp))
                            GhostBtn("Start focus",
                                Modifier.fillMaxWidth()) {
                                SmartBreak.clearRest(ctx)
                                startActivity(Intent(ctx,
                                    QuickFocusActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                finish()
                            }
                            Spacer(Modifier.height(10.dp))
                            var keysLeft by remember {
                                mutableStateOf(Prefs.unifiedKeysLeft(ctx)) }
                            if (keysLeft > 0) GhostBtn("🔑 $keysLeft",
                                Modifier.fillMaxWidth()) {
                                if (Prefs.useUnifiedKey(ctx)) {
                                    SmartBreak.clearRest(ctx); finish()
                                } else keysLeft = Prefs.unifiedKeysLeft(ctx)
                            }
                        }
                        return@OceanBg
                    }
                    Column(Modifier.fillMaxSize().padding(22.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center) {
                        val pulse = rememberInfiniteTransition(label = "sb")
                        val scale by pulse.animateFloat(1f, 1.08f,
                            infiniteRepeatable(tween(1400,
                                easing = FastOutSlowInEasing),
                                RepeatMode.Reverse), label = "sbs")
                        Box(Modifier.size(84.dp).scale(scale).clip(CircleShape)
                            .background(Ocean.Orange.copy(alpha = .14f))
                            .border(1.dp, Ocean.Orange.copy(alpha = .5f),
                                CircleShape),
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.SelfImprovement, null,
                                tint = Ocean.Orange,
                                modifier = Modifier.size(40.dp))
                        }
                        Spacer(Modifier.height(20.dp))
                        T("Smart Break", 26, Ocean.Text, true)
                        Spacer(Modifier.height(8.dp))
                        val line = SmartBreak.line(ctx)
                        Box(Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center) {
                            androidx.compose.material3.Text(line.first,
                                color = Ocean.Text,
                                textAlign = TextAlign.Center,
                                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
                        }
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center) {
                            androidx.compose.material3.Text(line.second,
                                color = Ocean.Muted,
                                textAlign = TextAlign.Center)
                        }
                        Spacer(Modifier.height(26.dp))
                        PrimaryBtn("Take a break", Modifier.fillMaxWidth()) {
                            goHome()
                        }
                        Spacer(Modifier.height(10.dp))
                        GhostBtn("Start focus", Modifier.fillMaxWidth()) {
                            SmartBreak.takeBreak(ctx)
                            startActivity(Intent(ctx,
                                QuickFocusActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                            finish()
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (SmartBreak.moreLeft(ctx) > 0)
                                GhostBtn("10 more min",
                                    Modifier.weight(1f)) {
                                    if (SmartBreak.useMore(ctx)) finish()
                                }
                            if (SmartBreak.studyLeft(ctx) > 0)
                                GhostBtn("I'm studying",
                                    Modifier.weight(1f)) {
                                    if (SmartBreak.useStudying(ctx)) finish()
                                }
                        }
                    }
                }
            }
        }
    }
}
