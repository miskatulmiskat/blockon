package com.miskatul.blockon

import android.Manifest
import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings

data class PermItem(
    val key: String,
    val title: String,
    val why: String,
    val on: Boolean,
    val intent: Intent
)

object Perms {

    fun accessibility(c: Context): Boolean = try {
        val enabled = Settings.Secure.getString(
            c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: ""
        enabled.split(':').any { it.startsWith(c.packageName + "/") }
    } catch (_: Exception) { false }

    fun usageAccess(c: Context): Boolean = try {
        val ops = c.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
        val mode = if (Build.VERSION.SDK_INT >= 29) {
            ops.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName)
        }
        mode == AppOpsManager.MODE_ALLOWED
    } catch (_: Exception) { false }

    fun overlay(c: Context): Boolean = Settings.canDrawOverlays(c)

    fun notifications(c: Context): Boolean {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (!nm.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= 33) {
            return c.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    fun exactAlarms(c: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    fun batteryUnrestricted(c: Context): Boolean = try {
        val pm = c.getSystemService(Context.POWER_SERVICE) as PowerManager
        pm.isIgnoringBatteryOptimizations(c.packageName)
    } catch (_: Exception) { false }

    private fun pkgUri(c: Context): Uri = Uri.parse("package:" + c.packageName)

    fun items(c: Context): List<PermItem> = listOf(
        PermItem(
            "accessibility", "Accessibility",
            "Sees which app is open so BlockOn can block it. If greyed out: Settings → Apps → BlockOn → ⋮ → Allow restricted settings, then come back.",
            accessibility(c),
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        ),
        PermItem(
            "usage", "Usage access",
            "Counts today's app time for daily limits.",
            usageAccess(c),
            Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        ),
        PermItem(
            "overlay", "Display over other apps",
            "Lets the lock screen appear over blocked apps.",
            overlay(c),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkgUri(c))
        ),
        PermItem(
            "notifications", "Notifications",
            "Session countdown, routine warnings and finish alerts.",
            notifications(c),
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName)
        ),
        PermItem(
            "alarms", "Alarms & reminders",
            "Starts routines and ends sessions exactly on time.",
            exactAlarms(c),
            if (Build.VERSION.SDK_INT >= 31)
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, pkgUri(c))
            else Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri(c))
        ),
        PermItem(
            "battery", "Battery unrestricted",
            "Stops Android from killing BlockOn during a session.",
            batteryUnrestricted(c),
            Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri(c))
        )
    )

    fun allOn(c: Context): Boolean = items(c).all { it.on }

    fun missing(c: Context): List<PermItem> = items(c).filter { !it.on }

    /**
     * Compare with last seen state; notify once per permission that was on
     * and is now off. Call on launch/resume.
     */
    fun checkTurnedOff(c: Context) {
        for (item in items(c)) {
            val prev = Prefs.prevPermState(c, item.key)
            if (prev == true && !item.on) {
                Notify.permissionOff(c, item.title)
            }
            Prefs.savePermState(c, item.key, item.on)
        }
    }
}
