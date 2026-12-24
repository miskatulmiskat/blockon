package com.miskatul.blockon

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

object Notify {
    const val CH_SESSION = "blockon_session"
    const val CH_ALERTS = "blockon_alerts"
    const val ID_SESSION = 100
    const val ID_DONE = 101
    const val ID_ROUTINE = 102
    const val ID_LIMIT = 103
    const val ID_BREAK = 104
    const val ID_PERM = 105

    fun ensureChannels(c: Context) {
        try {
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel(CH_SESSION, "Focus session", NotificationManager.IMPORTANCE_LOW)
                    .apply { description = "Live countdown while blocking" }
            )
            nm.createNotificationChannel(
                NotificationChannel(CH_ALERTS, "BlockOn alerts", NotificationManager.IMPORTANCE_DEFAULT)
                    .apply { description = "Routines, limits and session finish" }
            )
        } catch (_: Exception) { }
    }

    private fun openApp(c: Context): PendingIntent = PendingIntent.getActivity(
        c, 0, Intent(c, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun base(c: Context, channel: String): NotificationCompat.Builder =
        NotificationCompat.Builder(c, channel)
            .setSmallIcon(R.drawable.ic_stat_blockon)
            .setContentIntent(openApp(c))

    /** Ongoing session notification with live chronometer countdown. No actions. */
    fun sessionNotification(c: Context): Notification {
        ensureChannels(c)
        val until = Prefs.activeUntil(c)
        val phase = Prefs.pomoPhase(c)
        val title = when {
            phase == "break" && Prefs.sessionUntil(c) > System.currentTimeMillis() -> "Break time"
            Prefs.sessionUntil(c) > System.currentTimeMillis() -> "BlockOn is blocking"
            else -> "Routine is blocking"
        }
        val builder = base(c, CH_SESSION)
            .setContentTitle(title)
            .setContentText("Ends at " + Ui.fmtClockTime(until))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
        if (until > System.currentTimeMillis()) {
            builder.setWhen(until)
                .setShowWhen(true)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
        }
        return builder.build()
    }

    private fun alert(c: Context, id: Int, title: String, text: String) {
        try {
            ensureChannels(c)
            val n = base(c, CH_ALERTS)
                .setContentTitle(title)
                .setContentText(text)
                .setAutoCancel(true)
                .build()
            val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(id, n)
        } catch (_: Exception) { }
    }

    fun reminder(c: Context, title: String, text: String) = alert(c, 77, title, text)

    fun sessionDone(c: Context, minutes: Int) {
        if (!Prefs.notifyDone(c)) return
        alert(c, ID_DONE, "Well done", "You focused ${Ui.fmtMinutes(minutes.toLong())}. Streak: ${Prefs.streak(c)} ${if (Prefs.streak(c) == 1) "day" else "days"}.")
    }

    fun routineSoon(c: Context, name: String, startAt: Long) {
        if (!Prefs.notifyRoutine(c)) return
        alert(c, ID_ROUTINE, "Routine in 5 minutes", "$name starts at ${Ui.fmtClockTime(startAt)}. Apps will be blocked.")
    }

    fun routineStarted(c: Context, name: String, endAt: Long) {
        if (!Prefs.notifyRoutine(c)) return
        alert(c, ID_ROUTINE, "Routine started", "$name is blocking until ${Ui.fmtClockTime(endAt)}.")
    }

    fun limitFiveLeft(c: Context, appLabel: String) =
        alert(c, ID_LIMIT, "5 minutes left", "$appLabel will be blocked for today in about 5 minutes.")

    fun breakStarted(c: Context, breakMin: Int) =
        alert(c, ID_BREAK, "Break", "Blocking paused for $breakMin minutes.")

    fun blockResumed(c: Context) =
        alert(c, ID_BREAK, "Focus again", "Break over. Blocking is back on.")

    fun permissionOff(c: Context, permTitle: String) =
        alert(c, ID_PERM, "Permission turned off", "$permTitle is off, so BlockOn may not block. Tap to fix.")
}
