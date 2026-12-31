package com.miskatul.blockon

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miskatul.blockon.ui.Ocean
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Habit Shield: quit any habit with a streak timer, own badge
 * levels, an urge lock (5 calm minutes), relapse history and an
 * optional PIN. Idea only — BlockOn theme, icons and words.
 * Offline, no INTERNET.
 */
data class HabitEntry(
    val id: String,
    val name: String,
    val startMs: Long,
    val bestMs: Long = 0,
    val totalMs: Long = 0,
    val relapses: Int = 0,
    val urgesWon: Int = 0,
    val checkIns: Set<String> = emptySet(),
    val history: List<HabitPast> = emptyList(),
    val celebrated: Int = -1,
)
data class HabitPast(val days: Long, val reason: String, val atMs: Long)

object Habit {
    private const val KEY = "habitsJson"
    val BADGE_DAYS = listOf(0, 3, 7, 15, 30, 60, 90)
    val BADGE_NAMES = listOf("Start", "Steady", "Strong", "Focused",
        "Warrior", "Champion", "Legend")
    val BADGE_ICONS: List<ImageVector> = listOf(
        Icons.Filled.Flag, Icons.Filled.DirectionsRun,
        Icons.Filled.Whatshot, Icons.Filled.CenterFocusStrong,
        Icons.Filled.Shield, Icons.Filled.EmojiEvents,
        Icons.Filled.WorkspacePremium)
    // Motivational lines: Bengali + English.
    val LINES = listOf(
        "এই মুহূর্তটা পার হলেই তুমি জিতলে।" to
            "Get through this moment and you have won.",
        "ইচ্ছাটা ৫ মিনিটের, সম্মানটা সারাজীবনের।" to
            "The urge lasts 5 minutes; the honour lasts a lifetime.",
        "তুমি আগেও পেরেছ, এবারও পারবে।" to
            "You have done it before; you can do it again.",
        "শ্বাস নাও। ধীরে। তুমি নিয়ন্ত্রণে আছ।" to
            "Breathe. Slowly. You are in control.",
        "আগামীকালের তুমি আজকের তুমিকে ধন্যবাদ দেবে।" to
            "Tomorrow's you will thank today's you.")

    fun badgeIndex(days: Long): Int =
        BADGE_DAYS.indexOfLast { days >= it }.coerceAtLeast(0)

    @Synchronized fun all(c: Context): List<HabitEntry> {
        val raw = Prefs.getStr(c, KEY, "[]")
        return try {
            val a = JSONArray(raw)
            (0 until a.length()).mapNotNull { i ->
                val o = a.optJSONObject(i) ?: return@mapNotNull null
                val hist = o.optJSONArray("hist") ?: JSONArray()
                val chk = o.optJSONArray("chk") ?: JSONArray()
                HabitEntry(
                    id = o.optString("id").ifEmpty { return@mapNotNull null },
                    name = o.optString("name").ifEmpty { "Habit" },
                    startMs = o.optLong("start", System.currentTimeMillis()),
                    bestMs = o.optLong("best"),
                    totalMs = o.optLong("total"),
                    relapses = o.optInt("rel"),
                    urgesWon = o.optInt("won"),
                    checkIns = (0 until chk.length())
                        .map { chk.optString(it) }.filter { it.isNotEmpty() }.toSet(),
                    history = (0 until hist.length()).mapNotNull { j ->
                        val h = hist.optJSONObject(j) ?: return@mapNotNull null
                        HabitPast(h.optLong("d"), h.optString("r"), h.optLong("at"))
                    },
                    celebrated = o.optInt("cel", -1))
            }
        } catch (e: Exception) {
            Prefs.quarantine(c, KEY, raw); emptyList()
        }
    }

    @Synchronized private fun save(c: Context, list: List<HabitEntry>) {
        val a = JSONArray()
        list.forEach { h ->
            val hist = JSONArray()
            h.history.take(50).forEach { p ->
                hist.put(JSONObject().put("d", p.days).put("r", p.reason)
                    .put("at", p.atMs))
            }
            val chk = JSONArray()
            h.checkIns.sorted().takeLast(400).forEach { chk.put(it) }
            a.put(JSONObject().put("id", h.id).put("name", h.name)
                .put("start", h.startMs).put("best", h.bestMs)
                .put("total", h.totalMs).put("rel", h.relapses)
                .put("won", h.urgesWon).put("chk", chk).put("hist", hist)
                .put("cel", h.celebrated))
        }
        Prefs.setStr(c, KEY, a.toString())
    }

    @Synchronized fun add(c: Context, name: String): HabitEntry {
        val h = HabitEntry(
            id = System.currentTimeMillis().toString(36) +
                (0..9999).random().toString(),
            name = name.trim().take(40).ifEmpty { "Habit" },
            startMs = System.currentTimeMillis())
        save(c, all(c) + h); return h
    }

    @Synchronized fun update(c: Context, h: HabitEntry) =
        save(c, all(c).map { if (it.id == h.id) h else it })

    @Synchronized fun delete(c: Context, id: String) =
        save(c, all(c).filter { it.id != id })

    /** Relapse: record the streak + reason, restart from now. */
    @Synchronized fun relapse(c: Context, id: String, reason: String) {
        val now = System.currentTimeMillis()
        save(c, all(c).map { h ->
            if (h.id != id) h else {
                val ran = (now - h.startMs).coerceAtLeast(0)
                h.copy(startMs = now,
                    bestMs = maxOf(h.bestMs, ran),
                    totalMs = h.totalMs + ran,
                    relapses = h.relapses + 1,
                    celebrated = -1,
                    history = (listOf(HabitPast(ran / 86400000,
                        reason.trim().take(80), now)) + h.history).take(50))
            }
        })
    }

    @Synchronized fun urgeWon(c: Context, id: String) =
        save(c, all(c).map {
            if (it.id == id) it.copy(urgesWon = it.urgesWon + 1) else it })

    @Synchronized fun checkIn(c: Context, id: String) {
        val today = TaskDates.todayKey()
        save(c, all(c).map {
            if (it.id == id) it.copy(checkIns = it.checkIns + today) else it })
    }

    fun daysOf(h: HabitEntry, now: Long = System.currentTimeMillis()): Long =
        ((now - h.startMs).coerceAtLeast(0)) / 86400000
    fun bestDays(h: HabitEntry, now: Long = System.currentTimeMillis()): Long =
        maxOf(h.bestMs, (now - h.startMs).coerceAtLeast(0)) / 86400000
    fun totalDays(h: HabitEntry, now: Long = System.currentTimeMillis()): Long =
        (h.totalMs + (now - h.startMs).coerceAtLeast(0)) / 86400000

    // ---- optional PIN privacy (salted hash, never plain) ----
    fun pinOn(c: Context) = Prefs.getStr(c, "habitPinHash").isNotEmpty()
    private fun hash(pin: String): String =
        MessageDigest.getInstance("SHA-256")
            .digest(("blockon-habit:$pin").toByteArray())
            .joinToString("") { "%02x".format(it) }
    fun setPin(c: Context, pin: String) =
        Prefs.setStr(c, "habitPinHash", if (pin.isEmpty()) "" else hash(pin))
    fun pinOk(c: Context, pin: String) =
        pinOn(c) && Prefs.getStr(c, "habitPinHash") == hash(pin)

    // ---- urge lock ----
    fun startUrge(c: Context, habitId: String) {
        Prefs.setUrgeLock(c, habitId, System.currentTimeMillis() + 5 * 60000L)
        showUrge(c)
    }
    fun showUrge(c: Context) {
        try {
            c.startActivity(Intent(c, HabitUrgeActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION))
        } catch (_: Exception) {}
    }
}

private fun streakLabel(h: HabitEntry, now: Long): String {
    val ms = (now - h.startMs).coerceAtLeast(0)
    val d = ms / 86400000
    val hr = (ms % 86400000) / 3600000
    return if (d > 0) "$d days · ${hr}h" else "${hr}h ${(ms % 3600000) / 60000}m"
}

/** Compact Habit Shield card for the Task tab, beside the report. */
@Composable fun HabitShieldCard() {
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    var open by remember { mutableStateOf(false) }
    OnResumeEffect { tick++ }
    if (tick < 0) T("", 1)
    val habits = Habit.all(ctx)
    val now = System.currentTimeMillis()
    OceanCard(onClick = { open = true }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(CircleShape)
                .background(Ocean.Orange.copy(alpha = .14f)),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Filled.Shield, null, tint = Ocean.Orange,
                    modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                T("Habit Shield", 16, Ocean.Text, true)
                T(when {
                    habits.isEmpty() -> "Quit a habit"
                    habits.size == 1 ->
                        "${habits[0].name} · ${streakLabel(habits[0], now)}"
                    else -> "${habits.size} habits · best " +
                        "${habits.maxOf { Habit.bestDays(it, now) }} days"
                }, 13, Ocean.Muted)
            }
            if (Habit.pinOn(ctx))
                Icon(Icons.Filled.Lock, null, tint = Ocean.Muted,
                    modifier = Modifier.size(16.dp))
            Icon(Icons.Filled.ChevronRight, null, tint = Ocean.Muted,
                modifier = Modifier.size(20.dp))
        }
    }
    if (open) HabitSheet { open = false; tick++ }
}

@Composable private fun HabitSheet(onClose: () -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    var unlocked by remember { mutableStateOf(!Habit.pinOn(ctx)) }
    var pinInput by remember { mutableStateOf("") }
    var adding by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var relapseFor by remember { mutableStateOf<HabitEntry?>(null) }
    var reason by remember { mutableStateOf("") }
    var deleteFor by remember { mutableStateOf<HabitEntry?>(null) }
    var pinSetup by remember { mutableStateOf(false) }
    var celebrate by remember { mutableStateOf<HabitEntry?>(null) }
    if (tick < 0) T("", 1)
    // Live streak clock.
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30000); now = System.currentTimeMillis() } }
    val habits = Habit.all(ctx)
    // Milestone celebration, once per badge.
    LaunchedEffect(habits, now) {
        habits.firstOrNull {
            Habit.badgeIndex(Habit.daysOf(it, now)) > it.celebrated &&
                Habit.daysOf(it, now) >= 3
        }?.let { h ->
            Habit.update(ctx, h.copy(
                celebrated = Habit.badgeIndex(Habit.daysOf(h, now))))
            celebrate = h; tick++
        }
    }
    Sheet("Habit Shield", onClose) {
        if (!unlocked) {
            T("PIN", 15, Ocean.Muted)
            Spacer(Modifier.height(8.dp))
            NumField("PIN", pinInput) {
                pinInput = it.take(8)
                if (Habit.pinOk(ctx, pinInput)) { unlocked = true; pinInput = "" }
            }
            return@Sheet
        }
        if (habits.isEmpty() && !adding) {
            T("Want to quit a habit? Start the timer.", 14, Ocean.Muted)
            Spacer(Modifier.height(12.dp))
        }
        habits.forEach { h ->
            HabitRow(h, now,
                onUrge = { Habit.startUrge(ctx, h.id); onClose() },
                onCheckIn = { Habit.checkIn(ctx, h.id); tick++ },
                onRelapse = { relapseFor = h; reason = "" },
                onDelete = { deleteFor = h })
            Spacer(Modifier.height(12.dp))
        }
        if (adding) {
            TextFieldOcean("Habit name", newName) { newName = it }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryBtn("Start", Modifier.weight(1f),
                    enabled = newName.isNotBlank()) {
                    Habit.add(ctx, newName); newName = ""; adding = false; tick++
                }
                GhostBtn("Cancel") { adding = false; newName = "" }
            }
        } else {
            PrimaryBtn("+ Habit", Modifier.fillMaxWidth()) { adding = true }
        }
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("PIN lock", 15, Ocean.Text, true, Modifier.weight(1f))
            Switch(checked = Habit.pinOn(ctx), onCheckedChange = {
                if (it) pinSetup = true
                else { Habit.setPin(ctx, ""); tick++ }
            }, colors = SwitchDefaults.colors(
                checkedThumbColor = Ocean.OnOrange,
                checkedTrackColor = Ocean.Orange))
        }
    }
    relapseFor?.let { h ->
        Sheet("Restart — ${h.name}", { relapseFor = null }) {
            T("${streakLabel(h, now)} — saved in history.", 14, Ocean.Muted)
            Spacer(Modifier.height(10.dp))
            TextFieldOcean("Trigger (optional)", reason) { reason = it }
            Spacer(Modifier.height(12.dp))
            PrimaryBtn("Restart timer", Modifier.fillMaxWidth()) {
                Habit.relapse(ctx, h.id, reason); relapseFor = null; tick++
            }
        }
    }
    deleteFor?.let { h ->
        Sheet("Delete — ${h.name}", { deleteFor = null }) {
            PrimaryBtn("Delete", Modifier.fillMaxWidth()) {
                Habit.delete(ctx, h.id); deleteFor = null; tick++
            }
            Spacer(Modifier.height(8.dp))
            GhostBtn("Keep", Modifier.fillMaxWidth()) { deleteFor = null }
        }
    }
    if (pinSetup) {
        var p1 by remember { mutableStateOf("") }
        Sheet("Set PIN", { pinSetup = false; tick++ }) {
            NumField("4+ digit PIN", p1) { p1 = it.take(8) }
            Spacer(Modifier.height(12.dp))
            PrimaryBtn("Save", Modifier.fillMaxWidth(), enabled = p1.length >= 4) {
                Habit.setPin(ctx, p1); pinSetup = false; tick++
            }
        }
    }
    celebrate?.let { h ->
        val idx = Habit.badgeIndex(Habit.daysOf(h, now))
        Sheet("🎉 ${Habit.BADGE_NAMES[idx]}", { celebrate = null }) {
            T("${h.name} · ${Habit.daysOf(h, now)} days", 16, Ocean.Text, true)
            Spacer(Modifier.height(6.dp))
            T("তুমি পারছ। এভাবেই চলুক।\nYou are doing it. Keep going.", 14, Ocean.Muted)
            Spacer(Modifier.height(12.dp))
            PrimaryBtn("Continue", Modifier.fillMaxWidth()) { celebrate = null }
        }
    }
}

@Composable private fun HabitRow(h: HabitEntry, now: Long,
    onUrge: () -> Unit, onCheckIn: () -> Unit,
    onRelapse: () -> Unit, onDelete: () -> Unit) {
    val days = Habit.daysOf(h, now)
    val idx = Habit.badgeIndex(days)
    val nextDays = Habit.BADGE_DAYS.getOrNull(idx + 1)
    val checkedToday = TaskDates.todayKey() in h.checkIns
    var historyOpen by remember(h.id) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(Ocean.RadiusCard))
        .background(Ocean.Bg).border(1.dp, Ocean.Border,
            RoundedCornerShape(Ocean.RadiusCard)).padding(16.dp)) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Badge ring: progress to next badge.
                Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                    val frac = if (nextDays == null) 1f else {
                        val from = Habit.BADGE_DAYS[idx]
                        ((days - from).toFloat() / (nextDays - from))
                            .coerceIn(0f, 1f)
                    }
                    Canvas(Modifier.fillMaxSize()) {
                        drawArc(Ocean.Border, -90f, 360f, false,
                            style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
                        drawArc(Ocean.DeepOrange, -90f, 360f * frac, false,
                            style = Stroke(6.dp.toPx(), cap = StrokeCap.Round))
                    }
                    Icon(Habit.BADGE_ICONS[idx], null, tint = Ocean.Orange,
                        modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    T(h.name, 17, Ocean.Text, true)
                    T(streakLabel(h, now), 22, Ocean.Orange, true)
                    T(Habit.BADGE_NAMES[idx] +
                        if (nextDays != null) " · next $nextDays days" else " · max",
                        12, Ocean.Muted)
                }
                Icon(Icons.Filled.Delete, null, tint = Ocean.Muted,
                    modifier = Modifier.size(20.dp).clickable(
                        role = Role.Button) { onDelete() }
                        .semantics { contentDescription = "Delete habit" }
                        .padding(2.dp))
            }
            Spacer(Modifier.height(10.dp))
            T("Best ${Habit.bestDays(h, now)}d · Total ${Habit.totalDays(h, now)}d" +
                " · Urges won ${h.urgesWon}", 12, Ocean.Muted)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PrimaryBtn("Urge", Modifier.weight(1f)) { onUrge() }
                GhostBtn(if (checkedToday) "✓ Today" else "Check in",
                    Modifier.weight(1f)) { if (!checkedToday) onCheckIn() }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GhostBtn("Restart", Modifier.weight(1f), Ocean.Danger) { onRelapse() }
                if (h.history.isNotEmpty())
                    GhostBtn("History ${h.history.size}", Modifier.weight(1f)) {
                        historyOpen = !historyOpen }
            }
            if (historyOpen) {
                Spacer(Modifier.height(10.dp))
                h.history.take(10).forEach { p ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                        T("${p.days} days", 13, Ocean.Text, true)
                        Spacer(Modifier.width(10.dp))
                        T(p.reason.ifEmpty {
                            SimpleDateFormat("d MMM", Locale.US)
                                .format(Date(p.atMs)) },
                            13, Ocean.Muted, false, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

/** 5 calm minutes: full lock, breathing glow, one strong line. */
class HabitUrgeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val ctx = LocalContext.current
                var now by remember { mutableStateOf(System.currentTimeMillis()) }
                LaunchedEffect(Unit) {
                    while (true) { delay(500); now = System.currentTimeMillis() }
                }
                val until = Prefs.urgeLockUntilMs(ctx)
                val leftMs = until - now
                BackHandler { /* locked */ }
                LaunchedEffect(leftMs <= 0) {
                    if (leftMs <= 0) {
                        val id = Prefs.urgeLockHabitId(ctx)
                        if (id.isNotEmpty()) Habit.urgeWon(ctx, id)
                        Prefs.clearUrgeLock(ctx); finish()
                    }
                }
                val breathe = rememberInfiniteTransition(label = "breathe")
                val scale by breathe.animateFloat(0.82f, 1f,
                    infiniteRepeatable(tween(3200, easing = EaseInOutSine),
                        RepeatMode.Reverse), label = "scale")
                val line = remember {
                    Habit.LINES[(System.currentTimeMillis() / 86400000 %
                        Habit.LINES.size).toInt()] }
                Column(Modifier.fillMaxSize().background(Ocean.Bg)
                    .statusBarsPadding().navigationBarsPadding()
                    .padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Box(Modifier.size(190.dp), contentAlignment = Alignment.Center) {
                        Canvas(Modifier.fillMaxSize()) {
                            drawCircle(
                                Brush.radialGradient(listOf(
                                    Ocean.Orange.copy(alpha = .32f),
                                    Color.Transparent)),
                                radius = size.minDimension / 2 * scale,
                                center = Offset(size.width / 2, size.height / 2))
                            drawCircle(Ocean.Orange.copy(alpha = .55f),
                                radius = size.minDimension / 2.6f * scale,
                                style = Stroke(2.dp.toPx()))
                        }
                        Icon(Icons.Filled.Shield, null, tint = Ocean.Orange,
                            modifier = Modifier.size(52.dp))
                    }
                    Spacer(Modifier.height(26.dp))
                    val leftSec = (leftMs / 1000).coerceAtLeast(0)
                    T("%d:%02d".format(leftSec / 60, leftSec % 60),
                        44, Ocean.Text, true)
                    Spacer(Modifier.height(12.dp))
                    androidx.compose.material3.Text(line.first,
                        color = Ocean.Text, fontSize = 17.sp,
                        textAlign = TextAlign.Center, lineHeight = 25.sp)
                    Spacer(Modifier.height(6.dp))
                    androidx.compose.material3.Text(line.second,
                        color = Ocean.Muted, fontSize = 14.sp,
                        textAlign = TextAlign.Center, lineHeight = 21.sp)
                    Spacer(Modifier.height(30.dp))
                    T("🔑 ${Prefs.unifiedKeysLeft(ctx)}", 14, Ocean.Muted, true,
                        Modifier.clip(RoundedCornerShape(999.dp))
                            .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                            .clickable(role = Role.Button) {
                                if (Prefs.useUnifiedKey(ctx)) {
                                    Prefs.clearUrgeLock(ctx); finish()
                                }
                            }.padding(horizontal = 18.dp, vertical = 10.dp)
                            .semantics { contentDescription = "Emergency key" })
                }
            }
        }
    }
}
