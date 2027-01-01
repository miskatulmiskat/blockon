package com.miskatul.blockon

import android.content.Context

/**
 * THE single blocker decision point (v1.0.0 rewrite).
 *
 * Why: v4.49–v4.55 grew four enforcers (accessibility events,
 * watchdog, UsageStats backup, FocusService guard) that each
 * showed/hid the same cover. One showed it, another hid it on a
 * guessed/stale foreground — cover came, cover went, YouTube ran.
 * Patching that race never converged, so every show/hide now
 * funnels through here:
 *
 *  - Strict lock (Focus/Study/Sleep/all-apps Routine/Task/Namaz):
 *    cover is ON by default. App limit/Reels/scoped Routine are
 *    candidate hard blocks; Habit/Break/Website/Adult remind.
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
    const val VERIFIED_MS = 2500L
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
        if (i.fgIsSystemUi) return Cover.SHOW to "systemui-never-safe"
        val verified = i.fg.isNotEmpty() && i.fgVerifiedAgeMs in 0..VERIFIED_MS
        if (verified && (i.fgIsOwn || i.fgIsBag || i.fgIsCall || i.fgIsKeyboard))
            return Cover.HIDE to "verified-safe:${i.fg}"
        if (i.fg.isEmpty()) return Cover.SHOW to "fg-unknown"
        if (!verified) return Cover.SHOW to "fg-stale:${i.fg}"
        return Cover.SHOW to "offender:${i.fg}"
    }

    /** Strict = cover-default-ON HARD blockers (v1.0.0 model):
     *  Focus, Sleep, all-apps Routine, Task (Lock-on) and Namaz.
     *  App limit, Reels and a scoped Routine (selected apps only)
     *  are candidate hard blocks for their own packages — a scoped
     *  routine must not cover apps outside its scope. Habit,
     *  Smart Break, Website and Adult are full-screen reminders
     *  (Reminder), never strict. Emergency key frees ONLY the
     *  Focus session it was spent in, never Task/Namaz/Routine. */
    fun strictLock(c: Context): Boolean =
        (Prefs.sessionBlockingNow(c) && !Prefs.dailyEmergencyUnlocked(c)) ||
            Prefs.sleepLocked(c) ||
            Prefs.taskLockActive(c) ||
            Prayer.locked(c) ||
            Prefs.routinesActiveNow(c).any { it.apps.isEmpty() }

    /** Plain Focus session with no other hard lock on top: the
     *  uploaded FocusEnforcer is the ONE owner then. The old
     *  LockCover/LockLauncher path must not show/hide/launch
     *  against it (that fight is what broke Focus). Task/Namaz/
     *  Sleep/all-apps Routine keep the old path and their own
     *  lock pages. */
    fun focusOnlyLock(c: Context): Boolean =
        Prefs.sessionBlockingNow(c) && !Prefs.dailyEmergencyUnlocked(c) &&
            !Prefs.sleepLocked(c) && !Prefs.taskLockActive(c) &&
            !Prayer.locked(c) &&
            Prefs.routinesActiveNow(c).none { it.apps.isEmpty() }

    /** Which hard lock is live, for diagnostics / lock-page choice. */
    fun hardLockName(c: Context): String? = when {
        Prefs.taskLockActive(c) -> "task"
        Prayer.locked(c) -> "namaz"
        Prefs.sleepLocked(c) -> "sleep"
        Prefs.sessionBlockingNow(c) && !Prefs.dailyEmergencyUnlocked(c) -> "focus"
        Prefs.routinesActiveNow(c).any { it.apps.isEmpty() } -> "routine"
        else -> null
    }

    /** Offender latch: last time the cover was shown for a block.
     *  A verified-safe stamp from BEFORE that show must never hide
     *  the cover after it (v4.56 video: own BlockActivity event
     *  marked safe, cover hid, Home/YouTube underneath ran). */
    /** Home/Recents grace (user design): Home may stay 1 second,
     *  then the focus page returns. Any app click during that
     *  second blocks instantly (launcher click guard), and Bag
     *  apps open only from the block page, so the second cannot
     *  be used to escape. */
    @Volatile var homeSinceAt: Long = 0L
    fun noteForeground(c: Context, fg: String) {
        val home = fg.startsWith("com.android.systemui") ||
            (fg.isNotEmpty() && Apps.isLauncher(c, fg))
        if (home) { if (homeSinceAt == 0L) homeSinceAt = System.currentTimeMillis() }
        else homeSinceAt = 0L
    }
    fun homeGrace(): Boolean = homeSinceAt > 0 &&
        System.currentTimeMillis() - homeSinceAt < 1000L
    fun homeExpired(): Boolean = homeSinceAt > 0 &&
        System.currentTimeMillis() - homeSinceAt >= 1000L
    @Volatile var lastShowAt: Long = 0L
    @Volatile var verifiedPkg: String = ""
    @Volatile private var lastHideRefusedAt = 0L
    fun noteShow() { lastShowAt = System.currentTimeMillis() }

    /** Gate for every cover hide. Strict: hide ONLY when BlockOn's
     *  own activity is actually resumed (lifecycle, not an event
     *  guess), a real call is live, or Bag/call was verified
     *  AFTER the last offender show and is still fresh. */
    fun mayHide(c: Context): Boolean {
        if (!strictLock(c)) return true
        // NO Home grace hide (v4.62): the 1s Home window was the
        // escape hatch — cover hid, app tap raced the return, and
        // on EMUI the click/window events that were supposed to
        // re-block often never arrived. Cover stays over Home;
        // tap returns to the focus page.
        val fg = BlockerHeartbeat.lastForeground
        val fgAge = System.currentTimeMillis() - BlockerHeartbeat.lastForegroundAt
        // Own resumed counts ONLY when the CURRENT foreground is
        // positively own and fresh. fg empty/stale = unknown =
        // cover ON (a stale ownForeground flag hid the cover over
        // YouTube in the screen recordings). v1.0.1: fgAge was
        // computed but never checked, so a stale fg=own (events
        // frozen on EMUI) hid the cover over YouTube forever and
        // tick logged nothing after the one TICK HIDE — exactly
        // the 22:06 diagnostics. Freshness is now required; the
        // watchdog root refresh keeps fg fresh while truly own.
        if (Prefs.ownForeground(c) && fg == c.packageName &&
            fgAge in 0..VERIFIED_MS) return true
        if (CallGuard.phoneCallActive(c)) return true
        // v4.32 Home grace: launcher foreground inside the 1s
        // window hides the cover; the return runnable brings
        // the focus page back, app clicks block instantly.
        if (homeGrace() && fg.isNotEmpty() && Apps.isLauncher(c, fg) &&
            fgAge in 0..VERIFIED_MS && !Prefs.sleepLocked(c) &&
            !Prefs.taskLockActive(c) && !Prayer.locked(c)) return true
        // Task/Namaz: Bag never hides the cover (no Bag row on
        // those lock pages, token cannot be earned there); only a
        // live call does. A token verified before the task/namaz
        // lock started must not carry into it.
        if ((Prefs.taskLockActive(c) || Prayer.locked(c)) &&
            !CallGuard.isCallScreen(c, fg)) return false
        val at = BlockerHeartbeat.lastVerifiedSafeAt
        val age = System.currentTimeMillis() - at
        // Verified Bag/call must BE the current foreground, fresh.
        // Before, any Bag verified within 2.5s hid the cover over
        // whatever app was actually in front.
        val ok = verifiedPkg.isNotEmpty() && verifiedPkg == fg &&
            at > lastShowAt && age in 0..VERIFIED_MS
        // Honest ages: fgAge is the foreground's age; verifiedAge
        // is -1 when nothing was ever verified (at==0 used to log
        // a ~1.8e12ms epoch age and mislead the diagnosis).
        if (!ok && System.currentTimeMillis() - lastHideRefusedAt > 5000) {
            lastHideRefusedAt = System.currentTimeMillis()
            log(c, "HIDE-REFUSED fg=$fg " +
            "fgAge=${if (BlockerHeartbeat.lastForegroundAt == 0L) -1 else fgAge}ms " +
            "verified=$verifiedPkg verifiedAge=${if (at == 0L) -1 else age}ms")
        }
        return ok
    }

    /** Re-assert the cover every guard tick (250-500ms). Strict
     *  lock = cover ON unless mayHide() positively verifies a
     *  safe surface right now. This closes every missed-event /
     *  stale-foreground / swallowed-launch hole: even if no
     *  detector fires, the cover comes back within one tick and
     *  STAYS. Home is never visible beyond that tick. */
    @Volatile private var lastTickDecision = ""
    @Volatile private var wasStrict = false
    fun tick(c: Context) {
        if (focusOnlyLock(c)) {
            // FocusEnforcer owns Focus; lift the old cover once
            // and never fight it from the tick.
            if (wasStrict) { wasStrict = false; LockCover.hide(c) }
            return
        }
        if (!strictLock(c)) {
            // Lock just ended: the one owner lifts its own cover
            // once. Candidate covers (limit/Reels/pause) are not
            // touched on later ticks.
            if (wasStrict) { wasStrict = false; LockCover.hide(c) }
            return
        }
        wasStrict = true
        val hide = mayHide(c)
        val decision = if (hide) "HIDE" else "SHOW"
        if (decision != lastTickDecision) {
            lastTickDecision = decision
            log(c, "TICK $decision hard=${hardLockName(c)} fg=${BlockerHeartbeat.lastForeground} " +
                "overlay=${android.provider.Settings.canDrawOverlays(c)} " +
                "cover=${LockCover.state()} " +
                "eventsAge=${if (BlockerHeartbeat.lastEventAt == 0L) -1
                    else System.currentTimeMillis() - BlockerHeartbeat.lastEventAt}ms")
        }
        // v4.32 legacy: the cover itself is the enforcement;
        // the lock page launches on offender events / cover tap.
        if (hide) LockCover.hide(c)
        else LockCover.show(c)
    }

    /** Mark Bag/call verified-safe. Own package and keyboard do
     *  NOT count: own events fire for recents thumbnails and
     *  swallowed launches, a keyboard can sit over YouTube. */
    fun markVerifiedSafe(c: Context, pkg: String) {
        if (pkg.isEmpty() || pkg == c.packageName ||
            pkg.startsWith("com.android.systemui")) return
        val bag = Apps.isBagExempt(c, pkg) && !Prefs.sleepLocked(c) &&
            !Prefs.taskLockActive(c) && !Prayer.locked(c)
        if (bag || CallGuard.isCallScreen(c, pkg)) {
            verifiedPkg = pkg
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
                .filter { it.isNotEmpty() }.takeLast(79)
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
