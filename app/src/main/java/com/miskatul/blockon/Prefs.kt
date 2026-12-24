package com.miskatul.blockon

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

data class Routine(
    var name: String,
    var days: MutableSet<Int>, // Calendar.DAY_OF_WEEK: 1=Sun .. 7=Sat
    var startMin: Int,
    var endMin: Int,
    var on: Boolean
)

object Prefs {
    const val DONATION_NUMBER = "01788576615"
    const val MAX_BAG = 4
    const val MAX_ROUTINES = 5
    const val MAX_CUSTOM_MIN = 480

    // tick() event flags
    const val EV_NONE = 0
    const val EV_COMPLETED = 1
    const val EV_BREAK_START = 2
    const val EV_BLOCK_START = 4

    private fun p(c: Context) = c.getSharedPreferences("blockon", Context.MODE_PRIVATE)

    // ---------- Bag: Phone always, plus up to 4 chosen (Messages only if chosen) ----------
    fun bag(c: Context): MutableSet<String> {
        val phone = Apps.defaultPhonePackage(c)
        return (p(c).getStringSet("bag", emptySet()) ?: emptySet())
            .filter { it != phone }.take(MAX_BAG).toMutableSet()
    }

    fun setBag(c: Context, s: Set<String>) =
        p(c).edit().putStringSet("bag", s.take(MAX_BAG).toSet()).apply()

    /** Packages that stay open during a session besides the chosen bag. */
    fun alwaysAllowed(c: Context): Set<String> {
        val out = mutableSetOf(
            "com.android.systemui",
            "com.google.android.permissioncontroller",
            "com.android.permissioncontroller",
            "com.android.incallui",
            "com.android.server.telecom",
            "com.google.android.dialer",
            "com.android.dialer",
            "com.samsung.android.dialer",
            "com.android.settings"
        )
        Apps.defaultPhonePackage(c)?.let { out.add(it) }
        return out
    }

    fun isAllowedDuringSession(c: Context, pkg: String): Boolean =
        pkg == c.packageName || pkg in bag(c) || pkg in alwaysAllowed(c)

    // ---------- Blocked websites ----------
    fun websites(c: Context): MutableList<String> =
        (p(c).getStringSet("websites", emptySet()) ?: emptySet()).toMutableList().sorted().toMutableList()

    fun setWebsites(c: Context, l: List<String>) =
        p(c).edit().putStringSet("websites", l.map { normalizeSite(it) }.filter { it.isNotEmpty() }.toSet()).apply()

    fun normalizeSite(s: String): String = s.trim().lowercase(Locale.US)
        .removePrefix("https://").removePrefix("http://").removePrefix("www.")
        .substringBefore("/").substringBefore("?").trim()

    fun isBlockedSite(c: Context, host: String): Boolean {
        val h = normalizeSite(host)
        if (h.isEmpty()) return false
        return websites(c).any { h == it || h.endsWith(".$it") }
    }

    // ---------- Daily limits: pkg -> minutes per day ----------
    fun limits(c: Context): MutableMap<String, Int> {
        val out = mutableMapOf<String, Int>()
        try {
            val o = JSONObject(p(c).getString("limits", "{}") ?: "{}")
            val keys = o.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = o.optInt(k, 0)
            }
        } catch (_: Exception) { }
        return out
    }

    fun setLimit(c: Context, pkg: String, minutes: Int) {
        val map = limits(c)
        if (minutes <= 0) map.remove(pkg) else map[pkg] = minutes
        val o = JSONObject()
        for ((k, v) in map) o.put(k, v)
        p(c).edit().putString("limits", o.toString()).apply()
    }

    fun limitFor(c: Context, pkg: String): Int = limits(c)[pkg] ?: 0

    /** Minutes used today for pkg (UsageStats). -1 if usage access missing. */
    fun usedTodayMin(c: Context, pkg: String): Long = Apps.usedTodayMs(c, pkg) / 60_000L

    fun limitReached(c: Context, pkg: String): Boolean {
        val limit = limitFor(c, pkg)
        if (limit <= 0) return false
        if (pkg in alwaysAllowed(c)) return false
        val usedMs = Apps.usedTodayMs(c, pkg)
        return usedMs >= 0 && usedMs >= limit * 60_000L
    }

    fun limitLeftMin(c: Context, pkg: String): Long {
        val limit = limitFor(c, pkg)
        if (limit <= 0) return Long.MAX_VALUE
        val usedMs = Apps.usedTodayMs(c, pkg)
        if (usedMs < 0) return Long.MAX_VALUE
        return ((limit * 60_000L - usedMs) / 60_000L).coerceAtLeast(0)
    }

    // ---------- Session / Pomodoro ----------
    fun sessionUntil(c: Context) = p(c).getLong("sessionUntil", 0)
    fun sessionStart(c: Context) = p(c).getLong("sessionStart", 0)
    fun plannedFocusMin(c: Context) = p(c).getInt("plannedFocusMin", 0)
    fun pomoPhase(c: Context) = p(c).getString("pomoPhase", "") ?: ""
    fun pomoCyclesLeft(c: Context) = p(c).getInt("pomoCyclesLeft", 0)
    fun pomoBlockMin(c: Context) = p(c).getInt("pomoBlockMin", 25)
    fun pomoBreakMin(c: Context) = p(c).getInt("pomoBreakMin", 5)
    fun pendingWellDoneMin(c: Context) = p(c).getInt("pendingWellDoneMin", 0)
    fun clearWellDone(c: Context) = p(c).edit().putInt("pendingWellDoneMin", 0).apply()

    fun startSession(c: Context, minutes: Int) {
        val now = System.currentTimeMillis()
        p(c).edit()
            .putLong("sessionStart", now)
            .putLong("sessionUntil", now + minutes * 60_000L)
            .putInt("plannedFocusMin", minutes)
            .putString("pomoPhase", "")
            .putInt("pomoCyclesLeft", 0)
            .putInt("pendingWellDoneMin", 0)
            .putBoolean("sessionPaused", false)
            .apply()
        scheduleAlarms(c)
    }

    fun startPomodoro(c: Context, blockMin: Int, breakMin: Int, cycles: Int,
                      longBreakMin: Int = breakMin, longInterval: Int = 4) {
        val now = System.currentTimeMillis()
        p(c).edit()
            .putLong("sessionStart", now)
            .putLong("sessionUntil", now + blockMin * 60_000L)
            .putInt("plannedFocusMin", blockMin * cycles)
            .putString("pomoPhase", "block")
            .putInt("pomoCyclesLeft", cycles)
            .putInt("pomoBlockMin", blockMin)
            .putInt("pomoBreakMin", breakMin)
            .putInt("pomoLongBreakMin", longBreakMin)
            .putInt("pomoLongInterval", longInterval.coerceAtLeast(1))
            .putInt("pomoCyclesTotal", cycles)
            .putBoolean("sessionPaused", false)
            .putInt("pendingWellDoneMin", 0)
            .apply()
        scheduleAlarms(c)
    }

    private fun clearSession(c: Context) {
        p(c).edit()
            .putLong("sessionUntil", 0).putLong("sessionStart", 0)
            .putInt("plannedFocusMin", 0)
            .putString("pomoPhase", "").putInt("pomoCyclesLeft", 0)
            .apply()
    }

    /**
     * Advance pomodoro phases / finish expired sessions. End time is stored,
     * so this works after app kill and reboot. Returns EV_* flags.
     */
    fun tick(c: Context): Int {
        if (sessionPaused(c)) return EV_NONE
        val until = sessionUntil(c)
        if (until == 0L) { recordRoutineIfActive(c); return EV_NONE }
        val now = System.currentTimeMillis()
        if (now < until) return EV_NONE
        var events = EV_NONE
        var guard = 0
        while (sessionUntil(c) in 1..System.currentTimeMillis() && guard++ < 40) {
            val phase = pomoPhase(c)
            val left = pomoCyclesLeft(c)
            val end = sessionUntil(c)
            when {
                phase == "block" && left > 1 -> {
                    val completedCycles = (p(c).getInt("pomoCyclesTotal", left) - left + 1).coerceAtLeast(1)
                    val interval = p(c).getInt("pomoLongInterval", 4).coerceAtLeast(1)
                    val breakMin = if (completedCycles % interval == 0)
                        p(c).getInt("pomoLongBreakMin", pomoBreakMin(c)) else pomoBreakMin(c)
                    p(c).edit().putString("pomoPhase", "break")
                        .putLong("sessionUntil", end + breakMin * 60_000L).apply()
                    events = events or EV_BREAK_START
                }
                phase == "break" -> {
                    p(c).edit().putString("pomoPhase", "block")
                        .putInt("pomoCyclesLeft", left - 1)
                        .putLong("sessionUntil", end + pomoBlockMin(c) * 60_000L).apply()
                    events = events or EV_BLOCK_START
                }
                else -> {
                    val planned = plannedFocusMin(c)
                    addStats(c, planned.toLong())
                    recordHistory(c, sessionStart(c), planned,
                        if (pomoPhase(c) == "block" || pomoCyclesLeft(c) > 0) "Pomodoro" else "Timer")
                    val done = p(c).getInt("completions", 0) + 1
                    p(c).edit()
                        .putInt("completions", done)
                        .putInt("pendingWellDoneMin", planned)
                        .apply()
                    if (done % 3 == 0 && parachutes(c) < 3) setParachutes(c, parachutes(c) + 1)
                    clearSession(c)
                    scheduleAlarms(c)
                    return events or EV_COMPLETED
                }
            }
        }
        scheduleAlarms(c)
        return events
    }

    // ---------- Parachute (kept in code, no UI: lock screen has no end button) ----------
    fun parachutes(c: Context) = p(c).getInt("parachutes", 1)
    private fun setParachutes(c: Context, n: Int) = p(c).edit().putInt("parachutes", n.coerceIn(0, 3)).apply()

    fun useParachute(c: Context): Boolean {
        if (parachutes(c) <= 0) return false
        if (sessionUntil(c) == 0L && routineEnd(c) == 0L) return false
        val start = sessionStart(c)
        if (start > 0) {
            val mins = ((System.currentTimeMillis() - start) / 60_000L).coerceAtLeast(0)
            addStats(c, mins.coerceAtMost(plannedFocusMin(c).toLong().coerceAtLeast(mins)))
        }
        setParachutes(c, parachutes(c) - 1)
        p(c).edit().putLong("routineSkipUntil", routineEnd(c)).apply()
        clearSession(c)
        scheduleAlarms(c)
        return true
    }

    // ---------- Routines (max 5, midnight-crossing, overlaps merged) ----------
    fun routines(c: Context): MutableList<Routine> {
        val out = mutableListOf<Routine>()
        try {
            val arr = JSONArray(p(c).getString("routines", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val days = mutableSetOf<Int>()
                val da = o.optJSONArray("days") ?: JSONArray()
                for (j in 0 until da.length()) days.add(da.getInt(j))
                out.add(Routine(o.optString("name", "Routine"), days, o.optInt("start", 540), o.optInt("end", 1020), o.optBoolean("on", true)))
            }
        } catch (_: Exception) { }
        return out
    }

    fun setRoutines(c: Context, list: List<Routine>) {
        val arr = JSONArray()
        for (r in list.take(MAX_ROUTINES)) {
            val o = JSONObject()
            o.put("name", r.name)
            o.put("days", JSONArray(r.days.toList()))
            o.put("start", r.startMin); o.put("end", r.endMin); o.put("on", r.on)
            arr.put(o)
        }
        p(c).edit().putString("routines", arr.toString()).apply()
        scheduleAlarms(c)
    }

    /** All routine windows (start,end,name) for day offsets -1..+8, overlaps merged. */
    private fun routineWindows(c: Context, fromOffset: Int, toOffset: Int): List<Triple<Long, Long, String>> {
        val raw = mutableListOf<Triple<Long, Long, String>>()
        for (r in routines(c)) {
            if (!r.on || r.days.isEmpty() || r.startMin == r.endMin) continue
            for (d in fromOffset..toOffset) {
                val cal = Calendar.getInstance()
                cal.add(Calendar.DAY_OF_YEAR, d)
                if (cal.get(Calendar.DAY_OF_WEEK) !in r.days) continue
                cal.set(Calendar.HOUR_OF_DAY, r.startMin / 60)
                cal.set(Calendar.MINUTE, r.startMin % 60)
                cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
                val start = cal.timeInMillis
                val durMin = if (r.endMin > r.startMin) r.endMin - r.startMin
                    else r.endMin + 1440 - r.startMin
                raw.add(Triple(start, start + durMin * 60_000L, r.name))
            }
        }
        raw.sortBy { it.first }
        val merged = mutableListOf<Triple<Long, Long, String>>()
        for (w in raw) {
            val last = merged.lastOrNull()
            if (last != null && w.first <= last.second) {
                if (w.second > last.second) {
                    merged[merged.lastIndex] = Triple(last.first, w.second, last.third)
                }
            } else merged.add(w)
        }
        return merged
    }

    /** Merged routine window containing now, or null. */
    fun activeRoutine(c: Context): Triple<Long, Long, String>? {
        val now = System.currentTimeMillis()
        if (now < p(c).getLong("routineSkipUntil", 0)) return null
        return routineWindows(c, -1, 1).firstOrNull { now in it.first until it.second }
    }

    fun routineEnd(c: Context): Long = activeRoutine(c)?.second ?: 0L

    /** Next future routine window (start,end,name), or null within 8 days. */
    fun nextRoutine(c: Context): Triple<Long, Long, String>? {
        val now = System.currentTimeMillis()
        return routineWindows(c, -1, 8).firstOrNull { it.first > now }
    }

    private fun recordRoutineIfActive(c: Context) {
        val window = activeRoutine(c) ?: return
        val key = "routineRecorded_" + dayKey(window.first)
        if (p(c).getBoolean(key, false)) return
        val mins = (window.second - window.first) / 60_000L
        if (mins > 0) {
            addStats(c, mins)
            p(c).edit().putBoolean(key, true).apply()
        }
    }

    // ---------- Blocking state ----------
    fun isBlocking(c: Context): Boolean {
        if (sessionPaused(c)) return routineEnd(c) > System.currentTimeMillis()
        tick(c)
        if (pomoPhase(c) == "break" && sessionUntil(c) > System.currentTimeMillis()) {
            return routineEnd(c) > System.currentTimeMillis()
        }
        return activeUntil(c) > System.currentTimeMillis()
    }

    fun activeUntil(c: Context): Long =
        if (sessionPaused(c)) maxOf(System.currentTimeMillis() + p(c).getLong("pausedRemainingMs", 0), routineEnd(c))
        else maxOf(sessionUntil(c), routineEnd(c))

    /** Start of the current blocking window (for ring progress), 0 if none. */
    fun activeSince(c: Context): Long {
        val session = sessionStart(c)
        val routine = activeRoutine(c)?.first ?: 0L
        return when {
            session > 0 && routine > 0 -> minOf(session, routine)
            session > 0 -> session
            else -> routine
        }
    }

    fun remainingMs(c: Context): Long =
        if (sessionPaused(c)) p(c).getLong("pausedRemainingMs", 0).coerceAtLeast(0)
        else (activeUntil(c) - System.currentTimeMillis()).coerceAtLeast(0)

    fun completions(c: Context) = p(c).getInt("completions", 0)

    // ---------- Stats ----------
    fun dayKey(ts: Long): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(ts)

    private fun statsJson(c: Context): JSONObject =
        try { JSONObject(p(c).getString("stats", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }

    fun addStats(c: Context, minutes: Long) {
        if (minutes <= 0) return
        val o = statsJson(c)
        val k = dayKey(System.currentTimeMillis())
        o.put(k, o.optLong(k, 0) + minutes)
        p(c).edit().putString("stats", o.toString()).apply()
    }

    fun statsForDay(c: Context, ts: Long): Long = statsJson(c).optLong(dayKey(ts), 0)

    fun statsSince(c: Context, fromTs: Long): Long {
        val o = statsJson(c)
        var total = 0L
        val keys = o.keys()
        val fromKey = dayKey(fromTs)
        while (keys.hasNext()) {
            val k = keys.next()
            if (k >= fromKey) total += o.optLong(k, 0)
        }
        return total
    }

    fun streak(c: Context): Int {
        var count = 0
        val cal = Calendar.getInstance()
        if (statsForDay(c, cal.timeInMillis) == 0L) cal.add(Calendar.DAY_OF_YEAR, -1)
        while (statsForDay(c, cal.timeInMillis) > 0) {
            count++
            cal.add(Calendar.DAY_OF_YEAR, -1)
            if (count > 3650) break
        }
        return count
    }

    // ---------- Blocked-attempt stats (most blocked) ----------
    fun recordBlocked(c: Context, pkg: String) {
        try {
            val key = "blocked_" + dayKey(System.currentTimeMillis())
            val o = try { JSONObject(p(c).getString(key, "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
            o.put(pkg, o.optInt(pkg, 0) + 1)
            p(c).edit().putString(key, o.toString()).apply()
        } catch (_: Exception) { }
    }

    fun mostBlockedToday(c: Context): Pair<String, Int>? {
        val key = "blocked_" + dayKey(System.currentTimeMillis())
        val o = try { JSONObject(p(c).getString(key, "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        var best: Pair<String, Int>? = null
        val keys = o.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val v = o.optInt(k, 0)
            if (best == null || v > best.second) best = k to v
        }
        return best
    }

    // ---------- Notification dedupe ----------
    fun notifiedToday(c: Context, tag: String): Boolean =
        p(c).getString("notified_" + tag, "") == dayKey(System.currentTimeMillis())

    fun markNotified(c: Context, tag: String) =
        p(c).edit().putString("notified_" + tag, dayKey(System.currentTimeMillis())).apply()

    // ---------- Permission state memory (permission turned off alert) ----------
    fun prevPermState(c: Context, name: String): Boolean? {
        if (!p(c).contains("perm_" + name)) return null
        return p(c).getBoolean("perm_" + name, false)
    }

    fun savePermState(c: Context, name: String, on: Boolean) =
        p(c).edit().putBoolean("perm_" + name, on).apply()


    // ---------- v1.2 customization / remembered choices ----------
    fun lastMinutes(c: Context) = p(c).getInt("lastMinutes", 45)
    fun setLastMinutes(c: Context, v: Int) = p(c).edit().putInt("lastMinutes", v.coerceIn(1, MAX_CUSTOM_MIN)).apply()
    fun pomoMode(c: Context) = p(c).getBoolean("pomoMode", false)
    fun setPomoMode(c: Context, v: Boolean) = p(c).edit().putBoolean("pomoMode", v).apply()
    fun pomoFocus(c: Context) = p(c).getInt("pomoFocus", 25)
    fun pomoRest(c: Context) = p(c).getInt("pomoRest", 5)
    fun pomoCycles(c: Context) = p(c).getInt("pomoCycles", 4)
    fun setPomo(c: Context, focus: Int, rest: Int, cycles: Int) = p(c).edit()
        .putInt("pomoFocus", focus.coerceIn(1, 240)).putInt("pomoRest", rest.coerceIn(1, 60))
        .putInt("pomoCycles", cycles.coerceIn(2, 8)).apply()
    // Original fixed theme only (v2.0: no dark/light mode toggle).
    fun fontName(c: Context) = p(c).getString("font", "Default") ?: "Default"
    fun setFontName(c: Context, v: String) = p(c).edit().putString("font", v).apply()
    fun fontScale(c: Context) = p(c).getFloat("fontScale", 1f).coerceIn(0.85f, 1.25f)
    fun setFontScale(c: Context, v: Float) = p(c).edit().putFloat("fontScale", v.coerceIn(0.85f, 1.25f)).apply()
    fun websiteBlockOn(c: Context) = p(c).getBoolean("websiteBlock", true)
    fun setWebsiteBlockOn(c: Context, v: Boolean) = p(c).edit().putBoolean("websiteBlock", v).apply()
    fun serviceAliveAt(c: Context) = p(c).getLong("serviceAliveAt", 0)
    fun markServiceAlive(c: Context) = p(c).edit().putLong("serviceAliveAt", System.currentTimeMillis()).apply()
    fun motivation(c: Context) = p(c).getString("motivation", "") ?: ""
    fun setMotivation(c: Context, v: String) = p(c).edit().putString("motivation", v.trim()).apply()
    fun setupDone(c: Context): Boolean {
        if (p(c).getBoolean("setupDone", false)) return true
        // Existing v1.1 users should not be forced through setup again.
        val existing = completions(c) > 0 || bag(c).isNotEmpty() || routines(c).isNotEmpty()
        if (existing) p(c).edit().putBoolean("setupDone", true).apply()
        return existing
    }
    fun setSetupDone(c: Context) = p(c).edit().putBoolean("setupDone", true).apply()
    fun focusChosen(c: Context) = p(c).getBoolean("focusChosen", false)
    fun setFocusChosen(c: Context, v: Boolean) = p(c).edit().putBoolean("focusChosen", v).apply()
    fun pomoConfigured(c: Context) = p(c).getBoolean("pomoConfigured", false)
    fun setPomoConfigured(c: Context, v: Boolean) = p(c).edit().putBoolean("pomoConfigured", v).apply()
    fun tourDone(c: Context) = p(c).getBoolean("tourDone", false)
    fun setTourDone(c: Context) = p(c).edit().putBoolean("tourDone", true).apply()

    // ---------- 5-second pause ----------
    fun pauseOn(c: Context) = p(c).getBoolean("pauseOn", false)
    fun setPauseOn(c: Context, v: Boolean) = p(c).edit().putBoolean("pauseOn", v).apply()
    fun pauseApps(c: Context): MutableSet<String> =
        (p(c).getStringSet("pauseApps", emptySet()) ?: emptySet()).toMutableSet()
    fun setPauseApps(c: Context, s: Set<String>) = p(c).edit().putStringSet("pauseApps", s).apply()
    fun pausePassedUntil(c: Context, pkg: String) = p(c).getLong("pausePassed_$pkg", 0)
    fun markPausePassed(c: Context, pkg: String) =
        p(c).edit().putLong("pausePassed_$pkg", System.currentTimeMillis() + 5 * 60_000L).apply()

    // ---------- Reels / Shorts ----------
    fun reelsBlockOn(c: Context) = p(c).getBoolean("reelsBlock", false)
    fun setReelsBlockOn(c: Context, v: Boolean) = p(c).edit().putBoolean("reelsBlock", v).apply()

    // ---------- Open-count limits ----------
    private fun jsonMap(c: Context, key: String): MutableMap<String, Int> {
        val out = mutableMapOf<String, Int>()
        try {
            val o = JSONObject(p(c).getString(key, "{}") ?: "{}")
            val keys = o.keys()
            while (keys.hasNext()) { val k = keys.next(); out[k] = o.optInt(k, 0) }
        } catch (_: Exception) { }
        return out
    }
    private fun saveJsonMap(c: Context, key: String, map: Map<String, Int>) {
        val o = JSONObject()
        for ((k, v) in map) if (v > 0) o.put(k, v)
        p(c).edit().putString(key, o.toString()).apply()
    }
    fun openLimits(c: Context) = jsonMap(c, "openLimits")
    fun openLimitFor(c: Context, pkg: String) = openLimits(c)[pkg] ?: 0
    fun setOpenLimit(c: Context, pkg: String, v: Int) {
        val m = openLimits(c)
        if (v <= 0) m.remove(pkg) else m[pkg] = v.coerceAtMost(200)
        saveJsonMap(c, "openLimits", m)
    }
    fun opensToday(c: Context, pkg: String) =
        jsonMap(c, "opens_" + dayKey(System.currentTimeMillis()))[pkg] ?: 0
    /** Count one foreground open; returns today's new count. */
    fun recordOpen(c: Context, pkg: String): Int {
        val key = "opens_" + dayKey(System.currentTimeMillis())
        val m = jsonMap(c, key)
        val n = (m[pkg] ?: 0) + 1
        m[pkg] = n
        saveJsonMap(c, key, m)
        return n
    }
    fun openLimitReached(c: Context, pkg: String): Boolean {
        val limit = openLimitFor(c, pkg)
        return limit > 0 && opensToday(c, pkg) > limit && pkg !in alwaysAllowed(c)
    }

    // ---------- Settings lock (PIN stored hashed) ----------
    fun settingsPinHash(c: Context) = p(c).getString("settingsPinHash", "") ?: ""
    fun setSettingsPin(c: Context, pin: String) =
        p(c).edit().putString("settingsPinHash", if (pin.isEmpty()) "" else hashPin(pin)).apply()
    fun checkSettingsPin(c: Context, pin: String) =
        settingsPinHash(c).isNotEmpty() && settingsPinHash(c) == hashPin(pin)
    private fun hashPin(pin: String): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(("blockon:" + pin).toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    // ---------- Badges ----------
    fun badge(c: Context): Pair<String, String> {
        val done = completions(c); val st = streak(c)
        return when {
            done >= 50 -> "👑" to "Focus King · $done sessions"
            done >= 25 -> "🏆" to "Champion · $done sessions"
            done >= 10 -> "🌳" to "Big Tree · $done sessions"
            st >= 7 -> "🔥" to "7 day streak"
            done >= 5 -> "🌿" to "Growing · $done sessions"
            done >= 1 -> "🌱" to "First session done"
            else -> "🌱" to "Finish a session to earn a badge"
        }
    }


    // ---------- v1.3 settings: haptics + notification preferences ----------
    fun hapticsOn(c: Context) = p(c).getBoolean("hapticsOn", true)
    fun setHapticsOn(c: Context, v: Boolean) = p(c).edit().putBoolean("hapticsOn", v).apply()
    fun notifyRoutine(c: Context) = p(c).getBoolean("notifyRoutine", true)
    fun setNotifyRoutine(c: Context, v: Boolean) = p(c).edit().putBoolean("notifyRoutine", v).apply()
    fun notifyDone(c: Context) = p(c).getBoolean("notifyDone", true)
    fun setNotifyDone(c: Context, v: Boolean) = p(c).edit().putBoolean("notifyDone", v).apply()

    // ---------- Real session history (recorded from v1.3.0 onward) ----------
    data class HistoryEntry(val startTs: Long, val minutes: Int, val type: String)

    fun recordHistory(c: Context, startTs: Long, minutes: Int, type: String) {
        if (minutes <= 0) return
        try {
            val arr = try { JSONArray(p(c).getString("history", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
            val o = JSONObject()
            o.put("start", if (startTs > 0) startTs else System.currentTimeMillis() - minutes * 60_000L)
            o.put("minutes", minutes)
            o.put("type", type)
            arr.put(o)
            // keep the most recent 100 sessions
            val trimmed = JSONArray()
            for (i in maxOf(0, arr.length() - 100) until arr.length()) trimmed.put(arr.getJSONObject(i))
            p(c).edit().putString("history", trimmed.toString()).apply()
        } catch (_: Exception) { }
    }

    fun history(c: Context): List<HistoryEntry> {
        val out = mutableListOf<HistoryEntry>()
        try {
            val arr = JSONArray(p(c).getString("history", "[]") ?: "[]")
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                out.add(HistoryEntry(o.optLong("start", 0), o.optInt("minutes", 0), o.optString("type", "Timer")))
            }
        } catch (_: Exception) { }
        return out.sortedByDescending { it.startTs }
    }

    /** Focus minutes for each of the last [days] days, oldest first. */
    fun dailySeries(c: Context, days: Int): List<Pair<Long, Long>> {
        val out = mutableListOf<Pair<Long, Long>>()
        for (offset in days - 1 downTo 0) {
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, -offset)
            out.add(cal.timeInMillis to statsForDay(c, cal.timeInMillis))
        }
        return out
    }

    /** Most-blocked app over the last [days] days (real blocked-attempt counts). */
    fun mostBlocked(c: Context, days: Int): Pair<String, Int>? {
        val totals = mutableMapOf<String, Int>()
        for (offset in 0 until days) {
            val cal = Calendar.getInstance()
            cal.add(Calendar.DAY_OF_YEAR, -offset)
            val key = "blocked_" + dayKey(cal.timeInMillis)
            try {
                val o = JSONObject(p(c).getString(key, "{}") ?: "{}")
                val keys = o.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    totals[k] = (totals[k] ?: 0) + o.optInt(k, 0)
                }
            } catch (_: Exception) { }
        }
        return totals.maxByOrNull { it.value }?.toPair()
    }


    // ---------- 3.0 THE DEEP settings ----------
    fun calmOn(c: Context) = p(c).getBoolean("calmMode", false)
    fun setCalmOn(c: Context, v: Boolean) = p(c).edit().putBoolean("calmMode", v).apply()
    fun calmEffective(c: Context): Boolean {
        if (calmOn(c)) return true
        return try {
            android.provider.Settings.Global.getFloat(c.contentResolver,
                android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        } catch (_: Exception) { false }
    }
    fun onboardingDone(c: Context) = p(c).getBoolean("onboardingDone", false) || setupDone(c)
    fun setOnboardingDone(c: Context) = p(c).edit().putBoolean("onboardingDone", true).apply()
    fun pomoLong(c: Context) = p(c).getInt("pomoLong", 15)
    fun pomoInterval(c: Context) = p(c).getInt("pomoInterval", 4)
    fun pomoSound(c: Context) = p(c).getBoolean("pomoSound", false)
    fun pomoVibration(c: Context) = p(c).getBoolean("pomoVibration", true)
    fun setPomoFull(c: Context, focus: Int, rest: Int, long: Int, cycles: Int,
                    interval: Int, sound: Boolean, vibration: Boolean) = p(c).edit()
        .putInt("pomoFocus", focus).putInt("pomoRest", rest).putInt("pomoLong", long)
        .putInt("pomoCycles", cycles).putInt("pomoInterval", interval)
        .putBoolean("pomoSound", sound).putBoolean("pomoVibration", vibration).apply()
    fun pauseSeconds(c: Context) = p(c).getInt("pauseSeconds", 5).coerceIn(1, 60)
    fun setPauseSeconds(c: Context, v: Int) =
        p(c).edit().putInt("pauseSeconds", v.coerceIn(1, 60)).apply()
    fun notifyStudy(c: Context) = p(c).getBoolean("notifyStudy", false)
    fun setNotifyStudy(c: Context, v: Boolean) = p(c).edit().putBoolean("notifyStudy", v).apply()
    fun notifyExam(c: Context) = p(c).getBoolean("notifyExam", false)
    fun setNotifyExam(c: Context, v: Boolean) = p(c).edit().putBoolean("notifyExam", v).apply()
    fun studyGoalMin(c: Context) = p(c).getInt("studyGoalMin", 0)
    fun setStudyGoalMin(c: Context, v: Int) =
        p(c).edit().putInt("studyGoalMin", v.coerceIn(0, 1440)).apply()

    /** Local backup: all on-device prefs (PIN hash excluded), schema-versioned. */
    fun exportBackup(c: Context): String {
        val root = JSONObject()
        root.put("schema", 1); root.put("app", "BlockOn"); root.put("version", "3.0.0")
        root.put("exportedAt", System.currentTimeMillis())
        val files = JSONObject()
        for (name in listOf("blockon", "blockon_study", "blockon_inbox")) {
            val o = JSONObject()
            for ((k, v) in c.getSharedPreferences(name, Context.MODE_PRIVATE).all) {
                if (k == "settingsPinHash") continue
                when (v) {
                    is Set<*> -> o.put(k, JSONObject().put("set", JSONArray(v.map { it.toString() })))
                    is Boolean, is Int, is Long, is Float, is String -> o.put(k, v)
                }
            }
            files.put(name, o)
        }
        root.put("files", files)
        return root.toString(2)
    }

    /** Validate then restore. Returns false (nothing changed) on bad data. */
    fun importBackup(c: Context, raw: String): Boolean {
        return try {
            val root = JSONObject(raw)
            if (root.optInt("schema", 0) != 1 || root.optString("app") != "BlockOn") return false
            val files = root.optJSONObject("files") ?: return false
            for (name in listOf("blockon", "blockon_study", "blockon_inbox")) {
                val o = files.optJSONObject(name) ?: continue
                val edit = c.getSharedPreferences(name, Context.MODE_PRIVATE).edit().clear()
                val keys = o.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    if (k == "settingsPinHash") continue
                    when (val v = o.get(k)) {
                        is Boolean -> edit.putBoolean(k, v)
                        is Int -> edit.putInt(k, v)
                        is Long -> edit.putLong(k, v)
                        is Double -> edit.putFloat(k, v.toFloat())
                        is String -> edit.putString(k, v)
                        is JSONObject -> {
                            val arr = v.optJSONArray("set") ?: JSONArray()
                            val set = mutableSetOf<String>()
                            for (i in 0 until arr.length()) set.add(arr.optString(i))
                            edit.putStringSet(k, set)
                        }
                    }
                }
                edit.apply()
            }
            scheduleAlarms(c)
            true
        } catch (_: Exception) { false }
    }

    /** Clear all BlockOn data on this device (Settings -> Privacy & Data). */
    fun resetAll(c: Context) {
        p(c).edit().clear().apply()
        c.getSharedPreferences("blockon_study", Context.MODE_PRIVATE).edit().clear().apply()
        scheduleAlarms(c)
    }

    // ---------- Alarms: session end, routine start, routine 5-min warning ----------
    const val ACTION_ALARM = "com.miskatul.blockon.ALARM"

    fun scheduleAlarms(c: Context) {
        try {
            val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val now = System.currentTimeMillis()

            // 7: session/phase end
            val until = sessionUntil(c)
            setAlarm(c, am, 7, if (until > now) until else 0L, "session")

            // 8/9: next routine warning (-5 min) and start
            val next = nextRoutine(c)
            if (next != null) {
                val warnAt = next.first - 5 * 60_000L
                setAlarm(c, am, 8, if (warnAt > now) warnAt else 0L, "routine_soon")
                setAlarm(c, am, 9, next.first, "routine_start")
            } else {
                setAlarm(c, am, 8, 0L, "routine_soon")
                setAlarm(c, am, 9, 0L, "routine_start")
            }

            // 10: routine end (well-done / FGS stop check)
            val rEnd = routineEnd(c)
            setAlarm(c, am, 10, if (rEnd > now) rEnd else 0L, "routine_end")
        } catch (_: Exception) { }
    }

    private fun setAlarm(c: Context, am: AlarmManager, code: Int, at: Long, kind: String) {
        val intent = Intent(c, BlockOnReceiver::class.java).apply {
            action = ACTION_ALARM
            putExtra("kind", kind)
        }
        val pi = PendingIntent.getBroadcast(
            c, code, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (at <= System.currentTimeMillis()) {
            am.cancel(pi)
            return
        }
        val exact = Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exact) {
            try {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
                return
            } catch (_: Exception) { }
        }
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }
}

// Session/break helpers referenced by UI and services (v3.0.0 compile fix).
private fun blockonPrefs(c: Context) = c.getSharedPreferences("blockon", Context.MODE_PRIVATE)
fun Prefs.sessionPaused(c: Context): Boolean = blockonPrefs(c).getBoolean("sessionPaused", false)
fun Prefs.isBreakActive(c: Context): Boolean = Prefs.pomoPhase(c) == "break" && (Prefs.sessionUntil(c) > System.currentTimeMillis() || Prefs.sessionPaused(c))
fun Prefs.isBreakTime(c: Context): Boolean = Prefs.isBreakActive(c)
fun Prefs.isHardLocked(c: Context): Boolean = Prefs.sessionUntil(c) > System.currentTimeMillis() && !Prefs.sessionPaused(c) && Prefs.pomoPhase(c) != "break"
fun Prefs.pauseSession(c: Context) {
    val until = Prefs.sessionUntil(c)
    val now = System.currentTimeMillis()
    if (until > now && !Prefs.sessionPaused(c)) {
        blockonPrefs(c).edit().putBoolean("sessionPaused", true).putLong("pausedRemainingMs", until - now).apply()
    }
}
fun Prefs.resumeSession(c: Context) {
    if (!Prefs.sessionPaused(c)) return
    val remaining = blockonPrefs(c).getLong("pausedRemainingMs", 0L).coerceAtLeast(0L)
    blockonPrefs(c).edit().putBoolean("sessionPaused", false).putLong("pausedRemainingMs", 0L).putLong("sessionUntil", System.currentTimeMillis() + remaining).apply()
    try { Prefs.scheduleAlarms(c) } catch (_: Exception) { }
}
fun Prefs.startBreak(c: Context, minutes: Int) {
    val now = System.currentTimeMillis()
    blockonPrefs(c).edit().putString("pomoPhase", "break").putLong("sessionStart", now).putLong("sessionUntil", now + minutes.coerceAtLeast(1) * 60_000L).putBoolean("sessionPaused", false).putLong("pausedRemainingMs", 0L).apply()
    try { Prefs.scheduleAlarms(c) } catch (_: Exception) { }
}
fun Prefs.startBreak(c: Context) = Prefs.startBreak(c, Prefs.pomoBreakMin(c))
fun Prefs.startBreak(c: Context, minutes: Int, cyclesLeft: Int) {
    blockonPrefs(c).edit().putInt("pomoCyclesLeft", cyclesLeft.coerceAtLeast(0)).apply()
    Prefs.startBreak(c, minutes)
}
fun Prefs.skipBreak(c: Context) {
    val now = System.currentTimeMillis()
    val left = Prefs.pomoCyclesLeft(c)
    if (left > 0) {
        blockonPrefs(c).edit().putString("pomoPhase", "focus").putInt("pomoCyclesLeft", left - 1).putLong("sessionStart", now).putLong("sessionUntil", now + Prefs.pomoBlockMin(c) * 60_000L).putBoolean("sessionPaused", false).putLong("pausedRemainingMs", 0L).apply()
    } else {
        Prefs.endSessionEarly(c)
        return
    }
    try { Prefs.scheduleAlarms(c) } catch (_: Exception) { }
}
fun Prefs.endSessionEarly(c: Context) {
    blockonPrefs(c).edit().putLong("sessionUntil", 0L).putString("pomoPhase", "").putInt("pomoCyclesLeft", 0).putBoolean("sessionPaused", false).putLong("pausedRemainingMs", 0L).apply()
    try { Prefs.scheduleAlarms(c) } catch (_: Exception) { }
}
