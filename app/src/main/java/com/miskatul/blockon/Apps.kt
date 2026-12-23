package com.miskatul.blockon

import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.provider.Telephony
import android.telecom.TelecomManager
import java.util.Calendar

object Apps {

    fun label(c: Context, pkg: String): String = try {
        c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (_: Exception) { pkg.substringAfterLast('.') }

    fun icon(c: Context, pkg: String): Drawable? = try {
        c.packageManager.getApplicationIcon(pkg)
    } catch (_: Exception) { null }

    fun launch(c: Context, pkg: String): Boolean {
        val intent = c.packageManager.getLaunchIntentForPackage(pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try { c.startActivity(intent); true } catch (_: Exception) { false }
    }

    /** All launchable apps except BlockOn itself, sorted by label. */
    fun launchable(c: Context): List<Pair<String, String>> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = try {
            c.packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        } catch (_: Exception) { emptyList() }
        val seen = mutableSetOf<String>()
        val out = mutableListOf<Pair<String, String>>()
        for (ri in resolved) {
            val pkg = ri.activityInfo.packageName
            if (pkg == c.packageName || pkg in seen) continue
            seen.add(pkg)
            out.add(pkg to ri.loadLabel(c.packageManager).toString())
        }
        return out.sortedBy { it.second.lowercase() }
    }

    fun defaultPhonePackage(c: Context): String? {
        try {
            val tm = c.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
            tm?.defaultDialerPackage?.let { return it }
        } catch (_: Exception) { }
        return try {
            val intent = Intent(Intent.ACTION_DIAL)
            c.packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName
        } catch (_: Exception) { null }
    }

    fun defaultSmsPackage(c: Context): String? {
        try {
            Telephony.Sms.getDefaultSmsPackage(c)?.let { return it }
        } catch (_: Exception) { }
        return try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MESSAGING)
            c.packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName
        } catch (_: Exception) { null }
    }

    /** Current keyboard (IME) package, e.g. Gboard. Never blocked. */
    fun imePackage(c: Context): String? = try {
        val flat = android.provider.Settings.Secure.getString(
            c.contentResolver, android.provider.Settings.Secure.DEFAULT_INPUT_METHOD
        )
        flat?.substringBefore('/')
    } catch (_: Exception) { null }

    /**
     * Transient system screens a Bag app legitimately opens: keyboard,
     * share sheet, file/photo picker, permission dialogs, installer.
     * These must never trigger the lock screen.
     */
    fun isTransientSystem(c: Context, pkg: String): Boolean {
        if (pkg == imePackage(c)) return true
        if (pkg == "android" || pkg == "com.android.systemui") return true
        val known = setOf(
            "com.android.permissioncontroller", "com.google.android.permissioncontroller",
            "com.android.documentsui", "com.google.android.documentsui",
            "com.android.providers.media.module", "com.google.android.providers.media.module",
            "com.android.packageinstaller", "com.google.android.packageinstaller",
            "com.android.intentresolver", "com.google.android.intentresolver",
            "com.android.shell", "com.android.printspooler"
        )
        if (pkg in known) return true
        // Any enabled input method (keyboard) package.
        return try {
            val imm = c.getSystemService(Context.INPUT_METHOD_SERVICE)
                as android.view.inputmethod.InputMethodManager
            imm.enabledInputMethodList.any { it.packageName == pkg }
        } catch (_: Exception) { false }
    }

    fun isLauncher(c: Context, pkg: String): Boolean = try {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        c.packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName == pkg
    } catch (_: Exception) { false }

    /**
     * Foreground milliseconds for pkg since local midnight, via UsageStats.
     * Returns -1 when usage access is not granted / no data.
     */
    fun usedTodayMs(c: Context, pkg: String): Long {
        if (!Perms.usageAccess(c)) return -1
        return try {
            val usm = c.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
            val cal = Calendar.getInstance()
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            val stats = usm.queryUsageStats(
                UsageStatsManager.INTERVAL_DAILY, cal.timeInMillis, System.currentTimeMillis()
            ) ?: return -1
            var total = 0L
            var found = false
            for (s in stats) {
                if (s.packageName == pkg) {
                    total += s.totalTimeInForeground
                    found = true
                }
            }
            if (found) total else 0L
        } catch (_: Exception) { -1 }
    }
}
