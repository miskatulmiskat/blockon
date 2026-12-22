package com.miskatul.blockon

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BlockOnReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: ""
        val kind = intent?.getStringExtra("kind") ?: ""

        val events = Prefs.tick(context)
        FocusService.handleEvents(context, events)

        when {
            action == Intent.ACTION_BOOT_COMPLETED ||
                action == Intent.ACTION_MY_PACKAGE_REPLACED ||
                action == Intent.ACTION_TIME_CHANGED ||
                action == Intent.ACTION_TIMEZONE_CHANGED -> {
                // Session end time is stored, so blocking resumes after reboot.
                FocusService.startIfNeeded(context)
            }
            kind == "routine_soon" -> {
                val next = Prefs.nextRoutine(context)
                if (next != null) Notify.routineSoon(context, next.third, next.first)
            }
            kind == "routine_start" -> {
                val active = Prefs.activeRoutine(context)
                if (active != null) {
                    Notify.routineStarted(context, active.third, active.second)
                    FocusService.startIfNeeded(context)
                    showLock(context)
                }
            }
            kind == "session" || kind == "routine_end" -> {
                FocusService.startIfNeeded(context)
            }
        }
        Prefs.scheduleAlarms(context)
    }

    private fun showLock(context: Context) {
        try {
            val intent = Intent(context, BlockActivity::class.java).apply {
                addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            }
            context.startActivity(intent)
        } catch (_: Exception) {
            // Background activity start may be blocked; Accessibility will
            // bounce the next blocked app / launcher to the lock screen.
        }
    }
}
