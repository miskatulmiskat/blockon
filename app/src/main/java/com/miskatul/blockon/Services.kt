package com.miskatul.blockon

import android.accessibilityservice.AccessibilityService
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.TextView
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.ServiceCompat
import com.miskatul.blockon.ui.Ocean

object CallGuard {
    private val callApps = setOf(
        "com.android.incallui", "com.samsung.android.incallui",
        "com.android.server.telecom", "com.android.telecom",
        "com.samsung.android.telecom", "com.android.phone",
        "com.google.android.dialer", "com.google.android.apps.dialer",
        "com.samsung.android.dialer", "com.android.dialer"
    )
    /**
     * A real phone call only. AudioManager MODE_IN_COMMUNICATION is also
     * set by VoIP apps (WhatsApp/Telegram calls in a non-bag app must not
     * disable blocking), so it never exempts an arbitrary package; the
     * telecom state plus a call/dialer package does.
     */
    fun phoneCallActive(c: Context): Boolean = try {
        val tm = c.getSystemService(TelecomManager::class.java)
        tm != null && tm.isInCall
    } catch (_: Exception) { false }
    fun inCall(c: Context): Boolean {
        if (phoneCallActive(c)) return true
        val mode = c.getSystemService(AudioManager::class.java)?.mode ?: return false
        return mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL
    }
    private val voipApps = setOf(
        "com.whatsapp", "com.whatsapp.w4b", "com.facebook.orca",
        "com.facebook.mlite", "com.imo.android.imoim",
        "com.imo.android.imoimbeta", "org.telegram.messenger",
        "com.viber.voip", "com.skype.raider", "jp.naver.line.android",
        "com.google.android.apps.tachyon", "com.discord")
    /** Phone call screen, or a VoIP app while a call is ringing/live
     *  (WhatsApp/Messenger/imo/…): receivable from the notification
     *  bar in any blocked state. Idle VoIP apps are NOT exempt. */
    fun isCallScreen(c: Context, pkg: String): Boolean =
        pkg in callApps || pkg == Apps.defaultPhone(c) ||
            (pkg in voipApps && inCall(c))
}

/**
 * Strict-session guard. During a session only the bag apps, the
 * dialer/call screen, the keyboard and the notification shade are
 * usable; Home, Recents, floating/PiP/split windows, Gallery/pickers,
 * Settings and every other app return to the session screen at once.
 * Detection is layered so one missed signal cannot open an escape:
 * window-state events, content/windows events, the interactive-window
 * list, and a periodic watchdog that also finishes the session at 00.
 */
/**
 * Accessibility heartbeat + backup blocker. If EMUI kills/freezes the
 * accessibility service mid-lock, its watchdog stops and apps open
 * freely (the "app block kortece nh" failure). FocusService and the
 * floating-pill service keep ticking during a lock; if the heartbeat
 * is stale they enforce from UsageStats themselves until the
 * accessibility service comes back. Same process, so a volatile
 * timestamp is enough — no prefs writes on the hot path.
 */
object BlockerHeartbeat {
    @Volatile var at: Long = 0L
    /** Last REAL accessibility event. The watchdog handler can keep
     *  ticking (heartbeat fresh) while EMUI delivers no events at
     *  all — that false-alive state is why every blocker silently
     *  stopped on the user's Huawei: detection was blind, backup
     *  trusted a stale Bag foreground, and the only cover lived
     *  inside the frozen service. Event age is the honest signal. */
    @Volatile var lastEventAt: Long = 0L
    /** Last time a safe foreground (own/Bag/call) was VERIFIED by
     *  an event or the active-window root, not merely remembered. */
    @Volatile var lastVerifiedSafeAt: Long = 0L
    fun eventsDead(): Boolean {
        val now = System.currentTimeMillis()
        // Grace after process start: no event yet is not proof of death.
        return now - processStartAt > BlockerEngine.EVENTS_DEAD_MS && now - lastEventAt > BlockerEngine.EVENTS_DEAD_MS
    }
    /** Process start, for the accessibility-alive grace window. */
    val processStartAt: Long = System.currentTimeMillis()
    /** Last foreground the accessibility service saw; backup uses it
     *  when UsageStats has no recent event (already-open app). */
    @Volatile var lastForeground: String = ""
    @Volatile var lastForegroundAt: Long = 0L
    @Volatile private var lastBackupAt: Long = 0L
    @Volatile private var lastBackupKey: String = ""
    fun stale(): Boolean = System.currentTimeMillis() - at > 3000
    /**
     * Backup enforcement (v1.0.0, ONE owner): BlockerEngine decides
     * cover show/hide; this path only identifies the foreground
     * and launches the right lock page when the accessibility
     * service is dead/frozen. No UsageStats "safe" guess: unknown
     * or stale foreground under a strict lock = cover ON
     * (fail-closed), and a verified Bag/call surface (mayHide)
     * is never re-covered by a stale usage reading.
     * Hard: Focus/Routine/App limit/Reels/Task/Namaz.
     * Reminder: Habit/Smart Break/Website/Adult/Shower.
     */
    fun backupEnforce(c: Context, force: Boolean = false) {
        Prefs.trackRoutines(c)
        if (!force && !stale() && !eventsDead() &&
            !BlockerEngine.strictLock(c)) return
        if (!guardNeeded(c)) return
        val now = System.currentTimeMillis()
        val strict = BlockerEngine.strictLock(c)
        // Reminders repeat on their own alarm; nudge once here.
        Reminder.active(c)?.let { Reminder.maybeShow(c, it) }
        // Foreground: UsageStats, else a FRESH tracked foreground.
        // Anything older is unknown, never "safe".
        var fg = Apps.foregroundByUsage(c)
        if (fg.isEmpty() && now - lastForegroundAt < 5000) fg = lastForeground
        if (fg.isNotEmpty()) BlockerEngine.noteForeground(c, fg)

        fun launch(key: String, intent: Intent) {
            // Lock activity is primary; cover is delayed fallback
            // inside LockLauncher's resume verification.
            if (key == lastBackupKey && now - lastBackupAt < 900) return
            lastBackupAt = now; lastBackupKey = key
            val reason = intent.getStringExtra("reason")
            if (reason != null && !strict)
                LockLauncher.launchBlock(c, "backup:$key", reason,
                    intent.getStringExtra("key") ?: fg)
            else LockLauncher.launch(c, "backup:$key", fg)
        }
        fun hardIntent(offender: String): Intent = when {
            Prefs.taskLockActive(c) -> Intent(c, TaskAlertActivity::class.java)
                .putExtra("taskId", Prefs.getStr(c, "taskLockTaskId"))
                .putExtra("dateKey", Prefs.getStr(c, "taskLockDateKey"))
                .putExtra("firedAtMs", Prefs.taskLockFiredAtMs(c)
                    .takeIf { it > 0 } ?: now)
            Prayer.locked(c) -> Intent(c, PrayerLockActivity::class.java)
            else -> Intent(c, BlockActivity::class.java)
                .putExtra("reason", when {
                    Prefs.sleepLocked(c) ||
                        Prefs.routinesActiveNow(c).isNotEmpty() -> "routine"
                    Prefs.sessionEnd(c) > 0 -> "session"
                    else -> "study" })
                .putExtra("key", offender.ifEmpty { c.packageName })
        }

        // Escape surfaces (Settings/uninstall/permission) are
        // covered under ANY protection, emergency included:
        // uninstall never opens. Checked before Bag/call.
        if (fg.isNotEmpty() && fg != c.packageName &&
            Apps.isEscapePackage(fg) && Prefs.protectionActive(c)) {
            launch("escape:$fg", hardIntent(fg)); return
        }
        if (strict) {
            // Verified Bag (launch token) / live call / own lock
            // page in front: the one owner hides the cover.
            if (BlockerEngine.mayHide(c)) { LockCover.hide(c); return }
            if (fg.isNotEmpty() && CallGuard.isCallScreen(c, fg)) {
                BlockerEngine.markVerifiedSafe(c, fg)
                LockCover.hide(c); return
            }
            if (fg.isNotEmpty() && Apps.isKeyboard(c, fg)) {
                BlockerEngine.tick(c); return
            }
            // Home/Recents/SystemUI: cover is already ON (default);
            // the lock page returns after 1s. Any app tap in that
            // second is caught by the launcher click guard / the
            // offender branch below, Bag included (no token).
            if (fg.isNotEmpty() && (Apps.isLauncher(c, fg) ||
                    fg.startsWith("com.android.systemui"))) {
                // No Home grace (v1.0.2): lock page returns at once.
                Prefs.clearBagLaunch(c)
                launch("home:$fg", hardIntent(fg))
                return
            }
            if (fg.isNotEmpty() && fg != c.packageName &&
                Apps.isBagExempt(c, fg) && !Prefs.sleepLocked(c) &&
                !Prefs.taskLockActive(c) && !Prayer.locked(c)) {
                BlockerEngine.markVerifiedSafe(c, fg)
                LockCover.hide(c); return
            }
            // Offender, own-but-not-resumed, or unknown/stale fg:
            // fail-closed cover + lock page (throttled launch).
            if (fg.isNotEmpty() && fg != c.packageName)
                BlockAttempts.recordBlockAttempt(
                    c, fg, BlockerEngine.hardLockName(c) ?: "strict")
            launch("strict:${BlockerEngine.hardLockName(c)}:$fg",
                hardIntent(fg))
            return
        }
        if (fg.isEmpty() || fg == c.packageName ||
            CallGuard.isCallScreen(c, fg) || Apps.isKeyboard(c, fg) ||
            fg.startsWith("com.android.systemui") ||
            Apps.isLauncher(c, fg)) return
        // ---- Candidate hard blocks (no strict lock) ----
        val pausePkg = Prefs.pauseGuardPkg(c)
        if (pausePkg.isNotEmpty() && fg == pausePkg) {
            launch("pause:$fg", Intent(c, PauseActivity::class.java)
                .putExtra("pkg", pausePkg)); return
        }
        val bagExempt = Apps.isBagExempt(c, fg)
        if (bagExempt) return // Bag usable outside strict locks
        // Scoped routine: only its selected apps hard-block.
        if (Prefs.routineBlocking(c, fg) != null) {
            BlockAttempts.recordBlockAttempt(c, fg, "routine")
            launch("routine:$fg", Intent(c, BlockActivity::class.java)
                .putExtra("reason", "routine").putExtra("key", fg)); return
        }
        // App limit + cycle + open limit.
        val limit = Prefs.limits(c)[fg]
        if (limit != null && limit > 0) {
            val cycle = Prefs.cycleTick(c, "app:$fg")
            val used = Apps.usageTodayMs(c, fg)
            val reason = when {
                cycle == -1L -> "cycle"
                Prefs.appCycleOn(c) && cycle != 0L -> "cycle"
                used >= 0 && used >= limit * 60000L -> "limit"
                else -> null
            }
            if (reason != null) {
                BlockAttempts.recordBlockAttempt(c, fg, reason)
                launch("$reason:$fg", Intent(c, BlockActivity::class.java)
                    .putExtra("reason", reason).putExtra("key", fg)); return
            }
        }
        val openLimit = Prefs.openLimits(c)[fg]
        if (openLimit != null && openLimit > 0 &&
            Prefs.opensToday(c, fg) > openLimit) {
            launch("limit:$fg", Intent(c, BlockActivity::class.java)
                .putExtra("reason", "limit").putExtra("key", fg)); return
        }
        // Scan-blind backup: accessibility events dead, so the
        // Reels/Website/Adult node scan cannot run. Reels hard-
        // blocks its apps; Website/Adult remind (never silent).
        if (eventsDead()) {
            val reelsApps = setOf("com.google.android.youtube",
                "com.instagram.android", "com.facebook.katana",
                "com.facebook.lite", "com.zhiliaoapp.musically",
                "com.ss.android.ugc.trill", "com.snapchat.android",
                "com.pinterest")
            when {
                fg in reelsApps && Prefs.getBool(c, "reelsBlock") -> {
                    BlockAttempts.recordBlockAttempt(c, fg, "reels")
                    launch("reels:$fg", Intent(c, BlockActivity::class.java)
                        .putExtra("reason", "reels").putExtra("key", "reels"))
                }
                Apps.isBrowser(c, fg) && Prefs.getBool(c, "adultShieldOn") ->
                    Reminder.maybeShow(c, "Adult site")
                Apps.isBrowser(c, fg) &&
                    Prefs.getBool(c, "websiteBlock", true) &&
                    Prefs.websites(c).isNotEmpty() ->
                    Reminder.maybeShow(c, "Website reminder")
            }
        }
    }
    /** Is a guard service needed right now (routine/session/limit
     *  enforcement must survive accessibility death)? */
    fun guardNeeded(c: Context): Boolean =
        Prefs.taskLockActive(c) || Prefs.showerLockActive(c) ||
            Prefs.urgeLockActive(c) ||
            Prefs.pauseGuardPkg(c).isNotEmpty() ||
            Prefs.protectionActive(c) ||
            Prefs.dailyEmergencyUnlocked(c) || Prefs.sleepEmergencyUnlocked(c) ||
            Prefs.sessionRunning(c) || Prefs.studyFocusBlocking(c) ||
            Prefs.routinesActiveNow(c).isNotEmpty() ||
            (Prefs.nextRoutineStartInMs(c) in 0..180000L) ||
            Prefs.limits(c).isNotEmpty() ||
            Prefs.openLimits(c).isNotEmpty() ||
            Prayer.locked(c) || SmartBreak.restActive(c) ||
            Prefs.getBool(c, "pauseOn") ||
            Prefs.getBool(c, "reelsBlock") ||
            Prefs.getBool(c, "adultShieldOn") ||
            (Prefs.getBool(c, "websiteBlock", true) &&
                Prefs.websites(c).isNotEmpty())
}


/**
 * PRIMARY enforcement (v1.0.2): the lock ACTIVITY, launched the
 * instant an accessibility event / guard tick sees an offender.
 * The overlay cover is only a delayed fallback if the activity
 * did not resume (EMUI background-launch swallow) — v1.0.0/1.0.1
 * made the cover primary and on the user's phone it attached
 * late/never, so YouTube stayed usable under a "Tap to return"
 * sheet. Every launch + resume check is logged for diagnostics:
 * LOCK-LAUNCH -> LOCK-RESUMED proves it worked;
 * LOCK-NOT-RESUMED proves EMUI swallowed the launch, and then
 * the full-screen-intent notification + cover fire as fallback.
 */
object LockLauncher {
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var lastLaunchAt = 0L
    @Volatile private var lastKey = ""
    @Volatile var launches = 0
    fun state(): String = "launches=$launches lastKey=$lastKey " +
        "lastLaunchAge=${if (lastLaunchAt == 0L) -1 else System.currentTimeMillis() - lastLaunchAt}ms"

    fun hardIntent(c: Context, offender: String): Intent = when {
        Prefs.taskLockActive(c) -> Intent(c, TaskAlertActivity::class.java)
            .putExtra("taskId", Prefs.getStr(c, "taskLockTaskId"))
            .putExtra("dateKey", Prefs.getStr(c, "taskLockDateKey"))
            .putExtra("firedAtMs", Prefs.taskLockFiredAtMs(c)
                .takeIf { it > 0 } ?: System.currentTimeMillis())
        Prayer.locked(c) -> Intent(c, PrayerLockActivity::class.java)
        Prefs.urgeLockActive(c) -> Intent(c, HabitUrgeActivity::class.java)
        Prefs.showerLockActive(c) -> Intent(c, ShowerLockActivity::class.java)
        else -> Intent(c, BlockActivity::class.java)
            .putExtra("reason", when {
                Prefs.sleepLocked(c) ||
                    Prefs.routinesActiveNow(c).isNotEmpty() -> "routine"
                Prefs.sessionEnd(c) > 0 -> "session"
                else -> "study" })
            .putExtra("key", offender.ifEmpty { c.packageName })
    }

    private fun flags(i: Intent): Intent = i.addFlags(
        Intent.FLAG_ACTIVITY_NEW_TASK or
            Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_SINGLE_TOP or
            Intent.FLAG_ACTIVITY_NO_ANIMATION)

    /** Launch the live hard-lock page NOW. Throttled only against
     *  relaunching the same page for the same offender inside
     *  800ms; a new offender or [force] launches instantly. */
    fun launch(c: Context, source: String,
               offender: String = BlockerHeartbeat.lastForeground,
               force: Boolean = false): Boolean {
        if (Prefs.ownForeground(c)) return false
        val key = "${BlockerEngine.hardLockName(c)}:$offender"
        val now = System.currentTimeMillis()
        if (!force && key == lastKey && now - lastLaunchAt < 800) return false
        lastKey = key; lastLaunchAt = now; launches++
        BlockerEngine.noteShow()
        BlockerEngine.log(c, "LOCK-LAUNCH src=$source hard=${BlockerEngine.hardLockName(c)} fg=$offender")
        try { c.startActivity(flags(hardIntent(c, offender))) }
        catch (e: Exception) {
            BlockerEngine.log(c, "LOCK-LAUNCH-FAILED ${e.javaClass.simpleName}")
            try { Notify.fullScreenBlock(c) } catch (_: Exception) {}
            return false
        }
        verifyResumed(c, source)
        return true
    }

    /** Candidate hard block (limit/Reels/scoped routine/pause):
     *  same instant activity launch, no cover first. */
    fun launchBlock(c: Context, source: String, reason: String,
                    key: String, force: Boolean = false): Boolean {
        if (Prefs.ownForeground(c)) return false
        val k = "$reason:$key"
        val now = System.currentTimeMillis()
        if (!force && k == lastKey && now - lastLaunchAt < 800) return false
        lastKey = k; lastLaunchAt = now; launches++
        BlockerEngine.noteShow()
        BlockerEngine.log(c, "LOCK-LAUNCH src=$source reason=$reason fg=$key")
        return try {
            c.startActivity(flags(Intent(c, BlockActivity::class.java)
                .putExtra("reason", reason).putExtra("key", key)))
            verifyResumed(c, source)
            true
        } catch (e: Exception) {
            BlockerEngine.log(c, "LOCK-LAUNCH-FAILED ${e.javaClass.simpleName}")
            try { Notify.fullScreenBlock(c) } catch (_: Exception) {}
            false
        }
    }

    /** 450ms after launch: did the lock page actually resume?
     *  If not (and no verified Bag/call surface), EMUI swallowed
     *  the background launch — fire the BAL-exempt full-screen
     *  intent and only then raise the overlay cover fallback. */
    private fun verifyResumed(c: Context, source: String) {
        val app = c.applicationContext
        handler.postDelayed({
            if (Prefs.ownForeground(app)) return@postDelayed
            if (BlockerEngine.strictLock(app) && BlockerEngine.mayHide(app))
                return@postDelayed
            if (!BlockerEngine.strictLock(app) &&
                BlockerHeartbeat.lastForeground == app.packageName)
                return@postDelayed
            BlockerEngine.log(app, "LOCK-NOT-RESUMED src=$source " +
                "fg=${BlockerHeartbeat.lastForeground} cover=${LockCover.state()}")
            try { Notify.fullScreenBlock(app) } catch (_: Exception) {}
            LockCover.showFallback(app)
        }, 450)
    }
}

/**
 * Shared full-screen lock cover (overlay). ROOT-CAUSE FIX: the cover
 * used to live inside BlockOnAccessibilityService, so when EMUI
 * froze/killed that service the cover died with it and the backup
 * guard was left with startActivity only — which EMUI blocks from
 * the background (separate "pop-up while running in background"
 * permission), so offenders (Proton VPN) stayed open freely.
 * Now ANY guard (accessibility, FocusService backup, floating
 * pill) can show/hide the same pre-attached cover: a visibility
 * flip, no activity launch needed, instant and smooth. Tap
 * returns to the right lock screen. If overlay permission is off,
 * a throttled full-screen-intent notification is the fallback
 * launch path (BAL-exempt), never a silent no-op.
 */
object LockCover {
    private val handler = Handler(Looper.getMainLooper())
    @Volatile private var view: TextView? = null
    @Volatile private var lastFsiAt = 0L
    /** Desired visibility, owned here. v1.0.1 root-cause fix:
     *  prepare() used to detach+re-add any view that was not yet
     *  attached — but isAttachedToWindow is false right after
     *  addView until WindowManager attaches it, and ticks run
     *  every 200-250ms from two services, so the cover was
     *  removed and re-added (GONE) before it could ever attach:
     *  diagnostics showed COVER-ADDED attached=false x3 in 1s
     *  and TICK SHOW cover visible=false while YouTube ran.
     *  Now an attach-pending view is left alone, desiredVisible
     *  is applied on attach, and show() falls back to launching
     *  the lock page whenever the cover is not actually visible. */
    @Volatile private var desiredVisible = false
    @Volatile private var addedAt = 0L
    @Volatile private var wmContext: Context? = null
    /** Live accessibility service: its TYPE_ACCESSIBILITY_OVERLAY
     *  window needs NO "Display over other apps" permission and
     *  sits above every app — the old TYPE_APPLICATION_OVERLAY
     *  cover silently did not exist when overlay permission was
     *  off/revoked, leaving only BAL-blocked activity launches. */
    @Volatile var a11y: BlockOnAccessibilityService? = null
    fun state(): String {
        val tv = view ?: return "none desired=$desiredVisible"
        return "attached=${tv.isAttachedToWindow} visible=${tv.visibility == View.VISIBLE} desired=$desiredVisible a11y=${a11y != null}"
    }
    private fun detach(c: Context) {
        val tv = view ?: return
        view = null; addedAt = 0L
        // Remove through the SAME context that added the window
        // (accessibility service vs app): removing via a different
        // context can silently fail and leak a dead window.
        val ctx = wmContext ?: c.applicationContext
        wmContext = null
        try { ctx.getSystemService(WindowManager::class.java)
            ?.removeView(tv) } catch (_: Exception) {}
    }
    fun prepare(c: Context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { prepare(c) }; return
        }
        val existing = view
        if (existing != null) {
            if (existing.isAttachedToWindow) {
                existing.visibility =
                    if (desiredVisible) View.VISIBLE else View.GONE
                return
            }
            // Attach-pending is NORMAL right after addView: leave
            // it alone. Only a view still unattached after 2s is
            // a true EMUI detach (cache clear, permission flip)
            // worth removing and re-adding.
            if (System.currentTimeMillis() - addedAt < 2000) return
            BlockerEngine.log(c, "COVER-DETACHED-RETRY")
            detach(c)
        }
        if (!BlockerHeartbeat.guardNeeded(c)) return
        val svc = a11y
        if (svc == null && !Settings.canDrawOverlays(c)) return
        try {
            val app = c.applicationContext
            val tv = TextView(app).apply {
                text = "BlockOn\n\nFocus mode on\nTap to return"
                gravity = Gravity.CENTER
                textSize = 24f
                setTextColor(Ocean.Text.toArgb())
                setBackgroundColor(Ocean.Bg.toArgb())
                visibility = if (desiredVisible) View.VISIBLE else View.GONE
                addOnAttachStateChangeListener(
                    object : View.OnAttachStateChangeListener {
                        override fun onViewAttachedToWindow(v: View) {
                            v.visibility =
                                if (desiredVisible) View.VISIBLE else View.GONE
                            BlockerEngine.log(app,
                                "COVER-ATTACHED visible=${v.visibility == View.VISIBLE}")
                        }
                        override fun onViewDetachedFromWindow(v: View) {
                            BlockerEngine.log(app, "COVER-DETACHED")
                        }
                    })
                setOnTouchListener { _, e ->
                    if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                        returnToLock(app)
                    }
                    true
                }
            }
            val type = if (svc != null)
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            else if (Build.VERSION.SDK_INT >= 26)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT, type,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.OPAQUE)
            lp.gravity = Gravity.CENTER
            val wmCtx: Context = svc ?: app
            wmCtx.getSystemService(WindowManager::class.java)?.addView(tv, lp)
            view = tv; wmContext = wmCtx
            addedAt = System.currentTimeMillis()
            BlockerEngine.log(c, "COVER-ADDED type=$type desired=$desiredVisible")
        } catch (e: Exception) {
            view = null
            BlockerEngine.log(c, "COVER-ADD-FAILED ${e.javaClass.simpleName}")
        }
    }
    /** v1.0.2: cover is NOT primary. A strict lock launches its
     *  lock activity instantly; the cover only appears via
     *  [showFallback] if that activity did not resume. */
    fun show(c: Context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { show(c) }; return
        }
        desiredVisible = true
        prepare(c)
        if (BlockerEngine.strictLock(c)) {
            LockLauncher.launch(c, "cover-show")
            return
        }
        showFallback(c)
    }
    /** Overlay cover itself — delayed fallback only. */
    fun showFallback(c: Context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { showFallback(c) }; return
        }
        if (Prefs.ownForeground(c)) return
        if (BlockerEngine.strictLock(c) && BlockerEngine.mayHide(c)) return
        BlockerEngine.noteShow()
        desiredVisible = true
        prepare(c)
        val tv = view
        if (tv != null) {
            tv.visibility = View.VISIBLE
            if (tv.isAttachedToWindow) { tv.bringToFront(); return }
        }
        val now = System.currentTimeMillis()
        if (now - lastFsiAt < 1500) return
        lastFsiAt = now
        BlockerEngine.log(c, "COVER-NOT-VISIBLE overlay=${Settings.canDrawOverlays(c)} a11y=${a11y != null} cover=${state()}")
        try { Notify.fullScreenBlock(c) } catch (_: Exception) {}
    }
    fun hide(c: Context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { hide(c) }; return
        }
        if (!BlockerEngine.mayHide(c)) return
        desiredVisible = false
        val tv = view ?: return
        if (BlockerHeartbeat.guardNeeded(c)) tv.visibility = View.GONE
        else detach(c)
    }
    fun remove(c: Context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { remove(c) }; return
        }
        if (!BlockerEngine.mayHide(c)) return
        desiredVisible = false
        detach(c)
    }
    private fun returnToLock(c: Context) {
        LockLauncher.launch(c, "cover-tap", force = true)
    }
}

class BlockOnAccessibilityService : AccessibilityService() {
    private var foreground = ""
    private var lastBlockAt = 0L
    private var lastBlockKey = ""
    private var lastPausePkg = ""
    private var lastPauseAt = 0L
    private var lastRelaunchAt = 0L
    private var lastScanAt = 0L
    private var lastContentHandledAt = 0L
    private var lastRecheckAt = 0L
    private var lastCountedPkg = ""
    private var lastCountedAt = 0L
    private var lastWindowCheckAt = 0L
    private val dismissTries = mutableMapOf<String, Int>()
    private val handler = Handler(Looper.getMainLooper())
    private var watchdogOn = false
    private var lastFocusVerifyAt = 0L
    private var homeGraceUntil = 0L
    private val homeReturnRunnable = Runnable {
        homeGraceUntil = 0L
        // Home/Recents >1s under ANY strict lock (Focus/Routine/
        // Task/Namaz) returns to that lock page. Cover was ON
        // during the second, so no icon could be tapped through.
        if (BlockerEngine.strictLock(this) &&
            (Apps.isLauncher(this, foreground) ||
                foreground.startsWith("com.android.systemui"))) {
            showLockOverlay(); returnToHardLock()
        }
    }

    /** Relaunch the live hard-lock page (Task/Namaz own screens,
     *  else the Focus/Routine block page). One choice, everywhere. */
    private fun returnToHardLock() {
        LockLauncher.launch(this, "event", foreground)
    }
    /** Home gets a 1s grace with the ◎ Focus pill on screen, then the
     *  focus page returns. Any app click/long-press or escape surface
     *  during the grace supersedes it instantly (see event handler). */
    private fun scheduleHomeReturn() {
        // v1.0.2: NO Home grace. The 1s window was the escape
        // hatch on EMUI (tap raced the return, click events often
        // never arrived). Lock activity launches instantly.
        homeGraceUntil = 0L
        handler.removeCallbacks(homeReturnRunnable)
        if (BlockerEngine.strictLock(this)) returnToHardLock()
        FloatingTimerService.sync(this)
    }
    private fun cancelHomeGrace() {
        homeGraceUntil = 0L
        handler.removeCallbacks(homeReturnRunnable)
    }
    private fun inHomeGrace(): Boolean = false // v1.0.2: no grace

    // Apps where a selected Shorts/Reels/Clips surface is meaningful.
    private val reelsApps = setOf(
        "com.google.android.youtube", "com.instagram.android", "com.facebook.katana",
        "com.facebook.lite", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
        "com.snapchat.android", "com.pinterest"
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        LockCover.a11y = this
        BlockerHeartbeat.at = System.currentTimeMillis()
        // A session may have expired (or a Pomodoro phase ended) while the
        // service / phone was off. Timestamps in prefs decide, not uptime.
        try {
            Prefs.pruneOldPrefs(this)
            Prefs.recoverPendingCredits(this)
            Prefs.trackRoutines(this)
            if (Prefs.reconcileSession(this)) FocusService.start(this)
            else FocusService.syncGuard(this)
            Prefs.resetOwnForeground(this)
            FloatingTimerService.sync(this)
            Prefs.scheduleRoutines(this)
            Pinned.scheduleAll(this)
            TaskScheduler.scheduleAll(this)
        } catch (_: Exception) {}
        startWatchdog()
        // The user may already be sitting in Gallery/another app when the
        // service is switched on mid-session.
        handler.postDelayed({ checkWindows(); enforceLockForeground(force = true) }, 250)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        // Force-remove: hideLockOverlay keeps the cover attached while
        // a lock runs, which would leak the window after service death.
        // Shared cover must survive accessibility death while a lock
        // runs — backup guard owns it then. Only detach when idle.
        if (!Prefs.protectionActive(this) && !Prayer.locked(this))
            removeLockOverlay()
        watchdogOn = false
        if (LockCover.a11y === this) LockCover.a11y = null
        handler.removeCallbacksAndMessages(null)
        // Guard service takes over enforcement while we are gone.
        try { FocusService.syncGuard(this) } catch (_: Exception) {}
        warnAccessibilityOff()
        super.onDestroy()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        // Shared cover must survive accessibility death while a lock
        // runs — backup guard owns it then. Only detach when idle.
        if (!Prefs.protectionActive(this) && !Prayer.locked(this))
            removeLockOverlay()
        watchdogOn = false
        if (LockCover.a11y === this) LockCover.a11y = null
        handler.removeCallbacksAndMessages(null)
        try { FocusService.syncGuard(this) } catch (_: Exception) {}
        warnAccessibilityOff()
        return super.onUnbind(intent)
    }

    /** Accessibility switched off/killed: say so at once and keep
     *  the backup guard enforcing package blockers. Android lets
     *  the owner always turn accessibility off — honest limit —
     *  but it must never happen silently. */
    private fun warnAccessibilityOff() {
        try {
            if (Prefs.protectionActive(this) ||
                Prefs.limits(this).isNotEmpty() ||
                Prefs.routines(this).any { it.on } ||
                Prefs.getBool(this, "reelsBlock"))
                Notify.show(this, 48, "BlockOn protection is off",
                    "Accessibility is off. Turn BlockOn back on in Permissions.", high = true)
            FocusService.syncGuard(this)
            BlockerHeartbeat.backupEnforce(this, force = true)
        } catch (_: Exception) {}
    }

    /**
     * Periodic backstop: catches a floating/Gallery window that emitted
     * no usable event, a routine starting while the user sits in one app,
     * and finishes the session at 00 even if FocusService and the exact
     * alarm were both killed. Near the end it wakes at the end itself.
     */
    private val watchdog = object : Runnable {
        override fun run() {
            if (!watchdogOn) return
            BlockerHeartbeat.at = System.currentTimeMillis()
            var nextDelay = 1000L
            try { nextDelay = watchdogTick() } catch (_: Exception) {}
            // NEVER die: an exception anywhere above must not kill
            // the heartbeat (that silently stopped every blocker).
            if (watchdogOn) handler.postDelayed(this, nextDelay)
        }
    }
    private fun watchdogTick(): Long {
            BlockerHeartbeat.at = System.currentTimeMillis()
            try { BlockerEngine.tick(this) } catch (_: Exception) {}
            // Verify foreground from the active-window root even
            // when events stop arriving: safe root refreshes the
            // verified-safe stamp, offender root blocks at once,
            // null root leaves backup fail-closed cover to decide.
            if (Prefs.sessionBlockingNow(this) || sleepLocked() ||
                Prefs.routinesActiveNow(this).isNotEmpty() ||
                Prefs.taskLockActive(this) || Prayer.locked(this)) {
                try {
                    val rootPkg = rootInActiveWindow?.packageName?.toString() ?: ""
                    if (rootPkg.isNotEmpty()) {
                        // Root is ground truth: refresh foreground so
                        // sitting in own/Bag app never goes stale and
                        // the cover never drops over the wrong app.
                        BlockerHeartbeat.lastForeground = rootPkg
                        BlockerHeartbeat.lastForegroundAt = System.currentTimeMillis()
                        if (rootPkg == packageName) {
                            foreground = rootPkg
                        } else if (Apps.isBagExempt(this, rootPkg) ||
                            CallGuard.isCallScreen(this, rootPkg)) {
                            BlockerEngine.markVerifiedSafe(this, rootPkg)
                            foreground = rootPkg
                        } else if (!Apps.isSessionTransientSafe(rootPkg)) {
                            foreground = rootPkg
                            if (Prefs.sessionBlockingNow(this) || sleepLocked()) {
                                showLockOverlay()
                                if (sleepLocked() || Apps.isLauncher(this, rootPkg))
                                    showBlock("routine", rootPkg, force = true)
                                else showBlock(
                                    if (Prefs.sessionEnd(this) > 0) "session"
                                    else "study", rootPkg, force = true)
                            } else {
                                // Routine/task/prayer offender seen via
                                // root while events are frozen.
                                BlockerHeartbeat.backupEnforce(this, force = true)
                            }
                        }
                    }
                } catch (_: Exception) {}
            }
            try { SmartBreak.tick(this@BlockOnAccessibilityService, foreground) } catch (_: Exception) {}
            var delay = 200L
            try {
                if (Prefs.taskLockActive(this@BlockOnAccessibilityService) ||
                    Prefs.showerLockActive(this@BlockOnAccessibilityService) ||
                    Prefs.urgeLockActive(this@BlockOnAccessibilityService) ||
                    Prefs.pauseGuardPkg(this@BlockOnAccessibilityService).isNotEmpty()) {
                    delay = 200L
                    if (Prefs.protectionActive(this@BlockOnAccessibilityService))
                        prepareLockOverlay()
                    checkWindows()
                    enforceShortLockForeground()
                }
                if (Prefs.protectionActive(this@BlockOnAccessibilityService)) prepareLockOverlay()
                val end = Prefs.sessionEnd(this@BlockOnAccessibilityService)
                val now = System.currentTimeMillis()
                when {
                    end in 1..now -> Prefs.reconcileSession(this@BlockOnAccessibilityService)
                    end > now -> {
                        if (end - now <= 3000) delay = (end - now + 10).coerceAtLeast(50)
                        if (Prefs.sessionBlockingNow(this@BlockOnAccessibilityService)) {
                            // Bag/own/call foreground: stay smooth, verify
                            // the focus page is still underneath every 5s.
                            // Anything else: check at once.
                            val fgNow = foreground
                            val safeNow = fgNow == packageName ||
                                Apps.isBagExempt(this@BlockOnAccessibilityService, fgNow) ||
                                CallGuard.isCallScreen(this@BlockOnAccessibilityService, fgNow)
                            if (safeNow) {
                                // Tracked foreground can be STALE (EMUI
                                // drops window-state events): it saying
                                // "BlockOn/Bag" must never mean "safe"
                                // for 5s while a non-Bag app is really
                                // open. Verify against UsageStats +
                                // windows every tick (throttled inside);
                                // Bag stays smooth, no scan of Bag UI.
                                delay = 500L
                                enforceLockForeground()
                                if (now - lastFocusVerifyAt >= 1000) {
                                    lastFocusVerifyAt = now; checkWindows()
                                }
                            } else if (!(Apps.isLauncher(this@BlockOnAccessibilityService, fgNow) && inHomeGrace())) { checkWindows(); enforceLockForeground(force = true) }
                        } else hideLockOverlay()
                    }
                    else -> {
                        // Study focus (no timed session): permanent page.
                        // Bag exit / Home / Recents / any non-Bag app
                        // returns to the focus page at once.
                        if (Prefs.studyFocusBlocking(this@BlockOnAccessibilityService)) {
                            val fgNow = foreground
                            val safeNow = fgNow == packageName ||
                                Apps.isBagExempt(this@BlockOnAccessibilityService, fgNow) ||
                                CallGuard.isCallScreen(this@BlockOnAccessibilityService, fgNow)
                            if (safeNow) {
                                // Tracked foreground can be STALE (EMUI
                                // drops window-state events): it saying
                                // "BlockOn/Bag" must never mean "safe"
                                // for 5s while a non-Bag app is really
                                // open. Verify against UsageStats +
                                // windows every tick (throttled inside);
                                // Bag stays smooth, no scan of Bag UI.
                                delay = 500L
                                enforceLockForeground()
                                if (now - lastFocusVerifyAt >= 1000) {
                                    lastFocusVerifyAt = now; checkWindows()
                                }
                            } else if (!(Apps.isLauncher(this@BlockOnAccessibilityService, fgNow) && inHomeGrace())) { checkWindows(); enforceLockForeground(force = true) }
                        } else if (!sleepLocked()) hideLockOverlay()
                        // Routine just ended while user was elsewhere:
                        // queue its Congratulations (correct name/id,
                        // overlapping routines tracked separately).
                        Prefs.trackRoutines(this@BlockOnAccessibilityService)
                        // Sleep routine locks Bag and Home too.
                        if (sleepLocked() && foreground != packageName &&
                            !CallGuard.isCallScreen(this@BlockOnAccessibilityService, foreground)) {
                            showLockOverlay(); showBlock("routine", this@BlockOnAccessibilityService.foreground, force = true)
                        }
                        // No session: a routine/limit may still begin while
                        // the user stays inside one app with no events.
                        // UsageStats fallback: tracked fg can be stale
                        // (own/launcher) while a routine/limited/Reels
                        // app is really open with no usable event.
                        val usageFg = if (now - lastRecheckAt >= 700)
                            Apps.foregroundByUsage(this@BlockOnAccessibilityService) else ""
                        val fg = if (usageFg.isNotEmpty()) usageFg else foreground
                        if (fg.isNotEmpty() && fg != packageName &&
                            (!Apps.isSystemSafe(this@BlockOnAccessibilityService, fg) ||
                                isEscapeSurface(fg, "")) &&
                            !Apps.isLauncher(this@BlockOnAccessibilityService, fg) &&
                            now - lastRecheckAt >= 700
                        ) {
                            lastRecheckAt = now; foreground = fg
                            if (!enforce(fg, countOpen = false, fromOpen = false))
                                scanContent(fg)
                        }
                    }
                }
            } catch (_: Exception) {}
            if (!Prefs.sessionBlockingNow(this@BlockOnAccessibilityService) &&
                !sleepLocked()) {
                val scanActive = Prefs.getBool(this@BlockOnAccessibilityService, "reelsBlock") ||
                    (Prefs.getBool(this@BlockOnAccessibilityService, "websiteBlock", true) &&
                        Prefs.websites(this@BlockOnAccessibilityService).isNotEmpty())
                delay = when {
                    Prefs.routinesActiveNow(this@BlockOnAccessibilityService).isNotEmpty() -> 500L
                    scanActive -> 600L
                    Prefs.routines(this@BlockOnAccessibilityService).any { it.on } ||
                        Prefs.limits(this@BlockOnAccessibilityService).isNotEmpty() ||
                        Prefs.openLimits(this@BlockOnAccessibilityService).isNotEmpty() -> 1000L
                    else -> 3000L
                }
                // Keep the guard service armed while a routine is
                // running/near or a limited app is in front, so
                // enforcement survives accessibility death (#4).
                if (BlockerHeartbeat.guardNeeded(this@BlockOnAccessibilityService))
                    FocusService.syncGuard(this@BlockOnAccessibilityService)
                if ((Prefs.routinesActiveNow(this@BlockOnAccessibilityService)
                        .isNotEmpty() || Prefs.limits(this@BlockOnAccessibilityService)
                        .isNotEmpty() || Prefs.getBool(this@BlockOnAccessibilityService, "pauseOn") ||
                        Prefs.getBool(this@BlockOnAccessibilityService, "reelsBlock") ||
                        Prefs.websites(this@BlockOnAccessibilityService).isNotEmpty()) &&
                    System.currentTimeMillis() - lastFocusVerifyAt >= 1000) {
                    lastFocusVerifyAt = System.currentTimeMillis(); checkWindows()
                }
            }
            return delay
    }

    private fun startWatchdog() {
        if (watchdogOn) return
        watchdogOn = true
        handler.postDelayed(watchdog, 200)
    }

    /** Sleep/Sleeping routine active and no emergency unlock running:
     *  no Bag, no Home — only calls, shade and the routine screen. */
    private fun sleepLocked(): Boolean = Prefs.sleepLocked(this)


    private var lastShortLockAt = 0L
    private fun relaunchTaskLock() {
        val now = System.currentTimeMillis()
        if (now - lastShortLockAt < 100) return
        lastShortLockAt = now
        LockLauncher.launch(this, "task-relaunch", foreground, force = true)
    }
    private fun relaunchPause(pkg: String) {
        val now = System.currentTimeMillis()
        if (now - lastShortLockAt < 250) return
        lastShortLockAt = now
        try {
            startActivity(Intent(this, PauseActivity::class.java)
                .putExtra("pkg", pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION))
        } catch (_: Exception) {}
    }
    /** UsageStats backstop for the short locks (missed events). */
    private fun enforceShortLockForeground() {
        Reminder.active(this)?.let { Reminder.maybeShow(this, it) }
        if (Prefs.taskLockActive(this) || Prayer.locked(this)) {
            BlockerHeartbeat.backupEnforce(this, force = true); return
        }
        val pausePkg = Prefs.pauseGuardPkg(this)
        if (pausePkg.isEmpty()) return
        val fg = Apps.foregroundByUsage(this).ifEmpty { foreground }
        if (fg == pausePkg) relaunchPause(pausePkg)
    }
    /**
     * Short home locks: Task 30s (no Bag), Shower (Bag per session/
     * routine rules), 10s pause. Home/recents/split/other apps
     * relaunch the lock screen until it auto-releases; emergency
     * calls, keyboard and shade stay usable. Returns true when the
     * event was consumed by a short lock.
     */
    private fun shortLockGuard(pkg: String, cls: String, type: Int): Boolean {
        // Task/Namaz hard-block in onAccessibilityEvent/enforce;
        // Habit/Shower/Break remind; 10s pause hard-blocks here.
        Reminder.active(this)?.let { Reminder.maybeShow(this, it) }
        val pausePkg = Prefs.pauseGuardPkg(this)
        if (pausePkg.isEmpty() || pkg != pausePkg) return false
        if (CallGuard.isCallScreen(this, pkg)) return false
        foreground = pkg
        showLockOverlay(); relaunchPause(pausePkg)
        scheduleWindowCheck(250)
        return true
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        BlockerHeartbeat.at = System.currentTimeMillis()
        BlockerHeartbeat.lastEventAt = System.currentTimeMillis()
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg.isEmpty()) return
        val cls = event.className?.toString() ?: ""
        val type = event.eventType
        val bag = Prefs.bag(this)
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            BlockerHeartbeat.lastForeground = pkg
            BlockerHeartbeat.lastForegroundAt = System.currentTimeMillis()
            BlockerEngine.noteForeground(this, pkg)
            if (pkg == packageName || Apps.isLauncher(this, pkg) ||
                pkg.startsWith("com.android.systemui"))
                Prefs.clearBagLaunch(this)
            BlockerEngine.markVerifiedSafe(this, pkg)
            // Leaving an app/Reels surface: stop its cycle period
            // clock so away time is never billed on return.
            if (foreground.isNotEmpty() && foreground != pkg) {
                Prefs.cycleAnchor(this, "app:$foreground")
                if (pkg !in reelsApps) Prefs.cycleAnchor(this, "reels")
            }
        }
        // v1.0.2 FAST PATH: strict lock + offender window event =
        // lock activity launched instantly, before any scan/cover
        // logic. Home/Recents included (no grace). Only own page,
        // live call, keyboard, shade, consent dialogs and (outside
        // Sleep/Task/Namaz) verified Bag apps pass.
        if ((type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) &&
            BlockerEngine.strictLock(this) && pkg != packageName &&
            !CallGuard.isCallScreen(this, pkg) &&
            !Apps.isKeyboard(this, pkg) && !isKeyboardClass(cls) &&
            !Apps.isSessionTransientSafe(pkg) &&
            !(pkg.startsWith("com.android.systemui") && !isRecents(pkg, cls)) &&
            !(Apps.isBagExempt(this, pkg, bag) && !sleepLocked() &&
                !Prefs.taskLockActive(this) && !Prayer.locked(this))) {
            foreground = pkg
            if (isEscapeSurface(pkg, cls))
                try { performGlobalAction(GLOBAL_ACTION_BACK) } catch (_: Exception) {}
            LockLauncher.launch(this, "a11y-event", pkg)
            scheduleWindowCheck(300)
            return
        }
        if (shortLockGuard(pkg, cls, type)) return
        // Content-changed storm throttle (Reels scroll): same
        // foreground app, handled <150ms ago -> nothing new can be
        // decided yet; the watchdog/enforce re-checks still run.
        // Escape/shade/recents/launcher/own events are never throttled.
        if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            pkg == foreground && pkg != packageName &&
            !isEscapeSurface(pkg, cls) && !isShade(pkg, cls) &&
            !isRecents(pkg, cls) && !Apps.isLauncher(this, pkg)) {
            val tNow = System.currentTimeMillis()
            if (tNow - lastContentHandledAt < 150) return
            lastContentHandledAt = tNow
        }
        // Flood cut: content events need no work at all when nothing
        // is configured to block (no session/sleep/routine/scan/limit).
        if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            pkg == foreground && !sessionBlocking() && !sleepLocked() &&
            !isEscapeSurface(pkg, cls) &&
            Prefs.routinesActiveNow(this).isEmpty() &&
            !Prefs.getBool(this, "reelsBlock") &&
            !Prefs.getBool(this, "adultShieldOn") &&
            !(Prefs.getBool(this, "websiteBlock", true) &&
                Prefs.websites(this).isNotEmpty()) &&
            !Prefs.limits(this).containsKey(pkg)) return

        // Launcher click / long-press during focus: instant cover, so an
        // app cannot be opened and the long-press Uninstall menu cannot
        // be reached. Bag/BlockOn labels pass through smoothly; a long
        // press anywhere on Home is covered (hard mode). If EMUI emits
        // no usable label, window-state blocking below still catches
        // the opened app instantly.
        if ((type == AccessibilityEvent.TYPE_VIEW_CLICKED ||
                type == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED) &&
            Prefs.protectionActive(this) && !sleepLocked() &&
            Apps.isLauncher(this, pkg)) {
            val label = (event.text?.joinToString(" ")?.trim().orEmpty()
                .ifEmpty { event.contentDescription?.toString()?.trim().orEmpty() }
                .ifEmpty {
                    try {
                        val src = event.source
                        (src?.text?.toString()?.trim().orEmpty()
                            .ifEmpty { src?.contentDescription?.toString()?.trim().orEmpty() })
                    } catch (_: Exception) { "" }
                }).lowercase()
            // Bag apps open ONLY from the block page: tapping a
            // Bag icon on Home blocks like any other app click.
            val allowedLabel = label == "blockon"
            val uninstallLabel = label.contains("uninstall") ||
                label.contains("app info") || label == "remove"
            val emergencyOnly = !sessionBlocking() && !sleepLocked() &&
                (Prefs.dailyEmergencyUnlocked(this) || Prefs.sleepEmergencyUnlocked(this))
            val scopedRoutineOnly = !BlockerEngine.strictLock(this) &&
                Prefs.routineActiveNow(this) != null && !emergencyOnly
            // Emergency: apps are free, but long-pressing BlockOn
            // (or tapping Uninstall / App info) still hits the block.
            val blockTap = when {
                uninstallLabel -> true
                scopedRoutineOnly &&
                    type == AccessibilityEvent.TYPE_VIEW_CLICKED -> false
                scopedRoutineOnly -> label.isEmpty() || label == "blockon"
                emergencyOnly && type == AccessibilityEvent.TYPE_VIEW_CLICKED -> false
                emergencyOnly -> label.isEmpty() || label == "blockon"
                type == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> true
                // Empty label (EMUI often sends none) cannot be verified
                // as a Bag app: during a session it blocks, never passes.
                else -> !allowedLabel
            }
            if (blockTap) {
                cancelHomeGrace(); foreground = pkg; showLockOverlay()
                try { performGlobalAction(GLOBAL_ACTION_BACK) } catch (_: Exception) {}
                // Any app click incl. Bag from Home -> lock page;
                // uninstall/App-info long-press -> lock page too.
                returnToHardLock()
                scheduleWindowCheck(200)
            }
            return
        }
        if (type == AccessibilityEvent.TYPE_VIEW_CLICKED ||
            type == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED) {
            // Interaction inside a floating window that never took
            // foreground: verify windows instead of discarding.
            if (pkg != packageName && !Apps.isBagExempt(this, pkg, bag) &&
                !CallGuard.isCallScreen(this, pkg) &&
                !Apps.isKeyboard(this, pkg)) scheduleWindowCheck(0)
            return
        }

        // Content-changed flood cut: EMUI delivers a storm of these.
        // Only the tracked foreground app (Reels/website scan, limit
        // re-check) and Bag apps need them; a background app's content
        // event must not run the full guard and starve the real
        // window-state event that blocks. The watchdog's UsageStats
        // check still catches a foreground the events missed.
        if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED &&
            pkg != foreground && pkg !in bag && pkg != packageName &&
            !isEscapeSurface(pkg, cls)) {
            if (sessionBlocking() || sleepLocked() ||
                Prefs.routineActiveNow(this) != null) scheduleWindowCheck(0)
            return
        }

        // Emergency frees ONLY its Focus session (checked in
        // enforce/session branches); routine/limit/Reels/escape
        // enforcement below stays fully on.
        // Hard escape guard FIRST, before Bag/shade/transient handling:
        // Settings, uninstallers, permission screens and security
        // centres can delete BlockOn or switch its permissions off, so
        // during any focus/sleep/routine lock they are covered at once
        // (even if somehow in the Bag) and Back cancels the dialog.
        // Cheap package check first: routine parsing only runs for an
        // actual escape surface, never on every content event.
        val escape = isEscapeSurface(pkg, cls)
        val lockNow = escape && (sessionBlocking() || sleepLocked() ||
            Prefs.taskLockActive(this) || Prayer.locked(this) ||
            Prefs.dailyEmergencyUnlocked(this) ||
            Prefs.sleepEmergencyUnlocked(this) ||
            (Prefs.sessionRunning(this) && Prefs.isPomodoroBreak(this)))
        val routineNow = escape && !lockNow &&
            Prefs.routineActiveNow(this) != null
        if (lockNow || routineNow) {
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                type == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
                pkg == foreground || isVisibleAppWindow(pkg) ||
                isAnyAppWindow(pkg)) {
                cancelHomeGrace(); foreground = pkg
                showLockOverlay()
                try { performGlobalAction(GLOBAL_ACTION_BACK) } catch (_: Exception) {}
                returnToHardLock()
                scheduleWindowCheck(150)
            }
            return
        }

        // Sleep routine first: Bag and Home are locked too. Only the
        // call screen, shade/keyboard and BlockOn itself are exempt.
        if (sleepLocked() && pkg != packageName &&
            !CallGuard.isCallScreen(this, pkg) &&
            !Apps.isKeyboard(this, pkg) && !isKeyboardClass(cls) &&
            !isShade(pkg, cls)) {
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                type == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
                isVisibleAppWindow(pkg)) {
                foreground = pkg
                showBlock("routine", pkg, force = true)
                scheduleWindowCheck(400)
            }
            return
        }

        // Task (Lock-on) / Namaz: HARD everywhere — Home, Recents,
        // Bag apps, every other app return to the lock page.
        // Only own page, live call, keyboard and shade pass.
        if ((Prefs.taskLockActive(this) || Prayer.locked(this)) &&
            pkg != packageName && !CallGuard.isCallScreen(this, pkg) &&
            !Apps.isKeyboard(this, pkg) && !isKeyboardClass(cls) &&
            !isShade(pkg, cls)) {
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                type == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
                isVisibleAppWindow(pkg)) {
                foreground = pkg
                showLockOverlay()
                if (Apps.isLauncher(this, pkg) || isRecents(pkg, cls))
                    scheduleHomeReturn() // cover ON now, page in 1s
                else returnToHardLock()
                scheduleWindowCheck(300)
            }
            return
        }

        // Reels/Shorts activity/fragment class: scan at once, even
        // if the app is in the Bag (Reels block is everywhere).
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            pkg in reelsApps && Prefs.getBool(this, "reelsBlock")) {
            val cl = cls.lowercase()
            if (cl.contains("shorts") || cl.contains("reel") || cl.contains("clips")) {
                foreground = pkg; scanContent(pkg, reelsForce = true)
            }
        }
        // Bag first: fully usable except Sleep (audit #28) — no
        // website/Reels scan, no limit/cycle/pause inside the Bag,
        // in or out of a session. Includes a PWA/TWA in the Bag
        // whose foreground package is its hosting browser.
        if (Apps.isBagExempt(this, pkg, bag)) {
            cancelHomeGrace()
            if (!sleepLocked() &&
                (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                    isVisibleAppWindow(pkg))) hideLockOverlay()
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                foreground = pkg
                BlockerHeartbeat.lastForeground = pkg
            } else if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
                // A floating non-bag window can still appear over the bag.
                checkWindows()
            }
            return
        }
        // Calls always win, including the incoming-call screen over a
        // session. Only the call/dialer package is exempt, never an
        // arbitrary app that happens to hold an audio mode.
        if (CallGuard.isCallScreen(this, pkg)) {
            cancelHomeGrace()
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                isVisibleAppWindow(pkg)) hideLockOverlay()
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) foreground = pkg
            if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) scheduleWindowCheck(0)
            return
        }
        if (pkg == packageName) {
            cancelHomeGrace()
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                isVisibleAppWindow(pkg)) hideLockOverlay()
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) foreground = pkg
            // Floating/PiP windows over BlockOn may never take foreground.
            if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
                type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) scheduleWindowCheck()
            return
        }
        // Keyboard: never blocked, never becomes foreground. Still verify
        // what is underneath it during a session (Gallery + keyboard).
        if (Apps.isKeyboard(this, pkg) || isKeyboardClass(cls)) {
            scheduleWindowCheck()
            return
        }
        // Recents overview during a strict session returns at once, like
        // Home. Checked before the shade: both are SystemUI/launcher.
        if (isRecents(pkg, cls)) {
            // Only a visible recents surface returns; a stray background
            // content event from the launcher must not kick out of the bag.
            if ((sessionBlocking() || sleepLocked() ||
                    Prefs.taskLockActive(this) || Prayer.locked(this) ||
                    Prefs.routineActiveNow(this) != null) &&
                (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                    type == AccessibilityEvent.TYPE_WINDOWS_CHANGED)
            ) { foreground = pkg
                showLockOverlay()
                if (sleepLocked() || Prefs.routinesActiveNow(this)
                        .any { it.apps.isEmpty() })
                    showBlock("routine", pkg, force = true)
                else if (Prefs.taskLockActive(this) || Prayer.locked(this) ||
                    (sessionBlocking() &&
                        !Prefs.dailyEmergencyUnlocked(this)))
                    scheduleHomeReturn() }
            return
        }
        // Notification shade / quick settings / volume / keyguard stay
        // usable. The window check only acts if a non-bag app (not the
        // bag/session underneath the shade) is actually visible.
        if (isShade(pkg, cls)) {
            if (sessionBlocking() && foreground.isNotEmpty() &&
                foreground != packageName && foreground !in bag &&
                !CallGuard.isCallScreen(this, foreground) && !inHomeGrace()) showLockOverlay()
            scheduleWindowCheck()
            return
        }
        // Home / app drawer: strict session returns within 1s;
        // routine (incl. Sleeping) blocks Home at once.
        if (Apps.isLauncher(this, pkg)) {
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) foreground = pkg
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
                when {
                    sleepLocked() -> { foreground = pkg; showLockOverlay()
                        showBlock("routine", pkg, force = true) }
                    Prefs.taskLockActive(this) || Prayer.locked(this) ->
                        { foreground = pkg; showLockOverlay()
                          scheduleHomeReturn() }
                    sessionBlocking() && !Prefs.dailyEmergencyUnlocked(this) ->
                        { foreground = pkg; scheduleHomeReturn() }
                    Prefs.routinesActiveNow(this).any { it.apps.isEmpty() } -> {
                        foreground = pkg; showLockOverlay()
                        showBlock("routine", pkg, force = true)
                    }
                }
            }
            return
        }

        val blocking = sessionBlocking()
        if (blocking) {
            // Strict: Bag/Call/keyboard/shade only (handled above) plus
            // consent dialogs a bag app may need. Gallery, pickers,
            // Settings, installers and every other app return instantly,
            // on any event type, not just window-state.
            if (Apps.isSessionTransientSafe(pkg)) return
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || pkg == foreground ||
                isVisibleAppWindow(pkg)
            ) {
                foreground = pkg
                showBlock(if (Prefs.sessionEnd(this) > 0) "session" else "study", pkg)
                scheduleWindowCheck(350)
            } else {
                // Content event from an app with no visible window (a
                // background update): verify via the window list instead
                // of kicking the user out of the bag/session.
                scheduleWindowCheck(0)
            }
            return
        }

        // ---- No strict session: routine / limit / pause / content ----
        if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (isTransient(pkg, cls)) return // shade, keyboard, settings, pickers, dialogs
            foreground = pkg
            lastScanAt = System.currentTimeMillis()
            if (!enforce(pkg, countOpen = true, fromOpen = true)) scanContent(pkg)
            return
        }
        if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) scheduleWindowCheck(0)
        val fg = foreground
        if (fg.isEmpty() || fg == packageName || Apps.isSystemSafe(this, fg)) return
        val now = System.currentTimeMillis()
        // Periodic re-check catches a routine starting or a limit being
        // reached while the user stays inside one app.
        if (now - lastRecheckAt >= 700) {
            lastRecheckAt = now
            if (enforce(fg, countOpen = false, fromOpen = false)) return
        }
        maybeScan(fg)
    }

    private fun maybeScan(pkg: String) {
        val now = System.currentTimeMillis()
        val interval = if (Apps.isBrowser(this, pkg) || pkg in reelsApps) 500L else 1000L
        if (now - lastScanAt >= interval) {
            lastScanAt = now
            scanContent(pkg)
        }
    }

    private var windowCheckDueAt = 0L
    private val windowCheckRunnable = Runnable {
        windowCheckDueAt = 0L
        checkWindows()
    }
    /** Coalesced: repeated events never push the check further out. */
    private fun scheduleWindowCheck(delayMs: Long = 0) {
        val due = System.currentTimeMillis() + delayMs
        if (windowCheckDueAt in 1..due) return
        handler.removeCallbacks(windowCheckRunnable)
        windowCheckDueAt = due
        handler.postDelayed(windowCheckRunnable, delayMs)
    }

    /** Is [pkg] a visible application window right now (not a bubble)? */
    private fun isVisibleAppWindow(pkg: String): Boolean {
        return try {
            val bounds = Rect()
            val dm = resources.displayMetrics
            val screenArea = dm.widthPixels.toLong() * dm.heightPixels.toLong()
            windows?.any { w ->
                if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) return@any false
                val root = try { w.root } catch (_: Exception) { null } ?: return@any false
                if (root.packageName?.toString() != pkg) return@any false
                try { w.getBoundsInScreen(bounds) } catch (_: Exception) { return@any false }
                val area = bounds.width().toLong() * bounds.height().toLong()
                screenArea <= 0 || area * 200 >= screenArea
            } ?: false
        } catch (_: Exception) { false }
    }

    /** Any application window for [pkg], even a small dialog. */
    private fun isAnyAppWindow(pkg: String): Boolean = try {
        windows?.any { w ->
            w.type == AccessibilityWindowInfo.TYPE_APPLICATION &&
                (try { w.root } catch (_: Exception) { null })
                    ?.packageName?.toString() == pkg
        } ?: false
    } catch (_: Exception) { false }

    /**
     * Interactive-window guard: the topmost visible application windows
     * decide, whatever the tracked foreground says. A focused/active or
     * large non-bag window (floating window, PiP, split-screen pane,
     * Gallery opened over the session) returns to the session screen.
     * Bag, call, keyboard, shade and consent windows are never touched,
     * and tiny bubbles/toasts do not kick the user out of the bag.
     */
    private fun checkWindows() {
        val pausePkgW = Prefs.pauseGuardPkg(this)
        val anyBlocker = Prefs.protectionActive(this) ||
            Prefs.limits(this).isNotEmpty() ||
            Prefs.openLimits(this).isNotEmpty() ||
            Prefs.getBool(this, "pauseOn") ||
            Prefs.getBool(this, "adultShieldOn") ||
            Prefs.getBool(this, "reelsBlock") ||
            (Prefs.getBool(this, "websiteBlock", true) &&
                Prefs.websites(this).isNotEmpty())
        if (!anyBlocker && pausePkgW.isEmpty()) return
        // Short locks: any visible non-exempt window (split pane,
        // floating, Home/recents, other app) relaunches the lock
        // screen. Split divider exits split first, since a pane
        // floats above the overlay.
        if (pausePkgW.isNotEmpty()) {
            try {
                val wins0 = windows ?: return
                val split = wins0.any {
                    it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER }
                val bounds0 = Rect()
                val dm0 = resources.displayMetrics
                val screenArea0 = dm0.widthPixels.toLong() *
                    dm0.heightPixels.toLong()
                var safeCover0: Rect? = null
                for (w in wins0.sortedByDescending { it.layer }) {
                    if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION)
                        continue
                    val root = try { w.root } catch (_: Exception) { null }
                        ?: continue
                    val wpkg = root.packageName?.toString() ?: continue
                    if (wpkg == packageName ||
                        CallGuard.isCallScreen(this, wpkg) ||
                        Apps.isKeyboard(this, wpkg) ||
                        wpkg.startsWith("com.android.systemui")) {
                        if (safeCover0 == null && (w.isFocused || w.isActive)) {
                            try { w.getBoundsInScreen(bounds0)
                                safeCover0 = Rect(bounds0) }
                            catch (_: Exception) {}
                        }
                        continue
                    }
                    try { w.getBoundsInScreen(bounds0) }
                    catch (_: Exception) { continue }
                    val frac0 = if (screenArea0 > 0)
                        bounds0.width().toLong() * bounds0.height() /
                            screenArea0.toDouble() else 1.0
                    if (!w.isFocused && !w.isActive && frac0 < 0.02) continue
                    // Covered background window under the lock
                    // screen is not an escape (split panes are not
                    // covered, and the divider path handles them).
                    if (!split && !w.isFocused && !w.isActive &&
                        safeCover0 != null) {
                        val inter = Rect(bounds0)
                        val area0 = bounds0.width().toLong() *
                            bounds0.height()
                        if (area0 > 0 && inter.intersect(safeCover0) &&
                            inter.width().toLong() * inter.height() * 50 >=
                                area0 * 49) continue
                    }
                    if (wpkg != pausePkgW) continue
                    foreground = wpkg
                    if (split) exitSplitAndBlock(wpkg) {
                        relaunchPause(pausePkgW)
                    } else { showLockOverlay(); relaunchPause(pausePkgW) }
                    scheduleWindowCheck(300)
                    return
                }
            } catch (_: Exception) {}
            return
        }
        // Emergency / routine-only: only escape windows are policed
        // here; apps themselves stay open (routine/limit enforcement
        // runs in enforce()).
        val routineNow = Prefs.routineActiveNow(this) != null
        val taskNow = Prefs.taskLockActive(this)
        val namazNow = Prayer.locked(this)
        val escapeOnly = (Prefs.dailyEmergencyUnlocked(this) &&
                !routineNow && !taskNow && !namazNow) ||
            (Prefs.sleepEmergencyUnlocked(this) && !sessionBlocking() &&
                !taskNow && !namazNow) ||
            (!sessionBlocking() && !sleepLocked() && !routineNow &&
                !taskNow && !namazNow)
        val now = System.currentTimeMillis()
        if (now - lastWindowCheckAt < 30) {
            scheduleWindowCheck(40 - (now - lastWindowCheckAt))
            return
        }
        lastWindowCheckAt = now
        val bag = Prefs.bag(this)
        val bounds = Rect()
        val dm = resources.displayMetrics
        val screenArea = dm.widthPixels.toLong() * dm.heightPixels.toLong()
        try {
            val wins = windows ?: return
            // Split-screen divider present during a lock: overlay
            // cannot cover a floating/split pane (it sits above the
            // overlay), so exit split, pause audio and launch the
            // full-screen block activity instead.
            val splitDivider = wins.any {
                it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER }
            if (splitDivider && (sessionBlocking() || sleepLocked() ||
                    routineNow || taskNow || namazNow)) {
                val offenderPane = wins.any { w ->
                    if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) false
                    else {
                        val rp = (try { w.root } catch (_: Exception) { null })
                            ?.packageName?.toString() ?: ""
                        rp.isNotEmpty() && rp != packageName &&
                            !Apps.isBagExempt(this, rp, bag) &&
                            !CallGuard.isCallScreen(this, rp) &&
                            !Apps.isKeyboard(this, rp) &&
                            !rp.startsWith("com.android.systemui")
                    }
                }
                if (offenderPane) {
                    if (taskNow || namazNow)
                        exitSplitAndBlock(foreground) { returnToHardLock() }
                    else exitSplitAndBlock(foreground)
                    return
                }
            }
            // Bounds of a higher-layer bag/session/call window: a covered
            // background window underneath it (some OEMs still list it) is
            // not an escape, while a floating window above it is seen
            // first and still returns.
            var safeCover: Rect? = null
            var safeLayer = Int.MIN_VALUE
            var safeFrac = 0.0
            for (w in wins.sortedByDescending { it.layer }) {
                if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                val root = try { w.root } catch (_: Exception) { null } ?: continue
                val wpkg = root.packageName?.toString() ?: continue
                try { w.getBoundsInScreen(bounds) } catch (_: Exception) { continue }
                val wArea = bounds.width().toLong() * bounds.height().toLong()
                val wFrac = if (screenArea > 0) wArea.toDouble() / screenArea else 1.0
                if (isEscapeSurface(wpkg, "") &&
                    (w.isFocused || w.isActive || wFrac > 0.02)) {
                    foreground = wpkg
                    showLockOverlay()
                    try { performGlobalAction(GLOBAL_ACTION_BACK) } catch (_: Exception) {}
                    returnToHardLock()
                    scheduleWindowCheck(300)
                    return
                }
                if (escapeOnly) {
                    // No session/routine, but limit/cycle/pause/
                    // Reels/website blockers still apply to a
                    // floating/pop-up/split window that never took
                    // foreground (screenshot bypass class).
                    if (wpkg == packageName ||
                        Apps.isBagExempt(this, wpkg, bag) ||
                        CallGuard.isCallScreen(this, wpkg) ||
                        Apps.isKeyboard(this, wpkg) ||
                        Apps.isLauncher(this, wpkg) ||
                        wpkg.startsWith("com.android.systemui") ||
                        Apps.isSystemSafe(this, wpkg)) {
                        if (safeCover == null && (w.isFocused || w.isActive))
                            safeCover = Rect(bounds)
                        continue
                    }
                    if (!w.isFocused && !w.isActive && wFrac < 0.02) continue
                    if (!w.isFocused && !w.isActive && safeCover != null &&
                        wArea > 0 && wFrac < 0.12) {
                        val inter2 = Rect(bounds)
                        if (inter2.intersect(safeCover) &&
                            inter2.width().toLong() * inter2.height() * 50 >=
                                wArea * 49) continue
                    }
                    foreground = wpkg
                    if (!enforce(wpkg, countOpen = false, fromOpen = true))
                        scanContent(wpkg)
                    continue
                }
                if (wpkg == packageName ||
                    (Apps.isBagExempt(this, wpkg, bag) && !sleepLocked()) ||
                    CallGuard.isCallScreen(this, wpkg)) {
                    if (safeCover == null && (w.isFocused || w.isActive)) {
                        safeCover = Rect(bounds); safeLayer = w.layer; safeFrac = wFrac
                    }
                    continue
                }
                // Keyboard package ACTIVITY windows are normal apps;
                // only the IME window itself (not TYPE_APPLICATION)
                // is exempt, and it never reaches this loop.
                if (Apps.isSessionTransientSafe(wpkg)) continue
                if (wpkg.startsWith("com.android.systemui")) continue // shade over session/bag
                val area = bounds.width().toLong() * bounds.height().toLong()
                val frac = if (screenArea > 0) area.toDouble() / screenArea else 1.0
                if (!w.isFocused && !w.isActive && safeCover != null && area > 0 && frac < 0.12 &&
                    w.layer < safeLayer && safeFrac > 0.95) {
                    val inter = Rect(bounds)
                    if (inter.intersect(safeCover) &&
                        inter.width().toLong() * inter.height().toLong() * 50 >= area * 49
                    ) continue // >=98% covered: truly hidden background window.
                    // A split-screen pane (>=12% of screen) over the focus
                    // page is visible and usable, so it always counts.
                }
                if (Apps.isLauncher(this, wpkg)) {
                    // Home/recents visible with no bag/session above it.
                    if (frac > 0.12) {
                        foreground = wpkg
                        BlockerEngine.noteForeground(this, wpkg)
                        if (!sessionBlocking() && !sleepLocked() &&
                            !taskNow && !namazNow && routineNow &&
                            Prefs.routinesActiveNow(this)
                                .none { it.apps.isEmpty() }) continue
                        showLockOverlay()
                        if (sleepLocked() || Prefs.routinesActiveNow(this)
                                .any { it.apps.isEmpty() })
                            showBlock("routine", wpkg, force = true)
                        else if (BlockerEngine.homeGrace()) scheduleHomeReturn()
                        else returnToHardLock()
                        return
                    }
                    continue
                }
                if (sleepLocked()) {
                    // Sleep: every non-exempt window (Bag included)
                    // gets the ROUTINE screen — never the session
                    // screen with its Bag row (audit #3).
                    foreground = wpkg
                    showLockOverlay()
                    showBlock("routine", wpkg, force = true)
                    scheduleWindowCheck(500)
                    return
                }
                // Focused/active windows always count; an unfocused one
                // (OEM floating window) must be large enough to use.
                // Small bubbles, toasts and edge panels are ignored.
                // Gallery/picker floating windows count even when small.
                val minUnfocused = if (Apps.isGalleryOrPicker(wpkg)) 0.005 else 0.02
                if (!w.isFocused && !w.isActive && frac < minUnfocused) continue
                if (frac < 0.002) continue
                foreground = wpkg
                if (frac < 0.9) {
                    // Floating/pop-up/PiP sits ABOVE overlay and a
                    // newly launched block screen: dismiss it first
                    // (Back only when the offender itself is focused,
                    // never when Table/Bag is), then block.
                    try {
                        if (w.isFocused) performGlobalAction(GLOBAL_ACTION_BACK)
                        else performGlobalAction(GLOBAL_ACTION_HOME)
                    } catch (_: Exception) {}
                    // Last resort after repeated dismissals fail:
                    // kill the offender's background processes
                    // (never own/Bag/call/keyboard/SystemUI — those
                    // never reach here as offenders).
                    val tries = (dismissTries[wpkg] ?: 0) + 1
                    dismissTries[wpkg] = tries
                    if (tries >= 3) {
                        dismissTries.remove(wpkg)
                        try {
                            getSystemService(android.app.ActivityManager::class.java)
                                ?.killBackgroundProcesses(wpkg)
                        } catch (_: Exception) {}
                    }
                }
                if (taskNow || namazNow) {
                    // Floating/split offender under Task/Namaz.
                    showLockOverlay(); returnToHardLock()
                } else if (routineNow && !sessionBlocking()) {
                    // Scoped routine blocks only its selected apps;
                    // all-apps routine blocks every non-Bag window.
                    if (Prefs.routineBlocking(this, wpkg) == null) continue
                    exitSplitAndBlock(wpkg, "routine")
                } else {
                    showLockOverlay()
                    showBlock(if (Prefs.sessionEnd(this) > 0) "session" else "study", wpkg, force = true)
                }
                // Floating windows can survive one relaunch; verify again.
                scheduleWindowCheck(500)
                return
            }
            if (Prefs.dailyEmergencyUnlocked(this)) hideLockOverlay()
        } catch (_: Exception) {}
    }

    private var lastSplitExitAt = 0L
    /** Split/floating escape: no overlay (the pane floats above
     *  it). Pause audio, toggle split off, go Home to drop the
     *  floating pane, then launch the full-screen block page. */
    private fun exitSplitAndBlock(pkg: String, reason: String? = null,
                                  after: (() -> Unit)? = null) {
        val now = System.currentTimeMillis()
        if (now - lastSplitExitAt < 600) return
        lastSplitExitAt = now
        try {
            val am = getSystemService(AudioManager::class.java)
            if (Build.VERSION.SDK_INT >= 26) {
                am?.requestAudioFocus(
                    android.media.AudioFocusRequest.Builder(
                        AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                        .setAudioAttributes(android.media.AudioAttributes.Builder()
                            .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                            .setContentType(
                                android.media.AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()).build())
            } else @Suppress("DEPRECATION") am?.requestAudioFocus(
                null, AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        } catch (_: Exception) {}
        try { performGlobalAction(GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN) }
        catch (_: Exception) {}
        try { performGlobalAction(GLOBAL_ACTION_HOME) } catch (_: Exception) {}
        val r = reason ?: when {
            sleepLocked() || Prefs.routineActiveNow(this) != null -> "routine"
            Prefs.sessionEnd(this) > 0 -> "session"
            else -> "study"
        }
        if (after != null) handler.postDelayed({ after() }, 120)
        else handler.postDelayed({ showBlock(r, pkg, force = true) }, 120)
        scheduleWindowCheck(600)
    }

    /** Surfaces that can delete BlockOn or disable its permissions. */
    private fun isEscapeSurface(pkg: String, cls: String): Boolean {
        if (pkg == packageName) return false
        if (Apps.isEscapePackage(pkg)) return true
        val c = cls.lowercase()
        return c.contains("uninstallactivity") || c.contains("appinfoactivity") ||
            c.contains("installedappdetails") || c.contains("accessibilitysettings") ||
            c.contains("manageoverlay") || c.contains("usageaccesssettings") ||
            c.contains("deviceadmin") || c.contains("appops")
    }

    /** Shade, keyboard, settings, permission and picker windows are safe
     *  outside a strict session (inside one, only consent dialogs are). */
    private fun isTransient(pkg: String, cls: String): Boolean {
        if (Apps.isSystemSafe(this, pkg)) return true
        val c = cls.lowercase()
        // File / photo / share / permission pickers hosted inside other apps.
        return c.contains("documentsui") || c.contains("photopicker") ||
            c.contains("pickeractivity") || c.contains("resolveractivity") ||
            c.contains("chooseractivity") || c.contains("permissionactivity") ||
            c.contains("grantpermissions") || c.contains("settingsactivity") ||
            isKeyboardClass(cls)
    }

    private fun isKeyboardClass(cls: String): Boolean {
        val c = cls.lowercase()
        return c.contains("inputmethod") || c.contains("softinputwindow") ||
            c.contains("keyboardview") || c.contains("honeyboard")
    }

    private fun isShade(pkg: String, cls: String): Boolean {
        if (pkg.startsWith("com.android.systemui")) return true
        val c = cls.lowercase()
        return c.contains("statusbar") || c.contains("notificationpanel") ||
            c.contains("quicksettings") || c.contains("keyguard")
    }

    private fun isRecents(pkg: String, cls: String): Boolean {
        val c = cls.lowercase()
        val host = pkg.startsWith("com.android.systemui") || Apps.isLauncher(this, pkg) ||
            pkg.contains("quickstep") || pkg.contains("recents")
        return host && (c.contains("recents") || c.contains("recent") ||
            c.contains("overview") || c.contains("taskview") || c.contains("task_view"))
    }

    /** Strict session is running and apps are not open for a Pomodoro break. */
    private fun sessionBlocking(): Boolean = Prefs.sessionBlockingNow(this)

    private fun relaunchSession() {
        LockLauncher.launch(this, "session-relaunch", foreground)
        scheduleWindowCheck(200)
    }

    /**
     * Session / routine / limit / pause enforcement for a real foreground
     * app. Returns true when a block or pause screen was shown. The
     * 10-second pause only fires on a fresh open ([fromOpen]), never
     * mid-use from a periodic re-check.
     */
    private fun enforce(pkg: String, countOpen: Boolean, fromOpen: Boolean): Boolean {
        if (isEscapeSurface(pkg, "") && Prefs.protectionActive(this)) {
            showLockOverlay()
            try { performGlobalAction(GLOBAL_ACTION_BACK) } catch (_: Exception) {}
            foreground = pkg; returnToHardLock()
            return true
        }
        // Task/Namaz hard-block every app, Bag included.
        if ((Prefs.taskLockActive(this) || Prayer.locked(this)) &&
            pkg != packageName && !CallGuard.isCallScreen(this, pkg) &&
            !Apps.isKeyboard(this, pkg) &&
            !pkg.startsWith("com.android.systemui")) {
            foreground = pkg; showLockOverlay(); returnToHardLock()
            return true
        }
        if (pkg == packageName || Apps.isLauncher(this, pkg)) return false
        val now = System.currentTimeMillis()
        val bag = Prefs.bag(this)
        val bagExempt = Apps.isBagExempt(this, pkg, bag)
        // Sleep first: no Bag, no Home; emergency key fully unlocks.
        if (sleepLocked()) {
            if (CallGuard.isCallScreen(this, pkg) || Apps.isKeyboard(this, pkg) ||
                pkg.startsWith("com.android.systemui") ||
                Apps.isSessionTransientSafe(pkg)) return false
            showBlock("routine", pkg); return true
        }
        // Focus/Study session: only the Bag (Phone/keyboard/shade are
        // handled by the caller / transient-safe check).
        if (sessionBlocking() && !bagExempt &&
            !Prefs.dailyEmergencyUnlocked(this)) {
            if (Apps.isSessionTransientSafe(pkg) ||
                CallGuard.isCallScreen(this, pkg) || Apps.isKeyboard(this, pkg) ||
                pkg.startsWith("com.android.systemui")) return false
            showBlock(if (Prefs.sessionEnd(this) > 0) "session" else "study", pkg)
            return true
        }
        if (Apps.isSystemSafe(this, pkg)) return false
        // Bag fully usable except Sleep: no routine/limit/cycle/pause.
        if (bagExempt) return false
        if (countOpen && !(pkg == lastCountedPkg && now - lastCountedAt < 10000)) {
            lastCountedPkg = pkg; lastCountedAt = now
            Prefs.countOpen(this, pkg)
        }
        Prefs.trackRoutines(this)
        // Sleeping key: apps open; routine/limit/cycle pause stops
        // here, Reels/Website scan still runs in scanContent.
        if (Prefs.sleepEmergencyUnlocked(this)) return false
        run {
            // ALL overlapping routines enforced; emergency frees
            // only its Focus session, never a routine.
            val routine = Prefs.routinesActiveNow(this)
                .firstOrNull { it.apps.isEmpty() || pkg in it.apps }
            if (routine != null) { showBlock("routine", pkg); return true }
        }
        // Daily limit + cycle. Cycle ticks always run for limited
        // apps: they are the accounting fallback when Usage access
        // is off, so the cap still blocks (audit #22). The pause
        // phase only blocks when Cycle is on; the cap always does.
        val limit = Prefs.limits(this)[pkg]
        if (limit != null && limit > 0) {
            val cycle = Prefs.cycleTick(this, "app:$pkg")
            if (cycle == -1L) { showBlock("cycle", pkg); return true }
            if (Prefs.appCycleOn(this) && cycle != 0L) {
                showBlock("cycle", pkg); return true
            }
            val used = Apps.usageTodayMs(this, pkg)
            if (used < 0) warnUsageAccessOff()
            else if (used >= limit * 60000L) {
                showBlock("limit", pkg); return true
            }
        }
        val openLimit = Prefs.openLimits(this)[pkg]
        if (openLimit != null && openLimit > 0 &&
            Prefs.opensToday(this, pkg) > openLimit) {
            showBlock("limit", pkg); return true
        }
        // 10-second pause before chosen apps (not in a session/break).
        // The guard state holds Home/recents/split for the 10s;
        // Back/Close grants NO cooldown, so reopening pauses again.
        // Only "Open anyway" after the full wait earns a cooldown.
        if (!Prefs.isPomodoroBreak(this) && Prefs.getBool(this, "pauseOn") &&
            pkg in Prefs.getSet(this, "pauseApps")
        ) {
            if (Prefs.pauseGuardPkg(this) == pkg) {
                relaunchPause(pkg); return true
            }
            val cooldownUntil = Prefs.getLong(this, "pauseCooldown_$pkg")
            if (fromOpen && now > cooldownUntil) {
                lastPausePkg = pkg; lastPauseAt = now
                Prefs.setPauseGuard(this, pkg, now + 10000L)
                FocusService.start(this)
                relaunchPause(pkg)
                return true
            }
        }
        return false
    }

    /** Usage access off silently disabled daily limits (audit #22):
     *  say so once a day; cycle accounting still enforces the cap. */
    private fun warnUsageAccessOff() {
        val today = Prefs.dayKey(System.currentTimeMillis())
        if (Prefs.getStr(this, "usageWarnDay") == today) return
        Prefs.setStr(this, "usageWarnDay", today)
        Notify.show(this, 46, "Usage access is off",
            "Daily app limits need Usage access. BlockOn still counts limited apps itself.")
    }

    // ---- Website + Reels/Shorts content scan ----

    private data class Frame(val node: AccessibilityNodeInfo, val depth: Int, val inWebView: Boolean, val inToolbar: Boolean)

    private val urlTokenRegex = Regex(
        """(?:[a-z][a-z0-9+.-]*://|www\.)[^\s<>"']+|[a-z0-9-]+(?:\.[a-z0-9-]+)+(?:/[^\s<>"']*)?""",
        RegexOption.IGNORE_CASE)
    private val hostRegex = Regex(
        """(?:[a-z][a-z0-9+.-]*://)?(?:[^/@\s]+@)?([a-z0-9-]+(?:\.[a-z0-9-]+)+)(?::\d+)?(?:[/?#].*)?""",
        RegexOption.IGNORE_CASE)

    private fun scanContent(pkg: String, reelsForce: Boolean = false) {
        // Emergency frees only its Focus session; Reels/website/
        // adult scan stays on.
        // Bag: websites exempt, but Reels/Shorts block everywhere
        // (incl. Bag and Sleeping-key hour).
        val bagExempt = !sleepLocked() && Apps.isBagExempt(this, pkg)
        val blockedSites = if (!bagExempt && Prefs.getBool(this, "websiteBlock", true)) Prefs.websites(this) else emptyList()
        val wantSites = blockedSites.isNotEmpty()
        val wantReels = Prefs.getBool(this, "reelsBlock")
        val wantAdult = AdultShield.on(this)
        if (!wantSites && !wantReels && !wantAdult) return
        val browser = Apps.isBrowser(this, pkg)
        // Reels-only in an app with no Reels surface and no browser
        // chrome: nothing to find. Still anchor the cycle clock
        // (leaving the surface stops it), then skip the tree walk.
        if (!wantSites && !wantAdult && wantReels && pkg !in reelsApps && !browser) {
            Prefs.cycleAnchor(this, "reels"); return
        }
        // Node cap by need: address bars / in-app browsers may sit
        // deep (keep 1800); a Reels surface (tab/player) is found
        // early in BFS order, so 1100 is plenty and scroll stays smooth.
        val nodeCap = if (browser || wantSites || wantAdult) 1800 else 1100
        var siteHit: String? = null
        var adultHit: String? = null
        var reelsHit = reelsForce
        var sawReelLabel = reelsForce
        var sawActiveReelLabel = reelsForce
        var sawLargePager = false
        var scanned = 0
        val screenH = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val screenW = resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val bounds = Rect()
        // Cheap prefilter: only nodes mentioning a blocked host (or a
        // short-video host) are ever parsed, so scanning every node of an
        // in-app browser stays fast on a 3GB phone.
        val needles = (blockedSites +
            (if (wantAdult) AdultShield.DOMAINS.toList() +
                listOf("porn", "hentai", "xnxx", "xxx") else emptyList()) + listOf(
            "youtube.com", "youtu.be", "instagram.com", "facebook.com",
            "fb.watch", "tiktok.com", "snapchat.com"
        )).distinct()

        // Active window plus other interactive windows. In-app browsers
        // (Messenger/Facebook/Instagram/…) and custom tabs often live in a
        // separate window, sometimes under a different package than the
        // host app, so accept any focused/active/large application window,
        // not only the foreground package or a known browser.
        val roots = mutableListOf<AccessibilityNodeInfo>()
        val titles = mutableListOf<String>()
        try { rootInActiveWindow?.let { roots.add(it) } } catch (_: Exception) {}
        try {
            windows?.forEach { w ->
                if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) return@forEach
                val r = try { w.root } catch (_: Exception) { null } ?: return@forEach
                var large = false
                try {
                    w.getBoundsInScreen(bounds)
                    large = bounds.width() >= screenW / 2 && bounds.height() >= screenH / 2
                } catch (_: Exception) {}
                if (w.isFocused || w.isActive || large) {
                    if (r !in roots) roots.add(r)
                    try { w.title?.toString()?.trim()?.takeIf { it.isNotEmpty() }?.let { titles.add(it) } }
                    catch (_: Exception) {}
                }
            }
        } catch (_: Exception) {}

        // Window titles of custom tabs / in-app browsers often carry the
        // page URL or host even when the address bar node is not exposed.
        for (title in if (browser) titles else emptyList()) { // title hit: browsers only, never WhatsApp
            if (siteHit != null || reelsHit || adultHit != null) break
            val lower = title.lowercase()
            if (!lower.contains('.') || needles.none { lower.contains(it) }) continue
            // Title counts only when it IS a URL/host (custom-tab
            // chrome), never a page title mentioning a site.
            if (title.contains(' ') || title.contains('\n')) continue
            for (candidate in urlCandidates(title)) {
                val host = hostOf(candidate) ?: continue
                if (wantReels && isShortVideoUrl(host, candidate)) { reelsHit = true; break }
                if (wantAdult && AdultShield.hostBlocked(host)) { adultHit = host; break }
                if (wantSites && Prefs.siteBlocked(this, host) &&
                    !Apps.bagHostExempt(this, host)) { siteHit = host; break }
            }
        }

        val obtained = mutableListOf<AccessibilityNodeInfo>()
        for (root in roots) {
            if (siteHit != null || reelsHit) break
            val rootPkg = try { root.packageName?.toString() ?: "" }
                catch (_: Exception) { "" }
            if (!sleepLocked() && rootPkg.isNotEmpty() && rootPkg !in reelsApps &&
                Apps.isBagExempt(this, rootPkg)) continue
            // Exact-URL nodes found before we know whether this window is a
            // web surface: confirmed at the end of the root scan if the
            // window contains a WebView / browser chrome. This is what
            // catches Messenger's in-app browser, whose address bar is a
            // plain text node outside the WebView and outside any toolbar.
            var pendingSite: String? = null
            var sawWebSurface = browser || rootPkg in reelsApps
            val stack = ArrayDeque<Frame>()
            stack.addLast(Frame(root, 0, false, false))
            while (stack.isNotEmpty() && scanned < nodeCap) {
                val f = stack.removeFirst() // BFS: nav/player found early
                val n = f.node
                scanned++
                val id = (n.viewIdResourceName ?: "").lowercase()
                val cls = (n.className?.toString() ?: "").lowercase()
                val text = n.text?.toString()?.trim() ?: ""
                val desc = n.contentDescription?.toString()?.trim() ?: ""
                val inWebView = f.inWebView || cls.contains("webview") ||
                    id.contains("webview") || id.contains("web_view")
                if (inWebView || cls.contains("customtab") ||
                    id.contains("custom_tab")) sawWebSurface = true
                val inToolbar = f.inToolbar || cls.contains("toolbar") ||
                    cls.contains("appbar") || cls.contains("actionbar") ||
                    id.contains("toolbar") || id.contains("appbar") ||
                    id.contains("action_bar") || id.contains("top_bar") ||
                    id.contains("browser_bar") || id.contains("url_bar")

                // --- Reels / Shorts surface ---
                if (wantReels && pkg in reelsApps) {
                    val active = n.isSelected || n.isChecked || n.isFocused
                    // Tab labels are short; lowercasing long captions
                    // for every node was pure scroll jank.
                    val label = if (text.length + desc.length <= 64)
                        (text.trim() + " " + desc.trim()).trim().lowercase() else ""
                    val labelT = text.trim().lowercase()
                    val labelD = desc.trim().lowercase()
                    val reelWord = id.contains("shorts") || id.contains("reel") ||
                        id.contains("clips") || id.contains("spotlight") ||
                        cls.contains("shorts") || cls.contains("reel") ||
                        cls.contains("clips")
                    // Exact tab labels only: a caption starting
                    // "Reels are..." or a post mentioning shorts is
                    // not the Reels surface (false-positive guard).
                    val labelHit = labelT in setOf("shorts","reels","clips") ||
                        labelD in setOf("shorts","reels","clips") ||
                        label == "shorts" || label == "reels" ||
                        label == "clips" || label.startsWith("shorts,") ||
                        label.startsWith("reels,") ||
                        label.startsWith("clips,") ||
                        label.contains("reels tab") ||
                        label.contains("shorts tab") ||
                        label.contains("clips tab")
                    if (labelHit) {
                        sawReelLabel = true
                        if (active) sawActiveReelLabel = true
                    }
                    val player = reelWord && (id.contains("player") || id.contains("viewer") ||
                        id.contains("recycler") || id.contains("watch") ||
                        id.contains("fragment") || id.contains("container") ||
                        cls.contains("fragment") || cls.contains("activity"))
                    var large = false
                    var full = false
                    if (reelWord || cls.contains("viewpager")) {
                        try {
                            n.getBoundsInScreen(bounds)
                            large = bounds.height() > screenH / 2 &&
                                bounds.width() > screenW / 2
                            full = bounds.height() > screenH * 2 / 3 &&
                                bounds.width() > screenW * 4 / 5
                        } catch (_: Exception) {}
                    }
                    if (large && cls.contains("viewpager")) sawLargePager = true
                    // Strong evidence only: a full-screen reel player,
                    // a selected Reels tab over a large pager, or a
                    // full-size reel container. A selected tab label
                    // alone, an unselected tab + home pager, or a
                    // feed thumbnail must never block the whole app.
                    if (!reelsHit && ((player && large) ||
                            (full && reelWord) ||
                            (sawActiveReelLabel && sawLargePager)))
                        reelsHit = true
                }

                // --- Website address: scan ALL nodes ---
                // Every node's text/description is checked (prefiltered by
                // blocked-host substring). A hit counts when it is:
                //  A) in an address-bar-like node (url/address/omnibox id,
                //     toolbar, browser or WebView ancestry), or
                //  B) a node whose whole text is exactly a URL/host in the
                //     top/bottom chrome zone of ANY app (Messenger's
                //     in-app address bar), or an embedded URL there, or
                //  C) an exact/embedded URL anywhere in a window that
                //     turns out to contain a WebView/browser chrome
                //     (pending, confirmed below).
                // A site merely mentioned inside a chat sentence, with no
                // web surface on screen, still does not block.
                if (wantAdult && adultHit == null && browser) {
                    val idSearch = id.contains("url") || id.contains("address") ||
                        id.contains("omnibox") || id.contains("search") ||
                        id.contains("location")
                    if ((n.isEditable || idSearch) &&
                        (AdultShield.keywordHit(text) ||
                         AdultShield.keywordHit(desc)))
                        adultHit = "search"
                }
                if (siteHit == null && !reelsHit) {
                    val addressId = id.contains("url") || id.contains("address") ||
                        id.contains("omnibox") || id.contains("location_bar") ||
                        id.contains("locationbar") || id.contains("browser_toolbar") ||
                        id.contains("domain") || id.contains("custom_tab") ||
                        id.contains("in_app_browser") || id.contains("webview")
                    for (raw in listOf(text, desc)) {
                        if (raw.isEmpty() || raw.length > 2048 || !raw.contains('.')) continue
                        val lower = raw.lowercase()
                        if (needles.none { lower.contains(it) }) continue
                        val exact = !raw.contains(' ') && !raw.contains('\n') &&
                            hostOf(raw) != null
                        var chromeZone = false
                        if (exact && !addressId) {
                            try {
                                n.getBoundsInScreen(bounds)
                                val h = bounds.height()
                                chromeZone = h in 1..(screenH / 6) &&
                                    (bounds.top in 0..(screenH / 5) ||
                                        bounds.bottom >= screenH * 17 / 20)
                            } catch (_: Exception) {}
                        }
                        // Address-first (audit #20): a hit blocks only
                        // from an address-bar node, or an exact URL/host
                        // in browser chrome (toolbar / top-bottom bar).
                        // Page content, link text and chat mentions of a
                        // blocked site never block.
                        val strong = addressId || (exact && (inToolbar || chromeZone))
                        // Editable fields count only as a real address bar.
                        if (n.isEditable && !(addressId ||
                                (browser && exact && (chromeZone || inToolbar)))) continue
                        for (candidate in urlCandidates(raw)) {
                            val host = hostOf(candidate) ?: continue
                            val isReels = wantReels && isShortVideoUrl(host, candidate)
                            val isAdult = wantAdult && AdultShield.hostBlocked(host)
                            val isSite = wantSites && Prefs.siteBlocked(this, host) &&
                                !Apps.bagHostExempt(this, host)
                            if (isAdult && strong && sawWebSurface) adultHit = host
                            if (!isReels && !isSite) continue
                            if (strong) {
                                if (isReels) reelsHit = true
                                // Website hit counts only on a real web
                                // surface (browser/WebView/custom tab).
                                // A facebook.com text node inside
                                // WhatsApp must never block WhatsApp.
                                else if (sawWebSurface) siteHit = host
                                else if (pendingSite == null) pendingSite = host
                            }
                            if (siteHit != null || reelsHit) break
                        }
                        if (siteHit != null || reelsHit) break
                    }
                }
                if (siteHit != null || reelsHit) break

                if (f.depth < 20 && n.childCount > 0) {
                    // Off-screen recycled items (Reels scroll) are not
                    // visible: their subtrees cannot be the surface or
                    // address bar on screen, so do not walk them.
                    val visible = f.depth == 0 ||
                        try { n.isVisibleToUser } catch (_: Exception) { true }
                    if (visible) {
                        // Cap fan-out: one huge list must not flood BFS.
                        for (i in 0 until minOf(n.childCount, 80)) {
                            val child = try { n.getChild(i) } catch (_: Exception) { null }
                            if (child != null) {
                                obtained.add(child)
                                stack.addLast(Frame(child, f.depth + 1, inWebView, inToolbar))
                            }
                        }
                    }
                }
            }
            if (siteHit == null && pendingSite != null && sawWebSurface)
                siteHit = pendingSite
        }
        // (pendingSite confirmed inside each root scan)
        if (Build.VERSION.SDK_INT < 30) {
            obtained.forEach { try { it.recycle() } catch (_: Exception) {} }
        }
        when {
            adultHit != null -> Reminder.maybeShow(this, "Adult site")
            !reelsHit && wantReels -> {
                // Left the Reels surface: stop its cycle clock.
                Prefs.cycleAnchor(this, "reels")
                if (siteHit != null) Reminder.maybeShow(this, "Website reminder")
            }
            reelsHit -> {
                // Reels cycle: allowed X min, blocked Y min, daily
                // cap = full off. The daily cap (reelsCycleCapMin)
                // enforces even when Cycle is off: accounting always
                // ticks, pause blocks only with Cycle on, cap always.
                if (!Prefs.reelsCycleOn(this)) {
                    Prefs.cycleTick(this, "reels") // daily accounting
                    showBlock("reels", "reels")
                } else {
                    val cycle = Prefs.cycleTick(this, "reels")
                    if (cycle != 0L) showBlock("cycle", "reels")
                }
            }
            siteHit != null -> Reminder.maybeShow(this, "Website reminder")
        }
    }

    /** URL/host tokens inside a node's text: the whole text when it is a
     *  bare URL, plus any embedded scheme/www/host.tld/path tokens. */
    private fun urlCandidates(raw: String): List<String> {
        val out = mutableListOf<String>()
        val trimmed = raw.trim().trim('"', '\'', '<', '>', '(', ')', '[', ']')
        if (!trimmed.contains(' ') && !trimmed.contains('\n')) out.add(trimmed)
        for (m in urlTokenRegex.findAll(raw)) {
            val token = m.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '"', '\'')
            if (token.isNotEmpty() && token !in out) out.add(token)
            if (out.size >= 8) break
        }
        return out
    }

    private fun hostOf(candidate: String): String? {
        val m = hostRegex.matchEntire(candidate.trim()) ?: return null
        val host = m.groupValues[1].lowercase().removePrefix("www.").removePrefix("m.").trimEnd('.')
        val tld = host.substringAfterLast('.')
        if (tld.length < 2 || tld.all { it.isDigit() }) return null
        return host
    }

    private fun isShortVideoUrl(host: String, candidate: String): Boolean {
        val path = candidate.lowercase()
            .substringAfter(host, "")
            .substringBefore('?').substringBefore('#')
        return when {
            host.endsWith("youtube.com") || host == "youtu.be" ->
                path.startsWith("/shorts/") || path == "/shorts"
            host.endsWith("instagram.com") ->
                path.startsWith("/reels/") || path.startsWith("/reel/")
            host.endsWith("facebook.com") || host == "fb.watch" ->
                path.startsWith("/reel/") || path.startsWith("/reels/") || path.contains("/watch/reels")
            host.endsWith("tiktok.com") -> true
            host.endsWith("snapchat.com") -> path.startsWith("/spotlight")
            else -> false
        }
    }


    /** Foreground fallback for the permanent lock: tracked package plus
     *  UsageStats, so Home/non-Bag returns even when the OEM window list
     *  has no usable launcher root. Bag/call/keyboard/shade stay usable. */
    private var lastUsageCheckAt = 0L
    private fun enforceLockForeground(force: Boolean = false) {
        if (Prefs.dailyEmergencyUnlocked(this) &&
            !Prefs.taskLockActive(this) && !Prayer.locked(this) &&
            Prefs.routineActiveNow(this) == null) {
            val fgE = Apps.foregroundByUsage(this).ifEmpty { foreground }
            if (fgE.isNotEmpty() && isEscapeSurface(fgE, "")) {
                foreground = fgE; showLockOverlay()
                try { performGlobalAction(GLOBAL_ACTION_BACK) } catch (_: Exception) {}
                showBlock("routine", fgE, force = true)
            } else hideLockOverlay()
            return
        }
        if (!BlockerEngine.strictLock(this)) { hideLockOverlay(); return }
        val nowMs = System.currentTimeMillis()
        if (!force && nowMs - lastUsageCheckAt < 450) return
        lastUsageCheckAt = nowMs
        val usageFg = Apps.foregroundByUsage(this)
        val fg = if (usageFg.isNotEmpty()) usageFg else foreground
        if (fg.isEmpty()) return
        BlockerEngine.noteForeground(this, fg)
        if ((Apps.isLauncher(this, fg) ||
                fg.startsWith("com.android.systemui")) && !sleepLocked()) {
            if (BlockerEngine.homeGrace()) { scheduleHomeReturn(); return }
            foreground = fg; showLockOverlay(); relaunchSession(); return
        }
        val allowed = fg == packageName || CallGuard.isCallScreen(this, fg) ||
            Apps.isKeyboard(this, fg) ||
            Apps.isSessionTransientSafe(fg) ||
            (Apps.isBagExempt(this, fg) && !sleepLocked())
        if (allowed) {
            if (fg == packageName || Apps.isBagExempt(this, fg)) hideLockOverlay()
            return
        }
        foreground = fg
        showLockOverlay()
        if (isEscapeSurface(fg, ""))
            try { performGlobalAction(GLOBAL_ACTION_BACK) } catch (_: Exception) {}
        if (Apps.isLauncher(this, fg) &&
            !Prefs.taskLockActive(this) && !Prayer.locked(this) &&
            !sleepLocked()) relaunchSession()
        else returnToHardLock()
    }

    /** Full-screen lock cover over Home/other apps. Activity launches can
     *  be swallowed by OEM background rules; this overlay (needs Display
     *  over other apps) keeps the focus page permanent until BlockOn or
     *  a Bag app is in front. Tap returns to the focus page. */
    /** Pre-attach the lock cover (hidden) as soon as a lock runs, so
     *  showing it on Home is a visibility flip — instant, before any
     *  app icon can be tapped — instead of a slow WindowManager add. */
    private fun prepareLockOverlay() {
        if (!Settings.canDrawOverlays(this) && Prefs.protectionActive(this))
            warnOverlayPermissionOff()
        LockCover.prepare(this)
    }

    /** Study Table is BlockOn itself: never cover or block it. */
    private fun tableTimerFg() = Prefs.getBool(this, "tableTimerFg")

    private fun showLockOverlay() {
        if (!Prefs.protectionActive(this)) return
        LockCover.show(this)
    }

    private fun hideLockOverlay() { LockCover.hide(this) }

    /** Always detach the cover (service death, permission revoked,
     *  lock over): a hidden attached window must never leak (#23). */
    private fun removeLockOverlay() { LockCover.remove(this) }

    /** Overlay permission missing during a lock: warn once a day
     *  instead of silently having no lock cover (audit #23). */
    private fun warnOverlayPermissionOff() {
        val today = Prefs.dayKey(System.currentTimeMillis())
        if (Prefs.getStr(this, "overlayWarnDay") == today) return
        Prefs.setStr(this, "overlayWarnDay", today)
        Notify.show(this, 47, "Display over other apps is off",
            "BlockOn needs it for the lock cover. Turn it on in Permissions.")
    }

    private fun showBlock(reasonIn: String, key: String, force: Boolean = false) {
        // key==own package is the only self-exempt: tableTimerFg
        // stays true under a floating window, so it must never
        // veto blocking that window (screenshot bypass).
        if (key == packageName) return
        // Sleep never shows the session/study screen with its Bag
        // row, whatever path got here (audit #3).
        val reason = if (sleepLocked() && reasonIn != "routine") "routine" else reasonIn
        val now = System.currentTimeMillis()
        val k = "$reason:$key"
        if (!force && k == lastBlockKey && now - lastBlockAt < 150) return
        if (force && k == lastBlockKey && now - lastBlockAt < 80) return
        lastBlockKey = k; lastBlockAt = now
        BlockAttempts.recordBlockAttempt(this, key, reason)
        // Lock activity primary (v1.0.2); cover only if it does
        // not resume (LockLauncher verification).
        if (BlockerEngine.strictLock(this))
            LockLauncher.launch(this, "showBlock:$reason", key, force = force)
        else
            LockLauncher.launchBlock(this, "showBlock:$reason", reason, key, force = force)
    }
}

/**
 * Focus countdown + guard service. During a session it finishes the
 * phase at 00; with no session it stays as a lightweight guard while
 * a routine is running/near or a limited app is in front, so backup
 * enforcement (BlockerHeartbeat) keeps working if the accessibility
 * service is killed (audit #4). It stops itself when neither is true.
 */
class FocusService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var lastLabel = ""
    private val tick = object : Runnable {
        override fun run() {
            lastTickAt = System.currentTimeMillis()
            try { tickBody() } catch (_: Exception) {
                // Guard must never die silently from one bad tick.
                handler.removeCallbacks(this)
                handler.postDelayed(this, 1000L)
            }
        }
        private fun tickBody() {
            lastTickAt = System.currentTimeMillis()
            LockCover.prepare(this@FocusService)
            try { BlockerEngine.tick(this@FocusService) } catch (_: Exception) {}
            Prefs.trackRoutines(this@FocusService)
            if (!Prefs.reconcileSession(this@FocusService)) {
                // No session: guard mode or stop.
                if (!BlockerHeartbeat.guardNeeded(this@FocusService)) {
                    LockCover.remove(this@FocusService)
                    running = false
                    try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
                    stopSelf(); return
                }
                try { SmartBreak.tick(this@FocusService, "") } catch (_: Exception) {}
                BlockerHeartbeat.backupEnforce(this@FocusService, force = true)
                val label = when {
                    Prefs.taskLockActive(this@FocusService) -> "Task lock on"
                    Prayer.locked(this@FocusService) -> "Namaz time"
                    Prefs.sleepLocked(this@FocusService) -> "Sleep routine on"
                    Prefs.routinesActiveNow(this@FocusService).isNotEmpty() ->
                        "Routine on · ${Prefs.routinesActiveNow(this@FocusService).first().name}"
                    else -> "BlockOn guard on"
                }
                if (label != lastLabel) {
                    lastLabel = label
                    try {
                        getSystemService(android.app.NotificationManager::class.java)
                            ?.notify(7, Notify.sessionNotification(this@FocusService, label))
                    } catch (_: Exception) {}
                }
                handler.postDelayed(this,
                    if (BlockerEngine.strictLock(this@FocusService)) 250L
                    else if (Prefs.protectionActive(this@FocusService) ||
                        Prayer.locked(this@FocusService) ||
                        SmartBreak.restActive(this@FocusService)) 500L else 1000L)
                return
            }
            val end = Prefs.sessionEnd(this@FocusService)
            val now = System.currentTimeMillis()
            val left = (((end - now) / 60000).toInt() + 1).coerceAtLeast(1)
            val label = when {
                Prefs.isPomodoroBreak(this@FocusService) -> "Break · $left min left · ends ${clock(end)}"
                Prefs.getBool(this@FocusService, "sessionStudy") -> "Study · $left min left · ends ${clock(end)}"
                else -> "Focus · $left min left · ends ${clock(end)}"
            }
            if (label != lastLabel) {
                lastLabel = label
                try {
                    getSystemService(android.app.NotificationManager::class.java)
                        ?.notify(7, Notify.sessionNotification(this@FocusService, label))
                } catch (_: Exception) {}
                // Re-arm the exact end alarm once a minute in case an OEM
                // cleared it or exact-alarm permission was just granted.
                Prefs.scheduleSessionEnd(this@FocusService)
            }
            BlockerHeartbeat.backupEnforce(this@FocusService)
            val remaining = end - System.currentTimeMillis()
            handler.postDelayed(this, remaining.coerceIn(1L, 250L))
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        running = true
        val hasSession = Prefs.reconcileSession(this)
        if (!hasSession && !BlockerHeartbeat.guardNeeded(this)) {
            running = false
            stopSelf(); return START_NOT_STICKY
        }
        val end = Prefs.sessionEnd(this)
        val label = if (hasSession && end > 0) {
            val left = (((end - System.currentTimeMillis()) / 60000).toInt() + 1)
                .coerceAtLeast(1)
            if (Prefs.isPomodoroBreak(this)) "Break · $left min left"
            else "$left min left · ends ${clock(end)}"
        } else "BlockOn guard on"
        lastLabel = label
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                ServiceCompat.startForeground(
                    this, 7, Notify.sessionNotification(this, label),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(7, Notify.sessionNotification(this, label))
            }
        } catch (_: Exception) {}
        if (hasSession) Prefs.scheduleSessionEnd(this)
        Prefs.scheduleGuardHeartbeat(this)
        Prefs.scheduleRearm(this)
        handler.removeCallbacks(tick)
        handler.post(tick)
        return START_STICKY
    }

    /** Recents swipe / cache clear: EMUI kills the process despite
     *  stopWithTask=false. Schedule a 1s restart alarm + try immediate
     *  restart so the session/guard survives the swipe. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        try {
            if (BlockerHeartbeat.guardNeeded(this) || Prefs.sessionRunning(this)) {
                Prefs.scheduleGuardHeartbeat(this, 1000L)
                Prefs.scheduleRearm(this)
                running = false; lastTickAt = 0L; lastStartAttemptAt = 0L
                start(this)
            }
        } catch (_: Exception) {}
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        running = false
        handler.removeCallbacks(tick)
        // Killed while a lock is active: alarm revives us in 5s.
        try {
            if (BlockerHeartbeat.guardNeeded(this) || Prefs.sessionRunning(this))
                Prefs.scheduleGuardHeartbeat(this, 5000L)
        } catch (_: Exception) {}
        super.onDestroy()
    }

    companion object {
        @Volatile private var running = false
        @Volatile var lastTickAt = 0L
        @Volatile private var lastStartAttemptAt = 0L
        fun start(c: Context) {
            if (running && System.currentTimeMillis() - lastTickAt < 3000) return
            running = false // stale tick: OEM killed it, restart
            val now = System.currentTimeMillis()
            if (now - lastStartAttemptAt < 3000) return
            lastStartAttemptAt = now
            try { c.startForegroundService(Intent(c, FocusService::class.java)) }
            catch (_: Exception) { lastStartAttemptAt = 0L; running = false }
        }
        /** Start the guard if enforcement must survive accessibility
         *  death; stop it when nothing needs guarding. */
        fun syncGuard(c: Context) {
            try {
                if (BlockerHeartbeat.guardNeeded(c) || Prefs.sessionRunning(c)) {
                    start(c)
                } else {
                    running = false
                    c.stopService(Intent(c, FocusService::class.java))
                }
            } catch (_: Exception) {}
        }
        fun stop(c: Context) = syncGuard(c)
    }
}

class BlockOnReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent?) {
        when (intent?.action) {
            "session_end" -> {
                // Expired while off/killed: finish, or advance the Pomodoro
                // phase, purely from the stored timestamps.
                if (Prefs.reconcileSession(c)) {
                    FocusService.start(c); Prefs.scheduleSessionEnd(c)
                } else FocusService.syncGuard(c)
                FloatingTimerService.sync(c)
            }
            "guard_restart" -> {
                // Revived after recents swipe/cache clear/EMUI kill:
                // restart guard, enforce at once, re-arm heartbeat.
                FocusService.syncGuard(c)
                BlockerHeartbeat.backupEnforce(c, force = true)
                Prefs.scheduleGuardHeartbeat(c)
                Prefs.scheduleRearm(c)
            }
            "rearm" -> {
                Prefs.scheduleRoutines(c); TaskScheduler.scheduleAll(c)
                Prayer.scheduleAll(c); Pinned.onBoot(c); Features433.onBoot(c)
                Habit.scheduleCheckIn(c)
                Prefs.scheduleRearm(c); FocusService.syncGuard(c)
                BlockerHeartbeat.backupEnforce(c, force = true)
            }
            "routine" -> {
                val ended = Prefs.trackRoutines(c)
                if (Prefs.getBool(c, "remindRoutine", true)) {
                    val edge = intent?.getStringExtra("routineEdge")
                    val name = intent?.getStringExtra("routineName")
                        ?.ifBlank { null }
                    val active = Prefs.routinesActiveNow(c)
                    when {
                        edge == "start" && active.isNotEmpty() ->
                            Notify.show(c, 50, "Routine started",
                                name ?: active.first().name)
                        ended.isNotEmpty() ->
                            Notify.show(c, 50, "Routine ended",
                                ended.first().name + " complete. Well done!")
                        edge == "end" ->
                            Notify.show(c, 50, "Routine ended",
                                (name ?: "Routine") + " complete. Well done!")
                    }
                }
                Prefs.scheduleRoutines(c)
                // Arm the guard for the routine that just started so
                // enforcement survives accessibility death (#4), and
                // enforce at once on the already-open app (#5).
                FocusService.syncGuard(c)
                BlockerHeartbeat.backupEnforce(c, force = true)
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_USER_PRESENT, "android.intent.action.QUICKBOOT_POWERON",
            "com.htc.intent.action.QUICKBOOT_POWERON" -> {
                Prefs.pruneOldPrefs(c)
                Prefs.recoverPendingCredits(c)
                Prefs.trackRoutines(c)
                Prefs.scheduleRoutines(c)
                TaskScheduler.scheduleAll(c)
                Prayer.scheduleAll(c)
                if (Prayer.locked(c)) Prayer.showLock(c)
                Pinned.onBoot(c) // Shower/Water survive reboot/tz/import
                Features433.onBoot(c)
                // Clock/timezone changes also land here: reconcile finishes
                // a session the jump passed (elapsed anchor decides),
                // scheduleSessionEnd re-arms at the adjusted end.
                if (Prefs.reconcileSession(c)) {
                    FocusService.start(c); Prefs.scheduleSessionEnd(c)
                } else FocusService.syncGuard(c)
                if (intent?.action != Intent.ACTION_USER_PRESENT)
                    Prefs.resetOwnForeground(c)
                FloatingTimerService.sync(c)
                // Restart/power-on: bring the lock back at once, do
                // not wait for the first accessibility event. A
                // session that ended while off was reconciled above
                // and shows Congratulations on next open instead.
                val bootAction = intent?.action in listOf(
                    Intent.ACTION_BOOT_COMPLETED,
                    Intent.ACTION_LOCKED_BOOT_COMPLETED,
                    Intent.ACTION_USER_PRESENT,
                    Intent.ACTION_MY_PACKAGE_REPLACED,
                    "android.intent.action.QUICKBOOT_POWERON",
                    "com.htc.intent.action.QUICKBOOT_POWERON")
                if (bootAction && Prefs.protectionActive(c) &&
                    !Prefs.dailyEmergencyUnlocked(c)) {
                    FocusService.start(c)
                    val reason = when {
                        Prefs.sleepLocked(c) ||
                            Prefs.routineActiveNow(c) != null -> "routine"
                        Prefs.sessionEnd(c) > 0 -> "session"
                        else -> "study"
                    }
                    val bootIntent = when {
                        Prefs.taskLockActive(c) ->
                            Intent(c, TaskAlertActivity::class.java)
                                .putExtra("taskId",
                                    Prefs.getStr(c, "taskLockTaskId"))
                                .putExtra("dateKey",
                                    Prefs.getStr(c, "taskLockDateKey"))
                                .putExtra("firedAtMs",
                                    Prefs.taskLockFiredAtMs(c)
                                        .takeIf { it > 0 }
                                        ?: System.currentTimeMillis())
                        Prayer.locked(c) ->
                            Intent(c, PrayerLockActivity::class.java)
                        else -> Intent(c, BlockActivity::class.java)
                            .putExtra("reason", reason)
                            .putExtra("key", c.packageName)
                    }
                    try {
                        c.startActivity(bootIntent
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                Intent.FLAG_ACTIVITY_NO_ANIMATION))
                    } catch (_: Exception) {}
                }
                BlockerHeartbeat.backupEnforce(c, force = true)
                // Reboot persistence: alarms/guard re-armed above.
                // Accessibility + device admin cannot be re-enabled
                // by an app (Android rule) — if either is off after
                // reboot/update, warn at once, never silently.
                val blockersOn = Prefs.protectionActive(c) ||
                    Prefs.limits(c).isNotEmpty() ||
                    Prefs.routines(c).any { it.on } ||
                    Prefs.getBool(c, "reelsBlock") ||
                    Prefs.getBool(c, "pauseOn")
                if (blockersOn && !Perms.accessibility(c))
                    Notify.show(c, 48, "BlockOn protection is off",
                        "Accessibility is off. Turn BlockOn back on in Permissions.",
                        high = true)
                if (blockersOn && !Perms.deviceAdmin(c))
                    Notify.show(c, 49, "Uninstall protection is off",
                        "Turn it on in BlockOn Permissions.", high = true)
                if (blockersOn) FocusService.syncGuard(c)
            }
        }
    }
}

/**
 * Small floating study timer: only the time, in a tiny draggable
 * pill, always on screen over other apps (dictionary, PDF reader…)
 * while study is running. Needs "Display over other apps"
 * (SYSTEM_ALERT_WINDOW, already an onboarding permission); without
 * it the service simply does not start. Hidden while BlockOn itself
 * is on screen, where the Study/Table face already shows the time.
 * Tap opens BlockOn; drag moves it and the spot is remembered.
 */
class FloatingTimerService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var pill: TextView? = null
    private var params: WindowManager.LayoutParams? = null
    private var lastText = ""

    private val tick = object : Runnable {
        override fun run() {
            if (!shouldRun(this@FloatingTimerService)) {
                removePill(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return
            }
            BlockerHeartbeat.backupEnforce(this@FloatingTimerService)
            if (pill == null) addPill()
            // Hidden over BlockOn itself, visible over Bag/Home/other.
            pill?.visibility = if (Prefs.ownForeground(this@FloatingTimerService))
                View.GONE else View.VISIBLE
            val text = pillText()
            if (text != lastText) {
                lastText = text
                pill?.text = text
                try {
                    getSystemService(android.app.NotificationManager::class.java)
                        ?.notify(8, Notify.floatingNotification(this@FloatingTimerService, text))
                } catch (_: Exception) {}
            }
            // Wake on the next whole second.
            val ms = System.currentTimeMillis() % 1000
            handler.postDelayed(this, (1000 - ms).coerceIn(50L, 1000L))
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!shouldRun(this)) { stopSelf(); return START_NOT_STICKY }
        try {
            val text = pillText()
            if (Build.VERSION.SDK_INT >= 34) {
                ServiceCompat.startForeground(this, 8,
                    Notify.floatingNotification(this, text),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else startForeground(8, Notify.floatingNotification(this, text))
        } catch (_: Exception) {}
        if (pill == null) addPill()
        handler.removeCallbacks(tick); handler.post(tick)
        return START_STICKY
    }

    /** Time only (audit #35): study elapsed, else session left. */
    private fun pillText(): String {
        val sec = if (Prefs.studyFocusBlocking(this) || Prefs.studyTimerRunning(this))
            Prefs.studyTimerElapsedMs(this) / 1000
        else ((Prefs.sessionEnd(this) - System.currentTimeMillis())
            .coerceAtLeast(0) + 999) / 1000
        return if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, (sec / 60) % 60, sec % 60)
            else "%02d:%02d".format(sec / 60, sec % 60)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun addPill() {
        val wm = getSystemService(WindowManager::class.java) ?: return
        val view = TextView(this).apply {
            text = "00:00"
            setTextColor(Ocean.Text.toArgb())
            textSize = 15f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(7), dp(14), dp(7))
            background = GradientDrawable().apply {
                cornerRadius = dp(999).toFloat()
                setColor(Ocean.Card.toArgb())
                setStroke(dp(1), Ocean.Orange.toArgb())
            }
            elevation = dp(6).toFloat()
        }
        val dm = resources.displayMetrics
        val savedX = Prefs.getInt(this, "floatingX", -1)
        val savedY = Prefs.getInt(this, "floatingY", -1)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = if (savedX >= 0) savedX.coerceIn(0, dm.widthPixels - dp(80))
                else dm.widthPixels - dp(104)
            y = if (savedY >= 0) savedY.coerceIn(0, dm.heightPixels - dp(48))
                else dp(120)
        }
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0; var moved = false
        view.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y; moved = false; true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (e.rawX - downX).toInt(); val dy = (e.rawY - downY).toInt()
                    if (kotlin.math.abs(dx) + kotlin.math.abs(dy) > dp(8)) moved = true
                    if (moved) {
                        val m = resources.displayMetrics
                        lp.x = (startX + dx).coerceIn(0, (m.widthPixels - v.width).coerceAtLeast(0))
                        lp.y = (startY + dy).coerceIn(0, (m.heightPixels - v.height).coerceAtLeast(0))
                        try { wm.updateViewLayout(v, lp) } catch (_: Exception) {}
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (moved) {
                        Prefs.setInt(this, "floatingX", lp.x)
                        Prefs.setInt(this, "floatingY", lp.y)
                    } else {
                        try {
                            // Back to the permanent focus page. During
                            // Sleep the routine screen (no Bag row),
                            // never the session screen (audit #3).
                            val sleep = Prefs.sleepLocked(this)
                            if (!sleep && Prefs.studyTimerOnly(this) &&
                                !Prefs.sessionBlockingNow(this)) {
                                // Timer-only: back to the app, no lock page.
                                startActivity(Intent(this, MainActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                                        Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                        Intent.FLAG_ACTIVITY_SINGLE_TOP))
                            } else startActivity(Intent(this, BlockActivity::class.java)
                                .putExtra("reason", when {
                                    sleep -> "routine"
                                    Prefs.studyFocusBlocking(this) -> "study"
                                    else -> "session"
                                })
                                .putExtra("key",
                                    if (sleep) packageName else "")
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                                    Intent.FLAG_ACTIVITY_SINGLE_TOP))
                        } catch (_: Exception) {}
                    }
                    true
                }
                else -> false
            }
        }
        try { wm.addView(view, lp); pill = view; params = lp } catch (_: Exception) {}
    }

    private fun removePill() {
        val v = pill ?: return
        pill = null; params = null
        try { getSystemService(WindowManager::class.java)?.removeView(v) } catch (_: Exception) {}
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        removePill()
        super.onDestroy()
    }

    companion object {
        /** Run for the whole lock (pill view hides over BlockOn).
         *  Starting this FGS only when Home is pressed can be refused
         *  as a background start, leaving Home with no pill at all. */
        fun shouldRun(c: Context): Boolean =
            (Prefs.sessionBlockingNow(c) ||
                (Prefs.studyTimerOnly(c) && Prefs.studyTimerRunning(c))) &&
                Settings.canDrawOverlays(c)
 && !Prefs.ownForeground(c)
        /** Start/stop to match lock state + permission. */
        fun sync(c: Context) {
            try {
                if (shouldRun(c)) c.startForegroundService(Intent(c, FloatingTimerService::class.java))
                else c.stopService(Intent(c, FloatingTimerService::class.java))
            } catch (_: Exception) {}
        }
    }
}
