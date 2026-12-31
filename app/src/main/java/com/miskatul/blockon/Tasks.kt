package com.miskatul.blockon

import android.app.AlarmManager
import android.app.DatePickerDialog
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miskatul.blockon.ui.Ocean
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * Task section (Focus · Task · Shield · Stats).
 *
 * One list, three kinds: STUDY (play starts a focus session, studied
 * minutes collect on the task), LIFE (tick + reminder, e.g. Shower,
 * Coaching) and COUNT (e.g. Drink water 5/8 with interval reminders).
 * Same Ocean theme, flat cards, one orange primary per screen.
 *
 * Persistence follows the existing pattern: one JSON string in the
 * "blockon" SharedPreferences via [Prefs], so it rides the existing
 * backup export/import with no extra work:
 *   "tasksJson"       — all tasks (in backup)
 *   "tasksSeededV1"   — seed-once flag (in backup, so deleting every
 *                       task or importing a backup never re-seeds)
 * Live, never-backup state uses the "taskLive" prefix so the backup
 * exclusion is a single prefix rule (see integration notes):
 *   "taskLiveAlertJson"      — alert shown/skipped/deferred state
 *   "taskLiveAlarmSlots"     — armed main-alarm slot count
 *   "taskLiveSessionId"      — study task of the running session
 *   "taskLiveSessionStartMs" — its start, for studied minutes
 *   "taskLivePendingId" / "taskLivePendingMin" — finished session
 *                       waiting for the "task done?" answer
 */

enum class TaskType { STUDY, LIFE, COUNT }
enum class TaskRepeat { NONE, DAILY, WEEKLY }
enum class TaskAlertLevel { FULL, NOTIFICATION, SILENT }

/** A tickable line inside a task; done is per date so repeating
 *  tasks start fresh each day. Bag checklist items reuse this. */
data class SubTask(
    val id: String,
    val title: String,
    val doneDates: Set<String> = emptySet()
) {
    fun isDoneOn(dateKey: String): Boolean = dateKey in doneDates
}
typealias BagItem = SubTask

data class BlockTask(
    val id: String,
    val title: String,
    val type: TaskType = TaskType.STUDY,
    /** Planned minutes (study / coaching). 0 = none. */
    val estimateMin: Int = 0,
    /** First (or only) date, yyyy-MM-dd. Repeat starts here. */
    val dateKey: String,
    /** Reminder / start minute of day, -1 = no time. */
    val timeMin: Int = -1,
    val repeat: TaskRepeat = TaskRepeat.NONE,
    /** Calendar.DAY_OF_WEEK values (1 Sun .. 7 Sat) for WEEKLY. */
    val repeatDays: Set<Int> = emptySet(),
    /** Top 3 pin. At most three pinned tasks occur on one day. */
    val pinned: Boolean = false,
    val subtasks: List<SubTask> = emptyList(),
    /** Dates this occurrence was completed (yyyy-MM-dd). */
    val doneDates: Set<String> = emptySet(),
    /** One-off tasks roll to the next day until done. */
    val carryOver: Boolean = true,
    val alertLevel: TaskAlertLevel = TaskAlertLevel.NOTIFICATION,
    // Count tasks (Drink water).
    val countGoal: Int = 0,
    val countByDate: Map<String, Int> = emptyMap(),
    /** Interval reminder minutes (0 = only at [timeMin]). */
    val countIntervalMin: Int = 0,
    // Coaching / class life tasks.
    val isCoaching: Boolean = false,
    val coachingTimeMin: Int = -1,
    val leaveTimeMin: Int = -1,
    val bagItems: List<BagItem> = emptyList(),
    /** Also keep a Shield routine for coaching time (see store). */
    val shieldRoutine: Boolean = false,
    // Study accounting.
    val studiedMin: Int = 0,
    val studiedByDate: Map<String, Int> = emptyMap(),
    val sortOrder: Int = 0,
    val createdAt: Long = System.currentTimeMillis(),
    /** Parent task id when this is an auto revision task. */
    val revisionOf: String = "",
    /** 1, 3 or 7 for revision tasks, else 0. */
    val revisionStage: Int = 0,
    /** Task-section lock: at the reminder/alert time the task holds
     *  the full screen for 30 seconds (see TaskAlertActivity).
     *  Default off; absent in pre-v4.35 JSON, which reads as off. */
    val lockOn: Boolean = false
) {
    /** Scheduled on [date] (exact date or a repeat day; no carry). */
    fun isScheduledOn(date: String): Boolean {
        if (date < dateKey) return false
        return when (repeat) {
            TaskRepeat.NONE -> date == dateKey
            TaskRepeat.DAILY -> true
            TaskRepeat.WEEKLY -> {
                val days = repeatDays.ifEmpty { setOf(TaskDates.dowOf(dateKey)) }
                TaskDates.dowOf(date) in days
            }
        }
    }

    /** Shows on [date]: scheduled, or carried over unfinished. */
    fun occursOn(date: String): Boolean {
        if (isScheduledOn(date)) return true
        if (repeat != TaskRepeat.NONE || !carryOver || date <= dateKey) return false
        // Carried until the day it is done (that day still shows it).
        return doneDates.none { it >= dateKey && it < date }
    }

    fun isCarriedOn(date: String): Boolean =
        occursOn(date) && !isScheduledOn(date)

    fun countOn(date: String): Int = countByDate[date] ?: 0

    fun isDoneOn(date: String): Boolean =
        date in doneDates ||
            (type == TaskType.COUNT && countGoal > 0 && countOn(date) >= countGoal)

    /** Minute of day the alert fires, -1 = no alert time. Coaching
     *  alerts at leave time, not class time. */
    fun alertMinOfDay(): Int =
        if (isCoaching && leaveTimeMin >= 0) leaveTimeMin else timeMin

    /** Minute used for Morning/Day/Evening/Night grouping. */
    fun groupMin(): Int {
        val m = when {
            isCoaching && leaveTimeMin >= 0 -> leaveTimeMin
            isCoaching && coachingTimeMin >= 0 -> coachingTimeMin
            else -> timeMin
        }
        return if (m >= 0) m else 12 * 60 // untimed sits in Day
    }

    fun studiedOn(date: String): Int = studiedByDate[date] ?: 0

    /** True when a reminder/alert instant exists for the lock (or a
     *  normal alert) to fire at: a set time, coaching leave time, or
     *  count-interval ticks (which start 8:00 when no time is set). */
    fun hasAlertTime(): Boolean =
        alertMinOfDay() >= 0 || (type == TaskType.COUNT && countIntervalMin > 0)

    /** Lock for one occurrence. A carried-over task locks only on
     *  its first day — never every day forever until done. Repeat
     *  tasks lock on each scheduled day, as set. */
    fun lockOnDate(date: String): Boolean = lockOn && !isCarriedOn(date)

    /** Counts toward study totals. New tasks default to STUDY type,
     *  so a Shower/Water/Sleep task must not inflate planned or
     *  studied minutes: only study-like tasks count. */
    fun countsAsStudy(): Boolean =
        type == TaskType.STUDY && titleCountsAsStudy(title)
}

/** Life words that make a task not-study, whatever its stored type. */
internal fun titleCountsAsStudy(title: String): Boolean {
    val words = title.lowercase().split(Regex("[^a-z]+")).toSet()
    val life = setOf("shower", "bath", "water", "sleep", "breakfast",
        "lunch", "dinner", "exercise", "walk", "running", "brush",
        "teeth", "medicine", "college", "school", "coaching", "eat",
        "food", "prayer", "namaz", "gym", "movie", "call",
        "shopping", "market", "play", "game")
    return words.intersect(life).isEmpty() &&
        "pack bag" !in title.lowercase()
}

/** Date keys are yyyy-MM-dd strings; they sort chronologically. */
object TaskDates {
    private fun fmt() = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    fun keyOf(ms: Long): String = fmt().format(Date(ms))
    fun todayKey(): String = keyOf(System.currentTimeMillis())
    fun parse(key: String): Calendar = Calendar.getInstance().apply {
        val p = key.split("-")
        set(Calendar.YEAR, p.getOrNull(0)?.toIntOrNull() ?: 1970)
        set(Calendar.MONTH, (p.getOrNull(1)?.toIntOrNull() ?: 1) - 1)
        set(Calendar.DAY_OF_MONTH, p.getOrNull(2)?.toIntOrNull() ?: 1)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }
    fun addDays(key: String, days: Int): String =
        keyOf(parse(key).apply { add(Calendar.DATE, days) }.timeInMillis)
    fun dowOf(key: String): Int = parse(key).get(Calendar.DAY_OF_WEEK)
    /** Epoch ms of [minOfDay] on [key]. */
    fun atMin(key: String, minOfDay: Int): Long =
        parse(key).apply { add(Calendar.MINUTE, minOfDay.coerceIn(0, 1439)) }.timeInMillis
    fun label(key: String): String = when (key) {
        todayKey() -> "Today"
        addDays(todayKey(), 1) -> "Tomorrow"
        addDays(todayKey(), -1) -> "Yesterday"
        else -> SimpleDateFormat("EEE d MMM", Locale.US).format(parse(key).time)
    }
    fun fullLabel(key: String): String =
        SimpleDateFormat("EEE d MMM", Locale.US).format(parse(key).time)
}

/* ---------------- JSON ---------------- */

private fun SubTask.toJson(): JSONObject = JSONObject()
    .put("id", id).put("title", title.take(120))
    .put("done", JSONArray(doneDates.sorted().takeLast(180)))

private fun subTaskFromJson(o: JSONObject): SubTask? {
    val title = o.optString("title").trim()
    if (title.isEmpty()) return null
    val done = mutableSetOf<String>()
    val a = o.optJSONArray("done") ?: JSONArray()
    for (i in 0 until a.length()) a.optString(i).takeIf { it.length == 10 }?.let { done.add(it) }
    return SubTask(o.optString("id").ifBlank { UUID.randomUUID().toString() },
        title.take(120), done)
}

private fun BlockTask.toJson(): JSONObject {
    val o = JSONObject()
    o.put("id", id); o.put("title", title.take(120)); o.put("type", type.name)
    o.put("estimateMin", estimateMin); o.put("dateKey", dateKey)
    o.put("timeMin", timeMin); o.put("repeat", repeat.name)
    o.put("repeatDays", JSONArray(repeatDays.filter { it in 1..7 }.sorted()))
    o.put("pinned", pinned)
    o.put("subtasks", JSONArray().also { a -> subtasks.take(30).forEach { a.put(it.toJson()) } })
    o.put("doneDates", JSONArray(doneDates.sorted().takeLast(365)))
    o.put("carryOver", carryOver); o.put("alertLevel", alertLevel.name)
    o.put("countGoal", countGoal)
    o.put("countByDate", JSONObject().also { m ->
        countByDate.entries.sortedBy { it.key }.takeLast(180).forEach { m.put(it.key, it.value) } })
    o.put("countIntervalMin", countIntervalMin)
    o.put("isCoaching", isCoaching); o.put("coachingTimeMin", coachingTimeMin)
    o.put("leaveTimeMin", leaveTimeMin)
    o.put("bagItems", JSONArray().also { a -> bagItems.take(20).forEach { a.put(it.toJson()) } })
    o.put("shieldRoutine", shieldRoutine)
    o.put("studiedMin", studiedMin)
    o.put("studiedByDate", JSONObject().also { m ->
        studiedByDate.entries.sortedBy { it.key }.takeLast(365).forEach { m.put(it.key, it.value) } })
    o.put("sortOrder", sortOrder); o.put("createdAt", createdAt)
    o.put("revisionOf", revisionOf); o.put("revisionStage", revisionStage)
    o.put("lockOn", lockOn)
    return o
}

private fun taskFromJson(o: JSONObject): BlockTask? {
    val title = o.optString("title").trim()
    val dateKey = o.optString("dateKey")
    if (title.isEmpty() || dateKey.length != 10) return null
    fun <E : Enum<E>> enumOf(name: String, values: Array<E>, fallback: E): E =
        values.firstOrNull { it.name == name } ?: fallback
    fun intMap(key: String): Map<String, Int> {
        val m = mutableMapOf<String, Int>()
        val obj = o.optJSONObject(key) ?: return m
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            if (k.length == 10) m[k] = obj.optInt(k, 0).coerceIn(0, 100000)
        }
        return m
    }
    fun subList(key: String, cap: Int): List<SubTask> {
        val out = mutableListOf<SubTask>()
        val a = o.optJSONArray(key) ?: return out
        for (i in 0 until minOf(a.length(), cap))
            a.optJSONObject(i)?.let { subTaskFromJson(it)?.let(out::add) }
        return out
    }
    val days = mutableSetOf<Int>()
    val da = o.optJSONArray("repeatDays") ?: JSONArray()
    for (i in 0 until da.length()) da.optInt(i, 0).takeIf { it in 1..7 }?.let { days.add(it) }
    val done = mutableSetOf<String>()
    val dd = o.optJSONArray("doneDates") ?: JSONArray()
    for (i in 0 until dd.length()) dd.optString(i).takeIf { it.length == 10 }?.let { done.add(it) }
    return BlockTask(
        id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
        title = title.take(120),
        type = enumOf(o.optString("type"), TaskType.values(), TaskType.STUDY),
        estimateMin = o.optInt("estimateMin", 0).coerceIn(0, 1440),
        dateKey = dateKey,
        timeMin = o.optInt("timeMin", -1).let { if (it in 0..1439) it else -1 },
        repeat = enumOf(o.optString("repeat"), TaskRepeat.values(), TaskRepeat.NONE),
        repeatDays = days,
        pinned = o.optBoolean("pinned"),
        subtasks = subList("subtasks", 30),
        doneDates = done,
        carryOver = o.optBoolean("carryOver", true),
        alertLevel = enumOf(o.optString("alertLevel"), TaskAlertLevel.values(),
            TaskAlertLevel.NOTIFICATION),
        countGoal = o.optInt("countGoal", 0).coerceIn(0, 999),
        countByDate = intMap("countByDate"),
        countIntervalMin = o.optInt("countIntervalMin", 0).coerceIn(0, 1440),
        isCoaching = o.optBoolean("isCoaching"),
        coachingTimeMin = o.optInt("coachingTimeMin", -1).let { if (it in 0..1439) it else -1 },
        leaveTimeMin = o.optInt("leaveTimeMin", -1).let { if (it in 0..1439) it else -1 },
        bagItems = subList("bagItems", 20),
        shieldRoutine = o.optBoolean("shieldRoutine"),
        studiedMin = o.optInt("studiedMin", 0).coerceIn(0, 1000000),
        studiedByDate = intMap("studiedByDate"),
        sortOrder = o.optInt("sortOrder", 0),
        createdAt = o.optLong("createdAt", System.currentTimeMillis()),
        revisionOf = o.optString("revisionOf"),
        revisionStage = o.optInt("revisionStage", 0).coerceIn(0, 30),
        // Absent in old saves/backups -> false; unknown to old app
        // versions, which ignore it. No migration needed.
        lockOn = o.optBoolean("lockOn")
    )
}

/* ---------------- Store ---------------- */

object TaskStore {
    const val KEY_TASKS = "tasksJson"
    const val KEY_SEEDED = "tasksSeededV1"

    /** All tasks. No pre-made/default tasks: a fresh install starts
     *  empty and the user adds their own with +. Existing tasks from
     *  earlier versions/backups are kept untouched. */
    @Synchronized
    fun all(c: Context): MutableList<BlockTask> {
        if (!Prefs.getBool(c, KEY_SEEDED)) {
            Prefs.setBool(c, KEY_SEEDED, true)
            TaskScheduler.scheduleAll(c)
        }
        return load(c)
    }

    private fun load(c: Context): MutableList<BlockTask> {
        val raw = Prefs.getStr(c, KEY_TASKS, "[]")
        val out = mutableListOf<BlockTask>()
        try {
            val a = JSONArray(raw)
            for (i in 0 until a.length())
                a.optJSONObject(i)?.let { taskFromJson(it)?.let(out::add) }
        } catch (_: Exception) {
            Prefs.quarantine(c, KEY_TASKS, raw)
        }
        return out.sortedWith(compareBy({ it.sortOrder }, { it.createdAt }))
            .toMutableList()
    }

    @Synchronized
    fun saveAll(c: Context, list: List<BlockTask>, reschedule: Boolean = true) {
        val a = JSONArray()
        // Over-cap tasks are counted for the warning banner/notify
        // in TaskScheduler, never silently dropped.
        Prefs.setInt(c, "taskLiveDropped",
            (list.size - TaskScheduler.MAX_TASKS).coerceAtLeast(0))
        list.take(TaskScheduler.MAX_TASKS).forEach { a.put(it.toJson()) }
        Prefs.setStr(c, KEY_TASKS, a.toString())
        if (reschedule) TaskScheduler.scheduleAll(c)
    }

    fun find(c: Context, id: String): BlockTask? = all(c).firstOrNull { it.id == id }

    /** Insert or replace; new tasks go to the end. Also keeps the
     *  coaching Shield routine in step (see [syncCoachingRoutine]). */
    @Synchronized
    fun upsert(c: Context, task: BlockTask): BlockTask {
        val list = all(c)
        val idx = list.indexOfFirst { it.id == task.id }
        val saved = if (idx >= 0) task
            else task.copy(sortOrder = (list.maxOfOrNull { it.sortOrder } ?: -1) + 1)
        if (idx >= 0) list[idx] = saved else list.add(saved)
        saveAll(c, list)
        syncCoachingRoutine(c, saved)
        return saved
    }

    @Synchronized
    fun delete(c: Context, id: String): BlockTask? {
        val list = all(c)
        val gone = list.firstOrNull { it.id == id } ?: return null
        list.removeAll { it.id == id }
        saveAll(c, list)
        TaskScheduler.cancelTaskExtras(c, id)
        syncCoachingRoutine(c, gone.copy(shieldRoutine = false))
        return gone
    }

    /** Undo a delete (or any snapshot) without side effects. */
    @Synchronized
    fun restore(c: Context, task: BlockTask) {
        val list = all(c)
        if (list.none { it.id == task.id }) { list.add(task); saveAll(c, list) }
        syncCoachingRoutine(c, task)
    }


    fun forDate(c: Context, dateKey: String): List<BlockTask> =
        all(c).filter { it.occursOn(dateKey) }

    /**
     * Mark one occurrence done / not done. Finishing a study task
     * creates its 1 / 3 / 7-day revision tasks (once each; un-ticking
     * later keeps them, they may already hold progress).
     * Returns the updated task, or null if it no longer exists.
     */
    @Synchronized
    fun setDone(c: Context, id: String, dateKey: String, done: Boolean): BlockTask? {
        val list = all(c)
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return null
        var task = list[idx]
        task = if (done) {
            val withDone = task.copy(doneDates = task.doneDates + dateKey)
            if (task.type == TaskType.COUNT && task.countGoal > 0)
                withDone.copy(countByDate = task.countByDate +
                    (dateKey to maxOf(task.countOn(dateKey), task.countGoal)))
            else withDone
        } else {
            val cleared = task.copy(doneDates = task.doneDates - dateKey)
            if (task.type == TaskType.COUNT && task.countGoal > 0 &&
                task.countOn(dateKey) >= task.countGoal)
                cleared.copy(countByDate = task.countByDate +
                    (dateKey to (task.countGoal - 1).coerceAtLeast(0)))
            else cleared
        }
        list[idx] = task
        if (done && task.countsAsStudy() && task.revisionStage == 0 &&
            RevisionReminder.isEnabled(c)) {
            for (stage in listOf(1, 3, 7)) {
                val revDate = TaskDates.addDays(dateKey, stage)
                val exists = list.any { it.revisionOf == task.id && it.dateKey == revDate }
                if (!exists) list.add(BlockTask(
                    id = UUID.randomUUID().toString(),
                    title = "Revision: ${task.title}",
                    type = TaskType.STUDY,
                    estimateMin = if (task.estimateMin > 0)
                        maxOf(15, task.estimateMin / 2) else 25,
                    dateKey = revDate, timeMin = task.timeMin,
                    repeat = TaskRepeat.NONE, carryOver = true,
                    alertLevel = task.alertLevel,
                    sortOrder = (list.maxOfOrNull { it.sortOrder } ?: -1) + 1,
                    revisionOf = task.id, revisionStage = stage))
            }
        }
        saveAll(c, list)
        return task
    }


    /** Count +1 / -1 for one date; reaching the goal ticks it done.
     *  Returns the new count. */
    @Synchronized
    fun addCount(c: Context, id: String, dateKey: String, delta: Int = 1): Int {
        val list = all(c)
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return 0
        val task = list[idx]
        val next = (task.countOn(dateKey) + delta).coerceIn(0, 999)
        val done = task.countGoal > 0 && next >= task.countGoal
        list[idx] = task.copy(
            countByDate = task.countByDate + (dateKey to next),
            doneDates = if (done) task.doneDates + dateKey
                        else task.doneDates - dateKey)
        saveAll(c, list)
        return next
    }

    /** Pin / unpin. False when today's Top 3 is already full. */
    @Synchronized
    fun togglePin(c: Context, id: String, dateKey: String): Boolean {
        val list = all(c)
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return false
        val task = list[idx]
        if (!task.pinned) {
            val pinnedToday = list.count {
                it.id != id && it.pinned && it.occursOn(dateKey) && !it.isDoneOn(dateKey)
            }
            if (pinnedToday >= 3) return false
        }
        list[idx] = task.copy(pinned = !task.pinned)
        saveAll(c, list)
        return true
    }

    /** Lock on/off for one task; reschedules its alert (a locked
     *  task fires full-screen even at Notification/Silent level).
     *  Returns the new state, or null if the task is gone. */
    @Synchronized
    fun toggleLock(c: Context, id: String): Boolean? {
        val list = all(c)
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return null
        list[idx] = list[idx].copy(lockOn = !list[idx].lockOn)
        saveAll(c, list)
        return list[idx].lockOn
    }

    @Synchronized
    fun toggleSubtask(c: Context, taskId: String, subId: String, dateKey: String) {
        mutate(c, taskId) { task ->
            task.copy(subtasks = task.subtasks.map { s ->
                if (s.id != subId) s else s.copy(doneDates =
                    if (dateKey in s.doneDates) s.doneDates - dateKey
                    else s.doneDates + dateKey)
            })
        }
    }

    @Synchronized
    fun toggleBagItem(c: Context, taskId: String, itemId: String, dateKey: String) {
        mutate(c, taskId) { task ->
            task.copy(bagItems = task.bagItems.map { s ->
                if (s.id != itemId) s else s.copy(doneDates =
                    if (dateKey in s.doneDates) s.doneDates - dateKey
                    else s.doneDates + dateKey)
            })
        }
    }

    /** Studied minutes from a finished focus session land here. */
    @Synchronized
    fun addStudiedMinutes(c: Context, id: String, minutes: Int,
                          dateKey: String = TaskDates.todayKey()) {
        if (minutes <= 0) return
        mutate(c, id) { task ->
            task.copy(
                studiedMin = task.studiedMin + minutes,
                studiedByDate = task.studiedByDate +
                    (dateKey to (task.studiedOn(dateKey) + minutes)))
        }
    }

    private fun mutate(c: Context, id: String, change: (BlockTask) -> BlockTask) {
        val list = all(c)
        val idx = list.indexOfFirst { it.id == id }
        if (idx < 0) return
        list[idx] = change(list[idx])
        saveAll(c, list)
    }

    /* Coaching Shield routine: one routine per coaching task, kept in
       step with its days / class time / length. Routine id is derived
       from the task id so edits find the same routine. If that
       routine is running right now, Prefs.setRoutines refuses the
       change (escape protection) and it syncs on the next edit. */
    fun coachingRoutineId(taskId: String): Long =
        900_000_000L + (taskId.hashCode() and 0xFFFFF)

    @Synchronized
    fun syncCoachingRoutine(c: Context, task: BlockTask) {
        val rid = coachingRoutineId(task.id)
        val routines = Prefs.routines(c)
        val existing = routines.firstOrNull { it.id == rid }
        val want = task.isCoaching && task.shieldRoutine &&
            task.coachingTimeMin >= 0
        if (!want) {
            if (existing != null) Prefs.setRoutines(c, routines.filter { it.id != rid })
            return
        }
        val days = when (task.repeat) {
            TaskRepeat.DAILY -> (1..7).toSet()
            TaskRepeat.WEEKLY -> task.repeatDays.ifEmpty { setOf(TaskDates.dowOf(task.dateKey)) }
            TaskRepeat.NONE -> setOf(TaskDates.dowOf(task.dateKey))
        }
        val length = if (task.estimateMin > 0) task.estimateMin else 60
        val end = (task.coachingTimeMin + length) % 1440
        val routine = Routine(
            id = rid, name = task.title.take(80),
            startMin = task.coachingTimeMin,
            endMin = if (end == task.coachingTimeMin) (end + 1) % 1440 else end,
            days = days, on = true, apps = emptySet(), sleep = false)
        if (existing == routine) return
        Prefs.setRoutines(c, routines.filter { it.id != rid } + routine)
    }
}

/* ---------------- Focus session link ---------------- */

/**
 * Study task <-> focus session. Play records the task id in live
 * prefs, then starts the normal strict session; when the session
 * finishes, [onSessionFinished] banks the minutes on the task and
 * leaves a pending "task done?" for [TaskSessionAskDialog].
 */
object TaskSession {
    const val KEY_ID = "taskLiveSessionId"
    const val KEY_START = "taskLiveSessionStartMs"
    const val KEY_PENDING_ID = "taskLivePendingId"
    const val KEY_PENDING_MIN = "taskLivePendingMin"

    /** Default play behaviour (coordinator may pass its own starter
     *  to TaskTab instead). Mirrors DiveTab.startDive. */
    fun begin(c: Context, task: BlockTask): Boolean {
        if (!task.countsAsStudy()) return false
        if (!lockReady(c)) return false
        val minutes = Prefs.clampSessionMinutes(
            if (task.estimateMin > 0) task.estimateMin else 25)
        Prefs.setStr(c, KEY_ID, task.id)
        Prefs.setLong(c, KEY_START, System.currentTimeMillis())
        Prefs.setInt(c, "focusMinutes", minutes)
        val ok = Prefs.startSession(c, minutes, false, "", true, false)
        if (!ok) { clear(c); return false }
        Prefs.setInt(c, "sessionStudySavedMin", 0)
        return true
    }

    fun currentTaskId(c: Context): String = Prefs.getStr(c, KEY_ID)

    fun clear(c: Context) {
        Prefs.setStr(c, KEY_ID, ""); Prefs.setLong(c, KEY_START, 0)
    }

    /**
     * Call when a focus session ends (congrats shown / dismissed).
     * Banks studied minutes and queues the done question.
     * [minutes] < 0 reads the finished-session minutes, falling back
     * to elapsed time since play. Returns the task, if any.
     */
    @Synchronized
    fun onSessionFinished(c: Context, minutes: Int = -1): BlockTask? {
        val id = currentTaskId(c)
        if (id.isEmpty()) return null
        val start = Prefs.getLong(c, KEY_START)
        clear(c)
        val task = TaskStore.find(c, id) ?: return null
        var mins = minutes
        if (mins < 0) mins = Prefs.lastSessionFinishedMinutes(c)
        if (mins <= 0 && start > 0)
            mins = ((System.currentTimeMillis() - start) / 60000L).toInt()
        mins = mins.coerceIn(0, Prefs.SESSION_MAX_MINUTES)
        if (mins > 0) TaskStore.addStudiedMinutes(c, id, mins)
        Prefs.setStr(c, KEY_PENDING_ID, id)
        Prefs.setInt(c, KEY_PENDING_MIN, mins)
        return TaskStore.find(c, id)
    }

    /** Finished task waiting for its done answer, with minutes. */
    fun pendingAsk(c: Context): Pair<BlockTask, Int>? {
        val id = Prefs.getStr(c, KEY_PENDING_ID)
        if (id.isEmpty()) return null
        val task = TaskStore.find(c, id)
        if (task == null) { resolveAsk(c, false); return null }
        return task to Prefs.getInt(c, KEY_PENDING_MIN)
    }

    fun resolveAsk(c: Context, done: Boolean) {
        val id = Prefs.getStr(c, KEY_PENDING_ID)
        Prefs.setStr(c, KEY_PENDING_ID, ""); Prefs.setInt(c, KEY_PENDING_MIN, 0)
        if (done && id.isNotEmpty())
            TaskStore.setDone(c, id, TaskDates.todayKey(), true)
    }
}

/* ---------------- Stats / reports ---------------- */

data class TaskDaySummary(
    val dateKey: String, val total: Int, val done: Int,
    val studyTotal: Int, val studyDone: Int,
    val lifeTotal: Int, val lifeDone: Int,
    val countTotal: Int, val countDone: Int,
    val plannedMin: Int, val studiedMin: Int,
    val topTitles: List<String>, val coachingTitles: List<String>
)

object TaskStats {
    fun daySummary(c: Context, dateKey: String = TaskDates.todayKey()): TaskDaySummary {
        val tasks = TaskStore.forDate(c, dateKey)
        fun doneOf(list: List<BlockTask>) = list.count { it.isDoneOn(dateKey) }
        val study = tasks.filter { it.countsAsStudy() }
        val count = tasks.filter { it.type == TaskType.COUNT }
        val life = tasks.filter { !it.countsAsStudy() && it.type != TaskType.COUNT }
        return TaskDaySummary(
            dateKey = dateKey, total = tasks.size, done = doneOf(tasks),
            studyTotal = study.size, studyDone = doneOf(study),
            lifeTotal = life.size, lifeDone = doneOf(life),
            countTotal = count.size, countDone = doneOf(count),
            // Planned/studied minutes: study-like tasks only, so
            // Shower 45m never reads as planned study.
            plannedMin = study.sumOf { it.estimateMin },
            studiedMin = study.sumOf { it.studiedOn(dateKey) },
            topTitles = tasks.filter { it.pinned && !it.isDoneOn(dateKey) }
                .take(3).map { it.title },
            coachingTitles = tasks.filter { it.isCoaching }.map { it.title })
    }

    /** Done/total over the last 7 days incl. today (Task report). */
    fun weekSummary(c: Context): Pair<Int, Int> {
        var done = 0; var total = 0
        val cal = Calendar.getInstance()
        repeat(7) {
            val key = TaskDates.keyOf(cal.timeInMillis)
            val day = daySummary(c, key)
            done += day.done; total += day.total
            cal.add(Calendar.DATE, -1)
        }
        return done to total
    }
}

/* ---------------- Alert state (live, never in backup) ---------------- */

data class TaskAlertState(
    val shown: Int = 0,
    val lastShownAt: Long = 0,
    val skipped: Boolean = false,
    val deferredSince: Long = 0
)

object TaskAlertStates {
    const val KEY = "taskLiveAlertJson"

    private fun load(c: Context): MutableMap<String, TaskAlertState> {
        val out = mutableMapOf<String, TaskAlertState>()
        try {
            val o = JSONObject(Prefs.getStr(c, KEY, "{}"))
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = o.optJSONObject(k) ?: continue
                out[k] = TaskAlertState(
                    shown = v.optInt("shown", 0),
                    lastShownAt = v.optLong("last", 0),
                    skipped = v.optBoolean("skipped"),
                    deferredSince = v.optLong("deferred", 0))
            }
        } catch (_: Exception) {}
        return out
    }

    private fun key(taskId: String, dateKey: String) = "$taskId|$dateKey"

    @Synchronized
    fun entries(c: Context): Map<String, TaskAlertState> = load(c)

    @Synchronized
    fun get(c: Context, taskId: String, dateKey: String): TaskAlertState =
        load(c)[key(taskId, dateKey)] ?: TaskAlertState()

    @Synchronized
    fun put(c: Context, taskId: String, dateKey: String, state: TaskAlertState) {
        val map = load(c)
        map[key(taskId, dateKey)] = state
        // Prune entries older than 14 days; live state stays tiny.
        val cutoff = TaskDates.addDays(TaskDates.todayKey(), -14)
        val o = JSONObject()
        map.forEach { (k, v) ->
            val date = k.substringAfterLast('|')
            if (date >= cutoff) o.put(k, JSONObject()
                .put("shown", v.shown).put("last", v.lastShownAt)
                .put("skipped", v.skipped).put("deferred", v.deferredSince))
        }
        Prefs.setStr(c, KEY, o.toString())
    }
}

/* ---------------- Reminder scheduling ---------------- */

/**
 * Exact alarms, same pattern as Prefs.scheduleRoutines: one main
 * alarm per task (its next occurrence / next count tick), re-armed
 * on every save and after every alert. Snooze / repeat / deferred
 * alarms live in a separate request-code range so re-arming the
 * main alarms never cancels them.
 */
object TaskScheduler {
    const val ACTION_ALERT = "com.miskatul.blockon.TASK_ALERT"
    const val ACTION_DONE = "com.miskatul.blockon.TASK_DONE"
    const val ACTION_SNOOZE = "com.miskatul.blockon.TASK_SNOOZE"
    private const val MAIN_BASE = 20000
    private const val EXTRA_BASE = 22000
    // Store cap is 300 tasks; request codes 20000..20299 stay clear
    // of the extra-alarm range at 22000, so every stored task arms.
    const val MAX_TASKS = 300
    private const val ROLL_MS = 7L * 86400000L

    private fun extraCode(taskId: String, kind: String): Int =
        EXTRA_BASE + ((taskId + kind).hashCode() and 0x3FF)

    private fun pending(c: Context, code: Int, taskId: String,
                        dateKey: String, kind: String, attempt: Int): PendingIntent =
        PendingIntent.getBroadcast(c, code,
            Intent(c, TaskAlertReceiver::class.java).setAction(ACTION_ALERT)
                .putExtra("taskId", taskId).putExtra("dateKey", dateKey)
                .putExtra("kind", kind).putExtra("attempt", attempt),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun setAlarm(c: Context, atMs: Long, pi: PendingIntent) {
        if (atMs <= System.currentTimeMillis()) return
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms())
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi)
        } catch (_: SecurityException) {
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, atMs, pi) }
            catch (_: Exception) {}
        } catch (_: Exception) {}
    }

    private fun cancel(c: Context, pi: PendingIntent) {
        try { c.getSystemService(AlarmManager::class.java)?.cancel(pi) }
        catch (_: Exception) {}
    }

    /** Tasks whose next alert could not be armed (cap), for UI. */
    fun unscheduledCount(c: Context): Int =
        Prefs.getInt(c, "taskLiveUnscheduled").coerceAtLeast(0) +
            Prefs.getInt(c, "taskLiveDropped").coerceAtLeast(0)

    /** (Re)arm every task's next alert. Safe to call often.
     *  Not synchronized: TaskStore calls this while holding its own
     *  lock, and this calls back into TaskStore.
     *  Alerts further than 7 days out arm a rolling "reschedule"
     *  wake-up instead of a far exact alarm, so a task dated next
     *  month/year eventually arms for real. Tasks beyond the cap
     *  are counted and warned about, never silently dropped. */
    fun scheduleAll(c: Context) {
        val all = TaskStore.all(c)
        val now = System.currentTimeMillis()
        val states = TaskAlertStates.entries(c)
        val planned = all.map { it to nextAlertAt(c, it, now, states) }
            .sortedWith(compareBy({ it.second?.first ?: Long.MAX_VALUE },
                { it.first.sortOrder }))
        val armed = planned.take(MAX_TASKS)
        val unscheduled = planned.drop(MAX_TASKS).count { (task, next) ->
            next != null || (task.hasAlertTime() &&
                !(task.alertLevel == TaskAlertLevel.SILENT && !task.lockOn) &&
                (task.repeat != TaskRepeat.NONE ||
                    (task.carryOver &&
                        task.doneDates.none { it >= task.dateKey })))
        }
        val prevSlots = Prefs.getInt(c, "taskLiveAlarmSlots")
            .coerceIn(0, MAX_TASKS)
        for (idx in armed.size until maxOf(prevSlots, armed.size))
            cancel(c, pending(c, MAIN_BASE + idx, "", "", "main", 0))
        armed.forEachIndexed { idx, (task, next) ->
            when {
                next == null -> {
                    // No occurrence inside the search window (e.g. a
                    // year of done/skipped repeats): roll weekly so
                    // it arms when its turn comes, if it can recur.
                    val canRecur = task.hasAlertTime() &&
                        !(task.alertLevel == TaskAlertLevel.SILENT &&
                            !task.lockOn) &&
                        (task.repeat != TaskRepeat.NONE ||
                            (task.carryOver &&
                                task.doneDates.none { it >= task.dateKey }))
                    if (canRecur) setAlarm(c, now + ROLL_MS,
                        pending(c, MAIN_BASE + idx, task.id, "",
                            "reschedule", 0))
                    else cancel(c, pending(c, MAIN_BASE + idx,
                        task.id, "", "main", 0))
                }
                next.first > now + ROLL_MS -> setAlarm(c, now + ROLL_MS,
                    pending(c, MAIN_BASE + idx, task.id, next.second,
                        "reschedule", 0))
                else -> setAlarm(c, next.first,
                    pending(c, MAIN_BASE + idx, task.id, next.second,
                        "main", 0))
            }
        }
        Prefs.setInt(c, "taskLiveAlarmSlots", armed.size)
        Prefs.setInt(c, "taskLiveUnscheduled", unscheduled)
        // A queued simultaneous alert whose showing alert died
        // without draining gets its turn on the next re-arm.
        TaskAlertQueue.drainIfFree(c)
        val dropped = Prefs.getInt(c, "taskLiveDropped").coerceAtLeast(0)
        if (unscheduled + dropped > 0) {
            val today = TaskDates.todayKey()
            if (Prefs.getStr(c, "taskLiveCapWarnDay") != today) {
                Prefs.setStr(c, "taskLiveCapWarnDay", today)
                Notify.show(c, 9105, "Too many tasks",
                    "${unscheduled + dropped} task reminders not armed. Delete old tasks.",
                    high = true)
            }
        }
    }

    /**
     * Next alert instant + its date key, or null. One-off tasks jump
     * straight to their date however far ahead it is; repeats are
     * searched a year out (done/skipped occurrences passed over),
     * and scheduleAll rolls weekly beyond that. An alert missed by
     * under 30 minutes fires almost at once instead of being lost.
     */
    fun nextAlertAt(c: Context, task: BlockTask,
                    now: Long = System.currentTimeMillis()): Pair<Long, String>? =
        nextAlertAt(c, task, now, TaskAlertStates.entries(c))

    private fun nextAlertAt(c: Context, task: BlockTask, now: Long,
                            states: Map<String, TaskAlertState>):
            Pair<Long, String>? {
        if (task.alertLevel == TaskAlertLevel.SILENT && !task.lockOn) return null
        // Per-date silent check is in the loop: a carried-over
        // occurrence has no lock, so Silent stays silent that day.
        val countTicks = task.type == TaskType.COUNT &&
            task.countIntervalMin > 0
        if (!countTicks && task.alertMinOfDay() < 0) return null
        val today = TaskDates.todayKey()
        // Start at the first date the task can occur: today for
        // repeats/carried tasks, its own date for a future one-off.
        val firstDate = if (task.dateKey > today) task.dateKey else today
        val startOffset = ((TaskDates.parse(firstDate).timeInMillis -
            TaskDates.parse(today).timeInMillis) / 86400000L).toInt()
            .coerceAtLeast(0)
        for (add in startOffset..startOffset + 370) {
            val date = TaskDates.addDays(today, add)
            if (!task.occursOn(date) || task.isDoneOn(date)) continue
            if (task.alertLevel == TaskAlertLevel.SILENT &&
                !task.lockOnDate(date)) continue
            val state = states["${task.id}|$date"]
            if (state?.skipped == true) continue
            if (countTicks) {
                if (task.countGoal > 0 && task.countOn(date) >= task.countGoal) continue
                val start = if (task.timeMin >= 0) task.timeMin else 8 * 60
                var tick = start
                var guard = 0
                while (tick <= 22 * 60 && guard++ < 48) {
                    val at = TaskDates.atMin(date, tick)
                    if (at > now) return at to date
                    if (add == 0 && now - at < 30 * 60000L &&
                        (state?.lastShownAt ?: 0L) < at)
                        return (now + 10000L) to date
                    tick += task.countIntervalMin
                }
                continue
            }
            val at = TaskDates.atMin(date, task.alertMinOfDay())
            if (at > now) return at to date
            if (add == 0 && now - at < 30 * 60000L &&
                (state?.shown ?: 0) == 0)
                return (now + 10000L) to date
            // One-off, alert time passed today, carry-over: tomorrow's
            // carried occurrence is the next chance (loop reaches it).
            if (task.repeat == TaskRepeat.NONE && !task.carryOver &&
                date >= task.dateKey) return null
        }
        return null
    }

    /** Snooze 5 minutes; does not spend a repeat attempt. */
    fun scheduleSnooze(c: Context, taskId: String, dateKey: String,
                       attempt: Int, minutes: Int = 5) {
        setAlarm(c, System.currentTimeMillis() + minutes * 60000L,
            pending(c, extraCode(taskId, "snooze"), taskId, dateKey, "snooze", attempt))
    }

    /** Second (and last) full-screen showing, 10 minutes later. */
    fun scheduleRepeat(c: Context, taskId: String, dateKey: String, attempt: Int) {
        setAlarm(c, System.currentTimeMillis() + 10 * 60000L,
            pending(c, extraCode(taskId, "repeat"), taskId, dateKey, "repeat", attempt))
    }

    /** Lock / call guard: check again in 5 minutes. */
    fun scheduleDeferred(c: Context, taskId: String, dateKey: String, attempt: Int) {
        setAlarm(c, System.currentTimeMillis() + 5 * 60000L,
            pending(c, extraCode(taskId, "deferred"), taskId, dateKey, "deferred", attempt))
    }

    fun cancelTaskExtras(c: Context, taskId: String) {
        for (kind in listOf("snooze", "repeat", "deferred"))
            cancel(c, pending(c, extraCode(taskId, kind), taskId, "", kind, 0))
    }

    /**
     * A lock just ended: re-check deferred alerts now instead of
     * waiting for their 5-minute defer alarm. Coordinator calls
     * this after a session / routine finishes.
     */
    fun recheckDeferred(c: Context) {
        val today = TaskDates.todayKey()
        TaskAlertStates.entries(c).forEach { (k, state) ->
            if (state.deferredSince > 0) {
                val taskId = k.substringBeforeLast('|')
                val dateKey = k.substringAfterLast('|')
                if (dateKey >= TaskDates.addDays(today, -1))
                    setAlarm(c, System.currentTimeMillis() + 2000L,
                        pending(c, extraCode(taskId, "deferred"),
                            taskId, dateKey, "deferred", 0))
            }
        }
    }
}

/* ---------------- Task tab UI ---------------- */

internal fun taskIcon(task: BlockTask): ImageVector {
    val n = task.title.lowercase()
    return when {
        task.isCoaching -> Icons.Filled.School
        task.type == TaskType.STUDY -> Icons.Filled.MenuBook
        task.type == TaskType.COUNT -> Icons.Filled.LocalDrink
        "shower" in n || "bath" in n -> Icons.Filled.Shower
        "college" in n || "school" in n -> Icons.Filled.School
        "sleep" in n -> Icons.Filled.Bedtime
        "exercise" in n || "walk" in n || "run" in n -> Icons.Filled.DirectionsRun
        "medicine" in n -> Icons.Filled.Medication
        "bag" in n -> Icons.Filled.Backpack
        "brush" in n || "teeth" in n -> Icons.Filled.Brush
        "breakfast" in n || "lunch" in n || "dinner" in n || "eat" in n ->
            Icons.Filled.Restaurant
        "water" in n -> Icons.Filled.LocalDrink
        else -> Icons.Filled.Favorite
    }
}

private fun repeatLabel(task: BlockTask): String = when (task.repeat) {
    TaskRepeat.NONE -> ""
    TaskRepeat.DAILY -> "Daily"
    TaskRepeat.WEEKLY -> {
        val names = listOf("Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")
        val days = task.repeatDays.ifEmpty { setOf(TaskDates.dowOf(task.dateKey)) }
        if (days.size == 7) "Daily"
        else days.sorted().joinToString(" ") { names[it - 1] }
    }
}

private fun taskMeta(task: BlockTask, dateKey: String): String {
    val parts = mutableListOf<String>()
    when {
        task.isCoaching && task.leaveTimeMin >= 0 ->
            parts.add("Leave ${fmtClockMin(task.leaveTimeMin)}")
        task.timeMin >= 0 -> parts.add(fmtClockMin(task.timeMin))
    }
    if (task.isCoaching && task.coachingTimeMin >= 0)
        parts.add("Class ${fmtClockMin(task.coachingTimeMin)}")
    if (task.estimateMin > 0 && task.type == TaskType.STUDY)
        parts.add(fmtMin(task.estimateMin))
    if (task.isCarriedOn(dateKey)) parts.add("Carried")
    repeatLabel(task).takeIf { it.isNotEmpty() }?.let { parts.add(it) }
    if (task.subtasks.isNotEmpty())
        parts.add("${task.subtasks.count { it.isDoneOn(dateKey) }}/${task.subtasks.size}")
    if (task.bagItems.isNotEmpty())
        parts.add("Bag ${task.bagItems.count { it.isDoneOn(dateKey) }}/${task.bagItems.size}")
    return parts.joinToString(" · ")
}

private fun groupName(minOfDay: Int): String = when (minOfDay) {
    in 5 * 60 until 12 * 60 -> "Morning"
    in 12 * 60 until 17 * 60 -> "Day"
    in 17 * 60 until 21 * 60 -> "Evening"
    else -> "Night"
}
private val GROUP_ORDER = listOf("Morning", "Day", "Evening", "Night")

/** "Task done?" after a study session, wherever it is placed. */
@Composable
fun TaskSessionAskDialog(onResolved: () -> Unit = {}) {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf(TaskSession.pendingAsk(ctx)) }
    OnResumeEffect { pending = TaskSession.pendingAsk(ctx) }
    val p = pending ?: return
    AlertDialog(
        onDismissRequest = {
            TaskSession.resolveAsk(ctx, false); pending = null; onResolved()
        },
        containerColor = Ocean.Card,
        title = { T("Task finished?", 20, Ocean.Text, true) },
        text = {
            T(p.first.title + if (p.second > 0) " · ${fmtMin(p.second)} studied" else "",
                15, Ocean.Muted)
        },
        confirmButton = {
            PrimaryBtn("Done") {
                TaskSession.resolveAsk(ctx, true); pending = null; onResolved()
            }
        },
        dismissButton = {
            GhostBtn("Not yet") {
                TaskSession.resolveAsk(ctx, false); pending = null; onResolved()
            }
        })
}

/**
 * The Task tab. [onStartStudy] lets the coordinator own session
 * start (return true when started); default is [TaskSession.begin]
 * plus [onSession] to show the session screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskTab(refresh: Int, onPage: (String) -> Unit, bump: () -> Unit,
            onSession: () -> Unit = {},
            onStartStudy: ((BlockTask) -> Boolean)? = null) {
    val ctx = LocalContext.current
    var tasks by remember { mutableStateOf(TaskStore.all(ctx)) }
    var filter by remember { mutableStateOf("Today") }
    var editing by remember { mutableStateOf<BlockTask?>(null) }
    var adding by remember { mutableStateOf(false) }
    var confirmPlay by remember { mutableStateOf<BlockTask?>(null) }
    var expandedId by remember { mutableStateOf<String?>(null) }
    var doneOpen by remember { mutableStateOf(false) }
    // Undo bar: label + action, auto-clears.
    var undoLabel by remember { mutableStateOf<String?>(null) }
    var undoAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var undoTick by remember { mutableStateOf(0) }

    fun reload() { tasks = TaskStore.all(ctx) }
    fun showUndo(label: String, action: () -> Unit) {
        undoLabel = label; undoAction = action; undoTick++
    }
    LaunchedEffect(undoTick) {
        if (undoLabel != null) { delay(5000); undoLabel = null; undoAction = null }
    }
    LaunchedEffect(refresh) { reload() }
    OnResumeEffect { reload() }
    // Date rollover / alert changes while the tab sits open.
    LaunchedEffect(Unit) { while (true) { delay(60000); reload() } }

    val today = TaskDates.todayKey()
    val summary = remember(tasks, today) { TaskStats.daySummary(ctx, today) }

    fun completeWithUndo(task: BlockTask, dateKey: String) {
        TaskStore.setDone(ctx, task.id, dateKey, true); reload(); bump()
        showUndo("${task.title} done") {
            TaskStore.setDone(ctx, task.id, dateKey, false); reload(); bump()
        }
    }
    fun deleteWithUndo(task: BlockTask) {
        TaskStore.delete(ctx, task.id); reload(); bump()
        showUndo("${task.title} deleted") {
            TaskStore.restore(ctx, task); reload(); bump()
        }
    }

    Column(Modifier.fillMaxSize()) {
        Header("Tasks", onPage)
        // Shower + Water at the very top, beautiful spot.
        PinnedRow()
        Column(Modifier.padding(horizontal = 18.dp)) {
            // Progress: one compact card.
            OceanCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("Today ${summary.done}/${summary.total}", 17, Ocean.Text, true,
                        Modifier.weight(1f))
                    if (summary.plannedMin > 0 || summary.studiedMin > 0)
                        T("${fmtMin(summary.studiedMin)} / ${fmtMin(summary.plannedMin)}",
                            13, Ocean.Muted, true)
                }
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(99.dp))
                    .background(Ocean.Border)) {
                    val frac = if (summary.total == 0) 0f
                        else summary.done.toFloat() / summary.total
                    Box(Modifier.fillMaxHeight().fillMaxWidth(frac)
                        .clip(RoundedCornerShape(99.dp)).background(Ocean.DeepOrange))
                }
                // One Next line fills the card; no extra text.
                val nextTask = remember(tasks, today) {
                    val nowMin = Calendar.getInstance().let {
                        it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }
                    tasks.filter { it.occursOn(today) && !it.isDoneOn(today) }
                        .sortedWith(compareBy(
                            { if (it.alertMinOfDay() in 0 until nowMin) 1 else 0 },
                            { if (it.alertMinOfDay() >= 0) it.alertMinOfDay() else 24 * 60 },
                            { it.sortOrder }))
                        .firstOrNull()
                }
                if (nextTask != null) {
                    Spacer(Modifier.height(8.dp))
                    T("Next · ${nextTask.title}" +
                        if (nextTask.alertMinOfDay() >= 0)
                            " · ${fmtClockMin(nextTask.alertMinOfDay())}" else "",
                        13, Ocean.Muted, true)
                }
                // Task report at a glance: today + last 7 days.
                val week = remember(tasks, today) { TaskStats.weekSummary(ctx) }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("✓ ${summary.done} done today", 13, Ocean.Orange, true,
                        Modifier.weight(1f))
                    T("Week ${week.first}/${week.second} · Namaz ${Prayer.doneToday(ctx)}/5 · Breaks ${SmartBreak.shownToday(ctx)}", 13, Ocean.Muted, true)
                }
            }
            Spacer(Modifier.height(12.dp))
            HabitShieldCard()
            Spacer(Modifier.height(12.dp))
            SmartBreakCard()
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Today", "Upcoming", "Done").forEach { f ->
                    val sel = filter == f
                    Box(Modifier.clip(RoundedCornerShape(999.dp))
                        .background(if (sel) Ocean.Orange else Ocean.Card)
                        .border(1.dp, if (sel) Ocean.Orange else Ocean.Border,
                            RoundedCornerShape(999.dp))
                        .clickable { filter = f }
                        .semantics { contentDescription = f }
                        .padding(horizontal = 16.dp, vertical = 9.dp)) {
                        T(f, 14, if (sel) Ocean.OnOrange else Ocean.Muted, sel)
                    }
                }
                Spacer(Modifier.weight(1f))
                Box(Modifier.size(42.dp).clip(CircleShape).background(Ocean.Orange)
                    .clickable { adding = true }
                    .semantics { contentDescription = "Add task" },
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Add, "Add task", tint = Ocean.OnOrange,
                        modifier = Modifier.size(24.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        // Pinned separately at the top of the Task list (not on
        // Focus): Shower + Water, always visible even when the
        // task list itself is empty.
        // Cap warning where it cannot be missed: a bordered card
        // above the pinned row, not a small line under it.
        val unarmed = TaskScheduler.unscheduledCount(ctx)
        if (unarmed > 0) {
            Row(Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                .fillMaxWidth().clip(RoundedCornerShape(Ocean.RadiusChip))
                .background(Ocean.Orange.copy(alpha = .12f))
                .border(1.dp, Ocean.Orange, RoundedCornerShape(Ocean.RadiusChip))
                .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                T("⚠", 14, Ocean.Orange, true)
                Spacer(Modifier.width(8.dp))
                T("$unarmed task reminders not armed — delete old tasks",
                    13, Ocean.Text, true)
            }
        }
        Spacer(Modifier.height(4.dp))

        Box(Modifier.weight(1f)) {
            // Rows: (section, task, dateKey) in display order.
            val rows = remember(tasks, filter, today, doneOpen) {
                buildTaskRows(tasks, filter, today, doneOpen)
            }
            if (rows.isEmpty()) {
                Column(Modifier.fillMaxSize().padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    if (tasks.isEmpty()) {
                        Box(Modifier.size(72.dp).clip(CircleShape)
                            .background(Ocean.Orange)
                            .clickable { adding = true }
                            .semantics { contentDescription = "Add task" },
                            contentAlignment = Alignment.Center) {
                            Icon(Icons.Filled.Add, "Add task",
                                tint = Ocean.OnOrange,
                                modifier = Modifier.size(36.dp))
                        }
                    } else {
                        Icon(Icons.Filled.Checklist, null, tint = Ocean.Muted,
                            modifier = Modifier.size(44.dp))
                        Spacer(Modifier.height(10.dp))
                        T(when (filter) {
                            "Upcoming" -> "Nothing coming up"
                            "Done" -> "Nothing done yet"
                            else -> "No tasks today"
                        }, 16, Ocean.Muted, true)
                    }
                }
            } else {
                LazyColumn(Modifier.fillMaxSize()
                    .padding(horizontal = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 84.dp)) {
                    for (row in rows) {
                        when (row) {
                            is TaskRow.Section -> item(key = "sec-${row.title}") {
                                Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp)
                                    .clickable(enabled = row.title.startsWith("Completed")) {
                                        doneOpen = !doneOpen
                                    },
                                    verticalAlignment = Alignment.CenterVertically) {
                                    T(row.title, 13, Ocean.Muted, true, Modifier.weight(1f))
                                    if (row.title.startsWith("Completed"))
                                        Icon(if (doneOpen) Icons.Filled.ExpandLess
                                             else Icons.Filled.ExpandMore,
                                            null, tint = Ocean.Muted,
                                            modifier = Modifier.size(20.dp))
                                }
                            }
                            is TaskRow.Item -> {
                                val task = row.task; val dateKey = row.dateKey
                                item(key = "${task.id}-$dateKey") {
                                    TaskCardRow(
                                        task = task, dateKey = dateKey,
                                        expanded = expandedId == task.id,
                                        onToggleDone = {
                                            if (task.isDoneOn(dateKey)) {
                                                TaskStore.setDone(ctx, task.id, dateKey, false)
                                                reload(); bump()
                                            } else completeWithUndo(task, dateKey)
                                        },
                                        onSwipeComplete = { completeWithUndo(task, dateKey) },
                                        onSwipeDelete = { deleteWithUndo(task) },
                                        onPin = {
                                            if (!TaskStore.togglePin(ctx, task.id, today))
                                                toast(ctx, "Top 3 is full")
                                            reload()
                                        },
                                        onLock = {
                                            val on = TaskStore.toggleLock(ctx, task.id)
                                            if (on == true && !task.hasAlertTime())
                                                toast(ctx, "Lock on — set a reminder time in Edit")
                                            reload()
                                        },
                                        onPlay = { confirmPlay = task },
                                        onCount = { delta ->
                                            TaskStore.addCount(ctx, task.id, dateKey, delta)
                                            reload(); bump()
                                        },
                                        onExpand = {
                                            expandedId = if (expandedId == task.id) null else task.id
                                        },
                                        onEdit = { editing = task },
                                        onSubtask = { subId ->
                                            TaskStore.toggleSubtask(ctx, task.id, subId, dateKey)
                                            reload()
                                        },
                                        onBagItem = { itemId ->
                                            TaskStore.toggleBagItem(ctx, task.id, itemId, dateKey)
                                            reload()
                                        })
                                }
                            }
                        }
                    }
                }
            }
            // + Add task pill at the bottom: the lower half is
            // never just empty, and adding is one thumb tap away.
            if (undoLabel == null) {
                Row(Modifier.align(Alignment.BottomEnd)
                    .padding(horizontal = 18.dp, vertical = 16.dp)
                    .clip(RoundedCornerShape(Ocean.RadiusPill))
                    .background(Ocean.Orange)
                    .clickable { adding = true }
                    .semantics { contentDescription = "Add task" }
                    .padding(horizontal = 18.dp, vertical = 13.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Add, null, tint = Ocean.OnOrange,
                        modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    T("Add task", 15, Ocean.OnOrange, true)
                }
            }
            if (undoLabel != null) {
                Row(Modifier.align(Alignment.BottomCenter)
                    .padding(horizontal = 18.dp, vertical = 12.dp)
                    .fillMaxWidth().clip(RoundedCornerShape(Ocean.RadiusCard))
                    .background(Ocean.Card)
                    .border(1.dp, Ocean.Border, RoundedCornerShape(Ocean.RadiusCard))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    T(undoLabel!!, 14, Ocean.Text, false, Modifier.weight(1f))
                    SmallBtn("Undo") {
                        undoAction?.invoke(); undoLabel = null; undoAction = null
                    }
                }
            }
        }
    }

    if (adding || editing != null) {
        TaskEditSheet(
            existing = editing,
            onDismiss = { adding = false; editing = null },
            onSaved = { adding = false; editing = null; reload(); bump() },
            onDeleted = { task ->
                adding = false; editing = null; deleteWithUndo(task)
            })
    }
    confirmPlay?.let { task ->
        val minutes = Prefs.clampSessionMinutes(
            if (task.estimateMin > 0) task.estimateMin else 25)
        StrictConfirm(minutes, "focus", onCancel = { confirmPlay = null }) {
            confirmPlay = null
            val started = onStartStudy?.invoke(task) ?: TaskSession.begin(ctx, task)
            if (started) onSession()
            else toast(ctx, "Could not start focus")
        }
    }
    TaskSessionAskDialog { reload(); bump() }
}

private sealed class TaskRow {
    data class Section(val title: String) : TaskRow()
    data class Item(val task: BlockTask, val dateKey: String) : TaskRow()
}

/** Display rows for the three filters. */
private fun buildTaskRows(tasks: List<BlockTask>, filter: String,
                          today: String, doneOpen: Boolean): List<TaskRow> {
    val out = mutableListOf<TaskRow>()
    val byTime = compareBy<BlockTask>({ it.groupMin() }, { it.sortOrder }, { it.createdAt })
    fun sectionWith(title: String, items: List<BlockTask>, date: String) {
        if (items.isEmpty()) return
        out.add(TaskRow.Section(title))
        items.forEach { out.add(TaskRow.Item(it, date)) }
    }
    when (filter) {
        "Upcoming" -> for (add in 1..14) {
            val date = TaskDates.addDays(today, add)
            sectionWith(TaskDates.label(date),
                tasks.filter { it.isScheduledOn(date) && !it.isDoneOn(date) }
                    .sortedWith(byTime), date)
        }
        "Done" -> for (back in 0..13) {
            val date = TaskDates.addDays(today, -back)
            sectionWith(TaskDates.label(date),
                tasks.filter { it.isScheduledOn(date) && it.isDoneOn(date) }
                    .sortedWith(byTime), date)
        }
        else -> {
            val todays = tasks.filter { it.occursOn(today) }
            val open = todays.filter { !it.isDoneOn(today) }
            val top = open.filter { it.pinned }.sortedWith(byTime).take(3)
            sectionWith("Top 3", top, today)
            val rest = open.filter { it !in top }
            for (group in GROUP_ORDER)
                sectionWith(group,
                    rest.filter { groupName(it.groupMin()) == group }
                        .sortedWith(byTime), today)
            val done = todays.filter { it.isDoneOn(today) }.sortedWith(byTime)
            if (done.isNotEmpty()) {
                out.add(TaskRow.Section("Completed ${done.size}"))
                if (doneOpen) done.forEach { out.add(TaskRow.Item(it, today)) }
            }
        }
    }
    return out
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskCardRow(
    task: BlockTask, dateKey: String, expanded: Boolean,
    onToggleDone: () -> Unit, onSwipeComplete: () -> Unit,
    onSwipeDelete: () -> Unit, onPin: () -> Unit, onLock: () -> Unit,
    onPlay: () -> Unit,
    onCount: (Int) -> Unit, onExpand: () -> Unit, onEdit: () -> Unit,
    onSubtask: (String) -> Unit, onBagItem: (String) -> Unit
) {
    val done = task.isDoneOn(dateKey)
    val hasDetail = task.subtasks.isNotEmpty() || task.bagItems.isNotEmpty()
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    if (!done) onSwipeComplete(); false // snap back
                }
                SwipeToDismissBoxValue.EndToStart -> { onSwipeDelete(); true }
                SwipeToDismissBoxValue.Settled -> false
            }
        })
    SwipeToDismissBox(
        state = dismissState,
        backgroundContent = {
            val toDelete = dismissState.dismissDirection ==
                SwipeToDismissBoxValue.EndToStart
            Box(Modifier.fillMaxSize().clip(RoundedCornerShape(Ocean.RadiusCard))
                .background(if (toDelete) Ocean.Danger.copy(alpha = .18f)
                            else Ocean.Orange.copy(alpha = .18f))
                .padding(horizontal = 18.dp),
                contentAlignment = if (toDelete) Alignment.CenterEnd
                                   else Alignment.CenterStart) {
                Icon(if (toDelete) Icons.Filled.Delete else Icons.Filled.Check,
                    null, tint = if (toDelete) Ocean.Danger else Ocean.Orange,
                    modifier = Modifier.size(24.dp))
            }
        }) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(Ocean.RadiusCard))
            .background(Ocean.Card)
            .border(1.dp, Ocean.Border, RoundedCornerShape(Ocean.RadiusCard))
            .clickable { if (hasDetail) onExpand() else onEdit() }
            .padding(horizontal = 14.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                // Checkbox
                Box(Modifier.size(30.dp).clip(CircleShape)
                    .background(if (done) Ocean.Orange else Ocean.Card)
                    .border(1.dp, if (done) Ocean.Orange else Ocean.Border, CircleShape)
                    .clickable { onToggleDone() }
                    .semantics { contentDescription =
                        if (done) "Mark not done" else "Mark done" },
                    contentAlignment = Alignment.Center) {
                    if (done) Icon(Icons.Filled.Check, null, tint = Ocean.OnOrange,
                        modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(task.title, color = if (done) Ocean.Muted else Ocean.Text,
                        fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        textDecoration = if (done) TextDecoration.LineThrough else null,
                        fontFamily = com.miskatul.blockon.ui.SpaceGrotesk)
                    val meta = taskMeta(task, dateKey)
                    if (meta.isNotEmpty()) T(meta, 12, Ocean.Muted)
                }
                if (task.type == TaskType.COUNT) {
                    T("${task.countOn(dateKey)}/${task.countGoal}", 14,
                        if (done) Ocean.Muted else Ocean.Text, true)
                    Spacer(Modifier.width(6.dp))
                    Box(Modifier.size(36.dp).clip(CircleShape)
                        .border(1.dp, Ocean.Border, CircleShape)
                        .clickable { onCount(1) }
                        .semantics { contentDescription = "Add one" },
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Add, "Add one", tint = Ocean.Orange,
                            modifier = Modifier.size(20.dp))
                    }
                }
                if (task.countsAsStudy() && !done) {
                    Spacer(Modifier.width(4.dp))
                    Box(Modifier.size(40.dp).clip(CircleShape)
                        .border(1.dp, Ocean.Border, CircleShape)
                        .clickable { onPlay() }
                        .semantics { contentDescription = "Start focus" },
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.PlayArrow, "Start focus",
                            tint = Ocean.Orange, modifier = Modifier.size(22.dp))
                    }
                }
                if (task.pinned) Box(Modifier.size(36.dp).clip(CircleShape)
                    .clickable { onPin() }
                    .semantics { contentDescription = "Unpin" },
                    contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.PushPin, null, tint = Ocean.Orange,
                        modifier = Modifier.size(18.dp))
                }
                // 30s lock toggle, beside every task (Task section only).
                Box(Modifier.size(40.dp).clip(CircleShape)
                    .background(if (task.lockOn)
                        Ocean.Orange.copy(alpha = .16f) else Ocean.Card)
                    .clickable { onLock() }
                    .semantics { contentDescription =
                        if (task.lockOn) "Lock on, tap to turn off"
                        else "Lock off, tap to turn on" },
                    contentAlignment = Alignment.Center) {
                    Icon(if (task.lockOn) Icons.Filled.Lock
                         else Icons.Filled.LockOpen, null,
                        tint = when {
                            task.lockOn && task.hasAlertTime() -> Ocean.Orange
                            task.lockOn -> Ocean.Orange.copy(alpha = .55f)
                            else -> Ocean.Muted.copy(alpha = .55f)
                        },
                        modifier = Modifier.size(19.dp))
                }
                if (hasDetail) Icon(
                    if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    null, tint = Ocean.Muted, modifier = Modifier.size(20.dp))
            }
            if (expanded && hasDetail) {
                Spacer(Modifier.height(10.dp))
                task.subtasks.forEach { sub ->
                    CheckLine(sub.title, sub.isDoneOn(dateKey)) { onSubtask(sub.id) }
                }
                if (task.bagItems.isNotEmpty()) {
                    T("Bag", 12, Ocean.Muted, true)
                    task.bagItems.forEach { item ->
                        CheckLine(item.title, item.isDoneOn(dateKey)) { onBagItem(item.id) }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallBtn("Edit") { onEdit() }
                    SmallBtn(if (task.pinned) "Unpin" else "Pin",
                        if (task.pinned) Ocean.Orange else Ocean.Muted) { onPin() }
                    if (task.type == TaskType.COUNT)
                        SmallBtn("-1", Ocean.Muted) { onCount(-1) }
                }
            }
        }
    }
}

@Composable
internal fun CheckLine(title: String, done: Boolean, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable { onToggle() }
        .padding(vertical = 7.dp, horizontal = 2.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(22.dp).clip(CircleShape)
            .background(if (done) Ocean.Orange else Ocean.Card)
            .border(1.dp, if (done) Ocean.Orange else Ocean.Border, CircleShape),
            contentAlignment = Alignment.Center) {
            if (done) Icon(Icons.Filled.Check, null, tint = Ocean.OnOrange,
                modifier = Modifier.size(14.dp))
        }
        Spacer(Modifier.width(10.dp))
        Text(title, color = if (done) Ocean.Muted else Ocean.Text, fontSize = 14.sp,
            textDecoration = if (done) TextDecoration.LineThrough else null,
            fontFamily = com.miskatul.blockon.ui.SpaceGrotesk)
    }
}

/* ---------------- Add / edit sheet ---------------- */

@Composable
private fun ChipRow(options: List<String>, selected: String,
                    onSelect: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            val sel = o == selected
            Box(Modifier.clip(RoundedCornerShape(999.dp))
                .background(if (sel) Ocean.Orange else Ocean.Bg)
                .border(1.dp, if (sel) Ocean.Orange else Ocean.Border,
                    RoundedCornerShape(999.dp))
                .clickable { onSelect(o) }
                .padding(horizontal = 14.dp, vertical = 9.dp)) {
                T(o, 13, if (sel) Ocean.OnOrange else Ocean.Muted, sel)
            }
        }
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        T(label, 15, Ocean.Text, false, Modifier.weight(1f))
        OceanSwitch(checked, label, onChange)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Spacer(Modifier.height(16.dp)); T(text, 13, Ocean.Muted, true)
    Spacer(Modifier.height(8.dp))
}

/**
 * Add / edit one task — one simple screen, nothing hidden:
 * name, time needed, repeat, carry over, date, time, alert,
 * lock 30s, Save. No type selector, no "More options", no
 * pin/subtasks. New tasks use the defaults (study type,
 * unpinned, no subtasks); editing an existing task keeps its
 * type, pin, subtasks and count/coaching fields as they were.
 */
@Composable
fun TaskEditSheet(existing: BlockTask?, onDismiss: () -> Unit,
                  onSaved: () -> Unit, onDeleted: (BlockTask) -> Unit) {
    val ctx = LocalContext.current
    val today = TaskDates.todayKey()
    var title by remember { mutableStateOf(existing?.title ?: "") }
    var estimate by remember { mutableStateOf(
        existing?.estimateMin?.takeIf { it > 0 } ?: 45) }
    var customEstimate by remember { mutableStateOf(
        existing != null && existing.estimateMin > 0 &&
            existing.estimateMin !in listOf(25, 45, 60)) }
    var repeat by remember { mutableStateOf(existing?.repeat ?: TaskRepeat.NONE) }
    var carryOver by remember { mutableStateOf(existing?.carryOver ?: true) }
    var dateKey by remember { mutableStateOf(existing?.dateKey ?: today) }
    var alertLevel by remember { mutableStateOf(
        existing?.alertLevel ?: TaskAlertLevel.NOTIFICATION) }
    var timeMin by remember { mutableStateOf(existing?.timeMin ?: -1) }
    var lockOn by remember { mutableStateOf(existing?.lockOn ?: false) }
    var timePickerOpen by remember { mutableStateOf(false) }
    var customPickerOpen by remember { mutableStateOf(false) }
    var customDraft by remember { mutableStateOf(45) }

    fun save() {
        val cleanTitle = title.trim()
        if (cleanTitle.isEmpty()) { toast(ctx, "Write a task name"); return }
        // Lock must never silently turn off: with no alert time the
        // save stops here, lock stays on, time picker opens.
        val hasAlertTime = timeMin >= 0 ||
            (existing?.isCoaching == true && existing.leaveTimeMin >= 0) ||
            (existing?.type == TaskType.COUNT && existing.countIntervalMin > 0)
        if (lockOn && !hasAlertTime) {
            toast(ctx, "Lock needs a time — set time first")
            timePickerOpen = true; return
        }
        // Cap: a new task past the limit is refused loudly, here,
        // not dropped silently by the store.
        if (existing == null &&
            TaskStore.all(ctx).size >= TaskScheduler.MAX_TASKS) {
            toast(ctx, "Task limit ${TaskScheduler.MAX_TASKS} — delete old tasks")
            return
        }
        // Only the visible fields change. Everything else rides on
        // the existing task (or BlockTask defaults for a new one),
        // so old tasks with lock/pin/subtasks/reminders keep working.
        val task = (existing ?: BlockTask(
            id = UUID.randomUUID().toString(), title = cleanTitle,
            // Life-named tasks are LIFE from birth, not Study.
            type = if (titleCountsAsStudy(cleanTitle)) TaskType.STUDY
                   else TaskType.LIFE,
            dateKey = dateKey)).copy(
            title = cleanTitle.take(120),
            estimateMin = if (existing == null ||
                existing.type == TaskType.STUDY || existing.isCoaching)
                estimate.coerceIn(1, 1440) else existing.estimateMin,
            dateKey = dateKey,
            repeat = repeat,
            repeatDays = when {
                repeat != TaskRepeat.WEEKLY -> emptySet()
                existing?.repeat == TaskRepeat.WEEKLY &&
                    existing.repeatDays.isNotEmpty() -> existing.repeatDays
                else -> setOf(TaskDates.dowOf(dateKey))
            },
            carryOver = carryOver,
            timeMin = timeMin,
            lockOn = lockOn,
            alertLevel = alertLevel)
        TaskStore.upsert(ctx, task)
        onSaved()
    }

    Sheet(if (existing == null) "New task" else "Edit task", onDismiss) {
        TextFieldOcean("Task name", title) { title = it }

        SectionLabel("Time needed")
        val customLabel = if (customEstimate) fmtMin(estimate) else "Custom"
        ChipRow(listOf("25m", "45m", "60m", customLabel),
            when {
                customEstimate -> customLabel
                estimate == 25 -> "25m"; estimate == 60 -> "60m"
                else -> "45m"
            }) {
            when (it) {
                "25m" -> { estimate = 25; customEstimate = false }
                "45m" -> { estimate = 45; customEstimate = false }
                "60m" -> { estimate = 60; customEstimate = false }
                else -> {
                    customEstimate = true
                    customDraft = estimate.coerceIn(1, 1440)
                    customPickerOpen = true
                }
            }
        }

        SectionLabel("Repeat")
        SegSmall(listOf("Once", "Daily", "Weekly"),
            when (repeat) {
                TaskRepeat.NONE -> "Once"; TaskRepeat.DAILY -> "Daily"
                TaskRepeat.WEEKLY -> "Weekly"
            }, Modifier.fillMaxWidth()) {
            repeat = when (it) {
                "Daily" -> TaskRepeat.DAILY; "Weekly" -> TaskRepeat.WEEKLY
                else -> TaskRepeat.NONE
            }
        }

        Spacer(Modifier.height(8.dp))
        SwitchRow("Carry over if not done", carryOver) { carryOver = it }

        SectionLabel("Date · Time")
        Row(Modifier.horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SmallBtn(if (dateKey == today || dateKey ==
                    TaskDates.addDays(today, 1)) TaskDates.label(dateKey)
                else TaskDates.fullLabel(dateKey)) {
                val cal = TaskDates.parse(dateKey)
                DatePickerDialog(ctx, { _, y, m, d ->
                    dateKey = "%04d-%02d-%02d".format(y, m + 1, d)
                }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH),
                    cal.get(Calendar.DAY_OF_MONTH)).show()
            }
            SmallBtn(if (timeMin >= 0) fmtClockMin(timeMin) else "Set time") {
                timePickerOpen = true
            }
            if (dateKey != today) SmallBtn("Today", Ocean.Muted) { dateKey = today }
            if (timeMin >= 0) SmallBtn("No time", Ocean.Muted) {
                // Removing the time would kill the lock: refuse
                // loudly instead of switching the lock off silently.
                if (lockOn) toast(ctx, "Turn lock off first")
                else timeMin = -1
            }
        }

        SectionLabel("Alert")
        SegSmall(listOf("Full", "Notify", "Silent"),
            when (alertLevel) {
                TaskAlertLevel.FULL -> "Full"
                TaskAlertLevel.NOTIFICATION -> "Notify"
                TaskAlertLevel.SILENT -> "Silent"
            }, Modifier.fillMaxWidth()) {
            alertLevel = when (it) {
                "Full" -> TaskAlertLevel.FULL
                "Silent" -> TaskAlertLevel.SILENT
                else -> TaskAlertLevel.NOTIFICATION
            }
        }

        Spacer(Modifier.height(8.dp))
        SwitchRow("Lock home 30s", lockOn) {
            if (it && timeMin < 0) timePickerOpen = true
            lockOn = it
        }

        Spacer(Modifier.height(20.dp))
        PrimaryBtn("Save", Modifier.fillMaxWidth(),
            enabled = title.isNotBlank()) { save() }
        if (existing != null) {
            Spacer(Modifier.height(10.dp))
            GhostBtn("Delete task", Modifier.fillMaxWidth(), Ocean.Danger) {
                onDeleted(existing)
            }
        }
    }
    if (timePickerOpen) {
        val now = Calendar.getInstance()
        ClockTimePickerSheet("Task time",
            if (timeMin >= 0) timeMin
            else now.get(Calendar.HOUR_OF_DAY) * 60 +
                now.get(Calendar.MINUTE),
            { timePickerOpen = false }) {
            timeMin = it; timePickerOpen = false
        }
    }
    if (customPickerOpen) {
        Sheet("Custom time", { customPickerOpen = false }) {
            DurationPicker(customDraft.coerceIn(0, 1440), 24) {
                customDraft = it.coerceIn(0, 1440)
            }
            Spacer(Modifier.height(12.dp))
            PrimaryBtn("Done", Modifier.fillMaxWidth(),
                enabled = customDraft >= 1) {
                estimate = customDraft.coerceIn(1, 1440)
                customEstimate = estimate !in listOf(25, 45, 60)
                customPickerOpen = false
            }
        }
    }
}
