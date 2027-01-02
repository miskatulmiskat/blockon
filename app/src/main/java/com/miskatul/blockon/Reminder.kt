package com.miskatul.blockon

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationCompat
import com.miskatul.blockon.ui.Ocean

/**
 * v1.0.0 model (user design): hard blockers are Focus, Routine,
 * App limit, Reels, Task (Lock-on) and Namaz — everywhere, cover
 * default ON (BlockerEngine). Everything else — Habit, Smart
 * Break, Website, Adult, Shower — is a full-screen REMINDER: it
 * comes back every 5 minutes via an exact alarm (survives
 * cache/recents clear and process death; alarms live in the
 * system, not the process) until its condition ends, and offers
 * a 15-minute Focus shortcut.
 */
object Reminder {
    const val REPEAT_MS = 5 * 60000L
    private const val CODE = 7711

    /** A reminder condition is live right now. */
    fun active(c: Context): String? = when {
        // Task/Namaz are hard locks now, never reminders.
        SmartBreak.restActive(c) -> "Take a break"
        Prefs.showerLockActive(c) -> "Shower time"
        Prefs.urgeLockActive(c) -> "Stay strong"
        else -> null
    }

    /** Show now (throttled) + arm the 5-minute repeat alarm. */
    fun maybeShow(c: Context, title: String) {
        val now = System.currentTimeMillis()
        val last = Prefs.getLong(c, "reminderShownAt")
        schedule(c)
        if (now - last < 60000L) return
        Prefs.setLong(c, "reminderShownAt", now)
        show(c, title)
    }

    fun schedule(c: Context) {
        try {
            val am = c.getSystemService(AlarmManager::class.java) ?: return
            val pi = PendingIntent.getBroadcast(c, CODE,
                Intent(c, ReminderReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val at = System.currentTimeMillis() + REPEAT_MS
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms())
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: Exception) {}
    }

    fun show(c: Context, title: String) {
        // Full-screen intent notification: BAL-exempt launch path,
        // works after cache clear / process death.
        try {
            val nm = c.getSystemService(NotificationManager::class.java) ?: return
            if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(
                NotificationChannel("reminder", "Reminders",
                    NotificationManager.IMPORTANCE_HIGH))
            val pi = PendingIntent.getActivity(c, CODE,
                Intent(c, ReminderActivity::class.java)
                    .putExtra("title", title)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            nm.notify(CODE, NotificationCompat.Builder(c, "reminder")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText("Put the phone down. Do the work.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setCategory(NotificationCompat.CATEGORY_ALARM)
                .setFullScreenIntent(pi, true)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build())
        } catch (_: Exception) {}
        try {
            c.startActivity(Intent(c, ReminderActivity::class.java)
                .putExtra("title", title)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (_: Exception) {}
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val title = Reminder.active(c) ?: return
        Reminder.schedule(c) // keep repeating while condition lives
        Prefs.setLong(c, "reminderShownAt", System.currentTimeMillis())
        Reminder.show(c, title)
    }
}

class ReminderActivity : ComponentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val title = intent.getStringExtra("title") ?: "Reminder"
        setContent {
            Column(
                Modifier.fillMaxSize().background(Ocean.Bg)
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                LogoImage(72)
                Spacer(Modifier.height(24.dp))
                Text(title, color = Ocean.Text, fontSize = 30.sp,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(10.dp))
                T("Put the phone down. Do the work.", 16, Ocean.Muted)
                Spacer(Modifier.height(36.dp))
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp))
                        .background(Ocean.Orange)
                        .clickable {
                            Prefs.startSession(this@ReminderActivity,
                                15, false, "", true, false)
                            finish()
                        }
                        .padding(vertical = 16.dp),
                    contentAlignment = Alignment.Center
                ) { T("Focus 15 min", 17, Ocean.OnOrange, true) }
                if (title == "Namaz time") {
                    Spacer(Modifier.height(14.dp))
                    Box(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp))
                            .border(1.dp, Ocean.Orange, RoundedCornerShape(999.dp))
                            .clickable {
                                Prayer.confirmDone(this@ReminderActivity)
                                finish()
                            }
                            .padding(vertical = 14.dp),
                        contentAlignment = Alignment.Center
                    ) { T("Prayed ✓", 16, Ocean.Orange, true) }
                }
                Spacer(Modifier.height(14.dp))
                Box(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp))
                        .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                        .clickable { finish() }
                        .padding(vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) { T("Later", 16, Ocean.Muted, true) }
            }
        }
    }
}
