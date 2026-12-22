package com.miskatul.blockon

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class BlockOnAccessibilityService : AccessibilityService() {

    private var lastBlockAt = 0L
    private var lastUrlCheckAt = 0L
    private var foregroundPkg = ""

    private val browsers = setOf(
        "com.android.chrome", "org.mozilla.firefox", "org.mozilla.firefox_beta",
        "com.brave.browser", "com.microsoft.emmx", "com.opera.browser",
        "com.opera.mini.native", "com.sec.android.app.sbrowser",
        "com.duckduckgo.mobile.android", "com.vivaldi.browser",
        "org.torproject.torbrowser", "com.kiwibrowser.browser"
    )

    private val alwaysAllowed = setOf(
        "com.android.systemui",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller",
        "com.android.incallui",
        "com.google.android.dialer",
        "com.android.dialer",
        "com.samsung.android.dialer",
        "com.android.server.telecom"
    )

    override fun onServiceConnected() {
        Prefs.scheduleAlarms(this)
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val pkg = event.packageName?.toString() ?: return
                if (pkg == packageName) return
                foregroundPkg = pkg
                checkApp(pkg)
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                if (foregroundPkg in browsers) checkWebsite(foregroundPkg)
            }
        }
    }

    private fun isLauncher(pkg: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            val resolve = packageManager.resolveActivity(intent, 0)
            resolve?.activityInfo?.packageName == pkg
        } catch (_: Exception) { false }
    }

    private fun checkApp(pkg: String) {
        if (!Prefs.isBlocking(this)) return
        if (pkg in alwaysAllowed) return
        if (isLauncher(pkg)) return
        if (pkg in Prefs.bag(this)) {
            if (pkg in browsers) checkWebsite(pkg)
            return
        }
        showBlock()
    }

    private fun checkWebsite(browserPkg: String) {
        val now = System.currentTimeMillis()
        if (now - lastUrlCheckAt < 600) return
        lastUrlCheckAt = now
        if (!Prefs.isBlocking(this)) return
        if (Prefs.websites(this).isEmpty()) return
        val host = readAddressBarHost() ?: return
        if (Prefs.isBlockedSite(this, host)) showBlock()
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

    private fun showBlock() {
        val now = System.currentTimeMillis()
        if (now - lastBlockAt < 800) return
        lastBlockAt = now
        val intent = Intent(this, BlockActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        try { startActivity(intent) } catch (_: Exception) { }
    }
}
