package com.miskatul.blockon

import android.app.*
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.*
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.provider.Telephony
import android.telecom.TelecomManager
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import com.miskatul.blockon.ui.Ocean
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.*

data class AppInfo(val pkg: String, val label: String)
data class Routine(val id: Long, val name: String, val startMin: Int, val endMin: Int, val days: Set<Int>, val on: Boolean, val apps: Set<String>)
data class SessionRec(val start: Long, val end: Long, val minutes: Int, val type: String, val subject: String, val manual: Boolean = false)

object Prefs {
    const val DONATION = "01788576615"
    fun p(c: Context) = c.getSharedPreferences("blockon", Context.MODE_PRIVATE)
    fun study(c: Context) = c.getSharedPreferences("blockon_study", Context.MODE_PRIVATE)
    fun getBool(c: Context, k: String, d: Boolean = false): Boolean = when (k) {
        // Sessions are always strict and cannot be paused, whatever older
        // versions stored under these keys. Keys are kept for compatibility.
        "sessionStrict", "diveStrict", "studyStrict" -> true
        "sessionPaused" -> false
        "pomodoroBreak", "pomoBreak" ->
            p(c).getBoolean("pomodoroBreak", false) || p(c).getBoolean("pomoBreak", false)
        else -> p(c).getBoolean(k, d)
    }
    fun isPomodoroBreak(c: Context) = getBool(c, "pomodoroBreak")
    fun setPomodoroBreak(c: Context, v: Boolean) =
        p(c).edit().putBoolean("pomodoroBreak", v).putBoolean("pomoBreak", v).apply()
    fun setBool(c: Context, k: String, v: Boolean) {
        val e = p(c).edit()
        when (k) {
            "sessionStrict", "diveStrict", "studyStrict" -> e.putBoolean(k, true)
            "sessionPaused" -> e.putBoolean(k, false)
            "pomodoroBreak", "pomoBreak" ->
                e.putBoolean("pomodoroBreak", v).putBoolean("pomoBreak", v)
            else -> e.putBoolean(k, v)
        }
        e.apply()
    }
    fun getInt(c: Context, k: String, d: Int = 0) = p(c).getInt(k, d)
    fun setInt(c: Context, k: String, v: Int) = p(c).edit().putInt(k, v).apply()
    fun getLong(c: Context, k: String, d: Long = 0) = p(c).getLong(k, d)
    fun setLong(c: Context, k: String, v: Long) = p(c).edit().putLong(k, v).apply()
    fun getStr(c: Context, k: String, d: String = "") = p(c).getString(k, d) ?: d
    fun setStr(c: Context, k: String, v: String) = p(c).edit().putString(k, v).apply()
    fun getSet(c: Context, k: String): MutableSet<String> = (p(c).getStringSet(k, emptySet()) ?: emptySet()).toMutableSet()
    fun setSet(c: Context, k: String, v: Collection<String>) = p(c).edit().putStringSet(k, v.toSet()).apply()

    // Hot-path caches: the accessibility service calls these on (nearly)
    // every event. Re-parsing JSON / re-mapping sets each time flooded
    // EMUI with work and delayed the actual block. Keyed by raw value,
    // so any edit is picked up on the next call.
    @Volatile private var bagCacheRaw: Set<String>? = null
    @Volatile private var bagCache: Set<String> = emptySet()
    fun bag(c: Context): MutableSet<String> {
        val raw = getSet(c, "bagApps")
        if (raw != bagCacheRaw) { bagCacheRaw = raw; bagCache = raw.take(4).toSet() }
        return bagCache.toMutableSet()
    }
    @Volatile private var sitesCacheRaw: Set<String>? = null
    @Volatile private var sitesCache: List<String> = emptyList()
    fun websites(c: Context): List<String> {
        val raw = getSet(c, "websites")
        if (raw != sitesCacheRaw) {
            sitesCacheRaw = raw
            sitesCache = raw.map { normalizeSite(it) }
                .filter { it.contains(".") }.distinct().sorted()
        }
        return sitesCache
    }
    fun normalizeSite(s: String): String {
        var h = s.trim().lowercase()
        h = h.substringAfter("://", h).substringAfterLast("@")
        h = h.substringBefore("/").substringBefore("?").substringBefore("#")
        h = h.substringBefore(":").trimEnd('.')
        return h.removePrefix("www.").removePrefix("m.")
    }
    fun siteBlocked(c: Context, host: String): Boolean {
        val h = normalizeSite(host); if (!h.contains(".")) return false
        // Exact host or any subdomain of a listed site (m., www., …).
        return websites(c).any { h == it || h.endsWith(".$it") }
    }
    @Volatile private var limitsCacheRaw: String? = null
    @Volatile private var limitsCache: Map<String, Int> = emptyMap()
    fun limits(c: Context): MutableMap<String, Int> {
        val raw = getStr(c, "limitsJson", "{}")
        if (raw != limitsCacheRaw) {
            limitsCacheRaw = raw
            val m = mutableMapOf<String, Int>()
            try { val o = JSONObject(raw); o.keys().forEach { m[it] = o.getInt(it) } } catch (_: Exception) {}
            limitsCache = m
        }
        return limitsCache.toMutableMap()
    }
    fun setLimits(c: Context, m: Map<String, Int>) { val o = JSONObject(); m.forEach { o.put(it.key, it.value) }; setStr(c, "limitsJson", o.toString()) }
    @Volatile private var openLimitsCacheRaw: String? = null
    @Volatile private var openLimitsCache: Map<String, Int> = emptyMap()
    fun openLimits(c: Context): MutableMap<String, Int> {
        val raw = getStr(c, "openLimitsJson", "{}")
        if (raw != openLimitsCacheRaw) {
            openLimitsCacheRaw = raw
            val m = mutableMapOf<String, Int>()
            try { val o = JSONObject(raw); o.keys().forEach { m[it] = o.getInt(it) } } catch (_: Exception) {}
            openLimitsCache = m
        }
        return openLimitsCache.toMutableMap()
    }
    fun setOpenLimits(c: Context, m: Map<String, Int>) { val o = JSONObject(); m.forEach { o.put(it.key, it.value) }; setStr(c, "openLimitsJson", o.toString()) }
    fun opensToday(c: Context, pkg: String): Int {
        val key = "opens_" + dayKey(System.currentTimeMillis())
        return try { JSONObject(getStr(c, key, "{}")).optInt(pkg, 0) } catch (_: Exception) { 0 }
    }
    fun countOpen(c: Context, pkg: String) {
        val key = "opens_" + dayKey(System.currentTimeMillis())
        val o = try { JSONObject(getStr(c, key, "{}")) } catch (_: Exception) { JSONObject() }
        o.put(pkg, o.optInt(pkg, 0) + 1); setStr(c, key, o.toString())
    }
    @Volatile private var routinesCacheRaw: String? = null
    @Volatile private var routinesCache: List<Routine> = emptyList()
    fun routines(c: Context): MutableList<Routine> {
        val raw = getStr(c, "routinesJson", "[]")
        if (raw == routinesCacheRaw) return routinesCache.toMutableList()
        val out = mutableListOf<Routine>()
        try {
            val a = JSONArray(raw)
            for (i in 0 until a.length()) { val o = a.getJSONObject(i)
                val days = mutableSetOf<Int>(); val da = o.optJSONArray("days") ?: JSONArray(); for (j in 0 until da.length()) days.add(da.getInt(j))
                val apps = mutableSetOf<String>(); val aa = o.optJSONArray("apps") ?: JSONArray(); for (j in 0 until aa.length()) apps.add(aa.getString(j))
                out.add(Routine(o.optLong("id", i.toLong()), o.optString("name", "Routine"), o.optInt("start", 0), o.optInt("end", 0), days, o.optBoolean("on", true), apps))
            }
        } catch (_: Exception) {}
        routinesCacheRaw = raw; routinesCache = out.toList()
        return out
    }
    fun setRoutines(c: Context, list: List<Routine>) {
        val a = JSONArray()
        list.forEach { r -> val o = JSONObject(); o.put("id", r.id); o.put("name", r.name); o.put("start", r.startMin); o.put("end", r.endMin); o.put("on", r.on)
            o.put("days", JSONArray(r.days.toList())); o.put("apps", JSONArray(r.apps.toList())); a.put(o) }
        setStr(c, "routinesJson", a.toString()); scheduleRoutines(c)
    }
    fun routineActiveNow(c: Context): Routine? {
        val cal = Calendar.getInstance(); val dow = cal.get(Calendar.DAY_OF_WEEK) // 1 Sun
        val mins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return routines(c).firstOrNull { r ->
            if (!r.on) false else {
                val prevDow = if (dow == 1) 7 else dow - 1
                if (r.startMin <= r.endMin) dow in r.days && mins in r.startMin until r.endMin
                else (dow in r.days && mins >= r.startMin) || (prevDow in r.days && mins < r.endMin)
            }
        }
    }

    fun isSleepRoutine(r: Routine): Boolean {
        val n = r.name.lowercase()
        return listOf("sleep", "night", "ঘুম", "রাত").any { it in n }
    }
    fun routinesActiveNow(c: Context): List<Routine> {
        val cal = Calendar.getInstance(); val dow = cal.get(Calendar.DAY_OF_WEEK)
        val mins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return routines(c).filter { r ->
            if (!r.on) false else {
                val prevDow = if (dow == 1) 7 else dow - 1
                if (r.startMin <= r.endMin) dow in r.days && mins in r.startMin until r.endMin
                else (dow in r.days && mins >= r.startMin) || (prevDow in r.days && mins < r.endMin)
            }
        }
    }
    fun sleepRoutineActiveNow(c: Context): Routine? =
        routinesActiveNow(c).firstOrNull { isSleepRoutine(it) }
    // Emergency keys: 2 per week (Mon-Sun). One key unlocks a sleep
    // routine for 15 minutes; Bag/Home stay locked otherwise.
    private fun emergencyWeekKey(): String {
        val cal = Calendar.getInstance()
        val dow = cal.get(Calendar.DAY_OF_WEEK) // 1 Sun .. 7 Sat
        val back = if (dow == 1) 6 else dow - 2 // days since Monday
        cal.add(Calendar.DATE, -back)
        return dayKey(cal.timeInMillis)
    }
    fun emergencyKeysLeft(c: Context): Int {
        if (getStr(c, "emergencyWeek") != emergencyWeekKey()) return 2
        return (2 - getInt(c, "emergencyUsed")).coerceIn(0, 2)
    }
    fun emergencyUntil(c: Context) = getLong(c, "emergencyUntilMs")
    fun emergencyUnlocked(c: Context) = emergencyUntil(c) > System.currentTimeMillis()
    fun useEmergencyKey(c: Context, minutes: Int = 15): Boolean {
        if (emergencyUnlocked(c)) return true
        val left = emergencyKeysLeft(c)
        if (left <= 0) return false
        p(c).edit().putString("emergencyWeek", emergencyWeekKey())
            .putInt("emergencyUsed", 2 - left + 1)
            .putLong("emergencyUntilMs", System.currentTimeMillis() + minutes * 60000L)
            .commit()
        return true
    }
    // Routine-end Congratulations pending (shown on next BlockOn open
    // even if the user left via Bag/Back before the routine ended).
    fun routineFinishedPending(c: Context) = getBool(c, "routineFinishedPending")
    fun routineFinishedName(c: Context) = getStr(c, "routineFinishedName")
    fun markRoutineFinished(c: Context, name: String) {
        p(c).edit().putBoolean("routineFinishedPending", true)
            .putString("routineFinishedName", name).apply()
    }
    fun clearRoutineFinishedPending(c: Context) =
        p(c).edit().putBoolean("routineFinishedPending", false).apply()

    // ---- Cycle limit, joined to Apps and to Reels separately:
    // use X min, pause Y min, repeat; once today's total reaches the
    // limit, fully off till tomorrow. Use is typed/custom up to 30,
    // Pause up to 10. App limit is per app (default 1h in its sheet);
    // Reels limit is typed in Shield (default 60). Old shared keys
    // migrate as the starting values for both.
    fun cycleOn(c: Context) = getBool(c, "cycleOn", true)
    fun appCycleOn(c: Context) = getBool(c, "appCycleOn", cycleOn(c))
    fun reelsCycleOn(c: Context) = getBool(c, "reelsCycleOn", cycleOn(c))
    fun cycleAllowMin(c: Context) = getInt(c, "cycleAllowMin", 5).coerceIn(1, 30)
    fun cycleBlockMin(c: Context) = getInt(c, "cycleBlockMin", 10).coerceIn(1, 10)
    fun cycleCapMin(c: Context) = getInt(c, "cycleCapMin", 60).coerceIn(5, 720)
    fun appCycleUseMin(c: Context) =
        getInt(c, "appCycleUseMin", cycleAllowMin(c)).coerceIn(1, 30)
    fun appCyclePauseMin(c: Context) =
        getInt(c, "appCyclePauseMin", cycleBlockMin(c)).coerceIn(1, 10)
    fun reelsCycleUseMin(c: Context) =
        getInt(c, "reelsCycleUseMin", cycleAllowMin(c)).coerceIn(1, 30)
    fun reelsCyclePauseMin(c: Context) =
        getInt(c, "reelsCyclePauseMin", cycleBlockMin(c)).coerceIn(1, 10)
    fun reelsCycleCapMin(c: Context) =
        getInt(c, "reelsCycleCapMin", cycleCapMin(c)).coerceIn(5, 720)
    fun cycleUseMinFor(c: Context, key: String) =
        if (key == "reels") reelsCycleUseMin(c) else appCycleUseMin(c)
    fun cyclePauseMinFor(c: Context, key: String) =
        if (key == "reels") reelsCyclePauseMin(c) else appCyclePauseMin(c)
    fun cycleCapMinFor(c: Context, key: String): Int =
        if (key == "reels") reelsCycleCapMin(c)
        else limits(c)[key.removePrefix("app:")]?.coerceIn(5, 720) ?: 60
    private fun cyclePrefKey(key: String) = "cycle_" + key.replace(Regex("[^A-Za-z0-9]"), "_")
    /**
     * Tick cycle usage for [key] while it is on screen. Returns 0 when
     * allowed, the blocked-until timestamp during a block phase, or -1
     * when today's total cap is reached (full block till tomorrow).
     */
    @Synchronized fun cycleTick(c: Context, key: String): Long {
        val now = System.currentTimeMillis()
        val pk = cyclePrefKey(key)
        val today = dayKey(now)
        val allowMs = cycleUseMinFor(c, key) * 60000L
        val pauseMs = cyclePauseMinFor(c, key) * 60000L
        val capMs = cycleCapMinFor(c, key) * 60000L
        var total = 0L; var segLeft = allowMs
        var blockedUntil = 0L; var lastTick = now
        try {
            val o = JSONObject(getStr(c, pk, "{}"))
            if (o.optString("day") == today) {
                total = o.optLong("total"); segLeft = o.optLong("segLeft", segLeft)
                blockedUntil = o.optLong("blockedUntil"); lastTick = o.optLong("lastTick", now)
            }
        } catch (_: Exception) {}
        fun save() {
            val o = JSONObject(); o.put("day", today); o.put("total", total)
            o.put("segLeft", segLeft); o.put("blockedUntil", blockedUntil)
            o.put("lastTick", now); setStr(c, pk, o.toString())
        }
        if (total >= capMs) { save(); return -1L }
        if (blockedUntil > now) { save(); return blockedUntil }
        if (blockedUntil in 1..now) { // pause over: fresh segment
            blockedUntil = 0; segLeft = allowMs; lastTick = now
        }
        // Typed Use may have been lowered since the segment started.
        if (segLeft > allowMs) segLeft = allowMs
        val elapsed = (now - lastTick).coerceIn(0L, 10000L)
        // Sub-second ticks (content scan can fire every 70ms) must not
        // rewrite prefs each time; elapsed keeps accumulating from the
        // stored lastTick until a whole second has passed.
        if (elapsed < 1000 && total + elapsed < capMs && segLeft - elapsed > 0) return 0L
        total += elapsed; segLeft -= elapsed
        if (total >= capMs) { save(); return -1L }
        if (segLeft <= 0) {
            blockedUntil = now + pauseMs
            segLeft = allowMs
            save(); return blockedUntil
        }
        save(); return 0L
    }
    fun cycleBlockedUntil(c: Context, key: String): Long {
        return try {
            val o = JSONObject(getStr(c, cyclePrefKey(key), "{}"))
            if (o.optString("day") == dayKey(System.currentTimeMillis()))
                o.optLong("blockedUntil") else 0L
        } catch (_: Exception) { 0L }
    }
    fun cycleTotalMinToday(c: Context, key: String): Int {
        return try {
            val o = JSONObject(getStr(c, cyclePrefKey(key), "{}"))
            if (o.optString("day") == dayKey(System.currentTimeMillis()))
                (o.optLong("total") / 60000L).toInt() else 0
        } catch (_: Exception) { 0 }
    }
    fun scheduleRoutines(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        routines(c).forEachIndexed { idx, r ->
            listOf(r.startMin, r.endMin).forEachIndexed { j, mins ->
                val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, mins / 60); set(Calendar.MINUTE, mins % 60); set(Calendar.SECOND, 0); if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DATE, 1) }
                val pi = PendingIntent.getBroadcast(c, 5000 + idx * 2 + j, Intent(c, BlockOnReceiver::class.java).setAction("routine"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                try {
                    if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
                    else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, cal.timeInMillis, pi)
                } catch (_: Exception) {}
            }
        }
    }
    // Session. Wall-clock start/end timestamps are the source of truth, so a
    // session survives process death, reboot and the phone being off; an
    // expired session is finished by reconcileSession() at its scheduled end.
    fun sessionEnd(c: Context) = getLong(c, "sessionEndMs")
    fun sessionActive(c: Context) = sessionEnd(c) > System.currentTimeMillis()
    fun sessionRunning(c: Context) = sessionEnd(c) > 0
    fun startSession(c: Context, minutes: Int, studyMode: Boolean, subject: String, strict: Boolean, pomodoro: Boolean) {
        // Always strict (the strict argument is kept for call-site
        // compatibility and ignored); strict sessions cap at 4 hours.
        val mins = minutes.coerceIn(1, 240)
        val now = System.currentTimeMillis()
        // commit(), not apply(): the end timestamp must survive an immediate
        // process kill / reboot so the session still finishes at 00.
        p(c).edit().putLong("sessionStartMs", now).putLong("sessionEndMs", now + mins * 60000L)
            .putInt("sessionMinutes", mins).putBoolean("sessionStudy", studyMode)
            // Focus is never study: no subject is recorded for focus sessions.
            .putString("sessionSubject", "")
            .putBoolean("sessionStrict", true).putBoolean("sessionPomodoro", pomodoro)
            .putBoolean("sessionPaused", false).putLong("sessionPausedAt", 0)
            .putInt("pomoCycle", 1).putBoolean("pomoBreak", false)
            .putBoolean("pomodoroBreak", false)
            .putBoolean("sessionFinishedPending", false)
            .putInt("lastSessionFinishedMinutes", 0).commit()
        FocusService.start(c); scheduleSessionEnd(c); FloatingTimerService.sync(c)
    }
    fun scheduleSessionEnd(c: Context) {
        val end = sessionEnd(c)
        // Never arm an alarm in the past: that fires immediately and can
        // loop. An already-due end is reconcileSession()'s job.
        if (end <= System.currentTimeMillis()) return
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        // Primary exact alarm at the end (00) plus a +1.5s watchdog with a
        // different request code, in case the first delivery is dropped
        // (OEM battery killers do this). Reconcile is idempotent, and a
        // watchdog that lands in the next Pomodoro phase is a no-op.
        for ((code, at) in listOf(9001 to end, 9002 to end + 1500L)) {
            val pi = PendingIntent.getBroadcast(c, code, Intent(c, BlockOnReceiver::class.java).setAction("session_end"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            try {
                if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms())
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } catch (_: SecurityException) {
                try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) } catch (_: Exception) {}
            } catch (_: Exception) {}
        }
    }
    fun cancelSessionAlarm(c: Context) {
        try {
            val am = c.getSystemService(AlarmManager::class.java) ?: return
            for (code in listOf(9001, 9002)) {
                val pi = PendingIntent.getBroadcast(c, code, Intent(c, BlockOnReceiver::class.java).setAction("session_end"), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                am.cancel(pi)
            }
        } catch (_: Exception) {}
    }
    /**
     * True while a strict session must block. Fast path avoids the
     * synchronized reconcile on every accessibility event; reconcile only
     * runs once the stored end has actually been reached, which is what
     * finishes the session at 00 even if the service/alarm was killed.
     */
    /** Study focus is permanent from Start Study until Stop studying:
     *  Bag apps only the whole time, Pomodoro break included. Pausing
     *  the study timer (Table) does not break the lock. */
    fun studyFocusOn(c: Context) = getBool(c, "studyFocusOn")
    fun setStudyFocusOn(c: Context, on: Boolean) {
        p(c).edit().putBoolean("studyFocusOn", on).commit()
        FloatingTimerService.sync(c)
    }
    fun studyFocusBlocking(c: Context): Boolean =
        studyFocusOn(c) || studyTimerRunning(c)
    /** Any permanent focus lock (timed session or study). */
    fun focusLockActive(c: Context): Boolean = sessionBlockingNow(c)
    fun sessionBlockingNow(c: Context): Boolean {
        val end = sessionEnd(c)
        if (end <= 0) return studyFocusBlocking(c)
        if (end <= System.currentTimeMillis()) {
            if (!reconcileSession(c)) return false
        }
        if (!(isPomodoroBreak(c) && getBool(c, "pomoAppsOpenBreak", true))) return true
        return studyFocusBlocking(c)
    }
    /** Minutes of the just-finished session, for the Congratulations UI. */
    fun lastSessionFinishedMinutes(c: Context) = getInt(c, "lastSessionFinishedMinutes")
    fun sessionFinishedPending(c: Context) = getBool(c, "sessionFinishedPending")
    fun clearSessionFinishedPending(c: Context) =
        p(c).edit().putBoolean("sessionFinishedPending", false).apply()
    // No pausing a strict session. Kept as no-ops for existing call sites;
    // resume only clears a legacy paused flag without shifting timestamps.
    fun pauseSession(c: Context) {}
    fun resumeSession(c: Context) {
        p(c).edit().putBoolean("sessionPaused", false).putLong("sessionPausedAt", 0).apply()
    }
    @Volatile private var reconciling = false
    /**
     * Advance/finish a session whose stored end time has passed. Pomodoro
     * phases are anchored to their scheduled ends, so being off through a
     * break (or several cycles) lands in the correct phase or finishes.
     * Returns true while a session is still running.
     */
    @Synchronized fun reconcileSession(c: Context): Boolean {
        if (reconciling) return sessionEnd(c) > System.currentTimeMillis()
        reconciling = true
        try {
            var guard = 0
            while (guard++ < 40) {
                val end = sessionEnd(c)
                if (end <= 0) return false
                val now = System.currentTimeMillis()
                if (end > now) return true
                if (!getBool(c, "sessionPomodoro")) { finishSession(c, true); return false }
                val cycle = getInt(c, "pomoCycle", 1).coerceAtLeast(1)
                val cycles = getInt(c, "pomoCycles", 4).coerceIn(1, 8)
                if (!isPomodoroBreak(c)) {
                    if (cycle >= cycles) { finishSession(c, true); return false }
                    // Record the finished focus/study cycle, then start the
                    // break at its scheduled time (not "now").
                    val start = getLong(c, "sessionStartMs")
                    val studyMode = getBool(c, "sessionStudy")
                    val segMin = if (start > 0) ((end - start) / 60000).toInt().coerceAtLeast(0) else 0
                    if (segMin > 0 && start > 0) {
                        addDaily(c, start, end, studyMode)
                        val sub = ""
                        addHistory(c, SessionRec(start, end, segMin, if (studyMode) "Study" else "Focus", sub))
                        if (studyMode && sub.isNotBlank()) addSubjectMinutes(c, sub, segMin)
                        if (studyMode) bumpStreak(c)
                    }
                    val longEvery = getInt(c, "pomoLongEvery", 4).coerceAtLeast(1)
                    val breakMin = if (cycle % longEvery == 0) getInt(c, "pomoLong", 15).coerceIn(1, 120)
                        else getInt(c, "pomoShort", 5).coerceIn(1, 60)
                    p(c).edit().putBoolean("pomoBreak", true).putBoolean("pomodoroBreak", true)
                        .putBoolean("sessionPaused", false)
                        .putLong("sessionStartMs", end)
                        .putLong("sessionEndMs", end + breakMin * 60000L)
                        .putInt("sessionMinutes", breakMin).commit()
                    if (System.currentTimeMillis() < end + breakMin * 60000L)
                        Notify.show(c, 43, "Break time", "$breakMin min break. Cycle $cycle of $cycles done.", high = true)
                    scheduleSessionEnd(c)
                } else {
                    val focusMin = getInt(c, "pomoFocus", 25).coerceIn(1, 240)
                    p(c).edit().putBoolean("pomoBreak", false).putBoolean("pomodoroBreak", false)
                        .putBoolean("sessionPaused", false)
                        .putInt("pomoCycle", cycle + 1)
                        .putLong("sessionStartMs", end)
                        .putLong("sessionEndMs", end + focusMin * 60000L)
                        .putInt("sessionMinutes", focusMin).commit()
                    if (System.currentTimeMillis() < end + focusMin * 60000L)
                        Notify.show(c, 44, "Back to focus", "Cycle ${cycle + 1} of $cycles started.", high = true)
                    scheduleSessionEnd(c)
                }
            }
            return sessionEnd(c) > System.currentTimeMillis()
        } finally { reconciling = false }
    }
    /**
     * Finish exactly once. Synchronized with reconcileSession (same
     * monitor, reentrant) so the UI, FocusService tick, exact alarm and
     * accessibility watchdog racing at 00 cannot double-record history,
     * daily totals or the finish notification. A duplicate call after
     * another path already finished returns the recorded minutes (while
     * the Congratulations pending flag is set) instead of 0.
     * Returns -1, leaving the session untouched, if a completed finish is
     * attempted before the scheduled end (clock moved back, early tick).
     */
    @Synchronized fun finishSession(c: Context, completed: Boolean): Int {
        val start = getLong(c, "sessionStartMs"); val planned = getInt(c, "sessionMinutes")
        val scheduledEnd = sessionEnd(c)
        if (start <= 0 && scheduledEnd <= 0)
            return if (sessionFinishedPending(c)) lastSessionFinishedMinutes(c) else 0
        val now = System.currentTimeMillis()
        if (completed && scheduledEnd > now + 200) return -1
        // A break segment is never recorded as focus/study time.
        val onBreak = isPomodoroBreak(c)
        // Completed: credit the full scheduled segment, anchored to its
        // end, however late this runs (phone off past 00 included).
        val end = if (completed && scheduledEnd > 0) scheduledEnd else now
        val actualMin = when {
            onBreak || start <= 0 || end <= start -> 0
            completed -> (((end - start) + 30000) / 60000).toInt()
                .coerceIn(0, planned.coerceAtLeast(0))
            else -> ((end - start) / 60000).toInt().coerceIn(0, planned.coerceAtLeast(0))
        }
        if (actualMin > 0) {
            val studyMode = getBool(c, "sessionStudy")
            val subject = ""
            addDaily(c, start, end, studyMode)
            addHistory(c, SessionRec(start, end, actualMin, if (studyMode) "Study" else "Focus", subject))
            if (studyMode && subject.isNotBlank()) addSubjectMinutes(c, subject, actualMin)
            if (studyMode) bumpStreak(c)
        }
        // commit(): a kill right after 00 must not resurrect the session
        // or lose the pending Congratulations minutes.
        p(c).edit().remove("sessionEndMs").remove("sessionStartMs")
            .putBoolean("sessionPaused", false).putLong("sessionPausedAt", 0)
            .putBoolean("pomoBreak", false).putBoolean("pomodoroBreak", false)
            .putBoolean("sessionFinishedPending", completed && !onBreak)
            .putInt("lastSessionFinishedMinutes", if (completed && !onBreak)
                if (getBool(c, "sessionPomodoro"))
                    getInt(c, "pomoFocus", actualMin).coerceIn(1, 240) *
                        getInt(c, "pomoCycles", 1).coerceIn(1, 12)
                else actualMin else 0)
            .putLong("lastSessionFinishedEndMs", if (completed) scheduledEnd else 0)
            .putLong("lastSessionFinishedAtMs", now).commit()
        cancelSessionAlarm(c)
        FocusService.stop(c); FloatingTimerService.sync(c)
        if (actualMin > 0 && getBool(c, "remindDone", true))
            Notify.show(c, 42, "Dive complete", "$actualMin min added. Well done!", high = true)
        return actualMin
    }

    // ---- Study stopwatch (Start / Pause / Save) ----
    // Wall-clock timestamps are the source of truth: a running study timer
    // keeps counting after leaving the app, process death or reboot, and
    // the elapsed time is rebuilt from the stored start on return.
    // Keys: studyTimerRunning, studyTimerStartedAtMs, studyTimerAccumulatedMs.
    fun studyTimerRunning(c: Context) = getBool(c, "studyTimerRunning") &&
        getLong(c, "studyTimerStartedAtMs") > 0
    fun studyTimerElapsedMs(c: Context, now: Long = System.currentTimeMillis()): Long {
        val acc = getLong(c, "studyTimerAccumulatedMs").coerceAtLeast(0)
        val started = getLong(c, "studyTimerStartedAtMs")
        return acc + if (getBool(c, "studyTimerRunning") && started > 0)
            (now - started).coerceAtLeast(0) else 0
    }
    fun startStudyTimer(c: Context, at: Long = System.currentTimeMillis()) {
        if (!studyTimerRunning(c)) {
            p(c).edit().putBoolean("studyTimerRunning", true)
                .putLong("studyTimerStartedAtMs", at)
                .putBoolean("studyFocusOn", true).commit()
        } else if (!studyFocusOn(c)) setStudyFocusOn(c, true)
        FloatingTimerService.sync(c)
    }
    fun pauseStudyTimer(c: Context, at: Long = System.currentTimeMillis()) {
        if (!getBool(c, "studyTimerRunning")) return
        p(c).edit().putBoolean("studyTimerRunning", false)
            .putLong("studyTimerStartedAtMs", 0)
            .putLong("studyTimerAccumulatedMs", studyTimerElapsedMs(c, at)).apply()
        FloatingTimerService.sync(c)
    }
    /**
     * Save whole study minutes (no subject). Save pauses the timer and
     * keeps the leftover seconds as the new accumulated time, so nothing
     * is lost and Start resumes from there. With [stop] (Exit) the timer
     * is fully cleared. Returns the minutes saved.
     */
    fun saveStudyTimer(c: Context, stop: Boolean = false,
                       at: Long = System.currentTimeMillis()): Int {
        val elapsed = studyTimerElapsedMs(c, at)
        val minutes = (elapsed / 60000).toInt()
        if (minutes >= 1) {
            addManual(c, at - minutes * 60000L, minutes, "")
            bumpStreak(c)
        }
        val e = p(c).edit().putBoolean("studyTimerRunning", false)
            .putLong("studyTimerStartedAtMs", 0)
        if (stop) e.putLong("studyTimerAccumulatedMs", 0)
            .putBoolean("studyFocusOn", false)
        else e.putLong("studyTimerAccumulatedMs", elapsed - minutes * 60000L)
        e.apply()
        FloatingTimerService.sync(c)
        return minutes
    }
    fun clearStudyTimer(c: Context) {
        p(c).edit().putBoolean("studyTimerRunning", false)
            .putLong("studyTimerStartedAtMs", 0)
            .putLong("studyTimerAccumulatedMs", 0).apply()
        FloatingTimerService.sync(c)
    }
    /** BlockOn itself is on screen: hide the floating timer there
     *  (the Study/Table face already shows it), show it over other
     *  apps such as a dictionary or PDF reader in the Bag. */
    // Counter, not a plain boolean: returning from Table to Main
    // resumes Main before Table pauses, so a boolean would end up
    // false and the pill would show over BlockOn itself.
    @Volatile private var ownCount = 0
    fun setOwnForeground(c: Context, own: Boolean) {
        ownCount = (ownCount + if (own) 1 else -1).coerceAtLeast(0)
        p(c).edit().putBoolean("ownForeground", ownCount > 0).apply()
        FloatingTimerService.sync(c)
    }
    /** Process restart: no BlockOn activity is resumed yet. */
    fun resetOwnForeground(c: Context) {
        ownCount = 0
        p(c).edit().putBoolean("ownForeground", false).apply()
    }
    fun ownForeground(c: Context) = getBool(c, "ownForeground")
    fun dayKey(ms: Long) = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ms))
    fun splitByDay(start: Long, end: Long): Map<String, Long> {
        val days = linkedMapOf<String, Long>(); var from = start
        while (from < end) {
            val mid = Calendar.getInstance().apply { timeInMillis = from; add(Calendar.DATE, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
            val to = minOf(mid, end); val k = dayKey(from); days[k] = (days[k] ?: 0) + (to - from); from = to
        }
        return days
    }
    fun addDaily(c: Context, start: Long, end: Long, studyMode: Boolean) {
        val pref = if (studyMode) study(c) else p(c); val prefix = if (studyMode) "daily_" else "focusDaily_"
        val e = pref.edit()
        splitByDay(start, end).forEach { (k, ms) ->
            val cur = pref.getString(prefix + k, null)
            val curMs = try { if (cur != null && cur.startsWith("{")) JSONObject(cur).optLong("total", 0) else (cur?.toLongOrNull() ?: 0) } catch (_: Exception) { 0 }
            e.putString(prefix + k, (curMs + ms).toString())
        }
        e.commit() // session-end credit must survive an immediate kill
    }
    fun dailyMs(c: Context, key: String, studyMode: Boolean): Long {
        val pref = if (studyMode) study(c) else p(c); val prefix = if (studyMode) "daily_" else "focusDaily_"
        val v = pref.getString(prefix + key, null) ?: return 0
        return try { if (v.startsWith("{")) { val o = JSONObject(v); if (o.has("total")) o.optLong("total") else o.keys().asSequence().sumOf { o.optLong(it) } } else v.toLongOrNull() ?: 0 } catch (_: Exception) { 0 }
    }
    fun addManual(c: Context, dateMs: Long, minutes: Int, subject: String) {
        addDaily(c, dateMs, dateMs + minutes * 60000L, true)
        addHistory(c, SessionRec(dateMs, dateMs + minutes * 60000L, minutes, "Study", subject, true))
        if (subject.isNotBlank()) addSubjectMinutes(c, subject, minutes)
    }
    fun history(c: Context): MutableList<SessionRec> {
        val out = mutableListOf<SessionRec>()
        try { val a = JSONArray(getStr(c, "historyJson", "[]"))
            for (i in 0 until a.length()) { val o = a.getJSONObject(i); out.add(SessionRec(o.optLong("s"), o.optLong("e"), o.optInt("m"), o.optString("t", "Focus"), o.optString("sub"), o.optBoolean("man"))) }
        } catch (_: Exception) {}
        return out
    }
    fun addHistory(c: Context, r: SessionRec) {
        val list = history(c); list.add(0, r)
        val a = JSONArray(); list.take(500).forEach { val o = JSONObject(); o.put("s", it.start); o.put("e", it.end); o.put("m", it.minutes); o.put("t", it.type); o.put("sub", it.subject); o.put("man", it.manual); a.put(o) }
        setStr(c, "historyJson", a.toString())
    }
    fun subjects(c: Context): MutableList<Pair<String, Int>> {
        val out = mutableListOf<Pair<String, Int>>()
        try { val a = JSONArray(getStr(c, "subjectsJson", "[]")); for (i in 0 until a.length()) { val o = a.getJSONObject(i); out.add(o.optString("name") to o.optInt("color", 0)) } } catch (_: Exception) {}
        return out
    }
    fun setSubjects(c: Context, list: List<Pair<String, Int>>) {
        val a = JSONArray(); list.forEach { val o = JSONObject(); o.put("name", it.first); o.put("color", it.second); a.put(o) }; setStr(c, "subjectsJson", a.toString())
    }
    fun subjectMinutes(c: Context): Map<String, Int> {
        val m = mutableMapOf<String, Int>()
        try { val o = JSONObject(getStr(c, "subjectMinJson", "{}")); o.keys().forEach { m[it] = o.getInt(it) } } catch (_: Exception) {}
        return m
    }
    fun addSubjectMinutes(c: Context, name: String, min: Int) {
        val m = subjectMinutes(c).toMutableMap(); m[name] = (m[name] ?: 0) + min
        val o = JSONObject(); m.forEach { o.put(it.key, it.value) }; setStr(c, "subjectMinJson", o.toString())
    }
    fun streak(c: Context): Int {
        var s = 0; val cal = Calendar.getInstance()
        if (dailyMs(c, dayKey(cal.timeInMillis), true) < 10 * 60000) cal.add(Calendar.DATE, -1)
        while (dailyMs(c, dayKey(cal.timeInMillis), true) >= 10 * 60000) { s++; cal.add(Calendar.DATE, -1); if (s > 3650) break }
        return s
    }
    fun bumpStreak(c: Context) { setInt(c, "streakCache", streak(c)) }
    fun totalStudyMs(c: Context): Long = study(c).all.keys.filter { it.startsWith("daily_") }.sumOf { dailyMs(c, it.removePrefix("daily_"), true) }
    // PIN
    fun hashPin(pin: String): String = MessageDigest.getInstance("SHA-256").digest(("blockon4:$pin").toByteArray()).joinToString("") { "%02x".format(it) }
    fun pinHash(c: Context) = getStr(c, "settingsPinHash")
    fun setPin(c: Context, pin: String) = setStr(c, "settingsPinHash", if (pin.isEmpty()) "" else hashPin(pin))
    fun checkPin(c: Context, pin: String) = pinHash(c).isNotEmpty() && pinHash(c) == hashPin(pin)
    fun resetAll(c: Context) {
        cancelSessionAlarm(c); FocusService.stop(c)
        p(c).edit().clear().apply(); study(c).edit().clear().apply()
    }
    fun exportJson(c: Context): String {
        val root = JSONObject(); root.put("app", "BlockOn"); root.put("version", 4)
        val o = JSONObject(); p(c).all.forEach { (k, v) -> if (k != "settingsPinHash") o.put(k, when (v) { is Set<*> -> JSONArray(v.toList()); else -> v }) }
        root.put("prefs", o)
        val s = JSONObject(); study(c).all.forEach { (k, v) -> s.put(k, v) }; root.put("study", s)
        return root.toString(2)
    }
    fun importJson(c: Context, text: String): Boolean {
        return try {
            val root = JSONObject(text); if (root.optString("app") != "BlockOn") return false
            val prefsObj = root.optJSONObject("prefs") ?: return false
            val studyObj = root.optJSONObject("study") ?: JSONObject()
            fun restore(pref: SharedPreferences, o: JSONObject) {
                val e = pref.edit(); o.keys().forEach { k ->
                    when (val v = o.get(k)) {
                        is Boolean -> e.putBoolean(k, v); is Int -> e.putInt(k, v); is Long -> e.putLong(k, v)
                        is Double -> if (v % 1.0 == 0.0) e.putLong(k, v.toLong()) else e.putFloat(k, v.toFloat())
                        is String -> e.putString(k, v)
                        is JSONArray -> { val set = mutableSetOf<String>(); for (i in 0 until v.length()) set.add(v.optString(i)); e.putStringSet(k, set) }
                    }
                }; e.commit()
            }
            // Full restore: clear first so deleted subjects/bag/routines don't linger.
            // PIN hash is never in the backup; keep this phone's PIN.
            val keepPin = pinHash(c)
            p(c).edit().clear().commit(); study(c).edit().clear().commit()
            restore(p(c), prefsObj); restore(study(c), studyObj)
            if (keepPin.isNotEmpty()) p(c).edit().putString("settingsPinHash", keepPin).commit()
            // Restored data obeys current rules and timestamps.
            p(c).edit().putBoolean("sessionStrict", true).putBoolean("sessionPaused", false)
                .putBoolean("sessionFinishedPending", false)
                .putBoolean("pomodoroBreak", p(c).getBoolean("pomoBreak", false)).apply()
            if (reconcileSession(c)) { FocusService.start(c); scheduleSessionEnd(c) }
            scheduleRoutines(c)
            true
        } catch (_: Exception) { false }
    }
}

object Apps {
    fun defaultPhone(c: Context): String? {
        // Cached: this is checked on the accessibility hot path.
        cachedDialer?.let { return it }
        val v = try { c.getSystemService(TelecomManager::class.java)?.defaultDialerPackage } catch (_: Exception) { null }
        cachedDialer = v; return v
    }
    fun defaultSms(c: Context): String? = try { Telephony.Sms.getDefaultSmsPackage(c) } catch (_: Exception) { null }
    fun label(c: Context, pkg: String): String = try { c.packageManager.getApplicationLabel(c.packageManager.getApplicationInfo(pkg, 0)).toString() } catch (_: Exception) { pkg }
    private val iconCache = mutableMapOf<String, Drawable?>()
    fun icon(c: Context, pkg: String): Drawable? = synchronized(iconCache) {
        // Cache strictly by package, but never hand out the shared
        // cached Drawable itself: AndroidView/ImageView can keep or
        // mutate drawable state, which made one app show another
        // app's icon in shifting lists. Each caller gets its own copy.
        if (pkg !in iconCache) iconCache[pkg] =
            try { c.packageManager.getApplicationIcon(pkg) } catch (_: Exception) { null }
        val cached = iconCache[pkg] ?: return@synchronized null
        try { cached.constantState?.newDrawable(c.resources)?.mutate() ?: cached }
        catch (_: Exception) { cached }
    }
    fun launchable(c: Context): List<AppInfo> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return c.packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName }.distinct().filter { it != c.packageName }
            .map { AppInfo(it, label(c, it)) }.sortedBy { it.label.lowercase() }
    }
    /** Last app moved to foreground (Usage access). Independent of the
     *  accessibility window list, which some OEMs return empty/rootless
     *  for the launcher — that hole let Home stay open during a lock. */
    fun foregroundByUsage(c: Context): String {
        return try {
            val usm = c.getSystemService(UsageStatsManager::class.java) ?: return ""
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(now - 4000, now)
            val e = UsageEvents.Event()
            var pkg = ""
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                if (e.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND ||
                    e.eventType == UsageEvents.Event.ACTIVITY_RESUMED) {
                    e.packageName?.let { if (it.isNotEmpty()) pkg = it }
                }
            }
            pkg
        } catch (_: Exception) { "" }
    }
    @Volatile private var usageCachePkg = ""
    @Volatile private var usageCacheAt = 0L
    @Volatile private var usageCacheMs = 0L
    fun usageTodayMs(c: Context, pkg: String): Long {
        val nowMs = System.currentTimeMillis()
        if (pkg == usageCachePkg && nowMs - usageCacheAt < 4000) return usageCacheMs
        val v = try {
            val usm = c.getSystemService(UsageStatsManager::class.java) ?: return 0
            val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, cal.timeInMillis, System.currentTimeMillis())
                .filter { it.packageName == pkg }.sumOf { it.totalTimeInForeground }
        } catch (_: Exception) { 0 }
        usageCachePkg = pkg; usageCacheAt = nowMs; usageCacheMs = v
        return v
    }
    // Cached package roles: accessibility events arrive far too often to
    // query PackageManager on every one. Known OEM packages are checked
    // first (no IPC at all); the queried sets only add whatever the
    // known lists miss, refreshed at most every few minutes. A failed /
    // empty query (package visibility) must not retry on every event.
    @Volatile private var roleCacheAt = 0L
    @Volatile private var launcherPkgs: Set<String> = emptySet()
    @Volatile private var keyboardPkgs: Set<String> = emptySet()
    @Volatile private var browserPkgs: Set<String> = emptySet()
    @Volatile private var cachedDialer: String? = null

    private fun refreshRoles(c: Context) {
        val now = System.currentTimeMillis()
        if (now - roleCacheAt < 300000) return
        synchronized(this) {
            if (now - roleCacheAt < 300000) return
            roleCacheAt = now
            try {
                val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                launcherPkgs = c.packageManager.queryIntentActivities(home, PackageManager.MATCH_ALL)
                    .map { it.activityInfo.packageName }.toSet()
            } catch (_: Exception) {}
            try {
                val imm = c.getSystemService(android.view.inputmethod.InputMethodManager::class.java)
                keyboardPkgs = imm?.enabledInputMethodList?.map { it.packageName }?.toSet() ?: emptySet()
            } catch (_: Exception) {}
            try {
                cachedDialer = c.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
            } catch (_: Exception) {}
            try {
                // Known browsers plus the user's default browser. Deliberately
                // NOT every https link handler: chat/social apps handle links
                // too, and treating them as browsers would block a blocked
                // site merely typed or mentioned in a message. An unlisted
                // browser is still caught by address-bar view-id heuristics.
                val view = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
                    .addCategory(Intent.CATEGORY_BROWSABLE)
                val def = c.packageManager.resolveActivity(view, PackageManager.MATCH_DEFAULT_ONLY)
                    ?.activityInfo?.packageName
                browserPkgs = knownBrowsers + listOfNotNull(def).filter { it !in nonBrowserHandlers }
            } catch (_: Exception) { browserPkgs = knownBrowsers }
        }
    }
    fun isLauncher(c: Context, pkg: String): Boolean {
        if (pkg in knownLaunchers) return true
        refreshRoles(c); return pkg in launcherPkgs
    }
    fun isKeyboard(c: Context, pkg: String): Boolean {
        if (pkg in knownKeyboards || pkg.contains("inputmethod") ||
            pkg.contains("honeyboard") || pkg.endsWith(".keyboard")) return true
        refreshRoles(c); return pkg in keyboardPkgs
    }
    fun isBrowser(c: Context, pkg: String): Boolean {
        if (pkg in knownBrowsers) return true
        refreshRoles(c); return pkg in browserPkgs
    }
    /**
     * Gallery / photo-picker / file-picker surfaces. During a strict
     * session these return to the session like any non-bag app (a bag
     * app's own internal picker keeps the bag package and stays usable);
     * outside a session pickers remain transient system UI.
     */
    fun isGalleryOrPicker(pkg: String): Boolean =
        pkg in galleryPkgs || pkg.contains("gallery") ||
            pkg.endsWith(".photos") || pkg.contains("photopicker")
    private val galleryPkgs = setOf(
        "com.google.android.apps.photos", "com.google.android.apps.photosgo",
        "com.android.gallery3d", "com.android.gallery", "com.sec.android.gallery3d",
        "com.samsung.android.gallery", "com.miui.gallery", "com.coloros.gallery3d",
        "com.oneplus.gallery", "com.oppo.gallery3d", "com.vivo.gallery",
        "com.heytap.gallery", "com.transsion.gallery", "com.motorola.gallery",
        "com.sonymobile.album", "com.lge.gallery", "com.asus.gallery",
        "com.huawei.photos", "com.hihonor.photos", "org.lineageos.glimpse",
        "com.google.android.photopicker", "com.android.photopicker",
        "com.android.documentsui", "com.google.android.documentsui",
        "com.google.android.providers.media.module", "com.android.providers.media.module"
    )
    private val knownLaunchers = setOf(
        "com.google.android.apps.nexuslauncher", "com.android.launcher3",
        "com.android.launcher", "com.sec.android.app.launcher",
        "com.samsung.android.app.launcher", "com.miui.home",
        "com.huawei.android.launcher", "com.oneplus.launcher",
        "com.oppo.launcher", "com.coloros.launcher", "com.heytap.launcher",
        "com.vivo.launcher", "com.iqoo.launcher", "com.transsion.hilauncher",
        "com.transsion.XOSLauncher", "com.microsoft.launcher",
        "com.teslacoilsw.launcher", "org.lineageos.trebuchet",
        "com.motorola.launcher3", "com.sonymobile.home", "com.lge.launcher3",
        "com.asus.launcher", "com.nothing.launcher", "com.zte.mifavor.launcher",
        "com.android.quickstep", "com.google.android.apps.launcher"
    )
    private val knownKeyboards = setOf(
        "com.google.android.inputmethod.latin", "com.samsung.android.honeyboard",
        "com.touchtype.swiftkey", "com.baidu.input", "com.sohu.inputmethod.sogou",
        "com.iflytek.inputmethod", "org.futo.inputmethod.latin",
        "com.helium314.keyboard", "com.menny.android.anysoftkeyboard",
        "com.miui.inputmethod", "com.coloros.inputmethod", "com.vivo.inputmethod"
    )
    private val nonBrowserHandlers = setOf(
        "com.google.android.youtube", "com.instagram.android", "com.facebook.katana",
        "com.facebook.lite", "com.twitter.android", "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill", "com.whatsapp", "org.telegram.messenger",
        "com.snapchat.android", "com.pinterest", "com.linkedin.android",
        "com.google.android.apps.maps", "com.spotify.music", "com.netflix.mediaclient"
    )
    private val knownBrowsers = setOf(
        "com.android.chrome", "com.chrome.beta", "com.chrome.dev", "com.chrome.canary",
        "com.google.android.apps.chrome", "com.android.browser",
        "org.mozilla.firefox", "org.mozilla.firefox_beta", "org.mozilla.fenix",
        "org.mozilla.focus", "org.mozilla.klar", "org.mozilla.rocket",
        "com.microsoft.emmx", "com.opera.browser", "com.opera.mini.native",
        "com.opera.touch", "com.opera.gx", "com.brave.browser",
        "com.brave.browser_beta", "com.brave.browser_nightly",
        "com.sec.android.app.sbrowser", "com.sec.android.app.sbrowser.beta",
        "com.duckduckgo.mobile.android", "com.vivaldi.browser",
        "com.kiwibrowser.browser", "com.yandex.browser", "com.UCMobile.intl",
        "com.uc.browser.en", "mobi.mgeek.TunnyBrowser", "com.dolphin.browser",
        "com.cloudmosa.puffinFree", "com.ecosia.android", "com.startpage.app",
        "org.torproject.torbrowser", "org.cromite.cromite", "org.bromite.bromite",
        "org.waterfox.android.release", "io.github.forkmaintainers.iceraven",
        "org.mozilla.fennec_fdroid", "us.spotco.fennec_dos", "mark.via.gp",
        "com.mycompany.app.soulbrowser", "com.alohabrowser.alohalite",
        "com.transsion.phoenix", "com.huawei.browser", "com.mi.globalbrowser",
        "com.xiaomi.browser", "com.heytap.browser", "com.coloros.browser",
        "com.vivo.browser", "com.samsung.android.app.sbrowseredge",
        "com.qwant.liberty", "com.naver.whale", "jp.hazuki.yuzubrowser",
        "com.bytedance.webview", "org.chromium.webview_shell"
    )
    private val safePkgs = setOf(
        "android", "com.android.systemui", "com.android.incallui",
        "com.android.server.telecom", "com.android.phone", "com.android.dialer",
        "com.google.android.dialer", "com.samsung.android.dialer",
        "com.android.settings", "com.google.android.settings",
        "com.samsung.android.settings", "com.miui.securitycenter",
        "com.google.android.permissioncontroller", "com.android.permissioncontroller",
        "com.google.android.packageinstaller", "com.android.packageinstaller",
        "com.android.documentsui", "com.google.android.documentsui",
        "com.google.android.photopicker", "com.android.photopicker",
        "com.google.android.providers.media.module", "com.android.providers.media.module",
        "com.android.externalstorage", "com.android.providers.downloads.ui",
        "com.android.printspooler", "com.android.bluetooth", "com.android.nfc",
        "com.android.captiveportallogin", "com.android.vpndialogs",
        "com.android.emergency", "com.google.android.apps.safetyhub",
        "com.android.setupwizard", "com.google.android.setupwizard",
        "com.android.shell", "com.google.android.credentialmanager",
        "com.android.credentialmanager", "com.google.android.gms",
        "com.google.android.gsf", "com.android.keyguard",
        "com.samsung.android.incallui", "com.google.android.apps.dialer",
        "com.android.telecom", "com.samsung.android.telecom",
        "com.android.mms.service", "com.google.android.apps.restore"
    )
    /**
     * Never blocked: BlockOn itself, calls/dialer, notification shade and
     * system UI, keyboards, Settings, permission dialogs and file/photo
     * pickers. The launcher is handled separately (session return).
     */
    fun isSystemSafe(c: Context, pkg: String): Boolean {
        if (pkg == c.packageName || pkg in safePkgs) return true
        if (pkg.startsWith("com.android.systemui")) return true
        if (pkg == defaultPhone(c)) return true
        if (isKeyboard(c, pkg)) return true
        return false
    }
    /**
     * The only system surfaces allowed over a strict session besides the
     * bag, the dialer/call screen, the keyboard and the shade: consent
     * dialogs a bag app may need (permission, credential, keyguard).
     * Settings, Gallery, pickers and installers are NOT in this set, so
     * a strict session returns from them like from any other app.
     */
    fun isSessionTransientSafe(pkg: String): Boolean = pkg in sessionTransientPkgs
    // Hard lock: permission/credential/bluetooth/VPN dialogs are NOT
    // exempt — they are routes to switching BlockOn off. Only the
    // keyguard and emergency surfaces stay usable.
    private val sessionTransientPkgs = setOf(
        "com.android.keyguard", "com.android.emergency",
        "com.google.android.apps.safetyhub"
    )
}

object Perms {
    fun accessibility(c: Context): Boolean {
        val enabled = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabled.split(":").any { it.contains(c.packageName) }
    }
    fun usage(c: Context): Boolean {
        return try {
            val appOps = c.getSystemService(AppOpsManager::class.java) ?: return false
            val mode = if (Build.VERSION.SDK_INT >= 29) appOps.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), c.packageName)
            else @Suppress("DEPRECATION") appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), c.packageName)
            mode == AppOpsManager.MODE_ALLOWED
        } catch (_: Exception) { false }
    }
    fun overlay(c: Context) = Settings.canDrawOverlays(c)
    fun notifications(c: Context): Boolean {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return false
        return nm.areNotificationsEnabled()
    }
    fun alarms(c: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        val am = c.getSystemService(AlarmManager::class.java) ?: return false
        return am.canScheduleExactAlarms()
    }
    fun battery(c: Context): Boolean {
        val pm = c.getSystemService(android.os.PowerManager::class.java) ?: return false
        return pm.isIgnoringBatteryOptimizations(c.packageName)
    }
    /** Device Admin on = BlockOn cannot be uninstalled until it is
     *  switched off in Settings (which the lock guard blocks mid-focus). */
    fun deviceAdmin(c: Context): Boolean = try {
        val dpm = c.getSystemService(android.app.admin.DevicePolicyManager::class.java)
        dpm?.isAdminActive(android.content.ComponentName(c, BlockOnDeviceAdminReceiver::class.java)) == true
    } catch (_: Exception) { false }
    fun all(c: Context) = listOf(accessibility(c), usage(c), overlay(c), notifications(c), alarms(c), battery(c))
    fun count(c: Context) = all(c).count { it }
}

object Notify {
    fun channel(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel("blockon") == null)
            nm.createNotificationChannel(NotificationChannel("blockon", "BlockOn", NotificationManager.IMPORTANCE_DEFAULT))
        if (nm.getNotificationChannel("blockon_alerts") == null)
            nm.createNotificationChannel(NotificationChannel("blockon_alerts", "BlockOn break and finish alerts", NotificationManager.IMPORTANCE_HIGH))
    }
    fun show(c: Context, id: Int, title: String, text: String, high: Boolean = false) {
        channel(c)
        val pi = PendingIntent.getActivity(c, id, Intent(c, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, if (high) "blockon_alerts" else "blockon")
            .setSmallIcon(R.drawable.ic_stat_blockon).setColor(Ocean.Orange.toArgb())
            .setContentTitle(title).setContentText(text).setContentIntent(pi).setAutoCancel(true)
            .setPriority(if (high) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(if (high) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS)
            .build()
        try { c.getSystemService(NotificationManager::class.java)?.notify(id, n) } catch (_: Exception) {}
    }
    fun floatingNotification(c: Context, text: String): Notification {
        channel(c)
        val pi = PendingIntent.getActivity(c, 8, Intent(c, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(c, "blockon").setSmallIcon(R.drawable.ic_stat_blockon).setColor(Ocean.Orange.toArgb())
            .setContentTitle("Study timer").setContentText(text).setContentIntent(pi).setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW).build()
    }
    fun sessionNotification(c: Context, text: String): Notification {
        channel(c)
        val pi = PendingIntent.getActivity(c, 7, Intent(c, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(c, "blockon").setSmallIcon(R.drawable.ic_stat_blockon).setColor(Ocean.Orange.toArgb()).setColor(Ocean.Orange.toArgb())
            .setContentTitle("BlockOn dive").setContentText(text).setContentIntent(pi).setOngoing(true).build()
    }
}

fun fmtMin(min: Int): String = when {
    min < 60 -> "$min min"
    min % 60 == 0 -> "${min / 60}h"
    else -> "${min / 60}h ${min % 60}m"
}
fun fmtMs(ms: Long): String = fmtMin((ms / 60000).toInt())
fun clock(ms: Long): String = SimpleDateFormat("h:mm a", Locale.US).format(Date(ms))
