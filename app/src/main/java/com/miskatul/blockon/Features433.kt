package com.miskatul.blockon

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.MediaStore
import android.provider.Settings
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.FileProvider
import com.miskatul.blockon.ui.Ocean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.zip.CRC32
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * v4.33 feature helpers (12 selected features). New file only: nothing
 * here changes existing behaviour until the coordinator wires the hooks.
 *
 * Theme: Ocean colours only, flat compact cards, English, little text.
 * No new dependency, no INTERNET permission. All state lives in the
 * existing "blockon" prefs under f433_ keys, so backup export already
 * carries it (generic bool/int/string/set keys pass import validation).
 *
 * Coordinator wiring summary (details in each section):
 *  - Services.kt showBlock(): BlockAttempts.recordBlockAttempt(this, key, reason)
 *  - Shield tab: ShieldHealthCard(), SmartSuggestionCard(), WindDownCard()
 *  - Stats tab: FocusScoreCard(), BlockAttemptsCard(), StreakFreezeCard(),
 *    MonthlyReportCard(), FriendChallengeCard()
 *  - Settings: MorningReportRow(), RevisionReminderRow(), FlipToFocusRow()
 *  - Routine editor: WindDownRow(...) + WindDown.setForRoutine(...)
 *  - Study/task finish: RevisionReminder.schedule(...)
 *  - BlockOnReceiver boot branch + MainActivity onCreate: Features433.onBoot/onAppOpen
 *  - AndroidManifest: QuickFocusTileService (QuickTile.kt),
 *    Features433Receiver and FlipToFocusService (XML in the report).
 */
object Features433 {
    /** Call from the boot/user-present branch of BlockOnReceiver. */
    fun onBoot(c: Context) {
        try { MorningReport.schedule(c) } catch (_: Exception) {}
        try { RevisionReminder.rescheduleAll(c) } catch (_: Exception) {}
        try { FlipToFocus.sync(c) } catch (_: Exception) {}
        try { StreakFreeze.maybeAutoFreeze(c) } catch (_: Exception) {}
        try { QuickFocusTileService.requestUpdate(c) } catch (_: Exception) {}
    }

    /** Call when MainActivity opens: re-arms alarms an OEM may have
     *  dropped and applies a due streak freeze. Cheap and idempotent. */
    fun onAppOpen(c: Context) = onBoot(c)
}

// ---------- shared small helpers ----------

private fun f433DayStart(ms: Long): Long = Calendar.getInstance().apply {
    timeInMillis = ms
    set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun f433AddDays(ms: Long, days: Int): Long =
    Calendar.getInstance().apply { timeInMillis = ms; add(Calendar.DATE, days) }.timeInMillis

private fun f433DayKeyOffset(offset: Int): String =
    Prefs.dayKey(f433AddDays(System.currentTimeMillis(), offset))

/** Exact alarm when allowed, inexact otherwise — same pattern as
 *  Prefs.scheduleRoutines / scheduleSessionEnd. */
internal object F433Alarms {
    fun set(c: Context, code: Int, atMs: Long, intent: Intent) {
        if (atMs <= System.currentTimeMillis()) return
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            c, code, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms())
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
        } catch (_: SecurityException) {
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi) }
            catch (_: Exception) {}
        } catch (_: Exception) {}
    }

    fun cancel(c: Context, code: Int, intent: Intent) {
        try {
            val am = c.getSystemService(AlarmManager::class.java) ?: return
            am.cancel(PendingIntent.getBroadcast(
                c, code, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        } catch (_: Exception) {}
    }
}

@Composable private fun F433Title(icon: ImageVector, title: String, trailing: String = "") {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp))
            .background(Ocean.Orange.copy(alpha = .14f))
            .border(1.dp, Ocean.Border, RoundedCornerShape(11.dp)),
            contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = Ocean.Orange, modifier = Modifier.size(19.dp))
        }
        Spacer(Modifier.width(10.dp))
        T(title, 16, Ocean.Text, true, Modifier.weight(1f))
        if (trailing.isNotBlank()) T(trailing, 13, Ocean.Orange, true)
    }
}

@Composable private fun F433Bar(frac: Float, deep: Boolean = false) {
    Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(99.dp))
        .background(Ocean.Bg)) {
        if (frac > 0f) Box(Modifier.fillMaxWidth(frac.coerceIn(0f, 1f)).fillMaxHeight()
            .clip(RoundedCornerShape(99.dp))
            .background(SolidColor(if (deep) Ocean.DeepOrange else Ocean.Orange)))
    }
}

/** Settings-style switch row shared by the toggle features. */
@Composable private fun F433SwitchRow(title: String, sub: String,
                                   checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            T(title, 16, Ocean.Text, true)
            if (sub.isNotBlank()) T(sub, 12, Ocean.Muted)
        }
        OceanSwitch(checked, onChange)
    }
}

// =====================================================================
// 1) Block attempts stats
// =====================================================================

data class BlockAttemptStat(
    val key: String,          // package, host, or "reels"
    val label: String,
    val today: Int,
    val week: Int,
    val topReason: String
)

/**
 * Counts every time an app/site/Reels surface is actually blocked.
 * Storage: one flat JSON per day, "f433_blockAttempts_yyyy-MM-dd":
 * {"pkg|reason": count}. Kept 35 days, pruned once a day.
 *
 * Integration (one line, covers session/study/routine/limit/cycle/
 * website/reels): in BlockOnAccessibilityService.showBlock(), after
 * the throttle lines, call
 *   BlockAttempts.recordBlockAttempt(this, key, reason)
 * Also in BlockerHeartbeat.backupEnforce() just before startActivity,
 * so attempts still count while the accessibility service is dead.
 * relaunchSession() is a Home/Recents return, not an app attempt —
 * deliberately not counted. The 10s dedupe below stops the watchdog
 * re-firing showBlock() for the same app inflating the count; a real
 * retry after 10s counts again, which is the point of the stat.
 */
object BlockAttempts {
    private const val PREFIX = "f433_blockAttempts_"
    private const val DEDUPE_MS = 10_000L

    @Synchronized
    fun recordBlockAttempt(c: Context, pkg: String, reason: String): Boolean {
        val key = pkg.trim()
        if (key.isEmpty() || key == c.packageName ||
            key.startsWith("com.android.systemui")) return false
        val now = System.currentTimeMillis()
        val stamp = "$key|$reason"
        if (Prefs.getStr(c, "f433_blockLast") == stamp &&
            now - Prefs.getLong(c, "f433_blockLastAt") < DEDUPE_MS) return false
        val dayKey = PREFIX + Prefs.dayKey(now)
        val o = try { JSONObject(Prefs.getStr(c, dayKey, "{}")) }
                catch (_: Exception) { JSONObject() }
        o.put(stamp, o.optInt(stamp, 0).coerceAtLeast(0) + 1)
        Prefs.p(c).edit().putString(dayKey, o.toString())
            .putString("f433_blockLast", stamp).putLong("f433_blockLastAt", now)
            .apply()
        prune(c)
        return true
    }

    private fun prune(c: Context) {
        val today = Prefs.dayKey(System.currentTimeMillis())
        if (Prefs.getStr(c, "f433_blockPruneDay") == today) return
        try {
            val cutoff = Prefs.dayKey(f433AddDays(System.currentTimeMillis(), -35))
            val e = Prefs.p(c).edit()
            for (k in Prefs.p(c).all.keys.toList())
                if (k.startsWith(PREFIX) && k.removePrefix(PREFIX) < cutoff) e.remove(k)
            e.putString("f433_blockPruneDay", today).apply()
        } catch (_: Exception) {}
    }

    private fun dayMap(c: Context, dayKey: String): Map<String, Int> {
        val out = mutableMapOf<String, Int>()
        try {
            val o = JSONObject(Prefs.getStr(c, PREFIX + dayKey, "{}"))
            o.keys().forEach { k -> out[k] = o.optInt(k, 0).coerceAtLeast(0) }
        } catch (_: Exception) {}
        return out
    }

    fun countOnDay(c: Context, dayKey: String): Int = dayMap(c, dayKey).values.sum()

    fun total(c: Context, days: Int): Int =
        (0 until days.coerceAtLeast(1)).sumOf { countOnDay(c, f433DayKeyOffset(-it)) }

    fun reasonLabel(reason: String): String = when (reason) {
        "session" -> "Focus"
        "study" -> "Study"
        "routine" -> "Routine"
        "limit" -> "Daily limit"
        "cycle" -> "Cycle pause"
        "website" -> "Website"
        "reels" -> "Reels / Shorts"
        else -> reason.replaceFirstChar { it.uppercase() }
    }

    /** Top blocked apps/sites over the last [days] days, most first. */
    fun stats(c: Context, days: Int = 7): List<BlockAttemptStat> {
        val span = days.coerceIn(1, 35)
        val perKey = mutableMapOf<String, Int>()       // key -> count in span
        val perReason = mutableMapOf<String, MutableMap<String, Int>>()
        for (off in 0 until span) {
            for ((stamp, n) in dayMap(c, f433DayKeyOffset(-off))) {
                val key = stamp.substringBeforeLast("|")
                val reason = stamp.substringAfterLast("|", "")
                perKey[key] = (perKey[key] ?: 0) + n
                val rm = perReason.getOrPut(key) { mutableMapOf() }
                rm[reason] = (rm[reason] ?: 0) + n
            }
        }
        val todayMap = dayMap(c, f433DayKeyOffset(0))
        fun todayOf(key: String) = todayMap.entries
            .filter { it.key.substringBeforeLast("|") == key }.sumOf { it.value }
        return perKey.entries.sortedByDescending { it.value }.map { (key, n) ->
            BlockAttemptStat(
                key = key,
                label = when (key) {
                    "reels" -> "Reels / Shorts"
                    else -> Apps.label(c, key) // host keys fall back to the host
                },
                today = todayOf(key),
                week = n,
                topReason = perReason[key]?.maxByOrNull { it.value }?.key ?: ""
            )
        }
    }
}

/** Stats card: top blocked apps, Today / Week. */
@Composable fun BlockAttemptsCard(refresh: Int = 0) {
    val ctx = LocalContext.current
    var resumeTick by remember { mutableStateOf(0) }
    OnResumeEffect { resumeTick++ }
    var period by remember { mutableStateOf("Today") }
    val days = if (period == "Today") 1 else 7
    val rows = remember(refresh, resumeTick, period) { BlockAttempts.stats(ctx, days) }
    val total = rows.sumOf { if (days == 1) it.today else it.week }
    val maxN = rows.maxOfOrNull { if (days == 1) it.today else it.week } ?: 1
    OceanCard {
        F433Title(Icons.Filled.Block, "Block attempts", "$total")
        Spacer(Modifier.height(10.dp))
        Seg(listOf("Today", "Week"), period) { period = it }
        Spacer(Modifier.height(8.dp))
        if (rows.isEmpty() || total == 0) T("Nothing blocked yet. Good.", 13, Ocean.Muted)
        rows.filter { (if (days == 1) it.today else it.week) > 0 }.take(5).forEach { r ->
            val n = if (days == 1) r.today else r.week
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                val hasIcon = remember(r.key) { Apps.icon(ctx, r.key) != null }
                if (hasIcon) AppIcon(r.key, 32)
                else Box(Modifier.size(32.dp).clip(RoundedCornerShape(10.dp))
                    .background(Ocean.Bg).border(1.dp, Ocean.Border, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Block, null, tint = Ocean.Orange,
                        modifier = Modifier.size(17.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    T(r.label, 14, Ocean.Text, true)
                    T(BlockAttempts.reasonLabel(r.topReason), 11, Ocean.Muted)
                    Spacer(Modifier.height(4.dp))
                    F433Bar(n.toFloat() / maxN.coerceAtLeast(1))
                }
                Spacer(Modifier.width(10.dp))
                T("$n", 16, Ocean.Orange, true)
            }
        }
    }
}

// =====================================================================
// 3) Shield health check  (2 = Quick Settings tile, in QuickTile.kt)
// =====================================================================

data class ShieldHealthItem(
    val id: String,
    val label: String,
    val ok: Boolean,
    val fixIntent: Intent
)

/**
 * One place that says whether every permission Shield depends on is
 * still on, with the exact Settings screen that fixes each one.
 * Reuses Perms.* so it can never disagree with Settings/onboarding.
 */
object ShieldHealth {
    fun items(c: Context): List<ShieldHealthItem> {
        val pkgUri = Uri.parse("package:" + c.packageName)
        return listOf(
            ShieldHealthItem("accessibility", "Accessibility", Perms.accessibility(c),
                Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)),
            ShieldHealthItem("usage", "Usage access", Perms.usage(c),
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)),
            ShieldHealthItem("overlay", "Display over other apps", Perms.overlay(c),
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri)),
            ShieldHealthItem("notifications", "Notifications", Perms.notifications(c),
                if (Build.VERSION.SDK_INT >= 26)
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)
                else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)),
            ShieldHealthItem("alarms", "Alarms and reminders", Perms.alarms(c),
                if (Build.VERSION.SDK_INT >= 31)
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkgUri)
                else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)),
            ShieldHealthItem("battery", "Battery unrestricted", Perms.battery(c),
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri)),
            ShieldHealthItem("deviceAdmin", "Uninstall protection", Perms.deviceAdmin(c),
                Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                    .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN,
                        ComponentName(c, BlockOnDeviceAdminReceiver::class.java))
                    .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                        "Stops BlockOn being uninstalled during a lock."))
        )
    }

    fun missing(c: Context): List<ShieldHealthItem> = items(c).filter { !it.ok }
    fun allOk(c: Context): Boolean = items(c).all { it.ok }

    /** Open the fix screen; fall back to BlockOn's app-info page on
     *  OEMs that hide the direct screen. */
    fun openFix(c: Context, item: ShieldHealthItem) {
        try {
            c.startActivity(item.fixIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            try {
                c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:" + c.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: Exception) { toast(c, "Open Settings to fix ${item.label}") }
        }
    }
}

/** Shield card: one quiet line when healthy, Fix rows when not.
 *  Put at the top of ShieldTab (replaces/augments the current
 *  "Blocking is off" warning card). */
@Composable fun ShieldHealthCard(refresh: Int = 0) {
    val ctx = LocalContext.current
    var resumeTick by remember { mutableStateOf(0) }
    OnResumeEffect { resumeTick++ } // re-check after returning from Settings
    val items = remember(refresh, resumeTick) { ShieldHealth.items(ctx) }
    val okCount = items.count { it.ok }
    val missing = items.filter { !it.ok }
    OceanCard {
        F433Title(
            if (missing.isEmpty()) Icons.Filled.Shield else Icons.Filled.Warning,
            if (missing.isEmpty()) "Shield healthy" else "Shield needs fixing",
            "$okCount/${items.size}")
        if (missing.isEmpty()) {
            Spacer(Modifier.height(4.dp))
            T("All permissions on.", 12, Ocean.Muted)
        } else {
            Spacer(Modifier.height(6.dp))
            missing.forEach { item ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Warning, null, tint = Ocean.DeepOrange,
                        modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(9.dp))
                    T(item.label, 14, Ocean.Text, true, Modifier.weight(1f))
                    SmallBtn("Fix", Ocean.Orange) { ShieldHealth.openFix(ctx, item) }
                }
            }
        }
    }
}

// =====================================================================
// 4) Revision reminder (1 / 3 / 7 days, spaced repetition)
// =====================================================================

data class RevisionPlan(
    val id: String,
    val title: String,
    val dueMs: Long,
    val offsetDays: Int,
    val viaTask: Boolean
)

/**
 * After studying something, remind again in 1, 3 and 7 days (09:00).
 *
 * Task-section merge, no duplicates: pass [taskHook] and it is asked
 * to create a revision task for each due date. If it returns true the
 * task owns the reminder (its own alert fires) and no notification
 * alarm is armed here; if it returns false (or no hook is passed) a
 * plain notification alarm is armed instead. Either way the plan is
 * stored once under a deterministic id (taskId/title + offset + study
 * day), so calling schedule() twice for the same study never doubles.
 *
 * Integration: call after a study save / session finish / manual add,
 * or when a study task is completed:
 *   RevisionReminder.schedule(ctx, title, taskId = task.id.toString(),
 *       taskHook = { t, due, rid -> TaskStore.addRevision(t, due, rid) })
 */
object RevisionReminder {
    const val ACTION = "com.miskatul.blockon.F433_REVISION"
    private const val KEY = "f433_revisions"
    val OFFSETS = listOf(1, 3, 7)

    fun isEnabled(c: Context) = Prefs.getBool(c, "f433_revisionOn", true)
    fun setEnabled(c: Context, on: Boolean) = Prefs.setBool(c, "f433_revisionOn", on)

    /** Due instants for a study finished at [baseMs]: +1/+3/+7 days
     *  at [hour]:00. Offsets already in the past are skipped. */
    fun dueDates(baseMs: Long, hour: Int = 9): List<Pair<Int, Long>> {
        val now = System.currentTimeMillis()
        return OFFSETS.map { off ->
            val due = Calendar.getInstance().apply {
                timeInMillis = f433AddDays(f433DayStart(baseMs), off)
                set(Calendar.HOUR_OF_DAY, hour.coerceIn(0, 23))
            }.timeInMillis
            off to due
        }.filter { it.second > now }
    }

    private fun load(c: Context): MutableList<RevisionPlan> {
        val out = mutableListOf<RevisionPlan>()
        try {
            val a = JSONArray(Prefs.getStr(c, KEY, "[]"))
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                out.add(RevisionPlan(o.optString("id"), o.optString("title"),
                    o.optLong("due"), o.optInt("off"), o.optBoolean("task")))
            }
        } catch (_: Exception) {}
        return out
    }

    private fun save(c: Context, list: List<RevisionPlan>) {
        val a = JSONArray()
        list.sortedBy { it.dueMs }.take(120).forEach { p ->
            a.put(JSONObject().put("id", p.id).put("title", p.title.take(80))
                .put("due", p.dueMs).put("off", p.offsetDays).put("task", p.viaTask))
        }
        Prefs.setStr(c, KEY, a.toString())
    }

    private fun alarmIntent(c: Context, p: RevisionPlan): Intent =
        Intent(c, Features433Receiver::class.java).setAction(ACTION)
            .putExtra("revisionId", p.id).putExtra("revisionTitle", p.title)

    private fun alarmCode(id: String) = 21000 + (id.hashCode() and 0x3FFF)

    fun schedule(
        c: Context,
        title: String,
        taskId: String? = null,
        baseMs: Long = System.currentTimeMillis(),
        hour: Int = 9,
        taskHook: ((title: String, dueMs: Long, revisionId: String) -> Boolean)? = null
    ): List<RevisionPlan> {
        if (!isEnabled(c)) return emptyList()
        val cleanTitle = title.trim().ifBlank { "Revision" }.take(80)
        val baseId = (taskId?.takeIf { it.isNotBlank() }
            ?: ("t" + cleanTitle.lowercase().hashCode().toString()))
        val studyDay = Prefs.dayKey(baseMs)
        val plans = load(c)
        val made = mutableListOf<RevisionPlan>()
        for ((off, due) in dueDates(baseMs, hour)) {
            val id = "$baseId:$off:$studyDay"
            if (plans.any { it.id == id }) continue // already planned: no duplicate
            val viaTask = try { taskHook?.invoke(cleanTitle, due, id) == true }
                          catch (_: Exception) { false }
            val plan = RevisionPlan(id, cleanTitle, due, off, viaTask)
            plans.add(plan); made.add(plan)
            if (!viaTask) F433Alarms.set(c, alarmCode(id), due, alarmIntent(c, plan))
        }
        save(c, plans)
        return made
    }

    /** Cancel every pending revision for a task (or title hash id). */
    fun cancel(c: Context, taskId: String) {
        val plans = load(c)
        plans.filter { it.id.startsWith("$taskId:") }.forEach {
            if (!it.viaTask) F433Alarms.cancel(c, alarmCode(it.id), alarmIntent(c, it))
        }
        save(c, plans.filterNot { it.id.startsWith("$taskId:") })
    }

    fun pending(c: Context): List<RevisionPlan> =
        load(c).filter { it.dueMs > System.currentTimeMillis() }.sortedBy { it.dueMs }

    /** Alarm fired: notify once, drop the plan. */
    fun onAlarm(c: Context, id: String, title: String) {
        save(c, load(c).filterNot { it.id == id })
        if (!isEnabled(c)) return
        Notify.show(c, 43310, "Revision time",
            title.ifBlank { "Revise what you studied" }, high = true)
    }

    /** Re-arm after boot / app open. A reminder missed by <12h (phone
     *  off) is shown now; older ones are dropped, never spammed. */
    fun rescheduleAll(c: Context) {
        val now = System.currentTimeMillis()
        val keep = mutableListOf<RevisionPlan>()
        for (p in load(c)) {
            when {
                p.viaTask -> if (p.dueMs > now - 7 * 86400000L) keep.add(p)
                p.dueMs > now -> { keep.add(p)
                    F433Alarms.set(c, alarmCode(p.id), p.dueMs, alarmIntent(c, p)) }
                now - p.dueMs < 12 * 3600000L -> onAlarm(c, p.id, p.title)
                else -> Unit // too old: drop silently
            }
        }
        save(c, keep)
    }
}

/** Settings row for the revision reminder toggle. */
@Composable fun RevisionReminderRow() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(RevisionReminder.isEnabled(ctx)) }
    F433SwitchRow("Revision reminder", "Remind 1, 3 and 7 days after studying", on) {
        on = it; RevisionReminder.setEnabled(ctx, it)
    }
}

// =====================================================================
// 5) Morning report
// =====================================================================

/**
 * One notification each morning: yesterday's study, yesterday's
 * screen time (only with Usage access — never a fake number),
 * today's goal, streak, and today's tasks.
 *
 * Task count: the receiver cannot see the Task section, so the
 * coordinator either stores a snapshot whenever tasks change
 * (setTaskSnapshot — used only if it is dated today) or calls
 * show(ctx, taskTotal, taskDone, firstTaskTitle) directly.
 * Default off; the Settings row turns it on (06:00 / 07:00 / 08:00).
 */
object MorningReport {
    const val ACTION = "com.miskatul.blockon.F433_MORNING"
    private const val ALARM_CODE = 43301
    private const val NOTIFY_ID = 43302

    fun isEnabled(c: Context) = Prefs.getBool(c, "f433_morningOn", false)
    fun hour(c: Context) = Prefs.getInt(c, "f433_morningHour", 7).coerceIn(0, 23)
    fun minute(c: Context) = Prefs.getInt(c, "f433_morningMinute", 0).coerceIn(0, 59)

    fun setEnabled(c: Context, on: Boolean) {
        Prefs.setBool(c, "f433_morningOn", on)
        if (on) schedule(c) else cancel(c)
    }

    fun setTime(c: Context, hour: Int, minute: Int = 0) {
        Prefs.setInt(c, "f433_morningHour", hour.coerceIn(0, 23))
        Prefs.setInt(c, "f433_morningMinute", minute.coerceIn(0, 59))
        schedule(c)
    }

    /** Coordinator: call whenever today's tasks change. */
    fun setTaskSnapshot(c: Context, total: Int, done: Int, firstTitle: String = "") {
        Prefs.p(c).edit()
            .putString("f433_morningTaskDay", Prefs.dayKey(System.currentTimeMillis()))
            .putInt("f433_morningTaskTotal", total.coerceAtLeast(0))
            .putInt("f433_morningTaskDone", done.coerceAtLeast(0))
            .putString("f433_morningTaskTitle", firstTitle.take(60))
            .apply()
    }

    private fun alarmIntent(c: Context) =
        Intent(c, Features433Receiver::class.java).setAction(ACTION)

    fun nextAt(c: Context, nowMs: Long = System.currentTimeMillis()): Long {
        var at = Calendar.getInstance().apply {
            timeInMillis = f433DayStart(nowMs)
            set(Calendar.HOUR_OF_DAY, hour(c)); set(Calendar.MINUTE, minute(c))
        }.timeInMillis
        if (at <= nowMs) at = f433AddDays(at, 1)
        return at
    }

    fun schedule(c: Context) {
        if (!isEnabled(c)) return
        F433Alarms.set(c, ALARM_CODE, nextAt(c), alarmIntent(c))
    }

    fun cancel(c: Context) = F433Alarms.cancel(c, ALARM_CODE, alarmIntent(c))

    /** Report lines; screen time omitted without Usage access. */
    fun reportLines(c: Context, taskTotal: Int? = null, taskDone: Int? = null,
                    firstTaskTitle: String? = null): List<String> {
        val todayStart = f433DayStart(System.currentTimeMillis())
        val yesterdayKey = Prefs.dayKey(f433AddDays(todayStart, -1))
        val lines = mutableListOf<String>()
        lines.add("Yesterday study ${fmtMs(Prefs.dailyMs(c, yesterdayKey, true))}")
        try {
            val screen = Apps.screenTimeRange(c, f433AddDays(todayStart, -1), todayStart)
            if (screen != null)
                lines.add("Screen time ${fmtMs(screen.sumOf { it.ms })}")
        } catch (_: Exception) {}
        val goal = Prefs.getInt(c, "dailyGoalMin", 0)
        lines.add(if (goal > 0) "Today goal ${fmtMin(goal)}" else "No daily goal set")
        val streak = StreakFreeze.streakWithFreeze(c)
        if (streak > 0) lines.add("Streak $streak ${if (streak == 1) "day" else "days"}")
        var total = taskTotal; var done = taskDone; var first = firstTaskTitle
        if (total == null &&
            Prefs.getStr(c, "f433_morningTaskDay") == Prefs.dayKey(todayStart)) {
            total = Prefs.getInt(c, "f433_morningTaskTotal", 0)
            done = Prefs.getInt(c, "f433_morningTaskDone", 0)
            first = Prefs.getStr(c, "f433_morningTaskTitle")
        }
        val totalVal = total
        if (totalVal != null && totalVal > 0) {
            lines.add("Tasks today $totalVal" +
                (if ((done ?: 0) > 0) " · $done done" else "") +
                (if (!first.isNullOrBlank()) " · first: $first" else ""))
        }
        return lines
    }

    fun show(c: Context, taskTotal: Int? = null, taskDone: Int? = null,
             firstTaskTitle: String? = null) {
        val lines = reportLines(c, taskTotal, taskDone, firstTaskTitle)
        Notify.channel(c)
        val pi = PendingIntent.getActivity(c, NOTIFY_ID,
            Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, "blockon")
            .setSmallIcon(R.drawable.ic_stat_blockon)
            .setColor(Ocean.Orange.toArgb())
            .setContentTitle("Good morning")
            .setContentText(lines.firstOrNull() ?: "")
            .setStyle(NotificationCompat.BigTextStyle()
                .bigText(lines.joinToString("\n")))
            .setContentIntent(pi).setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()
        try {
            c.getSystemService(android.app.NotificationManager::class.java)
                ?.notify(NOTIFY_ID, n)
        } catch (_: Exception) {}
    }

    /** Alarm fired: show, then arm tomorrow. */
    fun onAlarm(c: Context) {
        if (isEnabled(c)) show(c)
        schedule(c)
    }
}

/** Settings row: morning report toggle + time chips. */
@Composable fun MorningReportRow() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(MorningReport.isEnabled(ctx)) }
    var hour by remember { mutableStateOf(MorningReport.hour(ctx)) }
    Column {
        F433SwitchRow("Morning report", "Yesterday's study and today's goal", on) {
            on = it; MorningReport.setEnabled(ctx, it)
        }
        if (on) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(6, 7, 8).forEach { h ->
                val sel = hour == h
                Box(Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                    .background(if (sel) Ocean.Orange else Ocean.Bg)
                    .border(1.dp, if (sel) Ocean.Orange else Ocean.Border,
                        RoundedCornerShape(999.dp))
                    .clickable { hour = h; MorningReport.setTime(ctx, h) }
                    .padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                    T("$h:00 AM", 13, if (sel) Ocean.OnOrange else Ocean.Muted, sel)
                }
            }
        }
    }
}

// =====================================================================
// 6) Monthly report (same pattern as the weekly report)
// =====================================================================

data class MonthlyStats(
    val monthLabel: String,
    val studyMs: Long,
    val focusMs: Long,
    val bestDayMs: Long,
    val activeDays: Int,       // days with 10+ min study
    val daysElapsed: Int,
    val goalMinPerDay: Int,
    val blockAttempts: Int,
    val taskDone: Int?,
    val taskTotal: Int?
)

/**
 * Month version of buildWeeklyReportBitmap: same 1080x1350 flat card,
 * Ocean colours, Download to Downloads/BlockOn, Share via FileProvider.
 * bitmap()/share()/download() read a month of UsageStats for the
 * screen-time line — call them off the main thread (the card does).
 * Task summary is passed in by the coordinator (Task section owns it).
 */
object MonthlyReport {
    private fun monthStart(offset: Int): Calendar = Calendar.getInstance().apply {
        add(Calendar.MONTH, offset)
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }

    fun stats(c: Context, monthOffset: Int = 0,
              taskDone: Int? = null, taskTotal: Int? = null): MonthlyStats {
        val start = monthStart(monthOffset)
        val daysInMonth = start.getActualMaximum(Calendar.DAY_OF_MONTH)
        val today = Calendar.getInstance()
        val elapsed = when {
            monthOffset < 0 -> daysInMonth
            monthOffset > 0 -> 0
            else -> today.get(Calendar.DAY_OF_MONTH)
        }.coerceIn(0, daysInMonth)
        var study = 0L; var focus = 0L; var best = 0L; var active = 0; var attempts = 0
        for (d in 0 until elapsed) {
            val key = Prefs.dayKey(f433AddDays(start.timeInMillis, d))
            val ms = Prefs.dailyMs(c, key, true)
            study += ms
            focus += Prefs.dailyMs(c, key, false)
            if (ms > best) best = ms
            if (ms >= 10 * 60000L) active++
            attempts += BlockAttempts.countOnDay(c, key)
        }
        return MonthlyStats(
            monthLabel = SimpleDateFormat("MMMM yyyy", Locale.US).format(start.time),
            studyMs = study, focusMs = focus, bestDayMs = best,
            activeDays = active, daysElapsed = elapsed,
            goalMinPerDay = Prefs.getInt(c, "dailyGoalMin", 0),
            blockAttempts = attempts, taskDone = taskDone, taskTotal = taskTotal)
    }

    fun bitmap(c: Context, monthOffset: Int = 0,
               taskDone: Int? = null, taskTotal: Int? = null): Bitmap {
        val s = stats(c, monthOffset, taskDone, taskTotal)
        val start = monthStart(monthOffset)
        val daysInMonth = start.getActualMaximum(Calendar.DAY_OF_MONTH)
        val vals = (0 until daysInMonth).map { d ->
            if (d < s.daysElapsed)
                Prefs.dailyMs(c, Prefs.dayKey(f433AddDays(start.timeInMillis, d)), true)
            else 0L
        }
        val bmp = Bitmap.createBitmap(1080, 1350, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        fun paint(col: Int, size: Float = 40f, bold: Boolean = false) =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = col; textSize = size; isFakeBoldText = bold
                typeface = Typeface.create("sans-serif",
                    if (bold) Typeface.BOLD else Typeface.NORMAL)
            }
        val white = Ocean.Text.toArgb(); val deep = Ocean.DeepOrange.toArgb()
        val muted = Ocean.Muted.toArgb(); val orange = Ocean.Orange.toArgb()
        canvas.drawRect(0f, 0f, 1080f, 1350f, Paint().apply { color = Ocean.Bg.toArgb() })
        canvas.drawRoundRect(42f, 42f, 1038f, 1308f, 56f, 56f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ocean.Card.toArgb() })
        canvas.drawRoundRect(42f, 42f, 1038f, 1308f, 56f, 56f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 3f
                color = Ocean.Border.toArgb() })
        try {
            val d = c.getDrawable(R.drawable.logo_flat)
            if (d != null) {
                val save = canvas.save()
                val path = android.graphics.Path().apply {
                    addRoundRect(84f, 84f, 244f, 244f, 42f, 42f,
                        android.graphics.Path.Direction.CW) }
                canvas.clipPath(path); d.setBounds(84, 84, 244, 244); d.draw(canvas)
                canvas.restoreToCount(save)
            }
        } catch (_: Exception) {}
        canvas.drawText("BlockOn", 282f, 158f, paint(white, 76f, true))
        canvas.drawText("Monthly study report", 282f, 222f, paint(deep, 46f, true))
        canvas.drawText(s.monthLabel, 84f, 320f, paint(muted, 40f))
        val cards = listOf(
            Triple("STUDY", fmtMs(s.studyMs), deep),
            Triple("ACTIVE DAYS", "${s.activeDays}/${s.daysElapsed}", orange),
            Triple("BEST DAY", fmtMs(s.bestDayMs), white))
        cards.forEachIndexed { i, (label, value, col) ->
            val x = 84f + i * 312f
            canvas.drawRoundRect(x, 356f, x + 288f, 540f, 36f, 36f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Ocean.Bg.toArgb() })
            canvas.drawRoundRect(x, 356f, x + 288f, 540f, 36f, 36f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeWidth = 2f
                    color = Ocean.Border.toArgb() })
            val lp = paint(muted, 30f, true)
            canvas.drawText(label, x + 144f - lp.measureText(label) / 2, 410f, lp)
            var vs = 54f; val vp = paint(col, vs, true)
            while (vp.measureText(value) > 252f && vs > 30f) { vs -= 4f; vp.textSize = vs }
            canvas.drawText(value, x + 144f - vp.measureText(value) / 2, 492f, vp)
        }
        var infoY = 606f
        fun infoLine(text: String) {
            val p = paint(muted, 36f)
            canvas.drawText(text, 540f - p.measureText(text) / 2, infoY, p); infoY += 52f
        }
        if (s.goalMinPerDay > 0)
            infoLine("Daily goal ${fmtMin(s.goalMinPerDay)}  ·  " +
                "Streak ${StreakFreeze.streakWithFreeze(c)} days")
        val taskTotalVal = s.taskTotal
        if (taskTotalVal != null && taskTotalVal > 0)
            infoLine("Tasks ${s.taskDone ?: 0}/$taskTotalVal done")
        if (s.blockAttempts > 0)
            infoLine("Block attempts ${s.blockAttempts}")
        try {
            val from = start.timeInMillis
            val to = minOf(System.currentTimeMillis(), f433AddDays(from, daysInMonth))
            val screen = Apps.screenTimeRange(c, from, to)?.sumOf { it.ms } ?: 0L
            if (screen > 0) infoLine("Screen time ${fmtMs(screen)}")
        } catch (_: Exception) {}
        // One bar per day of the month.
        val baseY = 1088f; val chartTop = maxOf(650f, infoY + 30f)
        val chartH = baseY - chartTop
        val maxV = maxOf(vals.maxOrNull() ?: 0L, s.goalMinPerDay * 60000L, 3600000L)
        val grid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Ocean.Border.toArgb(); strokeWidth = 2f }
        for (k in 0..3) {
            val y = baseY - chartH * k / 3f
            canvas.drawLine(84f, y, 996f, y, grid)
        }
        if (s.goalMinPerDay > 0) {
            val gy = baseY - chartH * (s.goalMinPerDay * 60000L) / maxV
            canvas.drawRoundRect(84f, gy - 3f, 996f, gy + 3f, 3f, 3f, paint(orange))
            canvas.drawText("goal", 84f, gy - 18f, paint(orange, 32f, true))
        }
        val slot = 912f / daysInMonth
        val barW = (slot * 0.68f).coerceAtLeast(8f)
        vals.forEachIndexed { i, v ->
            val x = 84f + i * slot + (slot - barW) / 2
            val h = (chartH * v / maxV).coerceAtLeast(if (v > 0) 18f else 8f)
            val isToday = monthOffset == 0 && i == s.daysElapsed - 1
            canvas.drawRoundRect(x, baseY - h, x + barW, baseY, 8f, 8f,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = when { v <= 0 -> Ocean.Border.toArgb()
                                   isToday -> orange; else -> deep } })
            val dayNum = i + 1
            if (dayNum == 1 || dayNum % 7 == 0 || dayNum == daysInMonth) {
                val dp = paint(if (isToday) orange else muted, 30f, isToday)
                val label = "$dayNum"
                canvas.drawText(label, x + barW / 2 - dp.measureText(label) / 2,
                    baseY + 48f, dp)
            }
        }
        canvas.drawLine(84f, 1184f, 996f, 1184f, grid)
        canvas.drawText("by Miskatul Islam Miskat", 84f, 1248f, paint(muted, 38f))
        val site = "blockon.pages.dev"; val sp = paint(deep, 40f, true)
        canvas.drawText(site, 996f - sp.measureText(site), 1248f, sp)
        return bmp
    }

    @Suppress("DEPRECATION")
    fun download(c: Context, monthOffset: Int = 0,
                 taskDone: Int? = null, taskTotal: Int? = null) {
        try {
            val bmp = bitmap(c, monthOffset, taskDone, taskTotal)
            val name = "blockon-monthly-${Prefs.dayKey(System.currentTimeMillis())}.png"
            val resolver = c.contentResolver
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, name)
                    put(MediaStore.Downloads.MIME_TYPE, "image/png")
                    put(MediaStore.Downloads.RELATIVE_PATH,
                        Environment.DIRECTORY_DOWNLOADS + "/BlockOn")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IllegalStateException("insert failed")
                resolver.openOutputStream(uri)?.use {
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    ?: throw IllegalStateException("open failed")
                values.clear(); values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            } else {
                val dir = File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_DOWNLOADS), "BlockOn")
                if (!dir.exists()) dir.mkdirs()
                val file = File(dir, name)
                FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.DATA, file.absolutePath)
                }
                resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            }
            bmp.recycle()
            toast(c, "Saved to Downloads/BlockOn")
        } catch (_: Exception) { toast(c, "Could not save report") }
    }

    fun share(c: Context, monthOffset: Int = 0,
              taskDone: Int? = null, taskTotal: Int? = null) {
        try {
            val bmp = bitmap(c, monthOffset, taskDone, taskTotal)
            val file = File(c.cacheDir, "blockon-monthly.png")
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bmp.recycle()
            val uri = FileProvider.getUriForFile(c, "com.miskatul.blockon.files", file)
            val i = Intent(Intent.ACTION_SEND).setType("image/png")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            c.startActivity(Intent.createChooser(i, "Share monthly report"))
        } catch (_: Exception) { toast(c, "Could not create report card") }
    }
}

/** Stats card next to the weekly report card: tap to expand,
 *  preview, Download / Share. */
@Composable fun MonthlyReportCard(taskDone: Int? = null, taskTotal: Int? = null) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var showPreview by remember { mutableStateOf(false) }
    val s = remember(expanded) { MonthlyReport.stats(ctx, 0, taskDone, taskTotal) }
    OceanCard {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
            .clickable { expanded = !expanded }.padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T("Monthly report", 15, Ocean.Text, true)
                if (expanded) T("${s.monthLabel} · Study ${fmtMs(s.studyMs)} · " +
                    "${s.activeDays} active days", 12, Ocean.Muted)
            }
            Icon(if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                if (expanded) "Hide monthly report" else "Show monthly report",
                tint = Ocean.Orange, modifier = Modifier.size(24.dp))
        }
        if (expanded) {
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryBtn("Download", Modifier.weight(1f)) { showPreview = true }
                GhostBtn("Share", Modifier.weight(1f), Ocean.Orange) { showPreview = true }
            }
        }
    }
    if (showPreview) {
        val bmp by produceState<Bitmap?>(null) {
            value = withContext(Dispatchers.IO) {
                MonthlyReport.bitmap(ctx, 0, taskDone, taskTotal) }
        }
        Sheet("Monthly report", { showPreview = false }) {
            val b = bmp
            if (b == null) T("Loading", 14, Ocean.Muted)
            else {
                Image(b.asImageBitmap(), "Monthly report preview",
                    modifier = Modifier.fillMaxWidth().aspectRatio(1080f / 1350f)
                        .clip(RoundedCornerShape(20.dp))
                        .border(1.dp, Ocean.Border, RoundedCornerShape(20.dp)))
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryBtn("Download", Modifier.weight(1f)) {
                        showPreview = false
                        scope.launch(Dispatchers.IO) {
                            MonthlyReport.download(ctx, 0, taskDone, taskTotal) }
                    }
                    GhostBtn("Share", Modifier.weight(1f), Ocean.Orange) {
                        showPreview = false
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                MonthlyReport.share(ctx, 0, taskDone, taskTotal) }
                        }
                    }
                }
            }
        }
    }
}

// =====================================================================
// 7) Smart suggestion
// =====================================================================

data class LimitSuggestion(
    val pkg: String,
    val label: String,
    val opensToday: Int,
    val screenMinToday: Int,       // 0 when Usage access is off
    val suggestedLimitMin: Int,
    val suggestedOpenLimit: Int?   // set when opened very often
)

/**
 * "You opened X 34 times today — set a limit?" One suggestion at a
 * time, from real data: today's open counts (Prefs.countOpen) plus
 * today's screen time when Usage access is on. Apps already limited,
 * in the Bag, system/launcher/keyboard, or dismissed in the last
 * 14 days are never suggested.
 *
 * Accept writes through the existing limit API (Prefs.setLimits /
 * setOpenLimits), or calls the coordinator's [onAccept] hook instead
 * so Shield state can refresh its own way. Refused while locked,
 * like every other Shield edit.
 */
object SmartSuggestion {
    private const val DISMISS_KEY = "f433_suggestDismissed"
    private const val DISMISS_DAYS = 14

    private fun dismissedMap(c: Context): MutableMap<String, String> {
        val out = mutableMapOf<String, String>()
        try {
            val o = JSONObject(Prefs.getStr(c, DISMISS_KEY, "{}"))
            o.keys().forEach { out[it] = o.optString(it) }
        } catch (_: Exception) {}
        return out
    }

    fun dismiss(c: Context, pkg: String) {
        val m = dismissedMap(c)
        m[pkg] = Prefs.dayKey(System.currentTimeMillis())
        val o = JSONObject(); m.forEach { o.put(it.key, it.value) }
        Prefs.setStr(c, DISMISS_KEY, o.toString())
    }

    fun isDismissed(c: Context, pkg: String): Boolean {
        val day = dismissedMap(c)[pkg] ?: return false
        val cutoff = Prefs.dayKey(f433AddDays(System.currentTimeMillis(), -DISMISS_DAYS))
        return day > cutoff
    }

    /** Call off the main thread (screen time query). */
    fun find(c: Context): LimitSuggestion? {
        val screenMin = mutableMapOf<String, Int>()
        try {
            Apps.screenTime(c, 1)?.forEach { screenMin[it.pkg] = (it.ms / 60000).toInt() }
        } catch (_: Exception) {}
        val candidates = mutableSetOf<String>()
        candidates.addAll(screenMin.keys)
        try {
            val opens = JSONObject(Prefs.getStr(c,
                "opens_" + Prefs.dayKey(System.currentTimeMillis()), "{}"))
            opens.keys().forEach { candidates.add(it) }
        } catch (_: Exception) {}
        val limits = Prefs.limits(c)
        val bag = Prefs.bag(c)
        var best: LimitSuggestion? = null
        var bestScore = -1.0
        for (pkg in candidates) {
            if (pkg == c.packageName || pkg in limits || pkg in bag) continue
            if (Apps.isLauncher(c, pkg) || Apps.isKeyboard(c, pkg) ||
                Apps.isSystemSafe(c, pkg) || Apps.isEscapePackage(pkg)) continue
            if (isDismissed(c, pkg)) continue
            val opens = Prefs.opensToday(c, pkg)
            val mins = screenMin[pkg] ?: 0
            if (opens < 20 && mins < 60) continue
            val score = opens + mins / 5.0
            if (score <= bestScore) continue
            bestScore = score
            best = LimitSuggestion(
                pkg = pkg,
                label = Apps.label(c, pkg),
                opensToday = opens,
                screenMinToday = mins,
                suggestedLimitMin = when {
                    mins >= 120 -> 60
                    mins >= 60 -> 45
                    else -> 30
                },
                suggestedOpenLimit = if (opens >= 40) 20 else null)
        }
        return best
    }

    fun accept(c: Context, s: LimitSuggestion,
               onAccept: ((pkg: String, limitMin: Int) -> Unit)? = null): Boolean {
        if (lockRunning(c)) return false
        if (onAccept != null) onAccept(s.pkg, s.suggestedLimitMin)
        else {
            val m = Prefs.limits(c); m[s.pkg] = s.suggestedLimitMin
            Prefs.setLimits(c, m)
            val openLimit = s.suggestedOpenLimit
            if (openLimit != null) {
                val om = Prefs.openLimits(c); om[s.pkg] = openLimit
                Prefs.setOpenLimits(c, om)
            }
        }
        dismiss(c, s.pkg) // handled: do not suggest again soon
        return true
    }
}

/** Shield card. Renders nothing when there is no suggestion, so
 *  Shield stays compact. [onAccept] lets Shield refresh its list. */
@Composable fun SmartSuggestionCard(
    refresh: Int = 0,
    onAccept: ((pkg: String, limitMin: Int) -> Unit)? = null
) {
    val ctx = LocalContext.current
    var hidden by remember(refresh) { mutableStateOf(false) }
    val suggestion by produceState<LimitSuggestion?>(null, refresh) {
        value = withContext(Dispatchers.IO) { SmartSuggestion.find(ctx) }
    }
    val s = suggestion
    if (s == null || hidden) return
    OceanCard {
        F433Title(Icons.Filled.Lightbulb, "Smart suggestion")
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(s.pkg, 40); Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                T(s.label, 15, Ocean.Text, true)
                T("Opened ${s.opensToday} times today" +
                    (if (s.screenMinToday > 0) " · ${fmtMin(s.screenMinToday)}" else ""),
                    12, Ocean.Muted)
                T("Set a ${fmtMin(s.suggestedLimitMin)} daily limit?",
                    13, Ocean.Orange, true)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryBtn("Set limit", Modifier.weight(1f)) {
                if (SmartSuggestion.accept(ctx, s, onAccept)) {
                    toast(ctx, "Limit set for ${s.label}"); hidden = true
                } else toast(ctx, "Locked while routine / focus is running")
            }
            GhostBtn("Not now", Modifier.weight(1f), Ocean.Orange) {
                SmartSuggestion.dismiss(ctx, s.pkg); hidden = true
            }
        }
    }
}

// =====================================================================
// 8) Wind-down mode
// =====================================================================

/**
 * In the 30 minutes before a Sleep routine starts, app limits get
 * tighter step by step: 75% -> 50% -> 25% of the normal limit
 * (never below 5 min). Global toggle, with a per-routine override
 * from the routine editor.
 *
 * Integration (enforcement lives in Services.kt, not here):
 *  - enforce() daily-limit check: compare used time against
 *    WindDown.effectiveLimitMin(this, pkg, limit) instead of limit,
 *    and the open-count check against effectiveOpenLimit(...).
 *  - BlockerHeartbeat.backupEnforce(): same swap for its limit check.
 *  - Cycle pause length is inside Prefs.cycleTick; to lengthen it in
 *    wind-down, Data.kt cyclePauseMinFor can return
 *    WindDown.effectiveCyclePauseMin(c, base). Without that one-line
 *    hook the daily cap still tightens via enforce() — only the
 *    pause length stays normal.
 */
object WindDown {
    const val WINDOW_MIN = 30

    fun isEnabled(c: Context) = Prefs.getBool(c, "f433_windDownOn", false)
    fun setEnabled(c: Context, on: Boolean) = Prefs.setBool(c, "f433_windDownOn", on)

    /** Per-routine override: explicit on/off sets win over the global. */
    fun setForRoutine(c: Context, routineId: Long, on: Boolean) {
        val onIds = Prefs.getSet(c, "f433_windDownRoutineIds")
        val offIds = Prefs.getSet(c, "f433_windDownOffIds")
        if (on) { onIds.add(routineId.toString()); offIds.remove(routineId.toString()) }
        else { onIds.remove(routineId.toString()); offIds.add(routineId.toString()) }
        Prefs.setSet(c, "f433_windDownRoutineIds", onIds)
        Prefs.setSet(c, "f433_windDownOffIds", offIds)
    }

    fun isForRoutine(c: Context, r: Routine): Boolean = when {
        r.id.toString() in Prefs.getSet(c, "f433_windDownRoutineIds") -> true
        r.id.toString() in Prefs.getSet(c, "f433_windDownOffIds") -> false
        else -> isEnabled(c) && Prefs.isSleepRoutine(c, r)
    }

    /** Next Sleep routine (wind-down enabled) and when it starts. */
    fun nextSleep(c: Context, nowMs: Long = System.currentTimeMillis()):
            Pair<Routine, Long>? =
        Prefs.routines(c)
            .filter { it.on && Prefs.isSleepRoutine(c, it) && isForRoutine(c, it) }
            .mapNotNull { r ->
                val at = Prefs.nextRoutineEdge(r, true, nowMs)
                if (at > nowMs) r to at else null
            }
            .minByOrNull { it.second }

    /** Minutes until Sleep starts, only inside the wind-down window. */
    fun minutesToSleep(c: Context, nowMs: Long = System.currentTimeMillis()): Int? {
        if (Prefs.sleepRoutineActiveNow(c) != null) return null // already sleeping
        val (_, at) = nextSleep(c, nowMs) ?: return null
        val mins = ((at - nowMs + 59999) / 60000).toInt()
        return if (mins in 1..WINDOW_MIN) mins else null
    }

    fun isActive(c: Context, nowMs: Long = System.currentTimeMillis()): Boolean =
        minutesToSleep(c, nowMs) != null

    /** 1.0 normally; 0.75 / 0.5 / 0.25 as Sleep gets closer. */
    fun factor(c: Context, nowMs: Long = System.currentTimeMillis()): Double =
        when (val m = minutesToSleep(c, nowMs)) {
            null -> 1.0
            else -> when {
                m > 20 -> 0.75
                m > 10 -> 0.5
                else -> 0.25
            }
        }

    fun effectiveLimitMin(c: Context, pkg: String, baseLimitMin: Int): Int {
        if (baseLimitMin <= 0 || pkg in Prefs.bag(c)) return baseLimitMin
        val f = factor(c)
        if (f >= 1.0) return baseLimitMin
        return (baseLimitMin * f).roundToInt().coerceIn(5, baseLimitMin)
    }

    fun effectiveOpenLimit(c: Context, pkg: String, baseOpenLimit: Int): Int {
        if (baseOpenLimit <= 0 || pkg in Prefs.bag(c)) return baseOpenLimit
        val f = factor(c)
        if (f >= 1.0) return baseOpenLimit
        return (baseOpenLimit * f).roundToInt().coerceIn(3, baseOpenLimit)
    }

    fun effectiveCyclePauseMin(c: Context, basePauseMin: Int): Int =
        if (isActive(c)) basePauseMin * 2 else basePauseMin

    /** True when [pkg] has already used up its tightened allowance. */
    fun shouldBlockNow(c: Context, pkg: String): Boolean {
        if (!isActive(c) || pkg == c.packageName || pkg in Prefs.bag(c)) return false
        if (Apps.isSystemSafe(c, pkg) || Apps.isLauncher(c, pkg) ||
            Apps.isKeyboard(c, pkg) || CallGuard.isCallScreen(c, pkg)) return false
        val limit = Prefs.limits(c)[pkg] ?: return false
        val used = Apps.usageTodayMs(c, pkg)
        return used >= 0 && used >= effectiveLimitMin(c, pkg, limit) * 60000L
    }
}

/** Routine-editor toggle row (pure UI; editor saves via setForRoutine). */
@Composable fun WindDownRow(checked: Boolean, onChange: (Boolean) -> Unit) {
    F433SwitchRow("Wind-down", "Limits get tighter 30 min before Sleep",
        checked, onChange)
}

/** Shield card: global toggle + tonight's status. */
@Composable fun WindDownCard(refresh: Int = 0) {
    val ctx = LocalContext.current
    var resumeTick by remember { mutableStateOf(0) }
    OnResumeEffect { resumeTick++ }
    var on by remember(refresh, resumeTick) { mutableStateOf(WindDown.isEnabled(ctx)) }
    val mins = remember(refresh, resumeTick, on) { WindDown.minutesToSleep(ctx) }
    val next = remember(refresh, resumeTick, on) { WindDown.nextSleep(ctx) }
    OceanCard {
        F433Title(Icons.Filled.Bedtime, "Wind-down",
            if (mins != null) "On · ${mins}m" else "")
        Spacer(Modifier.height(4.dp))
        F433SwitchRow("Wind-down mode",
            when {
                mins != null -> "Sleep in $mins min · limits tighter now"
                next != null -> "Sleep ${next.first.name} at ${clock(next.second)}"
                else -> "Needs a Sleep routine"
            }, on) {
            on = it; WindDown.setEnabled(ctx, it)
        }
    }
}

// =====================================================================
// 9) Flip to focus
// =====================================================================

/**
 * Pure face-down detector (no Android, unit-testable). Fires once
 * when the phone has been face-down, still, screen on, for
 * [stableMs]. Guards against false triggers:
 *  - must have been face-up first (arming), so enabling the feature
 *    with the phone already face-down does nothing;
 *  - gravity must point through the screen (z < -8.2) with little
 *    tilt (|x|, |y| < 3.8) and near-1g magnitude (not falling/shaking);
 *  - screen must be on, so a pocket/bag never triggers it;
 *  - after firing it disarms until the phone is face-up again.
 */
class FlipDetector(private val stableMs: Long = 3000L) {
    private var armed = false
    private var faceDownSince = 0L

    fun reset() { armed = false; faceDownSince = 0L }

    fun onSample(x: Float, y: Float, z: Float, atMs: Long, screenOn: Boolean): Boolean {
        if (z > 6f) { armed = true; faceDownSince = 0L; return false }
        val magnitude = sqrt(x * x + y * y + z * z)
        val faceDown = z < -8.2f && abs(x) < 3.8f && abs(y) < 3.8f &&
            magnitude in 8.5f..11.0f
        if (!armed || !screenOn || !faceDown) { faceDownSince = 0L; return false }
        if (faceDownSince == 0L) { faceDownSince = atMs; return false }
        if (atMs - faceDownSince >= stableMs) {
            armed = false; faceDownSince = 0L; return true
        }
        return false
    }
}

object FlipToFocus {
    fun isEnabled(c: Context) = Prefs.getBool(c, "f433_flipOn", false)
    fun minutes(c: Context) = Prefs.getInt(c, "f433_flipMinutes", 30).coerceIn(5, 240)
    fun setMinutes(c: Context, mins: Int) =
        Prefs.setInt(c, "f433_flipMinutes", mins.coerceIn(5, 240))

    fun setEnabled(c: Context, on: Boolean) {
        Prefs.setBool(c, "f433_flipOn", on)
        sync(c)
    }

    /** Start/stop the sensor service to match the toggle. Starting a
     *  foreground service from boot can be refused on Android 12+;
     *  that is caught here and retried on next app open. */
    fun sync(c: Context) {
        try {
            if (isEnabled(c))
                c.startForegroundService(Intent(c, FlipToFocusService::class.java))
            else c.stopService(Intent(c, FlipToFocusService::class.java))
        } catch (_: Exception) {}
    }
}

/**
 * Watches the accelerometer while enabled and starts a strict focus
 * session when the phone is flipped face-down and left still.
 * Manifest: foregroundServiceType="specialUse" (permission already
 * declared for FocusService) — XML in the report.
 */
class FlipToFocusService : Service(), SensorEventListener {
    private val detector = FlipDetector()
    private var sensorManager: SensorManager? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        Notify.channel(this)
        val pi = PendingIntent.getActivity(this, 43320,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(this, "blockon")
            .setSmallIcon(R.drawable.ic_stat_blockon)
            .setColor(Ocean.Orange.toArgb())
            .setContentTitle("Flip to focus on")
            .setContentText("Flip the phone face-down to start focus")
            .setContentIntent(pi).setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
        try {
            if (Build.VERSION.SDK_INT >= 34)
                ServiceCompat.startForeground(this, 43320, n,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(43320, n)
        } catch (_: Exception) {}
        sensorManager = getSystemService(SensorManager::class.java)
        val accel = sensorManager?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (accel == null) { stopSelf(); return }
        sensorManager?.registerListener(this, accel, SensorManager.SENSOR_DELAY_NORMAL)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!FlipToFocus.isEnabled(this)) { stopSelf(); return START_NOT_STICKY }
        return START_STICKY
    }

    override fun onDestroy() {
        try { sensorManager?.unregisterListener(this) } catch (_: Exception) {}
        super.onDestroy()
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}

    override fun onSensorChanged(event: SensorEvent?) {
        if (event == null || event.sensor?.type != Sensor.TYPE_ACCELEROMETER) return
        if (!FlipToFocus.isEnabled(this)) { stopSelf(); return }
        val screenOn = try {
            getSystemService(PowerManager::class.java)?.isInteractive == true
        } catch (_: Exception) { false }
        val v = event.values
        if (v.size < 3) return
        if (detector.onSample(v[0], v[1], v[2],
                System.currentTimeMillis(), screenOn)) trigger()
    }

    private fun trigger() {
        val now = System.currentTimeMillis()
        // Cooldown: one flip, one session; no re-trigger storms.
        if (now - Prefs.getLong(this, "f433_flipLastAt") < 10 * 60000L) return
        if (Prefs.sessionBlockingNow(this) || Prefs.studyFocusBlocking(this) ||
            Prefs.sleepLocked(this) || Prefs.routineActiveNow(this) != null ||
            CallGuard.inCall(this)) return
        Prefs.setLong(this, "f433_flipLastAt", now)
        if (!lockReady(this)) {
            Notify.show(this, 43321, "Flip to focus",
                "Open BlockOn and finish permission setup first.")
            return
        }
        val mins = FlipToFocus.minutes(this)
        if (Prefs.startSession(this, mins, false, "", true, false)) {
            vibrate()
            Notify.show(this, 43321, "Focus on", "$mins min · phone down, mind up.")
            QuickFocusTileService.requestUpdate(this)
        }
    }

    private fun vibrate() {
        try {
            val vibrator = if (Build.VERSION.SDK_INT >= 31)
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            else @Suppress("DEPRECATION") getSystemService(Vibrator::class.java)
            vibrator?.vibrate(VibrationEffect.createOneShot(
                180, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {}
    }
}

/** Settings row: flip toggle + session length chips. */
@Composable fun FlipToFocusRow() {
    val ctx = LocalContext.current
    var on by remember { mutableStateOf(FlipToFocus.isEnabled(ctx)) }
    var mins by remember { mutableStateOf(FlipToFocus.minutes(ctx)) }
    Column {
        F433SwitchRow("Flip to focus",
            "Flip phone face-down, keep it still 3s", on) {
            on = it; FlipToFocus.setEnabled(ctx, it)
            if (it) toast(ctx, "Flip to focus on")
        }
        if (on) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(25, 30, 45, 60).forEach { m ->
                val sel = mins == m
                Box(Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                    .background(if (sel) Ocean.Orange else Ocean.Bg)
                    .border(1.dp, if (sel) Ocean.Orange else Ocean.Border,
                        RoundedCornerShape(999.dp))
                    .clickable { mins = m; FlipToFocus.setMinutes(ctx, m) }
                    .padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                    T("${m}m", 13, if (sel) Ocean.OnOrange else Ocean.Muted, sel)
                }
            }
        }
    }
}

// =====================================================================
// 10) Focus score
// =====================================================================

data class FocusScore(
    val total: Int,            // 0..100
    val studyMin: Int,
    val goalMin: Int,
    val blockAttempts: Int,
    val taskDone: Int?,
    val taskTotal: Int?,
    val studyFrac: Float,      // 0..1 components, for the card bars
    val blockFrac: Float,
    val taskFrac: Float?
)

/**
 * One honest number for the day. Weights: study vs goal 50,
 * resisting blocks 20 (20 attempts = 0), task completion 30.
 * Without tasks (or before the Task section passes counts) the
 * weights renormalise over study + blocks, so the score is always
 * out of 100 and never fake. No goal set: study is scored against
 * a 2h reference instead.
 */
object FocusScores {
    fun forDay(c: Context, dayKey: String,
               taskDone: Int? = null, taskTotal: Int? = null): FocusScore {
        val studyMin = (Prefs.dailyMs(c, dayKey, true) / 60000).toInt()
        val goalMin = Prefs.getInt(c, "dailyGoalMin", 0)
        val attempts = BlockAttempts.countOnDay(c, dayKey)
        val studyFrac = if (goalMin > 0)
            (studyMin.toFloat() / goalMin).coerceIn(0f, 1f)
        else (studyMin.toFloat() / 120f).coerceIn(0f, 1f)
        val blockFrac = 1f - (attempts.coerceIn(0, 20) / 20f)
        val taskFrac = if (taskTotal != null && taskTotal > 0)
            ((taskDone ?: 0).toFloat() / taskTotal).coerceIn(0f, 1f) else null
        val weighted = 50f * studyFrac + 20f * blockFrac +
            (if (taskFrac != null) 30f * taskFrac else 0f)
        val weights = 70f + (if (taskFrac != null) 30f else 0f)
        return FocusScore(
            total = (weighted / weights * 100f).roundToInt().coerceIn(0, 100),
            studyMin = studyMin, goalMin = goalMin, blockAttempts = attempts,
            taskDone = taskDone, taskTotal = taskTotal,
            studyFrac = studyFrac, blockFrac = blockFrac, taskFrac = taskFrac)
    }

    fun today(c: Context, taskDone: Int? = null, taskTotal: Int? = null): FocusScore =
        forDay(c, Prefs.dayKey(System.currentTimeMillis()), taskDone, taskTotal)
}

/** Stats card. Coordinator passes today's task counts when ready. */
@Composable fun FocusScoreCard(taskDone: Int? = null, taskTotal: Int? = null,
                             refresh: Int = 0) {
    val ctx = LocalContext.current
    var resumeTick by remember { mutableStateOf(0) }
    OnResumeEffect { resumeTick++ }
    val s = remember(refresh, resumeTick, taskDone, taskTotal) {
        FocusScores.today(ctx, taskDone, taskTotal) }
    OceanCard {
        F433Title(Icons.Filled.EmojiEvents, "Focus score", "${s.total}/100")
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("${s.total}", 34, Ocean.Orange, true)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                T(when {
                    s.total >= 80 -> "Strong day"
                    s.total >= 50 -> "Good, keep going"
                    s.total > 0 -> "Small start counts"
                    else -> "Start studying to score"
                }, 14, Ocean.Text, true)
                T("Study ${fmtMin(s.studyMin)}" +
                    (if (s.goalMin > 0) " of ${fmtMin(s.goalMin)}" else "") +
                    " · ${s.blockAttempts} blocks", 12, Ocean.Muted)
            }
        }
        Spacer(Modifier.height(10.dp))
        F433Bar(s.total / 100f, deep = true)
        Spacer(Modifier.height(10.dp))
        @Composable fun ScoreRow(label: String, frac: Float, value: String) {
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically) {
                T(label, 12, Ocean.Muted, modifier = Modifier.width(64.dp))
                Box(Modifier.weight(1f)) { F433Bar(frac) }
                Spacer(Modifier.width(10.dp))
                T(value, 12, Ocean.Orange, true, Modifier.width(52.dp))
            }
        }
        ScoreRow("Study", s.studyFrac, "${(s.studyFrac * 100).roundToInt()}%")
        ScoreRow("Resist", s.blockFrac, "${s.blockAttempts} blocks")
        val taskFrac = s.taskFrac
        if (taskFrac != null)
            ScoreRow("Tasks", taskFrac, "${s.taskDone ?: 0}/${s.taskTotal ?: 0}")
    }
}

// =====================================================================
// 11) Streak freeze
// =====================================================================

/**
 * One missed day per calendar month does not break the streak.
 * A freeze day counts as a streak day (10+ min rule waived) but adds
 * no study minutes anywhere else. Applied explicitly from the card,
 * or automatically on app open/boot when yesterday was missed after
 * a real streak (maybeAutoFreeze) — viewing Stats alone never spends
 * it silently without that hook, and it can never be spent twice in
 * one month or on today/future days.
 *
 * Integration: use StreakFreeze.streakWithFreeze(ctx) wherever the
 * streak is shown (Stats header, weekly/monthly report). Prefs.streak
 * itself is untouched; if the coordinator prefers, Data.kt streak()
 * can delegate here in one line.
 */
object StreakFreeze {
    private const val KEY = "f433_streakFreezeDays"
    private const val QUALIFY_MS = 10 * 60000L

    fun freezeDays(c: Context): Set<String> = Prefs.getSet(c, KEY)
    fun isFreezeDay(c: Context, dayKey: String): Boolean = dayKey in freezeDays(c)

    /** The freeze day already spent in [monthKey] ("yyyy-MM"), if any. */
    fun usedInMonth(c: Context, monthKey: String): String? =
        freezeDays(c).firstOrNull { it.startsWith(monthKey) }

    fun availableThisMonth(c: Context): Boolean =
        usedInMonth(c, Prefs.dayKey(System.currentTimeMillis()).substring(0, 7)) == null

    private fun qualifies(c: Context, dayKey: String): Boolean =
        Prefs.dailyMs(c, dayKey, true) >= QUALIFY_MS || isFreezeDay(c, dayKey)

    /** Prefs.streak() with freeze days counted. Same today rule:
     *  today not yet qualified starts the count from yesterday. */
    fun streakWithFreeze(c: Context): Int {
        var s = 0
        val cal = Calendar.getInstance()
        if (!qualifies(c, Prefs.dayKey(cal.timeInMillis))) cal.add(Calendar.DATE, -1)
        while (qualifies(c, Prefs.dayKey(cal.timeInMillis))) {
            s++; cal.add(Calendar.DATE, -1); if (s > 3650) break
        }
        return s
    }

    fun canFreeze(c: Context, dayKey: String): Boolean {
        val today = Prefs.dayKey(System.currentTimeMillis())
        if (dayKey >= today) return false                    // not today/future
        if (isFreezeDay(c, dayKey)) return false             // already frozen
        if (Prefs.dailyMs(c, dayKey, true) >= QUALIFY_MS) return false // not missed
        if (usedInMonth(c, dayKey.substring(0, 7)) != null) return false
        return true
    }

    fun applyFreeze(c: Context, dayKey: String): Boolean {
        if (!canFreeze(c, dayKey)) return false
        Prefs.setSet(c, KEY, freezeDays(c) + dayKey)
        Prefs.bumpStreak(c)
        return true
    }

    fun canFreezeYesterday(c: Context): Boolean =
        canFreeze(c, f433DayKeyOffset(-1)) &&
            qualifies(c, f433DayKeyOffset(-2)) // a streak worth saving

    /**
     * Auto-spend on app open/boot: yesterday missed, the day before
     * qualified, freeze free for yesterday's month. Returns true when
     * a freeze was spent (coordinator may toast; a notification is
     * already shown when [notify] is true).
     */
    fun maybeAutoFreeze(c: Context, notify: Boolean = true): Boolean {
        if (!Prefs.getBool(c, "f433_streakFreezeAuto", true)) return false
        if (!canFreezeYesterday(c)) return false
        if (!applyFreeze(c, f433DayKeyOffset(-1))) return false
        if (notify) Notify.show(c, 43330, "Streak saved",
            "Yesterday was covered by your monthly freeze. Streak " +
                "${streakWithFreeze(c)} days.")
        return true
    }
}

/** Stats card: streak, freeze status, manual use for yesterday. */
@Composable fun StreakFreezeCard(refresh: Int = 0) {
    val ctx = LocalContext.current
    var resumeTick by remember { mutableStateOf(0) }
    OnResumeEffect { resumeTick++ }
    var tick by remember { mutableStateOf(0) }
    val streak = remember(refresh, resumeTick, tick) {
        StreakFreeze.streakWithFreeze(ctx) }
    val used = remember(refresh, resumeTick, tick) {
        StreakFreeze.usedInMonth(ctx,
            Prefs.dayKey(System.currentTimeMillis()).substring(0, 7)) }
    val canUse = remember(refresh, resumeTick, tick) {
        StreakFreeze.canFreezeYesterday(ctx) }
    OceanCard {
        F433Title(Icons.Filled.LocalFireDepartment, "Streak", "$streak days")
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.AcUnit, null, tint = Ocean.Orange,
                modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            T(when {
                canUse -> "Yesterday missed · freeze can save it"
                used != null -> "Freeze used this month ($used)"
                else -> "Freeze ready · 1 missed day this month"
            }, 13, Ocean.Muted, modifier = Modifier.weight(1f))
        }
        if (canUse) {
            Spacer(Modifier.height(10.dp))
            PrimaryBtn("Use freeze for yesterday", Modifier.fillMaxWidth()) {
                if (StreakFreeze.applyFreeze(ctx, f433DayKeyOffset(-1))) {
                    toast(ctx, "Streak saved"); tick++
                } else toast(ctx, "Freeze not available")
            }
        }
    }
}

// =====================================================================
// 12) Friend challenge (offline share code)
// =====================================================================

data class FriendCode(val weekStartMs: Long, val minutes: Int, val streak: Int)

data class ChallengeResult(
    val myMinutes: Int,
    val friendMinutes: Int,
    val sameWeek: Boolean,
    val diff: Int // my - friend; positive = I am ahead
)

/**
 * Weekly study challenge with no internet and no account: my code
 * carries this week's study minutes + streak, a friend pastes it
 * into their BlockOn and sees who is ahead. Format:
 * BO1-XXXX-XXXX-... (Crockford base32 payload + 2-char checksum, so
 * a typo is caught instead of comparing wrong numbers). Honest
 * limit: offline means the code can be faked by hand — it is a
 * friendly challenge, not proof.
 */
object FriendChallenge {
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ" // Crockford

    /** Monday 00:00 of the week containing [nowMs]. */
    fun weekStartMs(nowMs: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = f433DayStart(nowMs) }
        val dow = cal.get(Calendar.DAY_OF_WEEK) // 1 Sun .. 7 Sat
        val back = if (dow == 1) 6 else dow - 2 // days since Monday
        cal.add(Calendar.DATE, -back)
        return cal.timeInMillis
    }

    fun myWeekMinutes(c: Context, nowMs: Long = System.currentTimeMillis()): Int {
        val start = weekStartMs(nowMs)
        val days = ((f433DayStart(nowMs) - start) / 86400000L).toInt() + 1
        var ms = 0L
        for (d in 0 until days.coerceIn(1, 7))
            ms += Prefs.dailyMs(c, Prefs.dayKey(f433AddDays(start, d)), true)
        return (ms / 60000).toInt()
    }

    fun encode(weekStartMs: Long, minutes: Int, streak: Int): String {
        // Local calendar date, not epoch days: epoch math shifts the
        // week boundary in timezones ahead of UTC (e.g. Dhaka).
        val payload = "1|${Prefs.dayKey(weekStartMs)}|" +
            "${minutes.coerceAtLeast(0)}|${streak.coerceAtLeast(0)}"
        val body = base32Encode(payload.toByteArray(Charsets.UTF_8))
        val check = (CRC32().apply { update(payload.toByteArray(Charsets.UTF_8)) }
            .value and 1023).toInt()
        val tail = "" + ALPHABET[check / 32] + ALPHABET[check % 32]
        return "BO1-" + (body + tail).chunked(4).joinToString("-")
    }

    fun myCode(c: Context, nowMs: Long = System.currentTimeMillis()): String =
        encode(weekStartMs(nowMs), myWeekMinutes(c, nowMs),
            StreakFreeze.streakWithFreeze(c))

    fun decode(code: String): FriendCode? {
        val clean = code.uppercase(Locale.US)
            .replace("BO1", "").replace("-", "").replace(" ", "")
            .replace('O', '0').replace('I', '1').replace('L', '1')
        if (clean.length < 8 || clean.any { it !in ALPHABET }) return null
        val body = clean.dropLast(2); val tail = clean.takeLast(2)
        val bytes = base32Decode(body) ?: return null
        val payload = try { String(bytes, Charsets.UTF_8) } catch (_: Exception) {
            return null }
        val check = (CRC32().apply { update(payload.toByteArray(Charsets.UTF_8)) }
            .value and 1023).toInt()
        if (tail != "" + ALPHABET[check / 32] + ALPHABET[check % 32]) return null
        val parts = payload.split("|")
        if (parts.size != 4 || parts[0] != "1") return null
        val weekStart = try {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(parts[1])?.time
        } catch (_: Exception) { null } ?: return null
        val minutes = parts[2].toIntOrNull()?.coerceIn(0, 10080) ?: return null
        val streak = parts[3].toIntOrNull()?.coerceIn(0, 3650) ?: return null
        return FriendCode(weekStart, minutes, streak)
    }

    fun compare(c: Context, code: String,
                nowMs: Long = System.currentTimeMillis()): ChallengeResult? {
        val friend = decode(code) ?: return null
        val mine = myWeekMinutes(c, nowMs)
        return ChallengeResult(
            myMinutes = mine,
            friendMinutes = friend.minutes,
            sameWeek = f433DayStart(friend.weekStartMs) == weekStartMs(nowMs),
            diff = mine - friend.minutes)
    }

    fun shareText(c: Context): String =
        "BlockOn weekly challenge: I studied ${fmtMin(myWeekMinutes(c))} this week. " +
            "Beat me! My code: ${myCode(c)}"

    fun share(c: Context) {
        try {
            val i = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, shareText(c))
            c.startActivity(Intent.createChooser(i, "Share challenge code"))
        } catch (_: Exception) { toast(c, "Could not share code") }
    }

    /** Remember the last friend code so the card keeps the comparison. */
    fun saveFriend(c: Context, code: String): Boolean {
        if (decode(code) == null) return false
        Prefs.setStr(c, "f433_friendCode", code.trim().uppercase(Locale.US))
        return true
    }

    fun savedFriendCode(c: Context): String = Prefs.getStr(c, "f433_friendCode")

    private fun base32Encode(bytes: ByteArray): String {
        val sb = StringBuilder()
        var buffer = 0; var bits = 0
        for (b in bytes) {
            buffer = (buffer shl 8) or (b.toInt() and 0xFF); bits += 8
            while (bits >= 5) {
                bits -= 5
                sb.append(ALPHABET[(buffer shr bits) and 31])
            }
        }
        if (bits > 0) sb.append(ALPHABET[(buffer shl (5 - bits)) and 31])
        return sb.toString()
    }

    private fun base32Decode(text: String): ByteArray? {
        val out = mutableListOf<Byte>()
        var buffer = 0; var bits = 0
        for (ch in text) {
            val v = ALPHABET.indexOf(ch)
            if (v < 0) return null
            buffer = (buffer shl 5) or v; bits += 5
            if (bits >= 8) {
                bits -= 8
                out.add(((buffer shr bits) and 0xFF).toByte())
            }
        }
        return out.toByteArray()
    }
}

/** Stats card: my code, share/copy, paste a friend's code, compare. */
@Composable fun FriendChallengeCard(refresh: Int = 0) {
    val ctx = LocalContext.current
    var resumeTick by remember { mutableStateOf(0) }
    OnResumeEffect { resumeTick++ }
    val myMinutes = remember(refresh, resumeTick) { FriendChallenge.myWeekMinutes(ctx) }
    val myCode = remember(refresh, resumeTick) { FriendChallenge.myCode(ctx) }
    var input by remember { mutableStateOf(FriendChallenge.savedFriendCode(ctx)) }
    var result by remember(refresh, resumeTick) {
        mutableStateOf(FriendChallenge.savedFriendCode(ctx)
            .takeIf { it.isNotBlank() }?.let { FriendChallenge.compare(ctx, it) })
    }
    var error by remember { mutableStateOf("") }
    OceanCard {
        F433Title(Icons.Filled.People, "Friend challenge", fmtMin(myMinutes))
        Spacer(Modifier.height(6.dp))
        T("This week · my code", 12, Ocean.Muted)
        T(myCode, 15, Ocean.Orange, true)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PrimaryBtn("Share code", Modifier.weight(1f)) { FriendChallenge.share(ctx) }
            GhostBtn("Copy", Modifier.weight(1f), Ocean.Orange) {
                copyText(ctx, myCode, "Code copied")
            }
        }
        Spacer(Modifier.height(12.dp))
        TextFieldOcean("Friend's code", input) { input = it; error = "" }
        if (error.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            T(error, 12, Ocean.DeepOrange, true)
        }
        Spacer(Modifier.height(8.dp))
        GhostBtn("Compare", Modifier.fillMaxWidth(), Ocean.Orange) {
            val r = FriendChallenge.compare(ctx, input)
            if (r == null) { error = "That code does not look right"; result = null }
            else {
                FriendChallenge.saveFriend(ctx, input)
                result = r
            }
        }
        val r = result
        if (r != null) {
            Spacer(Modifier.height(12.dp))
            if (!r.sameWeek) T("Friend's code is from another week", 12, Ocean.DeepOrange, true)
            val maxMin = maxOf(r.myMinutes, r.friendMinutes, 1)
            @Composable fun VsRow(label: String, mins: Int) {
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    T(label, 12, Ocean.Muted, modifier = Modifier.width(56.dp))
                    Box(Modifier.weight(1f)) { F433Bar(mins.toFloat() / maxMin) }
                    Spacer(Modifier.width(10.dp))
                    T(fmtMin(mins), 12, Ocean.Orange, true, Modifier.width(64.dp))
                }
            }
            VsRow("You", r.myMinutes)
            VsRow("Friend", r.friendMinutes)
            Spacer(Modifier.height(4.dp))
            T(when {
                r.diff > 0 -> "You are ahead by ${fmtMin(r.diff)}"
                r.diff < 0 -> "Friend is ahead by ${fmtMin(-r.diff)}"
                else -> "Level. Next session decides it."
            }, 13, Ocean.Text, true)
        }
    }
}

// =====================================================================
// Alarm receiver (revision + morning report)
// =====================================================================

/**
 * Manifest (exported=false; our own PendingIntents still deliver):
 * <receiver android:name=".Features433Receiver" android:exported="false"/>
 */
class Features433Receiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent?) {
        when (intent?.action) {
            RevisionReminder.ACTION -> RevisionReminder.onAlarm(
                c,
                intent.getStringExtra("revisionId") ?: "",
                intent.getStringExtra("revisionTitle") ?: "")
            MorningReport.ACTION -> {
                // Screen-time query for yesterday: keep it off the
                // main thread so the broadcast never ANRs.
                val pending = goAsync()
                Thread {
                    try { MorningReport.onAlarm(c) }
                    catch (_: Exception) {}
                    finally { pending.finish() }
                }.start()
            }
        }
    }
}
