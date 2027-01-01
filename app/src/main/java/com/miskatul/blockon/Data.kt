package com.miskatul.blockon

import android.app.*
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.*
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.telecom.TelecomManager
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import com.miskatul.blockon.ui.Ocean
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.*

data class AppInfo(val pkg: String, val label: String)
data class ScreenApp(val pkg: String, val label: String, val ms: Long)
/**
 * [sleep] is the explicit Sleep toggle: true = Sleep routine (no Bag,
 * no Home), false = explicitly not Sleep, null = never toggled (legacy
 * routines fall back to the old name check, and the UI's
 * "sleepRoutineIds"/"nonSleepRoutineIds" sets win over all of these —
 * see [Prefs.isSleepRoutine]). Default null keeps every existing
 * positional constructor call compiling unchanged.
 */
data class Routine(val id: Long, val name: String, val startMin: Int, val endMin: Int, val days: Set<Int>, val on: Boolean, val apps: Set<String>, val sleep: Boolean? = null)
data class SessionRec(val start: Long, val end: Long, val minutes: Int, val type: String, val subject: String, val manual: Boolean = false)

/**
 * Pure, unit-testable logic (no Android calls): session/Pomodoro caps,
 * routine ranges, exam-day counting, site matching, day splitting.
 * UI and engine both delegate here so they can never disagree again
 * (audit #1 picker vs cap, #11 cycles, #13 overlap, #19 exam days).
 */
object BlockOnLogic {
    /** One session cap everywhere: picker, dial, engine, confirm text. */
    const val SESSION_MAX_MINUTES = 240
    /** One Pomodoro cycle cap everywhere: UI, engine, congrats credit. */
    const val POMODORO_MAX_CYCLES = 12
    fun clampSessionMinutes(minutes: Int): Int = minutes.coerceIn(1, SESSION_MAX_MINUTES)
    fun clampPomodoroCycles(cycles: Int): Int = cycles.coerceIn(1, POMODORO_MAX_CYCLES)

    /** Half-open [start, end) minute ranges; end <= start wraps past
     *  midnight; start == end is empty and never overlaps/activates. */
    fun rangesOverlap(a1: Int, a2: Int, b1: Int, b2: Int): Boolean {
        fun norm(s: Int, e: Int): List<IntRange> = when {
            s == e -> emptyList()
            s < e -> listOf(s until e)
            else -> listOf(s until 1440, 0 until e)
        }
        return norm(a1, a2).any { x -> norm(b1, b2).any { y ->
            x.first <= y.last && y.first <= x.last } }
    }

    /** Is a routine active at [mins] (minute of day) on weekday [dow]
     *  (1 = Sunday .. 7 = Saturday, Calendar.DAY_OF_WEEK)? Overnight
     *  routines belong to the day they started. */
    fun routineActiveAt(startMin: Int, endMin: Int, days: Set<Int>, dow: Int, mins: Int): Boolean {
        if (startMin == endMin || days.isEmpty()) return false
        val prevDow = if (dow == 1) 7 else dow - 1
        return if (startMin < endMin) dow in days && mins in startMin until endMin
        else (dow in days && mins >= startMin) || (prevDow in days && mins < endMin)
    }

    /** Calendar days from [nowMs]'s date to [examMs]'s date (the one
     *  shared exam countdown: header pill, Settings and exam sheet). */
    fun examDaysLeft(examMs: Long, nowMs: Long): Int {
        fun dayStart(v: Long) = Calendar.getInstance().apply {
            timeInMillis = v; set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        // Round, not truncate: DST makes some calendar days 23/25h.
        return Math.round((dayStart(examMs) - dayStart(nowMs)) / 86400000.0).toInt()
    }

    fun normalizeSite(s: String): String {
        var h = s.trim().lowercase()
        h = h.substringAfter("://", h).substringAfterLast("@")
        h = h.substringBefore("/").substringBefore("?").substringBefore("#")
        h = h.substringBefore(":").trimEnd('.')
        return h.removePrefix("*.").removePrefix("www.").removePrefix("m.")
    }
    /** Exact host or any subdomain of a listed site. */
    fun siteMatches(host: String, site: String): Boolean {
        val h = normalizeSite(host); val s = normalizeSite(site)
        return h.contains(".") && s.contains(".") && (h == s || h.endsWith(".$s"))
    }

    /** Legacy Sleep-by-name check, kept only as migration fallback for
     *  routines that were never explicitly toggled. Whole-word tokens
     *  only, so "Sleepless" no longer counts. */
    fun legacySleepName(name: String): Boolean {
        val tokens = name.lowercase().split(Regex("[^\\p{L}]+")).filter { it.isNotEmpty() }
        return tokens.any { it == "sleep" || it == "night" || it == "ঘুম" || it == "রাত" }
    }
}

object Prefs {
    const val DONATION = "01788576615"
    const val SESSION_MAX_MINUTES = BlockOnLogic.SESSION_MAX_MINUTES
    const val POMODORO_MAX_CYCLES = BlockOnLogic.POMODORO_MAX_CYCLES
    fun clampSessionMinutes(minutes: Int) = BlockOnLogic.clampSessionMinutes(minutes)
    fun clampPomodoroCycles(cycles: Int) = BlockOnLogic.clampPomodoroCycles(cycles)
    /** The one Pomodoro cycle count the engine, UI and congrats share. */
    fun pomodoroCycles(c: Context) = clampPomodoroCycles(getInt(c, "pomoCycles", 4))
    fun p(c: Context) = c.getSharedPreferences("blockon", Context.MODE_PRIVATE)
    fun study(c: Context) = c.getSharedPreferences("blockon_study", Context.MODE_PRIVATE)
    // Type-safe reads: a crafted backup or an old version writing the
    // wrong type under a key must return the default, never crash the
    // accessibility service with ClassCastException (audit #7).
    private fun rawBool(c: Context, k: String, d: Boolean): Boolean =
        try { p(c).getBoolean(k, d) } catch (_: Exception) { d }
    fun getBool(c: Context, k: String, d: Boolean = false): Boolean = when (k) {
        // Sessions are always strict and cannot be paused, whatever older
        // versions stored under these keys. Keys are kept for compatibility.
        "sessionStrict", "diveStrict", "studyStrict" -> true
        "sessionPaused" -> false
        "pomodoroBreak", "pomoBreak" ->
            rawBool(c, "pomodoroBreak", false) || rawBool(c, "pomoBreak", false)
        else -> rawBool(c, k, d)
    }
    fun isPomodoroBreak(c: Context) = getBool(c, "pomodoroBreak")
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
    fun getInt(c: Context, k: String, d: Int = 0): Int = try {
        p(c).getInt(k, d)
    } catch (_: ClassCastException) {
        // Stored as Long/Float by an old version or crafted backup.
        try { p(c).getLong(k, d.toLong())
            .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt() }
        catch (_: Exception) { d }
    } catch (_: Exception) { d }
    fun setInt(c: Context, k: String, v: Int) = p(c).edit().putInt(k, v).apply()
    fun getLong(c: Context, k: String, d: Long = 0): Long = try {
        p(c).getLong(k, d)
    } catch (_: ClassCastException) {
        try { p(c).getInt(k, d.coerceIn(
            Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt()).toLong() }
        catch (_: Exception) { d }
    } catch (_: Exception) { d }
    fun setLong(c: Context, k: String, v: Long) = p(c).edit().putLong(k, v).apply()
    fun getStr(c: Context, k: String, d: String = ""): String =
        try { p(c).getString(k, d) ?: d } catch (_: Exception) { d }
    fun setStr(c: Context, k: String, v: String) = p(c).edit().putString(k, v).apply()
    fun getSet(c: Context, k: String): MutableSet<String> = try {
        (p(c).getStringSet(k, emptySet()) ?: emptySet()).toMutableSet()
    } catch (_: Exception) { mutableSetOf() }
    fun setSet(c: Context, k: String, v: Collection<String>) = p(c).edit().putStringSet(k, v.toSet()).apply()

    /**
     * Corrupt JSON is quarantined, never silently erased (audit #44):
     * the raw value is copied once to "<key>.corrupt" for recovery and
     * the original key is left untouched until the user saves new data.
     */
    fun quarantine(c: Context, k: String, raw: String) {
        if (raw.isEmpty() || raw == "[]" || raw == "{}") return
        try {
            if (getStr(c, "$k.corrupt") != raw)
                p(c).edit().putString("$k.corrupt", raw).apply()
        } catch (_: Exception) {}
    }

    // ---- Edit locks (audit #6): while a focus/study session or ANY
    // routine is running, the Bag, routines, Reset and Import are
    // locked, so a blocked app cannot be added to the Bag and the
    // routine cannot be deleted from Settings mid-lock. ----
    fun anyRoutineActive(c: Context): Boolean = routinesActiveNow(c).isNotEmpty()
    fun editLocked(c: Context): Boolean =
        sessionBlockingNow(c) || studyFocusBlocking(c) || anyRoutineActive(c) ||
            taskLockActive(c) || showerLockActive(c) || urgeLockActive(c)

    // ---- Short home locks (Task 30s / Shower / 10s pause guard) ----
    // Persisted end timestamps are the source of truth, so the
    // accessibility service, the FocusService backup guard and a
    // recreated activity all enforce the same remaining time and
    // auto-release at the same instant. Live state: never in backup.
    fun taskLockUntilMs(c: Context) = getLong(c, "taskLockUntilMs")
    fun taskLockFiredAtMs(c: Context) = getLong(c, "taskLockFiredAtMs")
    fun taskLockActive(c: Context) =
        taskLockUntilMs(c) > System.currentTimeMillis()
    /** Lock-on task: focus holds until Done / Snooze / Skip —
     *  no countdown release. [untilMs] is only a far safety cap
     *  (12h) so a dead phone state can never trap forever. */
    fun setTaskLock(c: Context, taskId: String, dateKey: String, untilMs: Long,
                    firedAtMs: Long = System.currentTimeMillis()) {
        p(c).edit().putString("taskLockTaskId", taskId)
            .putString("taskLockDateKey", dateKey)
            .putLong("taskLockFiredAtMs", firedAtMs)
            .putLong("taskLockUntilMs", untilMs).commit()
    }
    fun clearTaskLock(c: Context) {
        p(c).edit().remove("taskLockTaskId").remove("taskLockDateKey")
            .remove("taskLockFiredAtMs")
            .putLong("taskLockUntilMs", 0).commit()
    }
    fun showerLockActive(c: Context) =
        getLong(c, "pinShowerUntilMs") > System.currentTimeMillis()
    // Habit urge lock: 5 calm minutes, same enforcement as shower.
    fun urgeLockUntilMs(c: Context) = getLong(c, "urgeLockUntilMs")
    fun urgeLockActive(c: Context) =
        urgeLockUntilMs(c) > System.currentTimeMillis()
    fun urgeLockHabitId(c: Context) = getStr(c, "urgeLockHabitId")
    fun setUrgeLock(c: Context, habitId: String, untilMs: Long) {
        p(c).edit().putString("urgeLockHabitId", habitId)
            .putLong("urgeLockUntilMs", untilMs).commit()
    }
    fun clearUrgeLock(c: Context) {
        p(c).edit().remove("urgeLockHabitId")
            .putLong("urgeLockUntilMs", 0).commit()
    }
    fun pauseGuardPkg(c: Context): String =
        if (getLong(c, "pauseGuardUntilMs") > System.currentTimeMillis())
            getStr(c, "pauseGuardPkg") else ""
    fun pauseGuardUntilMs(c: Context) = getLong(c, "pauseGuardUntilMs")
    fun setPauseGuard(c: Context, pkg: String, untilMs: Long) {
        p(c).edit().putString("pauseGuardPkg", pkg)
            .putLong("pauseGuardUntilMs", untilMs).commit()
    }
    fun clearPauseGuard(c: Context) {
        p(c).edit().remove("pauseGuardPkg")
            .putLong("pauseGuardUntilMs", 0).commit()
    }
    fun bagEditLocked(c: Context): Boolean = editLocked(c)
    fun settingsLocked(c: Context): Boolean = editLocked(c)
    /** Save the Bag (max 4). Returns false, changing nothing, while locked.
     *  Order is stored explicitly ("bagAppsOrdered", one package per
     *  line): a StringSet has no order, so the bag used to shuffle
     *  across restarts. The set is kept for older versions/backups. */
    fun setBag(c: Context, apps: Collection<String>): Boolean {
        if (bagEditLocked(c)) return false
        val next = apps.filter { it.isNotBlank() && it != c.packageName }
            .distinct().take(4)
        val ok = p(c).edit().putStringSet("bagApps", next.toSet())
            .putString("bagAppsOrdered", next.joinToString("\n")).commit()
        if (ok) synchronized(this) { bagCacheRaw = null }
        return ok
    }

    // Hot-path caches: the accessibility service calls these on (nearly)
    // every event. Re-parsing JSON / re-mapping sets each time flooded
    // EMUI with work and delayed the actual block. Keyed by raw value,
    // so any edit is picked up on the next call.
    @Volatile private var bagCacheRaw: String? = null
    @Volatile private var bagCache: List<String> = emptyList()
    /** Bag apps in saved order (stable across restarts). Ordered
     *  storage wins; set members missing from it (old backup) are
     *  appended, stale ordered entries dropped. */
    fun bag(c: Context): MutableSet<String> {
        val ordered = getStr(c, "bagAppsOrdered")
        val raw = getSet(c, "bagApps")
        val key = ordered + "|" + raw.sorted().joinToString(",")
        if (key != bagCacheRaw) synchronized(this) {
            if (key != bagCacheRaw) {
                bagCacheRaw = key
                val fromOrdered = ordered.split("\n")
                    .filter { it.isNotBlank() && it in raw }.distinct()
                bagCache = (fromOrdered + raw.filter { it !in fromOrdered })
                    .take(4)
            }
        }
        return LinkedHashSet(bagCache)
    }
    @Volatile private var sitesCacheRaw: Set<String>? = null
    @Volatile private var sitesCache: List<String> = emptyList()
    fun websites(c: Context): List<String> {
        val raw = getSet(c, "websites")
        if (raw != sitesCacheRaw) synchronized(this) {
            if (raw != sitesCacheRaw) {
                sitesCacheRaw = raw
                sitesCache = raw.map { normalizeSite(it) }
                    .filter { it.contains(".") }.distinct().sorted()
            }
        }
        return sitesCache
    }
    fun normalizeSite(s: String): String = BlockOnLogic.normalizeSite(s)
    fun siteBlocked(c: Context, host: String): Boolean =
        websites(c).any { BlockOnLogic.siteMatches(host, it) }
    private fun parseIntMap(c: Context, k: String, maxV: Int): Map<String, Int> {
        val raw = getStr(c, k, "{}")
        val m = mutableMapOf<String, Int>()
        try {
            val o = JSONObject(raw)
            o.keys().forEach { key ->
                val v = o.opt(key)
                val n = when (v) {
                    is Number -> v.toInt()
                    is String -> v.toIntOrNull()
                    else -> null
                }
                if (n != null && key.isNotBlank()) m[key] = n.coerceIn(0, maxV)
            }
        } catch (_: Exception) { quarantine(c, k, raw) }
        return m
    }
    @Volatile private var limitsCacheRaw: String? = null
    @Volatile private var limitsCache: Map<String, Int> = emptyMap()
    fun limits(c: Context): MutableMap<String, Int> {
        val raw = getStr(c, "limitsJson", "{}")
        if (raw != limitsCacheRaw) synchronized(this) {
            if (raw != limitsCacheRaw) {
                limitsCacheRaw = raw; limitsCache = parseIntMap(c, "limitsJson", 1440)
            }
        }
        return limitsCache.toMutableMap()
    }
    fun setLimits(c: Context, m: Map<String, Int>) {
        val o = JSONObject()
        m.forEach { if (it.key.isNotBlank()) o.put(it.key, it.value.coerceIn(0, 1440)) }
        setStr(c, "limitsJson", o.toString())
    }
    @Volatile private var openLimitsCacheRaw: String? = null
    @Volatile private var openLimitsCache: Map<String, Int> = emptyMap()
    fun openLimits(c: Context): MutableMap<String, Int> {
        val raw = getStr(c, "openLimitsJson", "{}")
        if (raw != openLimitsCacheRaw) synchronized(this) {
            if (raw != openLimitsCacheRaw) {
                openLimitsCacheRaw = raw
                openLimitsCache = parseIntMap(c, "openLimitsJson", 10000)
            }
        }
        return openLimitsCache.toMutableMap()
    }
    fun setOpenLimits(c: Context, m: Map<String, Int>) {
        val o = JSONObject()
        m.forEach { if (it.key.isNotBlank()) o.put(it.key, it.value.coerceIn(0, 10000)) }
        setStr(c, "openLimitsJson", o.toString())
    }
    fun opensToday(c: Context, pkg: String): Int {
        val key = "opens_" + dayKey(System.currentTimeMillis())
        return try { JSONObject(getStr(c, key, "{}")).optInt(pkg, 0).coerceAtLeast(0) }
        catch (_: Exception) { 0 }
    }
    @Synchronized fun countOpen(c: Context, pkg: String) {
        val key = "opens_" + dayKey(System.currentTimeMillis())
        val o = try { JSONObject(getStr(c, key, "{}")) } catch (_: Exception) { JSONObject() }
        o.put(pkg, o.optInt(pkg, 0).coerceAtLeast(0) + 1); setStr(c, key, o.toString())
    }
    @Volatile private var routinesCacheRaw: String? = null
    @Volatile private var routinesCache: List<Routine> = emptyList()
    fun routines(c: Context): MutableList<Routine> {
        val raw = getStr(c, "routinesJson", "[]")
        if (raw == routinesCacheRaw) return routinesCache.toMutableList()
        val out = mutableListOf<Routine>()
        try {
            val a = JSONArray(raw)
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                val days = mutableSetOf<Int>()
                val da = o.optJSONArray("days") ?: JSONArray()
                for (j in 0 until da.length()) {
                    val d = da.optInt(j, 0); if (d in 1..7) days.add(d)
                }
                val apps = mutableSetOf<String>()
                val aa = o.optJSONArray("apps") ?: JSONArray()
                for (j in 0 until aa.length()) {
                    val pkg = aa.optString(j); if (pkg.isNotBlank()) apps.add(pkg)
                }
                out.add(Routine(
                    o.optLong("id", i.toLong()),
                    o.optString("name", "Routine").ifBlank { "Routine" },
                    o.optInt("start", 0).coerceIn(0, 1439),
                    o.optInt("end", 0).coerceIn(0, 1439),
                    days, o.optBoolean("on", true), apps,
                    // Explicit Sleep toggle; absent = legacy (name check).
                    if (o.has("sleep")) o.optBoolean("sleep") else null))
            }
        } catch (_: Exception) { quarantine(c, "routinesJson", raw) }
        synchronized(this) { routinesCacheRaw = raw; routinesCache = out.toList() }
        return out
    }
    /**
     * Save routines. Returns false, changing nothing, if the edit would
     * remove, switch off or change a routine that is running right now
     * (audit #6: no deleting/editing a live routine to escape it).
     * Adding a new routine while another runs is allowed.
     */
    fun setRoutines(c: Context, list: List<Routine>): Boolean {
        val active = routinesActiveNow(c)
        if (active.isNotEmpty()) {
            val byId = list.associateBy { it.id }
            val escapes = active.any { cur ->
                val next = byId[cur.id]
                next == null || !next.on || next.startMin != cur.startMin ||
                    next.endMin != cur.endMin || next.days != cur.days ||
                    next.apps != cur.apps || next.name != cur.name ||
                    (next.sleep != null && next.sleep != cur.sleep)
            }
            if (escapes) return false
        }
        val a = JSONArray()
        list.take(64).forEach { r ->
            val o = JSONObject()
            o.put("id", r.id); o.put("name", r.name.take(80))
            o.put("start", r.startMin.coerceIn(0, 1439))
            o.put("end", r.endMin.coerceIn(0, 1439)); o.put("on", r.on)
            o.put("days", JSONArray(r.days.filter { it in 1..7 }.sorted()))
            o.put("apps", JSONArray(r.apps.filter { it.isNotBlank() }.toList()))
            r.sleep?.let { o.put("sleep", it) }
            a.put(o)
        }
        setStr(c, "routinesJson", a.toString()); scheduleRoutines(c)
        return true
    }
    /** Half-open routine-range overlap (audit #13); usable by UI too. */
    fun rangesOverlap(a1: Int, a2: Int, b1: Int, b2: Int): Boolean =
        BlockOnLogic.rangesOverlap(a1, a2, b1, b2)
    /**
     * ALL routines active at [atMs] (audit #13: overlapping routines
     * are all enforced, not just the first). Sleep routines first, so
     * display code shows the strictest one.
     */
    fun routinesActiveNow(c: Context, atMs: Long = System.currentTimeMillis()): List<Routine> {
        val cal = Calendar.getInstance().apply { timeInMillis = atMs }
        val dow = cal.get(Calendar.DAY_OF_WEEK) // 1 Sun
        val mins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return routines(c)
            .filter { it.on && BlockOnLogic.routineActiveAt(it.startMin, it.endMin, it.days, dow, mins) }
            .sortedByDescending { isSleepRoutine(c, it) }
    }
    fun routineActiveNow(c: Context): Routine? = routinesActiveNow(c).firstOrNull()
    /** Does any active routine block [pkg]? Empty app scope = all apps.
     *  Bag apps are exempt except in Sleep (handled by callers). */
    fun routineBlocking(c: Context, pkg: String): Routine? =
        routinesActiveNow(c).firstOrNull { it.apps.isEmpty() || pkg in it.apps }

    /**
     * Sleep check without Context: explicit toggle on the routine,
     * else the legacy name check (migration only, audit #29).
     */
    fun isSleepRoutine(r: Routine): Boolean =
        r.sleep ?: BlockOnLogic.legacySleepName(r.name)
    /**
     * Sleep check with Context (the one blocking must use): the UI's
     * explicit toggle sets win, then the routine's own flag, then the
     * legacy name check for routines never toggled. "Night study"
     * toggled off stays off; "Bedtime" toggled on is Sleep.
     */
    fun isSleepRoutine(c: Context, r: Routine): Boolean = when {
        r.id.toString() in getSet(c, "sleepRoutineIds") -> true
        r.id.toString() in getSet(c, "nonSleepRoutineIds") -> false
        else -> isSleepRoutine(r)
    }
    fun sleepRoutineActiveNow(c: Context): Routine? =
        routinesActiveNow(c).firstOrNull { isSleepRoutine(c, it) }
    /** Sleep lock in force: Sleeping routine active and neither the
     *  Sleeping key nor the weekly all-free key is running. */
    fun sleepLocked(c: Context): Boolean =
        sleepRoutineActiveNow(c) != null && !sleepEmergencyUnlocked(c) &&
            !dailyEmergencyUnlocked(c)

    // Emergency keys (final, 2026-12-30):
    //  - Weekly key: 1 per week, 15 minutes, apps free — Home and
    //    every app open; uninstalling BlockOn stays blocked.
    //  - Sleeping key: 2 per week (Mon-Sun), 30 minutes each. Apps open,
    //    but Reels/Shorts block and Website block STAY ON.
    private fun emergencyWeekKey(): String {
        val cal = Calendar.getInstance()
        val dow = cal.get(Calendar.DAY_OF_WEEK) // 1 Sun .. 7 Sat
        val back = if (dow == 1) 6 else dow - 2 // days since Monday
        cal.add(Calendar.DATE, -back)
        return dayKey(cal.timeInMillis)
    }
    /** Emergency keys left this week: 2/week total (user final). */
    fun emergencyKeysLeft(c: Context): Int {
        val wk = emergencyWeekKey()
        val used = if (getStr(c, "emergencyWeek") == wk)
            getInt(c, "emergencyWeekUsed") else 0
        return (2 - used).coerceIn(0, 2)
    }
    // Bag launch token (user design): Bag apps open ONLY from the
    // block/focus page, never from Home. Launching from the page
    // stamps the package; enforcement exempts only that package.
    // Opening the same app from Home/Recents has no stamp -> block.
    fun markBagLaunch(c: Context, pkg: String) =
        p(c).edit().putString("bagLaunchPkg", pkg)
            .putLong("bagLaunchAt", System.currentTimeMillis()).commit()
    fun bagLaunchAllowed(c: Context, pkg: String): Boolean =
        pkg.isNotEmpty() && getStr(c, "bagLaunchPkg") == pkg
    fun clearBagLaunch(c: Context) =
        p(c).edit().remove("bagLaunchPkg").remove("bagLaunchAt").commit()
    fun sleepEmergencyUntil(c: Context) = getLong(c, "sleepEmergencyUntilMs")
        .coerceAtLeast(getLong(c, "emergencyUntilMs")) // legacy active key
    // Emergency key exists ONLY in Focus now: sleeping/routine/
    // task/other blockers have no key, legacy windows never free.
    fun sleepEmergencyUnlocked(c: Context) = false
    /** UNIFIED emergency key (user final): 2/week total, max
     *  1/day, 15 minutes everywhere, no exceptions. Every
     *  blocker draws from this one pool; after 15 min blocking
     *  resumes automatically. */
    fun unifiedKeysLeft(c: Context): Int = emergencyKeysLeft(c)
    /** Use one emergency key: Focus session only, 2/week, max
     *  1/day, 15 minutes, bound to THIS session's start stamp so
     *  a new session never inherits the window. Secure: counts
     *  are committed before the window opens. */
    @Synchronized fun useUnifiedKey(c: Context): Boolean {
        val now = System.currentTimeMillis()
        if (sessionEnd(c) <= now) return false // Focus only
        if (dailyEmergencyUnlocked(c)) return false
        if (emergencyKeysLeft(c) <= 0) return false
        val today = dayKey(now)
        if (getStr(c, "emergencyDay") == today) return false // 1/day
        val wk = emergencyWeekKey()
        val used = if (getStr(c, "emergencyWeek") == wk)
            getInt(c, "emergencyWeekUsed") else 0
        return p(c).edit()
            .putString("emergencyWeek", wk)
            .putInt("emergencyWeekUsed", used + 1)
            .putString("emergencyDay", today)
            .putLong("dailyEmergencyUntilMs", now + 15 * 60000L)
            .putLong("emergencyBoundStartMs", getLong(c, "sessionStartMs"))
            .commit()
    }
    @Synchronized fun useSleepEmergencyKey(c: Context): Boolean =
        useUnifiedKey(c)
    /** Weekly all-open key left (1/week). Function names keep the
     *  old daily* spelling so every guard call site stays wired;
     *  the stored until timestamp is preserved across the change. */
    fun dailyEmergencyLeft(c: Context): Int = emergencyKeysLeft(c)
    fun dailyEmergencyUntil(c: Context) = getLong(c, "dailyEmergencyUntilMs")
    fun dailyEmergencyUnlocked(c: Context): Boolean {
        // Session-bound: window lives only inside the Focus
        // session that spent the key. Legacy/other-session
        // windows are purged and never unlock anything.
        val until = getLong(c, "dailyEmergencyUntilMs")
        if (until <= System.currentTimeMillis()) return false
        val bound = getLong(c, "emergencyBoundStartMs")
        val ok = bound != 0L && bound == getLong(c, "sessionStartMs") &&
            sessionEnd(c) > System.currentTimeMillis()
        if (!ok) p(c).edit().remove("dailyEmergencyUntilMs")
            .remove("emergencyBoundStartMs")
            .remove("sleepEmergencyUntilMs").remove("emergencyUntilMs")
            .remove("emergencyBoundEndMs").apply()
        return ok
    }
    @Synchronized fun useDailyEmergencyKey(c: Context): Boolean =
        useUnifiedKey(c)
    /** Uninstall protection is armed: any lock, routine, or an
     *  emergency free window. Emergency frees apps, never uninstall. */
    fun protectionActive(c: Context): Boolean =
        sessionBlockingNow(c) || sleepLocked(c) ||
            routineActiveNow(c) != null || dailyEmergencyUnlocked(c) ||
            sleepEmergencyUnlocked(c) || taskLockActive(c) ||
            Prayer.locked(c) ||
            showerLockActive(c) || urgeLockActive(c)
    @Synchronized fun useEmergencyKey(c: Context, minutes: Int = 60): Boolean =
        useSleepEmergencyKey(c)

    // ---- 5-minute wait before turning a blocker OFF ----
    // Shorts/Reels, Website, Apps/app-limits and Cycle: first tap
    // starts a persisted 5-minute wait; only after it can the
    // blocker be turned off. Routine is exempt (changes daily).
    fun offWaitLeftMs(c: Context, key: String): Long {
        val at = getLong(c, "offWait_$key")
        if (at <= 0) return 0L
        return (at + 5 * 60000L - System.currentTimeMillis()).coerceAtLeast(0L)
    }
    /** True when [key] may turn off now; otherwise starts/keeps the
     *  wait and returns false. */
    @Synchronized fun requestTurnOff(c: Context, key: String): Boolean {
        val at = getLong(c, "offWait_$key")
        val now = System.currentTimeMillis()
        if (at > 0 && now - at >= 5 * 60000L) {
            p(c).edit().remove("offWait_$key").commit(); return true
        }
        if (at <= 0) p(c).edit().putLong("offWait_$key", now).commit()
        return false
    }
    fun cancelTurnOff(c: Context, key: String) {
        p(c).edit().remove("offWait_$key").commit()
    }
    // Routine-end Congratulations: a small persistent QUEUE, so a
    // finish is never lost or overwritten by another routine, and the
    // name/id shown is the routine that actually ended (audit #9).
    // Shown on next BlockOn open even if the user left via Bag/Back.
    private fun routineCongratsQueue(c: Context): MutableList<JSONObject> {
        val out = mutableListOf<JSONObject>()
        try {
            val a = JSONArray(getStr(c, "routineCongratsJson", "[]"))
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { out.add(it) }
        } catch (_: Exception) {}
        if (out.isEmpty() && getBool(c, "routineFinishedPending")) {
            // Legacy single pending entry from older versions.
            out.add(JSONObject().put("id", 0L)
                .put("name", getStr(c, "routineFinishedName").ifBlank { "Routine" })
                .put("at", 0L))
        }
        return out
    }
    private fun saveRoutineCongratsQueue(c: Context, q: List<JSONObject>) {
        val a = JSONArray(); q.take(8).forEach { a.put(it) }
        p(c).edit().putString("routineCongratsJson", a.toString())
            .putBoolean("routineFinishedPending", q.isNotEmpty())
            .putString("routineFinishedName",
                q.firstOrNull()?.optString("name") ?: "")
            .commit()
    }
    fun routineFinishedPending(c: Context) = routineCongratsQueue(c).isNotEmpty()
    fun routineFinishedName(c: Context): String =
        routineCongratsQueue(c).firstOrNull()?.optString("name")?.ifBlank { "Routine" }
            ?: getStr(c, "routineFinishedName")
    @Synchronized fun markRoutineFinished(c: Context, name: String, id: Long = 0L) {
        val q = routineCongratsQueue(c)
        val safeName = name.ifBlank { "Routine" }
        if (q.any { it.optLong("id") == id && id != 0L }) return
        if (q.any { it.optString("name") == safeName && id == 0L }) return
        q.add(JSONObject().put("id", id).put("name", safeName)
            .put("at", System.currentTimeMillis()))
        saveRoutineCongratsQueue(c, q)
    }
    /** Pop the oldest pending routine Congratulations (one per clear,
     *  so a second finished routine is shown next, never dropped). */
    @Synchronized fun clearRoutineFinishedPending(c: Context) {
        val q = routineCongratsQueue(c)
        if (q.isNotEmpty()) q.removeAt(0)
        saveRoutineCongratsQueue(c, q)
    }
    /**
     * Track which routines are active; any that just ended get their
     * Congratulations queued with the correct name/id. Call from the
     * watchdog, routine alarm and boot/user-present. Returns the
     * routines that just ended. Overlapping routines are tracked
     * independently, so one ending while another runs still counts.
     */
    @Synchronized fun trackRoutines(c: Context): List<Routine> {
        val active = routinesActiveNow(c)
        val activeIds = active.map { it.id }.toSet()
        val prev = try {
            val o = JSONObject(getStr(c, "activeRoutinesJson", "{}"))
            o.keys().asSequence().mapNotNull { k ->
                k.toLongOrNull()?.let { it to o.optString(k) }
            }.toMap()
        } catch (_: Exception) { emptyMap() }
        if (prev.keys == activeIds &&
            active.all { prev[it.id] == it.name }) return emptyList()
        val ended = prev.filterKeys { it !in activeIds }
        // Only celebrate a routine that still exists and is switched on
        // (a deleted/switched-off routine ending is not a finish).
        val all = routines(c).associateBy { it.id }
        val finished = ended.mapNotNull { (id, name) ->
            val r = all[id]
            if (r != null && r.on) { markRoutineFinished(c, r.name, id); r }
            else if (r == null && name.isNotBlank()) {
                markRoutineFinished(c, name, id); null
            } else null
        }
        val o = JSONObject(); active.forEach { o.put(it.id.toString(), it.name) }
        val e = p(c).edit().putString("activeRoutinesJson", o.toString())
        // Legacy single-name key kept in sync for older readers.
        if (active.isEmpty()) e.putString("lastRoutineName", "")
        else e.putString("lastRoutineName", active.first().name)
        e.apply()
        return finished
    }

    // ---- Cycle limit, joined to Apps and to Reels separately:
    // use X, pause Y, repeat; once today's total reaches the daily
    // limit, fully off till tomorrow. Use/Pause/Daily are UNLIMITED
    // hour+minute (wheel to 99h, stored minutes; old values migrate
    // unchanged). App limit is per app; Reels daily in Shield.
    fun cycleOn(c: Context) = getBool(c, "cycleOn", true)
    fun appCycleOn(c: Context) = getBool(c, "appCycleOn", cycleOn(c))
    fun reelsCycleOn(c: Context) = getBool(c, "reelsCycleOn", cycleOn(c))
    fun cycleAllowMin(c: Context) = getInt(c, "cycleAllowMin", 5).coerceIn(1, 5940)
    fun cycleBlockMin(c: Context) = getInt(c, "cycleBlockMin", 10).coerceIn(1, 5940)
    fun cycleCapMin(c: Context) = getInt(c, "cycleCapMin", 60).coerceIn(1, 5940)
    fun appCycleUseMin(c: Context) =
        getInt(c, "appCycleUseMin", cycleAllowMin(c)).coerceIn(1, 5940)
    fun appCyclePauseMin(c: Context) =
        getInt(c, "appCyclePauseMin", cycleBlockMin(c)).coerceIn(1, 5940)
    fun reelsCycleUseMin(c: Context) =
        getInt(c, "reelsCycleUseMin", cycleAllowMin(c)).coerceIn(1, 5940)
    fun reelsCyclePauseMin(c: Context) =
        getInt(c, "reelsCyclePauseMin", cycleBlockMin(c)).coerceIn(1, 5940)
    fun reelsCycleCapMin(c: Context) =
        getInt(c, "reelsCycleCapMin", cycleCapMin(c)).coerceIn(1, 5940)
    // Per-app cycle rule: pkg -> (useMin, pauseMin). Daily total
    // is the app's own limit. No rule = global default above.
    fun appCycleRule(c: Context, pkg: String): Pair<Int, Int>? {
        return try {
            val o = JSONObject(getStr(c, "appCycleRulesJson", "{}"))
                .optJSONObject(pkg) ?: return null
            o.optInt("use", 0).takeIf { it > 0 }?.let {
                it.coerceIn(1, 5940) to
                    o.optInt("pause", 10).coerceIn(1, 5940) }
        } catch (_: Exception) { null }
    }
    fun setAppCycleRule(c: Context, pkg: String, useMin: Int, pauseMin: Int) {
        val o = try { JSONObject(getStr(c, "appCycleRulesJson", "{}")) }
            catch (_: Exception) { JSONObject() }
        o.put(pkg, JSONObject().put("use", useMin.coerceIn(1, 5940))
            .put("pause", pauseMin.coerceIn(1, 5940)))
        setStr(c, "appCycleRulesJson", o.toString())
    }
    fun cycleUseMinFor(c: Context, key: String): Int =
        if (key == "reels") reelsCycleUseMin(c)
        else appCycleRule(c, key.removePrefix("app:"))?.first
            ?: appCycleUseMin(c)
    fun cyclePauseMinFor(c: Context, key: String): Int =
        if (key == "reels") reelsCyclePauseMin(c)
        else appCycleRule(c, key.removePrefix("app:"))?.second
            ?: appCyclePauseMin(c)
    fun cycleCapMinFor(c: Context, key: String): Int =
        if (key == "reels") reelsCycleCapMin(c)
        else limits(c)[key.removePrefix("app:")]?.coerceIn(1, 5940) ?: 60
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
        var total = 0L; var segLeft = allowMs; var segAllow = allowMs
        var blockedUntil = 0L; var blockedFrom = 0L; var lastTick = now
        // Was there state for TODAY? The old code never saved the
        // first tick of a new day (gap 0 -> sub-second early return),
        // so every later tick re-read yesterday's state, re-anchored
        // lastTick to now and counted nothing: Cycle was dead for
        // Apps and Reels alike. A missing/stale day must save its
        // anchor at once so the next tick has a real period to count.
        var existedToday = false
        try {
            val o = JSONObject(getStr(c, pk, "{}"))
            if (o.optString("day") == today) {
                existedToday = true
                total = o.optLong("total").coerceAtLeast(0)
                segAllow = o.optLong("segAllow", allowMs).coerceAtLeast(1)
                segLeft = o.optLong("segLeft", segAllow)
                blockedUntil = o.optLong("blockedUntil")
                blockedFrom = o.optLong("blockedFrom",
                    if (blockedUntil > 0) blockedUntil - pauseMs else 0L)
                lastTick = o.optLong("lastTick", now)
            }
        } catch (_: Exception) {}
        fun save() {
            val o = JSONObject(); o.put("day", today); o.put("total", total)
            o.put("segLeft", segLeft); o.put("segAllow", segAllow)
            o.put("blockedUntil", blockedUntil)
            o.put("blockedFrom", blockedFrom)
            o.put("lastTick", now); setStr(c, pk, o.toString())
        }
        if (!existedToday) { save(); return 0L } // fresh day: anchor now
        if (total >= capMs) return -1L // capped: no prefs rewrite per tick
        // Pause length edited mid-pause applies to the running pause.
        if (blockedUntil > 0 && blockedFrom > 0)
            blockedUntil = blockedFrom + pauseMs
        if (blockedUntil > now) return blockedUntil
        if (blockedUntil in 1..now) { // pause over: fresh segment
            blockedUntil = 0; blockedFrom = 0
            segAllow = allowMs; segLeft = allowMs; lastTick = now
            save(); return 0L
        }
        // Use length edited mid-segment: keep the used part, resize
        // the rest (lowering Use below what is already used pauses).
        if (segAllow != allowMs) {
            val usedInSeg = (segAllow - segLeft).coerceAtLeast(0)
            segAllow = allowMs; segLeft = allowMs - usedInSeg
            if (segLeft <= 0) {
                blockedFrom = now; blockedUntil = now + pauseMs
                segLeft = allowMs; save(); return blockedUntil
            }
        }
        // A long gap means the app was not on screen (or the service
        // was dead): count none of it. Normal ticks arrive <3s apart.
        // A negative gap is a clock move: re-anchor, count nothing.
        val gap = now - lastTick
        if (gap !in 0..15000L) { save(); return 0L }
        // Sub-second ticks must not rewrite prefs each time; elapsed
        // keeps accumulating from the stored lastTick.
        if (gap < 1000 && total + gap < capMs && segLeft - gap > 0) return 0L
        total += gap; segLeft -= gap
        if (total >= capMs) { save(); return -1L }
        if (segLeft <= 0) {
            blockedFrom = now; blockedUntil = now + pauseMs
            segLeft = allowMs; segAllow = allowMs
            save(); return blockedUntil
        }
        save(); return 0L
    }
    /** The surface left the screen: re-anchor [key]'s period clock
     *  without counting, so time on the feed/Home/other app is never
     *  billed to the cycle when the user returns within the gap
     *  window. Throttled to one prefs write per second. */
    @Synchronized fun cycleAnchor(c: Context, key: String) {
        val now = System.currentTimeMillis()
        val pk = cyclePrefKey(key)
        try {
            val o = JSONObject(getStr(c, pk, "{}"))
            if (o.optString("day") != dayKey(now)) return
            if (now - o.optLong("lastTick", 0L) < 1000L) return
            o.put("lastTick", now); setStr(c, pk, o.toString())
        } catch (_: Exception) {}
    }
    /** Future pause end, or 0 when not in a pause (a past timestamp
     *  is never returned: "pause over" is not "done for today"). */
    fun cycleBlockedUntil(c: Context, key: String): Long {
        return try {
            val o = JSONObject(getStr(c, cyclePrefKey(key), "{}"))
            val until = if (o.optString("day") == dayKey(System.currentTimeMillis()))
                o.optLong("blockedUntil") else 0L
            if (until > System.currentTimeMillis()) until else 0L
        } catch (_: Exception) { 0L }
    }
    fun cycleTotalMsToday(c: Context, key: String): Long {
        return try {
            val o = JSONObject(getStr(c, cyclePrefKey(key), "{}"))
            if (o.optString("day") == dayKey(System.currentTimeMillis()))
                o.optLong("total").coerceAtLeast(0) else 0L
        } catch (_: Exception) { 0L }
    }
    fun cycleTotalMinToday(c: Context, key: String): Int =
        (cycleTotalMsToday(c, key) / 60000L).toInt()
    /**
     * Routine start/end alarms that respect the routine's days
     * (audit #14): the next start on a selected day, and the matching
     * end (next morning for overnight routines). Stale alarms from
     * deleted/shrunk routine lists are cancelled, off routines and
     * start == end routines get no alarm.
     */
    fun scheduleRoutines(c: Context) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        fun pending(idx: Int, j: Int, r: Routine?): PendingIntent =
            PendingIntent.getBroadcast(c, 5000 + idx * 2 + j,
                Intent(c, BlockOnReceiver::class.java).setAction("routine")
                    .putExtra("routineId", r?.id ?: 0L)
                    .putExtra("routineName", r?.name ?: "")
                    .putExtra("routineEdge", if (j == 0) "start" else "end"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        // Cancel every slot a previous, longer list may have armed.
        val prevSlots = getInt(c, "routineAlarmSlots").coerceIn(0, 128)
        val list = routines(c).take(64)
        for (idx in list.size until maxOf(prevSlots, list.size)) {
            for (j in 0..1) try { am.cancel(pending(idx, j, null)) } catch (_: Exception) {}
        }
        val now = System.currentTimeMillis()
        list.forEachIndexed { idx, r ->
            for (j in 0..1) {
                val pi = pending(idx, j, r)
                if (!r.on || r.days.isEmpty() || r.startMin == r.endMin) {
                    try { am.cancel(pi) } catch (_: Exception) {}
                    continue
                }
                val at = nextRoutineEdge(r, startEdge = j == 0, nowMs = now)
                if (at <= now) { try { am.cancel(pi) } catch (_: Exception) {}; continue }
                try {
                    if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms())
                        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                    else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                } catch (_: SecurityException) {
                    try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
                    catch (_: Exception) {}
                } catch (_: Exception) {}
            }
        }
        setInt(c, "routineAlarmSlots", list.size)
        scheduleRearm(c)
    }
    /** 6-hourly self-rearming alarm: routines/tasks/prayer/water
     *  stay armed for weeks without opening the app, even if an
     *  OEM killer dropped an edge alarm. Each fire re-arms all. */
    /** Guard heartbeat alarm: while a lock/routine is active, an exact
     *  alarm every 60s revives the guard even if EMUI killed the process
     *  (recents swipe / cache clear / battery killer). Receiver re-arms. */
    fun scheduleGuardHeartbeat(c: Context, delayMs: Long = 60000L) {
        try {
            if (!protectionActive(c) && !sessionRunning(c)) return
            val am = c.getSystemService(AlarmManager::class.java) ?: return
            val pi = PendingIntent.getBroadcast(c, 9101,
                Intent(c, BlockOnReceiver::class.java).setAction("guard_restart"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val at = System.currentTimeMillis() + delayMs
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms())
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: Exception) {}
    }
    fun scheduleRearm(c: Context) {
        try {
            val am = c.getSystemService(AlarmManager::class.java) ?: return
            val pi = PendingIntent.getBroadcast(c, 9100,
                Intent(c, BlockOnReceiver::class.java).setAction("rearm"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            // Active lock: rearm in 15 min, not 6h, so a killed guard
            // comes back quickly even if heartbeat alarms were dropped.
            val at = System.currentTimeMillis() +
                if (protectionActive(c) || sessionRunning(c)) 15 * 60000L
                else 6 * 3600000L
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms())
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: Exception) {}
    }
    /** Next start (or matching end) instant for [r] after [nowMs]. */
    fun nextRoutineEdge(r: Routine, startEdge: Boolean, nowMs: Long): Long {
        if (r.days.isEmpty() || r.startMin == r.endMin) return 0L
        val overnight = r.endMin < r.startMin
        for (addDays in 0..8) {
            val cal = Calendar.getInstance().apply {
                timeInMillis = nowMs; add(Calendar.DATE, addDays)
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            // For an end edge, the routine's start day is today, or
            // yesterday when the end falls after midnight.
            val startDay = Calendar.getInstance().apply {
                timeInMillis = cal.timeInMillis
                if (!startEdge && overnight) add(Calendar.DATE, -1)
            }
            if (startDay.get(Calendar.DAY_OF_WEEK) !in r.days) continue
            val mins = if (startEdge) r.startMin else r.endMin
            cal.add(Calendar.MINUTE, mins)
            if (cal.timeInMillis > nowMs) return cal.timeInMillis
        }
        return 0L
    }
    /** Milliseconds until the next routine starts, or -1 if none. */
    fun nextRoutineStartInMs(c: Context): Long {
        val now = System.currentTimeMillis()
        return routines(c).filter { it.on }
            .map { nextRoutineEdge(it, true, now) }
            .filter { it > now }.minOrNull()?.minus(now) ?: -1L
    }
    // Session. Wall-clock start/end timestamps are the source of truth, so a
    // session survives process death, reboot and the phone being off; an
    // expired session is finished by reconcileSession() at its scheduled end.
    // An elapsed-realtime anchor rides along (audit #45): if the wall
    // clock is moved mid-session, the monotonic anchor decides how much
    // time is really left. After a reboot the anchor is meaningless
    // (elapsed resets) and wall-clock takes over again, so a session
    // that expired while the phone was off still finishes on boot.
    fun sessionEndStored(c: Context) = getLong(c, "sessionEndMs")
    fun sessionEnd(c: Context): Long {
        val stored = sessionEndStored(c)
        if (stored <= 0) return stored
        val startElapsed = getLong(c, "sessionStartElapsedMs", -1L)
        val durationMs = getLong(c, "sessionDurationMs")
        if (startElapsed < 0 || durationMs <= 0) return stored
        val elapsedNow = SystemClock.elapsedRealtime()
        if (elapsedNow < startElapsed) return stored // rebooted since start
        val remainingByElapsed = durationMs - (elapsedNow - startElapsed)
        val adjusted = System.currentTimeMillis() + remainingByElapsed
        // Only override when the wall clock clearly jumped (>2 min);
        // small drift keeps the scheduled wall end (finish at 00).
        return if (kotlin.math.abs(adjusted - stored) > 120000L) adjusted else stored
    }
    fun sessionActive(c: Context) = sessionEnd(c) > System.currentTimeMillis()
    fun sessionRunning(c: Context) = sessionEndStored(c) > 0
    /**
     * Start a strict session (cap [SESSION_MAX_MINUTES] everywhere).
     * Returns false, changing nothing, if a blocking session is already
     * running and this would shorten it (no escape by restarting).
     * A pending Congratulations from an earlier finish is preserved.
     */
    @Synchronized fun startSession(c: Context, minutes: Int, studyMode: Boolean, subject: String, strict: Boolean, pomodoro: Boolean): Boolean {
        // Always strict (the strict argument is kept for call-site
        // compatibility and ignored).
        val mins = clampSessionMinutes(minutes)
        val now = System.currentTimeMillis()
        if (sessionBlockingNow(c) && sessionEnd(c) > now + mins * 60000L) return false
        recoverPendingCredits(c)
        val keepCongrats = sessionFinishedPending(c)
        // commit(), not apply(): the end timestamp must survive an immediate
        // process kill / reboot so the session still finishes at 00.
        val ok = p(c).edit().putLong("sessionStartMs", now)
            .putLong("sessionEndMs", now + mins * 60000L)
            .putLong("sessionStartElapsedMs", SystemClock.elapsedRealtime())
            .putLong("sessionDurationMs", mins * 60000L)
            .putInt("sessionMinutes", mins).putBoolean("sessionStudy", studyMode)
            // Focus is never study: no subject is recorded for focus sessions.
            .putString("sessionSubject", "")
            .putBoolean("sessionStrict", true).putBoolean("sessionPomodoro", pomodoro)
            .putBoolean("sessionPaused", false).putLong("sessionPausedAt", 0)
            .putInt("pomoCycle", 1).putBoolean("pomoBreak", false)
            .putBoolean("pomodoroBreak", false)
            .apply {
                if (!keepCongrats) {
                    putBoolean("sessionFinishedPending", false)
                    putInt("lastSessionFinishedMinutes", 0)
                }
            }.commit()
        if (ok) { FocusService.start(c); scheduleSessionEnd(c); FloatingTimerService.sync(c); QuickFocusWidget.refresh(c) }
        return ok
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
        val e = p(c).edit().putBoolean("studyFocusOn", on)
        // Turning the lock-hold on ends timer-only mode.
        if (on) e.putBoolean("studyTimerOnly", false)
        e.commit()
        FloatingTimerService.sync(c)
        if (on) FocusService.syncGuard(c)
    }
    /** Study Table timer without the lock-hold (essential permissions
     *  missing): time counts, nothing is blocked. Live state only. */
    fun studyTimerOnly(c: Context) = getBool(c, "studyTimerOnly")
    fun setStudyTimerOnly(c: Context, on: Boolean) {
        p(c).edit().putBoolean("studyTimerOnly", on)
            .putBoolean("studyFocusOn", if (on) false else studyFocusOn(c)).commit()
        FloatingTimerService.sync(c)
    }
    fun studyFocusBlocking(c: Context): Boolean =
        !studyTimerOnly(c) && (studyFocusOn(c) || studyTimerRunning(c) ||
            getBool(c, "tablePomoRunning")) // Pomodoro: Study may pause, Focus may not off
    fun sessionBlockingNow(c: Context): Boolean {
        val end = sessionEnd(c)
        if (end <= 0) return studyFocusBlocking(c)
        if (end <= System.currentTimeMillis()) {
            // Session over: a study lock underneath still blocks.
            if (!reconcileSession(c)) return studyFocusBlocking(c)
        }
        // Pomodoro break is Bag-only by default (audit #27): apps open
        // on break only if the user explicitly turned that on.
        if (!(isPomodoroBreak(c) && pomodoroBreakOpen(c))) return true
        return studyFocusBlocking(c)
    }
    /** Minutes of the just-finished session, for the Congratulations UI. */
    fun lastSessionFinishedMinutes(c: Context) = getInt(c, "lastSessionFinishedMinutes")
    fun sessionFinishedPending(c: Context) = getBool(c, "sessionFinishedPending")
    fun clearSessionFinishedPending(c: Context) =
        p(c).edit().putBoolean("sessionFinishedPending", false).commit()
    /** Break opens all apps only when explicitly enabled (default off). */
    fun pomodoroBreakOpen(c: Context) = getBool(c, "pomoAppsOpenBreak", false)
    // ---- Idempotent credit claims (audit #16) ----
    // Finishing a session first CLAIMS the credit and clears the
    // session in one commit, then credits daily totals + history.
    // A kill anywhere in between is recovered by
    // recoverPendingCredits(), and daily/history writes dedupe by
    // credit id, so minutes can never be counted twice.
    private fun pendingCredits(c: Context): MutableList<JSONObject> {
        val out = mutableListOf<JSONObject>()
        try {
            val a = JSONArray(getStr(c, "pendingCreditsJson", "[]"))
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { out.add(it) }
        } catch (_: Exception) {}
        return out
    }
    private fun creditClaim(id: String, start: Long, end: Long, minutes: Int,
                            studyMode: Boolean, type: String, manual: Boolean): JSONObject =
        JSONObject().put("id", id).put("s", start).put("e", end)
            .put("m", minutes).put("study", studyMode).put("t", type)
            .put("man", manual)
    /** Append a claim to an editor that is already being committed
     *  (session clear / phase advance), making claim+state atomic. */
    private fun putCreditClaim(c: Context, e: SharedPreferences.Editor,
                               claim: JSONObject) {
        val q = pendingCredits(c)
        if (q.none { it.optString("id") == claim.optString("id") }) q.add(claim)
        val a = JSONArray(); q.forEach { a.put(it) }
        e.putString("pendingCreditsJson", a.toString())
    }
    @Synchronized fun recoverPendingCredits(c: Context) {
        var q = pendingCredits(c)
        while (q.isNotEmpty()) {
            val claim = q.first()
            val id = claim.optString("id")
            val start = claim.optLong("s"); val end = claim.optLong("e")
            val minutes = claim.optInt("m").coerceAtLeast(0)
            val studyMode = claim.optBoolean("study")
            if (end > start) {
                // Daily totals credit exact ms (a sub-minute piece
                // across midnight still counts); history records
                // whole minutes only.
                addDaily(c, start, end, studyMode, id)
                if (minutes > 0) addHistory(c, SessionRec(start, end, minutes,
                    claim.optString("t", if (studyMode) "Study" else "Focus"),
                    "", claim.optBoolean("man")), id)
                if (studyMode) bumpStreak(c)
            }
            q = pendingCredits(c).filter { it.optString("id") != id }
                .toMutableList()
            val a = JSONArray(); q.forEach { a.put(it) }
            p(c).edit().putString("pendingCreditsJson", a.toString()).commit()
        }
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
            recoverPendingCredits(c)
            var guard = 0
            while (guard++ < 60) {
                val storedEnd = sessionEndStored(c)
                if (storedEnd <= 0) return false
                val end = sessionEnd(c)
                val now = System.currentTimeMillis()
                if (end > now) return true
                if (!getBool(c, "sessionPomodoro")) { finishSession(c, true); return false }
                val cycle = getInt(c, "pomoCycle", 1).coerceAtLeast(1)
                val cycles = pomodoroCycles(c)
                val oldStartElapsed = getLong(c, "sessionStartElapsedMs", -1L)
                val oldDurationMs = getLong(c, "sessionDurationMs")
                fun phaseAnchor(phaseStartWall: Long): Long {
                    val elapsedNow = SystemClock.elapsedRealtime()
                    if (oldStartElapsed >= 0 && oldDurationMs > 0 &&
                        elapsedNow >= oldStartElapsed)
                        return oldStartElapsed + oldDurationMs
                    val candidate = elapsedNow - (now - phaseStartWall)
                    return if (candidate >= 0) candidate else -1L
                }
                if (!isPomodoroBreak(c)) {
                    if (cycle >= cycles) { finishSession(c, true); return false }
                    val start = getLong(c, "sessionStartMs")
                    val studyMode = getBool(c, "sessionStudy")
                    val segMin = getInt(c, "sessionMinutes").coerceAtLeast(0)
                    val longEvery = getInt(c, "pomoLongEvery", 4).coerceAtLeast(1)
                    val breakMin = if (cycle % longEvery == 0)
                        getInt(c, "pomoLong", 15).coerceIn(1, 120)
                    else getInt(c, "pomoShort", 5).coerceIn(1, 60)
                    val e = p(c).edit().putBoolean("pomoBreak", true)
                        .putBoolean("pomodoroBreak", true)
                        .putBoolean("sessionPaused", false)
                        .putLong("sessionStartMs", storedEnd)
                        .putLong("sessionEndMs", storedEnd + breakMin * 60000L)
                        .putLong("sessionStartElapsedMs", phaseAnchor(storedEnd))
                        .putLong("sessionDurationMs", breakMin * 60000L)
                        .putInt("sessionMinutes", breakMin)
                    if (segMin > 0 && start > 0) putCreditClaim(c, e, creditClaim(
                        "pomo:$start:$storedEnd", start, storedEnd, segMin,
                        studyMode, if (studyMode) "Study" else "Focus", false))
                    e.commit()
                    recoverPendingCredits(c)
                    if (System.currentTimeMillis() < storedEnd + breakMin * 60000L)
                        Notify.show(c, 43, "Break time",
                            "$breakMin min break. Cycle $cycle of $cycles done.", high = true)
                    scheduleSessionEnd(c); QuickFocusWidget.refresh(c)
                } else {
                    val focusMin = clampSessionMinutes(getInt(c, "pomoFocus", 25))
                    p(c).edit().putBoolean("pomoBreak", false)
                        .putBoolean("pomodoroBreak", false)
                        .putBoolean("sessionPaused", false)
                        .putInt("pomoCycle", cycle + 1)
                        .putLong("sessionStartMs", storedEnd)
                        .putLong("sessionEndMs", storedEnd + focusMin * 60000L)
                        .putLong("sessionStartElapsedMs", phaseAnchor(storedEnd))
                        .putLong("sessionDurationMs", focusMin * 60000L)
                        .putInt("sessionMinutes", focusMin).commit()
                    if (System.currentTimeMillis() < storedEnd + focusMin * 60000L)
                        Notify.show(c, 44, "Back to focus",
                            "Cycle ${cycle + 1} of $cycles started.", high = true)
                    scheduleSessionEnd(c); QuickFocusWidget.refresh(c)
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
        val storedEnd = sessionEndStored(c)
        val scheduledEnd = sessionEnd(c)
        if (start <= 0 && storedEnd <= 0) {
            recoverPendingCredits(c)
            return if (sessionFinishedPending(c)) lastSessionFinishedMinutes(c) else 0
        }
        val now = System.currentTimeMillis()
        if (completed && scheduledEnd > now + 200) return -1
        // A break segment is never recorded as focus/study time.
        val onBreak = isPomodoroBreak(c)
        val studyMode = getBool(c, "sessionStudy")
        val actualMin = when {
            onBreak -> 0
            completed -> planned.coerceAtLeast(0)
            else -> {
                val startElapsed = getLong(c, "sessionStartElapsedMs", -1L)
                val elapsedNow = SystemClock.elapsedRealtime()
                val ranMs = if (startElapsed >= 0 && elapsedNow >= startElapsed)
                    elapsedNow - startElapsed
                else (now - start).coerceAtLeast(0)
                (ranMs / 60000).toInt().coerceIn(0, planned.coerceAtLeast(0))
            }
        }
        val creditEnd = if (completed && storedEnd > start) storedEnd
            else start + actualMin * 60000L
        val congratsMin = if (completed && !onBreak) {
            if (getBool(c, "sessionPomodoro"))
                clampSessionMinutes(getInt(c, "pomoFocus", actualMin)) *
                    pomodoroCycles(c)
            else actualMin
        } else 0
        // Claim + clear in ONE commit: a kill after this cannot
        // resurrect the session, lose the Congratulations, or lose
        // the credit (recoverPendingCredits replays it idempotently).
        val e = p(c).edit().remove("sessionEndMs").remove("sessionStartMs")
            .remove("sessionStartElapsedMs").remove("sessionDurationMs")
            .putBoolean("sessionPaused", false).putLong("sessionPausedAt", 0)
            .putBoolean("pomoBreak", false).putBoolean("pomodoroBreak", false)
            .putBoolean("sessionFinishedPending", completed && !onBreak)
            .putInt("lastSessionFinishedMinutes", congratsMin)
            .putLong("lastSessionFinishedEndMs", if (completed) storedEnd else 0)
            .putLong("lastSessionFinishedAtMs", now)
        if (actualMin > 0 && creditEnd > start) putCreditClaim(c, e, creditClaim(
            "session:$start:$storedEnd", start, creditEnd, actualMin,
            studyMode, if (studyMode) "Study" else "Focus", false))
        e.commit()
        recoverPendingCredits(c)
        cancelSessionAlarm(c)
        FocusService.stop(c); FloatingTimerService.sync(c); QuickFocusWidget.refresh(c)
        if (actualMin > 0 && getBool(c, "remindDone", true))
            Notify.show(c, 42, "Focus complete", "$actualMin min added. Well done!", high = true)
        return actualMin
    }

    // ---- Study stopwatch (Start / Pause / Save) ----
    // Wall-clock timestamps are the source of truth: a running study timer
    // keeps counting after leaving the app, process death or reboot, and
    // the elapsed time is rebuilt from the stored start on return.
    // Completed running SEGMENTS are stored ("studyTimerSegmentsJson":
    // [[startMs, endMs], ...]) so Save credits each minute to the day
    // it was actually studied, across midnight and pauses (audit #15),
    // instead of dumping everything into the save moment. An elapsed
    // anchor guards the running segment against clock changes (#45).
    // Keys: studyTimerRunning, studyTimerStartedAtMs,
    // studyTimerStartedElapsedMs, studyTimerAccumulatedMs (kept in sync).
    private fun studySegments(c: Context): MutableList<Pair<Long, Long>> {
        val out = mutableListOf<Pair<Long, Long>>()
        try {
            val a = JSONArray(getStr(c, "studyTimerSegmentsJson", "[]"))
            for (i in 0 until a.length()) {
                val seg = a.optJSONArray(i) ?: continue
                val s0 = seg.optLong(0); val e0 = seg.optLong(1)
                if (e0 > s0) out.add(s0 to e0)
            }
        } catch (_: Exception) {}
        if (out.isEmpty()) {
            // Legacy accumulated-only timer: approximate as one segment
            // ending at the last start/save moment we know.
            val acc = getLong(c, "studyTimerAccumulatedMs").coerceAtLeast(0)
            val started = getLong(c, "studyTimerStartedAtMs")
            if (acc > 0 && started > acc) out.add((started - acc) to started)
            else if (acc > 0 && !getBool(c, "studyTimerRunning")) {
                val now = System.currentTimeMillis()
                out.add((now - acc) to now)
            }
        }
        return out
    }
    private fun putStudySegments(e: SharedPreferences.Editor,
                                 segs: List<Pair<Long, Long>>) {
        val a = JSONArray()
        segs.takeLast(200).forEach { a.put(JSONArray().put(it.first).put(it.second)) }
        e.putString("studyTimerSegmentsJson", a.toString())
        e.putLong("studyTimerAccumulatedMs", segs.sumOf { it.second - it.first })
    }
    fun studyTimerRunning(c: Context) = getBool(c, "studyTimerRunning") &&
        getLong(c, "studyTimerStartedAtMs") > 0
    private fun runningSegmentMs(c: Context, now: Long): Long {
        if (!getBool(c, "studyTimerRunning")) return 0L
        val started = getLong(c, "studyTimerStartedAtMs")
        if (started <= 0) return 0L
        val startElapsed = getLong(c, "studyTimerStartedElapsedMs", -1L)
        val elapsedNow = SystemClock.elapsedRealtime()
        val wallMs = (now - started).coerceAtLeast(0)
        if (startElapsed < 0 || elapsedNow < startElapsed) return wallMs
        val monoMs = elapsedNow - startElapsed
        // Trust the monotonic anchor only on a clear clock jump.
        return if (kotlin.math.abs(monoMs - wallMs) > 120000L) monoMs else wallMs
    }
    fun studyTimerElapsedMs(c: Context, now: Long = System.currentTimeMillis()): Long {
        val segsMs = studySegments(c).sumOf { it.second - it.first }
        val acc = getLong(c, "studyTimerAccumulatedMs").coerceAtLeast(0)
        // Segments are authoritative once present; accumulated is the
        // legacy fallback (and is kept equal to the segment sum).
        return maxOf(segsMs, if (segsMs == 0L) acc else 0L) +
            runningSegmentMs(c, now)
    }
    @Synchronized fun startStudyTimer(c: Context, at: Long = System.currentTimeMillis()) {
        if (!studyTimerRunning(c)) {
            val e = p(c).edit().putBoolean("studyTimerRunning", true)
                .putLong("studyTimerStartedAtMs", at)
                .putLong("studyTimerStartedElapsedMs",
                    SystemClock.elapsedRealtime() - (System.currentTimeMillis() - at))
                .putBoolean("studyFocusOn", !studyTimerOnly(c))
            putStudySegments(e, studySegments(c))
            e.commit()
        } else if (!studyFocusOn(c) && !studyTimerOnly(c)) setStudyFocusOn(c, true)
        FloatingTimerService.sync(c)
        FocusService.syncGuard(c)
    }
    @Synchronized fun pauseStudyTimer(c: Context, at: Long = System.currentTimeMillis()) {
        if (!getBool(c, "studyTimerRunning")) return
        val started = getLong(c, "studyTimerStartedAtMs")
        val segs = studySegments(c)
        if (started > 0 && at > started) segs.add(started to at)
        val e = p(c).edit().putBoolean("studyTimerRunning", false)
            .putLong("studyTimerStartedAtMs", 0)
            .putLong("studyTimerStartedElapsedMs", -1L)
        putStudySegments(e, segs)
        e.commit()
        FloatingTimerService.sync(c)
    }
    /**
     * Save whole study minutes (no subject), credited segment by
     * segment to the days they were studied. Save pauses the timer
     * and keeps leftover seconds (as the tail segment) so nothing is
     * lost and Start resumes from there. With [stop] (Exit) the timer
     * is fully cleared. The claim + timer state commit atomically, so
     * a kill mid-save cannot double-count (audit #15/#16).
     * Returns the minutes saved.
     */
    @Synchronized fun saveStudyTimer(c: Context, stop: Boolean = false,
                       at: Long = System.currentTimeMillis()): Int {
        val segs = studySegments(c)
        val started = getLong(c, "studyTimerStartedAtMs")
        if (getBool(c, "studyTimerRunning") && started > 0 && at > started)
            segs.add(started to at)
        val totalMs = segs.sumOf { it.second - it.first }
        val minutes = (totalMs / 60000).toInt()
        var remainingToCredit = minutes * 60000L
        val leftover = mutableListOf<Pair<Long, Long>>()
        val claims = mutableListOf<JSONObject>()
        for ((segStart, segEnd) in segs) {
            var from = segStart
            while (from < segEnd && remainingToCredit > 0) {
                val take = minOf(segEnd - from, remainingToCredit)
                val to = from + take
                // Split at midnight so each day gets its own minutes.
                for ((day, dayMs) in splitByDay(from, to)) {
                    val dayStart = maxOf(from, dayStartMs(day))
                    claims.add(creditClaim(
                        "study:$dayStart:${dayStart + dayMs}",
                        dayStart, dayStart + dayMs,
                        (dayMs / 60000).toInt(), true, "Study", false))
                }
                remainingToCredit -= take
                from = to
            }
            if (from < segEnd) leftover.add(from to segEnd)
        }
        val e = p(c).edit().putBoolean("studyTimerRunning", false)
            .putLong("studyTimerStartedAtMs", 0)
            .putLong("studyTimerStartedElapsedMs", -1L)
        if (stop) {
            e.putLong("studyTimerAccumulatedMs", 0)
                .putString("studyTimerSegmentsJson", "[]")
                .putBoolean("studyTimerOnly", false)
                .putBoolean("studyFocusOn", false)
        } else putStudySegments(e, leftover)
        claims.forEach { putCreditClaim(c, e, it) }
        e.commit()
        recoverPendingCredits(c)
        FloatingTimerService.sync(c)
        return minutes
    }
    private fun dayStartMs(dayKey: String): Long = try {
        SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(dayKey)?.time ?: 0L
    } catch (_: Exception) { 0L }
    @Synchronized fun clearStudyTimer(c: Context) {
        p(c).edit().putBoolean("studyTimerRunning", false)
            .putLong("studyTimerStartedAtMs", 0)
            .putLong("studyTimerStartedElapsedMs", -1L)
            .putLong("studyTimerAccumulatedMs", 0)
            .putBoolean("studyTimerOnly", false)
            .putString("studyTimerSegmentsJson", "[]").commit()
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
        p(c).edit().putBoolean("ownForeground", false)
            .putBoolean("tableTimerFg", false).apply()
    }
    fun ownForeground(c: Context) = getBool(c, "ownForeground")
    fun dayKey(ms: Long) = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(ms))
    fun splitByDay(start: Long, end: Long): Map<String, Long> {
        val days = linkedMapOf<String, Long>(); var from = start
        var guard = 0
        while (from < end && guard++ < 4000) {
            val mid = Calendar.getInstance().apply { timeInMillis = from; add(Calendar.DATE, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }.timeInMillis
            val to = minOf(mid, end); val k = dayKey(from)
            days[k] = (days[k] ?: 0) + (to - from)
            from = if (to > from) to else from + 60000L
        }
        return days
    }
    /**
     * Credit [start]..[end] to daily totals, split at midnight.
     * With a [creditId], the id is stored inside each day's value in
     * the same commit, so replaying the same credit (kill recovery)
     * never double-counts (audit #16).
     */
    @Synchronized fun addDaily(c: Context, start: Long, end: Long,
                                studyMode: Boolean, creditId: String = "") {
        if (end <= start) return
        val pref = if (studyMode) study(c) else p(c)
        val prefix = if (studyMode) "daily_" else "focusDaily_"
        val e = pref.edit()
        splitByDay(start, end).forEach { (k, ms) ->
            val cur = try { pref.getString(prefix + k, null) } catch (_: Exception) { null }
            var curMs = 0L
            val credits = mutableListOf<String>()
            try {
                if (cur != null && cur.startsWith("{")) {
                    val o = JSONObject(cur)
                    curMs = if (o.has("total")) o.optLong("total")
                    else o.keys().asSequence()
                        .filter { it != "credits" }.sumOf { o.optLong(it) }
                    val ca = o.optJSONArray("credits")
                    if (ca != null) for (i in 0 until ca.length())
                        credits.add(ca.optString(i))
                } else curMs = cur?.toLongOrNull() ?: 0L
            } catch (_: Exception) { curMs = 0L }
            if (creditId.isNotEmpty() && creditId in credits) return@forEach
            if (creditId.isNotEmpty()) credits.add(creditId)
            val o = JSONObject().put("total", curMs + ms)
            if (credits.isNotEmpty())
                o.put("credits", JSONArray(credits.takeLast(60)))
            e.putString(prefix + k, o.toString())
        }
        e.commit() // session-end credit must survive an immediate kill
    }
    fun dailyMs(c: Context, key: String, studyMode: Boolean): Long {
        val pref = if (studyMode) study(c) else p(c)
        val prefix = if (studyMode) "daily_" else "focusDaily_"
        val v = try { pref.getString(prefix + key, null) } catch (_: Exception) { null }
            ?: return 0
        return try {
            if (v.startsWith("{")) {
                val o = JSONObject(v)
                if (o.has("total")) o.optLong("total")
                else o.keys().asSequence().filter { it != "credits" }
                    .sumOf { o.optLong(it) }
            } else v.toLongOrNull() ?: 0L
        } catch (_: Exception) { 0L }
    }
    /**
     * Manual study entry for the DAY containing [dateMs]. The old
     * code credited [dateMs, dateMs+minutes) clamped to now, so the
     * default "today, now, 60 min" credited nothing yet the UI said
     * "Added", and a noon pick with 12h spilled into the next day.
     * Now the interval always lies inside the chosen day: a past
     * day gets the full minutes, today ends at now (starting earlier
     * today), and history/subject credit the minutes actually
     * credited. Returns those minutes (0 = rejected: future day or
     * nothing creditable yet today).
     */
    @Synchronized fun addManual(c: Context, dateMs: Long, minutes: Int,
                                 subject: String): Int {
        val now = System.currentTimeMillis()
        val mins = minutes.coerceIn(0, 1440)
        if (mins <= 0) return 0
        val dayStart = Calendar.getInstance().apply {
            timeInMillis = dateMs; set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        if (dayStart > now) return 0 // future day
        val dayEnd = Calendar.getInstance().apply {
            timeInMillis = dayStart; add(Calendar.DATE, 1)
        }.timeInMillis
        val isToday = dayKey(dayStart) == dayKey(now)
        val end = if (isToday) now else minOf(dayEnd, maxOf(dateMs, dayStart) + mins * 60000L)
            .coerceAtMost(dayEnd)
        var start = end - mins * 60000L
        if (start < dayStart) start = dayStart
        // Past day picked late in the day: shift the whole interval
        // back inside the day instead of spilling past midnight.
        if (!isToday && end - start < mins * 60000L) start = dayStart
        val actualMin = ((end - start) / 60000L).toInt()
        if (actualMin <= 0) return 0
        val creditEnd = start + actualMin * 60000L
        val creditId = "manual:$start:$actualMin:${System.nanoTime()}"
        addDaily(c, start, creditEnd, true, creditId)
        addHistory(c, SessionRec(start, creditEnd, actualMin,
            "Study", subject, true), creditId)
        if (subject.isNotBlank()) addSubjectMinutes(c, subject, actualMin)
        bumpStreak(c)
        return actualMin
    }
    fun history(c: Context): MutableList<SessionRec> {
        val out = mutableListOf<SessionRec>()
        val raw = getStr(c, "historyJson", "[]")
        try {
            val a = JSONArray(raw)
            for (i in 0 until a.length()) {
                val o = a.optJSONObject(i) ?: continue
                out.add(SessionRec(o.optLong("s"), o.optLong("e"),
                    o.optInt("m").coerceAtLeast(0), o.optString("t", "Focus"),
                    o.optString("sub"), o.optBoolean("man")))
            }
        } catch (_: Exception) { quarantine(c, "historyJson", raw) }
        return out
    }
    /** Add a history record; with [creditId] it is stored once only. */
    @Synchronized fun addHistory(c: Context, r: SessionRec, creditId: String = "") {
        val raw = getStr(c, "historyJson", "[]")
        val entries = mutableListOf<JSONObject>()
        try {
            val a = JSONArray(raw)
            for (i in 0 until a.length()) a.optJSONObject(i)?.let { entries.add(it) }
        } catch (_: Exception) { quarantine(c, "historyJson", raw) }
        if (creditId.isNotEmpty() &&
            entries.any { it.optString("cid") == creditId }) return
        val o = JSONObject().put("s", r.start).put("e", r.end)
            .put("m", r.minutes.coerceAtLeast(0)).put("t", r.type)
            .put("sub", r.subject).put("man", r.manual)
        if (creditId.isNotEmpty()) o.put("cid", creditId)
        entries.add(0, o)
        val a = JSONArray(); entries.take(500).forEach { a.put(it) }
        p(c).edit().putString("historyJson", a.toString()).commit()
    }
    fun subjectMinutes(c: Context): Map<String, Int> {
        val m = mutableMapOf<String, Int>()
        val raw = getStr(c, "subjectMinJson", "{}")
        try {
            val o = JSONObject(raw)
            o.keys().forEach { k ->
                if (!k.startsWith("_")) m[k] = o.optInt(k).coerceAtLeast(0)
            }
        } catch (_: Exception) { quarantine(c, "subjectMinJson", raw) }
        return m
    }
    fun addSubjectMinutes(c: Context, name: String, min: Int) {
        val m = subjectMinutes(c).toMutableMap()
        m[name] = (m[name] ?: 0) + min.coerceAtLeast(0)
        val o = JSONObject(); m.forEach { o.put(it.key, it.value) }
        setStr(c, "subjectMinJson", o.toString())
    }
    fun streak(c: Context): Int {
        var s = 0; val cal = Calendar.getInstance()
        if (dailyMs(c, dayKey(cal.timeInMillis), true) < 10 * 60000) cal.add(Calendar.DATE, -1)
        while (dailyMs(c, dayKey(cal.timeInMillis), true) >= 10 * 60000) { s++; cal.add(Calendar.DATE, -1); if (s > 3650) break }
        return s
    }
    fun bumpStreak(c: Context) { setInt(c, "streakCache", streak(c)) }

    // ---- Exam countdown: one shared calculation (audit #19) ----
    fun examDateMs(c: Context): Long =
        try { study(c).getLong("examDateMs", 0) } catch (_: Exception) { 0L }
    /** Calendar days left, or null when no exam date is set. */
    fun examDaysLeft(c: Context, nowMs: Long = System.currentTimeMillis()): Int? {
        val exam = examDateMs(c)
        return if (exam <= 0) null else BlockOnLogic.examDaysLeft(exam, nowMs)
    }

    /**
     * Prune stale prefs keys (audit #47), at most once a day: old
     * open-counts, finished cycle states, pause cooldowns, very old
     * daily totals and dead routine-alarm bookkeeping.
     */
    @Synchronized fun pruneOldPrefs(c: Context) {
        val today = dayKey(System.currentTimeMillis())
        if (getStr(c, "lastPruneDay") == today) return
        try {
            val cutoffDay = dayKey(System.currentTimeMillis() - 400L * 86400000L)
            val e = p(c).edit()
            val limited = limits(c).keys
            for (k in p(c).all.keys.toList()) {
                when {
                    k.startsWith("opens_") && k.removePrefix("opens_") != today ->
                        e.remove(k)
                    k.startsWith("pauseCooldown_") -> {
                        val until = getLong(c, k)
                        if (until <= System.currentTimeMillis()) e.remove(k)
                    }
                    k.startsWith("cycle_app_") -> {
                        val pkg = limited.firstOrNull {
                            "cycle_app_" + it.replace(Regex("[^A-Za-z0-9]"), "_") == k
                        }
                        if (pkg == null) e.remove(k)
                    }
                    k.startsWith("focusDaily_") &&
                        k.removePrefix("focusDaily_") < cutoffDay -> e.remove(k)
                }
            }
            e.putString("lastPruneDay", today).apply()
            val se = study(c).edit()
            for (k in study(c).all.keys.toList()) {
                if (k.startsWith("daily_") && k.removePrefix("daily_") < cutoffDay)
                    se.remove(k)
            }
            se.apply()
        } catch (_: Exception) {}
    }
    // ---- PIN: salted, iterated hash (audit #44) ----
    // Stored as "v2$<saltHex>$<iterations>$<hashHex>". Legacy unsalted
    // SHA-256 hashes still verify once and are migrated on success.
    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
    private fun hexBytes(hex: String): ByteArray? = try {
        ByteArray(hex.length / 2) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    } catch (_: Exception) { null }
    private fun pinDigest(pin: String, salt: ByteArray, iterations: Int): String {
        var digest = MessageDigest.getInstance("SHA-256")
            .digest(salt + "blockon4:$pin".toByteArray(Charsets.UTF_8))
        repeat((iterations - 1).coerceAtLeast(0)) {
            digest = MessageDigest.getInstance("SHA-256").digest(digest + salt)
        }
        return digest.joinToString("") { "%02x".format(it) }
    }
    /** Legacy hash, kept only to verify/migrate old PINs. */
    fun hashPin(pin: String): String = sha256Hex("blockon4:$pin".toByteArray())
    fun pinHash(c: Context) = getStr(c, "settingsPinHash")
    fun setPin(c: Context, pin: String) {
        if (pin.isEmpty()) { setStr(c, "settingsPinHash", ""); return }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iterations = 20000
        val saltHex = salt.joinToString("") { "%02x".format(it) }
        setStr(c, "settingsPinHash",
            "v2\$$saltHex\$$iterations\$${pinDigest(pin, salt, iterations)}")
    }
    fun checkPin(c: Context, pin: String): Boolean {
        val stored = pinHash(c)
        if (stored.isEmpty() || pin.isEmpty()) return false
        if (stored.startsWith("v2$")) {
            val parts = stored.split("$")
            if (parts.size != 4) return false
            val salt = hexBytes(parts[1]) ?: return false
            val iterations = parts[2].toIntOrNull()?.coerceIn(1, 200000) ?: return false
            val candidate = pinDigest(pin, salt, iterations)
            return MessageDigest.isEqual(
                candidate.toByteArray(), parts[3].toByteArray())
        }
        // Legacy unsalted hash: verify, then migrate to salted v2.
        val ok = MessageDigest.isEqual(
            hashPin(pin).toByteArray(), stored.toByteArray())
        if (ok) setPin(c, pin)
        return ok
    }

    /**
     * Full reset. Refused (returns false, changes nothing) while a
     * session/routine lock is running (audit #6).
     */
    @Synchronized fun resetAll(c: Context): Boolean {
        if (editLocked(c)) return false
        cancelSessionAlarm(c)
        p(c).edit().clear().commit(); study(c).edit().clear().commit()
        synchronized(this) {
            bagCacheRaw = null; sitesCacheRaw = null; limitsCacheRaw = null
            openLimitsCacheRaw = null; routinesCacheRaw = null
        }
        FocusService.stop(c); FloatingTimerService.sync(c)
        TaskScheduler.scheduleAll(c); Features433.onBoot(c)
        Pinned.scheduleAll(c) // off after reset: cancels Shower/Water
        return true
    }

    // Keys that must never leave or enter via a backup: PIN, live
    // session/lock state, emergency state, transient UI state and
    // pending credits/congrats. A crafted backup cannot set a PIN,
    // start a lock, or resurrect a session (audit #7).
    private val backupExcludedKeys = setOf(
        "settingsPinHash", "sessionStartMs", "sessionEndMs",
        "sessionStartElapsedMs", "sessionDurationMs", "sessionMinutes",
        "sessionStudy", "sessionSubject", "sessionPomodoro",
        "sessionPaused", "sessionPausedAt", "pomoCycle", "pomoBreak",
        "pomodoroBreak", "studyFocusOn", "studyTimerRunning",
        "studyTimerStartedAtMs", "studyTimerStartedElapsedMs",
        "studyTimerAccumulatedMs", "studyTimerSegmentsJson",
        "emergencyWeek", "emergencyUsed", "emergencyUntilMs", "sleepEmergencyUntilMs",
        "dailyEmergencyDay", "dailyEmergencyUntilMs", "weeklyEmergencyWeek",
        "sessionFinishedPending", "lastSessionFinishedMinutes",
        "lastSessionFinishedEndMs", "lastSessionFinishedAtMs",
        "routineFinishedPending", "routineFinishedName",
        "routineCongratsJson", "activeRoutinesJson", "lastRoutineName",
        "pendingCreditsJson", "ownForeground", "routineAlarmSlots",
        "lastPruneDay", "tablePomoRunning", "tablePomoPaused",
        "tablePomoEndsAtMs", "tablePomoRemainingMs", "tablePomoStudyHeld",
        "lockedStudySessionEndMs", "lockedStudyStartMs",
        "suppressNextSessionCongrats",
        // Live Shower/Water/task-lock/pause state and spent keys:
        // a backup must not resurrect a lock or refill emergency keys.
        "pinShowerUntilMs", "pinShowerOwnSession", "pinShowerSessionEndMs",
        "pinShowerKeyWeek", "pinShowerKeyUsed", "pinWaterDay",
        "pinWaterCount", "pinWaterNextMs",
        "taskLockTaskId", "taskLockDateKey", "taskLockUntilMs",
        "urgeLockHabitId", "urgeLockUntilMs", "habitPinHash",
        "pauseGuardPkg", "pauseGuardUntilMs",
        // PIN-reset wait: a crafted backup must not make the 24h
        // forgot-PIN wait already over. Streak-freeze days are spent
        // credits, not settings. Live foreground flags likewise.
        "pinResetAt", "f433_streakFreezeDays",
        "tableTimerFg", "studyTimerOnly"
    )
    // Excluded keys that must also SURVIVE a restore on this phone:
    // wiping them would refill emergency/shower keys, erase the
    // PIN-reset / turn-off waits and cycle accounting, or lose a
    // pending congratulations/credit. Live session/timer state is
    // excluded but cleared (the restore stops it).
    private val backupPreservedKeys = setOf(
        "settingsPinHash", "pinResetAt",
        "emergencyWeek", "emergencyUsed", "emergencyUntilMs",
        "sleepEmergencyUntilMs", "dailyEmergencyDay",
        "dailyEmergencyUntilMs", "weeklyEmergencyWeek",
        "pinShowerKeyWeek", "pinShowerKeyUsed",
        "pinWaterDay", "pinWaterCount", "pinWaterNextMs",
        "sessionFinishedPending", "lastSessionFinishedMinutes",
        "lastSessionFinishedEndMs", "lastSessionFinishedAtMs",
        "routineFinishedPending", "routineFinishedName",
        "routineCongratsJson", "pendingCreditsJson",
        "ownForeground", "tableTimerFg", "f433_streakFreezeDays",
        "f433_blockLast", "f433_blockAt", "f433_flipLastAt"
    )
    private fun backupKeyPreserved(k: String): Boolean =
        k in backupPreservedKeys || k.startsWith("pauseCooldown_") ||
            k.startsWith("offWait_") || k.startsWith("opens_") ||
            k.startsWith("cycle_")
    private fun backupKeyExcluded(k: String): Boolean =
        k in backupExcludedKeys || k.startsWith("pauseCooldown_") || k.startsWith("offWait_") ||
            k.startsWith("opens_") || k.startsWith("cycle_") ||
            k.startsWith("taskLive") || k == "f433_blockLast" ||
            k == "f433_blockAt" || k == "f433_flipLastAt" ||
            k.endsWith(".corrupt")
    fun exportJson(c: Context): String {
        val root = JSONObject(); root.put("app", "BlockOn"); root.put("version", 4)
        val o = JSONObject()
        p(c).all.forEach { (k, v) ->
            if (!backupKeyExcluded(k)) o.put(k, when (v) {
                is Set<*> -> JSONArray(v.toList()); else -> v
            })
        }
        root.put("prefs", o)
        val s = JSONObject()
        study(c).all.forEach { (k, v) -> if (!backupKeyExcluded(k)) s.put(k, v) }
        root.put("study", s)
        return root.toString(2)
    }
    /**
     * Import a backup: EVERYTHING is validated before anything is
     * cleared (audit #7), types are coerced to each key's real type
     * (a JSON Long for an Int key can no longer crash getInt), and
     * PIN/session/lock keys are dropped. Refused while locked.
     */
    @Synchronized fun importJson(c: Context, text: String): Boolean {
        if (editLocked(c)) return false
        if (text.length > 5_000_000) return false
        return try {
            val root = JSONObject(text)
            if (root.optString("app") != "BlockOn") return false
            val prefsObj = root.optJSONObject("prefs") ?: return false
            val studyObj = root.optJSONObject("study") ?: JSONObject()
            if (prefsObj.length() > 2000 || studyObj.length() > 5000) return false

            val intKeys = setOf(
                "dailyGoalMin", "examName", "floatingX", "floatingY",
                "focusMinutes", "onboardStep", "pomoCycles", "pomoFocus",
                "pomoLong", "pomoLongEvery", "pomoShort", "streakCache",
                "cycleAllowMin", "cycleBlockMin", "cycleCapMin",
                "appCycleUseMin", "appCyclePauseMin", "reelsCycleUseMin",
                "reelsCyclePauseMin", "reelsCycleCapMin", "tablePomoCycle",
                "sessionStudySavedMin", "tablePomoStudySavedMin"
            ) - "examName"
            val longKeys = setOf("examDateMs", "supportCardAt")
            val boolKeys = setOf(
                "appCycleOn", "cycleOn", "diveStrict", "haptics",
                "inboxWelcome480", "onboardDone", "pauseOn", "pomoAppsOpenBreak",
                "reelsBlock", "reelsCycleOn", "remindDone", "remindRoutine",
                "sessionStrict", "studyStrict", "websiteBlock",
                "tasksSeededV1", "taskAlertSound", "taskAlertVibrate",
                "f433_revisionOn", "f433_morningOn", "f433_windDownOn",
                "f433_flipOn", "f433_streakFreezeAuto"
            )
            val setKeys = setOf(
                "bagApps", "nonSleepRoutineIds",
                "pauseApps", "sleepRoutineIds", "websites"
            )
            val jsonKeys = setOf(
                "historyJson", "inboxJson", "limitsJson", "openLimitsJson",
                "routinesJson", "subjectMinJson", "subjectsJson",
                "tasksJson", "f433_revisions"
            )
            // Validate + coerce into (key, value) lists first.
            fun validate(o: JSONObject, studyFile: Boolean):
                    List<Pair<String, Any>>? {
                val out = mutableListOf<Pair<String, Any>>()
                val keys = o.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k.isBlank() || k.length > 128) return null
                    if (backupKeyExcluded(k)) continue
                    val v = o.get(k)
                    when {
                        k in setKeys -> {
                            if (v !is JSONArray) return null
                            val set = mutableSetOf<String>()
                            for (i in 0 until v.length()) {
                                val item = v.opt(i)
                                if (item !is String || item.length > 256) return null
                                set.add(item)
                            }
                            out.add(k to if (k == "bagApps") set.take(4).toSet() else set)
                        }
                        k in boolKeys -> {
                            if (v !is Boolean) return null
                            out.add(k to v)
                        }
                        k in intKeys -> {
                            val n = when (v) {
                                is Number -> v.toLong()
                                is String -> v.toLongOrNull() ?: return null
                                else -> return null
                            }
                            out.add(k to n.coerceIn(
                                Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong()).toInt())
                        }
                        k in longKeys || k.startsWith("daily_") ||
                            k.startsWith("focusDaily_") -> {
                            // Daily totals are stored as strings.
                            if (k.startsWith("daily_") || k.startsWith("focusDaily_")) {
                                if (v !is String || v.length > 4096) return null
                                out.add(k to v)
                            } else {
                                val n = when (v) {
                                    is Number -> v.toLong()
                                    is String -> v.toLongOrNull() ?: return null
                                    else -> return null
                                }
                                out.add(k to n)
                            }
                        }
                        k in jsonKeys -> {
                            if (v !is String || v.length > 2_000_000) return null
                            // Must parse as the right JSON shape.
                            try {
                                if (k.endsWith("Json") && (k == "limitsJson" ||
                                        k == "openLimitsJson" ||
                                        k == "subjectMinJson")) JSONObject(v)
                                else JSONArray(v)
                            } catch (_: Exception) { return null }
                            out.add(k to v)
                        }
                        v is Boolean -> out.add(k to v)
                        v is Int -> out.add(k to v)
                        v is Long -> out.add(k to
                            if (v in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong())
                                v.toInt() else v)
                        v is Double -> {
                            if (v.isNaN() || v.isInfinite()) return null
                            out.add(k to if (v % 1.0 == 0.0 &&
                                    v in Int.MIN_VALUE.toDouble()..Int.MAX_VALUE.toDouble())
                                v.toInt() else v.toFloat())
                        }
                        v is String -> {
                            if (v.length > 2_000_000) return null
                            out.add(k to v)
                        }
                        v is JSONArray -> {
                            val set = mutableSetOf<String>()
                            for (i in 0 until v.length()) {
                                val item = v.opt(i)
                                if (item !is String) return null
                                set.add(item)
                            }
                            out.add(k to set)
                        }
                        else -> return null
                    }
                }
                return out
            }
            val prefsEntries = validate(prefsObj, false) ?: return false
            val studyEntries = validate(studyObj, true) ?: return false

            // All valid: now swap. Excluded keys on THIS phone are
            // preserved as-is: clearing them would refill emergency /
            // shower keys and erase the PIN-reset wait, and a backup
            // must never set the PIN or resurrect a lock.
            val keepPrefs = p(c).all.filterKeys { backupKeyPreserved(it) }
            val keepStudy = study(c).all.filterKeys { backupKeyPreserved(it) }
            fun restore(pref: SharedPreferences,
                        entries: List<Pair<String, Any>>): Boolean {
                val e = pref.edit().clear()
                entries.forEach { (k, v) ->
                    when (v) {
                        is Boolean -> e.putBoolean(k, v)
                        is Int -> e.putInt(k, v)
                        is Long -> e.putLong(k, v)
                        is Float -> e.putFloat(k, v)
                        is String -> e.putString(k, v)
                        is Set<*> -> e.putStringSet(k,
                            v.filterIsInstance<String>().toSet())
                    }
                }
                return e.commit()
            }
            if (!restore(p(c), prefsEntries)) return false
            if (!restore(study(c), studyEntries)) return false
            fun putKept(e: SharedPreferences.Editor, kept: Map<String, *>) {
                kept.forEach { (k, v) -> when (v) {
                    is Boolean -> e.putBoolean(k, v)
                    is Int -> e.putInt(k, v)
                    is Long -> e.putLong(k, v)
                    is Float -> e.putFloat(k, v)
                    is String -> e.putString(k, v)
                    is Set<*> -> e.putStringSet(k, v.filterIsInstance<String>().toSet())
                } }
            }
            val se = study(c).edit(); putKept(se, keepStudy); se.commit()
            val e = p(c).edit()
            putKept(e, keepPrefs)
            e.putBoolean("sessionStrict", true)
                .putBoolean("sessionPaused", false)
                .putBoolean("pomoBreak", false)
                .putBoolean("pomodoroBreak", false)
                .putBoolean("studyFocusOn", false)
                // Timer is stopped by the restore, so timer-only ends
                // too (a stale flag would suppress a future lock).
                .putBoolean("studyTimerOnly", false)
                .putBoolean("studyTimerRunning", false)
            e.commit()
            synchronized(this) {
                bagCacheRaw = null; sitesCacheRaw = null; limitsCacheRaw = null
                openLimitsCacheRaw = null; routinesCacheRaw = null
            }
            scheduleRoutines(c)
            TaskScheduler.scheduleAll(c); Features433.onBoot(c)
            Pinned.scheduleAll(c, resetWater = true)
            FocusService.stop(c); FloatingTimerService.sync(c)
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
    private val labelCache = mutableMapOf<String, String>()
    fun label(c: Context, pkg: String): String = synchronized(labelCache) {
        labelCache[pkg]?.let { return@synchronized it }
        val v = try {
            c.packageManager.getApplicationLabel(
                c.packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (_: Exception) { pkg }
        if (labelCache.size > 256) labelCache.clear()
        labelCache[pkg] = v; v
    }
    private val iconCache = mutableMapOf<String, Drawable?>()
    fun icon(c: Context, pkg: String): Drawable? = synchronized(iconCache) {
        // Cache strictly by package, but never hand out the shared
        // cached Drawable itself: AndroidView/ImageView can keep or
        // mutate drawable state, which made one app show another
        // app's icon in shifting lists. Each caller gets its own copy.
        if (iconCache.size > 64) iconCache.clear()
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
    /**
     * Current foreground app from UsageStats. Independent of the
     * accessibility window list, which some OEMs return empty/rootless
     * for the launcher — that hole let Home stay open during a lock.
     * Two tiers (audit #5): a recent-events window first; if that is
     * empty (app already open long before the lock started), a wide
     * window that tracks foreground/background pairs, throttled so
     * the watchdog cannot hammer UsageStats on a 3GB phone.
     */
    @Volatile private var fgCachePkg = ""
    @Volatile private var fgCacheAt = 0L
    @Volatile private var fgWideAt = 0L
    fun foregroundByUsage(c: Context): String {
        val now = System.currentTimeMillis()
        if (now - fgCacheAt < 400) return fgCachePkg
        val usm = try { c.getSystemService(UsageStatsManager::class.java) }
            catch (_: Exception) { null } ?: return ""
        fun scan(fromMs: Long): String {
            var pkg = ""
            try {
                val events = usm.queryEvents(fromMs, now)
                val e = UsageEvents.Event()
                var guard = 0
                while (events.hasNextEvent() && guard++ < 20000) {
                    events.getNextEvent(e)
                    val ep = e.packageName ?: continue
                    if (ep.isEmpty()) continue
                    when (e.eventType) {
                        UsageEvents.Event.MOVE_TO_FOREGROUND,
                        UsageEvents.Event.ACTIVITY_RESUMED -> pkg = ep
                        UsageEvents.Event.MOVE_TO_BACKGROUND,
                        UsageEvents.Event.ACTIVITY_PAUSED,
                        UsageEvents.Event.ACTIVITY_STOPPED ->
                            if (ep == pkg) pkg = ""
                    }
                }
            } catch (_: Exception) {}
            return pkg
        }
        var pkg = scan(now - 15000)
        if (pkg.isEmpty() && now - fgWideAt >= 2000) {
            fgWideAt = now
            pkg = scan(now - 2 * 3600000L)
            // No "most recently used today" guess: a stale Bag app
            // guessed as foreground masked real offenders (video
            // bug). Unknown foreground stays unknown -> fail-closed.
        }
        fgCachePkg = pkg; fgCacheAt = now
        return pkg
    }
    private val usageCache = mutableMapOf<String, Pair<Long, Long>>()
    /**
     * Today's foreground ms for [pkg], or -1 when Usage access is off
     * (unknown — callers must not treat that as "0 used", audit #22).
     */
    fun usageTodayMs(c: Context, pkg: String): Long {
        if (!Perms.usage(c)) return -1L
        val nowMs = System.currentTimeMillis()
        synchronized(usageCache) {
            usageCache[pkg]?.let { (at, v) ->
                if (nowMs - at < 4000) return v
            }
        }
        val v = try {
            val usm = c.getSystemService(UsageStatsManager::class.java) ?: return -1L
            val cal = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0) }
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, cal.timeInMillis, System.currentTimeMillis())
                .filter { it.packageName == pkg }.sumOf { it.totalTimeInForeground }
        } catch (_: Exception) { -1L }
        synchronized(usageCache) {
            if (usageCache.size > 64) usageCache.clear()
            usageCache[pkg] = nowMs to v
        }
        return v
    }
    /** Today's foreground ms for every package, one UsageStats query
     *  (app pickers sort most-used first). Empty when Usage access is
     *  off — pickers then keep their alphabetical order, no fake 0s. */
    fun usageTodayByPkg(c: Context): Map<String, Long> {
        if (!Perms.usage(c)) return emptyMap()
        return try {
            val usm = c.getSystemService(UsageStatsManager::class.java)
                ?: return emptyMap()
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }
            val out = mutableMapOf<String, Long>()
            usm.queryUsageStats(UsageStatsManager.INTERVAL_DAILY,
                cal.timeInMillis, System.currentTimeMillis())
                .forEach { st ->
                    if (st.totalTimeInForeground > 0)
                        out[st.packageName] = (out[st.packageName] ?: 0L) +
                            st.totalTimeInForeground
                }
            out
        } catch (_: Exception) { emptyMap() }
    }
    /** [apps] most-used-today first (ties alphabetical), each paired
     *  with today's foreground ms (0 = unused today / no access). */
    fun byUsageToday(c: Context, apps: List<AppInfo>): List<Pair<AppInfo, Long>> {
        val usage = usageTodayByPkg(c)
        return apps.map { it to (usage[it.pkg] ?: 0L) }
            .sortedWith(compareByDescending<Pair<AppInfo, Long>> { it.second }
                .thenBy { it.first.label.lowercase() })
    }
    // ---- Screen time (Stats) ----
    // Real foreground time from UsageEvents pairs, cached for a
    // minute per period. Call off the main thread for Week/Month.
    // Returns null when Usage access is off (never fake numbers).
    private val screenCache = mutableMapOf<String, Pair<Long, List<ScreenApp>>>()
    fun screenTime(c: Context, days: Int): List<ScreenApp>? {
        if (!Perms.usage(c)) return null
        val key = "d$days"
        val now = System.currentTimeMillis()
        synchronized(screenCache) {
            screenCache[key]?.let { (at, v) -> if (now - at < 60000) return v }
        }
        val start = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            add(Calendar.DATE, -(days - 1).coerceAtLeast(0))
        }.timeInMillis
        val v = screenTimeRange(c, start, now) ?: return null
        synchronized(screenCache) {
            if (screenCache.size > 8) screenCache.clear()
            screenCache[key] = now to v
        }
        return v
    }
    /** Foreground ms per app in [fromMs, toMs], top first. */
    fun screenTimeRange(c: Context, fromMs: Long, toMs: Long): List<ScreenApp>? {
        if (!Perms.usage(c)) return null
        val usm = try { c.getSystemService(UsageStatsManager::class.java) }
            catch (_: Exception) { null } ?: return null
        val totals = mutableMapOf<String, Long>()
        var current = ""
        var since = 0L
        fun close(at: Long) {
            if (current.isNotEmpty() && at > since)
                totals[current] = (totals[current] ?: 0L) + (at - since)
            current = ""; since = 0L
        }
        try {
            val events = usm.queryEvents(fromMs, toMs)
            val e = UsageEvents.Event()
            var guard = 0
            while (events.hasNextEvent() && guard++ < 300000) {
                events.getNextEvent(e)
                val pkg = e.packageName ?: continue
                if (pkg.isEmpty()) continue
                when (e.eventType) {
                    UsageEvents.Event.MOVE_TO_FOREGROUND,
                    UsageEvents.Event.ACTIVITY_RESUMED -> {
                        if (pkg != current) { close(e.timeStamp); current = pkg; since = e.timeStamp }
                    }
                    UsageEvents.Event.MOVE_TO_BACKGROUND,
                    UsageEvents.Event.ACTIVITY_PAUSED,
                    UsageEvents.Event.ACTIVITY_STOPPED ->
                        if (pkg == current) close(e.timeStamp)
                }
            }
        } catch (_: Exception) { return null }
        close(toMs)
        return totals.entries
            .filter { (pkg, ms) -> ms >= 30000 && pkg != c.packageName &&
                !pkg.startsWith("com.android.systemui") &&
                !isLauncher(c, pkg) && !isKeyboard(c, pkg) }
            .sortedByDescending { it.value }
            .take(50)
            .map { (pkg, ms) -> ScreenApp(pkg, label(c, pkg), ms) }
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
    /** TWA / PWA-wrapper package (e.g. app.pages.mcqix.twa): the app
     *  itself runs inside a browser, so its foreground package may be
     *  Chrome/a custom tab instead of the wrapper. */
    fun isTwaLike(pkg: String): Boolean {
        val p = pkg.lowercase()
        return p.endsWith(".twa") || ".twa." in p || p.endsWith(".pwa")
    }
    /**
     * Is [pkg] allowed as a Bag app? Bag fully usable except Sleep
     * (audit #28), including the MCQix-in-Bag case: a PWA/TWA in the
     * Bag (or a browser in the Bag) makes the hosting browser exempt,
     * because the PWA's foreground package IS the browser. Trade-off,
     * documented: with a TWA/browser in the Bag, that browser is
     * usable during a lock — that is what "Bag fully usable" means
     * for a web app. Sleep never uses this exemption.
     */
    fun isBagExempt(c: Context, pkg: String, bag: Set<String> = Prefs.bag(c)): Boolean {
        // User design: during a strict lock a Bag app is exempt
        // ONLY when launched from the block/focus page (token).
        // Same app tapped on Home/Recents -> not exempt -> focus
        // page. Emergency window frees the session, token not
        // needed there.
        // Emergency frees only its Focus session: Task/Namaz and
        // a routine covering this package still need the token
        // (which cannot be earned on their lock pages).
        val strict = ((Prefs.sessionBlockingNow(c) ||
            Prefs.studyFocusBlocking(c)) &&
            !Prefs.dailyEmergencyUnlocked(c)) ||
            Prefs.taskLockActive(c) || Prayer.locked(c) ||
            Prefs.routineBlocking(c, pkg) != null
        if (pkg in bag) return !strict || Prefs.bagLaunchAllowed(c, pkg)
        // A browser in the Bag exempts ONLY itself (exact match
        // above); a TWA/PWA in the Bag exempts only the browser
        // that hosts it. Any-browser-exempts-all was a bypass.
        if (bag.isEmpty() || !isBrowser(c, pkg)) return false
        if (bag.none { isTwaLike(it) }) return false
        val def = try {
            val i = android.content.Intent(android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse("https://example.com"))
            c.packageManager.resolveActivity(i, 0)?.activityInfo?.packageName
        } catch (_: Exception) { null }
        return pkg == def && (!strict ||
            bag.any { isTwaLike(it) && Prefs.bagLaunchAllowed(c, it) })
    }
    /**
     * A blocked host that belongs to a Bag web app is never
     * website-blocked: host tokens matching a Bag package/label token
     * (mcqix.pages.dev vs app.pages.mcqix.twa / label "MCQix").
     */
    fun bagHostExempt(c: Context, host: String,
                      bag: Set<String> = Prefs.bag(c)): Boolean {
        if (bag.isEmpty()) return false
        val h = Prefs.normalizeSite(host)
        val hostTokens = h.split(".").filter { it.length >= 3 }.toSet()
        if (hostTokens.isEmpty()) return false
        return bag.any { pkg ->
            val pkgTokens = pkg.lowercase().split(".")
                .filter { it.length >= 3 && it !in setOf("com", "app", "apps", "twa", "pwa", "android", "pages", "dev") }
                .toSet()
            val labelTokens = label(c, pkg).lowercase()
                .split(Regex("[^a-z0-9]+")).filter { it.length >= 3 }.toSet()
            // A distinctive token (not a generic host word) in common.
            (pkgTokens + labelTokens).any { it in hostTokens }
        }
    }
    /**
     * Surfaces that can delete BlockOn or switch its permissions off:
     * Settings, uninstallers, permission screens, OEM security /
     * phone managers and app stores (audit #10: Huawei Phone Manager
     * com.huawei.systemmanager, AppGallery, Honor equivalents).
     */
    fun isEscapePackage(pkg: String): Boolean {
        val p = pkg.lowercase()
        return p in escapePkgs || p.endsWith(".settings") ||
            p.contains("packageinstaller") || p.contains("uninstall") ||
            p.contains("permissioncontroller") || p.contains("securitycenter") ||
            p.contains("systemmanager") || p.contains("appmanager") ||
            p.contains("devicecare") || p.contains("phonemanager") ||
            p.contains("safecenter") || p.contains("permissionmanager")
    }
    private val escapePkgs = setOf(
        "com.android.settings", "com.google.android.settings",
        "com.samsung.android.settings", "com.miui.securitycenter",
        "com.huawei.systemmanager", "com.hihonor.systemmanager",
        "com.honor.systemmanager", "com.huawei.appmarket",
        "com.hihonor.appmarket", "com.honor.appmarket",
        "com.huawei.securitycenter", "com.hihonor.securitycenter",
        "com.android.vending", "com.sec.android.app.samsungapps",
        "com.xiaomi.market", "com.oppo.market", "com.heytap.market",
        "com.vivo.appstore", "com.bbk.appstore", "com.transsion.store",
        "com.samsung.android.lool", "com.samsung.android.sm",
        "com.coloros.safecenter", "com.oppo.safe",
        "com.vivo.permissionmanager", "com.iqoo.secure",
        "com.transsion.phonemanager", "com.transsion.security",
        "com.motorola.ccc.devicemanagement", "com.asus.mobilemanager",
        "com.oneplus.security", "com.realme.securitycenter"
    )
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
        "com.huawei.android.launcher", "com.hihonor.android.launcher",
        "com.honor.android.launcher", "com.oneplus.launcher",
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
        "com.transsion.phoenix", "com.huawei.browser", "com.hihonor.browser",
        "com.honor.browser", "com.mi.globalbrowser",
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
    /** Switched on in Settings (the toggle), whether or not the
     *  service process is actually bound and ticking. */
    fun accessibility(c: Context): Boolean {
        // Authoritative list first (EMUI sometimes returns the secure
        // setting in a flattened form the split below would miss).
        try {
            val am = c.getSystemService(
                android.view.accessibility.AccessibilityManager::class.java)
            val list = am?.getEnabledAccessibilityServiceList(
                android.accessibilityservice.AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            if (list != null && list.any {
                    it.resolveInfo.serviceInfo.packageName == c.packageName })
                return true
        } catch (_: Exception) {}
        val enabled = Settings.Secure.getString(c.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabled.split(":").any {
            it.substringBefore("/").trim() == c.packageName
        }
    }
    /** On AND alive: the service watchdog heartbeats every tick
     *  (<=3s even idle), so a stale heartbeat means EMUI killed or
     *  froze it while the Settings toggle still says on. A short
     *  grace after process start covers the bind delay on open. */
    fun accessibilityAlive(c: Context): Boolean {
        if (!accessibility(c)) return false
        val now = System.currentTimeMillis()
        if (now - BlockerHeartbeat.at < 6000L) return true
        return BlockerHeartbeat.at == 0L &&
            now - BlockerHeartbeat.processStartAt < 6000L
    }
    @Volatile private var usageCacheAt = 0L
    @Volatile private var usageCacheVal = false
    fun usage(c: Context): Boolean {
        val now = System.currentTimeMillis()
        if (now - usageCacheAt < 5000) return usageCacheVal
        val v = usageUncached(c)
        usageCacheAt = now; usageCacheVal = v
        return v
    }
    private fun usageUncached(c: Context): Boolean {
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
    fun showWater(c: Context, text: String) {
        channel(c)
        val pi = PendingIntent.getActivity(c, 9104,
            Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val drank = PendingIntent.getBroadcast(c, 9105,
            Intent(c, PinnedReceiver::class.java)
                .setAction("com.miskatul.blockon.PIN_WATER_DRANK"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, "blockon_alerts")
            .setSmallIcon(R.drawable.ic_stat_blockon)
            .setColor(Ocean.Orange.toArgb())
            .setContentTitle("Drink water").setContentText(text)
            .setContentIntent(pi).setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .addAction(0, "I drink", drank).build()
        try { c.getSystemService(NotificationManager::class.java)
            ?.notify(9104, n) } catch (_: Exception) {}
    }
    /** BAL-exempt block launch when overlay permission is off:
     *  EMUI blocks background startActivity, a full-screen-intent
     *  notification still brings the lock screen forward. */
    fun fullScreenBlock(c: Context) {
        channel(c)
        val reason = when {
            Prefs.sleepLocked(c) || Prefs.routineActiveNow(c) != null -> "routine"
            Prefs.sessionEnd(c) > 0 -> "session"
            else -> "study"
        }
        val target = when {
            Prefs.taskLockActive(c) -> Intent(c, TaskAlertActivity::class.java)
                .putExtra("taskId", Prefs.getStr(c, "taskLockTaskId"))
                .putExtra("dateKey", Prefs.getStr(c, "taskLockDateKey"))
                .putExtra("firedAtMs", Prefs.taskLockFiredAtMs(c)
                    .takeIf { it > 0 } ?: System.currentTimeMillis())
            Prayer.locked(c) -> Intent(c, PrayerLockActivity::class.java)
            else -> Intent(c, BlockActivity::class.java)
                .putExtra("reason", reason).putExtra("key", c.packageName)
        }
        val pi = PendingIntent.getActivity(c, 9106, target
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(c, "blockon_alerts")
            .setSmallIcon(R.drawable.ic_stat_blockon)
            .setColor(Ocean.Orange.toArgb())
            .setContentTitle("BlockOn focus")
            .setContentText("Focus mode on. Tap to return.")
            .setContentIntent(pi).setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setFullScreenIntent(pi, true)
            .build()
        try { c.getSystemService(NotificationManager::class.java)
            ?.notify(9106, n) } catch (_: Exception) {}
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
        return NotificationCompat.Builder(c, "blockon").setSmallIcon(R.drawable.ic_stat_blockon).setColor(Ocean.Orange.toArgb())
            .setContentTitle("BlockOn focus").setContentText(text).setContentIntent(pi).setOngoing(true).build()
    }
}

fun fmtMin(min: Int): String = when {
    min < 60 -> "$min min"
    min % 60 == 0 -> "${min / 60}h"
    else -> "${min / 60}h ${min % 60}m"
}
fun fmtMs(ms: Long): String = fmtMin((ms / 60000).toInt())
fun clock(ms: Long): String = SimpleDateFormat("h:mm a", Locale.US).format(Date(ms))
