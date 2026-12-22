package com.miskatul.blockon

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat

class BlockOnReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val completed = Prefs.tick(context)
        Prefs.scheduleAlarms(context)
        if (completed) notifyDone(context)
    }

    private fun notifyDone(context: Context) {
        try {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(
                NotificationChannel("blockon", "BlockOn", NotificationManager.IMPORTANCE_DEFAULT)
            )
            val pi = PendingIntent.getActivity(
                context, 0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val n = NotificationCompat.Builder(context, "blockon")
                .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
                .setContentTitle("BlockOn")
                .setContentText("Session complete. Well done.")
                .setContentIntent(pi)
                .setAutoCancel(true)
                .build()
            nm.notify(1, n)
        } catch (_: Exception) { }
    }
}
