package com.miskatul.blockon

import android.content.Context

/**
 * THE single blocker decision point (v4.56 rebuild).
 *
 * Why: v4.49–v4.55 grew four enforcers (accessibility events,
 * watchdog, UsageStats backup, FocusService guard) that each
 * showed/hid the same cover. One showed it, another hid it on a
 * guessed/stale foreground — cover came, cover went, YouTube ran.
 * Patching that race never converged, so every show/hide now
 * funnels through here:
 *
 *  - Strict lock (Focus/Study/Sleep/Task/Namaz/SmartBreak rest/
 *    block-all routine): cover is ON by default.
 *  - Cover hides ONLY for a foreground verified within
 *    [VERIFIED_MS] as own app / Bag / call / keyboard.
 *  - SystemUI (Home shade, Recents) is NEVER safe and never
 *    refreshes verified-safe.
 *  - Unknown/stale foreground = cover ON (fail-closed).
 *  - Emergency free window is bound to one Focus session and
 *    frees only that session, never other blockers.
 *
 * Every decision is logged (last 50) for the diagnostics screen,
 * so the next failure is fixed from evidence, not guesses.
 */
object BlockerEngine {
    const val VERIFIED_MS = 1500L
    const val EVENTS_DEAD_MS = 2500L

    enum class Cover { SHOW, HIDE }

    data class Input(
        val strictLock: Boolean,
        val emergencyFree: Boolean,
        val fg: String,
        val fgVerifiedAgeMs: Long,
        val fgIsOwn: Boolean,
        val fgIsBag: Boolean,
        val fgIsCall: Boolean,
        val fgIsKeyboard: Boolean,
        val fgIsSystemUi: Boolean,
        val candidateReason: String? = null
    )

    /** Pure decision — unit-testable, no Android calls. */
    fun decide(i: Input): Pair<Cover, String> {
        if (i.candidateReason != null) return Cover.SHOW to i.candidateReason
        if (!i.strictLock) return Cover.HIDE to "no-strict-lock"
        if (i.emergencyFree) return Cover.HIDE to "emergency-session"
        if (i.fgIsSystemUi) return Cover.SHOW to "systemui-never-safe"
        val verified = i.fg.isNotEmpty() && i.fgVerifiedAgeMs in 0..VERIFIED_MS
        if (verified && (i.fgIsOwn || i.fgIsBag || i.fgIsCall || i.fgIsKeyboard))
            return Cover.HIDE to "verified-safe:${i.fg}"
        if (i.fg.isEmpty()) return Cover.SHOW to "fg-unknown"
        if (!verified) return Cover.SHOW to "fg-stale:${i.fg}"
        return Cover.SHOW to "offender:${i.fg}"
    }

    /** Strict = cover-default-ON locks. App-list routines and
     *  limits are candidate-reason blockers, not strict: other
     *  apps stay legitimately usable there. */
    fun strictLock(c: Context): Boolean =
        Prefs.sessionBlockingNow(c) || Prefs.sleepLocked(c) ||
            Prefs.taskLockActive(c) || Prefs.showerLockActive(c) ||
            Prefs.urgeLockActive(c) || Prayer.locked(c) ||
            SmartBreak.restActive(c) ||
            Prefs.routinesActiveNow(c).any { it.apps.isEmpty() }

    /** Gate for every cover hide. Returns true if hide may proceed. */
    fun mayHide(c: Context): Boolean {
        if (!strictLock(c)) return true
        if (Prefs.dailyEmergencyUnlocked(c)) return true
        val age = System.currentTimeMillis() - BlockerHeartbeat.lastVerifiedSafeAt
        val ok = age in 0..VERIFIED_MS
        if (!ok) log(c, "HIDE-REFUSED strict age=${age}ms fg=${BlockerHeartbeat.lastForeground}")
        return ok
    }

    /** Mark a foreground verified-safe. SystemUI/launcher never count. */
    fun markVerifiedSafe(c: Context, pkg: String) {
        if (pkg.isEmpty() || pkg.startsWith("com.android.systemui")) return
        if (pkg == c.packageName || Apps.isBagExempt(c, pkg) ||
            CallGuard.isCallScreen(c, pkg) || Apps.isKeyboard(c, pkg)) {
            // Sleep locks Bag too: only own/call/keyboard verify then.
            if (Prefs.sleepLocked(c) && pkg != c.packageName &&
                !CallGuard.isCallScreen(c, pkg) && !Apps.isKeyboard(c, pkg)) return
            BlockerHeartbeat.lastVerifiedSafeAt = System.currentTimeMillis()
        }
    }

    // ---- Diagnostics: last 50 decisions, persisted ----
    private const val PREF = "blockon_diag"
    private const val KEY = "log"
    @Volatile private var lastLog = ""
    @Volatile private var lastLogAt = 0L

    fun log(c: Context, msg: String) {
        val now = System.currentTimeMillis()
        if (msg == lastLog && now - lastLogAt < 1000) return
        lastLog = msg; lastLogAt = now
        try {
            val p = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            val lines = (p.getString(KEY, "") ?: "").split("\n")
                .filter { it.isNotEmpty() }.takeLast(49)
            val stamp = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US)
                .format(java.util.Date(now))
            p.edit().putString(KEY,
                (lines + "$stamp $msg").joinToString("\n")).apply()
        } catch (_: Exception) {}
    }

    fun diagnostics(c: Context): String = try {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .getString(KEY, "") ?: ""
    } catch (_: Exception) { "" }
}
