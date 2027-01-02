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
 * Accessibility heartbeat + backup guard. If EMUI kills the accessibility
 * service, FocusService / the floating pill call [backupEnforce], which
 * runs the SAME BlockerEngine using Usage access instead of windows.
 */
object BlockerHeartbeat {
    @Volatile var at: Long = 0L
    /** Process start, for the accessibility-alive grace window. */
    val processStartAt: Long = System.currentTimeMillis()
    @Volatile var lastForeground: String = ""
    fun stale(): Boolean = System.currentTimeMillis() - at > 3000

    fun backupEnforce(c: Context, force: Boolean = false) {
        Prefs.trackRoutines(c)
        Reminder.active(c)?.let { Reminder.maybeShow(c, it) }
        // One owner: a live accessibility service does its own checks.
        if (BlockerEngine.service != null && !stale()) return
        BlockerEngine.evaluate(c)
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
 * Full-screen lock cover. From the accessibility service it is a
 * TYPE_ACCESSIBILITY_OVERLAY (needs no extra permission, sits above split,
 * floating and picture-in-picture windows). If that cannot attach, or the
 * service is dead, it falls back to "Display over other apps".
 * Only BlockerEngine decides when it is visible.
 */
object LockCover {
    private val handler = Handler(Looper.getMainLooper())
    private var view: TextView? = null
    private var owner: WindowManager? = null
    private var shownBounds: Rect? = null
    @Volatile private var overlayType = 0
    @Volatile private var accessibilityOverlayBroken = false

    fun state(): String {
        val tv = view ?: return "none"
        return "attached=${tv.isAttachedToWindow} type=$overlayType"
    }

    /** [bounds] null = whole screen, else only that floating window. */
    fun show(c: Context, bounds: Rect? = null) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { show(c, bounds) }; return
        }
        if (view != null) {
            if (shownBounds == bounds && owner != null) return
            hide(c)
        }
        val a11y = BlockerEngine.service
        val useA11y = a11y != null && !accessibilityOverlayBroken
        val ctx: Context = if (useA11y) a11y!! else c.applicationContext
        if (!useA11y && !Settings.canDrawOverlays(ctx)) return
        val type = if (useA11y) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
            else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val tv = TextView(ctx).apply {
            text = if (bounds == null) "BlockOn\n\nFocus mode on\nTap to return" else "BlockOn"
            gravity = Gravity.CENTER
            textSize = if (bounds == null) 24f else 14f
            setTextColor(Ocean.Text.toArgb())
            setBackgroundColor(Ocean.Bg.toArgb())
            setOnClickListener { BlockerEngine.retry(ctx) }
        }
        val lp = WindowManager.LayoutParams(
            bounds?.width() ?: WindowManager.LayoutParams.MATCH_PARENT,
            bounds?.height() ?: WindowManager.LayoutParams.MATCH_PARENT, type,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.OPAQUE)
        if (bounds != null) {
            lp.gravity = Gravity.TOP or Gravity.LEFT
            lp.x = bounds.left; lp.y = bounds.top
        }
        try {
            val wm = ctx.getSystemService(WindowManager::class.java) ?: return
            wm.addView(tv, lp)
            view = tv; owner = wm; overlayType = type
            shownBounds = bounds?.let { Rect(it) }
        } catch (e: Exception) {
            BlockerEngine.log(c, "COVER-FAILED type=$type ${e.javaClass.simpleName}")
            if (useA11y) { accessibilityOverlayBroken = true; show(c, bounds) }
            return
        }
        if (useA11y) handler.postDelayed({
            // Attach happens on a later frame; check it really happened.
            if (view === tv && !tv.isAttachedToWindow) {
                BlockerEngine.log(c, "COVER-NOT-ATTACHED, using app overlay")
                accessibilityOverlayBroken = true
                hide(c); show(c, bounds)
            }
        }, 600)
    }

    fun hide(c: Context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            handler.post { hide(c) }; return
        }
        val tv = view ?: return
        view = null; shownBounds = null
        try { owner?.removeViewImmediate(tv) } catch (_: Exception) {}
        owner = null
    }
}

class BlockOnAccessibilityService : AccessibilityService() {
    private val handler = Handler(Looper.getMainLooper())
    private var watchdogOn = false
    private var foreground = ""
    private var lastScanAt = 0L
    private var lastEvaluateAt = 0L
    private var blocked = false

    // Apps where a selected Shorts/Reels/Clips surface is meaningful.
    private val reelsApps = setOf(
        "com.google.android.youtube", "com.instagram.android", "com.facebook.katana",
        "com.facebook.lite", "com.zhiliaoapp.musically", "com.ss.android.ugc.trill",
        "com.snapchat.android", "com.pinterest"
    )

    override fun onServiceConnected() {
        super.onServiceConnected()
        BlockerEngine.service = this
        BlockerHeartbeat.at = System.currentTimeMillis()
        // A session may have expired (or a Pomodoro phase ended) while the
        // service / phone was off. Timestamps in prefs decide, not uptime.
        try {
            Prefs.pruneOldPrefs(this)
            Prefs.recoverPendingCredits(this)
            Prefs.trackRoutines(this)
            if (Prefs.reconcileSession(this)) FocusService.start(this)
            else FocusService.syncGuard(this)
            FloatingTimerService.sync(this)
            Prefs.scheduleRoutines(this)
            Pinned.scheduleAll(this)
            TaskScheduler.scheduleAll(this)
        } catch (_: Exception) {}
        watchdogOn = true
        handler.removeCallbacks(watchdog)
        handler.post(watchdog)
    }

    override fun onInterrupt() {}

    private fun shutDown() {
        watchdogOn = false
        handler.removeCallbacksAndMessages(null)
        LockCover.hide(this)
        if (BlockerEngine.service === this) BlockerEngine.service = null
        // Guard service takes over enforcement while we are gone.
        try { FocusService.syncGuard(this) } catch (_: Exception) {}
        warnAccessibilityOff()
    }

    override fun onDestroy() {
        if (BlockerEngine.service === this) shutDown()
        super.onDestroy()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        shutDown()
        return super.onUnbind(intent)
    }

    /** Accessibility switched off/killed: say so at once. */
    private fun warnAccessibilityOff() {
        try {
            if (Prefs.protectionActive(this) ||
                Prefs.limits(this).isNotEmpty() ||
                Prefs.routines(this).any { it.on } ||
                Prefs.getBool(this, "reelsBlock"))
                Notify.show(this, 48, "BlockOn protection is off",
                    "Accessibility is off. Turn BlockOn back on in Permissions.", high = true)
        } catch (_: Exception) {}
    }

    /** Timer check: catches missed events, limits running out and
     *  routines starting while the user stays inside one app. */
    private val watchdog = object : Runnable {
        override fun run() {
            if (!watchdogOn) return
            BlockerHeartbeat.at = System.currentTimeMillis()
            var delay = 1000L
            try { delay = tick() } catch (_: Exception) {}
            if (watchdogOn) handler.postDelayed(this, delay)
        }
    }

    private fun tick(): Long {
        val end = Prefs.sessionEnd(this)
        if (end in 1..System.currentTimeMillis()) Prefs.reconcileSession(this)
        Prefs.trackRoutines(this)
        Reminder.active(this)?.let { Reminder.maybeShow(this, it) }
        blocked = BlockerEngine.evaluate(this)
        try { SmartBreak.tick(this, foreground) } catch (_: Exception) {}
        if (Prefs.protectionActive(this) && !Settings.canDrawOverlays(this))
            warnOverlayPermissionOff()
        if (BlockerHeartbeat.guardNeeded(this)) FocusService.syncGuard(this)
        if (!blocked) maybeScan()
        return if (BlockerEngine.hasRules(this)) 350L else 1500L
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        BlockerHeartbeat.at = System.currentTimeMillis()
        if (event == null) return
        // Window-list events often carry no package: still re-check.
        val pkg = event.packageName?.toString().orEmpty()
        val cls = event.className?.toString() ?: ""
        val type = event.eventType
        val now = System.currentTimeMillis()

        // Uninstall / App info from the Home long-press menu.
        if (type == AccessibilityEvent.TYPE_VIEW_CLICKED && Apps.isLauncher(this, pkg) &&
            Prefs.protectionActive(this)) {
            val label = (event.text?.joinToString(" ").orEmpty() + " " +
                event.contentDescription?.toString().orEmpty()).lowercase()
            if (label.contains("uninstall") || label.contains("app info")) {
                performGlobalAction(GLOBAL_ACTION_BACK)
                BlockerEngine.blockEscape(this, pkg)
            }
            return
        }
        val windowChange = type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && pkg.isNotEmpty()
        if (windowChange && pkg != packageName && !Apps.isKeyboard(this, pkg)) {
            foreground = pkg
            BlockerHeartbeat.lastForeground = pkg
            BlockerEngine.lastEventCls = cls
            if (isEscapeClass(cls)) BlockerEngine.blockEscape(this, pkg)
        }
        if (windowChange || type == AccessibilityEvent.TYPE_WINDOWS_CHANGED ||
            now - lastEvaluateAt >= 250) {
            lastEvaluateAt = now
            blocked = BlockerEngine.evaluate(this)
        }
        if (blocked || pkg != foreground) return
        // Reels/Shorts screen class: scan at once.
        if (windowChange && pkg in reelsApps && Prefs.getBool(this, "reelsBlock")) {
            val cl = cls.lowercase()
            if (cl.contains("shorts") || cl.contains("reel") || cl.contains("clips")) {
                scanContent(pkg, reelsForce = true); return
            }
        }
        maybeScan()
    }

    private fun isEscapeClass(cls: String): Boolean {
        val c = cls.lowercase()
        return c.contains("uninstallactivity") || c.contains("appinfoactivity") ||
            c.contains("installedappdetails") || c.contains("accessibilitysettings") ||
            c.contains("manageoverlay") || c.contains("usageaccesssettings") ||
            c.contains("deviceadminadd")
    }

    /** Website / Reels / Adult content checks for the app in front. */
    private fun maybeScan() {
        val pkg = foreground
        if (pkg.isEmpty() || pkg == packageName || Prefs.ownForeground(this) ||
            Apps.isLauncher(this, pkg) || Apps.isSystemSafe(this, pkg)) return
        val now = System.currentTimeMillis()
        val interval = if (Apps.isBrowser(this, pkg) || pkg in reelsApps) 500L else 1000L
        if (now - lastScanAt >= interval) {
            lastScanAt = now
            scanContent(pkg)
        }
    }

    private fun sleepLocked(): Boolean = Prefs.sleepLocked(this)

    /** Overlay permission missing during a lock: warn once a day. */
    private fun warnOverlayPermissionOff() {
        val today = Prefs.dayKey(System.currentTimeMillis())
        if (Prefs.getStr(this, "overlayWarnDay") == today) return
        Prefs.setStr(this, "overlayWarnDay", today)
        Notify.show(this, 47, "Display over other apps is off",
            "BlockOn needs it for the lock cover. Turn it on in Permissions.")
    }

    private fun showBlock(reason: String, key: String) =
        BlockerEngine.blockContent(this, reason, key, foreground)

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
            Prefs.trackRoutines(this@FocusService)
            if (!Prefs.reconcileSession(this@FocusService)) {
                // No session: guard mode or stop.
                if (!BlockerHeartbeat.guardNeeded(this@FocusService)) {
                    LockCover.hide(this@FocusService)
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
