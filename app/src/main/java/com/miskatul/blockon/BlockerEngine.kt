package com.miskatul.blockon

import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.view.accessibility.AccessibilityWindowInfo
import com.miskatul.blockon.BlockPolicy.Surface

/**
 * THE blocker. The only code that shows or hides the cover and the only
 * code that opens a block page. The accessibility service calls
 * [evaluate] on events and on a timer; the FocusService backup calls the
 * same function when accessibility is dead. Rules live in BlockPolicy.
 */
object BlockerEngine {
    @Volatile var service: BlockOnAccessibilityService? = null

    private class Pending(val pkg: String, var reason: String, var key: String,
                          val strict: Boolean, val since: Long) {
        var homePressed = false
    }
    private class Win(val pkg: String, val focused: Boolean, val frac: Double,
                      val bounds: Rect, val system: Boolean)

    private val main = Handler(Looper.getMainLooper())
    private val home = BlockPolicy.HomeClock()
    private var pending: Pending? = null
    private var lastTop = ""
    private var lastLaunchAt = 0L
    private var lastBackAt = 0L
    private var lastCountedPkg = ""
    private var lastCountedAt = 0L
    @Volatile var lastEventCls = ""

    fun state(c: Context): BlockPolicy.State {
        val routines = Prefs.routinesActiveNow(c)
        return BlockPolicy.State(
            focus = Prefs.sessionBlockingNow(c) && !Prefs.dailyEmergencyUnlocked(c),
            sleep = Prefs.sleepLocked(c),
            task = Prefs.taskLockActive(c),
            namaz = Prayer.locked(c),
            allAppsRoutine = routines.any { it.apps.isEmpty() },
            routineApps = routines.flatMap { it.apps }.toSet(),
            guardSettings = Prefs.protectionActive(c))
    }

    fun strictLock(c: Context): Boolean = state(c).strict

    /** Anything at all that could block right now? */
    fun hasRules(c: Context, s: BlockPolicy.State = state(c)): Boolean =
        s.strict || s.guardSettings || s.routineApps.isNotEmpty() ||
            Prefs.limits(c).isNotEmpty() || Prefs.openLimits(c).isNotEmpty() ||
            Prefs.getBool(c, "pauseOn") ||
            (service == null && Prefs.getBool(c, "reelsBlock"))

    fun surfaceOf(c: Context, pkg: String, appWindow: Boolean = false): Surface = when {
        pkg.isEmpty() -> Surface.UNKNOWN
        pkg == c.packageName -> Surface.OWN
        CallGuard.isCallScreen(c, pkg) -> Surface.CALL
        pkg == "android" || Apps.isSessionTransientSafe(pkg) -> Surface.SYSTEM_SAFE
        pkg.startsWith("com.android.systemui") ->
            if (appWindow || lastEventCls.lowercase().contains("recent")) Surface.RECENTS
            else Surface.SHADE
        // Escape check BEFORE launcher: Android Settings also declares a
        // Home activity and must never count as "the launcher".
        Apps.isEscapePackage(pkg) -> Surface.ESCAPE
        Apps.isLauncher(c, pkg) -> Surface.LAUNCHER
        Apps.isKeyboard(c, pkg) -> Surface.KEYBOARD
        else -> Surface.APP
    }

    /** Main entry. Returns true while something is being blocked. */
    fun evaluate(c: Context): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            main.post { evaluate(c) }; return false
        }
        return try { run(c) } catch (e: Exception) {
            log(c, "EVALUATE-FAILED ${e.javaClass.simpleName}: ${e.message}")
            false
        }
    }

    private fun run(c: Context): Boolean {
        val ctx: Context = service ?: c.applicationContext
        val now = System.currentTimeMillis()
        val audio = ctx.getSystemService(AudioManager::class.java)
        // Screen off, lock screen, ringing phone: never cover these.
        if (ctx.getSystemService(PowerManager::class.java)?.isInteractive == false ||
            ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true ||
            audio?.mode == AudioManager.MODE_RINGTONE) {
            LockCover.hide(ctx); home.update(false, now); return false
        }
        val s = state(ctx)
        // A Reels / website / adult block waits in [pending] with no other
        // rule on: do not drop its cover before the block page is up.
        if (!hasRules(ctx, s) && pending == null) { release(ctx); return false }

        val pageResumed = Prefs.ownForeground(ctx)
        val wins = visibleWindows()
        val focused = wins.firstOrNull { it.focused }
        val topApp = wins.firstOrNull { it.focused && !it.system } ?: wins.firstOrNull { !it.system }
        var topPkg = when {
            focused != null && focused.system -> focused.pkg // notification shade
            topApp != null -> topApp.pkg
            else -> ""
        }
        if (topPkg.isEmpty() && pageResumed) topPkg = ctx.packageName
        if (topPkg.isEmpty()) {
            // Our own cover can be the active window: never trust that.
            val root = try { service?.rootInActiveWindow?.packageName?.toString() }
                catch (_: Exception) { null } ?: ""
            if (root != ctx.packageName) topPkg = root
        }
        if (topPkg.isEmpty()) topPkg = Apps.foregroundByUsage(ctx)
        if (topPkg.isEmpty()) topPkg = BlockerHeartbeat.lastForeground.takeIf { it != ctx.packageName } ?: ""
        val top = surfaceOf(ctx, topPkg, appWindow = topApp?.pkg == topPkg)
        // Nothing known at all and no way to know: leave things alone.
        if (top == Surface.UNKNOWN && service == null && !Perms.usage(ctx)) return false
        if (topPkg.isNotEmpty()) BlockerHeartbeat.lastForeground = topPkg

        val onHome = top == Surface.LAUNCHER || top == Surface.RECENTS || top == Surface.UNKNOWN
        val homeMs = home.update(onHome, now)
        dropStaleBagToken(ctx, top, pageResumed, now)
        val opened = noteOpen(ctx, s, topPkg, top, now)

        // 1) What is in front.
        var offender = topPkg
        var offenderSurface = top
        var offenderWin: Win? = topApp?.takeIf { it.pkg == topPkg }
        var reason = judge(ctx, s, topPkg, top, homeMs, opened)
        // 2) Split screen, floating window, pop-up, picture-in-picture.
        if (reason == null) {
            for (w in wins) {
                if (w.system || w.pkg == topPkg) {
                    if (w.pkg == topPkg && w.frac >= 0.9) break // hides the rest
                    continue
                }
                if (w.frac < 0.02 && !w.focused) continue
                val sf = surfaceOf(ctx, w.pkg, appWindow = true)
                if (sf == Surface.APP || sf == Surface.ESCAPE) {
                    val r = judge(ctx, s, w.pkg, sf, 0L, false)
                    if (r != null) { reason = r; offender = w.pkg; offenderSurface = sf; offenderWin = w; break }
                }
                if (w.frac >= 0.9) break
            }
        }

        if (reason != null) {
            val w = offenderWin
            // A small floating window over an allowed screen: black out
            // just that window, the rest of the phone stays usable.
            if (w != null && offender != topPkg && w.frac < 0.5) {
                pauseMedia(ctx)
                LockCover.show(ctx, w.bounds)
                return true
            }
            block(ctx, s, reason, offender, offender, offenderSurface, w, now)
            return true
        }

        // 3) Nothing blocked now. Is an earlier block still waiting?
        val p = pending
        if (p != null && BlockPolicy.keepPending(p.pkg, p.strict, now - p.since, s.strict,
                pageResumed, topPkg, top)) {
            drive(ctx, p, now); return true
        }
        release(ctx)
        return false
    }

    private fun judge(c: Context, s: BlockPolicy.State, pkg: String, sf: Surface,
                      homeMs: Long, opened: Boolean): String? {
        var bag = false
        var limit: String? = null
        var pause = false
        if (sf == Surface.APP || sf == Surface.ESCAPE) {
            bag = Apps.isBagExempt(c, pkg)
            if (!s.task && !s.namaz && !s.sleep && pkg !in s.routineApps) {
                // A blocked focus app needs no limit accounting.
                if (bag || !(s.focus || s.allAppsRoutine)) limit = limitReason(c, pkg)
                if (!s.strict && !bag) pause = pauseDue(c, pkg, opened)
            }
            // Accessibility dead: Reels cannot be seen, block the app.
            if (limit == null && service == null && pkg in reelsPackages &&
                Prefs.getBool(c, "reelsBlock")) limit = "reels"
        }
        return BlockPolicy.decide(s, pkg, sf, bag, limit, pause, homeMs)
    }

    private val reelsPackages = setOf("com.google.android.youtube", "com.instagram.android",
        "com.facebook.katana", "com.facebook.lite", "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill", "com.snapchat.android", "com.pinterest")

    private fun limitReason(c: Context, pkg: String): String? {
        val limit = Prefs.limits(c)[pkg]
        if (limit != null && limit > 0) {
            val cycle = Prefs.cycleTick(c, "app:$pkg")
            if (Prefs.appCycleOn(c) && cycle != 0L) return "cycle"
            val used = Apps.usageTodayMs(c, pkg)
            if (used < 0) warnUsageAccessOff(c)
            if (used >= limit * 60000L || cycle == -1L) return "limit"
        }
        val opens = Prefs.openLimits(c)[pkg]
        if (opens != null && opens > 0 && Prefs.opensToday(c, pkg) > opens) return "limit"
        return null
    }

    /** Usage access off: the cycle counter still enforces the limit. */
    private fun warnUsageAccessOff(c: Context) {
        val today = Prefs.dayKey(System.currentTimeMillis())
        if (Prefs.getStr(c, "usageWarnDay") == today) return
        Prefs.setStr(c, "usageWarnDay", today)
        Notify.show(c, 46, "Usage access is off",
            "Daily app limits need Usage access. BlockOn still counts limited apps itself.")
    }

    /** 10-second pause before chosen apps. */
    private fun pauseDue(c: Context, pkg: String, opened: Boolean): Boolean {
        if (!Prefs.getBool(c, "pauseOn") || Prefs.isPomodoroBreak(c) ||
            pkg !in Prefs.getSet(c, "pauseApps")) return false
        if (Prefs.pauseGuardPkg(c) == pkg) return true
        val now = System.currentTimeMillis()
        if (!opened || now <= Prefs.getLong(c, "pauseCooldown_$pkg")) return false
        Prefs.setPauseGuard(c, pkg, now + 10000L)
        FocusService.start(c)
        return true
    }

    /** Counts app opens and stops cycle clocks of the app just left. */
    private fun noteOpen(c: Context, s: BlockPolicy.State, pkg: String, sf: Surface, now: Long): Boolean {
        if (sf != Surface.APP && sf != Surface.ESCAPE && sf != Surface.LAUNCHER && sf != Surface.OWN) return false
        if (pkg == lastTop) return false
        if (lastTop.isNotEmpty()) {
            Prefs.cycleAnchor(c, "app:$lastTop")
            if (pkg !in reelsPackages) Prefs.cycleAnchor(c, "reels")
        }
        lastTop = pkg
        // Attempts during a lock and Bag apps never use up an open limit.
        if (sf != Surface.APP || s.strict || Apps.isBagExempt(c, pkg)) return false
        if (!(pkg == lastCountedPkg && now - lastCountedAt < 10000)) {
            lastCountedPkg = pkg; lastCountedAt = now
            Prefs.countOpen(c, pkg)
        }
        return true
    }

    /** Bag apps open only from the block page: leaving to Home, Recents or
     *  back to BlockOn cancels the permission. The 1.5s delay lets the
     *  app that was just tapped finish opening. */
    private fun dropStaleBagToken(c: Context, top: Surface, pageResumed: Boolean, now: Long) {
        // A slow app start still shows BlockOn's old window: only a really
        // resumed BlockOn screen counts as "came back".
        val left = top == Surface.LAUNCHER || top == Surface.RECENTS ||
            (top == Surface.OWN && pageResumed)
        if (!left) return
        val at = Prefs.getLong(c, "bagLaunchAt")
        if (at != 0L && now - at > 1500) Prefs.clearBagLaunch(c)
    }

    /** Reels / Shorts found by the content scan. */
    fun blockContent(c: Context, reason: String, key: String, pkg: String) {
        if (Prefs.ownForeground(c)) return
        val s = state(c)
        block(c, s, reason, key, pkg, Surface.APP, null, System.currentTimeMillis())
    }

    /** Settings / uninstall screen recognised by its class name. */
    fun blockEscape(c: Context, pkg: String) {
        val s = state(c)
        if (!s.guardSettings) return
        block(c, s, "escape", pkg, pkg, Surface.ESCAPE, null, System.currentTimeMillis())
    }

    private fun block(c: Context, s: BlockPolicy.State, reason: String, key: String,
                      pkg: String, sf: Surface, win: Win?, now: Long) {
        var p = pending
        if (p == null || p.pkg != pkg) {
            p = Pending(pkg, reason, key, s.strict, now)
            pending = p
            lastLaunchAt = 0L
            if (sf == Surface.APP || sf == Surface.ESCAPE)
                BlockAttempts.recordBlockAttempt(c, pkg, reason)
            log(c, "BLOCK reason=$reason pkg=$pkg a11y=${service != null}")
            pauseMedia(c)
        } else { p.reason = reason; p.key = key }
        LockCover.show(c)
        val a11y = service
        if (a11y != null) {
            // Back closes the uninstall / permission dialog itself.
            if (sf == Surface.ESCAPE && now - lastBackAt > 700) {
                lastBackAt = now
                a11y.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
            }
            val split = try { a11y.windows?.any {
                it.type == AccessibilityWindowInfo.TYPE_SPLIT_SCREEN_DIVIDER } == true
            } catch (_: Exception) { false }
            if ((split || (win != null && win.frac < 0.75)) && !p.homePressed) {
                p.homePressed = true
                if (split) a11y.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN)
                a11y.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
            }
        }
        drive(c, p, now)
    }

    /** Keep the cover up and keep asking for the block page until it is there. */
    private fun drive(c: Context, p: Pending, now: Long) {
        LockCover.show(c)
        if (Prefs.ownForeground(c)) return
        // Page did not appear: send the app away so it stops running.
        if (now - p.since >= 900 && !p.homePressed) {
            p.homePressed = true
            service?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
        }
        if (now - lastLaunchAt >= 900) {
            lastLaunchAt = now
            openPage(c, p)
        }
    }

    private fun openPage(c: Context, p: Pending) {
        val s = state(c)
        var reason = p.reason
        if (reason == "escape") reason = if (s.strict) s.strictReason()
            else if (s.routineApps.isNotEmpty()) "routine" else "session"
        val intent = when {
            s.task -> Intent(c, TaskAlertActivity::class.java)
                .putExtra("taskId", Prefs.getStr(c, "taskLockTaskId"))
                .putExtra("dateKey", Prefs.getStr(c, "taskLockDateKey"))
                .putExtra("firedAtMs", Prefs.taskLockFiredAtMs(c)
                    .takeIf { it > 0 } ?: System.currentTimeMillis())
            s.namaz -> Intent(c, PrayerLockActivity::class.java)
            p.reason == "escape" && Prefs.urgeLockActive(c) -> Intent(c, HabitUrgeActivity::class.java)
            p.reason == "escape" && Prefs.showerLockActive(c) -> Intent(c, ShowerLockActivity::class.java)
            reason == "pause" -> Intent(c, PauseActivity::class.java).putExtra("pkg", p.pkg)
            else -> Intent(c, BlockActivity::class.java)
                .putExtra("reason", if (reason == "session" && Prefs.sessionEnd(c) <= 0) "study" else reason)
                .putExtra("key", p.key)
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
            Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        try { (service ?: c.applicationContext).startActivity(intent) }
        catch (e: Exception) { log(c, "PAGE-FAILED ${e.javaClass.simpleName}") }
    }

    /** Cover tapped: ask for the page again at once. */
    fun retry(c: Context) {
        val p = pending
        if (p == null) { evaluate(c); return }
        lastLaunchAt = System.currentTimeMillis()
        openPage(c, p)
    }

    private fun release(c: Context) {
        pending = null
        LockCover.hide(c)
    }

    /** Stop video / audio of a blocked app. */
    private fun pauseMedia(c: Context) {
        try {
            val am = c.getSystemService(AudioManager::class.java) ?: return
            if (!am.isMusicActive || CallGuard.inCall(c)) return
            val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA).build())
                .build()
            am.requestAudioFocus(request)
            main.postDelayed({ am.abandonAudioFocusRequest(request) }, 1500)
        } catch (_: Exception) {}
    }

    /** Visible app windows (plus a focused system window), topmost first. */
    private fun visibleWindows(): List<Win> {
        val a11y = service ?: return emptyList()
        val out = mutableListOf<Win>()
        try {
            val dm = a11y.resources.displayMetrics
            val screen = (dm.widthPixels.toLong() * dm.heightPixels).coerceAtLeast(1)
            for (w in a11y.windows.orEmpty().sortedByDescending { it.layer }) {
                val app = w.type == AccessibilityWindowInfo.TYPE_APPLICATION
                val focus = w.isFocused || w.isActive
                val sys = w.type == AccessibilityWindowInfo.TYPE_SYSTEM && w.isFocused
                if (!app && !sys) continue
                val pkg = try { w.root?.packageName?.toString() } catch (_: Exception) { null } ?: continue
                if (sys && !pkg.startsWith("com.android.systemui")) continue
                val b = Rect()
                w.getBoundsInScreen(b)
                out.add(Win(pkg, focus, b.width().toLong() * b.height() / screen.toDouble(), b, sys))
            }
        } catch (_: Exception) {}
        return out
    }

    // ---- Diagnostics: last 80 decisions, persisted ----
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
