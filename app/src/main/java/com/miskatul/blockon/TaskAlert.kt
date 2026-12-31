package com.miskatul.blockon

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.RingtoneManager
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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

class TaskAlertReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent?) {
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
        if (task == null || task.isDoneOn(dateKey) ||
            task.alertLevel == TaskAlertLevel.SILENT) {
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
        // then arm the next occurrence / tick.
        if (task.alertLevel == TaskAlertLevel.NOTIFICATION) {
            TaskAlertStates.put(c, taskId, dateKey, state.copy(
                shown = state.shown + 1,
                lastShownAt = System.currentTimeMillis()))
            TaskNotifications.show(c, task, dateKey)
            TaskScheduler.scheduleAll(c)
            return
        }

        // Full screen: at most two showings per occurrence.
        if (state.shown >= 2) {
            TaskNotifications.show(c, task, dateKey)
            TaskScheduler.scheduleAll(c)
            return
        }
        TaskAlertStates.put(c, taskId, dateKey, state.copy(
            shown = state.shown + 1,
            lastShownAt = System.currentTimeMillis()))
        TaskNotifications.show(c, task, dateKey, fullScreen = true)
        try {
            c.startActivity(Intent(c, TaskAlertActivity::class.java)
                .putExtra("taskId", taskId).putExtra("dateKey", dateKey)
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
 * 20-second full-screen task alert, same flat Ocean look as the
 * block screen. Timeout / Back leaves a notification and, if this
 * was the first showing, one repeat after 10 minutes.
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
        if (task == null || task.isDoneOn(dateKey)) { finish(); return }
        alertFeedback(this)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(
                primary = Ocean.Orange, secondary = Ocean.DeepOrange,
                background = Ocean.Bg, surface = Ocean.Card)) {
                TaskAlertScreen(task, dateKey,
                    onDone = {
                        TaskStore.setDone(this, taskId, dateKey, true)
                        TaskNotifications.cancel(this, taskId)
                        TaskScheduler.cancelTaskExtras(this, taskId)
                        TaskScheduler.scheduleAll(this)
                        finish()
                    },
                    onSnooze = {
                        val state = TaskAlertStates.get(this, taskId, dateKey)
                        TaskScheduler.scheduleSnooze(this, taskId, dateKey,
                            attempt = (state.shown - 1).coerceAtLeast(0))
                        TaskNotifications.cancel(this, taskId)
                        finish()
                    },
                    onSkip = {
                        val state = TaskAlertStates.get(this, taskId, dateKey)
                        TaskAlertStates.put(this, taskId, dateKey,
                            state.copy(skipped = true))
                        TaskNotifications.cancel(this, taskId)
                        TaskScheduler.cancelTaskExtras(this, taskId)
                        TaskScheduler.scheduleAll(this)
                        finish()
                    },
                    onTimeout = {
                        val fresh = TaskStore.find(this, taskId)
                        if (fresh != null && !fresh.isDoneOn(dateKey)) {
                            TaskNotifications.show(this, fresh, dateKey)
                            val state = TaskAlertStates.get(this, taskId, dateKey)
                            if (state.shown < 2)
                                TaskScheduler.scheduleRepeat(
                                    this, taskId, dateKey, state.shown)
                        }
                        finish()
                    })
            }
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
private fun TaskAlertScreen(task: BlockTask, dateKey: String,
                            onDone: () -> Unit, onSnooze: () -> Unit,
                            onSkip: () -> Unit, onTimeout: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var bagItems by remember { mutableStateOf(task.bagItems) }
    var remainingMs by remember { mutableStateOf(20000L) }
    var finished by remember { mutableStateOf(false) }
    fun once(action: () -> Unit) {
        if (!finished) { finished = true; action() }
    }
    LaunchedEffect(Unit) {
        val start = System.currentTimeMillis()
        while (true) {
            remainingMs = (20000L - (System.currentTimeMillis() - start))
                .coerceAtLeast(0)
            if (remainingMs <= 0) { once(onTimeout); break }
            delay(100)
        }
    }
    BackHandler { once(onTimeout) }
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
                        360f * (remainingMs / 20000f), false,
                        topLeft = Offset(center.x - r, center.y - r),
                        size = Size(2 * r, 2 * r),
                        style = Stroke(stroke,
                            cap = androidx.compose.ui.graphics.StrokeCap.Round))
                }
                Box(Modifier.size(104.dp).clip(CircleShape).background(Ocean.Card)
                    .border(1.dp, Ocean.Border, CircleShape),
                    contentAlignment = Alignment.Center) {
                    Icon(taskIcon(task), null, tint = Ocean.Orange,
                        modifier = Modifier.size(52.dp))
                }
            }
            Spacer(Modifier.height(22.dp))
            T(task.title, 30, Ocean.Text, true)
            Spacer(Modifier.height(6.dp))
            T(when {
                task.isCoaching && task.leaveTimeMin >= 0 ->
                    "Leave at ${fmtClockMin(task.leaveTimeMin)}"
                task.timeMin >= 0 -> fmtClockMin(task.timeMin)
                else -> TaskDates.label(dateKey)
            }, 16, Ocean.Muted)
            if (bagItems.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                Column(Modifier.fillMaxWidth().clip(
                        androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                    .background(Ocean.Card)
                    .border(1.dp, Ocean.Border,
                        androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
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
            PrimaryBtn("Done", Modifier.fillMaxWidth()) { once(onDone) }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GhostBtn("Snooze 5 min", Modifier.weight(1f)) { once(onSnooze) }
                GhostBtn("Skip", Modifier.weight(1f), Ocean.Muted) { once(onSkip) }
            }
        }
    }
}
