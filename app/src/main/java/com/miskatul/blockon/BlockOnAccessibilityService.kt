package com.miskatul.blockon

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class BlockOnAccessibilityService : AccessibilityService() {

    private var lastBlockAt = 0L
    private var lastUrlCheckAt = 0L
    private var lastLimitCheckAt = 0L
    private var lastReelsCheckAt = 0L
    private var foregroundPkg = ""
    private var lastCountedPkg = ""
    private var lastBagPkg = ""
    private var lastWindowClass = ""
    private var launcherPkg: String? = null
    private var lastWebsiteBlockPkg = ""
    private var lastWebsiteBlockHost = ""
    private var lastWebsiteBlockAt = 0L
    private val handler = Handler(Looper.getMainLooper())
    private var pendingLock: Runnable? = null

    private fun cancelPendingLock() {
        pendingLock?.let { handler.removeCallbacks(it) }
        pendingLock = null
    }

    /**
     * Back/Home out of a Bag app must not slam the lock screen instantly.
     * Give a short grace period; if a blocked app opens meanwhile it is
     * locked immediately by checkApp, otherwise the lock screen returns.
     */
    private fun scheduleLockAfterBagExit() {
        cancelPendingLock()
        val r = Runnable {
            pendingLock = null
            if (Prefs.isBlocking(this) &&
                foregroundPkg !in Prefs.bag(this) &&
                foregroundPkg !in Prefs.alwaysAllowed(this) &&
                !Apps.isTransientSystem(this, foregroundPkg)
            ) showBlock(limitPkg = null)
        }
        pendingLock = r
        handler.postDelayed(r, 2500)
    }

    private val browsers = setOf(
        "com.android.chrome", "org.mozilla.firefox", "org.mozilla.firefox_beta",
        "com.brave.browser", "com.microsoft.emmx", "com.opera.browser",
        "com.opera.mini.native", "com.sec.android.app.sbrowser",
        "com.duckduckgo.mobile.android", "com.vivaldi.browser",
        "org.torproject.torbrowser", "com.kiwibrowser.browser"
    )

    override fun onServiceConnected() {
        Prefs.markServiceAlive(this)
        Prefs.scheduleAlarms(this)
        FocusService.startIfNeeded(this)
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val pkg = event.packageName?.toString() ?: return
                if (pkg == packageName) { cancelPendingLock(); return }
                // Notifications, keyboard and transient system screens
                // (share/picker/permission) are NEVER blocked or paused,
                // and do not replace the Bag app behind them.
                if (Apps.isTransientSystem(this, pkg)) return
                if (pkg in Prefs.alwaysAllowed(this)) {
                    cancelPendingLock()
                    foregroundPkg = pkg
                    lastBagPkg = pkg
                    return
                }
                val prev = foregroundPkg
                val isNewForeground = pkg != foregroundPkg
                foregroundPkg = pkg
                lastWindowClass = event.className?.toString()?.lowercase() ?: ""
                if (pkg in Prefs.bag(this)) {
                    cancelPendingLock()
                    lastBagPkg = pkg
                } else if (Prefs.isBlocking(this) && Apps.isLauncher(this, pkg) &&
                    (prev == lastBagPkg || prev in Prefs.bag(this) || prev in Prefs.alwaysAllowed(this))
                ) {
                    // Back/Home leaving a Bag app: no instant lock.
                    scheduleLockAfterBagExit()
                    return
                }
                checkApp(pkg, isNewForeground)
                if (pkg in reelsApps) checkReels()
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                // Notification shade, keyboard/IME, permission/share/picker
                // and BlockOn itself are never scanned for websites.
                val eventPkg = event.packageName?.toString() ?: ""
                if (eventPkg != packageName &&
                    eventPkg !in Prefs.alwaysAllowed(this) &&
                    !Apps.isTransientSystem(this, eventPkg)
                ) {
                    checkWebsite()
                    checkReels()
                    checkLimitForeground()
                }
            }
        }
    }

    private fun checkApp(pkg: String, isNewForeground: Boolean = true) {
        // Calls / system UI always work.
        if (pkg in Prefs.alwaysAllowed(this)) return
        FocusService.handleEvents(this, Prefs.tick(this))

        if (Prefs.isBlocking(this)) {
            FocusService.startIfNeeded(this)
            if (pkg in Prefs.bag(this)) {
                // Bag apps are fully usable; only always-on website and
                // Reels/Shorts rules still apply inside them. Website
                // blocking applies in every Bag app, not just browsers
                // (in-app WebView / custom tab / popup included).
                checkWebsite()
                if (pkg in reelsApps) checkReels()
                return
            }
            // Blocked app, launcher (Home) or Settings: back to lock screen.
            Prefs.recordBlocked(this, pkg)
            showBlock(limitPkg = null)
            return
        }

        // Always-on rules, even without a focus session. Blocked websites
        // are blocked in every app (browser, in-app WebView, custom tab,
        // popup), so this runs before limits/pause for the same app.
        if (checkWebsite()) return
        if (pkg in reelsApps) checkReels()

        // Daily limit (outside sessions): blocked until midnight.
        if (Prefs.limitReached(this, pkg)) {
            Prefs.recordBlocked(this, pkg)
            showBlock(limitPkg = pkg)
            return
        }
        // Open-count limit: count each fresh foreground open.
        if (isNewForeground && pkg != lastCountedPkg) {
            if (Prefs.openLimitFor(this, pkg) > 0) {
                lastCountedPkg = pkg
                Prefs.recordOpen(this, pkg)
            } else {
                lastCountedPkg = ""
            }
        }
        if (Prefs.openLimitReached(this, pkg)) {
            Prefs.recordBlocked(this, pkg)
            showBlock(limitPkg = pkg)
            return
        }
        // 5-second pause before chosen apps open.
        if (Prefs.pauseOn(this) && pkg in Prefs.pauseApps(this) &&
            System.currentTimeMillis() > Prefs.pausePassedUntil(this, pkg)
        ) {
            showPause(pkg)
            return
        }
        checkLimitForeground()
    }

    /** Warn at ~5 minutes left of a daily limit, once per app per day. */
    private fun checkLimitForeground() {
        val pkg = foregroundPkg
        if (pkg.isEmpty() || pkg == packageName) return
        if (Prefs.limitFor(this, pkg) <= 0) return
        val now = System.currentTimeMillis()
        if (now - lastLimitCheckAt < 30_000) return
        lastLimitCheckAt = now
        if (Prefs.isBlocking(this)) return
        if (Prefs.limitReached(this, pkg)) {
            Prefs.recordBlocked(this, pkg)
            showBlock(limitPkg = pkg)
            return
        }
        val left = Prefs.limitLeftMin(this, pkg)
        if (left in 1..5 && !Prefs.notifiedToday(this, "limit5_$pkg")) {
            Prefs.markNotified(this, "limit5_$pkg")
            Notify.limitFiveLeft(this, Apps.label(this, pkg))
        }
    }


    private val reelsApps = setOf(
        "com.google.android.youtube", "com.instagram.android",
        "com.facebook.katana", "com.facebook.lite"
    )

    /**
     * Best-effort Reels/Shorts detection from view ids / labels.
     * Heuristic only: apps change their UI, so this cannot catch everything.
     */
    private fun checkReels() {
        if (!Prefs.reelsBlockOn(this)) return
        if (foregroundPkg !in reelsApps) return
        val now = System.currentTimeMillis()
        if (now - lastReelsCheckAt < 800) return
        lastReelsCheckAt = now
        val root = try { rootInActiveWindow } catch (_: Exception) { null } ?: return
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 250) {
            val node = queue.removeFirst()
            visited++
            val viewId = node.viewIdResourceName?.lowercase() ?: ""
            val text = (node.text?.toString() ?: "").trim()
            val desc = (node.contentDescription?.toString() ?: "").trim()
            val idHit = viewId.contains("shorts") || viewId.contains("reels") ||
                viewId.contains("clips_viewer") || viewId.contains("reel_viewer")
            val labelHit = (text.equals("Shorts", true) || text.equals("Reels", true) ||
                desc.equals("Shorts", true) || desc.equals("Reels", true)) &&
                (node.isSelected || node.isChecked)
            if (idHit || labelHit) {
                Prefs.recordBlocked(this, foregroundPkg)
                showBlock(limitPkg = null, reason = "reels")
                return
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }
    }

    private fun showPause(pkg: String) {
        val now = System.currentTimeMillis()
        if (now - lastBlockAt < 800) return
        lastBlockAt = now
        val intent = Intent(this, PauseActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            putExtra(PauseActivity.EXTRA_PKG, pkg)
        }
        try { startActivity(intent) } catch (_: Exception) { }
    }

    /**
     * Website blocking EVERYWHERE (best effort): browsers, in-app WebViews,
     * custom tabs and popups in any app (e.g. Messenger opening a
     * facebook.com link). Scans window text / contentDescription / viewId
     * for explicit domain/host strings from the user's blocked list only:
     * scheme and www. are stripped and the host or a subdomain must match
     * (m.facebook.com matches facebook.com; notfacebook.com and
     * facebook.com.evil.com do not). Plain words never match, and blocked
     * entries without a dot are ignored here.
     *
     * False-positive guards: a domain that is the whole text of a node
     * (address bar, in-app-browser header, link-preview host) or a full
     * URL counts anywhere; a domain merely mentioned inside longer text
     * (chat message, article) counts only with web context (browser app,
     * WebView/custom-tab node, or a web-like window class). Editable
     * fields are skipped except address bars, so typing a domain into a
     * chat/search box does not block. There is deliberately NO
     * app-to-domain mapping (Messenger/Facebook app != facebook.com):
     * that would block normal app use and every in-app link. A site whose
     * domain is never exposed in the accessibility tree cannot be caught.
     *
     * Never scanned: notification shade/systemui, calls/dialer and other
     * always-allowed packages, keyboard/IME and transient system screens,
     * the launcher, and BlockOn itself. During a block session only Bag
     * apps are scanned; non-Bag apps are already on the lock screen.
     * Returns true if the website block was shown.
     */
    private fun checkWebsite(): Boolean {
        val now = System.currentTimeMillis()
        if (now - lastUrlCheckAt < 600) return false
        if (!Prefs.websiteBlockOn(this)) return false
        val blocked = Prefs.websites(this).filter { it.contains('.') }
        if (blocked.isEmpty()) return false
        val fg = foregroundPkg
        if (fg.isEmpty() || fg == packageName) return false
        if (fg in Prefs.alwaysAllowed(this)) return false
        if (Apps.isTransientSystem(this, fg)) return false
        if (isLauncherPkg(fg)) return false
        if (Prefs.isBlocking(this) && fg !in Prefs.bag(this)) return false

        val root = try { rootInActiveWindow } catch (_: Exception) { null } ?: return false
        val rootPkg = root.packageName?.toString() ?: ""
        // Stale window of another app (or shade/keyboard/BlockOn on top):
        // wait for a content event from the real foreground window.
        if (rootPkg.isNotEmpty() && rootPkg != fg) return false
        lastUrlCheckAt = now

        var webContext = fg in browsers || isWebWindowClass(lastWindowClass)
        var strongHost: String? = null
        var weakHost: String? = null

        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        while (queue.isNotEmpty() && visited < 600) {
            val node = queue.removeFirst()
            visited++
            val viewId = node.viewIdResourceName?.lowercase() ?: ""
            val className = node.className?.toString()?.lowercase() ?: ""
            if (className.contains("webview") || className.contains("customtab") ||
                viewId.contains("webview") || viewId.contains("customtab") ||
                viewId.contains("in_app_browser") || viewId.contains("iab_")
            ) webContext = true

            val isUrlBar = viewId.contains("url") || viewId.contains("address") ||
                viewId.contains("omnibox") || viewId.contains("location")
            if (strongHost == null || weakHost == null) {
                // viewId literally containing a blocked host is a strong
                // web-content signal (normal ids like com.facebook.katana
                // never match a blocked domain).
                if (strongHost == null && viewId.isNotEmpty()) {
                    strongHost = matchBlockedHost(viewId, blocked)
                }
                if (!node.isEditable || isUrlBar) {
                    for (raw in listOf(node.text, node.contentDescription)) {
                        val text = raw?.toString()?.trim().orEmpty()
                        if (text.isEmpty()) continue
                        val capped = if (text.length > 2000) text.substring(0, 2000) else text
                        if (strongHost == null && (isUrlBar || isExactUrlOrHost(capped))) {
                            strongHost = matchBlockedHost(capped, blocked)
                        }
                        if (weakHost == null) {
                            weakHost = matchBlockedHost(capped, blocked)
                        }
                        if (strongHost != null && weakHost != null) break
                    }
                }
            }
            for (i in 0 until node.childCount) node.getChild(i)?.let { queue.add(it) }
        }

        val host = strongHost ?: if (webContext) weakHost else null
        if (host == null) return false
        // Let the user actually leave after "Go back": do not instantly
        // re-block the same site in the same app for a few seconds. If
        // they stay on it, the next content change re-blocks.
        if (fg == lastWebsiteBlockPkg && host == lastWebsiteBlockHost &&
            now - lastWebsiteBlockAt < 4000
        ) return false
        lastWebsiteBlockPkg = fg
        lastWebsiteBlockHost = host
        lastWebsiteBlockAt = now
        Prefs.recordBlocked(this, fg)
        showBlock(limitPkg = null, reason = "website")
        return true
    }

    private fun isLauncherPkg(pkg: String): Boolean {
        val cached = launcherPkg
        if (cached != null) return pkg == cached
        if (Apps.isLauncher(this, pkg)) {
            launcherPkg = pkg
            return true
        }
        return false
    }

    private fun isWebWindowClass(cls: String): Boolean =
        cls.contains("webview") || cls.contains("customtab") ||
            cls.contains("custom_tab") || cls.contains("browser") ||
            cls.contains("webactivity") || cls.contains("web_activity") ||
            cls.contains("inappbrowser") || cls.contains("in_app_browser")

    /** Whole node text is a single host or URL (no spaces), e.g. a header. */
    private fun isExactUrlOrHost(text: String): Boolean {
        if (text.contains(' ') || text.contains('\n')) return false
        return HOST_REGEX.matchEntire(text) != null
    }

    /**
     * First host in [text] matching a blocked domain (host itself or a
     * subdomain of it), normalized by stripping scheme/www. Candidates
     * must be explicit dotted hosts; emails (user@host) do not count.
     */
    private fun matchBlockedHost(
        text: String, blocked: List<String>
    ): String? {
        val lower = text.lowercase()
        // Cheap pre-filter: a blocked domain must appear as a substring.
        if (blocked.none { lower.contains(it) }) return null
        for (m in HOST_REGEX.findAll(lower)) {
            val host = m.groupValues[1]
            if (blocked.any { host == it || host.endsWith(".$it") }) return host
        }
        return null
    }

    private fun showBlock(limitPkg: String?, reason: String? = null) {
        val now = System.currentTimeMillis()
        if (now - lastBlockAt < 800) return
        lastBlockAt = now
        val intent = Intent(this, BlockActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            if (limitPkg != null) putExtra(BlockActivity.EXTRA_LIMIT_PKG, limitPkg)
            if (reason != null) putExtra(BlockActivity.EXTRA_REASON, reason)
        }
        try { startActivity(intent) } catch (_: Exception) { }
    }

    companion object {
        // Explicit dotted host, optional scheme/www/path. The lookbehind
        // rejects emails and partial hosts (xfacebook.com, a@facebook.com).
        private val HOST_REGEX = Regex(
            """(?<![a-z0-9@._-])(?:https?://)?(?:www\.)?([a-z0-9-]+(?:\.[a-z0-9-]+)+)(?:[/:?#][^\s]*)?"""
        )
    }
}
