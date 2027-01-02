import com.miskatul.blockon.*
import com.miskatul.blockon.BlockPolicy.State
import com.miskatul.blockon.BlockPolicy.Surface

var passed = 0
var failed = 0
fun check(name: String, expected: Any?, actual: Any?) {
    if (expected == actual) passed++
    else { failed++; println("FAIL $name: expected=$expected actual=$actual") }
}
fun d(s: State, pkg: String, sf: Surface = Surface.APP, bag: Boolean = false,
      limit: String? = null, pause: Boolean = false, home: Long = 0) =
    BlockPolicy.decide(s, pkg, sf, bag, limit, pause, home)

fun main() {
    val yt = "com.google.android.youtube"
    val ig = "com.instagram.android"
    val idle = State()
    val focus = State(focus = true, guardSettings = true)
    val scoped = State(routineApps = setOf(ig), guardSettings = true)
    val allApps = State(allAppsRoutine = true, guardSettings = true)
    val sleep = State(sleep = true, guardSettings = true)
    val task = State(task = true, guardSettings = true)
    val namaz = State(namaz = true, guardSettings = true)

    check("idle app free", null, d(idle, yt))
    // Focus
    check("focus blocks YouTube", "session", d(focus, yt))
    check("focus allows Bag app opened from page", null, d(focus, yt, bag = true))
    check("focus Bag app from Home", "session", d(focus, yt, bag = false))
    check("focus Home under 1s", null, d(focus, "home", Surface.LAUNCHER, home = 999))
    check("focus Home 1s", "session", d(focus, "home", Surface.LAUNCHER, home = 1000))
    check("focus Recents 1s", "session", d(focus, "r", Surface.RECENTS, home = 1200))
    check("focus unknown app over 1s", "session", d(focus, "", Surface.UNKNOWN, home = 1500))
    check("focus call allowed", null, d(focus, "dialer", Surface.CALL))
    check("focus keyboard allowed", null, d(focus, "kb", Surface.KEYBOARD))
    check("focus shade allowed", null, d(focus, "ui", Surface.SHADE))
    check("focus BlockOn allowed", null, d(focus, "me", Surface.OWN))
    check("focus Settings closed", "escape", d(focus, "com.android.settings", Surface.ESCAPE))
    // Routine with selected apps
    check("routine blocks Instagram", "routine", d(scoped, ig))
    check("routine blocks Instagram even in Bag", "routine", d(scoped, ig, bag = true))
    check("routine leaves YouTube", null, d(scoped, yt))
    check("routine leaves Home", null, d(scoped, "home", Surface.LAUNCHER, home = 9000))
    check("routine closes Settings", "escape", d(scoped, "s", Surface.ESCAPE))
    // All-apps routine, sleep
    check("all-apps routine blocks", "routine", d(allApps, yt))
    check("all-apps routine Bag", null, d(allApps, yt, bag = true))
    check("sleep blocks Bag too", "routine", d(sleep, yt, bag = true))
    check("sleep blocks Home at once", "routine", d(sleep, "home", Surface.LAUNCHER, home = 0))
    // Task, namaz
    check("task blocks Bag", "task", d(task, yt, bag = true))
    check("namaz blocks Bag", "namaz", d(namaz, yt, bag = true))
    check("task allows call", null, d(task, "dialer", Surface.CALL))
    // App limit
    check("limit blocks", "limit", d(idle, yt, limit = "limit"))
    check("cycle blocks", "cycle", d(idle, yt, limit = "cycle"))
    check("limit wins over Bag", "limit", d(focus, yt, bag = true, limit = "limit"))
    check("limit alone leaves Settings", null, d(idle, "s", Surface.ESCAPE))
    check("limit on a store app works", "limit", d(idle, "com.android.vending", Surface.ESCAPE, limit = "limit"))
    check("pause", "pause", d(idle, yt, pause = true))

    val h = BlockPolicy.HomeClock()
    check("home clock start", 0L, h.update(true, 5000))
    check("home clock run", 1100L, h.update(true, 6100))
    check("home clock reset", 0L, h.update(false, 6200))
    check("home clock again", 0L, h.update(true, 9000))

    fun keep(strict: Boolean, age: Long, top: Surface, pkg: String = "x",
             resumed: Boolean = false, still: Boolean = strict) =
        BlockPolicy.keepPending(ig, strict, age, still, resumed, pkg, top)
    check("page up releases cover", false, keep(true, 100, Surface.OWN, resumed = true))
    check("strict keeps cover on Home", true, keep(true, 60000, Surface.LAUNCHER))
    check("soft releases Home after 3s", false, keep(false, 3000, Surface.LAUNCHER))
    check("soft holds Home before 3s", true, keep(false, 2000, Surface.LAUNCHER))
    check("call releases", false, keep(true, 100, Surface.CALL))
    check("lock over releases", false, keep(true, 100, Surface.LAUNCHER, still = false))
    check("same app waits for page", true, keep(false, 4000, Surface.APP, ig))
    check("other app releases", false, keep(false, 100, Surface.APP, yt))

    // Foreground tracking: B resumes before A stops (same app).
    val t = ForegroundTracker()
    t.add(UsageEv(ig, "A", 1, 1)); t.add(UsageEv(ig, "A", 2, 2))
    t.add(UsageEv(ig, "B", 1, 3)); t.add(UsageEv(ig, "A", 23, 4))
    check("keeps app after inner screen change", ig, t.pkg)
    t.add(UsageEv(ig, "B", 2, 5))
    check("cleared when app leaves", "", t.pkg)

    // Usage: still open right now must count.
    val u = UsageCounter(ig, 0)
    u.add(UsageEv(ig, "A", 1, 1000)); u.add(UsageEv(ig, "A", 2, 4000))
    u.add(UsageEv(ig, "B", 1, 4000)); u.add(UsageEv(ig, "A", 23, 4500))
    u.add(UsageEv(yt, "Y", 1, 5000))
    check("open app time counts live", 9000L, u.totalAt(10000))
    u.add(UsageEv(ig, "B", 2, 11000))
    check("closed total", 10000L, u.totalAt(99000))
    val v = UsageCounter(ig, 0)
    v.add(UsageEv(ig, "A", 2, 3000))
    check("open since midnight", 3000L, v.totalAt(8000))
    val w = UsageCounter(ig, 0)
    w.add(UsageEv(ig, "A", 1, 1000)); w.add(UsageEv("", "", 16, 2000))
    check("screen off stops the clock", 1000L, w.totalAt(90000))

    println("passed=$passed failed=$failed")
    if (failed > 0) kotlin.system.exitProcess(1)
}
