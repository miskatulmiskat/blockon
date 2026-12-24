package com.miskatul.blockon

import android.accessibilityservice.AccessibilityService
import android.app.Service
import android.content.*
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.*
import android.telecom.TelecomManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.core.app.ServiceCompat
import java.util.Calendar

object CallGuard {
    private val callApps = setOf("com.android.incallui", "com.android.server.telecom", "com.android.phone")
    fun inCall(c: Context): Boolean {
        val mode = c.getSystemService(AudioManager::class.java)?.mode ?: return false
        return mode == AudioManager.MODE_RINGTONE || mode == AudioManager.MODE_IN_CALL
    }
    fun isCallScreen(c: Context, pkg: String): Boolean =
        pkg in callApps || pkg == try { c.getSystemService(TelecomManager::class.java)?.defaultDialerPackage } catch (_: Exception) { null }
}

class BlockOnAccessibilityService : AccessibilityService() {
    private var foreground = ""
    private var lastBlockAt = 0L; private var lastBlockKey = ""
    private var lastPausePkg = ""; private var lastPauseAt = 0L
    private val reelsApps = setOf("com.google.android.youtube", "com.instagram.android", "com.facebook.katana", "com.facebook.lite", "com.zhiliaoapp.musically")

    override fun onServiceConnected() { super.onServiceConnected() }
    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (CallGuard.inCall(this) || CallGuard.isCallScreen(this, pkg)) return
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            if (pkg != foreground) { foreground = pkg; onForeground(pkg) }
        }
        // content checks for reels/websites (throttled in showBlock)
        if (pkg == foreground && !Apps.isSystemSafe(this, pkg)) {
            if (Prefs.getBool(this, "reelsBlock") && pkg in reelsApps) checkReels()
            if (Prefs.getBool(this, "websiteBlock", true) && Prefs.websites(this).isNotEmpty()) checkWebsite(pkg)
        }
    }

    private fun onForeground(pkg: String) {
        if (Apps.isSystemSafe(this, pkg)) return
        val bag = Prefs.bag(this)
        val session = Prefs.sessionActive(this)
        val routine = Prefs.routineActiveNow(this)
        // count opens for limits
        Prefs.countOpen(this, pkg)
        when {
            session && pkg !in bag -> showBlock("session", pkg)
            routine != null && (routine.apps.isEmpty() || pkg in routine.apps) && pkg !in bag -> showBlock("routine", pkg)
            else -> {
                val limit = Prefs.limits(this)[pkg]
                val openLimit = Prefs.openLimits(this)[pkg]
                if (limit != null && Apps.usageTodayMs(this, pkg) >= limit * 60000L) showBlock("limit", pkg)
                else if (openLimit != null && Prefs.opensToday(this, pkg) > openLimit) showBlock("limit", pkg)
                else if (Prefs.getBool(this, "pauseOn") && pkg in Prefs.getSet(this, "pauseApps")) {
                    val now = System.currentTimeMillis()
                    val cooldownUntil = Prefs.getLong(this, "pauseCooldown_$pkg")
                    if (now > cooldownUntil && !(pkg == lastPausePkg && now - lastPauseAt < 15000)) {
                        lastPausePkg = pkg; lastPauseAt = now
                        startActivity(Intent(this, PauseActivity::class.java).putExtra("pkg", pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                }
            }
        }
    }

    private fun checkReels() {
        val root = rootInActiveWindow ?: return
        var hit = false
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || hit || depth > 12) return
            val id = (n.viewIdResourceName ?: "").lowercase()
            val text = (n.text?.toString() ?: ""); val desc = (n.contentDescription?.toString() ?: "")
            if (id.contains("shorts") || id.contains("reels") || id.contains("clips") ||
                (text.equals("Shorts", true) || text.equals("Reels", true) || desc.equals("Shorts", true) || desc.equals("Reels", true)) && n.isSelected) hit = true
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        try { walk(root, 0) } catch (_: Exception) {}
        if (hit) showBlock("reels", foreground)
    }

    private fun checkWebsite(pkg: String) {
        val root = rootInActiveWindow ?: return
        var found: String? = null
        fun walk(n: AccessibilityNodeInfo?, depth: Int) {
            if (n == null || found != null || depth > 14) return
            val id = (n.viewIdResourceName ?: "").lowercase()
            val isAddress = id.contains("url") || id.contains("address") || id.contains("omnibox") || id.contains("location")
            val texts = listOfNotNull(n.text?.toString(), n.contentDescription?.toString())
            for (t in texts) {
                if (n.isEditable && !isAddress) continue
                val m = Regex("""(?:https?://)?(?:www\.)?([a-z0-9-]+\.[a-z]{2,})(?:/[^\s]*)?""", RegexOption.IGNORE_CASE).find(t.lowercase())
                if (m != null) {
                    val host = m.groupValues[1]
                    // in browsers only address bar counts; in other apps a visible link host counts
                    if (Prefs.siteBlocked(this, host)) { found = host; return }
                }
            }
            for (i in 0 until n.childCount) walk(n.getChild(i), depth + 1)
        }
        try { walk(root, 0) } catch (_: Exception) {}
        if (found != null) showBlock("website", found!!)
    }

    private fun showBlock(reason: String, key: String) {
        val now = System.currentTimeMillis()
        val k = "$reason:$key"
        if (k == lastBlockKey && now - lastBlockAt < 4000) return
        lastBlockKey = k; lastBlockAt = now
        startActivity(Intent(this, BlockActivity::class.java)
            .putExtra("reason", reason).putExtra("key", key)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
    }
}

class FocusService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            val end = Prefs.sessionEnd(this@FocusService)
            if (end <= 0) { stopSelf(); return }
            if (end <= System.currentTimeMillis() && !Prefs.getBool(this@FocusService, "sessionPaused")) {
                // Pomodoro break handling
                if (Prefs.getBool(this@FocusService, "sessionPomodoro")) {
                    val cycle = Prefs.getInt(this@FocusService, "pomoCycle", 1)
                    val cycles = Prefs.getInt(this@FocusService, "pomoCycles", 4)
                    val isBreak = Prefs.getBool(this@FocusService, "pomoBreak")
                    if (!isBreak && cycle < cycles) {
                        val longEvery = Prefs.getInt(this@FocusService, "pomoLongEvery", 4)
                        val breakMin = if (cycle % longEvery == 0) Prefs.getInt(this@FocusService, "pomoLong", 15) else Prefs.getInt(this@FocusService, "pomoShort", 5)
                        // record focus part, then break (apps open if allowed)
                        val start = Prefs.getLong(this@FocusService, "sessionStartMs")
                        if (Prefs.getBool(this@FocusService, "sessionStudy")) {
                            Prefs.addDaily(this@FocusService, start, end, true)
                            val sub = Prefs.getStr(this@FocusService, "sessionSubject")
                            if (sub.isNotBlank()) Prefs.addSubjectMinutes(this@FocusService, sub, ((end - start) / 60000).toInt())
                        } else Prefs.addDaily(this@FocusService, start, end, false)
                        Prefs.p(this@FocusService).edit().putBoolean("pomoBreak", true)
                            .putLong("sessionStartMs", System.currentTimeMillis())
                            .putLong("sessionEndMs", System.currentTimeMillis() + breakMin * 60000L).apply()
                        Notify.show(this@FocusService, 43, "Break time", "$breakMin min break. Cycle $cycle of $cycles done.")
                        handler.postDelayed(this, 1000); return
                    }
                    if (isBreak) {
                        val focusMin = Prefs.getInt(this@FocusService, "pomoFocus", 25)
                        Prefs.p(this@FocusService).edit().putBoolean("pomoBreak", false)
                            .putInt("pomoCycle", cycle + 1)
                            .putLong("sessionStartMs", System.currentTimeMillis())
                            .putLong("sessionEndMs", System.currentTimeMillis() + focusMin * 60000L).apply()
                        Notify.show(this@FocusService, 44, "Back to focus", "Cycle ${cycle + 1} started.")
                        handler.postDelayed(this, 1000); return
                    }
                }
                Prefs.finishSession(this@FocusService, true); stopSelf(); return
            }
            val left = ((end - System.currentTimeMillis()) / 60000).toInt() + 1
            val label = if (Prefs.getBool(this@FocusService, "pomoBreak")) "Break · $left min left" else "$left min left · ends ${clock(end)}"
            try {
                val nm = getSystemService(android.app.NotificationManager::class.java)
                nm?.notify(7, Notify.sessionNotification(this@FocusService, label))
            } catch (_: Exception) {}
            handler.postDelayed(this, 30000)
        }
    }
    override fun onBind(intent: Intent?) = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val end = Prefs.sessionEnd(this)
        val left = if (end > 0) ((end - System.currentTimeMillis()) / 60000).toInt() + 1 else 0
        try {
            if (Build.VERSION.SDK_INT >= 34) ServiceCompat.startForeground(this, 7, Notify.sessionNotification(this, "$left min left"), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(7, Notify.sessionNotification(this, "$left min left"))
        } catch (_: Exception) {}
        handler.removeCallbacks(tick); handler.postDelayed(tick, 1000)
        return START_STICKY
    }
    override fun onDestroy() { handler.removeCallbacks(tick); super.onDestroy() }
    companion object {
        fun start(c: Context) { try { c.startForegroundService(Intent(c, FocusService::class.java)) } catch (_: Exception) {} }
        fun stop(c: Context) { try { c.stopService(Intent(c, FocusService::class.java)) } catch (_: Exception) {} }
    }
}

class BlockOnReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent?) {
        when (intent?.action) {
            "session_end" -> {
                if (Prefs.sessionEnd(c) in 1..System.currentTimeMillis() && !Prefs.getBool(c, "sessionPaused")) {
                    if (!Prefs.getBool(c, "sessionPomodoro")) Prefs.finishSession(c, true) else FocusService.start(c)
                }
            }
            "routine" -> {
                if (Prefs.getBool(c, "remindRoutine", true)) {
                    val r = Prefs.routineActiveNow(c)
                    Notify.show(c, 50, if (r != null) "Routine started" else "Routine ended", r?.name ?: "Your routine time is over.")
                }
                Prefs.scheduleRoutines(c)
            }
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> {
                Prefs.scheduleRoutines(c)
                if (Prefs.sessionRunning(c)) { FocusService.start(c); Prefs.scheduleSessionEnd(c) }
            }
        }
    }
}
