package com.miskatul.blockon

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationCompat
import com.miskatul.blockon.ui.Ocean
import kotlinx.coroutines.delay

/**
 * Task alerts: full screen for 20 seconds (Done / Snooze 5 min /
 * Skip), then a notification, then one repeat after 10 minutes —
 * never more than two showings. A focus/Shield lock or a live call
 * defers the alert instead of breaking the lock.
 *
 * A task with its lock on (Task section only) instead holds the
 * full screen for 30 seconds with the task in front: Done / Snooze
 * / Skip unlock only when the countdown ends, Back is held during
 * it, and the view then behaves like the normal alert (auto-close
 * 20s later). It never traps beyond 30s, and an Emergency call
 * button opens the dialer at any moment — calls are never blocked.
 *
 * Sound / vibration respect the phone ringer and two prefs the
 * coordinator can surface in Settings:
 *   "taskAlertSound" (default true), "taskAlertVibrate" (true)
 */

object TaskNotifications {
    private fun notifId(taskId: String): Int =
        30000 + (taskId.hashCode() and 0x3FF)

    fun cancel(c: Context, taskId: String) {
        try {
            c.getSystemService(NotificationManager::class.java)
                ?.cancel(notifId(taskId))
        } catch (_: Exception) {}
    }

    private fun actionIntent(c: Context, action: String, task: BlockTask,
                             dateKey: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(c, code,
            Intent(c, TaskAlertReceiver::class.java).setAction(action)
                .putExtra("taskId", task.id).putExtra("dateKey", dateKey),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    /**
     * Post the task notification. With [fullScreen] it also carries
     * a full-screen intent to [TaskAlertActivity] (needs
     * USE_FULL_SCREEN_INTENT; the direct activity start in the
     * receiver covers devices where that is not granted, via the
     * overlay permission BlockOn already asks for).
     */
    fun show(c: Context, task: BlockTask, dateKey: String,
             fullScreen: Boolean = false) {
        Notify.channel(c)
        val id = notifId(task.id)
        val open = PendingIntent.getActivity(c, id,
            Intent(c, MainActivity::class.java)
                .putExtra("openTab", "Task")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = when {
            task.isCoaching && task.leaveTimeMin >= 0 ->
                "Leave at ${fmtClockMin(task.leaveTimeMin)}"
            task.type == TaskType.COUNT ->
                "${task.countOn(dateKey)}/${task.countGoal} today"
            task.timeMin >= 0 -> fmtClockMin(task.timeMin)
            else -> "Task reminder"
        }
        val builder = NotificationCompat.Builder(c, "blockon_alerts")
            .setSmallIcon(R.drawable.ic_stat_blockon)
            .setColor(Ocean.Orange.toArgb())
            .setContentTitle(task.title).setContentText(text)
            .setContentIntent(open).setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .addAction(0,
                if (task.type == TaskType.COUNT) "+1" else "Done",
                actionIntent(c, TaskScheduler.ACTION_DONE, task, dateKey, id + 1))
            .addAction(0, "Snooze 5 min",
                actionIntent(c, TaskScheduler.ACTION_SNOOZE, task, dateKey, id + 2))
        if (fullScreen) {
            val fs = PendingIntent.getActivity(c, id + 3,
                Intent(c, TaskAlertActivity::class.java)
                    .putExtra("taskId", task.id).putExtra("dateKey", dateKey)
                    .putExtra("firedAtMs", System.currentTimeMillis())
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            builder.setFullScreenIntent(fs, true)
        }
        try {
            c.getSystemService(NotificationManager::class.java)
                ?.notify(id, builder.build())
        } catch (_: Exception) {}
    }
}

/**
 * Simultaneous full-screen alerts queue instead of replacing each
 * other: the second task waits (persisted, so a process kill does
 * not lose it) and fires when the showing alert finishes. Without
 * this, two tasks at the same minute overwrote each other's 30s
 * lock and the first lock was silently lost.
 */
object TaskAlertQueue {
    private const val KEY = "taskLiveAlertQueue"
    private const val SHOWING = "taskLiveAlertShowing"
    private const val SHOWING_UNTIL = "taskLiveAlertShowingUntil"

    private data class Entry(val taskId: String, val dateKey: String,
                             val attempt: Int)

    @Synchronized
    private fun load(c: Context): MutableList<Entry> {
        val out = mutableListOf<Entry>()
        try {
            val a = org.json.JSONArray(Prefs.getStr(c, KEY, "[]"))
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val id = o.optString("id"); val date = o.optString("date")
                if (id.isNotEmpty() && date.length == 10)
                    out.add(Entry(id, date, o.optInt("attempt", 0)))
            }
        } catch (_: Exception) {}
        return out
    }

    @Synchronized
    private fun save(c: Context, list: List<Entry>) {
        val a = org.json.JSONArray()
        list.take(20).forEach { e ->
            a.put(org.json.JSONObject().put("id", e.taskId)
                .put("date", e.dateKey).put("attempt", e.attempt))
        }
        Prefs.setStr(c, KEY, a.toString())
    }

    @Synchronized
    fun enqueue(c: Context, taskId: String, dateKey: String, attempt: Int) {
        val list = load(c)
        if (list.none { it.taskId == taskId && it.dateKey == dateKey }) {
            list.add(Entry(taskId, dateKey, attempt)); save(c, list)
        }
    }

    /** Task whose full-screen alert is up right now ("" = none).
     *  Time-boxed so a killed activity cannot block the queue. */
    fun showingId(c: Context): String =
        if (Prefs.getLong(c, SHOWING_UNTIL) > System.currentTimeMillis())
            Prefs.getStr(c, SHOWING) else ""

    fun markShowing(c: Context, taskId: String) {
        Prefs.setStr(c, SHOWING, taskId)
        Prefs.setLong(c, SHOWING_UNTIL, System.currentTimeMillis() + 70000L)
    }

    fun clearShowing(c: Context, taskId: String) {
        if (Prefs.getStr(c, SHOWING) == taskId) {
            Prefs.setStr(c, SHOWING, ""); Prefs.setLong(c, SHOWING_UNTIL, 0)
        }
    }

    /** Fire the next queued alert if nothing is showing/locking. */
    @Synchronized
    fun drainIfFree(c: Context) {
        if (showingId(c).isNotEmpty() || Prefs.taskLockActive(c) ||
            Prefs.showerLockActive(c)) return
        val list = load(c)
        val next = list.firstOrNull() ?: return
        save(c, list.drop(1))
        try {
            c.sendBroadcast(Intent(c, TaskAlertReceiver::class.java)
                .setAction(TaskScheduler.ACTION_ALERT)
                .putExtra("taskId", next.taskId)
                .putExtra("dateKey", next.dateKey)
                .putExtra("kind", "queue")
                .putExtra("attempt", next.attempt))
        } catch (_: Exception) { enqueue(c, next.taskId, next.dateKey, next.attempt) }
    }
}

class TaskAlertReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent?) {
        // Rolling wake-up for far-future / over-window tasks: just
        // re-arm (the real alert arms when it is within 7 days).
        if (intent?.getStringExtra("kind") == "reschedule") {
            TaskScheduler.scheduleAll(c); return
        }
        val taskId = intent?.getStringExtra("taskId") ?: return
        val dateKey = intent.getStringExtra("dateKey")
            ?.takeIf { it.length == 10 } ?: TaskDates.todayKey()
        when (intent.action) {
            TaskScheduler.ACTION_DONE -> {
                val task = TaskStore.find(c, taskId) ?: return
                if (task.type == TaskType.COUNT)
                    TaskStore.addCount(c, taskId, dateKey, 1)
                else TaskStore.setDone(c, taskId, dateKey, true)
                TaskNotifications.cancel(c, taskId)
                TaskScheduler.cancelTaskExtras(c, taskId)
                TaskScheduler.scheduleAll(c)
            }
            TaskScheduler.ACTION_SNOOZE -> {
                val state = TaskAlertStates.get(c, taskId, dateKey)
                TaskScheduler.scheduleSnooze(c, taskId, dateKey,
                    attempt = (state.shown - 1).coerceAtLeast(0))
                TaskNotifications.cancel(c, taskId)
            }
            TaskScheduler.ACTION_ALERT -> fire(c, taskId, dateKey,
                intent.getIntExtra("attempt", 0))
        }
    }

    private fun fire(c: Context, taskId: String, dateKey: String, attempt: Int) {
        val task = TaskStore.find(c, taskId)
        // Carried-over occurrence: no lock (first day only).
        val lockOn = task?.lockOnDate(dateKey) == true
        if (task == null || task.isDoneOn(dateKey) ||
            (task.alertLevel == TaskAlertLevel.SILENT && !lockOn)) {
            TaskScheduler.scheduleAll(c); return
        }
        var state = TaskAlertStates.get(c, taskId, dateKey)
        if (state.skipped) { TaskScheduler.scheduleAll(c); return }

        // Guard: never break a focus/Shield lock or a call. Check
        // again every 5 minutes; after 3 hours, leave a notification.
        val locked = Prefs.sessionBlockingNow(c) ||
            Prefs.routineActiveNow(c) != null || CallGuard.inCall(c)
        if (locked) {
            val now = System.currentTimeMillis()
            if (state.deferredSince == 0L) {
                state = state.copy(deferredSince = now)
                TaskAlertStates.put(c, taskId, dateKey, state)
            }
            if (now - state.deferredSince > 3 * 60 * 60000L) {
                TaskNotifications.show(c, task, dateKey)
                TaskAlertStates.put(c, taskId, dateKey,
                    state.copy(deferredSince = 0))
                TaskScheduler.scheduleAll(c)
            } else {
                TaskScheduler.scheduleDeferred(c, taskId, dateKey, attempt)
            }
            return
        }
        if (state.deferredSince != 0L) {
            state = state.copy(deferredSince = 0)
            TaskAlertStates.put(c, taskId, dateKey, state)
        }

        // Notification level (and every count tick): one notification,
        // then arm the next occurrence / tick. A locked task always
        // goes full-screen, whatever its alert level.
        if (task.alertLevel == TaskAlertLevel.NOTIFICATION && !lockOn) {
            TaskAlertStates.put(c, taskId, dateKey, state.copy(
                shown = state.shown + 1,
                lastShownAt = System.currentTimeMillis()))
            TaskNotifications.show(c, task, dateKey)
            TaskScheduler.scheduleAll(c)
            return
        }

        // Full screen: at most two showings per occurrence — except
        // a locked count task, where every interval tick is its own
        // reminder and locks again.
        // Another full-screen alert/lock is up: queue this one so
        // neither lock is lost; it fires when that alert finishes.
        val showing = TaskAlertQueue.showingId(c)
        if ((showing.isNotEmpty() && showing != taskId) ||
            (Prefs.taskLockActive(c) &&
                Prefs.getStr(c, "taskLockTaskId") != taskId) ||
            Prefs.showerLockActive(c)) {
            TaskAlertQueue.enqueue(c, taskId, dateKey, attempt)
            return
        }
        val countTicks = lockOn && task.type == TaskType.COUNT &&
            task.countIntervalMin > 0
        if (state.shown >= 2 && !countTicks) {
            TaskNotifications.show(c, task, dateKey)
            TaskScheduler.scheduleAll(c)
            return
        }
        TaskAlertStates.put(c, taskId, dateKey, state.copy(
            shown = state.shown + 1,
            lastShownAt = System.currentTimeMillis()))
        TaskAlertQueue.markShowing(c, taskId)
        if (lockOn) {
            // Real home lock for 30s: persisted state the
            // accessibility service + FocusService backup guard
            // enforce (Home/recents/split/other apps relaunch this
            // screen; calls stay exempt; auto-release at expiry).
            Prefs.setTaskLock(c, taskId, dateKey,
                System.currentTimeMillis() + 30000L)
            FocusService.start(c)
        }
        TaskNotifications.show(c, task, dateKey, fullScreen = true)
        try {
            c.startActivity(Intent(c, TaskAlertActivity::class.java)
                .putExtra("taskId", taskId).putExtra("dateKey", dateKey)
                .putExtra("firedAtMs", System.currentTimeMillis())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (_: Exception) {}
        // Arm the next occurrence now; the repeat (if unseen) is a
        // separate extra alarm the activity schedules on timeout.
        TaskScheduler.scheduleAll(c)
    }
}

/**
 * Full-screen task alert, same flat Ocean look as the block
 * screen: 20 seconds normally, or a 30-second lock (task in front,
 * buttons held) for lock-on tasks, then the normal alert. Timeout
 * / Back leaves a notification and, if this was the first showing,
 * one repeat after 10 minutes.
 */
class TaskAlertActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= 27) {
            setShowWhenLocked(true); setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
        }
        val taskId = intent?.getStringExtra("taskId") ?: ""
        val dateKey = intent?.getStringExtra("dateKey")
            ?.takeIf { it.length == 10 } ?: TaskDates.todayKey()
        val task = TaskStore.find(this, taskId)
        if (task == null || task.isDoneOn(dateKey)) {
            TaskAlertQueue.clearShowing(this, taskId); finish()
            TaskAlertQueue.drainIfFree(this); return
        }
        // Carried-over occurrence: normal alert, no 30s lock.
        val lockOn = task.lockOnDate(dateKey)
        TaskAlertQueue.markShowing(this, taskId)
        fun finishAndNext() {
            TaskAlertQueue.clearShowing(this, taskId); finish()
            TaskAlertQueue.drainIfFree(this)
        }
        // Countdown runs from the fire instant, so a recreated
        // activity can never stretch the lock past 30 seconds.
        val firedAtMs = intent?.getLongExtra("firedAtMs", 0L)
            ?.takeIf { it > 0 } ?: System.currentTimeMillis()
        if (lockOn && firedAtMs + 30000L > System.currentTimeMillis() &&
            !Prefs.taskLockActive(this)) {
            Prefs.setTaskLock(this, taskId, dateKey, firedAtMs + 30000L)
            FocusService.start(this)
        }
        alertFeedback(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Ocean.Orange, secondary = Ocean.DeepOrange,
                background = Ocean.Bg, surface = Ocean.Card)) {
                TaskAlertScreen(task, dateKey, firedAtMs, lockOn,
                    onDone = {
                        // Locked count task: Done means one more,
                        // not the whole goal (same as its notification).
                        if (lockOn && task.type == TaskType.COUNT)
                            TaskStore.addCount(this, taskId, dateKey, 1)
                        else TaskStore.setDone(this, taskId, dateKey, true)
                        TaskNotifications.cancel(this, taskId)
                        TaskScheduler.cancelTaskExtras(this, taskId)
                        Prefs.clearTaskLock(this)
                        TaskScheduler.scheduleAll(this)
                        finishAndNext()
                    },
                    onSnooze = {
                        val state = TaskAlertStates.get(this, taskId, dateKey)
                        TaskScheduler.scheduleSnooze(this, taskId, dateKey,
                            attempt = (state.shown - 1).coerceAtLeast(0))
                        TaskNotifications.cancel(this, taskId)
                        Prefs.clearTaskLock(this)
                        finishAndNext()
                    },
                    onSkip = {
                        val state = TaskAlertStates.get(this, taskId, dateKey)
                        TaskAlertStates.put(this, taskId, dateKey,
                            state.copy(skipped = true))
                        TaskNotifications.cancel(this, taskId)
                        TaskScheduler.cancelTaskExtras(this, taskId)
                        Prefs.clearTaskLock(this)
                        TaskScheduler.scheduleAll(this)
                        finishAndNext()
                    },
                    onTimeout = {
                        val fresh = TaskStore.find(this, taskId)
                        if (fresh != null && !fresh.isDoneOn(dateKey)) {
                            TaskNotifications.show(this, fresh, dateKey)
                            val state = TaskAlertStates.get(this, taskId, dateKey)
                            // Count-interval tasks repeat at the next
                            // tick; no extra 10-minute repeat for them.
                            val countTicks = fresh.type == TaskType.COUNT &&
                                fresh.countIntervalMin > 0
                            if (state.shown < 2 && !countTicks)
                                TaskScheduler.scheduleRepeat(
                                    this, taskId, dateKey, state.shown)
                        }
                        Prefs.clearTaskLock(this)
                        finishAndNext()
                    })
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onMultiWindowModeChanged(isInMultiWindowMode: Boolean) {
        super.onMultiWindowModeChanged(isInMultiWindowMode)
        // Split-screen during the 30s lock: come back full-screen
        // (the accessibility split guard also exits split).
        if (isInMultiWindowMode && Prefs.taskLockActive(this)) {
            try {
                startActivity(Intent(this, TaskAlertActivity::class.java)
                    .putExtra("taskId", intent?.getStringExtra("taskId") ?: "")
                    .putExtra("dateKey", intent?.getStringExtra("dateKey") ?: "")
                    .putExtra("firedAtMs",
                        Prefs.taskLockUntilMs(this) - 30000L)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP))
            } catch (_: Exception) {}
        }
    }
}

/** Sound + vibration, respecting the ringer and the task prefs. */
private fun alertFeedback(c: Context) {
    try {
        val am = c.getSystemService(AudioManager::class.java)
        val ringer = am?.ringerMode ?: AudioManager.RINGER_MODE_NORMAL
        if (Prefs.getBool(c, "taskAlertVibrate", true) &&
            ringer != AudioManager.RINGER_MODE_SILENT) {
            val v = if (Build.VERSION.SDK_INT >= 31)
                c.getSystemService(android.os.VibratorManager::class.java)
                    ?.defaultVibrator
            else @Suppress("DEPRECATION")
                c.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            v?.vibrate(VibrationEffect.createWaveform(
                longArrayOf(0, 250, 150, 250), -1))
        }
        if (Prefs.getBool(c, "taskAlertSound", true) &&
            ringer == AudioManager.RINGER_MODE_NORMAL) {
            val uri = RingtoneManager.getDefaultUri(
                RingtoneManager.TYPE_NOTIFICATION)
            RingtoneManager.getRingtone(c, uri)?.play()
        }
    } catch (_: Exception) {}
}

@Composable
private fun TaskAlertScreen(task: BlockTask, dateKey: String, firedAtMs: Long,
                            lockOn: Boolean,
                            onDone: () -> Unit, onSnooze: () -> Unit,
                            onSkip: () -> Unit, onTimeout: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var bagItems by remember { mutableStateOf(task.bagItems) }
    // Lock-on tasks: 30s held (buttons + Back), then 20s as the
    // normal alert. Others: the existing 20s alert.
    val lockMs = if (lockOn) 30000L else 0L
    val totalMs = lockMs + 20000L
    var elapsedMs by remember { mutableStateOf(
        (System.currentTimeMillis() - firedAtMs).coerceAtLeast(0)) }
    var finished by remember { mutableStateOf(false) }
    val released = elapsedMs >= lockMs
    val lockLeftMs = (lockMs - elapsedMs).coerceAtLeast(0)
    // Ring counts down the phase the user is waiting on.
    val ringFrac = if (!released) lockLeftMs / lockMs.toFloat()
        else ((totalMs - elapsedMs).coerceAtLeast(0) / 20000f)
    fun once(action: () -> Unit) {
        if (!finished) { finished = true; action() }
    }
    LaunchedEffect(Unit) {
        while (true) {
            elapsedMs = (System.currentTimeMillis() - firedAtMs)
                .coerceAtLeast(0)
            // Auto-release the home lock at 30s even if the user
            // stays on this screen for the normal alert phase.
            if (lockOn && elapsedMs >= lockMs &&
                Prefs.taskLockActive(ctx)) Prefs.clearTaskLock(ctx)
            if (elapsedMs >= totalMs) { once(onTimeout); break }
            delay(100)
        }
    }
    // Back is held only during the 30s lock; after that (and for
    // normal alerts) it leaves like a timeout. Home / recents /
    // split-screen during the lock are held by the accessibility
    // guard relaunching this screen; calls are never blocked.
    BackHandler { if (released) once(onTimeout) }
    OceanBg {
        Column(Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(1f))
            Box(contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(168.dp)) {
                    val stroke = 10.dp.toPx()
                    val r = size.minDimension / 2 - stroke
                    drawCircle(Ocean.Card, r, style = Stroke(stroke))
                    drawArc(SolidColor(Ocean.DeepOrange), -90f,
                        360f * ringFrac.coerceIn(0f, 1f), false,
                        topLeft = Offset(center.x - r, center.y - r),
                        size = Size(2 * r, 2 * r),
                        style = Stroke(stroke,
                            cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
                Box(Modifier.size(104.dp).clip(CircleShape).background(Ocean.Card)
                    .border(1.dp, Ocean.Border, CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (lockOn && !released)
                        T("${(lockLeftMs + 999) / 1000}", 40, Ocean.Text, true)
                    else Icon(taskIcon(task), null, tint = Ocean.Orange,
                        modifier = Modifier.size(52.dp))
                }
            }
            Spacer(Modifier.height(22.dp))
            T(task.title, 30, Ocean.Text, true)
            Spacer(Modifier.height(6.dp))
            T(when {
                task.isCoaching && task.leaveTimeMin >= 0 ->
                    "Leave at ${fmtClockMin(task.leaveTimeMin)}"
                task.type == TaskType.COUNT ->
                    "${task.countOn(dateKey)}/${task.countGoal} today"
                task.timeMin >= 0 -> fmtClockMin(task.timeMin)
                else -> TaskDates.label(dateKey)
            }, 16, Ocean.Muted)
            if (bagItems.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                Column(Modifier.fillMaxWidth().clip(
                        androidx.compose.foundation.shape.RoundedCornerShape(Ocean.RadiusCard))
                    .background(Ocean.Card)
                    .border(1.dp, Ocean.Border,
                        androidx.compose.foundation.shape.RoundedCornerShape(Ocean.RadiusCard))
                    .padding(horizontal = 16.dp, vertical = 10.dp)) {
                    T("Bag", 12, Ocean.Muted, true)
                    bagItems.forEach { item ->
                        CheckLine(item.title, item.isDoneOn(dateKey)) {
                            TaskStore.toggleBagItem(ctx, task.id, item.id, dateKey)
                            bagItems = TaskStore.find(ctx, task.id)?.bagItems
                                ?: bagItems
                        }
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            PrimaryBtn(
                if (lockOn && task.type == TaskType.COUNT) "+1" else "Done",
                Modifier.fillMaxWidth().alpha(if (released) 1f else .35f),
                enabled = released) { once(onDone) }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth()
                    .alpha(if (released) 1f else .35f),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GhostBtn("Snooze 5 min", Modifier.weight(1f)) {
                    if (released) once(onSnooze)
                }
                GhostBtn("Skip", Modifier.weight(1f), Ocean.Muted) {
                    if (released) once(onSkip)
                }
            }
            if (lockOn) {
                Spacer(Modifier.height(14.dp))
                // Always available, even mid-lock: opens the dialer
                // (no permission, no auto-call). The countdown keeps
                // running, so returning late lands on a released view.
                Row(Modifier.clip(CircleShape).clickable {
                        try {
                            ctx.startActivity(Intent(Intent.ACTION_DIAL,
                                Uri.parse("tel:"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        } catch (_: Exception) {}
                    }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Call, null, tint = Ocean.Muted,
                        modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    T("Emergency call", 14, Ocean.Muted, true)
                }
            }
        }
    }
}
