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
    fun waterGoal(c: Context) = Prefs.getInt(c, "pinWaterGoal", 8).coerceIn(1, 30)
    fun waterIntervalMin(c: Context) = Prefs.getInt(c, "pinWaterIntervalMin", 120).coerceIn(15, 720)
    fun waterCount(c: Context): Int {
        val today = Prefs.dayKey(System.currentTimeMillis())
        return if (Prefs.getStr(c, "pinWaterDay") == today)
            Prefs.getInt(c, "pinWaterCount") else 0
    }
    fun addWater(c: Context) {
        Prefs.setStr(c, "pinWaterDay", Prefs.dayKey(System.currentTimeMillis()))
        Prefs.setInt(c, "pinWaterCount", (waterCount(c) + 1).coerceAtMost(99))
    }

    private fun weekKey(): String {
        val cal = Calendar.getInstance()
        val dow = cal.get(Calendar.DAY_OF_WEEK)
        cal.add(Calendar.DATE, -(if (dow == 1) 6 else dow - 2))
        return Prefs.dayKey(cal.timeInMillis)
    }
    fun showerKeysLeft(c: Context): Int =
        if (Prefs.getStr(c, "pinShowerKeyWeek") != weekKey()) 2
        else (2 - Prefs.getInt(c, "pinShowerKeyUsed")).coerceIn(0, 2)

    @Synchronized fun useShowerKey(c: Context): Boolean {
        val left = showerKeysLeft(c)
        if (left <= 0) return false
        Prefs.p(c).edit().putString("pinShowerKeyWeek", weekKey())
            .putInt("pinShowerKeyUsed", 2 - left + 1).commit()
        return true
    }

    private fun alarm(c: Context, code: Int, action: String, at: Long) {
        val am = c.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(c, code,
            Intent(c, PinnedReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        try {
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms())
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        } catch (_: Exception) {
            try { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
            catch (_: Exception) {}
        }
    }

    fun scheduleAll(c: Context) {
        if (showerOn(c)) {
            val cal = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, showerTimeMin(c) / 60)
                set(Calendar.MINUTE, showerTimeMin(c) % 60)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis())
                    add(Calendar.DATE, 1)
            }
            alarm(c, 9101, "com.miskatul.blockon.PIN_SHOWER", cal.timeInMillis)
        }
        if (waterOn(c))
            alarm(c, 9102, "com.miskatul.blockon.PIN_WATER",
                System.currentTimeMillis() + waterIntervalMin(c) * 60000L)
    }

    fun startShowerLock(c: Context) {
        val mins = showerLockMin(c)
        Prefs.setLong(c, "pinShowerUntilMs", System.currentTimeMillis() + mins * 60000L)
        // Whole-phone lock = existing strict session (Bag + calls only).
        if (!Prefs.sessionRunning(c))
            Prefs.startSession(c, mins, false, "", true, false)
        try {
            c.startActivity(Intent(c, ShowerLockActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        } catch (_: Exception) {}
        Notify.show(c, 9103, "Shower time", "Phone locked for ${fmtMin(mins)}", high = true)
        scheduleAll(c)
    }

    fun endShowerLock(c: Context, bypass: Boolean) {
        Prefs.setLong(c, "pinShowerUntilMs", 0)
        if (bypass && Prefs.sessionRunning(c)) Prefs.finishSession(c, false)
    }
}

class PinnedReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, intent: Intent?) {
        when (intent?.action) {
            "com.miskatul.blockon.PIN_SHOWER" ->
                if (Pinned.showerOn(c)) Pinned.startShowerLock(c)
            "com.miskatul.blockon.PIN_WATER" -> {
                if (Pinned.waterOn(c) &&
                    Pinned.waterCount(c) < Pinned.waterGoal(c))
                    Notify.show(c, 9104, "Drink water",
                        "${Pinned.waterCount(c)}/${Pinned.waterGoal(c)} today", high = true)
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
                    if (keysLeft > 0) GhostBtn(
                        "Emergency key · $keysLeft left this week",
                        Modifier.fillMaxWidth()) {
                        if (Pinned.useShowerKey(this@ShowerLockActivity)) {
                            Pinned.endShowerLock(this@ShowerLockActivity, true)
                            finish()
                        } else keysLeft = 0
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
    OnResumeEffect { tick++; Pinned.scheduleAll(ctx) }
    var setup by remember { mutableStateOf<String?>(null) }
    if (tick < 0) T("", 1)
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp),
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
                "${Pinned.waterCount(ctx)}/${Pinned.waterGoal(ctx)}" else "Water",
                13, Ocean.Text, true, Modifier.weight(1f))
            if (Pinned.waterOn(ctx)) T("+", 20, Ocean.Orange, true,
                Modifier.clickable { Pinned.addWater(ctx); tick++ }
                    .semantics { contentDescription = "Add water" }
                    .padding(horizontal = 8.dp))
        }
    }
    Spacer(Modifier.height(8.dp))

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
            T("Emergency keys · ${Pinned.showerKeysLeft(ctx)}/2 this week",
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
        var pickInterval by remember { mutableStateOf(false) }
        Sheet("Water", { setup = null }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                T("Reminder", 16, Ocean.Text, true, Modifier.weight(1f))
                Switch(checked = Pinned.waterOn(ctx), onCheckedChange = {
                    Prefs.setBool(ctx, "pinWaterOn", it)
                    Pinned.scheduleAll(ctx); tick++
                }, colors = SwitchDefaults.colors(
                    checkedThumbColor = Ocean.OnOrange,
                    checkedTrackColor = Ocean.Orange))
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                T("Today", 15, Ocean.Muted, false, Modifier.weight(1f))
                T("${Pinned.waterCount(ctx)}/${Pinned.waterGoal(ctx)}",
                    16, Ocean.Orange, true)
                Spacer(Modifier.width(12.dp))
                T("+", 24, Ocean.Orange, true,
                    Modifier.clickable { Pinned.addWater(ctx); tick++ }
                        .padding(horizontal = 10.dp))
            }
            Row(Modifier.fillMaxWidth().clickable { pickInterval = true }
                .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                T("Every", 15, Ocean.Muted, false, Modifier.weight(1f))
                T(fmtMin(Pinned.waterIntervalMin(ctx)), 16, Ocean.Orange, true)
            }
        }
        if (pickInterval) DurationPickerSheet("Water reminder",
            Pinned.waterIntervalMin(ctx), maxHours = 12,
            presetsMin = listOf(30, 60, 90, 120, 180), minMin = 15,
            onDismiss = { pickInterval = false }) {
            Prefs.setInt(ctx, "pinWaterIntervalMin", it)
            Prefs.setBool(ctx, "pinWaterOn", true)
            Pinned.scheduleAll(ctx); pickInterval = false; tick++
        }
    }
}
