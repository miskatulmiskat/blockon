package com.miskatul.blockon

import android.accessibilityservice.AccessibilityService
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Rect
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.telecom.TelecomManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import androidx.core.app.ServiceCompat

object CallGuard {
    private val callApps = setOf(
        "com.android.incallui", "com.android.server.telecom", "com.android.phone",
        "com.google.android.dialer", "com.samsung.android.dialer", "com.android.dialer"
    )
    fun inCall(c: Context): Boolean {
        val mode = c.getSystemService(AudioManager::class.java)?.mode ?: return false
        return mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL ||
            mode == AudioManager.MODE_IN_COMMUNICATION
    }
    fun isCallScreen(c: Context, pkg: String): Boolean =
        pkg in callApps || pkg == try {
            c.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
        } catch (_: Exception) { null }
}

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
    private var lastWindowScanAt = 0L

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
            Prefs.scheduleRoutines(this)
        } catch (_: Exception) {}
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        val cls = event.className?.toString() ?: ""

        // Calls always win, including the incoming-call screen over a session.
        if (CallGuard.inCall(this) || CallGuard.isCallScreen(this, pkg)) return

        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            onWindowState(pkg, cls)
            return
        }
        // Floating / PiP / split-screen windows may never become the tracked
        // foreground app (BlockOn stays "foreground" underneath), so check
        // the event package and the interactive-window list directly.
        if (pkg != packageName && pkg !in Prefs.bag(this) &&
            !Apps.isSystemSafe(this, pkg) && !Apps.isLauncher(this, pkg) && !isTransient(pkg, cls) &&
            sessionBlocking()
        ) {
            showBlock("session", pkg)
            return
        }
        val scanNow = System.currentTimeMillis()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOWS_CHANGED || scanNow - lastWindowScanAt >= 300) {
            lastWindowScanAt = scanNow
            if (checkFloatingWindows()) return
        }
        // Content / windows changes: re-check the real foreground app.
        // Transient windows (shade, keyboard, pickers) never become foreground.
        val fg = foreground
        if (fg.isEmpty() || fg == packageName || Apps.isSystemSafe(this, fg)) return
        val now = System.currentTimeMillis()
        // Periodic re-check catches a routine starting, a limit being reached,
        // or a session phase ending while the user stays inside one app.
        if (now - lastRecheckAt >= 4000) {
            lastRecheckAt = now
            if (enforce(fg, countOpen = false)) return
        }
        if (now - lastScanAt >= 350) {
            lastScanAt = now
            scanContent(fg)
        }
    }


    /**
     * Best-effort floating-window guard: a focused/active application window
     * from a non-bag app (floating window, PiP, split-screen pane) during a
     * strict session returns to the block/session screen. System, keyboard,
     * call and bag windows are never touched.
     */
    private fun checkFloatingWindows(): Boolean {
        if (!sessionBlocking()) return false
        if (CallGuard.inCall(this)) return false
        val bag = Prefs.bag(this)
        val bounds = Rect()
        val dm = resources.displayMetrics
        val screenArea = dm.widthPixels.toLong() * dm.heightPixels.toLong()
        try {
            val wins = windows ?: return false
            for (w in wins.sortedByDescending { it.layer }) {
                // OEM floating windows (e.g. Gmail pop-up view) are often
                // neither focused nor active while BlockOn stays underneath,
                // so any visible non-bag application window counts.
                if (w.type != AccessibilityWindowInfo.TYPE_APPLICATION) continue
                val root = try { w.root } catch (_: Exception) { null } ?: continue
                val wpkg = root.packageName?.toString() ?: continue
                if (wpkg == packageName || wpkg in bag) continue
                if (Apps.isSystemSafe(this, wpkg) || Apps.isLauncher(this, wpkg)) continue
                if (CallGuard.isCallScreen(this, wpkg)) continue
                try { w.getBoundsInScreen(bounds) } catch (_: Exception) { continue }
                val area = bounds.width().toLong() * bounds.height().toLong()
                if (screenArea > 0 && area * 50 < screenArea) continue // tiny bubble
                showBlock("session", wpkg, force = true)
                // Floating windows can survive one relaunch; re-check and
                // bring the session front again until it is gone.
                Handler(Looper.getMainLooper()).postDelayed({ checkFloatingWindows() }, 600)
                return true
            }
        } catch (_: Exception) {}
        return false
    }

    private fun onWindowState(pkg: String, cls: String) {
        // Recents overview during a strict session returns to the session,
        // like Home. The notification shade / quick settings stay usable.
        if (isRecents(pkg, cls)) {
            if (sessionBlocking()) relaunchSession()
            return
        }
        if (isTransient(pkg, cls)) return // shade, keyboard, settings, pickers, dialogs

        if (pkg == packageName) { foreground = pkg; return }

        // Home / Back to the launcher during a strict session returns to
        // BlockOn. Bag apps are reached from the session screen instead.
        if (Apps.isLauncher(this, pkg)) {
            foreground = pkg
            if (sessionBlocking()) relaunchSession()
            return
        }

        foreground = pkg
        lastScanAt = System.currentTimeMillis()
        if (!enforce(pkg, countOpen = true)) scanContent(pkg)
    }

    /** Shade, keyboard, settings, permission and picker windows are safe. */
    private fun isTransient(pkg: String, cls: String): Boolean {
        if (Apps.isSystemSafe(this, pkg)) return true
        val c = cls.lowercase()
        // File / photo / share / permission pickers hosted inside other apps.
        return c.contains("documentsui") || c.contains("photopicker") ||
            c.contains("pickeractivity") || c.contains("resolveractivity") ||
            c.contains("chooseractivity") || c.contains("permissionactivity") ||
            c.contains("grantpermissions") || c.contains("settingsactivity") ||
            c.contains("inputmethod") || c.contains("softinputwindow")
    }

    private fun isRecents(pkg: String, cls: String): Boolean {
        val c = cls.lowercase()
        return (pkg == "com.android.systemui" || Apps.isLauncher(this, pkg)) &&
            (c.contains("recents") || c.contains("overview"))
    }

    /** Strict session is running and apps are not open for a Pomodoro break. */
    private fun sessionBlocking(): Boolean {
        if (!Prefs.reconcileSession(this)) return false
        if (Prefs.isPomodoroBreak(this) && Prefs.getBool(this, "pomoAppsOpenBreak", true)) return false
        return true
    }

    private fun relaunchSession() {
        val now = System.currentTimeMillis()
        if (now - lastRelaunchAt < 1500) return
        lastRelaunchAt = now
        try {
            startActivity(
                Intent(this, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                        Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                )
            )
        } catch (_: Exception) {}
    }

    /**
     * Session / routine / limit / pause enforcement for a real foreground app.
     * Returns true when a block or pause screen was shown.
     */
    private fun enforce(pkg: String, countOpen: Boolean): Boolean {
        if (pkg == packageName || Apps.isSystemSafe(this, pkg) || Apps.isLauncher(this, pkg)) return false
        val now = System.currentTimeMillis()
        if (countOpen && !(pkg == lastCountedPkg && now - lastCountedAt < 10000)) {
            lastCountedPkg = pkg; lastCountedAt = now
            Prefs.countOpen(this, pkg)
        }
        val bag = Prefs.bag(this)
        when {
            // Focus/Study session: only the bag (Phone is always safe above).
            sessionBlocking() && pkg !in bag -> { showBlock("session", pkg); return true }
            else -> {
                val routine = Prefs.routineActiveNow(this)
                if (routine != null && (routine.apps.isEmpty() || pkg in routine.apps) && pkg !in bag) {
                    showBlock("routine", pkg); return true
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
                if (!Prefs.isPomodoroBreak(this) && Prefs.getBool(this, "pauseOn") &&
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
            reelsHit -> showBlock("reels", pkg)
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

    private fun showBlock(reason: String, key: String, force: Boolean = false) {
        val now = System.currentTimeMillis()
        val k = "$reason:$key"
        if (!force && k == lastBlockKey && now - lastBlockAt < 1200) return
        if (force && k == lastBlockKey && now - lastBlockAt < 400) return
        lastBlockKey = k; lastBlockAt = now
        try {
            startActivity(
                Intent(this, BlockActivity::class.java)
                    .putExtra("reason", reason).putExtra("key", key)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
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
            if (!Prefs.reconcileSession(this@FocusService)) { stopSelf(); return }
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
            }
            // Wake exactly at the phase end for the break/finish notification,
            // otherwise at most every 15 seconds.
            handler.postDelayed(this, (end - now).coerceIn(250L, 15000L))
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
        handler.postDelayed(tick, 500)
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
                }
            }
            "routine" -> {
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
                if (Prefs.reconcileSession(c)) {
                    FocusService.start(c); Prefs.scheduleSessionEnd(c)
                }
            }
        }
    }
}
