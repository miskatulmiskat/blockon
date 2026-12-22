package com.miskatul.blockon

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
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
    private fun p(c: Context) = c.getSharedPreferences("blockon", Context.MODE_PRIVATE)

    // ---------- Bag (max 3 allowed apps) ----------
    fun bag(c: Context): MutableSet<String> =
        (p(c).getStringSet("bag", emptySet()) ?: emptySet()).toMutableSet()

    fun setBag(c: Context, s: Set<String>) =
        p(c).edit().putStringSet("bag", s.take(3).toSet()).apply()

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

    // ---------- Session / Pomodoro ----------
    fun sessionUntil(c: Context) = p(c).getLong("sessionUntil", 0)
    fun sessionStart(c: Context) = p(c).getLong("sessionStart", 0)
    fun plannedFocusMin(c: Context) = p(c).getInt("plannedFocusMin", 0)
    fun pomoPhase(c: Context) = p(c).getString("pomoPhase", "") ?: ""
    fun pomoCyclesLeft(c: Context) = p(c).getInt("pomoCyclesLeft", 0)
    fun pomoBlockMin(c: Context) = p(c).getInt("pomoBlockMin", 25)
    fun pomoBreakMin(c: Context) = p(c).getInt("pomoBreakMin", 5)

    fun startSession(c: Context, minutes: Int) {
        val now = System.currentTimeMillis()
        p(c).edit()
            .putLong("sessionStart", now)
            .putLong("sessionUntil", now + minutes * 60_000L)
            .putInt("plannedFocusMin", minutes)
            .putString("pomoPhase", "")
            .putInt("pomoCyclesLeft", 0)
            .apply()
        scheduleAlarms(c)
    }

    fun startPomodoro(c: Context, blockMin: Int, breakMin: Int, cycles: Int) {
        val now = System.currentTimeMillis()
        p(c).edit()
            .putLong("sessionStart", now)
            .putLong("sessionUntil", now + blockMin * 60_000L)
            .putInt("plannedFocusMin", blockMin * cycles)
            .putString("pomoPhase", "block")
            .putInt("pomoCyclesLeft", cycles)
            .putInt("pomoBlockMin", blockMin)
            .putInt("pomoBreakMin", breakMin)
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

    /** Advance pomodoro phases / finish expired sessions. Returns true if a session just completed. */
    fun tick(c: Context): Boolean {
        val until = sessionUntil(c)
        if (until == 0L) { recordRoutineIfActive(c); return false }
        val now = System.currentTimeMillis()
        if (now < until) return false
        // Phase/session ended. Catch up in a loop (phone may have been off).
        var guard = 0
        while (sessionUntil(c) in 1..System.currentTimeMillis() && guard++ < 40) {
            val phase = pomoPhase(c)
            val left = pomoCyclesLeft(c)
            val end = sessionUntil(c)
            when {
                phase == "block" && left > 1 -> {
                    p(c).edit().putString("pomoPhase", "break")
                        .putLong("sessionUntil", end + pomoBreakMin(c) * 60_000L).apply()
                }
                phase == "break" -> {
                    p(c).edit().putString("pomoPhase", "block")
                        .putInt("pomoCyclesLeft", left - 1)
                        .putLong("sessionUntil", end + pomoBlockMin(c) * 60_000L).apply()
                }
                else -> {
                    addStats(c, plannedFocusMin(c).toLong())
                    val done = p(c).getInt("completions", 0) + 1
                    p(c).edit().putInt("completions", done).apply()
                    if (done % 3 == 0 && parachutes(c) < 3) setParachutes(c, parachutes(c) + 1)
                    clearSession(c)
                    scheduleAlarms(c)
                    return true
                }
            }
        }
        scheduleAlarms(c)
        return false
    }

    // ---------- Parachute (emergency unlock, limited) ----------
    fun parachutes(c: Context) = p(c).getInt("parachutes", 1)
    private fun setParachutes(c: Context, n: Int) = p(c).edit().putInt("parachutes", n.coerceIn(0, 3)).apply()

    /** Use one parachute: ends the current session early. Partial focus still counts. */
    fun useParachute(c: Context): Boolean {
        if (parachutes(c) <= 0) return false
        if (sessionUntil(c) == 0L && routineEnd(c) == 0L) return false
        val start = sessionStart(c)
        if (start > 0) {
            val mins = ((System.currentTimeMillis() - start) / 60_000L).coerceAtLeast(0)
            addStats(c, mins.coerceAtMost(plannedFocusMin(c).toLong().coerceAtLeast(mins)))
        }
        setParachutes(c, parachutes(c) - 1)
        // Escape hatch also pauses a routine for the rest of this window.
        p(c).edit().putLong("routineSkipUntil", routineEnd(c)).apply()
        clearSession(c)
        scheduleAlarms(c)
        return true
    }

    // ---------- Routines ----------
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
        for (r in list) {
            val o = JSONObject()
            o.put("name", r.name)
            o.put("days", JSONArray(r.days.toList()))
            o.put("start", r.startMin); o.put("end", r.endMin); o.put("on", r.on)
            arr.put(o)
        }
        p(c).edit().putString("routines", arr.toString()).apply()
        scheduleAlarms(c)
    }

    /** End timestamp of the routine window active right now, or 0. Handles overnight windows. */
    fun routineEnd(c: Context): Long {
        val now = System.currentTimeMillis()
        if (now < p(c).getLong("routineSkipUntil", 0)) return 0
        val cal = Calendar.getInstance()
        val today = cal.get(Calendar.DAY_OF_WEEK)
        val yesterday = if (today == 1) 7 else today - 1
        val curMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        var best = 0L
        for (r in routines(c)) {
            if (!r.on || r.days.isEmpty() || r.startMin == r.endMin) continue
            val overnight = r.endMin < r.startMin
            val active = when {
                !overnight -> today in r.days && curMin in r.startMin until r.endMin
                curMin >= r.startMin -> today in r.days
                curMin < r.endMin -> yesterday in r.days
                else -> false
            }
            if (!active) continue
            val endCal = Calendar.getInstance()
            endCal.set(Calendar.HOUR_OF_DAY, r.endMin / 60)
            endCal.set(Calendar.MINUTE, r.endMin % 60)
            endCal.set(Calendar.SECOND, 0); endCal.set(Calendar.MILLISECOND, 0)
            if (endCal.timeInMillis <= now) endCal.add(Calendar.DAY_OF_YEAR, 1)
            if (endCal.timeInMillis > best) best = endCal.timeInMillis
        }
        return best
    }

    private fun recordRoutineIfActive(c: Context) {
        val end = routineEnd(c)
        if (end == 0L) return
        val key = "routineRecorded_" + dayKey(System.currentTimeMillis())
        if (p(c).getBoolean(key, false)) return
        // Credit the full routine window once per day.
        var mins = 0L
        val cal = Calendar.getInstance()
        val curMin = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        for (r in routines(c)) {
            if (!r.on) continue
            val dur = if (r.endMin > r.startMin) r.endMin - r.startMin else r.endMin + 1440 - r.startMin
            val overnight = r.endMin < r.startMin
            val inWindow = if (!overnight) curMin in r.startMin until r.endMin
                else curMin >= r.startMin || curMin < r.endMin
            if (inWindow && dur > mins) mins = dur.toLong()
        }
        if (mins > 0) {
            addStats(c, mins)
            p(c).edit().putBoolean(key, true).apply()
        }
    }

    // ---------- Blocking state ----------
    fun isBlocking(c: Context): Boolean {
        tick(c)
        if (pomoPhase(c) == "break" && sessionUntil(c) > System.currentTimeMillis()) {
            // Break phase: apps free, unless a routine is also running.
            return routineEnd(c) > System.currentTimeMillis()
        }
        return activeUntil(c) > System.currentTimeMillis()
    }

    fun activeUntil(c: Context): Long = maxOf(sessionUntil(c), routineEnd(c))

    fun remainingMs(c: Context): Long =
        (activeUntil(c) - System.currentTimeMillis()).coerceAtLeast(0)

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
        // Today counts if done; if not yet, streak can still run through yesterday.
        if (statsForDay(c, cal.timeInMillis) == 0L) cal.add(Calendar.DAY_OF_YEAR, -1)
        while (statsForDay(c, cal.timeInMillis) > 0) {
            count++
            cal.add(Calendar.DAY_OF_YEAR, -1)
            if (count > 3650) break
        }
        return count
    }

    // ---------- Alarms (session end + next routine start) ----------
    fun scheduleAlarms(c: Context) {
        try {
            val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val pi = PendingIntent.getBroadcast(
                c, 7, Intent(c, BlockOnReceiver::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val now = System.currentTimeMillis()
            var next = Long.MAX_VALUE
            val until = sessionUntil(c)
            if (until > now) next = minOf(next, until)
            // Next routine start within 8 days.
            for (r in routines(c)) {
                if (!r.on) continue
                for (d in 0..7) {
                    val cal = Calendar.getInstance()
                    cal.add(Calendar.DAY_OF_YEAR, d)
                    if (cal.get(Calendar.DAY_OF_WEEK) !in r.days) continue
                    cal.set(Calendar.HOUR_OF_DAY, r.startMin / 60)
                    cal.set(Calendar.MINUTE, r.startMin % 60)
                    cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
                    if (cal.timeInMillis > now) { next = minOf(next, cal.timeInMillis); break }
                }
            }
            if (next == Long.MAX_VALUE) am.cancel(pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
        } catch (_: Exception) { }
    }
}
