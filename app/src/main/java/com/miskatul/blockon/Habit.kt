package com.miskatul.blockon

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.scale
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import java.util.Calendar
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
    val missionDays: Int = 7,
    val achievedMissions: Set<Int> = emptySet(),
    val claimedKeys: Set<String> = emptySet(),
    /** Timer counts only after the user turns it on himself.
     *  Absent in old saves = true, so existing streaks keep running. */
    val running: Boolean = true,
)
data class HabitPast(val days: Long, val reason: String, val atMs: Long)

object Habit {
    private const val KEY = "habitsJson"
    val BADGE_DAYS = listOf(0, 3, 7, 15, 30, 60, 90)
    val MISSION_DAYS = listOf(3, 7, 10, 15, 30, 90)

    fun nextMission(m: Int): Int = MISSION_DAYS.firstOrNull { it > m } ?: 90

    /** Armor level earned by claimed missions (kept after a slip). */
    fun missionLevel(h: HabitEntry): Int = when (h.achievedMissions.maxOrNull() ?: 0) {
        0 -> 0; 3 -> 1; 7 -> 2; 10, 15 -> 3; 30 -> 4; else -> 6
    }

    fun claimable(h: HabitEntry, now: Long = System.currentTimeMillis()): Boolean =
        daysOf(h, now) >= h.missionDays &&
            "${h.startMs}:${h.missionDays}" !in h.claimedKeys

    /** Claim the finished mission: badge kept forever, next mission starts. */
    @Synchronized fun claimMission(c: Context, id: String) {
        save(c, all(c).map { h ->
            if (h.id != id || !claimable(h)) h else h.copy(
                achievedMissions = h.achievedMissions + h.missionDays,
                claimedKeys = h.claimedKeys + "${h.startMs}:${h.missionDays}",
                missionDays = nextMission(h.missionDays))
        })
    }
    val BADGE_NAMES = listOf("Weak", "Fighter", "Warrior", "Knight",
        "Champion", "Guardian", "Legend")
    val BADGE_ICONS: List<ImageVector> = listOf(
        Icons.Filled.Flag, Icons.Filled.DirectionsRun,
        Icons.Filled.Whatshot, Icons.Filled.CenterFocusStrong,
        Icons.Filled.Shield, Icons.Filled.EmojiEvents,
        Icons.Filled.WorkspacePremium)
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
                val ach = o.optJSONArray("ach") ?: JSONArray()
                val clm = o.optJSONArray("clm") ?: JSONArray()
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
                    celebrated = o.optInt("cel", -1),
                    missionDays = o.optInt("mission", 7)
                        .takeIf { it in MISSION_DAYS } ?: 7,
                    achievedMissions = (0 until ach.length())
                        .map { ach.optInt(it) }.filter { it in MISSION_DAYS }.toSet(),
                    claimedKeys = (0 until clm.length())
                        .map { clm.optString(it) }.filter { it.isNotEmpty() }.toSet(),
                    running = o.optBoolean("run", true))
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
            val ach = JSONArray()
            h.achievedMissions.sorted().forEach { ach.put(it) }
            val clm = JSONArray()
            h.claimedKeys.sorted().takeLast(60).forEach { clm.put(it) }
            a.put(JSONObject().put("id", h.id).put("name", h.name)
                .put("start", h.startMs).put("best", h.bestMs)
                .put("total", h.totalMs).put("rel", h.relapses)
                .put("won", h.urgesWon).put("chk", chk).put("hist", hist)
                .put("cel", h.celebrated).put("mission", h.missionDays)
                .put("ach", ach).put("clm", clm).put("run", h.running))
        }
        Prefs.setStr(c, KEY, a.toString())
    }

    @Synchronized fun add(c: Context, name: String): HabitEntry {
        val h = HabitEntry(
            id = System.currentTimeMillis().toString(36) +
                (0..9999).random().toString(),
            name = name.trim().take(40).ifEmpty { "Habit" },
            startMs = System.currentTimeMillis(), running = false)
        save(c, all(c) + h); return h
    }

    @Synchronized fun update(c: Context, h: HabitEntry) =
        save(c, all(c).map { if (it.id == h.id) h else it })

    /** User turns the timer on himself: counting starts now. */
    @Synchronized fun startTimer(c: Context, id: String) {
        save(c, all(c).map {
            if (it.id == id && !it.running)
                it.copy(running = true, startMs = System.currentTimeMillis())
            else it })
        scheduleCheckIn(c)
    }

    @Synchronized fun delete(c: Context, id: String) =
        save(c, all(c).filter { it.id != id })

    /** Relapse: record the streak + reason, restart from now. */
    @Synchronized fun relapse(c: Context, id: String, reason: String) {
        val now = System.currentTimeMillis()
        save(c, all(c).map { h ->
            if (h.id != id) h else {
                val ran = if (h.running)
                    (now - h.startMs).coerceAtLeast(0) else 0L
                h.copy(startMs = now, running = false,
                    bestMs = maxOf(h.bestMs, ran),
                    totalMs = h.totalMs + ran,
                    relapses = h.relapses + 1,
                    celebrated = -1,
                    missionDays = MISSION_DAYS.firstOrNull {
                        it !in h.achievedMissions } ?: 90,
                    history = (listOf(HabitPast(ran / 86400000,
                        reason.trim().take(80), now)) + h.history).take(50))
            }
        })
    }

    /** Field updates re-read storage, so a stale UI copy never overwrites. */
    @Synchronized fun setCelebrated(c: Context, id: String, level: Int) =
        save(c, all(c).map { if (it.id == id) it.copy(celebrated = level) else it })

    @Synchronized fun setMission(c: Context, id: String, days: Int) =
        save(c, all(c).map { if (it.id == id) it.copy(missionDays = days) else it })

    @Synchronized fun urgeWon(c: Context, id: String) =
        save(c, all(c).map {
            if (it.id == id) it.copy(urgesWon = it.urgesWon + 1) else it })

    @Synchronized fun checkIn(c: Context, id: String) {
        val today = TaskDates.todayKey()
        save(c, all(c).map {
            if (it.id == id) it.copy(checkIns = it.checkIns + today) else it })
    }

    fun elapsedMs(h: HabitEntry, now: Long = System.currentTimeMillis()): Long =
        if (h.running) (now - h.startMs).coerceAtLeast(0) else 0L
    fun daysOf(h: HabitEntry, now: Long = System.currentTimeMillis()): Long =
        elapsedMs(h, now) / 86400000
    fun bestDays(h: HabitEntry, now: Long = System.currentTimeMillis()): Long =
        maxOf(h.bestMs, elapsedMs(h, now)) / 86400000
    fun totalDays(h: HabitEntry, now: Long = System.currentTimeMillis()): Long =
        (h.totalMs + elapsedMs(h, now)) / 86400000

    // ---- daily check-in notification (9 PM) ----
    const val CHECKIN_ACTION = "com.miskatul.blockon.HABIT_CHECKIN"
    const val CONFIRM_ACTION = "com.miskatul.blockon.HABIT_CONFIRM"
    fun scheduleCheckIn(c: Context) {
        val pi = android.app.PendingIntent.getBroadcast(c, 9106,
            Intent(c, HabitCheckInReceiver::class.java)
                .setAction(CHECKIN_ACTION),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                android.app.PendingIntent.FLAG_IMMUTABLE)
        val am = c.getSystemService(android.app.AlarmManager::class.java)
            ?: return
        if (all(c).none { it.running }) { try { am.cancel(pi) } catch (_: Exception) {}; return }
        val cal = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 21); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis())
                add(Calendar.DATE, 1)
        }
        try {
            if (android.os.Build.VERSION.SDK_INT >= 31 &&
                !am.canScheduleExactAlarms())
                am.setAndAllowWhileIdle(
                    android.app.AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            else am.setExactAndAllowWhileIdle(
                android.app.AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
        } catch (_: Exception) {
            try { am.setAndAllowWhileIdle(
                android.app.AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
            } catch (_: Exception) {}
        }
    }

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

    fun pinLockLeftMs(c: Context, now: Long = System.currentTimeMillis()): Long =
        (Prefs.getLong(c, "habitPinLockUntil") - now).coerceIn(0L, 60000L)
    fun tryPin(c: Context, pin: String): Boolean {
        if (pinLockLeftMs(c) > 0) return false
        if (pinOk(c, pin)) { Prefs.setInt(c, "habitPinFails", 0); return true }
        val fails = Prefs.getInt(c, "habitPinFails") + 1
        if (fails >= 5) Prefs.setLong(c, "habitPinLockUntil",
            System.currentTimeMillis() + 60000L)
        Prefs.setInt(c, "habitPinFails", if (fails >= 5) 0 else fails)
        return false
    }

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
    if (!h.running) return "Start"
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

@Composable fun HabitSheet(onClose: () -> Unit) {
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
    var selectedId by remember { mutableStateOf<String?>(null) }
    var historyOpen by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    if (tick < 0) T("", 1)
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val habits = Habit.all(ctx)
    // One habit: direct to warrior. Many: select list first.
    val h = habits.firstOrNull { it.id == selectedId }
        ?: if (habits.size == 1) habits[0] else null
    // Auto check-in on enter (no button).
    LaunchedEffect(h?.id, h?.running, unlocked) {
        if (unlocked && h != null && h.running &&
            TaskDates.todayKey() !in h.checkIns) {
            Habit.checkIn(ctx, h.id); tick++
        }
    }
    Sheet("Habit Shield", onClose) {
        if (!unlocked) {
            T("PIN", 15, Ocean.Muted)
            Spacer(Modifier.height(8.dp))
            NumField("PIN", pinInput) { pinInput = it.take(8) }
            Spacer(Modifier.height(10.dp))
            val wait = (Habit.pinLockLeftMs(ctx, now) + 999) / 1000
            if (wait > 0) T("Too many tries. Wait ${wait}s", 13, Ocean.Danger)
            PrimaryBtn("Unlock", Modifier.fillMaxWidth(),
                enabled = pinInput.length >= 4 && wait == 0L) {
                unlocked = Habit.tryPin(ctx, pinInput); pinInput = ""
                now = System.currentTimeMillis()
            }
            return@Sheet
        }
        if (h == null) {
            // Select list (also the empty state). Add lives here.
            if (habits.isEmpty())
                T("Want to quit a habit? Start the timer.", 14, Ocean.Muted)
            habits.forEach { x ->
                val d = Habit.daysOf(x, now)
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)
                    .clip(RoundedCornerShape(20.dp)).background(Ocean.Bg)
                    .border(1.dp, Ocean.Border, RoundedCornerShape(20.dp))
                    .clickable { selectedId = x.id; historyOpen = false }
                    .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Shield, null, tint = Ocean.Orange,
                        modifier = Modifier.size(28.dp))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        T(x.name, 16, Ocean.Text, true)
                        T("Day $d · ${Habit.BADGE_NAMES[Habit.badgeIndex(d)]}",
                            13, Ocean.Muted)
                    }
                    Icon(Icons.Filled.ChevronRight, null, tint = Ocean.Muted,
                        modifier = Modifier.size(20.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
            if (adding) {
                TextFieldOcean("Habit name", newName) { newName = it }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryBtn("Start", Modifier.weight(1f),
                        enabled = newName.isNotBlank()) {
                        val nh = Habit.add(ctx, newName)
                        selectedId = nh.id; newName = ""; adding = false; tick++
                    }
                    GhostBtn("Cancel") { adding = false; newName = "" }
                }
            } else {
                PrimaryBtn("+ Add habit", Modifier.fillMaxWidth()) { adding = true }
            }
            return@Sheet
        }
        // ---- Warrior screen: one clean page ----
        val days = Habit.daysOf(h, now)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (habits.size > 1)
                Icon(Icons.Filled.ArrowBack, "Back", tint = Ocean.Muted,
                    modifier = Modifier.size(24.dp)
                        .clickable { selectedId = null; historyOpen = false })
            T(h.name, 15, Ocean.Muted, true, Modifier.weight(1f))
            T("🔥 $days", 13, Ocean.Orange, true,
                Modifier.clip(RoundedCornerShape(999.dp))
                    .background(Ocean.Bg)
                    .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .semantics { contentDescription = "Streak $days days" })
            Spacer(Modifier.width(10.dp))
            Icon(Icons.Filled.Add, "Add habit", tint = Ocean.Orange,
                modifier = Modifier.size(26.dp).clickable {
                    selectedId = null; adding = true })
            Spacer(Modifier.width(14.dp))
            Box {
                Icon(Icons.Filled.MoreVert, "Menu", tint = Ocean.Muted,
                    modifier = Modifier.size(24.dp)
                        .clickable { menuOpen = true })
                DropdownMenu(expanded = menuOpen,
                    onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text = { T(
                        if (Habit.pinOn(ctx)) "PIN lock off" else "PIN lock on",
                        14, Ocean.Text) }, onClick = {
                        menuOpen = false
                        if (Habit.pinOn(ctx)) { Habit.setPin(ctx, ""); tick++ }
                        else pinSetup = true
                    })
                    DropdownMenuItem(text = { T("Delete habit", 14, Ocean.Danger) },
                        onClick = { menuOpen = false; deleteFor = h })
                }
            }
        }
        val idx = maxOf(Habit.badgeIndex(days), Habit.missionLevel(h))
        val ms = Habit.elapsedMs(h, now)
        val hr = (ms % 86400000) / 3600000
        val min = (ms % 3600000) / 60000
        val sec = (ms % 60000) / 1000
        // Level-up celebration once per level.
        var celebrate by remember(h.id) { mutableStateOf(false) }
        LaunchedEffect(celebrate) { if (celebrate) { delay(3500); celebrate = false } }
        LaunchedEffect(h.id, idx) {
            if (idx > 0 && h.celebrated < idx) {
                celebrate = true
                Habit.setCelebrated(ctx, h.id, idx)
                delay(3500); celebrate = false
            }
        }
        Column(Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally) {
            WarriorArt(idx, celebrate,
                (ms.toFloat() / (h.missionDays * 86400000f)).coerceIn(0f, 1f))
            if (celebrate)
                T("🎉 Level up — ${Habit.BADGE_NAMES[idx]}!",
                    16, Ocean.Orange, true)
            T(Habit.BADGE_NAMES[idx], 28, Ocean.Orange, true)
            Spacer(Modifier.height(2.dp))
            val count = remember(h.id) { Animatable(0f) }
            LaunchedEffect(h.id, days) { count.animateTo(days.toFloat(), tween(800)) }
            T("Day ${count.value.toInt()}", 32, Ocean.Text, true)
            T("${hr}h ${min}m ${sec}s", 18, Ocean.Orange, true)
            if (h.running) T("Started " +
                SimpleDateFormat("d MMM yyyy · h:mm a", Locale.US)
                    .format(Date(h.startMs)), 12, Ocean.Muted)
        }
        if (!h.running) {
            Spacer(Modifier.height(16.dp))
            PrimaryBtn("Start timer", Modifier.fillMaxWidth()) {
                Habit.startTimer(ctx, h.id); tick++
            }
        }
        Spacer(Modifier.height(18.dp))
        // ---- Mission card: pick a target, claim it, armor upgrades ----
        val canClaim = Habit.claimable(h, now)
        val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
        LaunchedEffect(h.id, h.missionDays, h.achievedMissions) {
            val open = Habit.MISSION_DAYS.firstOrNull {
                it !in h.achievedMissions }
            if (open != null && h.missionDays != open &&
                !Habit.claimable(h)) {
                Habit.setMission(ctx, h.id, open); tick++
            }
        }
        val missionTarget = (ms.toFloat() / (h.missionDays * 86400000f))
            .coerceIn(0f, 1f)
        val missionFrac by animateFloatAsState(missionTarget,
            tween(900, easing = EaseOutCubic), label = "missionBar")
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Ocean.Bg)
            .border(1.dp, if (canClaim) Color(0xFFFFD24D) else Ocean.Border,
                RoundedCornerShape(24.dp))
            .padding(16.dp)) {
            Row(Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically) {
                T("🎯 Mission: ${h.missionDays} days", 16, Ocean.Text, true,
                    Modifier.weight(1f))
                h.achievedMissions.sorted().forEach { a ->
                    T("🏆 ${a}d", 12, Color(0xFFFFD24D), true,
                        Modifier.padding(start = 6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .border(1.dp, Color(0xFF6B5210),
                                RoundedCornerShape(999.dp))
                            .padding(horizontal = 9.dp, vertical = 4.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(8.dp)
                .clip(RoundedCornerShape(99.dp)).background(Ocean.Border)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(missionFrac)
                    .clip(RoundedCornerShape(99.dp))
                    .background(Brush.horizontalGradient(
                        listOf(Ocean.DeepOrange, Ocean.Orange))))
            }
            Spacer(Modifier.height(8.dp))
            T(when {
                canClaim -> "✨ Mission complete — claim your reward!"
                days >= h.missionDays -> "Done — pick the next mission"
                else -> "Day $days of ${h.missionDays} · " +
                    "${h.missionDays - days} days to go"
            }, 13, if (canClaim) Color(0xFFFFD24D) else Ocean.Muted,
                canClaim)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val nextOpen = Habit.MISSION_DAYS.firstOrNull {
                    it !in h.achievedMissions }
                Habit.MISSION_DAYS.forEach { m ->
                    val sel = m == h.missionDays
                    val got = m in h.achievedMissions
                    val locked = !got && m != nextOpen
                    Box(Modifier.weight(1f).heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (sel) Ocean.Orange else Ocean.Card)
                        .border(1.dp, when {
                            sel -> Ocean.Orange
                            got -> Color(0xFF6B5210)
                            else -> Ocean.Border
                        }, RoundedCornerShape(999.dp))
                        .clickable(role = Role.Button, enabled = !locked && !got) {
                            Habit.setMission(ctx, h.id, m); tick++
                        }
                        .semantics { contentDescription = "Mission $m days" },
                        contentAlignment = Alignment.Center) {
                        T(when { locked -> "🔒${m}d"; got && !sel -> "✓ ${m}d"; else -> "${m}d" }, 13,
                            when {
                                sel -> Ocean.OnOrange
                                got -> Color(0xFFFFD24D)
                                else -> Ocean.Muted
                            }, sel || got)
                    }
                }
            }
            if (canClaim) {
                Spacer(Modifier.height(14.dp))
                val pulse = rememberInfiniteTransition(label = "claim")
                val glow by pulse.animateFloat(0.35f, 0.9f,
                    infiniteRepeatable(tween(900, easing = EaseInOutSine),
                        RepeatMode.Reverse), label = "claimGlow")
                val pop by pulse.animateFloat(1f, 1.03f,
                    infiniteRepeatable(tween(900, easing = EaseInOutSine),
                        RepeatMode.Reverse), label = "claimPop")
                Box(Modifier.fillMaxWidth().heightIn(min = 52.dp).scale(pop)
                    .clip(RoundedCornerShape(999.dp))
                    .background(Brush.verticalGradient(listOf(
                        Color(0xFFFFE27A), Color(0xFFFFB52E))))
                    .border(2.dp, Color(0xFFFFD24D).copy(alpha = glow),
                        RoundedCornerShape(999.dp))
                    .clickable(role = Role.Button) {
                        haptic.performHapticFeedback(
                            androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                        Habit.claimMission(ctx, h.id); celebrate = true; tick++
                    }
                    .semantics { contentDescription = "Claim reward" },
                    contentAlignment = Alignment.Center) {
                    T("🏆 Claim Reward", 17, Color(0xFF3A2400), true)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (h.running) GhostBtn("I slipped", Modifier.weight(1f), Ocean.Danger) {
                relapseFor = h; reason = ""
            }
            GhostBtn("History", Modifier.weight(1f)) {
                historyOpen = !historyOpen
            }
        }
        if (historyOpen) {
            Spacer(Modifier.height(16.dp))
            HabitCalendar(h)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("🏆 Best" to "${Habit.bestDays(h, now)}d",
                    "Total clean" to "${Habit.totalDays(h, now)}d",
                    "Slips" to "${h.history.size}").forEach { (label, value) ->
                    Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp))
                        .background(Ocean.Bg)
                        .border(1.dp, Ocean.Border, RoundedCornerShape(16.dp))
                        .padding(vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        T(label, 11, Ocean.Muted, true)
                        T(value, 17, Ocean.Text, true)
                    }
                }
            }
            if (h.achievedMissions.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    T("🎯 Missions", 13, Ocean.Muted, true)
                    h.achievedMissions.sorted().forEach { a ->
                        T("🏆 ${a}d", 12, Color(0xFFFFD24D), true,
                            Modifier.clip(RoundedCornerShape(999.dp))
                                .border(1.dp, Color(0xFF6B5210), RoundedCornerShape(999.dp))
                                .padding(horizontal = 9.dp, vertical = 4.dp))
                    }
                }
            }
            if (h.history.isEmpty())
                T("No slips yet. Keep going.", 13, Ocean.Muted)
            h.history.sortedByDescending { it.atMs }.take(20).forEach { past ->
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)
                    .clip(RoundedCornerShape(14.dp)).background(Ocean.Bg)
                    .border(1.dp, Ocean.Border, RoundedCornerShape(14.dp))
                    .padding(12.dp)) {
                    T(SimpleDateFormat("d MMM yyyy", Locale.US)
                        .format(Date(past.atMs)) + " · ${past.days} days",
                        13, Ocean.Danger, true)
                    if (past.reason.isNotEmpty())
                        T(past.reason, 14, Ocean.Text)
                }
            }
        }
    }
    relapseFor?.let { x ->
        Sheet("I slipped — ${x.name}", { relapseFor = null }) {
            T("Falling is not the end. Rising again is the victory.",
                14, Ocean.Muted)
            Spacer(Modifier.height(10.dp))
            TextFieldOcean("Why did it happen? (must write)", reason) {
                reason = it }
            Spacer(Modifier.height(12.dp))
            PrimaryBtn("Restart", Modifier.fillMaxWidth(),
                enabled = reason.isNotBlank()) {
                Habit.relapse(ctx, x.id, reason); relapseFor = null; tick++
            }
        }
    }
    deleteFor?.let { x ->
        Sheet("Delete — ${x.name}", { deleteFor = null }) {
            PrimaryBtn("Delete", Modifier.fillMaxWidth()) {
                Habit.delete(ctx, x.id); deleteFor = null
                selectedId = null; tick++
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
    if (adding && h != null) {
        Sheet("Add habit", { adding = false; newName = "" }) {
            TextFieldOcean("Habit name", newName) { newName = it }
            Spacer(Modifier.height(10.dp))
            PrimaryBtn("Start", Modifier.fillMaxWidth(),
                enabled = newName.isNotBlank()) {
                val nh = Habit.add(ctx, newName)
                selectedId = nh.id; newName = ""; adding = false; tick++
            }
        }
    }
}

/** Month calendar: clean days green 🔥, slipped days red. */
@Composable
private fun HabitCalendar(h: HabitEntry) {
    var monthOffset by remember { mutableStateOf(0) }
    val cal = Calendar.getInstance().apply {
        set(Calendar.DAY_OF_MONTH, 1); add(Calendar.MONTH, monthOffset)
    }
    val year = cal.get(Calendar.YEAR); val month = cal.get(Calendar.MONTH)
    val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val firstDow = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7 // Mon=0
    val todayKey = TaskDates.todayKey()
    val slipped = h.history.map {
        TaskDates.keyOf(it.atMs) }.toSet()
    // Clean days of earlier streaks, rebuilt from slip history.
    val pastClean = h.history.flatMap { p ->
        (1..p.days.coerceIn(0L, 400L).toInt()).map { back ->
            TaskDates.keyOf(Calendar.getInstance().apply {
                timeInMillis = p.atMs; add(Calendar.DATE, -back) }.timeInMillis)
        }
    }.toSet()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.ChevronLeft, "Previous month", tint = Ocean.Muted,
            modifier = Modifier.size(24.dp).clickable { monthOffset-- })
        T(SimpleDateFormat("MMMM yyyy", Locale.US).format(cal.time),
            15, Ocean.Text, true, Modifier.weight(1f))
        Icon(Icons.Filled.ChevronRight, "Next month",
            tint = if (monthOffset < 0) Ocean.Muted else Ocean.Border,
            modifier = Modifier.size(24.dp).clickable(
                enabled = monthOffset < 0) { monthOffset++ })
    }
    Spacer(Modifier.height(8.dp))
    val cells = firstDow + daysInMonth
    for (rowStart in 0 until cells step 7) {
        Row(Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (col in 0 until 7) {
                val dayNum = rowStart + col - firstDow + 1
                if (dayNum !in 1..daysInMonth) {
                    Spacer(Modifier.weight(1f).aspectRatio(1f))
                } else {
                    val key = "%04d-%02d-%02d".format(year, month + 1, dayNum)
                    val clean = key in h.checkIns || key in pastClean ||
                        (h.running && key >= TaskDates.keyOf(h.startMs) &&
                            key <= todayKey && key !in slipped)
                    val bad = key in slipped
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(CircleShape)
                        .background(when {
                            bad -> Color(0xFF7F1D1D)
                            clean && key <= todayKey -> Color(0xFF14532D)
                            else -> Ocean.Bg })
                        .border(if (key == todayKey) 2.dp else 1.dp,
                            if (key == todayKey) Ocean.Orange else Ocean.Border,
                            CircleShape),
                        contentAlignment = Alignment.Center) {
                        T(if (clean && key <= todayKey && !bad)
                            "🔥" else "$dayNum", 11,
                            when { bad -> Color.White
                                clean -> Color.White
                                else -> Ocean.Muted }, true)
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

/** Warrior art inside the mission progress ring; confetti on level up. */
@Composable
private fun WarriorArt(level: Int, celebrate: Boolean = false, progress: Float = 0f) {
    val ring by animateFloatAsState(progress, tween(1200, easing = EaseOutCubic), label = "ring")
    val burst = remember { Animatable(0f) }
    LaunchedEffect(celebrate) {
        if (celebrate) { burst.snapTo(0f); burst.animateTo(1f, tween(1600, easing = EaseOutCubic)) }
    }
    val bounce by animateFloatAsState(
        if (celebrate) 1.06f else 1f, tween(600), label = "celebrate")
    val ctx = LocalContext.current
    val asset = when (level) {
        0 -> "warrior_weak.b64"
        1 -> "warrior_fighter.b64"
        2, 3 -> "warrior_warrior.b64"
        else -> "warrior_legend.b64"
    }
    val extra = when (level) {
        3 -> "warrior_knight.png"
        4 -> "warrior_champion.png"
        5 -> "warrior_guardian.png"
        else -> null
    }
    val bmp = remember(level) {
        val own = extra?.let { name ->
            runCatching { ctx.assets.open(name).use {
                android.graphics.BitmapFactory.decodeStream(it) } }.getOrNull()
        }
        own?.asImageBitmap() ?: try {
            val bytes = android.util.Base64.decode(
                ctx.assets.open(asset).bufferedReader().readText(),
                android.util.Base64.DEFAULT)
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?.asImageBitmap()
        } catch (_: Exception) { null }
    }
    Box(Modifier.height(248.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(232.dp)) {
            val w = 7.dp.toPx()
            drawCircle(Ocean.Border, size.minDimension / 2 - w / 2, style = Stroke(w))
            drawArc(Ocean.Orange, -90f, 360f * ring, false,
                topLeft = Offset(w / 2, w / 2),
                size = androidx.compose.ui.geometry.Size(size.width - w, size.height - w),
                style = Stroke(w, cap = StrokeCap.Round))
        }
        if (bmp != null) Image(bmp, contentDescription = "Knight",
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(208.dp).scale(bounce)
                .clip(CircleShape)
                .border(2.dp, Ocean.Orange.copy(alpha = .45f + level * .08f), CircleShape))
        Box(Modifier.align(Alignment.BottomCenter).size(44.dp).clip(CircleShape)
            .background(Ocean.Card).border(2.dp, Ocean.Orange, CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(Habit.BADGE_ICONS[level.coerceIn(0, 6)], null, tint = Ocean.Orange,
                modifier = Modifier.size(24.dp))
        }
        if (celebrate) Canvas(Modifier.size(248.dp)) {
            val t = burst.value
            val colors = listOf(Ocean.Orange, Color(0xFFFFD24D), Ocean.Text)
            for (n in 0 until 36) {
                val angle = n * 0.1745f
                val far = size.minDimension / 2 * t * (.6f + (n % 4) * .13f)
                drawCircle(colors[n % 3].copy(alpha = 1f - t), (2 + n % 3).dp.toPx(),
                    Offset(center.x + far * kotlin.math.cos(angle),
                        center.y + far * kotlin.math.sin(angle) + 40.dp.toPx() * t * t))
            }
        }
    }
}

/** Urge feature removed by user: legacy locks clear at once. */
class HabitUrgeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Prefs.clearUrgeLock(this); finish()
    }
}

/** Daily 9 PM check-in. The button records it; names stay hidden with PIN. */
class HabitCheckInReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent?) {
        val today = TaskDates.todayKey()
        val due = Habit.all(c).filter { it.running && today !in it.checkIns }
        val nm = c.getSystemService(android.app.NotificationManager::class.java)
        if (intent?.action == Habit.CONFIRM_ACTION) {
            due.forEach { Habit.checkIn(c, it.id) }
            nm?.cancel(9106)
            return
        }
        if (due.isNotEmpty()) {
            Notify.channel(c)
            val open = android.app.PendingIntent.getActivity(c, 9106,
                Intent(c, MainActivity::class.java),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                    android.app.PendingIntent.FLAG_IMMUTABLE)
            val yes = android.app.PendingIntent.getBroadcast(c, 9107,
                Intent(c, HabitCheckInReceiver::class.java)
                    .setAction(Habit.CONFIRM_ACTION),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                    android.app.PendingIntent.FLAG_IMMUTABLE)
            val text = if (Habit.pinOn(c)) "Open BlockOn to see your habits"
                else due.joinToString(", ") { it.name }
            val n = androidx.core.app.NotificationCompat.Builder(c, "blockon_alerts")
                .setSmallIcon(R.drawable.ic_stat_blockon)
                .setContentTitle("Still clean today?").setContentText(text)
                .setContentIntent(open).setAutoCancel(true)
                .addAction(0, "Yes, still clean", yes).build()
            try { nm?.notify(9106, n) } catch (_: Exception) {}
        }
        Habit.scheduleCheckIn(c)
    }
}
