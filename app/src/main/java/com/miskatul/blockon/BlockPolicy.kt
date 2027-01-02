package com.miskatul.blockon

/**
 * All blocking RULES in one place. No Android imports on purpose, so the
 * rules can be unit tested on any computer (see tests/PolicyTest.kt).
 * BlockerEngine gathers the facts, this file decides.
 */
object BlockPolicy {
    /** Home / Recents may stay this long during a strict lock. */
    const val HOME_GRACE_MS = 1000L
    /** A block page that never appears may not hold Home longer than
     *  this for a non-strict block (app limit, scoped routine). */
    const val SOFT_LATCH_MS = 3000L
    /** Same app still in front (Reels scan): wait this long for the page. */
    const val SAME_APP_LATCH_MS = 5000L

    enum class Surface { OWN, CALL, KEYBOARD, SHADE, SYSTEM_SAFE, LAUNCHER, RECENTS, ESCAPE, APP, UNKNOWN }

    data class State(
        val focus: Boolean = false,
        val sleep: Boolean = false,
        val task: Boolean = false,
        val namaz: Boolean = false,
        val allAppsRoutine: Boolean = false,
        /** Apps a running routine has explicitly selected. */
        val routineApps: Set<String> = emptySet(),
        /** Settings / uninstall screens are closed (any lock is live). */
        val guardSettings: Boolean = false,
    ) {
        val strict get() = focus || sleep || task || namaz || allAppsRoutine
        fun strictReason(): String = when {
            task -> "task"
            namaz -> "namaz"
            sleep -> "routine"
            focus -> "session"
            else -> "routine"
        }
    }

    /** Returns null to allow, otherwise the reason for the block page. */
    fun decide(
        s: State,
        pkg: String,
        surface: Surface,
        bagAllowed: Boolean = false,
        limitReason: String? = null,
        pause: Boolean = false,
        homeMs: Long = 0L,
    ): String? {
        when (surface) {
            Surface.OWN, Surface.CALL, Surface.KEYBOARD,
            Surface.SHADE, Surface.SYSTEM_SAFE -> return null
            Surface.LAUNCHER, Surface.RECENTS, Surface.UNKNOWN ->
                return if (s.strict && (s.sleep || homeMs >= HOME_GRACE_MS)) s.strictReason() else null
            Surface.ESCAPE -> if (s.guardSettings) return "escape"
            Surface.APP -> {}
        }
        if (s.task) return "task"
        if (s.namaz) return "namaz"
        if (s.sleep) return "routine"
        // A routine or limit that names this app wins over the Bag.
        if (pkg in s.routineApps) return "routine"
        if (limitReason != null) return limitReason
        if (bagAllowed) return null
        if (s.focus) return "session"
        if (s.allAppsRoutine) return "routine"
        return if (pause) "pause" else null
    }

    /** How long Home / Recents has been in front. */
    class HomeClock {
        private var since = 0L
        fun update(onHome: Boolean, now: Long): Long {
            if (!onHome) { since = 0L; return 0L }
            if (since == 0L) since = now
            return now - since
        }
    }

    /**
     * A block was decided but its page is not on screen yet. Should the
     * cover stay? [top] is what is in front now.
     */
    fun keepPending(
        pendingPkg: String, pendingStrict: Boolean, ageMs: Long, stillStrict: Boolean,
        pageResumed: Boolean, topPkg: String, top: Surface,
    ): Boolean = when {
        pageResumed -> false
        top == Surface.CALL -> false
        pendingStrict && !stillStrict -> false
        top == Surface.APP || top == Surface.ESCAPE ->
            topPkg == pendingPkg && ageMs < SAME_APP_LATCH_MS
        else -> pendingStrict || ageMs < SOFT_LATCH_MS
    }
}

/** One UsageStats event. [type]: 1 resumed, 2 paused, 23 stopped,
 *  16 screen off, 26 shutdown. */
data class UsageEv(val pkg: String, val cls: String, val type: Int, val at: Long)

/** Follows which activity is in front from a stream of usage events. */
class ForegroundTracker {
    var pkg = ""
        private set
    private var cls = ""
    fun add(e: UsageEv) {
        when (e.type) {
            1 -> { pkg = e.pkg; cls = e.cls }
            // Only the SAME activity leaving clears it: "B resumed, then
            // A stopped" inside one app must not lose the foreground.
            2, 23 -> if (e.pkg == pkg && e.cls == cls) { pkg = ""; cls = "" }
            16, 26 -> { pkg = ""; cls = "" }
        }
    }
}

/** Time one app has been in front between [from] and now. */
class UsageCounter(private val target: String, private val from: Long) {
    private val open = HashSet<String>()
    private var since = 0L
    private var total = 0L
    private var seen = false
    fun add(e: UsageEv) {
        if (e.type == 16 || e.type == 26) { close(e.at); return }
        if (e.pkg != target) return
        when (e.type) {
            1 -> { if (open.isEmpty()) since = e.at; open.add(e.cls) }
            2, 23 -> {
                if (open.remove(e.cls)) { if (open.isEmpty()) total += e.at - since }
                else if (!seen && e.type == 2) total += e.at - from // open since before midnight
            }
            else -> return
        }
        seen = true
    }
    private fun close(at: Long) {
        if (open.isNotEmpty()) { total += at - since; open.clear() }
    }
    val inFront get() = open.isNotEmpty()
    fun totalAt(now: Long): Long = total + if (inFront) now - since else 0L
}
