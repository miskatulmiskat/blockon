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
)
data class HabitPast(val days: Long, val reason: String, val atMs: Long)

object Habit {
    private const val KEY = "habitsJson"
    val BADGE_DAYS = listOf(0, 3, 7, 15, 30, 60, 90)
    val BADGE_NAMES = listOf("Weak", "Fighter", "Warrior", "Knight",
        "Champion", "Guardian", "Legend")
    // Warrior story: Bengali + English, rotates by day.
    val STORY = listOf(
        "যোদ্ধা আজও দাঁড়িয়ে আছে। বর্মে আঁচড়, কিন্তু মাথা উঁচু।" to
            "The warrior still stands. Scratched armor, head high.",
        "নফস আজও হার মানলো। যোদ্ধা এক ধাপ এগিয়ে গেল।" to
            "The nafs lost again today. One step forward.",
        "প্রতিটা দিন একটা করে যুদ্ধ, প্রতিটা জয় একটা করে বর্ম।" to
            "Every day a battle, every win a piece of armor.",
        "দুর্বলতা ছিল, আছে — কিন্তু যোদ্ধা থামে না।" to
            "Weakness was there, still is — but he does not stop.",
        "আজকের জয় আগামীকালের শক্তি।" to
            "Today's victory is tomorrow's strength.",
        "শত্রু ভিতরে, যোদ্ধাও ভিতরে। আজ যোদ্ধা জিতলো।" to
            "The enemy is within, so is the warrior. Today he won.",
        "ধীরে ধীরে বর্ম ভারী হচ্ছে, মন হালকা হচ্ছে।" to
            "The armor grows heavier, the heart grows lighter.",
        "যোদ্ধার চোখ এখন লক্ষ্যে স্থির।" to
            "The warrior's eyes are fixed on the goal.",
        "আজ আরেকটা দিন জয়, আরেকটা ধাপ উপরে।" to
            "Another day won, another step up.",
        "নফস ফিসফিস করে, যোদ্ধা শোনে না।" to
            "The nafs whispers; the warrior does not listen.",
        "শক্তি আসে ধৈর্য থেকে, ধৈর্য আসে বিশ্বাস থেকে।" to
            "Strength comes from patience, patience from faith.",
        "যোদ্ধা জানে, আসল যুদ্ধ নিজের সাথে।" to
            "The warrior knows the real battle is within.",
        "প্রতিটা ভোর নতুন সুযোগ, যোদ্ধা তা কাজে লাগায়।" to
            "Every dawn is a new chance; he uses it.",
        "বর্মে আলো পড়ছে, অন্ধকার পিছিয়ে যাচ্ছে।" to
            "Light falls on the armor; darkness retreats.")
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
    LaunchedEffect(h?.id, unlocked) {
        if (unlocked && h != null &&
            TaskDates.todayKey() !in h.checkIns) {
            Habit.checkIn(ctx, h.id); tick++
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
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (habits.size > 1)
                Icon(Icons.Filled.ArrowBack, "Back", tint = Ocean.Muted,
                    modifier = Modifier.size(24.dp)
                        .clickable { selectedId = null; historyOpen = false })
            T(h.name, 15, Ocean.Muted, true, Modifier.weight(1f))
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
        val days = Habit.daysOf(h, now)
        val idx = Habit.badgeIndex(days)
        val nextDays = Habit.BADGE_DAYS.getOrNull(idx + 1)
        val ms = (now - h.startMs).coerceAtLeast(0)
        val hr = (ms % 86400000) / 3600000
        val min = (ms % 3600000) / 60000
        // Level-up celebration once per level.
        var celebrate by remember(h.id) { mutableStateOf(false) }
        LaunchedEffect(h.id, idx) {
            if (idx > 0 && h.celebrated < idx) {
                celebrate = true
                Habit.update(ctx, h.copy(celebrated = idx))
                delay(3500); celebrate = false
            }
        }
        Column(Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally) {
            WarriorArt(idx, celebrate)
            if (celebrate)
                T("🎉 Level up — ${Habit.BADGE_NAMES[idx]}!",
                    16, Ocean.Orange, true)
            T(Habit.BADGE_NAMES[idx], 26, Ocean.Orange, true)
            T("Day $days · ${hr}h ${min}m", 17, Ocean.Text, true)
            Spacer(Modifier.height(10.dp))
            val story = Habit.STORY[((days + idx * 3) % Habit.STORY.size).toInt()]
            androidx.compose.material3.Text("\u201C" + story.first + "\u201D",
                color = Ocean.Text, fontSize = 14.sp,
                textAlign = TextAlign.Center, lineHeight = 21.sp)
            androidx.compose.material3.Text(story.second,
                color = Ocean.Muted, fontSize = 12.sp,
                textAlign = TextAlign.Center, lineHeight = 18.sp)
            Spacer(Modifier.height(16.dp))
            val frac = if (nextDays == null) 1f else {
                val from = Habit.BADGE_DAYS[idx]
                ((days - from).toFloat() / (nextDays - from)).coerceIn(0f, 1f)
            }
            Box(Modifier.fillMaxWidth().height(7.dp)
                .clip(RoundedCornerShape(99.dp)).background(Ocean.Border)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(frac)
                    .clip(RoundedCornerShape(99.dp))
                    .background(Ocean.DeepOrange))
            }
            Spacer(Modifier.height(6.dp))
            T(if (nextDays != null)
                "${Habit.BADGE_NAMES[idx + 1]} in ${nextDays - days} days"
              else "Legend — keep going", 12, Ocean.Muted)
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GhostBtn("I slipped", Modifier.weight(1f), Ocean.Danger) {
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
            T("Best ${Habit.bestDays(h, now)}d · Total ${Habit.totalDays(h, now)}d",
                13, Ocean.Muted, true)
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
            T("পড়ে যাওয়া শেষ না, আবার ওঠাই জয়।\n" +
              "Falling is not the end. Rising again is the victory.",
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
                    val clean = key in h.checkIns ||
                        (key >= TaskDates.keyOf(h.startMs) && key <= todayKey &&
                            key !in slipped)
                    val bad = key in slipped
                    Box(Modifier.weight(1f).aspectRatio(1f).clip(CircleShape)
                        .background(when {
                            bad -> Color(0xFF3A1414)
                            clean && key <= todayKey -> Color(0xFF12351F)
                            else -> Ocean.Bg })
                        .border(if (key == todayKey) 2.dp else 1.dp,
                            if (key == todayKey) Ocean.Orange else Ocean.Border,
                            CircleShape),
                        contentAlignment = Alignment.Center) {
                        T(if (clean && key <= todayKey && !bad)
                            "🔥" else "$dayNum", 11,
                            when { bad -> Ocean.Danger
                                clean -> Color(0xFF2ECC71)
                                else -> Ocean.Muted }, true)
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }
}

/** Warrior character drawn in Compose: clothing/armor pieces
 *  appear level by level (Weak -> Legend), glow grows. */
@Composable
private fun WarriorArt(level: Int, celebrate: Boolean = false) {
    val pulse = rememberInfiniteTransition(label = "warrior")
    val glow by pulse.animateFloat(0.75f, 1f,
        infiniteRepeatable(tween(2200, easing = EaseInOutSine),
            RepeatMode.Reverse), label = "glow")
    val bounce by animateFloatAsState(
        if (celebrate) 1.12f else 1f, tween(600), label = "celebrate")
    val gold = level >= 4
    val armor = if (gold) Color(0xFFFFC46B) else Ocean.Orange
    val cloth = Color(0xFF4A3423)
    val skin = Color(0xFFC98A5E)
    Box(Modifier.size(190.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width / 2
            val u = size.minDimension / 100f * bounce
            fun x(v: Float) = cx + v * u
            fun y(v: Float) = size.height / 2 + v * u
            // Aura
            drawCircle(Brush.radialGradient(listOf(
                Ocean.Orange.copy(alpha = (.08f + level * .05f) * glow),
                Color.Transparent)), radius = size.minDimension / 2,
                center = Offset(cx, size.height / 2))
            if (level >= 5) drawCircle(armor.copy(alpha = .55f * glow),
                size.minDimension * .47f,
                center = Offset(cx, size.height / 2),
                style = Stroke(2.dp.toPx()))
            // Cape (Warrior+)
            if (level >= 2) {
                val cape = androidx.compose.ui.graphics.Path().apply {
                    moveTo(x(-16f), y(-18f)); lineTo(x(16f), y(-18f))
                    lineTo(x(24f), y(42f)); lineTo(x(-24f), y(42f)); close()
                }
                drawPath(cape, Color(0xFF7A2E12).copy(alpha = .85f))
            }
            // Legs + boots
            drawLine(cloth, Offset(x(-7f), y(16f)), Offset(x(-9f), y(40f)),
                9f * u, cap = StrokeCap.Round)
            drawLine(cloth, Offset(x(7f), y(16f)), Offset(x(9f), y(40f)),
                9f * u, cap = StrokeCap.Round)
            if (level >= 1) { // greaves
                drawLine(armor, Offset(x(-9f), y(30f)), Offset(x(-9f), y(40f)),
                    10f * u, cap = StrokeCap.Round)
                drawLine(armor, Offset(x(9f), y(30f)), Offset(x(9f), y(40f)),
                    10f * u, cap = StrokeCap.Round)
            }
            // Torso: plain cloth, then chest armor
            val torso = androidx.compose.ui.graphics.Path().apply {
                moveTo(x(-15f), y(-16f)); lineTo(x(15f), y(-16f))
                lineTo(x(11f), y(18f)); lineTo(x(-11f), y(18f)); close()
            }
            drawPath(torso, if (level >= 1) armor.copy(alpha = .92f) else cloth)
            if (level >= 3) drawCircle(Ocean.Bg, 5f * u, Offset(cx, y(-4f)))
            if (level >= 4) drawCircle(armor, 3f * u, Offset(cx, y(-4f)))
            // Belt
            drawLine(Color(0xFF2A1A0D), Offset(x(-12f), y(15f)),
                Offset(x(12f), y(15f)), 5f * u, cap = StrokeCap.Round)
            // Arms
            drawLine(if (level >= 2) armor else skin,
                Offset(x(-15f), y(-13f)), Offset(x(-26f), y(8f)),
                8f * u, cap = StrokeCap.Round)
            drawLine(if (level >= 2) armor else skin,
                Offset(x(15f), y(-13f)), Offset(x(26f), y(8f)),
                8f * u, cap = StrokeCap.Round)
            // Shoulder guards (Knight+)
            if (level >= 3) {
                drawCircle(armor, 8f * u, Offset(x(-17f), y(-15f)))
                drawCircle(armor, 8f * u, Offset(x(17f), y(-15f)))
            }
            // Shield in left hand (Fighter+)
            if (level >= 1) {
                val sh = androidx.compose.ui.graphics.Path().apply {
                    moveTo(x(-38f), y(-2f)); lineTo(x(-20f), y(-2f))
                    lineTo(x(-20f), y(12f))
                    quadraticBezierTo(x(-20f), y(24f), x(-29f), y(28f))
                    quadraticBezierTo(x(-38f), y(24f), x(-38f), y(12f))
                    close()
                }
                drawPath(sh, armor.copy(alpha = .95f))
                drawPath(sh, Ocean.Bg, style = Stroke(1.5f * u))
            }
            // Sword in right hand (Warrior+), flaming at Legend
            if (level >= 2) {
                drawLine(if (level >= 6) Color(0xFFFF6B2B) else Color(0xFFD8DEE6),
                    Offset(x(26f), y(8f)), Offset(x(38f), y(-22f)),
                    4.5f * u, cap = StrokeCap.Round)
                drawLine(armor, Offset(x(21f), y(2f)), Offset(x(31f), y(2f)),
                    3.5f * u, cap = StrokeCap.Round)
            }
            // Head
            drawCircle(skin, 11f * u, Offset(cx, y(-29f)))
            // Helmet (Knight+), crest grows
            if (level >= 3) {
                drawArc(armor, 180f, 180f, true,
                    topLeft = Offset(x(-12f), y(-41f)),
                    size = androidx.compose.ui.geometry.Size(24f * u, 24f * u))
                drawLine(armor, Offset(cx, y(-46f)), Offset(cx, y(-38f)),
                    5f * u, cap = StrokeCap.Round)
            } else if (level >= 1) { // headband
                drawLine(armor, Offset(x(-11f), y(-34f)), Offset(x(11f), y(-34f)),
                    4f * u, cap = StrokeCap.Round)
            }
            // Crown (Legend)
            if (level >= 6) {
                val crown = androidx.compose.ui.graphics.Path().apply {
                    moveTo(x(-10f), y(-42f)); lineTo(x(-10f), y(-50f))
                    lineTo(x(-4f), y(-44f)); lineTo(cx, y(-52f))
                    lineTo(x(4f), y(-44f)); lineTo(x(10f), y(-50f))
                    lineTo(x(10f), y(-42f)); close()
                }
                drawPath(crown, Color(0xFFFFC46B))
            }
            // Eyes
            drawCircle(Color(0xFF1A1005), 1.4f * u, Offset(x(-4f), y(-29f)))
            drawCircle(Color(0xFF1A1005), 1.4f * u, Offset(x(4f), y(-29f)))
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
