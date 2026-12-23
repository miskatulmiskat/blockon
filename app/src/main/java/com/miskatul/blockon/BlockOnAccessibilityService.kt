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
                if (foregroundPkg in browsers) checkWebsite()
                checkReels()
                checkLimitForeground()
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
                // Reels/Shorts rules still apply inside them.
                if (pkg in browsers) checkWebsite()
                if (pkg in reelsApps) checkReels()
                return
            }
            // Blocked app, launcher (Home) or Settings: back to lock screen.
            Prefs.recordBlocked(this, pkg)
            showBlock(limitPkg = null)
            return
        }

        // Always-on rules, even without a focus session.
        if (pkg in browsers) checkWebsite()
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

    private fun checkWebsite() {
        val now = System.currentTimeMillis()
        if (now - lastUrlCheckAt < 600) return
        lastUrlCheckAt = now
        if (!Prefs.websiteBlockOn(this)) return
        if (Prefs.websites(this).isEmpty()) return
        val host = readAddressBarHost() ?: return
        if (Prefs.isBlockedSite(this, host)) {
            Prefs.recordBlocked(this, foregroundPkg)
            showBlock(limitPkg = null, reason = if (Prefs.isBlocking(this)) null else "website")
        }
    }

    private fun readAddressBarHost(): String? {
        val root = try { rootInActiveWindow } catch (_: Exception) { null } ?: return null
        val queue = ArrayDeque<AccessibilityNodeInfo>()
        queue.add(root)
        var visited = 0
        val domainRegex = Regex("""(?:https?://)?(?:www\.)?([a-z0-9-]+(?:\.[a-z0-9-]+)+)(?:[/:?#].*)?""", RegexOption.IGNORE_CASE)
        while (queue.isNotEmpty() && visited < 300) {
            val node = queue.removeFirst()
            visited++
            val viewId = node.viewIdResourceName?.lowercase() ?: ""
            val isUrlBar = viewId.contains("url") || viewId.contains("address") ||
                viewId.contains("omnibox") || viewId.contains("location")
            if (isUrlBar) {
                val text = node.text?.toString()?.trim().orEmpty()
                if (text.isNotEmpty() && !text.contains(" ")) {
                    val m = domainRegex.matchEntire(text)
                    if (m != null) return m.groupValues[1].lowercase()
                }
            }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { queue.add(it) }
            }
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
}
