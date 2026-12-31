package com.miskatul.blockon

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.LocalDrink
import androidx.compose.material.icons.filled.Shower
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.miskatul.blockon.ui.Ocean
import kotlinx.coroutines.delay
import java.util.Calendar

/**
 * Pinned Shower / Water reminders (user-enabled only, never seeded
 * tasks). Shown as two compact pills pinned at the top of the
 * Task section (not on Focus/home). Shower time starts a
 * strict session for the chosen lock duration (default 10 min) with
 * a full-screen countdown; 2 emergency keys per week bypass it.
 * Emergency calls are never blocked. Without the essential blocking
 * permissions the lock screen + notification still show (graceful).
 */
object Pinned {
    fun showerOn(c: Context) = Prefs.getBool(c, "pinShowerOn")
    fun showerTimeMin(c: Context) = Prefs.getInt(c, "pinShowerTimeMin", 18 * 60).coerceIn(0, 1439)
    fun showerLockMin(c: Context) = Prefs.getInt(c, "pinShowerLockMin", 10).coerceIn(1, 120)
    fun waterOn(c: Context) = Prefs.getBool(c, "pinWaterOn")
    /** Reminder interval chosen by user: 1/2/3/4 hours. */
    fun waterIntervalH(c: Context) =
        Prefs.getInt(c, "pinWaterIntervalH", 4).let { if (it in 1..4) it else 4 }
    fun waterIntervalMin(c: Context) = waterIntervalH(c) * 60
    fun setWaterIntervalH(c: Context, h: Int) {
        Prefs.setInt(c, "pinWaterIntervalH", h.coerceIn(1, 4))
        if (waterOn(c)) scheduleAll(c, resetWater = true)
    }
    /** Daily target in ml, user-selectable, default 2.5L. */
    fun waterTargetMl(c: Context) =
        Prefs.getInt(c, "pinWaterTargetMl", 2500).coerceIn(500, 5000)
    fun setWaterTargetMl(c: Context, ml: Int) =
        Prefs.setInt(c, "pinWaterTargetMl", ml.coerceIn(500, 5000))
    fun waterGoal(c: Context) = (waterTargetMl(c) + 249) / 250
    fun waterMlOn(c: Context, dayKey: String): Int = try {
        org.json.JSONObject(Prefs.getStr(c, "pinWaterMlJson", "{}"))
            .optInt(dayKey)
    } catch (_: Exception) { 0 }
    fun waterMlToday(c: Context) =
        waterMlOn(c, Prefs.dayKey(System.currentTimeMillis()))
    fun waterCount(c: Context) = waterMlToday(c) / 250
    fun fmtLiters(ml: Int): String =
        if (ml % 1000 == 0) "${ml / 1000}L"
        else "%.2fL".format(ml / 1000f).trimEnd('0').trimEnd('.')
    fun addWaterMl(c: Context, ml: Int) {
        val day = Prefs.dayKey(System.currentTimeMillis())
        val o = try { org.json.JSONObject(
            Prefs.getStr(c, "pinWaterMlJson", "{}")) }
            catch (_: Exception) { org.json.JSONObject() }
        o.put(day, (o.optInt(day) + ml).coerceAtMost(10000))
        // Keep last ~400 days only.
        val keys = o.keys().asSequence().sorted().toList()
        if (keys.size > 400) keys.dropLast(400).forEach { o.remove(it) }
        Prefs.setStr(c, "pinWaterMlJson", o.toString())
        Prefs.setStr(c, "pinWaterDay", day)
        Prefs.setInt(c, "pinWaterCount", waterCount(c))
        if (waterOn(c)) scheduleAll(c, resetWater = true)
    }
    fun addWater(c: Context) = addWaterMl(c, 250)

    private fun weekKey(): String {
        val cal = Calendar.getInstance()
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        cal.add(Calendar.DATE, -(if (dow == 1) 6 else dow - 2))
        return Prefs.dayKey(cal.timeInMillis)
    }
    fun showerKeysLeft(c: Context): Int = Prefs.unifiedKeysLeft(c)

    /** Why a key cannot be spent right now, or null when it can.
     *  A routine/Sleep lock (or a focus session the shower did not
     *  start) keeps blocking after the shower screen, so spending
     *  a key then would waste it: refuse without consuming. */
    fun showerKeyBlockReason(c: Context): String? = when {
        Prefs.sleepLocked(c) || Prefs.routineActiveNow(c) != null ->
            "Routine lock on · key not used"
        Prefs.sessionBlockingNow(c) && !Prefs.getBool(c, "pinShowerOwnSession") ->
            "Focus on · key not used"
        else -> null
    }

    @Synchronized fun useShowerKey(c: Context): Boolean {
        if (showerKeyBlockReason(c) != null) return false
        return Prefs.useUnifiedKey(c)
    }

    private fun pending(c: Context, code: Int, action: String) =
        PendingIntent.getBroadcast(c, code,
            Intent(c, PinnedReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    private fun alarm(c: Context, code: Int, action: String, at: Long) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val pi = pending(c, code, action)
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms())
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: Exception) {
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
            catch (_: Exception) {}
        }
    }

    private fun cancelAlarm(c: Context, code: Int, action: String) {
        try {
            c.getSystemService(AlarmManager::class.java)
                ?.cancel(pending(c, code, action))
        } catch (_: Exception) {}
    }

    /** Water quiet hours 23:00-07:00: defer to 07:00, never wake. */
    fun waterQuietDefer(atMs: Long): Long {
        val cal = Calendar.getInstance().apply { timeInMillis = atMs }
        val mins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        if (mins in 7 * 60 until 23 * 60) return atMs
        cal.set(Calendar.HOUR_OF_DAY, 7); cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0)
        if (cal.timeInMillis <= atMs) cal.add(Calendar.DATE, 1)
        return cal.timeInMillis
    }
    fun inWaterQuietHours(atMs: Long = System.currentTimeMillis()): Boolean {
        val cal = Calendar.getInstance().apply { timeInMillis = atMs }
        val mins = cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        return mins !in 7 * 60 until 23 * 60
    }

    /**
     * (Re)arm Shower + Water. Safe to call on every resume/boot/
     * timezone change/import: the water next time is persisted
     * ("pinWaterNextMs"), so re-arming preserves it instead of
     * restarting the interval (the old open-Task-tab reset bug).
     * [resetWater] only when the user just enabled/changed/drank.
     * Switched-off reminders are cancelled, not left armed.
     */
    fun scheduleAll(c: Context, resetWater: Boolean = false) {
        if (showerOn(c)) {
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, showerTimeMin(c) / 60)
                set(Calendar.MINUTE, showerTimeMin(c) % 60)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis())
                    add(Calendar.DATE, 1)
            }
            alarm(c, 9101, "com.miskatul.blockon.PIN_SHOWER", cal.timeInMillis)
        } else cancelAlarm(c, 9101, "com.miskatul.blockon.PIN_SHOWER")

        if (!waterOn(c)) {
            cancelAlarm(c, 9102, "com.miskatul.blockon.PIN_WATER")
            Prefs.setLong(c, "pinWaterNextMs", 0)
            return
        }
        val now = System.currentTimeMillis()
        var next = Prefs.getLong(c, "pinWaterNextMs")
        if (resetWater || next <= 0L) {
            next = now + waterIntervalMin(c) * 60000L
        } else if (next <= now) {
            // Missed while off/killed: one reminder soon if it was
            // due recently and outside quiet hours, else restart
            // the interval instead of firing stale alarms.
            next = if (now - next < waterIntervalMin(c) * 60000L &&
                !inWaterQuietHours(now)) now + 10000L
            else now + waterIntervalMin(c) * 60000L
        }
        next = waterQuietDefer(next)
        Prefs.setLong(c, "pinWaterNextMs", next)
        alarm(c, 9102, "com.miskatul.blockon.PIN_WATER", next)
    }

    fun startShowerLock(c: Context) {
        val now = System.currentTimeMillis()
        if (Prefs.getLong(c, "pinShowerUntilMs") > now) {
            // Already locking (duplicate alarm/boot): keep the
            // original countdown and session, just re-show.
            showShowerLock(c); scheduleAll(c); return
        }
        val mins = showerLockMin(c)
        // Whole-phone lock = existing strict session (Bag + calls
        // only). Remember whether WE started it: the emergency key
        // may finish only our own session, never a focus session
        // that was already running.
        val own = !Prefs.sessionRunning(c)
        Prefs.p(c).edit()
            .putLong("pinShowerUntilMs", now + mins * 60000L)
            .putBoolean("pinShowerOwnSession", own)
            .putLong("pinShowerSessionEndMs", 0).commit()
        if (own) {
            Prefs.startSession(c, mins, false, "", true, false)
            Prefs.setLong(c, "pinShowerSessionEndMs",
                Prefs.sessionEndStored(c))
        }
        showShowerLock(c)
        Notify.show(c, 9103, "Shower time", "Phone locked for ${fmtMin(mins)}", high = true)
        FocusService.start(c)
        scheduleAll(c)
    }

    fun showShowerLock(c: Context) {
        try {
            c.startActivity(Intent(c, ShowerLockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (_: Exception) {}
    }

    /** Boot / timezone / import: re-arm both alarms and bring a
     *  still-running shower lock back to the front. */
    fun onBoot(c: Context) {
        scheduleAll(c)
        if (Prefs.showerLockActive(c)) {
            FocusService.start(c)
            showShowerLock(c)
        } else if (Prefs.getLong(c, "pinShowerUntilMs") > 0) {
            endShowerLock(c, bypass = false) // expired while off
        }
    }

    fun endShowerLock(c: Context, bypass: Boolean) {
        val own = Prefs.getBool(c, "pinShowerOwnSession")
        val ownEnd = Prefs.getLong(c, "pinShowerSessionEndMs")
        Prefs.p(c).edit().putLong("pinShowerUntilMs", 0)
            .putBoolean("pinShowerOwnSession", false)
            .putLong("pinShowerSessionEndMs", 0).commit()
        // Bypass finishes only the session the shower itself
        // started (matched by its end timestamp): a focus session
        // started before, or after, is never killed by the key.
        if (bypass && own && Prefs.sessionRunning(c) &&
            kotlin.math.abs(Prefs.sessionEndStored(c) - ownEnd) <= 2000L)
            Prefs.finishSession(c, false)
    }
}

class PinnedReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent?) {
        when (intent?.action) {
            "com.miskatul.blockon.PIN_WATER_DRANK" -> {
                Pinned.addWaterMl(c, 250)
                try { c.getSystemService(android.app.NotificationManager::class.java)
                    ?.cancel(9104) } catch (_: Exception) {}
            }
            "com.miskatul.blockon.PIN_SHOWER" ->
                if (Pinned.showerOn(c)) Pinned.startShowerLock(c)
            "com.miskatul.blockon.PIN_WATER" -> {
                if (!Pinned.waterOn(c)) { Pinned.scheduleAll(c); return }
                if (Pinned.inWaterQuietHours()) {
                    // Old/timezone-shifted alarm in quiet hours:
                    // defer to 07:00, no notification.
                    Prefs.setLong(c, "pinWaterNextMs",
                        Pinned.waterQuietDefer(System.currentTimeMillis()))
                    Pinned.scheduleAll(c); return
                }
                Notify.showWater(c,
                    "${Pinned.fmtLiters(Pinned.waterMlToday(c))} of " +
                    "${Pinned.fmtLiters(Pinned.waterTargetMl(c))} today")
                // Advance from this firing, then re-arm (preserving
                // the stored next time scheduleAll just computed).
                Prefs.setLong(c, "pinWaterNextMs",
                    System.currentTimeMillis() +
                        Pinned.waterIntervalMin(c) * 60000L)
                Pinned.scheduleAll(c)
            }
        }
    }
}

class ShowerLockActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                var leftMs by remember {
                    mutableStateOf(Prefs.getLong(this, "pinShowerUntilMs") -
                        System.currentTimeMillis())
                }
                var keysLeft by remember { mutableStateOf(Pinned.showerKeysLeft(this)) }
                LaunchedEffect(Unit) {
                    while (true) {
                        leftMs = Prefs.getLong(this@ShowerLockActivity,
                            "pinShowerUntilMs") - System.currentTimeMillis()
                        if (leftMs <= 0) {
                            Pinned.endShowerLock(this@ShowerLockActivity, false)
                            finish(); break
                        }
                        delay(500)
                    }
                }
                BackHandler { /* held until the countdown ends */ }
                Column(Modifier.fillMaxSize().background(Ocean.Bg).padding(28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    Icon(Icons.Filled.Shower, null, tint = Ocean.Orange,
                        modifier = Modifier.size(64.dp))
                    Spacer(Modifier.height(16.dp))
                    T("Shower time", 28, Ocean.Text, true)
                    Spacer(Modifier.height(8.dp))
                    val s = (leftMs / 1000).coerceAtLeast(0)
                    T("%d:%02d".format(s / 60, s % 60), 44, Ocean.Orange, true)
                    Spacer(Modifier.height(28.dp))
                    GhostBtn("Emergency call", Modifier.fillMaxWidth()) {
                        try { startActivity(Intent(Intent.ACTION_DIAL)) }
                        catch (_: Exception) {}
                    }
                    Spacer(Modifier.height(10.dp))
                    var keyNote by remember { mutableStateOf("") }
                    if (keyNote.isNotEmpty()) {
                        T(keyNote, 13, Ocean.DeepOrange, true)
                        Spacer(Modifier.height(10.dp))
                    }
                    if (keysLeft > 0) GhostBtn(
                        "🔑 $keysLeft",
                        Modifier.fillMaxWidth()) {
                        val blocked = Pinned.showerKeyBlockReason(
                            this@ShowerLockActivity)
                        if (blocked != null) keyNote = blocked
                        else if (Pinned.useShowerKey(this@ShowerLockActivity)) {
                            Pinned.endShowerLock(this@ShowerLockActivity, true)
                            finish()
                        } else keysLeft = Pinned.showerKeysLeft(
                            this@ShowerLockActivity)
                    }
                }
            }
        }
    }
    override fun onResume() {
        super.onResume(); Prefs.setOwnForeground(this, true)
    }
    override fun onPause() {
        Prefs.setOwnForeground(this, false); super.onPause()
    }
}

/** Two compact pinned pills at the top of Task: Shower · Water. */
@Composable fun PinnedRow() {
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    OnResumeEffect { tick++; Pinned.scheduleAll(ctx); Prayer.scheduleAll(ctx) }
    var setup by remember { mutableStateOf<String?>(null) }
    if (tick < 0) T("", 1)
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
        PrayerPill()
        Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.weight(1f).heightIn(min = 44.dp)
            .clip(RoundedCornerShape(999.dp)).background(Ocean.Card)
            .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
            .clickable { setup = "shower" }
            .semantics { contentDescription = "Shower reminder" }
            .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Shower, null, tint = Ocean.Orange,
                modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            T(if (Pinned.showerOn(ctx)) fmtClockMin(Pinned.showerTimeMin(ctx))
              else "Shower", 13, Ocean.Text, true)
        }
        Row(Modifier.weight(1f).heightIn(min = 44.dp)
            .clip(RoundedCornerShape(999.dp)).background(Ocean.Card)
            .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
            .clickable { setup = "water" }
            .semantics { contentDescription = "Water reminder" }
            .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.LocalDrink, null, tint = Ocean.Orange,
                modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            T(if (Pinned.waterOn(ctx))
                "Water ${Pinned.waterCount(ctx)} of ${Pinned.waterGoal(ctx)}"
              else "Water", 13, Ocean.Text, true, Modifier.weight(1f))
            if (Pinned.waterOn(ctx)) T("+", 20, Ocean.Orange, true,
                Modifier.clickable { Pinned.addWater(ctx); tick++ }
                    .semantics { contentDescription = "Add water" }
                    .padding(horizontal = 8.dp))
        }
    }
    Spacer(Modifier.height(8.dp))

    }
    if (setup == "shower") {
        var pickTime by remember { mutableStateOf(false) }
        var pickLock by remember { mutableStateOf(false) }
        Sheet("Shower", { setup = null }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                T("Reminder", 16, Ocean.Text, true, Modifier.weight(1f))
                Switch(checked = Pinned.showerOn(ctx), onCheckedChange = {
                    Prefs.setBool(ctx, "pinShowerOn", it)
                    Pinned.scheduleAll(ctx); tick++
                }, colors = SwitchDefaults.colors(
                    checkedThumbColor = Ocean.OnOrange,
                    checkedTrackColor = Ocean.Orange))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth().clickable { pickTime = true }
                .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                T("Time", 15, Ocean.Muted, false, Modifier.weight(1f))
                T(fmtClockMin(Pinned.showerTimeMin(ctx)), 16, Ocean.Orange, true)
            }
            Row(Modifier.fillMaxWidth().clickable { pickLock = true }
                .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                T("Phone lock", 15, Ocean.Muted, false, Modifier.weight(1f))
                T(fmtMin(Pinned.showerLockMin(ctx)), 16, Ocean.Orange, true)
            }
            T("🔑 ${Pinned.showerKeysLeft(ctx)}",
                13, Ocean.Muted)
        }
        if (pickTime) ClockTimePickerSheet("Shower time",
            Pinned.showerTimeMin(ctx), { pickTime = false }) {
            Prefs.setInt(ctx, "pinShowerTimeMin", it)
            Prefs.setBool(ctx, "pinShowerOn", true)
            Pinned.scheduleAll(ctx); pickTime = false; tick++
        }
        if (pickLock) DurationPickerSheet("Phone lock",
            Pinned.showerLockMin(ctx), maxHours = 2,
            presetsMin = listOf(5, 10, 15, 20, 30),
            onDismiss = { pickLock = false }) {
            Prefs.setInt(ctx, "pinShowerLockMin", it)
            pickLock = false; tick++
        }
    }
    if (setup == "water") {
        Sheet("Water", { setup = null }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                T("Reminder", 16, Ocean.Text, true, Modifier.weight(1f))
                Switch(checked = Pinned.waterOn(ctx), onCheckedChange = {
                    Prefs.setBool(ctx, "pinWaterOn", it)
                    Pinned.scheduleAll(ctx, resetWater = it); tick++
                }, colors = SwitchDefaults.colors(
                    checkedThumbColor = Ocean.OnOrange,
                    checkedTrackColor = Ocean.Orange))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                T("Today", 15, Ocean.Muted, false, Modifier.weight(1f))
                T("${Pinned.waterCount(ctx)} of ${Pinned.waterGoal(ctx)}",
                    16, Ocean.Orange, true)
                Spacer(Modifier.width(12.dp))
                T("+", 24, Ocean.Orange, true,
                    Modifier.clickable { Pinned.addWater(ctx); tick++ }
                        .padding(horizontal = 10.dp))
            }
            Row(Modifier.fillMaxWidth()
                .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                T("Every", 15, Ocean.Muted, false, Modifier.weight(1f))
                T("4 hours", 16, Ocean.Orange, true)
            }
        }
    }
}
