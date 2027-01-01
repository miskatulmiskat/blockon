package com.miskatul.blockon

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import com.miskatul.blockon.ui.Ocean
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

data class SimpleTask(val id: Long, val name: String, val atMs: Long, val done: Boolean)

object TaskStore {
    private fun prefs(c: Context) = c.getSharedPreferences("blockon_tasks", Context.MODE_PRIVATE)
    fun load(c: Context): List<SimpleTask> {
        val raw = prefs(c).getString("tasks", "[]") ?: "[]"
        val out = mutableListOf<SimpleTask>()
        try {
            val a = JSONArray(raw)
            for (i in 0 until a.length()) {
                val o = a.getJSONObject(i)
                out.add(SimpleTask(o.getLong("id"), o.getString("name"), o.getLong("at"), o.optBoolean("done")))
            }
        } catch (_: Exception) {}
        return out.sortedBy { it.atMs }
    }
    fun save(c: Context, tasks: List<SimpleTask>) {
        val a = JSONArray()
        tasks.forEach { a.put(JSONObject().put("id", it.id).put("name", it.name).put("at", it.atMs).put("done", it.done)) }
        prefs(c).edit().putString("tasks", a.toString()).apply()
        tasks.filter { !it.done && it.atMs > System.currentTimeMillis() }.forEach { schedule(c, it) }
    }
    private fun schedule(c: Context, t: SimpleTask) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(c, t.id.toInt(),
            Intent(c, TaskReceiver::class.java).putExtra("name", t.name).putExtra("id", t.id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms())
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.atMs, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.atMs, pi)
        } catch (_: Exception) {
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t.atMs, pi) } catch (_: Exception) {}
        }
    }
}

class TaskReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent) {
        val name = intent.getStringExtra("name") ?: "Task"
        val id = intent.getLongExtra("id", 0L)
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel("tasks", "Tasks", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(c, id.toInt(),
            Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        nm.notify(id.toInt(), NotificationCompat.Builder(c, "tasks")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(name)
            .setContentText("Put the phone down. Do the work.")
            .setAutoCancel(true).setContentIntent(open).build())
    }
}

@Composable fun TaskTab(refresh: Int, bump: () -> Unit) {
    val ctx = LocalContext.current
    var tasks by remember(refresh) { mutableStateOf(TaskStore.load(ctx)) }
    var name by remember { mutableStateOf("") }
    var hour by remember { mutableStateOf(20) }
    val fmt = remember { SimpleDateFormat("h:mm a", Locale.US) }
    fun update(next: List<SimpleTask>) { tasks = next; TaskStore.save(ctx, next) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp)) {
        T("Task", 26, Ocean.Text, true)
        Spacer(Modifier.height(4.dp))
        T("${tasks.count { it.done }}/${tasks.size} done", 14, Ocean.Muted)
        Spacer(Modifier.height(16.dp))
        if (tasks.isEmpty()) {
            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Ocean.Card)
                .border(1.dp, Ocean.Border, RoundedCornerShape(24.dp)).padding(22.dp),
                contentAlignment = Alignment.Center) { T("No tasks yet", 15, Ocean.Muted) }
            Spacer(Modifier.height(16.dp))
        }
        tasks.forEach { t ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ocean.Card)
                .border(1.dp, Ocean.Border, RoundedCornerShape(20.dp)).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(34.dp).clip(CircleShape)
                    .background(if (t.done) Ocean.Orange else Ocean.Border)
                    .clickable { update(tasks.map { if (it.id == t.id) it.copy(done = !it.done) else it }) },
                    contentAlignment = Alignment.Center) {
                    if (t.done) Icon(Icons.Filled.Check, "Done", tint = Ocean.OnOrange, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    T(t.name, 16, if (t.done) Ocean.Muted else Ocean.Text, true)
                    T(fmt.format(t.atMs), 13, Ocean.Orange)
                }
                Icon(Icons.Filled.Close, "Delete", tint = Ocean.Muted,
                    modifier = Modifier.size(22.dp).clickable { update(tasks.filter { it.id != t.id }) })
            }
            Spacer(Modifier.height(10.dp))
        }
        Spacer(Modifier.height(8.dp))
        TextFieldOcean("New task", name) { name = it }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("Time", 15, Ocean.Text, true); Spacer(Modifier.width(12.dp))
            listOf(7, 12, 17, 20).forEach { h ->
                val sel = hour == h
                Box(Modifier.clip(RoundedCornerShape(999.dp))
                    .background(if (sel) Ocean.Orange else Ocean.Card)
                    .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                    .clickable { hour = h }.padding(horizontal = 14.dp, vertical = 8.dp)) {
                    T(fmt.format(Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, h); set(Calendar.MINUTE, 0) }.time),
                        13, if (sel) Ocean.OnOrange else Ocean.Muted, sel)
                }
                Spacer(Modifier.width(8.dp))
            }
        }
        Spacer(Modifier.height(16.dp))
        PrimaryBtn("Add task", Modifier.fillMaxWidth(), enabled = name.isNotBlank()) {
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DATE, 1)
            }
            update(tasks + SimpleTask(System.currentTimeMillis(), name.trim(), cal.timeInMillis, false))
            name = ""
        }
    }
}
