package com.miskatul.blockon

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.ServiceCompat

/**
 * Foreground service that keeps the session alive and shows the live
 * countdown notification while blocking (or during a pomodoro break).
 * Declared with foregroundServiceType="specialUse" in the manifest.
 */
class FocusService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val loop = object : Runnable {
        override fun run() {
            val events = Prefs.tick(this@FocusService)
            handleEvents(this@FocusService, events)
            if (!shouldRun(this@FocusService)) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return
            }
            try {
                val type = if (Build.VERSION.SDK_INT >= 34)
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
                ServiceCompat.startForeground(
                    this@FocusService, Notify.ID_SESSION,
                    Notify.sessionNotification(this@FocusService), type
                )
            } catch (_: Exception) { }
            handler.postDelayed(this, 15_000)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Notify.ensureChannels(this)
        if (!shouldRun(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            val type = if (Build.VERSION.SDK_INT >= 34)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
            ServiceCompat.startForeground(this, Notify.ID_SESSION, Notify.sessionNotification(this), type)
        } catch (_: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        handler.removeCallbacks(loop)
        handler.postDelayed(loop, 15_000)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(loop)
        super.onDestroy()
    }

    companion object {
        fun shouldRun(c: Context): Boolean {
            Prefs.tick(c)
            val now = System.currentTimeMillis()
            // Run during blocking and during pomodoro breaks.
            return Prefs.activeUntil(c) > now
        }

        private var lastStartAt = 0L

        fun startIfNeeded(c: Context) {
            if (!shouldRun(c)) return
            val now = System.currentTimeMillis()
            if (now - lastStartAt < 10_000) return
            lastStartAt = now
            try {
                val intent = Intent(c, FocusService::class.java)
                if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(intent)
                else c.startService(intent)
            } catch (_: Exception) {
                // Background FGS start can be restricted; the stored end time
                // and alarms still keep the session correct.
            }
        }

        fun handleEvents(c: Context, events: Int) {
            if (events and (Prefs.EV_BREAK_START or Prefs.EV_BLOCK_START) != 0) {
                if (Prefs.pomoVibration(c)) {
                    try {
                        val vib = c.getSystemService(Context.VIBRATOR_SERVICE) as android.os.Vibrator
                        if (Build.VERSION.SDK_INT >= 26) vib.vibrate(
                            android.os.VibrationEffect.createOneShot(250,
                                android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                        else @Suppress("DEPRECATION") vib.vibrate(250)
                    } catch (_: Exception) { }
                }
                if (Prefs.pomoSound(c)) {
                    try {
                        val uri = android.media.RingtoneManager.getDefaultUri(
                            android.media.RingtoneManager.TYPE_NOTIFICATION)
                        android.media.RingtoneManager.getRingtone(c, uri)?.play()
                    } catch (_: Exception) { }
                }
            }
            if (events and Prefs.EV_COMPLETED != 0) {
                Notify.sessionDone(c, Prefs.pendingWellDoneMin(c))
            }
            if (events and Prefs.EV_BREAK_START != 0) {
                Notify.breakStarted(c, Prefs.pomoBreakMin(c))
            }
            if (events and Prefs.EV_BLOCK_START != 0) {
                Notify.blockResumed(c)
            }
        }
    }
}
