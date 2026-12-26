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
    fun isCallScreen(c: Context, pkg: String): Boolean =
        pkg in callApps || pkg == Apps.defaultPhone(c)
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
class BlockOnAccessibilityService : AccessibilityService() {
    private var foreground = ""
    private var lastBlockAt = 0L
    private var lastBlockKey = ""
    private var lastPausePkg = ""
    private var lastPauseAt = 0L
    private var lastRelaunchAt = 0L
    private var lastScanAt = 0L
    private var lastRecheckAt = 0L
    private var lastCountedPkg = ""
    private var lastCountedAt = 0L
    private var lastWindowCheckAt = 0L
    private val handler = Handler(Looper.getMainLooper())
    private var watchdogOn = false
    private var lockOverlay: TextView? = null
    private var lastFocusVerifyAt = 0L

    // Apps where a selected Shorts/Reels/Clips surface is meaningful.
    private val reelsApps = setOf(
        "com.google.android.youtube", "com.instagram.android", "com.facebook.katana",
        "com.facebook.lite", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
        "com.snapchat.android", "com.pinterest"
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        // A session may have expired (or a Pomodoro phase ended) while the
        // service / phone was off. Timestamps in prefs decide, not uptime.
        try {
            if (Prefs.reconcileSession(this)) FocusService.start(this)
            Prefs.resetOwnForeground(this)
            FloatingTimerService.sync(this)
            Prefs.scheduleRoutines(this)
        } catch (_: Exception) {}
        startWatchdog()
        // The user may already be sitting in Gallery/another app when the
        // service is switched on mid-session.
        handler.postDelayed({ checkWindows() }, 250)
    }

    override fun onInterrupt() {}

    override fun onDestroy() {
        hideLockOverlay()
        watchdogOn = false
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        hideLockOverlay()
        watchdogOn = false
        handler.removeCallbacksAndMessages(null)
        return super.onUnbind(intent)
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
            var delay = 200L
            try {
                if (sessionBlocking() || sleepLocked()) prepareLockOverlay()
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
                            val safeNow = fgNow == packageName || fgNow in Prefs.bag(this@BlockOnAccessibilityService) ||
                                CallGuard.isCallScreen(this@BlockOnAccessibilityService, fgNow)
                            if (safeNow) {
                                delay = 1000L
                                if (now - lastFocusVerifyAt >= 5000) {
                                    lastFocusVerifyAt = now; checkWindows()
                                }
                            } else { checkWindows(); enforceLockForeground() }
                        } else hideLockOverlay()
                    }
                    else -> {
                        // Study focus (no timed session): permanent page.
                        // Bag exit / Home / Recents / any non-Bag app
                        // returns to the focus page at once.
                        if (Prefs.studyFocusBlocking(this@BlockOnAccessibilityService)) {
                            val fgNow = foreground
                            val safeNow = fgNow == packageName || fgNow in Prefs.bag(this@BlockOnAccessibilityService) ||
                                CallGuard.isCallScreen(this@BlockOnAccessibilityService, fgNow)
                            if (safeNow) {
                                delay = 1000L
                                if (now - lastFocusVerifyAt >= 5000) {
                                    lastFocusVerifyAt = now; checkWindows()
                                }
                            } else { checkWindows(); enforceLockForeground() }
                        } else if (!sleepLocked()) hideLockOverlay()
                        // Routine just ended while user was elsewhere:
                        // remember it so Congratulations + Exit shows on
                        // the next BlockOn open instead of being lost.
                        val lastRoutine = Prefs.getStr(this@BlockOnAccessibilityService, "lastRoutineName")
                        if (lastRoutine.isNotEmpty() &&
                            Prefs.routineActiveNow(this@BlockOnAccessibilityService) == null) {
                            Prefs.markRoutineFinished(this@BlockOnAccessibilityService, lastRoutine)
                            Prefs.setStr(this@BlockOnAccessibilityService, "lastRoutineName", "")
                        }
                        // Sleep routine locks Bag and Home too.
                        if (sleepLocked() && foreground != packageName &&
                            !CallGuard.isCallScreen(this@BlockOnAccessibilityService, foreground)) {
                            showLockOverlay(); showBlock("routine", this@BlockOnAccessibilityService.foreground, force = true)
                        }
                        // No session: a routine/limit may still begin while
                        // the user stays inside one app with no events.
                        val fg = foreground
                        if (fg.isNotEmpty() && fg != packageName &&
                            !Apps.isSystemSafe(this@BlockOnAccessibilityService, fg) &&
                            !Apps.isLauncher(this@BlockOnAccessibilityService, fg) &&
                            now - lastRecheckAt >= 700
                        ) {
                            lastRecheckAt = now
                            if (!enforce(fg, countOpen = false, fromOpen = false) &&
                                fg in reelsApps) scanContent(fg)
                        }
                    }
                }
            } catch (_: Exception) {}
            if (!Prefs.sessionBlockingNow(this@BlockOnAccessibilityService) &&
                !sleepLocked()) delay =
                if (Prefs.getBool(this@BlockOnAccessibilityService, "reelsBlock") ||
                    Prefs.getBool(this@BlockOnAccessibilityService, "websiteBlock", true)) 350L else 2000L
            if (watchdogOn) handler.postDelayed(this, delay)
        }
    }

    private fun startWatchdog() {
        if (watchdogOn) return
        watchdogOn = true
        handler.postDelayed(watchdog, 200)
    }

    /** Sleep/Sleeping routine active and no emergency unlock running:
     *  no Bag, no Home — only calls, shade and the routine screen. */
    private fun sleepLocked(): Boolean =
        Prefs.sleepRoutineActiveNow(this) != null && !Prefs.emergencyUnlocked(this)

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg.isEmpty()) return
        val cls = event.className?.toString() ?: ""
        val type = event.eventType
        val bag = Prefs.bag(this)

        // Hard escape guard FIRST, before Bag/shade/transient handling:
        // Settings, uninstallers, permission screens and security
        // centres can delete BlockOn or switch its permissions off, so
        // during any focus/sleep/routine lock they are covered at once
        // (even if somehow in the Bag) and Back cancels the dialog.
        // Cheap package check first: routine parsing only runs for an
        // actual escape surface, never on every content event.
        val escape = isEscapeSurface(pkg, cls)
        val lockNow = escape && (sessionBlocking() || sleepLocked())
        val routineNow = escape && !lockNow && Prefs.routineActiveNow(this) != null
        if (lockNow || routineNow) {
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                type == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
                pkg == foreground || isVisibleAppWindow(pkg)) {
                foreground = pkg
                showLockOverlay()
                try { performGlobalAction(GLOBAL_ACTION_BACK) } catch (_: Exception) {}
                if (sleepLocked() || (routineNow && !lockNow))
                    showBlock("routine", pkg, force = true)
                else relaunchSession()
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

        // Bag first: a bag app's own internal gallery/settings/keyboard
        // surfaces keep the bag package and stay fully usable.
        if (pkg in bag) {
            if (!sleepLocked() &&
                (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                    isVisibleAppWindow(pkg))) hideLockOverlay()
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
                foreground = pkg
                // Outside a session the bag still obeys its daily/open
                // limits and pause; inside one it is fully usable.
                if (!sessionBlocking() && enforce(pkg, countOpen = true, fromOpen = true)) return
                lastScanAt = System.currentTimeMillis(); scanContent(pkg)
            } else if (type == AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
                // A floating non-bag window can still appear over the bag.
                checkWindows()
            } else if (pkg == foreground) maybeScan(pkg)
            return
        }
        // Calls always win, including the incoming-call screen over a
        // session. Only the call/dialer package is exempt, never an
        // arbitrary app that happens to hold an audio mode.
        if (CallGuard.isCallScreen(this, pkg)) {
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                isVisibleAppWindow(pkg)) hideLockOverlay()
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) foreground = pkg
            return
        }
        if (pkg == packageName) {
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
            if (sessionBlocking() &&
                (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                    type == AccessibilityEvent.TYPE_WINDOWS_CHANGED)
            ) { foreground = pkg; showLockOverlay(); relaunchSession() }
            return
        }
        // Notification shade / quick settings / volume / keyguard stay
        // usable. The window check only acts if a non-bag app (not the
        // bag/session underneath the shade) is actually visible.
        if (isShade(pkg, cls)) {
            if (sessionBlocking() && foreground.isNotEmpty() &&
                foreground != packageName && foreground !in bag &&
                !CallGuard.isCallScreen(this, foreground)) showLockOverlay()
            scheduleWindowCheck()
            return
        }
        // Home / app drawer during a strict session returns at once.
        if (Apps.isLauncher(this, pkg)) {
            if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) foreground = pkg
            if (sessionBlocking() &&
                (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED ||
                    type == AccessibilityEvent.TYPE_WINDOWS_CHANGED)
            ) { foreground = pkg; showLockOverlay(); relaunchSession() }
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
        if (now - lastScanAt >= 70) {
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

    /**
     * Interactive-window guard: the topmost visible application windows
     * decide, whatever the tracked foreground says. A focused/active or
     * large non-bag window (floating window, PiP, split-screen pane,
     * Gallery opened over the session) returns to the session screen.
     * Bag, call, keyboard, shade and consent windows are never touched,
     * and tiny bubbles/toasts do not kick the user out of the bag.
     */
    private fun checkWindows() {
        if (!sessionBlocking() && !sleepLocked()) return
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
            // Bounds of a higher-layer bag/session/call window: a covered
            // background window underneath it (some OEMs still list it) is
            // not an escape, while a floating window above it is seen
            // first and still returns.
            var safeCover: Rect? = null
            for (w in wins.sortedByDescending { it.layer }) {
                if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                val root = try { w.root } catch (_: Exception) { null } ?: continue
                val wpkg = root.packageName?.toString() ?: continue
                try { w.getBoundsInScreen(bounds) } catch (_: Exception) { continue }
                if (wpkg == packageName || (wpkg in bag && !sleepLocked()) ||
                    CallGuard.isCallScreen(this, wpkg)) {
                    if (safeCover == null && (w.isFocused || w.isActive)) safeCover = Rect(bounds)
                    continue
                }
                if (Apps.isKeyboard(this, wpkg) || Apps.isSessionTransientSafe(wpkg)) continue
                if (wpkg.startsWith("com.android.systemui")) continue // shade over session/bag
                val area = bounds.width().toLong() * bounds.height().toLong()
                val frac = if (screenArea > 0) area.toDouble() / screenArea else 1.0
                if (!w.isFocused && !w.isActive && safeCover != null && area > 0 && frac < 0.12) {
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
                        showLockOverlay()
                        if (sleepLocked()) showBlock("routine", wpkg, force = true)
                        else relaunchSession()
                        return
                    }
                    continue
                }
                if (sleepLocked() && wpkg in bag) {
                    foreground = wpkg
                    showBlock("routine", wpkg, force = true)
                    scheduleWindowCheck(500)
                    return
                }
                // Focused/active windows always count; an unfocused one
                // (OEM floating window) must be large enough to use.
                // Small bubbles, toasts and edge panels are ignored.
                // Gallery/picker floating windows count even when small.
                val minUnfocused = if (Apps.isGalleryOrPicker(wpkg)) 0.02 else 0.08
                if (!w.isFocused && !w.isActive && frac < minUnfocused) continue
                if (frac < 0.005) continue
                foreground = wpkg
                showLockOverlay()
                showBlock(if (Prefs.sessionEnd(this) > 0) "session" else "study", wpkg, force = true)
                // Floating windows can survive one relaunch; verify again.
                scheduleWindowCheck(500)
                return
            }
        } catch (_: Exception) {}
    }

    /** Surfaces that can delete BlockOn or disable its permissions. */
    private fun isEscapeSurface(pkg: String, cls: String): Boolean {
        if (pkg == packageName) return false
        val p = pkg.lowercase(); val c = cls.lowercase()
        return p == "com.android.settings" || p == "com.google.android.settings" ||
            p.endsWith(".settings") || p.contains("packageinstaller") ||
            p.contains("uninstall") || p.contains("permissioncontroller") ||
            p == "com.miui.securitycenter" || p.contains("securitycenter") ||
            p.contains("appmanager") || p.contains("devicecare") ||
            c.contains("uninstallactivity") || c.contains("appinfoactivity") ||
            c.contains("installedappdetails") || c.contains("accessibilitysettings") ||
            c.contains("manageoverlay") || c.contains("usageaccesssettings")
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
        val now = System.currentTimeMillis()
        if (now - lastRelaunchAt < 120) {
            // A repeat Home/Recents press inside the throttle still gets a
            // verified return instead of a free pass to tap an app icon.
            scheduleWindowCheck(150)
            return
        }
        lastRelaunchAt = now
        try {
            startActivity(
                Intent(this, BlockActivity::class.java)
                    .putExtra("reason", if (Prefs.sessionEnd(this) > 0) "session" else "study")
                    .putExtra("key", foreground).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                        Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
            )
        } catch (_: Exception) {}
        // If the launcher/recents is still visible shortly after (launch
        // swallowed by an OEM), the window check relaunches again.
        scheduleWindowCheck(200)
    }

    /**
     * Session / routine / limit / pause enforcement for a real foreground
     * app. Returns true when a block or pause screen was shown. The
     * 5-second pause only fires on a fresh open ([fromOpen]), never
     * mid-use from a periodic re-check.
     */
    private fun enforce(pkg: String, countOpen: Boolean, fromOpen: Boolean): Boolean {
        if (pkg == packageName || Apps.isSystemSafe(this, pkg) || Apps.isLauncher(this, pkg)) return false
        val now = System.currentTimeMillis()
        if (countOpen && !(pkg == lastCountedPkg && now - lastCountedAt < 10000)) {
            lastCountedPkg = pkg; lastCountedAt = now
            Prefs.countOpen(this, pkg)
        }
        val bag = Prefs.bag(this)
        when {
            // Focus/Study session: only the bag (Phone is always safe above).
            sessionBlocking() && pkg !in bag -> { showBlock(if (Prefs.sessionEnd(this) > 0) "session" else "study", pkg); return true }
            else -> {
                val routine = Prefs.routineActiveNow(this)
                if (routine != null) Prefs.setStr(this, "lastRoutineName", routine.name)
                if (sleepLocked()) { showBlock("routine", pkg); return true }
                if (routine != null && (routine.apps.isEmpty() || pkg in routine.apps) && pkg !in bag) {
                    showBlock("routine", pkg); return true
                }
                // Cycle limit for limited apps: use X, blocked Y, repeat;
                // total cap today = full block. Runs before daily limit.
                if (Prefs.appCycleOn(this) && Prefs.limits(this).containsKey(pkg)) {
                    val cycle = Prefs.cycleTick(this, "app:$pkg")
                    if (cycle != 0L) { showBlock("cycle", pkg); return true }
                }
                val limit = Prefs.limits(this)[pkg]
                val openLimit = Prefs.openLimits(this)[pkg]
                if (limit != null && limit > 0 && Apps.usageTodayMs(this, pkg) >= limit * 60000L) {
                    showBlock("limit", pkg); return true
                }
                if (openLimit != null && openLimit > 0 && Prefs.opensToday(this, pkg) > openLimit) {
                    showBlock("limit", pkg); return true
                }
                // 5-second pause before chosen apps (not in a session/break).
                if (fromOpen && !Prefs.isPomodoroBreak(this) && Prefs.getBool(this, "pauseOn") &&
                    pkg in Prefs.getSet(this, "pauseApps")
                ) {
                    val cooldownUntil = Prefs.getLong(this, "pauseCooldown_$pkg")
                    if (now > cooldownUntil && !(pkg == lastPausePkg && now - lastPauseAt < 15000)) {
                        lastPausePkg = pkg; lastPauseAt = now
                        try {
                            startActivity(
                                Intent(this, PauseActivity::class.java).putExtra("pkg", pkg)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                            )
                        } catch (_: Exception) {}
                        return true
                    }
                }
            }
        }
        return false
    }

    // ---- Website + Reels/Shorts content scan ----

    private data class Frame(val node: AccessibilityNodeInfo, val depth: Int, val inWebView: Boolean, val inToolbar: Boolean)

    private fun scanContent(pkg: String) {
        val wantSites = Prefs.getBool(this, "websiteBlock", true) && Prefs.websites(this).isNotEmpty()
        val wantReels = Prefs.getBool(this, "reelsBlock")
        if (!wantSites && !wantReels) return
        val browser = Apps.isBrowser(this, pkg)
        var siteHit: String? = null
        var reelsHit = false
        var scanned = 0
        val screenH = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        val bounds = Rect()

        // Active window plus other interactive windows (custom tabs and
        // in-app browsers often live in a separate window from the host app).
        val roots = mutableListOf<AccessibilityNodeInfo>()
        try { rootInActiveWindow?.let { roots.add(it) } } catch (_: Exception) {}
        try {
            windows?.forEach { w ->
                val r = try { w.root } catch (_: Exception) { null }
                if (r != null && r !in roots) {
                    val rp = r.packageName?.toString() ?: ""
                    if (rp == pkg || Apps.isBrowser(this, rp)) roots.add(r)
                }
            }
        } catch (_: Exception) {}

        for (root in roots) {
            if (siteHit != null || reelsHit) break
            val stack = ArrayDeque<Frame>()
            stack.addLast(Frame(root, 0, false, false))
            while (stack.isNotEmpty() && scanned < 700) {
                val f = stack.removeLast()
                val n = f.node
                scanned++
                val id = (n.viewIdResourceName ?: "").lowercase()
                val cls = (n.className?.toString() ?: "").lowercase()
                val text = n.text?.toString()?.trim() ?: ""
                val desc = n.contentDescription?.toString()?.trim() ?: ""
                val inWebView = f.inWebView || cls.contains("webview")
                val inToolbar = f.inToolbar || cls.contains("toolbar") || id.contains("toolbar")

                // --- Reels / Shorts surface ---
                if (wantReels && !reelsHit) {
                    val selected = n.isSelected || n.isChecked
                    val playerId = id.contains("shorts_player") || id.contains("shorts_container") ||
                        id.contains("reel_recycler") || id.contains("reels_viewer") ||
                        id.contains("clips_viewer") || id.contains("clips_recycler") ||
                        id.contains("spotlight_viewer")
                    val tabId = (id.contains("shorts") || id.contains("reels") ||
                        id.contains("clips") || id.contains("spotlight")) && selected
                    val tabText = (text.equals("Shorts", true) || text.equals("Reels", true) ||
                        desc.equals("Shorts", true) || desc.equals("Reels", true)) && selected
                    // Outside known short-video apps require a player surface,
                    // so a stray "Reels" label in chat/settings cannot block.
                    if (playerId || ((tabId || tabText) && pkg in reelsApps)) reelsHit = true
                }

                // --- Website address ---
                // Only address-bar-like nodes count: a URL/address view id, an
                // editable field in a browser/custom tab, a toolbar node, or a
                // whole-URL node near the top of a browser/WebView window.
                // Plain page or chat text that merely mentions a site (link
                // previews, messages) is never enough on its own.
                val addressId = id.contains("url") || id.contains("address") ||
                    id.contains("omnibox") || id.contains("location_bar") ||
                    id.contains("locationbar") || id.contains("browser_toolbar")
                var nearTop = false
                var nearBottom = false
                if (!addressId && (browser || inWebView || inToolbar)) {
                    try {
                        n.getBoundsInScreen(bounds)
                        nearTop = bounds.top in 0..(screenH / 4)
                        nearBottom = bounds.bottom >= screenH * 17 / 20
                    } catch (_: Exception) {}
                }
                // Editable fields count only in a real browser at the top or
                // bottom edge (address/search bar), never a chat compose box
                // or a web-page form field.
                val addressLike = addressId || inToolbar ||
                    ((browser || inWebView) && nearTop && !n.isEditable) ||
                    (browser && n.isEditable && (nearTop || nearBottom))
                if (addressLike && (wantSites || wantReels)) {
                    for (candidate in listOf(text, desc)) {
                        if (candidate.isEmpty() || candidate.length > 2048) continue
                        // Address bars show a bare host/path; search queries and
                        // sentences contain spaces and are ignored.
                        if (candidate.contains(' ') || candidate.contains('\n')) continue
                        val host = hostOf(candidate) ?: continue
                        if (wantReels && isShortVideoUrl(host, candidate)) { reelsHit = true; break }
                        if (wantSites && Prefs.siteBlocked(this, host)) { siteHit = host; break }
                    }
                }
                if (siteHit != null || reelsHit) break

                if (f.depth < 18) {
                    for (i in n.childCount - 1 downTo 0) {
                        val child = try { n.getChild(i) } catch (_: Exception) { null }
                        if (child != null) stack.addLast(Frame(child, f.depth + 1, inWebView, inToolbar))
                    }
                }
            }
        }
        when {
            reelsHit -> {
                // Cycle limit: Reels allowed X min, then blocked Y min;
                // total cap today = full block.
                if (Prefs.reelsCycleOn(this)) {
                    val cycle = Prefs.cycleTick(this, "reels")
                    if (cycle != 0L) showBlock("cycle", "reels")
                } else showBlock("reels", pkg)
            }
            siteHit != null -> showBlock("website", siteHit)
        }
    }

    private fun hostOf(candidate: String): String? {
        val m = Regex(
            """(?:[a-z][a-z0-9+.-]*://)?(?:[^/@\s]+@)?([a-z0-9-]+(?:\.[a-z0-9-]+)+)(?::\d+)?(?:[/?#].*)?""",
            RegexOption.IGNORE_CASE
        ).matchEntire(candidate.trim()) ?: return null
        val host = m.groupValues[1].lowercase().removePrefix("www.").trimEnd('.')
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
    private fun enforceLockForeground() {
        if (!sessionBlocking() && !sleepLocked()) { hideLockOverlay(); return }
        val usageFg = Apps.foregroundByUsage(this)
        val fg = if (usageFg.isNotEmpty()) usageFg else foreground
        if (fg.isEmpty()) return
        val allowed = fg == packageName || CallGuard.isCallScreen(this, fg) ||
            Apps.isKeyboard(this, fg) || fg.startsWith("com.android.systemui") ||
            Apps.isSessionTransientSafe(fg) ||
            (fg in Prefs.bag(this) && !sleepLocked())
        if (allowed) { if (fg == packageName || fg in Prefs.bag(this)) hideLockOverlay(); return }
        foreground = fg
        showLockOverlay()
        if (isEscapeSurface(fg, ""))
            try { performGlobalAction(GLOBAL_ACTION_BACK) } catch (_: Exception) {}
        if (sleepLocked()) showBlock("routine", fg, force = true)
        else if (Apps.isLauncher(this, fg)) relaunchSession()
        else showBlock(if (Prefs.sessionEnd(this) > 0) "session" else "study", fg, force = true)
    }

    /** Full-screen lock cover over Home/other apps. Activity launches can
     *  be swallowed by OEM background rules; this overlay (needs Display
     *  over other apps) keeps the focus page permanent until BlockOn or
     *  a Bag app is in front. Tap returns to the focus page. */
    /** Pre-attach the lock cover (hidden) as soon as a lock runs, so
     *  showing it on Home is a visibility flip — instant, before any
     *  app icon can be tapped — instead of a slow WindowManager add. */
    private fun prepareLockOverlay() {
        if (lockOverlay != null) return
        if (!Settings.canDrawOverlays(this)) return
        if (!sessionBlocking() && !sleepLocked()) return
        try {
            val tv = TextView(this).apply {
                text = "🛡️  BlockOn\n\nFocus mode on\nBag apps only · tap to return"
                gravity = Gravity.CENTER
                textSize = 24f
                setTextColor(Ocean.Text.toArgb())
                setBackgroundColor(Ocean.Bg.toArgb())
                visibility = View.GONE
                setOnTouchListener { _, e ->
                    if (e.actionMasked == MotionEvent.ACTION_DOWN) {
                        if (sleepLocked()) showBlock("routine", this@BlockOnAccessibilityService.foreground, force = true)
                        else relaunchSession()
                        handler.postDelayed({ enforceLockForeground() }, 350)
                    }
                    true
                }
            }
            val type = if (Build.VERSION.SDK_INT >= 26)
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
            getSystemService(WindowManager::class.java)?.addView(tv, lp)
            lockOverlay = tv
        } catch (_: Exception) { lockOverlay = null }
    }

    private fun showLockOverlay() {
        if (!sessionBlocking() && !sleepLocked()) return
        prepareLockOverlay()
        lockOverlay?.visibility = View.VISIBLE
    }

    private fun hideLockOverlay() {
        val tv = lockOverlay ?: return
        if (sessionBlocking() || sleepLocked()) {
            // Keep it attached (hidden) for an instant re-show on Home.
            tv.visibility = View.GONE
            return
        }
        lockOverlay = null
        try { getSystemService(WindowManager::class.java)?.removeView(tv) } catch (_: Exception) {}
    }

    private fun showBlock(reason: String, key: String, force: Boolean = false) {
        val now = System.currentTimeMillis()
        val k = "$reason:$key"
        if (!force && k == lastBlockKey && now - lastBlockAt < 150) return
        if (force && k == lastBlockKey && now - lastBlockAt < 80) return
        lastBlockKey = k; lastBlockAt = now
        if (reason == "session" || reason == "study" || reason == "routine") showLockOverlay()
        try {
            startActivity(
                Intent(this, BlockActivity::class.java)
                    .putExtra("reason", reason).putExtra("key", key)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            )
        } catch (_: Exception) {}
    }
}

class FocusService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private var lastLabel = ""
    private val tick = object : Runnable {
        override fun run() {
            // Reconcile from wall-clock timestamps: survives process death,
            // reboot and the phone being off past the end of a phase.
            // This is the primary finish-at-00 path; the exact alarm, its
            // watchdog and the accessibility watchdog are backups, and
            // finishSession is idempotent across all of them.
            if (!Prefs.reconcileSession(this@FocusService)) {
                try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
                stopSelf(); return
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
            // Wake exactly at the phase end (00) for the finish/break,
            // otherwise at most every 15 seconds. No minimum-delay
            // overshoot past the end.
            val remaining = end - System.currentTimeMillis()
            handler.postDelayed(this, remaining.coerceIn(1L, 15000L))
        }
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Prefs.reconcileSession(this)) { stopSelf(); return START_NOT_STICKY }
        val end = Prefs.sessionEnd(this)
        val left = (((end - System.currentTimeMillis()) / 60000).toInt() + 1).coerceAtLeast(1)
        val label = if (Prefs.isPomodoroBreak(this)) "Break · $left min left" else "$left min left · ends ${clock(end)}"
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
        Prefs.scheduleSessionEnd(this)
        handler.removeCallbacks(tick)
        // Immediate tick: if the end is already due it finishes now
        // instead of half a second later.
        handler.post(tick)
        return START_STICKY
    }

    override fun onDestroy() {
        handler.removeCallbacks(tick)
        super.onDestroy()
    }

    companion object {
        fun start(c: Context) {
            try { c.startForegroundService(Intent(c, FocusService::class.java)) } catch (_: Exception) {}
        }
        fun stop(c: Context) {
            try { c.stopService(Intent(c, FocusService::class.java)) } catch (_: Exception) {}
        }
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
                } else FocusService.stop(c)
            }
            "routine" -> {
                val lastRoutine = Prefs.getStr(c, "lastRoutineName")
                if (lastRoutine.isNotEmpty() && Prefs.routineActiveNow(c) == null) {
                    Prefs.markRoutineFinished(c, lastRoutine)
                    Prefs.setStr(c, "lastRoutineName", "")
                }
                if (Prefs.getBool(c, "remindRoutine", true)) {
                    val r = Prefs.routineActiveNow(c)
                    Notify.show(
                        c, 50,
                        if (r != null) "Routine started" else "Routine ended",
                        r?.name ?: "Your routine time is over."
                    )
                }
                Prefs.scheduleRoutines(c)
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED,
            Intent.ACTION_USER_PRESENT, "android.intent.action.QUICKBOOT_POWERON" -> {
                Prefs.scheduleRoutines(c)
                // Clock/timezone changes also land here: reconcile finishes
                // a session the jump passed, scheduleSessionEnd re-arms the
                // alarm at the (possibly moved) wall-clock end.
                if (Prefs.reconcileSession(c)) {
                    FocusService.start(c); Prefs.scheduleSessionEnd(c)
                } else FocusService.stop(c)
                Prefs.resetOwnForeground(c)
                FloatingTimerService.sync(c)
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
            if (!shouldShow(this@FloatingTimerService)) {
                removePill(); stopForeground(STOP_FOREGROUND_REMOVE); stopSelf(); return
            }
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
        if (!shouldShow(this)) { stopSelf(); return START_NOT_STICKY }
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

    /** Back-to-focus icon + time: study elapsed, else session left. */
    private fun pillText(): String {
        val sec = if (Prefs.studyFocusBlocking(this))
            Prefs.studyTimerElapsedMs(this) / 1000
        else ((Prefs.sessionEnd(this) - System.currentTimeMillis())
            .coerceAtLeast(0) + 999) / 1000
        val t = if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, (sec / 60) % 60, sec % 60)
            else "%02d:%02d".format(sec / 60, sec % 60)
        return "◎ $t"
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun addPill() {
        val wm = getSystemService(WindowManager::class.java) ?: return
        val view = TextView(this).apply {
            text = "◎ 00:00"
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
                            // Back to the permanent focus page.
                            startActivity(Intent(this, BlockActivity::class.java)
                                .putExtra("reason",
                                    if (Prefs.studyFocusBlocking(this)) "study" else "session")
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
        fun shouldShow(c: Context): Boolean =
            Prefs.sessionBlockingNow(c) && Settings.canDrawOverlays(c) &&
                !Prefs.ownForeground(c)
        /** Start/stop to match study state + permission + foreground. */
        fun sync(c: Context) {
            try {
                if (shouldShow(c)) c.startForegroundService(Intent(c, FloatingTimerService::class.java))
                else c.stopService(Intent(c, FloatingTimerService::class.java))
            } catch (_: Exception) {}
        }
    }
}
