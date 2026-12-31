package com.miskatul.blockon

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Nightlight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miskatul.blockon.ui.Ocean
import kotlinx.coroutines.delay
import java.util.Calendar

/**
 * Namaz lock: five daily prayers, Bangladesh default times, every
 * time individually editable (jamaat differs per mosque). At the
 * set time the whole phone locks until "নামাজ পড়েছি" is confirmed
 * (hold), or the max window passes. Offline, no INTERNET.
 */
object Prayer {
    val NAMES = listOf("Fajr", "Dhuhr", "Asr", "Maghrib", "Isha")
    // Bangladesh jamaat-ish defaults, user edits each one.
    private val DEFAULTS = listOf(5 * 60 + 15, 13 * 60 + 30, 16 * 60 + 30,
        18 * 60 + 5, 20 * 60)
    fun on(c: Context) = Prefs.getBool(c, "prayerOn")
    fun setOn(c: Context, v: Boolean) {
        Prefs.setBool(c, "prayerOn", v); scheduleAll(c)
    }
    fun prayerOn(c: Context, i: Int) =
        Prefs.getBool(c, "prayerOn$i", true)
    fun setPrayerOn(c: Context, i: Int, v: Boolean) {
        Prefs.setBool(c, "prayerOn$i", v); scheduleAll(c)
    }
    fun timeMin(c: Context, i: Int): Int {
        // Friday Dhuhr becomes Jumuah (own editable time).
        val fri = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY
        if (i == 1 && fri) return Prefs.getInt(c, "prayerMinJumuah", 13 * 60 + 30)
            .coerceIn(0, 1439)
        return Prefs.getInt(c, "prayerMin$i", DEFAULTS[i]).coerceIn(0, 1439)
    }
    fun setTimeMin(c: Context, i: Int, min: Int) {
        val fri = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY
        if (i == 1 && fri) Prefs.setInt(c, "prayerMinJumuah", min)
        else Prefs.setInt(c, "prayerMin$i", min)
        scheduleAll(c)
    }
    fun nameToday(i: Int): String {
        val fri = Calendar.getInstance().get(Calendar.DAY_OF_WEEK) == Calendar.FRIDAY
        return if (i == 1 && fri) "Jumuah" else NAMES[i]
    }
    /** Lock window: from prayer time, max 45 minutes. */
    fun lockEnd(c: Context) = Prefs.getLong(c, "prayerLockEnd")
    fun locked(c: Context): Boolean {
        if (!on(c)) return false
        val now = System.currentTimeMillis()
        if (now < Prefs.getLong(c, "prayerSnoozeUntil")) return false
        if (now >= lockEnd(c)) {
            // Auto-release (sunrise/next-prayer window passed):
            // missed recorded, phone never trapped all day.
            val k = Prefs.getStr(c, "prayerLockKey")
            if (k.isNotBlank() && Prefs.getStr(c, "prayerDoneKey") != k)
                Prefs.setStr(c, "prayerMissedKey", k)
            return false
        }
        return Prefs.getStr(c, "prayerDoneKey") !=
            Prefs.getStr(c, "prayerLockKey")
    }
    fun snoozesLeft(c: Context) =
        (3 - Prefs.getInt(c, "prayerSnoozeCount")).coerceIn(0, 3)
    fun snooze(c: Context): Boolean {
        if (snoozesLeft(c) <= 0) return false
        Prefs.setInt(c, "prayerSnoozeCount",
            Prefs.getInt(c, "prayerSnoozeCount") + 1)
        Prefs.setLong(c, "prayerSnoozeUntil",
            System.currentTimeMillis() + 5 * 60000L)
        // Extend lock window so it re-locks after snooze.
        if (lockEnd(c) < System.currentTimeMillis() + 6 * 60000L)
            Prefs.setLong(c, "prayerLockEnd",
                System.currentTimeMillis() + 20 * 60000L)
        val am = c.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(c, 9210,
            Intent(c, PrayerReceiver::class.java)
                .setAction("com.miskatul.blockon.PRAYER_SNOOZE")
                .putExtra("idx", -1),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            am?.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,
                System.currentTimeMillis() + 5 * 60000L, pi)
        } catch (_: Exception) {}
        return true
    }
    fun currentName(c: Context) =
        Prefs.getStr(c, "prayerLockName").ifBlank { "Namaz" }

    fun next(c: Context): Pair<Int, Long>? {
        if (!on(c)) return null
        val now = System.currentTimeMillis()
        var best: Pair<Int, Long>? = null
        for (d in 0..1) for (i in 0..4) {
            if (!prayerOn(c, i)) continue
            val cal = Calendar.getInstance().apply {
                add(Calendar.DAY_OF_YEAR, d)
                set(Calendar.HOUR_OF_DAY, timeMin(c, i) / 60)
                set(Calendar.MINUTE, timeMin(c, i) % 60)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val t = cal.timeInMillis
            if (t > now && (best == null || t < best.second)) best = i to t
        }
        return best
    }

    fun scheduleAll(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        for (i in 0..4) {
            val pi = PendingIntent.getBroadcast(c, 9200 + i,
                Intent(c, PrayerReceiver::class.java)
                    .setAction("com.miskatul.blockon.PRAYER$i")
                    .putExtra("idx", i),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            if (!on(c) || !prayerOn(c, i)) { try { am.cancel(pi) } catch (_: Exception) {}; continue }
            val now = System.currentTimeMillis()
            var t = 0L
            for (d in 0..1) {
                val cal = Calendar.getInstance().apply {
                    add(Calendar.DAY_OF_YEAR, d)
                    set(Calendar.HOUR_OF_DAY, timeMin(c, i) / 60)
                    set(Calendar.MINUTE, timeMin(c, i) % 60)
                    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                }
                if (cal.timeInMillis > now) { t = cal.timeInMillis; break }
            }
            if (t <= 0) continue
            try {
                if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms())
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi)
                else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi)
            } catch (_: Exception) {
                try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi) }
                catch (_: Exception) {}
            }
        }
    }

    fun fire(c: Context, i: Int) {
        if (!on(c) || !prayerOn(c, i)) { scheduleAll(c); return }
        val key = Prefs.dayKey(System.currentTimeMillis()) + "-$i"
        Prefs.setStr(c, "prayerLockKey", key)
        Prefs.setInt(c, "prayerSnoozeCount", 0)
        Prefs.setLong(c, "prayerSnoozeUntil", 0)
        Prefs.setStr(c, "prayerLockName", nameToday(i))
        Prefs.setLong(c, "prayerLockEnd",
            System.currentTimeMillis() + 45 * 60000L)
        Notify.show(c, 9209, "Prayer time", nameToday(i), high = true)
        showLock(c)
        scheduleAll(c)
    }
    fun showLock(c: Context) {
        try {
            c.startActivity(Intent(c, PrayerLockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (_: Exception) {}
    }
    fun confirmDone(c: Context) {
        Prefs.setStr(c, "prayerDoneKey", Prefs.getStr(c, "prayerLockKey"))
        Prefs.setLong(c, "prayerLockEnd", 0)
        val day = Prefs.dayKey(System.currentTimeMillis())
        if (Prefs.getStr(c, "prayerDoneDay") != day) {
            Prefs.setStr(c, "prayerDoneDay", day)
            Prefs.setInt(c, "prayerDoneCount", 0)
        }
        Prefs.setInt(c, "prayerDoneCount",
            Prefs.getInt(c, "prayerDoneCount") + 1)
        val o = try { org.json.JSONObject(
            Prefs.getStr(c, "prayerDoneJson", "{}")) }
            catch (_: Exception) { org.json.JSONObject() }
        o.put(day, o.optInt(day) + 1)
        val keys = o.keys().asSequence().sorted().toList()
        if (keys.size > 400) keys.dropLast(400).forEach { o.remove(it) }
        Prefs.setStr(c, "prayerDoneJson", o.toString())
    }
    fun doneOn(c: Context, dayKey: String): Int =
        if (dayKey == Prefs.dayKey(System.currentTimeMillis())) doneToday(c)
        else try { org.json.JSONObject(
            Prefs.getStr(c, "prayerDoneJson", "{}")).optInt(dayKey) }
            catch (_: Exception) { 0 }
    fun weekKey(): String {
        val cal = Calendar.getInstance()
        cal.firstDayOfWeek = Calendar.MONDAY
        return "${cal.get(Calendar.YEAR)}-W${cal.get(Calendar.WEEK_OF_YEAR)}"
    }
    fun keysLeft(c: Context): Int = Prefs.unifiedKeysLeft(c)
    fun useKey(c: Context): Boolean {
        if (!Prefs.useUnifiedKey(c)) return false
        // Missed prayer recorded; this lock only is bypassed,
        // next prayer locks again on schedule.
        Prefs.setStr(c, "prayerMissedKey", Prefs.getStr(c, "prayerLockKey"))
        Prefs.setStr(c, "prayerDoneKey", Prefs.getStr(c, "prayerLockKey"))
        Prefs.setLong(c, "prayerLockEnd", 0)
        return true
    }
    fun doneToday(c: Context): Int =
        if (Prefs.getStr(c, "prayerDoneDay") ==
            Prefs.dayKey(System.currentTimeMillis()))
            Prefs.getInt(c, "prayerDoneCount") else 0
}

class PrayerReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val idx = intent.getIntExtra("idx", 0)
        if (idx < 0) { if (Prayer.locked(c)) Prayer.showLock(c) }
        else Prayer.fire(c, idx)
    }
}

// Motivational lines: Bengali + English, source in English.
private val VERSES = listOf(
    Triple("নিশ্চয় নামাজ অশ্লীল ও মন্দ কাজ থেকে বিরত রাখে।",
        "Indeed, prayer prevents immorality and wrongdoing.", "Quran 29:45"),
    Triple("তোমরা নামাজ কায়েম করো, যাকাত দাও।",
        "Establish prayer and give zakah.", "Quran 2:43"),
    Triple("নিশ্চয় নামাজ মুমিনদের উপর নির্দিষ্ট সময়ে ফরজ।",
        "Prayer is decreed upon the believers at specified times.", "Quran 4:103"),
    Triple("নামাজ বাদ দিও না বন্ধু — আখিরাতে প্রথম হিসাব নামাজেরই হবে।",
        "Do not miss prayer, friend — it is the first account in the hereafter.", "Tirmidhi"),
    Triple("ইসলামের স্তম্ভ পাঁচটি, তার একটি নামাজ কায়েম করা।",
        "Islam is built on five pillars, one is establishing prayer.", "Bukhari & Muslim"),
    Triple("দুনিয়ার সব কাজ থামতে পারে, নামাজ থামে না।",
        "Every work of this world can wait; prayer does not.", "")
)

class PrayerLockActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Prayer.locked(this)) { finish(); return }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                BackHandler { }
                PrayerLockScreen(onDone = { Prayer.confirmDone(this); finish() }, onExit = { finish() })
            }
        }
    }
    override fun onResume() {
        super.onResume()
        if (!Prayer.locked(this)) finish()
    }
}

@Composable
fun PrayerLockScreen(onDone: () -> Unit, onExit: () -> Unit = onDone) {
    val ctx = LocalContext.current
    val name = remember { Prayer.currentName(ctx) }
    val verse = remember {
        val day = Calendar.getInstance().get(Calendar.DAY_OF_YEAR)
        VERSES[day % VERSES.size]
    }
    val pulse = rememberInfiniteTransition(label = "glow")
    val glow by pulse.animateFloat(0.35f, 0.75f,
        infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing),
            RepeatMode.Reverse), label = "glow")
    var hold by remember { mutableFloatStateOf(0f) }
    var holding by remember { mutableStateOf(false) }
    LaunchedEffect(holding) {
        if (holding) {
            val start = System.currentTimeMillis()
            while (holding) {
                hold = ((System.currentTimeMillis() - start) / 2000f)
                    .coerceIn(0f, 1f)
                if (hold >= 1f) { onDone(); break }
                delay(30)
            }
        } else hold = 0f
    }
    var left by remember { mutableLongStateOf(
        (Prayer.lockEnd(ctx) - System.currentTimeMillis()).coerceAtLeast(0)) }
    LaunchedEffect(Unit) {
        while (true) {
            left = (Prayer.lockEnd(ctx) - System.currentTimeMillis())
                .coerceAtLeast(0)
            if (left <= 0) { onExit(); break }
            delay(1000)
        }
    }
    Box(Modifier.fillMaxSize().background(Ocean.Bg)) {
        Canvas(Modifier.fillMaxSize()) {
            // Soft orange glow + mosque arch motif, calm.
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Ocean.Orange.copy(alpha = glow * 0.35f),
                        Color.Transparent)),
                radius = size.minDimension * 0.55f,
                center = Offset(size.width / 2, size.height * 0.34f))
            val w = size.width * 0.62f
            val x0 = (size.width - w) / 2
            val top = size.height * 0.16f
            val bottom = size.height * 0.62f
            val path = Path().apply {
                moveTo(x0, bottom)
                lineTo(x0, top + w * 0.35f)
                cubicTo(x0, top + w * 0.1f, size.width / 2 - w * 0.12f, top,
                    size.width / 2, top - w * 0.06f)
                cubicTo(size.width / 2 + w * 0.12f, top, x0 + w,
                    top + w * 0.1f, x0 + w, top + w * 0.35f)
                lineTo(x0 + w, bottom)
            }
            drawPath(path, Ocean.Orange.copy(alpha = 0.55f),
                style = Stroke(width = 3f))
            // Crescent
            drawCircle(Ocean.Orange.copy(alpha = 0.9f),
                radius = 26f, center = Offset(size.width / 2, top + 70f))
            drawCircle(Ocean.Bg, radius = 22f,
                center = Offset(size.width / 2 + 12f, top + 62f))
        }
        Column(Modifier.fillMaxSize().padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(150.dp))
            androidx.compose.material3.Text(name, color = Ocean.Text,
                fontSize = 40.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            androidx.compose.material3.Text("It is time to pray",
                color = Ocean.Muted, fontSize = 16.sp)
            Spacer(Modifier.weight(1f))
            androidx.compose.material3.Text(verse.first, color = Ocean.Text,
                fontSize = 17.sp, textAlign = TextAlign.Center,
                lineHeight = 26.sp)
            Spacer(Modifier.height(6.dp))
            androidx.compose.material3.Text(verse.second, color = Ocean.Muted,
                fontSize = 14.sp, textAlign = TextAlign.Center,
                lineHeight = 21.sp)
            if (verse.third.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                androidx.compose.material3.Text(verse.third,
                    color = Ocean.Orange, fontSize = 13.sp)
            }
            Spacer(Modifier.height(36.dp))
            Box(Modifier.fillMaxWidth().height(58.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Ocean.Card)
                .border(1.dp, Ocean.Orange.copy(alpha = 0.6f),
                    RoundedCornerShape(18.dp))
                .pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        holding = true
                        tryAwaitRelease()
                        holding = false
                    })
                }, contentAlignment = Alignment.Center) {
                Box(Modifier.fillMaxHeight()
                    .fillMaxWidth(hold.coerceAtLeast(0.001f))
                    .align(Alignment.CenterStart)
                    .background(Ocean.Orange.copy(alpha = 0.85f)))
                androidx.compose.material3.Text(
                    "Hold — I have prayed",
                    color = Ocean.Text, fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(14.dp))
            val snoozes = Prayer.snoozesLeft(ctx)
            if (snoozes > 0) {
                Box(Modifier.clip(RoundedCornerShape(999.dp))
                    .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                    .clickable { if (Prayer.snooze(ctx)) onExit() }
                    .padding(horizontal = 20.dp, vertical = 10.dp)) {
                    androidx.compose.material3.Text(
                        "Snooze 5 min · $snoozes",
                        color = Ocean.Muted, fontSize = 14.sp)
                }
                Spacer(Modifier.height(12.dp))
            }
            androidx.compose.material3.Text(
                "%d:%02d".format(left / 60000, (left / 1000) % 60),
                color = Ocean.Muted, fontSize = 13.sp)
            Spacer(Modifier.height(10.dp))
        }
        val keys = Prayer.keysLeft(ctx)
        if (keys > 0) {
            var keyHold by remember { mutableStateOf(false) }
            LaunchedEffect(keyHold) {
                if (keyHold) { delay(3000); if (keyHold && Prayer.useKey(ctx)) onExit() }
            }
            Box(Modifier.align(Alignment.TopEnd).padding(20.dp)
                .clip(RoundedCornerShape(999.dp)).background(Ocean.Card)
                .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                .pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        keyHold = true; tryAwaitRelease(); keyHold = false
                    })
                }.padding(horizontal = 14.dp, vertical = 8.dp)) {
                androidx.compose.material3.Text("🔑 $keys",
                    color = Ocean.Muted, fontSize = 13.sp)
            }
        }
    }
}

/** Namaz pill + sheet, pinned at Task top with Shower/Water. */
@Composable
fun PrayerPill() {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var showSheet by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { while (true) { delay(30000); tick++ } }
    val next = remember(tick, showSheet) { Prayer.next(ctx) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
        .background(Ocean.Card)
        .border(1.dp, Ocean.Border, RoundedCornerShape(16.dp))
        .clickable { showSheet = true }
        .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(CircleShape)
            .background(Ocean.Orange.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Nightlight, null, tint = Ocean.Orange,
                modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            androidx.compose.material3.Text(
                if (Prayer.on(ctx) && next != null)
                    "Namaz · ${Prayer.nameToday(next.first)} " +
                        fmtClock(Prayer.timeMin(ctx, next.first))
                else "Namaz",
                color = Ocean.Text, fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold)
            if (Prayer.on(ctx))
                androidx.compose.material3.Text(
                    "Today ${Prayer.doneToday(ctx)} of 5 · 🔑 ${Prayer.keysLeft(ctx)}",
                    color = Ocean.Muted, fontSize = 12.sp)
        }
        Switch(checked = Prayer.on(ctx),
            onCheckedChange = { Prayer.setOn(ctx, it); tick++ },
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Ocean.Orange))
    }
    if (showSheet) PrayerSheet { showSheet = false; tick++ }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PrayerSheet(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    var editIdx by remember { mutableIntStateOf(-1) }
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = onClose,
        containerColor = Ocean.Card) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)) {
            androidx.compose.material3.Text("Namaz lock",
                color = Ocean.Text, fontSize = 18.sp,
                fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            androidx.compose.material3.Text(
                "Phone locks at prayer time, unlocks when you confirm",
                color = Ocean.Muted, fontSize = 13.sp)
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                androidx.compose.material3.Text("Namaz lock",
                    color = Ocean.Text, fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f))
                Switch(checked = Prayer.on(ctx),
                    onCheckedChange = { Prayer.setOn(ctx, it); tick++ },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Ocean.Orange))
            }
            Spacer(Modifier.height(10.dp))
            Box(Modifier.clip(RoundedCornerShape(999.dp))
                .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                .clickable {
                    Prefs.setStr(ctx, "prayerLockKey", "test")
                    Prefs.setStr(ctx, "prayerLockName", "Test")
                    Prefs.setLong(ctx, "prayerLockEnd",
                        System.currentTimeMillis() + 10000L)
                    Prayer.showLock(ctx)
                }.padding(horizontal = 16.dp, vertical = 8.dp)) {
                androidx.compose.material3.Text("Test lock · 10s",
                    color = Ocean.Muted, fontSize = 13.sp)
            }
            Spacer(Modifier.height(10.dp))
            for (i in 0..4) {
                Row(Modifier.fillMaxWidth()
                    .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        androidx.compose.material3.Text(
                            Prayer.nameToday(i),
                            color = Ocean.Text, fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold)
                    }
                    Box(Modifier.clip(RoundedCornerShape(12.dp))
                        .background(Ocean.Bg)
                        .border(1.dp, Ocean.Border, RoundedCornerShape(12.dp))
                        .clickable { editIdx = i }
                        .padding(horizontal = 14.dp, vertical = 8.dp)) {
                        androidx.compose.material3.Text(
                            fmtClock(Prayer.timeMin(ctx, i)),
                            color = Ocean.Orange, fontSize = 15.sp,
                            fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(10.dp))
                    Switch(checked = Prayer.prayerOn(ctx, i),
                        onCheckedChange = {
                            Prayer.setPrayerOn(ctx, i, it); tick++ },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Ocean.Orange))
                }
            }
        }
    }
    if (editIdx >= 0) {
        ClockTimePickerSheet(
            title = Prayer.nameToday(editIdx),
            initialMin = Prayer.timeMin(ctx, editIdx),
            onDismiss = { editIdx = -1 },
            onSave = { min ->
                Prayer.setTimeMin(ctx, editIdx, min)
                editIdx = -1; tick++
            })
    }
}

fun fmtClock(min: Int): String {
    val h24 = min / 60; val m = min % 60
    val ap = if (h24 < 12) "AM" else "PM"
    var h = h24 % 12; if (h == 0) h = 12
    return "%d:%02d %s".format(h, m, ap)
}
