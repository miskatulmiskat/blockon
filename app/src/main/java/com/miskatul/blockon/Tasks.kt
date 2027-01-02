package com.miskatul.blockon

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import com.miskatul.blockon.ui.Ocean
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

// Task section: home + notification only. No Focus/blocker touch.
data class SimpleTask(val id: Long, val name: String, val atMs: Long, val done: Boolean,
    val repeat: String = "Once", val lock: Boolean = false, val days: String = "")

object TaskStore {
    fun prefs(c: Context) = c.getSharedPreferences("blockon_tasks", Context.MODE_PRIVATE)
    fun load(c: Context): List<SimpleTask> {
        val out = mutableListOf<SimpleTask>()
        try {
            val a = JSONArray(prefs(c).getString("tasks", "[]") ?: "[]")
            for (i in 0 until a.length()) { val o = a.getJSONObject(i)
                out.add(SimpleTask(o.getLong("id"), o.getString("name"), o.getLong("at"),
                    o.optBoolean("done"), o.optString("repeat", "Once"),
                    o.optBoolean("lock"), o.optString("days"))) }
        } catch (_: Exception) {}
        return out.sortedBy { it.atMs }
    }
    fun save(c: Context, tasks: List<SimpleTask>) {
        val a = JSONArray()
        tasks.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("at", it.atMs)
            .put("done", it.done).put("repeat", it.repeat).put("lock", it.lock).put("days", it.days)) }
        prefs(c).edit().putString("tasks", a.toString()).apply()
        tasks.filter { !it.done && it.atMs > System.currentTimeMillis() }.forEach { schedule(c, it) }
    }
    fun schedule(c: Context, t: SimpleTask) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(c, t.id.toInt(),
            Intent(c, TaskReceiver::class.java).putExtra("name", t.name).putExtra("id", t.id)
                .putExtra("lock", t.lock),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms())
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.atMs, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.atMs, pi)
        } catch (_: Exception) {
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.atMs, pi) } catch (_: Exception) {}
        }
    }
    fun alarm(c: Context, at: Long, code: Int, action: String) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(c, code,
            Intent(c, TaskReceiver::class.java).putExtra("action", action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) } catch (_: Exception) {}
    }
}

class TaskReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val p = TaskStore.prefs(c)
        when (intent.getStringExtra("action")) {
            "done" -> { val id = intent.getLongExtra("id", 0)
                TaskStore.save(c, TaskStore.load(c).map { if (it.id == id) it.copy(done = true) else it })
                c.getSystemService(NotificationManager::class.java)?.cancel(id.toInt()); return }
            "snooze" -> { val id = intent.getLongExtra("id", 0)
                TaskStore.alarm(c, System.currentTimeMillis() + 10 * 60000L, id.toInt() + 7, "task")
                p.edit().putString("snoozeName", intent.getStringExtra("name") ?: "Task").apply()
                c.getSystemService(NotificationManager::class.java)?.cancel(id.toInt()); return }
            "drink" -> { val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(System.currentTimeMillis())
                if (p.getString("waterDay", "") != today) p.edit().putString("waterDay", today).putInt("waterMl", 0).apply()
                p.edit().putInt("waterMl", p.getInt("waterMl", 0) + 250).apply()
                c.getSystemService(NotificationManager::class.java)?.cancel(991); return }
            "water" -> { notify(c, 991, "Water", "Drink water", drink = true)
                val h = p.getInt("waterEveryH", 0)
                if (h > 0) TaskStore.alarm(c, System.currentTimeMillis() + h * 3600000L, 991, "water")
                return }
            "habit" -> { notify(c, 992, "Habit check-in", "Still clean today?")
                TaskStore.alarm(c, System.currentTimeMillis() + 86400000L, 992, "habit"); return }
        }
        val name = intent.getStringExtra("name") ?: p.getString("snoozeName", "Task") ?: "Task"
        notify(c, intent.getLongExtra("id", 990).toInt(), name,
            "Put the phone down. Do the work.", taskId = intent.getLongExtra("id", 0))
    }
    private fun notify(c: Context, id: Int, title: String, text: String,
                       taskId: Long = 0, drink: Boolean = false) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel("tasks", "Tasks", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(c, id,
            Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val b = NotificationCompat.Builder(c, "tasks")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(text)
            .setAutoCancel(true).setContentIntent(open)
        if (taskId != 0L) {
            fun act(a: String, code: Int) = PendingIntent.getBroadcast(c, code,
                Intent(c, TaskReceiver::class.java).putExtra("action", a)
                    .putExtra("id", taskId).putExtra("name", title),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            b.addAction(0, "Done", act("done", id + 1))
            b.addAction(0, "Snooze 10m", act("snooze", id + 2))
        }
        if (drink) b.addAction(0, "I drink +250ml", PendingIntent.getBroadcast(c, 993,
            Intent(c, TaskReceiver::class.java).putExtra("action", "drink"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        nm.notify(id, b.build())
    }
}

@Composable private fun Chip(label: String, sel: Boolean, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(999.dp))
        .background(if (sel) Ocean.Orange else Ocean.Card)
        .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
        .clickable { onClick() }.padding(horizontal = 13.dp, vertical = 8.dp)) {
        T(label, 13, if (sel) Ocean.OnOrange else Ocean.Muted, sel)
    }
}

@Composable private fun MiniCard(title: String, sub: String, dot: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val icon = when (title) { "Namaz" -> "☾"; "Habit" -> "🛡"; "Water" -> "💧"; else -> "✓" }
    Column(modifier.clip(RoundedCornerShape(20.dp)).background(Ocean.Card)
        .border(1.dp, Ocean.Border, RoundedCornerShape(20.dp))
        .clickable { onClick() }.padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        T(icon, 22, Ocean.Orange, true); Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            T(title, 15, Ocean.Text, true)
            if (dot) { Spacer(Modifier.width(6.dp))
                Box(Modifier.size(8.dp).clip(CircleShape).background(Color(0xFF22C55E))) }
        }
        Spacer(Modifier.height(4.dp)); T(sub, 13, Ocean.Orange)
    }
}

@Composable fun TaskTab(refresh: Int, bump: () -> Unit) {
    val ctx = LocalContext.current
    val p = remember { TaskStore.prefs(ctx) }
    var tick by remember(refresh) { mutableStateOf(0) }
    var tasks by remember(refresh, tick) { mutableStateOf(TaskStore.load(ctx)) }
    var panel by remember { mutableStateOf("") }
    var showForm by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf("Today") } // habit | water | report | namaz
    var name by remember { mutableStateOf("") }
    var hour by remember { mutableStateOf(20) }
    var repeat by remember { mutableStateOf("Once") }
    var lock by remember { mutableStateOf(false) }
    var days by remember { mutableStateOf(setOf<String>()) }
    val fmt = remember { SimpleDateFormat("h:mm a", Locale.US) }
    val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(System.currentTimeMillis())
    if (p.getString("waterDay", "") != today)
        p.edit().putString("waterDay", today).putInt("waterMl", 0).apply()
    val waterMl = p.getInt("waterMl", 0)
    val waterTarget = p.getInt("waterTargetMl", 2500)
    val habitStart = p.getLong("habitStartMs", 0L)
    val habitDay = if (habitStart == 0L) 0
        else ((System.currentTimeMillis() - habitStart) / 86400000L).toInt()
    val prayers = listOf("Fajr" to "5:15 AM", "Dhuhr" to "1:30 PM", "Asr" to "4:30 PM",
        "Maghrib" to "6:05 PM", "Isha" to "8:00 PM")
    val prayed = (p.getString("prayed_$today", "") ?: "").split(",").filter { it.isNotBlank() }.toSet()
    fun update(next: List<SimpleTask>) { tasks = next; TaskStore.save(ctx, next) }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("Tasks", 26, Ocean.Text, true); Spacer(Modifier.weight(1f))
            Chip("Report", panel == "report") { panel = if (panel == "report") "" else "report" }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MiniCard("Namaz", "${prayed.size}/5 today", prayed.isNotEmpty(), Modifier.weight(1f)) {
                panel = if (panel == "namaz") "" else "namaz" }
            MiniCard("Habit", if (habitStart == 0L) "Start" else "Day $habitDay",
                habitStart != 0L, Modifier.weight(1f)) {
                panel = if (panel == "habit") "" else "habit" }
            MiniCard("Water", "%.2f/%.1fL".format(waterMl / 1000f, waterTarget / 1000f),
                waterMl > 0, Modifier.weight(1f)) {
                panel = if (panel == "water") "" else "water" }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Today", "Upcoming", "Done").forEach { t -> Chip(t, tab == t) { tab = t } }
        }
        Spacer(Modifier.height(14.dp))
        when (panel) {
            "namaz" -> Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
                .background(Ocean.Card).border(1.dp, Ocean.Border, RoundedCornerShape(20.dp)).padding(16.dp)) {
                prayers.forEach { (n, t) ->
                    Row(Modifier.fillMaxWidth().clickable {
                        val next = if (n in prayed) prayed - n else prayed + n
                        p.edit().putString("prayed_$today", next.joinToString(",")).apply(); tick++
                    }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(26.dp).clip(CircleShape)
                            .background(if (n in prayed) Color(0xFF22C55E) else Ocean.Border),
                            contentAlignment = Alignment.Center) {
                            if (n in prayed) Icon(Icons.Filled.Check, n, tint = Color.White, modifier = Modifier.size(16.dp)) }
                        Spacer(Modifier.width(12.dp)); T(n, 16, Ocean.Text, true)
                        Spacer(Modifier.weight(1f)); T(t, 14, Ocean.Orange)
                    }
                }
            }
            "water" -> WaterPanel(p, waterMl, waterTarget) { tick++ }
            "habit" -> HabitPanel(p, habitStart, habitDay, ctx) { tick++ }
            "report" -> ReportPanel(tasks, waterMl, waterTarget, habitDay, prayed.size)
        }
        if (panel.isNotEmpty()) Spacer(Modifier.height(14.dp))
        val shownTasks = tasks.filter { when (tab) { "Done" -> it.done; "Upcoming" -> !it.done && it.atMs > System.currentTimeMillis() + 86400000L; else -> !it.done } }
        if (shownTasks.isEmpty() && panel.isEmpty()) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ocean.Card)
                .border(1.dp, Ocean.Border, RoundedCornerShape(20.dp)).padding(18.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                T("No tasks yet", 16, Ocean.Text, true)
                Spacer(Modifier.height(4.dp))
                T("Put the phone down. Do the work.", 13, Ocean.Muted)
            }
            Spacer(Modifier.height(14.dp))
        }
        shownTasks.forEach { t ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ocean.Card)
                .border(1.dp, Ocean.Border, RoundedCornerShape(20.dp)).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).clip(CircleShape)
                    .background(if (t.done) Ocean.Orange else Ocean.Border)
                    .clickable { update(tasks.map { if (it.id == t.id) it.copy(done = !it.done) else it }) },
                    contentAlignment = Alignment.Center) {
                    if (t.done) Icon(Icons.Filled.Check, "Done", tint = Ocean.OnOrange, modifier = Modifier.size(20.dp)) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    T(t.name, 16, if (t.done) Ocean.Muted else Ocean.Text, true)
                    T(fmt.format(t.atMs) + (if (t.repeat != "Once") " · ${t.repeat}" else "") +
                        (if (t.lock) " · Lock" else ""), 13, Ocean.Orange)
                }
                Icon(Icons.Filled.Close, "Delete", tint = Ocean.Muted,
                    modifier = Modifier.size(22.dp).clickable { update(tasks.filter { it.id != t.id }) })
            }
            Spacer(Modifier.height(10.dp))
        }
        if (showForm) {
        Spacer(Modifier.height(8.dp))
        TextFieldOcean("New task", name) { name = it }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(7, 12, 17, 20).forEach { h ->
                Chip(fmt.format(Calendar.getInstance().apply {
                    set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, 0) }.time), hour == h) { hour = h } }
            Chip("Custom $hour:00", hour !in listOf(7, 12, 17, 20)) { hour = (hour + 1) % 24 }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Once", "Daily", "Select days").forEach { r -> Chip(r, repeat == r) { repeat = r } }
        }
        if (repeat == "Select days") {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Sat", "Sun", "Mon", "Tue", "Wed", "Thu", "Fri").forEach { d ->
                    Chip(d, d in days) { days = if (d in days) days - d else days + d } }
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("Lock reminder", 15, Ocean.Text, true); Spacer(Modifier.weight(1f))
            OceanSwitch(lock) { lock = it }
        }
        Spacer(Modifier.height(16.dp))
        PrimaryBtn("+ Add task", Modifier.fillMaxWidth(), enabled = name.isNotBlank()) {
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DATE, 1)
            }
            update(tasks + SimpleTask(System.currentTimeMillis(), name.trim(),
                cal.timeInMillis, false, repeat, lock, days.joinToString(",")))
            name = ""; showForm = false
        }
        }
        Spacer(Modifier.height(90.dp))
    }
    Box(Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 18.dp)
        .clip(RoundedCornerShape(999.dp)).background(Ocean.Orange)
        .clickable { showForm = !showForm }.padding(horizontal = 20.dp, vertical = 14.dp)) {
        T(if (showForm) "✕ Close" else "+ Add task", 15, Ocean.OnOrange, true)
    }
    }
}

@Composable private fun WaterPanel(p: android.content.SharedPreferences, ml: Int, target: Int, refresh: () -> Unit) {
    var custom by remember { mutableStateOf("") }
    val frac by animateFloatAsState((ml.toFloat() / target).coerceIn(0f, 1f), label = "water")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ocean.Card)
        .border(1.dp, Ocean.Border, RoundedCornerShape(20.dp)).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.width(110.dp).height(150.dp).clip(RoundedCornerShape(18.dp))
            .border(2.dp, Ocean.Border, RoundedCornerShape(18.dp)), contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(frac).background(Color(0xFF2563EB)))
            T("${(frac * 100).toInt()}%", 20, Ocean.Text, true, Modifier.align(Alignment.Center))
        }
        Spacer(Modifier.height(8.dp))
        T("%.2fL / %.1fL".format(ml / 1000f, target / 1000f), 15, Ocean.Orange, true)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(250, 500, 1000).forEach { a -> Chip("+$a ml", false) {
                p.edit().putInt("waterMl", ml + a).apply(); refresh() } }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { TextFieldOcean("Custom ml", custom) { custom = it } }
            Spacer(Modifier.width(10.dp))
            Chip("Add", false) { val a = custom.toIntOrNull() ?: 0
                if (a > 0) { p.edit().putInt("waterMl", ml + a).apply(); custom = ""; refresh() } }
        }
        Spacer(Modifier.height(12.dp))
        T("Daily target", 14, Ocean.Text, true); Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(2000, 2500, 3000).forEach { t ->
                Chip("%.1fL".format(t / 1000f), target == t) {
                    p.edit().putInt("waterTargetMl", t).apply(); refresh() } }
        }
        Spacer(Modifier.height(12.dp))
        T("Reminder", 14, Ocean.Text, true); Spacer(Modifier.height(8.dp))
        val every = p.getInt("waterEveryH", 0)
        val ctx = LocalContext.current
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0, 1, 2, 3, 4).forEach { h ->
                Chip(if (h == 0) "Off" else "${h}h", every == h) {
                    p.edit().putInt("waterEveryH", h).apply()
                    if (h > 0) TaskStore.alarm(ctx, System.currentTimeMillis() + h * 3600000L, 991, "water")
                    refresh() } }
        }
    }
}

@Composable private fun HabitPanel(p: android.content.SharedPreferences, start: Long, day: Int,
                               ctx: Context, refresh: () -> Unit) {
    var note by remember { mutableStateOf("") }
    var slipping by remember { mutableStateOf(false) }
    val missions = listOf(3, 7, 10, 15, 30, 90)
    val claimed = p.getInt("habitClaimed", 0)
    val level = when { day >= 90 -> "Legend"; day >= 60 -> "Guardian"; day >= 30 -> "Champion"
        day >= 15 -> "Knight"; day >= 7 -> "Warrior"; day >= 3 -> "Fighter"; else -> "Weak" }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ocean.Card)
        .border(1.dp, Ocean.Border, RoundedCornerShape(20.dp)).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(96.dp).clip(CircleShape).background(Ocean.Border)
            .border(2.dp, Ocean.Orange, CircleShape), contentAlignment = Alignment.Center) {
            T(level.take(1), 40, Ocean.Orange, true) }
        Spacer(Modifier.height(8.dp)); T(level, 18, Ocean.Text, true)
        T(if (start == 0L) "Timer not started" else "Day $day", 15, Ocean.Orange, true)
        Spacer(Modifier.height(12.dp))
        if (start == 0L) PrimaryBtn("Start timer", Modifier.fillMaxWidth()) {
            p.edit().putLong("habitStartMs", System.currentTimeMillis()).apply()
            val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 21)
                set(Calendar.MINUTE, 0); if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DATE, 1) }
            TaskStore.alarm(ctx, cal.timeInMillis, 992, "habit"); refresh()
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                missions.forEach { m ->
                    val done = m <= claimed; val next = missions.firstOrNull { it > claimed } == m
                    Chip(if (done) "$m ✓" else if (next) "$m" else "$m 🔒", done) {
                        if (next && day >= m) { p.edit().putInt("habitClaimed", m).apply(); refresh() } }
                }
            }
            Spacer(Modifier.height(8.dp))
            T("Tap mission to claim when reached", 12, Ocean.Muted)
            Spacer(Modifier.height(12.dp))
            if (!slipping) GhostBtn("I slipped", Modifier.fillMaxWidth()) { slipping = true }
            else {
                TextFieldOcean("Why? (required)", note) { note = it }
                Spacer(Modifier.height(10.dp))
                PrimaryBtn("Restart", Modifier.fillMaxWidth(), enabled = note.isNotBlank()) {
                    val hist = (p.getString("habitHistory", "") ?: "") +
                        "\n${SimpleDateFormat("d MMM", Locale.US).format(System.currentTimeMillis())} · Day $day · ${note.trim()}"
                    p.edit().putString("habitHistory", hist.trim())
                        .putLong("habitStartMs", 0L).putInt("habitClaimed", 0).apply()
                    slipping = false; note = ""; refresh()
                }
            }
        }
        val hist = p.getString("habitHistory", "") ?: ""
        if (hist.isNotBlank()) { Spacer(Modifier.height(12.dp))
            T("History", 14, Ocean.Text, true); T(hist, 13, Ocean.Muted) }
    }
}

@Composable private fun ReportPanel(tasks: List<SimpleTask>, waterMl: Int, target: Int,
                                habitDay: Int, prayed: Int) {
    var range by remember { mutableStateOf("Daily") }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ocean.Card)
        .border(1.dp, Ocean.Border, RoundedCornerShape(20.dp)).padding(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Daily", "Weekly", "Monthly").forEach { r -> Chip(r, range == r) { range = r } }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MiniCard("Namaz", "$prayed/5", prayed > 0, Modifier.weight(1f)) {}
            MiniCard("Tasks", "${tasks.count { it.done }}/${tasks.size}",
                tasks.any { it.done }, Modifier.weight(1f)) {}
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            MiniCard("Habit", "Day $habitDay", habitDay > 0, Modifier.weight(1f)) {}
            MiniCard("Water", "%.2f/%.1fL".format(waterMl / 1000f, target / 1000f),
                waterMl > 0, Modifier.weight(1f)) {}
        }
    }
}
