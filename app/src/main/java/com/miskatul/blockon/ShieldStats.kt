package com.miskatul.blockon

import android.app.DatePickerDialog
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.core.content.FileProvider
import com.miskatul.blockon.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

// ---------- Compact shared bits (Shield + Stats) ----------

@Composable private fun CompactCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null,
                                  content: @Composable ColumnScope.() -> Unit) {
    var m = modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Ocean.Card)
        .border(1.dp, Ocean.Border, RoundedCornerShape(24.dp))
    if (onClick != null) m = m.clickable { onClick() }
    Column(m.padding(horizontal = 18.dp, vertical = 16.dp), content = content)
}

@Composable private fun SectionTitle(text: String,
                                      icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
                                      trailing: String = "") {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (icon != null) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp))
                .background(Ocean.Orange.copy(alpha = .14f))
                .border(1.dp, Ocean.Border, RoundedCornerShape(11.dp)),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Ocean.Orange, modifier = Modifier.size(19.dp))
            }
            Spacer(Modifier.width(10.dp))
        }
        T(text, 19, Ocean.Text, true, Modifier.weight(1f))
        if (trailing.isNotBlank()) Box(Modifier.clip(RoundedCornerShape(999.dp))
            .background(Ocean.Card).border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp)) {
            T(trailing, 12, Ocean.Orange, true)
        }
    }
}

/** Rounded search / text field. */
@Composable private fun RoundedField(label: String, value: String, modifier: Modifier = Modifier.fillMaxWidth(),
                                   numeric: Boolean = false, enabled: Boolean = true, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        enabled = enabled,
        value = if (numeric) value.filter { it.isDigit() } else value,
        onValueChange = { onChange(if (numeric) it.filter { ch -> ch.isDigit() } else it) },
        label = { Text(label, fontFamily = SpaceGrotesk) },
        singleLine = true,
        shape = RoundedCornerShape(18.dp),
        keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text,
            imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Ocean.Text, unfocusedTextColor = Ocean.Text,
            focusedBorderColor = Ocean.Orange, unfocusedBorderColor = Ocean.Border,
            focusedLabelColor = Ocean.Orange, unfocusedLabelColor = Ocean.Muted,
            focusedContainerColor = Ocean.Bg, unfocusedContainerColor = Ocean.Bg,
            disabledTextColor = Ocean.Muted, disabledBorderColor = Ocean.Border,
            disabledLabelColor = Ocean.Muted, disabledContainerColor = Ocean.Bg),
        modifier = modifier)
}

/** Big hour+minute value row: tap opens the large wheel sheet.
 *  Unlimited (0–99h); no small typed boxes. */
@Composable private fun BigTimeRow(label: String, valueMin: Int, locked: Boolean,
                                 onChange: (Int) -> Unit) {
    val ctx = LocalContext.current
    var open by remember(label) { mutableStateOf(false) }
    var draft by remember(label, valueMin) { mutableStateOf(valueMin) }
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        T(label, 15, Ocean.Text, true, Modifier.weight(1f))
        Box(Modifier.clip(RoundedCornerShape(999.dp)).background(Ocean.Bg)
            .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
            .clickable {
                if (locked) toast(ctx, "Locked while routine / focus is running")
                else { draft = valueMin; open = true }
            }.padding(horizontal = 18.dp, vertical = 10.dp)) {
            T(fmtMin(valueMin), 16, Ocean.Orange, true)
        }
    }
    if (open) Sheet(label, { open = false }) {
        DurationPicker(draft.coerceIn(0, 5940), 99) { draft = it.coerceIn(0, 5940) }
        Spacer(Modifier.height(12.dp))
        PrimaryBtn("Save", Modifier.fillMaxWidth()) {
            if (draft < 1) toast(ctx, "Pick at least 1 minute")
            else { onChange(draft); open = false }
        }
    }
}

/** Cycle rows joined to their own section (Apps / Reels), unlimited. */
@Composable private fun CycleRows(useMin: Int, pauseMin: Int, locked: Boolean,
                                onUse: (Int) -> Unit, onPause: (Int) -> Unit) {
    Spacer(Modifier.height(6.dp))
    Box(Modifier.fillMaxWidth().height(1.dp).background(Ocean.Border))
    BigTimeRow("Use", useMin, locked, onUse)
    Box(Modifier.fillMaxWidth().height(1.dp).background(Ocean.Border.copy(alpha = .6f)))
    BigTimeRow("Pause", pauseMin, locked, onPause)
}

@Composable fun EmptyState(text: String) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
        .background(Ocean.Card).border(1.dp, Ocean.Border, RoundedCornerShape(18.dp))
        .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(Ocean.Muted.copy(alpha = .5f)))
        Spacer(Modifier.width(10.dp))
        T(text, 14, Ocean.Muted, modifier = Modifier.weight(1f))
    }
}

// ---------- Scroll time (routine) / duration (Study manual) ----------

/** Compact time button: shows the time, tap opens the picker dialog
 *  (hour + minute wheels + AM/PM, so ANY custom time is possible).
 *  Value is minutes from midnight. Used by the routine editor and
 *  task coaching/reminder times — no huge inline wheels any more. */
@Composable fun WaveTimeRow(label: String, mins: Int, onChange: (Int) -> Unit) {
    var open by remember(label) { mutableStateOf(false) }
    var draft by remember(label) { mutableStateOf(mins) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ocean.Bg)
        .border(1.dp, Ocean.Border, RoundedCornerShape(18.dp))
        .clickable { draft = mins; open = true }
        .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            T(label, 12, Ocean.Muted, true)
            T(fmtClockMin(mins), 18, Ocean.Orange, true)
        }
        Icon(Icons.Filled.ExpandMore, "Pick $label time", tint = Ocean.Orange,
            modifier = Modifier.size(22.dp))
    }
    if (open) {
        val h24 = (draft / 60).coerceIn(0, 23); val minute = draft % 60
        val pm = h24 >= 12; val h12 = if (h24 % 12 == 0) 12 else h24 % 12
        fun emit(h: Int, m: Int, isPm: Boolean) {
            draft = ((h % 12) + if (isPm) 12 else 0) * 60 + m
        }
        Sheet("$label time", { open = false }) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                T(fmtClockMin(draft), 22, Ocean.Text, true, Modifier.weight(1f))
                Row(Modifier.clip(RoundedCornerShape(999.dp)).background(Ocean.Bg)
                    .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))) {
                    listOf("AM", "PM").forEach { ap ->
                        val sel = (ap == "PM") == pm
                        Box(Modifier.clip(RoundedCornerShape(999.dp))
                            .background(if (sel) Ocean.Orange else Ocean.Black.copy(alpha = 0f))
                            .clickable { emit(h12, minute, ap == "PM") }
                            .heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center) {
                            T(ap, 13, if (sel) Ocean.OnOrange else Ocean.Muted, sel)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically) {
                val hourValues = remember { (1..12).map { it.toString().padStart(2, '0') } }
                val minuteValues = remember { (0..59).map { it.toString().padStart(2, '0') } }
                WheelPicker(hourValues, h12 - 1,
                    { emit(it + 1, minute, pm) }, Modifier.width(112.dp).height(176.dp))
                Box(Modifier.width(24.dp).height(176.dp), contentAlignment = Alignment.Center) {
                    T(":", 30, Ocean.Muted, true)
                }
                WheelPicker(minuteValues, minute,
                    { emit(h12, it, pm) }, Modifier.width(112.dp).height(176.dp))
            }
            Spacer(Modifier.height(12.dp))
            PrimaryBtn("Done", Modifier.fillMaxWidth()) { onChange(draft); open = false }
        }
    }
}

/** " · 1h 20m today" for picker rows; empty when unused/unknown. */
fun usageTodayLabel(usageMs: Long): String =
    if (usageMs >= 60000L) " · ${fmtMin((usageMs / 60000).toInt())} today" else ""

/** Routine length in minutes; overnight routines (end before start) wrap past midnight. */
fun routineDurationMin(r: Routine): Int =
    if (r.endMin > r.startMin) r.endMin - r.startMin else r.endMin + 1440 - r.startMin

/** Duration wheels: hours + minutes. Value is total minutes. */
@Composable fun DurationPicker(totalMin: Int, maxHours: Int, onChange: (Int) -> Unit) {
    DurationWheel(hours = (totalMin / 60).coerceIn(0, maxHours), minutes = totalMin % 60,
        maxHours = maxHours, onChange = { h, m -> onChange(h * 60 + m) },
        modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    // Always a concrete value (0 min, never "none").
    T("Selected: ${fmtMin(totalMin)}", 13, Ocean.Orange, true)
}

// ---------- Shield ----------

@Composable fun ShieldTab(refresh: Int, onPage: (String) -> Unit, bump: () -> Unit) {
    val ctx = LocalContext.current
    var showAddLimit by remember { mutableStateOf(false) }
    var editLimit by remember { mutableStateOf<String?>(null) }
    var showRoutine by remember { mutableStateOf<Routine?>(null) }
    var newRoutine by remember { mutableStateOf(false) }
    var resumeTick by remember { mutableStateOf(0) }
    OnResumeEffect { resumeTick++ } // permissions/lock never stale on return
    val rk = refresh * 100000 + resumeTick
    var websites by remember(rk) { mutableStateOf(Prefs.websites(ctx)) }
    var newSite by remember { mutableStateOf("") }
    var limits by remember(rk) { mutableStateOf(Prefs.limits(ctx)) }
    var routines by remember(rk) { mutableStateOf(Prefs.routines(ctx)) }
    // pkg, time limit, open-count limit (so Undo restores both, delete clears both)
    var deletedLimit by remember { mutableStateOf<Triple<String, Int, Int?>?>(null) }
    var websiteBlock by remember(rk) { mutableStateOf(Prefs.getBool(ctx, "websiteBlock", true)) }
    var reelsBlock by remember(rk) { mutableStateOf(Prefs.getBool(ctx, "reelsBlock")) }
    var pauseOn by remember(rk) { mutableStateOf(Prefs.getBool(ctx, "pauseOn")) }
    var pauseExpanded by remember { mutableStateOf(false) } // app list collapsed by default
    var moreOpen by remember { mutableStateOf(false) } // Websites/Reels/Pause live under "More"
    var pauseApps by remember(rk) { mutableStateOf(Prefs.getSet(ctx, "pauseApps")) }
    val activeRoutineId = remember(routines, rk) { Prefs.routineActiveNow(ctx)?.id }
    // While a routine / focus / study session is running, Shield
    // cannot be edited or deleted out from under it.
    val shieldLocked = activeRoutineId != null || Prefs.sessionBlockingNow(ctx)
    var appCycleOn by remember(rk) { mutableStateOf(Prefs.appCycleOn(ctx)) }
    var appUse by remember(rk) { mutableStateOf(Prefs.appCycleUseMin(ctx)) }
    var appPause by remember(rk) { mutableStateOf(Prefs.appCyclePauseMin(ctx)) }
    var reelsCycleOn by remember(rk) { mutableStateOf(Prefs.reelsCycleOn(ctx)) }
    var reelsUse by remember(rk) { mutableStateOf(Prefs.reelsCycleUseMin(ctx)) }
    var reelsPause by remember(rk) { mutableStateOf(Prefs.reelsCyclePauseMin(ctx)) }
    var reelsCap by remember(rk) { mutableStateOf(Prefs.reelsCycleCapMin(ctx)) }
    var waitTick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); waitTick++ } }
    // Turning a blocker OFF needs a 5-minute wait (not Routine).
    fun guardedOff(key: String, label: String, turnOff: () -> Unit) {
        if (Prefs.requestTurnOff(ctx, key)) turnOff()
        else toast(ctx, "Wait ${((Prefs.offWaitLeftMs(ctx, key) + 59999) / 60000)} min to turn off $label")
    }
    @Composable fun WaitNote(key: String) {
        val left = remember(waitTick, key) { Prefs.offWaitLeftMs(ctx, key) }
        if (left > 0) T("Turning off in ${left / 60000}:${(left / 1000 % 60).toString().padStart(2, '0')}",
            12, Ocean.DeepOrange, true)
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Header("Shield", onPage)
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Blocking silently dies without these: warn loudly here.
            val missingPerms = listOf(
                "Accessibility" to Perms.accessibility(ctx),
                "Usage access" to Perms.usage(ctx),
                "Display over other apps" to Perms.overlay(ctx)
            ).filter { !it.second }.map { it.first }
            if (missingPerms.isNotEmpty()) CompactCard {
                T("Blocking is off", 14, Ocean.DeepOrange, true)
                T(missingPerms.joinToString(" · "), 12, Ocean.Muted)
                Spacer(Modifier.height(8.dp))
                SmallBtn("Fix in Settings", Ocean.Orange) { onPage("Settings") }
            }
            ShieldHealthCard(rk)
            SmartSuggestionCard(rk) { _, _ -> limits = Prefs.limits(ctx); bump() }
            // 1) Routines first
            SectionTitle("Routines", Icons.Filled.Schedule,
                if (routines.isEmpty()) "" else "${routines.count { it.on }} on")
            if (routines.isEmpty()) EmptyState("No routines yet")
            routines.forEach { r ->
                val activeNow = activeRoutineId == r.id
                CompactCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Shield, null, tint = if (r.on) Ocean.Orange else Ocean.Muted,
                            modifier = Modifier.size(30.dp))
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            T(r.name, 15, Ocean.Text, true)
                            T("${fmtClockMin(r.startMin)} – ${fmtClockMin(r.endMin)} · " +
                                fmtMin(routineDurationMin(r)) +
                                (if (isSleepRoutineUi(ctx, r)) " · Sleep" else "") +
                                if (activeNow) " · Active now" else "",
                                12, if (activeNow) Ocean.Orange else Ocean.Muted)
                        }
                        OceanSwitch(r.on) { v ->
                            if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                            else {
                                routines = routines.map { if (it.id == r.id) it.copy(on = v) else it }.toMutableList()
                                Prefs.setRoutines(ctx, routines)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Spacer(Modifier.weight(1f))
                        SmallBtn("Edit", Ocean.Orange) {
                            if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                            else showRoutine = r
                        }
                        SmallBtn("Delete", Ocean.Danger) {
                            if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                            else {
                                routines = routines.filter { it.id != r.id }.toMutableList(); Prefs.setRoutines(ctx, routines)
                                Prefs.setSet(ctx, "sleepRoutineIds",
                                    Prefs.getSet(ctx, "sleepRoutineIds") - r.id.toString())
                                Prefs.setSet(ctx, "nonSleepRoutineIds",
                                    Prefs.getSet(ctx, "nonSleepRoutineIds") - r.id.toString())
                            }
                        }
                    }
                }
            }
            PrimaryBtn("+ Add routine", Modifier.fillMaxWidth(), enabled = !shieldLocked) {
                if (!shieldLocked) newRoutine = true
            }

            // 2) App limits, with its cycle joined here (no separate
            // Cycle section): Use typed /30, Pause typed /10, each
            // app's own limit (default 1h) = fully off for the day.
            SectionTitle("App limits", Icons.Filled.Apps, if (limits.isEmpty()) "" else "${limits.size}")
            CompactCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T("Cycle · Apps", 17, Ocean.Text, true)
                    }
                    OceanSwitch(appCycleOn) { v ->
                        if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                        else if (v) { Prefs.cancelTurnOff(ctx, "appCycle"); appCycleOn = true; Prefs.setBool(ctx, "appCycleOn", true) }
                        else guardedOff("appCycle", "Cycle · Apps") { appCycleOn = false; Prefs.setBool(ctx, "appCycleOn", false) }
                    }
                }
                WaitNote("appCycle")
                if (appCycleOn) CycleRows(appUse, appPause, shieldLocked,
                    onUse = { appUse = it; Prefs.setInt(ctx, "appCycleUseMin", it) },
                    onPause = { appPause = it; Prefs.setInt(ctx, "appCyclePauseMin", it) })
            }
            if (limits.isEmpty()) EmptyState("No limits yet")
            limits.forEach { (pkg, limitMin) ->
                val usageMs = Apps.usageTodayMs(ctx, pkg) // -1 = Usage access off
                val usedMin = if (usageMs < 0) 0 else (usageMs / 60000).toInt()
                val frac = if (limitMin > 0) (usedMin.toFloat() / limitMin).coerceIn(0f, 1f) else 0f
                val openLimit = Prefs.openLimits(ctx)[pkg]
                CompactCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AppIcon(pkg, 44); Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            T(Apps.label(ctx, pkg), 15, Ocean.Text, true)
                            T(if (usageMs < 0) "Usage access is off · Opens ${Prefs.opensToday(ctx, pkg)}"
                              else "Used ${fmtMin(usedMin)} of ${fmtMin(limitMin)} · Opens ${Prefs.opensToday(ctx, pkg)}" +
                                (openLimit?.let { "/$it" } ?: ""), 12, Ocean.Muted)
                        }
                        T("${(frac * 100).toInt()}%", 14, if (frac >= 1f) Ocean.DeepOrange else Ocean.Orange, true)
                    }
                    Spacer(Modifier.height(8.dp))
                    Box(Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(99.dp)).background(Ocean.Bg)) {
                        Box(Modifier.fillMaxWidth(frac).fillMaxHeight().clip(RoundedCornerShape(99.dp))
                            .background(if (frac >= 1f) SolidColor(Ocean.DeepOrange)
                                        else SolidColor(Ocean.Orange)))
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Spacer(Modifier.weight(1f))
                        SmallBtn("Edit", Ocean.Orange) {
                            if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                            else editLimit = pkg
                        }
                        SmallBtn("Delete", Ocean.Danger) {
                            if (shieldLocked) { toast(ctx, "Locked while routine / focus is running"); return@SmallBtn }
                            if (!Prefs.requestTurnOff(ctx, "limit:$pkg")) {
                                toast(ctx, "Wait ${((Prefs.offWaitLeftMs(ctx, "limit:$pkg") + 59999) / 60000)} min to delete this limit")
                                return@SmallBtn
                            }
                            deletedLimit = Triple(pkg, limitMin, openLimit)
                            limits = limits.toMutableMap().apply { remove(pkg) }; Prefs.setLimits(ctx, limits)
                            val om = Prefs.openLimits(ctx); om.remove(pkg); Prefs.setOpenLimits(ctx, om)
                        }
                    }
                }
            }
            if (deletedLimit != null) CompactCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("Limit deleted", 13, Ocean.Muted, modifier = Modifier.weight(1f))
                    SmallBtn("Undo", Ocean.Orange) {
                        if (shieldLocked) { toast(ctx, "Locked while routine / focus is running"); return@SmallBtn }
                        val d = deletedLimit!!
                        limits = limits.toMutableMap().apply { put(d.first, d.second) }
                        Prefs.setLimits(ctx, limits)
                        if (d.third != null) {
                            val om = Prefs.openLimits(ctx); om[d.first] = d.third!!; Prefs.setOpenLimits(ctx, om)
                        }
                        deletedLimit = null
                    }
                }
            }
            GhostBtn("+ Add app limit", Modifier.fillMaxWidth()) {
                if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                else showAddLimit = true
            }
            // 3) More: Websites / Reels / 10-second pause, collapsed
            // by default so Routines + App limits stay prominent.
            // Everything inside stays fully functional.
            CompactCard(onClick = { moreOpen = !moreOpen }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T("More", 17, Ocean.Text, true)
                        T("Websites ${if (websiteBlock) "On" else "Off"} · " +
                            "Reels ${if (reelsBlock) "On" else "Off"} · " +
                            "Pause ${if (pauseOn) "On" else "Off"}", 12, Ocean.Muted)
                    }
                    Icon(if (moreOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        if (moreOpen) "Hide more" else "Show more",
                        tint = Ocean.Orange, modifier = Modifier.size(26.dp))
                }
            }
            if (moreOpen) {
            SectionTitle("Websites", Icons.Filled.Language, if (websites.isEmpty()) "" else "${websites.size}")
            CompactCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("Block websites", 17, modifier = Modifier.weight(1f))
                    OceanSwitch(websiteBlock) {
                        if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                        else if (it) { Prefs.cancelTurnOff(ctx, "website"); websiteBlock = true; Prefs.setBool(ctx, "websiteBlock", true) }
                        else guardedOff("website", "Websites") { websiteBlock = false; Prefs.setBool(ctx, "websiteBlock", false) }
                    }
                }
                WaitNote("website")
                if (websites.isEmpty()) T("No websites yet", 12, Ocean.Muted)
                websites.forEach { site ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.Language, null, tint = Ocean.Orange, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        T(site, 14, modifier = Modifier.weight(1f))
                        SmallBtn("Delete", Ocean.Danger) {
                            if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                            else guardedOff("site:$site", site) { websites = websites - site; Prefs.setSet(ctx, "websites", websites) }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoundedField("example.com", newSite, Modifier.weight(1f), enabled = !shieldLocked) { newSite = it }
                    SmallBtn("Add", Ocean.Orange) {
                        if (shieldLocked) { toast(ctx, "Locked while routine / focus is running"); return@SmallBtn }
                        val s = Prefs.normalizeSite(newSite)
                        if (!s.contains(".") || s.contains(" ")) toast(ctx, "Enter a valid website like facebook.com")
                        else { websites = (websites + s).distinct().sorted(); Prefs.setSet(ctx, "websites", websites); newSite = "" }
                    }
                }
            }

            // 4) Reels / Shorts
            SectionTitle("Reels / Shorts", Icons.Filled.PlayCircle, if (reelsBlock) "On" else "Off")
            CompactCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T("Block Reels / Shorts", 17, Ocean.Text, true)
                    }
                    OceanSwitch(reelsBlock) {
                        if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                        else if (it) { Prefs.cancelTurnOff(ctx, "reels"); reelsBlock = true; Prefs.setBool(ctx, "reelsBlock", true) }
                        else guardedOff("reels", "Reels / Shorts") { reelsBlock = false; Prefs.setBool(ctx, "reelsBlock", false) }
                    }
                }
                WaitNote("reels")
                if (reelsBlock) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(false to "Always block", true to "Cycle").forEach { (cycle, label) ->
                            val sel = reelsCycleOn == cycle
                            Box(Modifier.weight(1f).clip(RoundedCornerShape(99.dp))
                                .background(if (sel) Ocean.Orange else Ocean.Bg)
                                .border(1.dp, if (sel) Ocean.Orange else Ocean.Border, RoundedCornerShape(99.dp))
                                .clickable {
                                    if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                                    else if (!cycle) {
                                        Prefs.cancelTurnOff(ctx, "reelsCycle")
                                        reelsCycleOn = false; Prefs.setBool(ctx, "reelsCycleOn", false)
                                    } else if (!reelsCycleOn) {
                                        // Always block -> Cycle is a mode switch,
                                        // not turning protection off: instant,
                                        // no 5-minute wait.
                                        Prefs.cancelTurnOff(ctx, "reelsCycle")
                                        reelsCycleOn = true; Prefs.setBool(ctx, "reelsCycleOn", true)
                                    }
                                }.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                                T(label, 14, if (sel) Ocean.OnOrange else Ocean.Muted, true)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    if (reelsCycleOn) CycleRows(reelsUse, reelsPause, shieldLocked,
                        onUse = { reelsUse = it; Prefs.setInt(ctx, "reelsCycleUseMin", it) },
                        onPause = { reelsPause = it; Prefs.setInt(ctx, "reelsCyclePauseMin", it) })
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Ocean.Border.copy(alpha = .6f)))
                    BigTimeRow("Daily limit", reelsCap, shieldLocked) {
                        reelsCap = it.coerceAtLeast(1)
                        Prefs.setInt(ctx, "reelsCycleCapMin", reelsCap)
                    }
                }
            }

            // 5) 10-second pause (app list collapsed by default, tap to expand)
            SectionTitle("10-second pause", Icons.Filled.Timer, if (pauseOn) "On" else "Off")
            CompactCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("10-second pause", 17, modifier = Modifier.weight(1f))
                    OceanSwitch(pauseOn) {
                        if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                        else { pauseOn = it; Prefs.setBool(ctx, "pauseOn", it) }
                    }
                }
                if (pauseOn) {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .clickable { pauseExpanded = !pauseExpanded }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        T("Apps · ${pauseApps.size} selected", 13, Ocean.Orange, true, Modifier.weight(1f))
                        Icon(if (pauseExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            if (pauseExpanded) "Collapse" else "Expand", tint = Ocean.Orange,
                            modifier = Modifier.size(22.dp))
                    }
                    if (pauseExpanded) PauseAppsEditor(pauseApps, shieldLocked) { pauseApps = it }
                }
            }
            } // end More
            Spacer(Modifier.height(16.dp))
        }
    }
    if (showAddLimit) LimitSheet(null) { showAddLimit = false; limits = Prefs.limits(ctx); bump() }
    if (editLimit != null) LimitSheet(editLimit) { editLimit = null; limits = Prefs.limits(ctx); bump() }
    if (newRoutine) RoutineSheet(null, routines) { newRoutine = false; routines = Prefs.routines(ctx); bump() }
    if (showRoutine != null) RoutineSheet(showRoutine, routines) { showRoutine = null; routines = Prefs.routines(ctx); bump() }
}

fun fmtClockMin(mins: Int): String {
    val h24 = mins / 60; val m = mins % 60
    val ampm = if (h24 < 12) "AM" else "PM"; val h = if (h24 % 12 == 0) 12 else h24 % 12
    return String.format(Locale.US, "%d:%02d %s", h, m, ampm)
}
fun dayName(dow: Int) = listOf("", "Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat")[dow.coerceIn(1, 7)]

@Composable fun PauseAppsEditor(selected: Set<String>, locked: Boolean = false, onChange: (MutableSet<String>) -> Unit) {
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    // Most-used today first, so the apps worth pausing are on top.
    val apps = remember { Apps.byUsageToday(ctx, Apps.launchable(ctx)) }
    RoundedField("Search pause apps", query) { query = it }
    Spacer(Modifier.height(6.dp))
    val debounced = rememberDebounced(query)
    val shown = remember(debounced, apps) {
        apps.filter { it.first.label.contains(debounced, true) }.take(12)
    }
    shown.forEach { (app, usageMs) ->
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(app.pkg, 30); Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                T(app.label, 14)
                val u = usageTodayLabel(usageMs)
                if (u.isNotEmpty()) T(u.removePrefix(" · "), 12, Ocean.Orange, true)
            }
            OceanSwitch(app.pkg in selected) { v ->
                if (locked) { toast(ctx, "Locked while routine / focus is running"); return@OceanSwitch }
                val next = if (v) (selected + app.pkg).toMutableSet() else (selected - app.pkg).toMutableSet()
                Prefs.setSet(ctx, "pauseApps", next); onChange(next)
            }
        }
    }
}

@Composable fun LimitSheet(existingPkg: String?, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var pkg by remember { mutableStateOf(existingPkg) }
    var minutes by remember { mutableStateOf(existingPkg?.let { Prefs.limits(ctx)[it] } ?: 60) }
    var opens by remember { mutableStateOf(existingPkg?.let { Prefs.openLimits(ctx)[it]?.toString() } ?: "") }
    var query by remember { mutableStateOf("") }
    var customOpen by remember { mutableStateOf(false) }
    // Open-count is secondary: hidden unless already set on this limit.
    var moreOpen by remember { mutableStateOf(opens.isNotBlank()) }
    // Most-used today first, so the apps worth limiting are on top.
    val apps = remember { Apps.byUsageToday(ctx, Apps.launchable(ctx)) }
    Sheet(if (existingPkg == null) "Add app limit" else "Edit limit", onDone) {
        if (pkg == null) {
            RoundedField("Search apps", query) { query = it }; Spacer(Modifier.height(8.dp))
            val debounced = rememberDebounced(query)
            val shown = remember(debounced, apps) {
                apps.filter { it.first.label.contains(debounced, true) }.take(20)
            }
            shown.forEach { (app, usageMs) ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ocean.Bg)
                    .clickable { pkg = app.pkg }.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(app.pkg, 32); Spacer(Modifier.width(10.dp))
                    T(app.label, 14, modifier = Modifier.weight(1f))
                    val u = usageTodayLabel(usageMs)
                    if (u.isNotEmpty()) T(u.removePrefix(" · "), 12, Ocean.Orange, true)
                }
                Spacer(Modifier.height(6.dp))
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(pkg!!, 38); Spacer(Modifier.width(10.dp))
                T(Apps.label(ctx, pkg!!), 17, Ocean.Text, true, Modifier.weight(1f))
                if (existingPkg == null) SmallBtn("Change", Ocean.Orange) { pkg = null }
            }
            Spacer(Modifier.height(14.dp))
            T("Daily limit", 14, Ocean.Text, true)
            Spacer(Modifier.height(8.dp))
            // Presets + Custom (wheel dialog, any hour/minute).
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30 to "30m", 60 to "1h", 120 to "2h").forEach { (m, label) ->
                    val sel = minutes == m
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                        .background(if (sel) Ocean.Orange else Ocean.Bg)
                        .border(1.dp, if (sel) Ocean.Orange else Ocean.Border, RoundedCornerShape(999.dp))
                        .clickable { minutes = m }
                        .padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                        T(label, 14, if (sel) Ocean.OnOrange else Ocean.Muted, true)
                    }
                }
                val customSel = minutes !in listOf(30, 60, 120)
                Box(Modifier.weight(1.4f).clip(RoundedCornerShape(999.dp))
                    .background(if (customSel) Ocean.Orange else Ocean.Bg)
                    .border(1.dp, if (customSel) Ocean.Orange else Ocean.Border, RoundedCornerShape(999.dp))
                    .clickable { customOpen = true }
                    .padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    T(if (customSel) fmtMin(minutes) else "Custom", 14,
                        if (customSel) Ocean.OnOrange else Ocean.Muted, true)
                }
            }
            if (customOpen) {
                var draft by remember { mutableStateOf(minutes) }
                Sheet("Custom limit", { customOpen = false }) {
                    DurationPicker(draft.coerceIn(0, 5940), 99) { draft = it.coerceIn(0, 5940) }
                    Spacer(Modifier.height(12.dp))
                    PrimaryBtn("Done", Modifier.fillMaxWidth()) {
                        if (draft < 5) toast(ctx, "Pick at least 5 min")
                        else { minutes = draft; customOpen = false }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .clickable { moreOpen = !moreOpen }.padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                T("More options", 14, Ocean.Orange, true, Modifier.weight(1f))
                Icon(if (moreOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                    if (moreOpen) "Hide more options" else "Show more options",
                    tint = Ocean.Orange, modifier = Modifier.size(22.dp))
            }
            if (moreOpen) {
                RoundedField("Open-count limit (optional)", opens, numeric = true) { raw ->
                    val n = raw.take(4).toIntOrNull()
                    opens = when { n == null -> ""; n > 999 -> "999"; else -> n.toString() }
                }
                Spacer(Modifier.height(4.dp))
                T("Opens today: ${Prefs.opensToday(ctx, pkg!!)}", 12, Ocean.Muted)
            }
            Spacer(Modifier.height(12.dp))
            PrimaryBtn("Save limit", Modifier.fillMaxWidth()) {
                if (lockRunning(ctx)) toast(ctx, "Locked while routine / focus is running")
                else if (minutes < 5) toast(ctx, "Pick a limit of at least 5 min")
                else {
                    val m = Prefs.limits(ctx); m[pkg!!] = minutes; Prefs.setLimits(ctx, m)
                    val om = Prefs.openLimits(ctx)
                    val o = opens.toIntOrNull(); if (o != null && o > 0) om[pkg!!] = o else om.remove(pkg!!)
                    Prefs.setOpenLimits(ctx, om); onDone()
                }
            }
        }
    }
}

/**
 * Routine editor: name, Start/End scroll-wheel time rows,
 * total length, days, Save.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun RoutineSheet(existing: Routine?, all: List<Routine>, onDone: () -> Unit) {
    val ctx = LocalContext.current
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var start by remember { mutableStateOf(existing?.startMin ?: 21 * 60) }
    var end by remember { mutableStateOf(existing?.endMin ?: 23 * 60) }
    var days by remember { mutableStateOf(existing?.days ?: setOf(2, 3, 4, 5, 6)) }
    // Sleep is an explicit toggle now, not guessed from the name.
    // Stored per routine id in "sleepRoutineIds"; a legacy routine
    // whose name says sleep/night starts switched on.
    var sleep by remember {
        mutableStateOf(existing != null && isSleepRoutineUi(ctx, existing))
    }
    var confirmOverlap by remember { mutableStateOf(false) }
    LaunchedEffect(start, end, days) { confirmOverlap = false }
    val totalMin = if (end > start) end - start else end + 1440 - start
    val overlapping = all.filter { other ->
        other.id != existing?.id && other.on &&
            other.days.intersect(days).isNotEmpty() &&
            rangesOverlap(start, end, other.startMin, other.endMin)
    }
    ModalBottomSheet(onDismissRequest = onDone, containerColor = Ocean.Card,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().imePadding().navigationBarsPadding()
            .padding(horizontal = 20.dp).padding(bottom = 24.dp)
            .verticalScroll(rememberScrollState())) {
            T(if (existing == null) "New routine" else "Edit routine", 20, Ocean.Text, true)
            Spacer(Modifier.height(12.dp))
            RoundedField("Routine name", name) { name = it }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Study", "Sleep", "Coaching").forEach { chip ->
                    val sel = name.trim().equals(chip, ignoreCase = true)
                    Box(Modifier.clip(RoundedCornerShape(999.dp))
                        .background(if (sel) Ocean.Orange else Ocean.Bg)
                        .border(1.dp, if (sel) Ocean.Orange else Ocean.Border, RoundedCornerShape(999.dp))
                        .clickable {
                            name = chip
                            if (chip == "Sleep") sleep = true
                            else if (existing == null) sleep = false
                        }
                        .padding(horizontal = 16.dp, vertical = 9.dp)) {
                        T(chip, 13, if (sel) Ocean.OnOrange else Ocean.Muted, sel)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { WaveTimeRow("Start", start) { start = it } }
                Box(Modifier.weight(1f)) { WaveTimeRow("End", end) { end = it } }
            }
            Spacer(Modifier.height(8.dp))
            T("Total ${fmtMin(totalMin)}" + if (end <= start) " · ends next day" else "",
                13, Ocean.Orange, true)
            if (start == end) T("Start and end cannot be the same time.", 12, Ocean.DeepOrange, true)
            if (overlapping.isNotEmpty()) T(
                "Overlaps ${overlapping.joinToString(", ") { it.name }} — only one routine blocks at a time.",
                12, Ocean.DeepOrange, true)
            Spacer(Modifier.height(10.dp))
            T("Type", 14, Ocean.Text, true); Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(false to "Routine", true to "Sleeping time").forEach { (isSleep, label) ->
                    val sel = sleep == isSleep
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                        .background(if (sel) Ocean.Orange else Ocean.Bg)
                        .border(1.dp, if (sel) Ocean.Orange else Ocean.Border, RoundedCornerShape(18.dp))
                        .clickable { sleep = isSleep }
                        .padding(vertical = 14.dp), contentAlignment = Alignment.Center) {
                        T(label, 14, if (sel) Ocean.OnOrange else Ocean.Muted, sel)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            T(if (sleep) "No Bag, no Home — fully blocked."
              else "Bag apps stay usable.",
                12, Ocean.Muted)
            Spacer(Modifier.height(10.dp))
            T("Days", 14, Ocean.Text, true); Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                (1..7).forEach { d ->
                    val sel = d in days
                    Box(Modifier.weight(1f).height(44.dp).clip(CircleShape)
                        .background(if (sel) Ocean.Orange else Ocean.Bg)
                        .border(1.dp, if (sel) Ocean.Orange else Ocean.Muted.copy(alpha = .35f), CircleShape)
                        .clickable { days = if (d in days) days - d else days + d },
                        contentAlignment = Alignment.Center) {
                        T(dayName(d), 12, if (sel) Ocean.OnOrange else Ocean.Muted, sel)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            fun doSave() {
                // Routine blocks ALL apps except Bag (Sleeping: no Bag).
                // No invisible legacy app scope is preserved.
                val r = Routine(existing?.id ?: System.currentTimeMillis(),
                    name.trim().take(40).ifBlank { "Routine" },
                    start, end, days, existing?.on ?: true, emptySet())
                val list = if (existing == null) all + r else all.map { if (it.id == r.id) r else it }
                Prefs.setRoutines(ctx, list)
                val sleepIds = Prefs.getSet(ctx, "sleepRoutineIds")
                val nonSleepIds = Prefs.getSet(ctx, "nonSleepRoutineIds")
                if (sleep) { sleepIds.add(r.id.toString()); nonSleepIds.remove(r.id.toString()) }
                else { sleepIds.remove(r.id.toString()); nonSleepIds.add(r.id.toString()) }
                Prefs.setSet(ctx, "sleepRoutineIds", sleepIds)
                Prefs.setSet(ctx, "nonSleepRoutineIds", nonSleepIds)
                onDone()
            }
            if (confirmOverlap) {
                T("Save anyway? The overlapping routine will not block at the same time.",
                    13, Ocean.DeepOrange, true)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GhostBtn("Cancel", Modifier.weight(1f), Ocean.Orange) { confirmOverlap = false }
                    PrimaryBtn("Save anyway", Modifier.weight(1f)) { doSave() }
                }
            } else PrimaryBtn("Save routine", Modifier.fillMaxWidth()) {
                when {
                    lockRunning(ctx) -> toast(ctx, "Locked while routine / focus is running")
                    days.isEmpty() -> toast(ctx, "Pick at least one day")
                    start == end -> toast(ctx, "Start and end cannot be the same")
                    overlapping.isNotEmpty() -> confirmOverlap = true
                    else -> doSave()
                }
            }
        }
    }
}
/**
 * Half-open overlap of two routine ranges in minutes from midnight;
 * end before start wraps past midnight. Touching ends (one ends
 * 10:00, the next starts 10:00) do not overlap. start == end is
 * invalid and never overlaps.
 */
fun rangesOverlap(a1: Int, a2: Int, b1: Int, b2: Int): Boolean {
    fun norm(s: Int, e: Int): List<IntRange> = when {
        s == e -> emptyList()
        s < e -> listOf(s until e)
        else -> listOf(s until 1440, 0 until e)
    }
    return norm(a1, a2).any { x -> norm(b1, b2).any { y ->
        x.first <= y.last && y.first <= x.last } }
}

/**
 * Sleep routine for UI: explicit toggle stored in "sleepRoutineIds"
 * wins; a routine never toggled falls back to the legacy name check
 * (Prefs.isSleepRoutine) so old Sleep routines stay Sleep. Core
 * blocking must read the same set — see upgrade notes.
 */
fun isSleepRoutineUi(c: android.content.Context, r: Routine): Boolean = when {
    r.id.toString() in Prefs.getSet(c, "sleepRoutineIds") -> true
    r.id.toString() in Prefs.getSet(c, "nonSleepRoutineIds") -> false
    else -> Prefs.isSleepRoutine(r) // legacy name check until toggled once
}

// ---------- Stats (study only) ----------

@Composable fun StatsTab(refresh: Int, onPage: (String) -> Unit, bump: () -> Unit) {
    val ctx = LocalContext.current
    var resumeTick by remember { mutableStateOf(0) }
    OnResumeEffect { resumeTick++ }
    if (resumeTick < 0 || refresh < 0) T("", 1) // read so resume recomposes fresh totals
    var period by remember { mutableStateOf("Day") } // Stats opens on Today/Day
    var selectedDay by remember { mutableStateOf<String?>(null) }
    fun dayMs(offset: Int): Long {
        val c = Calendar.getInstance().apply { add(Calendar.DATE, offset) }
        return Prefs.dailyMs(ctx, Prefs.dayKey(c.timeInMillis), true)
    }
    val daysCount = when (period) { "Day" -> 1; "Week" -> 7; else -> 30 }
    val studyTotal = (0 until daysCount).sumOf { dayMs(-it) }
    val goal = Prefs.getInt(ctx, "dailyGoalMin", 0)
    val periodGoalMin = goal * daysCount
    val goalFrac = if (periodGoalMin > 0) (studyTotal.toFloat() / (periodGoalMin * 60000f)).coerceIn(0f, 1f) else 0f
    val todayStudy = dayMs(0)
    val weekStudy = (0 until 7).sumOf { dayMs(-it) }
    val lastWeek = (7 until 14).sumOf { dayMs(-it) }
    val bestDay = (0 until 30).maxOfOrNull { dayMs(-it) } ?: 0
    val studySessions = Prefs.history(ctx).filter { it.type == "Study" }
    var showWeeklyPreview by remember { mutableStateOf(false) }
    // Calendar + Weekly report stay hidden until tapped (Boss).
    var showCalendar by remember { mutableStateOf(false) }
    var showWeekly by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // One streak only: small chip + gear + bell, top-right.
        Header("Stats", onPage, streak = StreakFreeze.streakWithFreeze(ctx), settings = true)
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Seg(listOf("Day", "Week", "Month"), period) { period = it }

            // Study + goal hero (no logo, summary max 2 lines)
            CompactCard {
                T("Study · ${period.lowercase()}", 13, Ocean.Orange, true)
                T(fmtMs(studyTotal), 30, Ocean.Text, true)
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(99.dp)).background(Ocean.Bg)) {
                    if (goalFrac > 0f) Box(Modifier.fillMaxWidth(goalFrac).fillMaxHeight().clip(RoundedCornerShape(99.dp))
                        .background(SolidColor(Ocean.DeepOrange)))
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    (if (goal > 0) "Goal ${fmtMin(periodGoalMin)} · ${(goalFrac * 100).toInt()}%"
                     else "No daily goal") +
                    "\nToday ${fmtMs(todayStudy)} · Best ${fmtMs(bestDay)} · Week ${fmtMs(weekStudy)}",
                    color = Ocean.Muted, fontSize = 13.sp, fontFamily = SpaceGrotesk,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }

            ScreenTimeCard(period, daysCount, resumeTick, onPage)

            FocusScoreCard(TaskStats.daySummary(ctx).done,
                TaskStats.daySummary(ctx).total, refresh)
            BlockAttemptsCard(refresh)
            StreakFreezeCard(refresh)

            StudyChart(period, goal, studySessions) { dayMs(it) }

            // Calendar hidden by default; tap header to preview/expand.
            CompactCard(onClick = { showCalendar = !showCalendar }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(SimpleDateFormat("MMMM yyyy", Locale.US).format(Date()),
                        15, Ocean.Text, true, Modifier.weight(1f))
                    Icon(if (showCalendar) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        if (showCalendar) "Hide calendar" else "Show calendar",
                        tint = Ocean.Orange, modifier = Modifier.size(24.dp))
                }
            }
            if (showCalendar) CalendarHeatmap(selectedDay) { selectedDay = it }
            if (showCalendar && selectedDay != null) CompactCard {
                val label = try {
                    val d = SimpleDateFormat("yyyy-MM-dd", Locale.US).parse(selectedDay!!)
                    SimpleDateFormat("EEEE, d MMMM yyyy", Locale.US).format(d!!)
                } catch (_: Exception) { selectedDay!! }
                T(label, 15, Ocean.Text, true)
                T("Study ${fmtMs(Prefs.dailyMs(ctx, selectedDay!!, true))}", 13, Ocean.Orange, true)
                val daySessions = studySessions.filter { Prefs.dayKey(it.start) == selectedDay }
                if (daySessions.isEmpty()) T("No study sessions this day.", 12, Ocean.Muted)
                daySessions.forEach {
                    T("${clock(it.start)} · Study · ${fmtMin(it.minutes)}${if (it.manual) " · manual" else ""}", 12, Ocean.Muted)
                }
            }

            // Weekly report hidden by default; tap header to preview,
            // then Download / Share inside.
            CompactCard {
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                    .clickable { showWeekly = !showWeekly }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T("Weekly report", 15, Ocean.Text, true)
                        if (showWeekly)
                            T("Study ${fmtMs(weekStudy)} · streak ${StreakFreeze.streakWithFreeze(ctx)}", 12, Ocean.Muted)
                    }
                    Icon(if (showWeekly) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        if (showWeekly) "Hide weekly report" else "Show weekly report",
                        tint = Ocean.Orange, modifier = Modifier.size(24.dp))
                }
                if (showWeekly) {
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryBtn("Download", Modifier.weight(1f)) { showWeeklyPreview = true }
                        GhostBtn("Share", Modifier.weight(1f), Ocean.Orange) { showWeeklyPreview = true }
                    }
                }
            }

            MonthlyReportCard(TaskStats.daySummary(ctx).done,
                TaskStats.daySummary(ctx).total)
            FriendChallengeCard(refresh)

            CreatorSupportCard(onPage)

            Spacer(Modifier.height(16.dp))
        }
    }
    if (showWeeklyPreview) WeeklyPreviewSheet { showWeeklyPreview = false }
}

@Composable private fun WeeklyPreviewSheet(onDone: () -> Unit) {
    val ctx = LocalContext.current
    val bmp by produceState<Bitmap?>(null) {
        value = withContext(Dispatchers.IO) { buildWeeklyReportBitmap(ctx) }
    }
    Sheet("Weekly report", onDone) {
        val b = bmp
        if (b == null) {
            T("Loading", 14, Ocean.Muted)
        } else {
            Image(b.asImageBitmap(), "Weekly report preview",
                modifier = Modifier.fillMaxWidth().aspectRatio(1080f / 1350f)
                    .clip(RoundedCornerShape(20.dp))
                    .border(1.dp, Ocean.Border, RoundedCornerShape(20.dp)))
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryBtn("Download", Modifier.weight(1f)) {
                    downloadWeeklyReport(ctx); onDone()
                }
                GhostBtn("Share", Modifier.weight(1f), Ocean.Orange) {
                    shareWeeklyReport(ctx); onDone()
                }
            }
        }
    }
}

@Composable private fun ScreenTimeCard(period: String, days: Int, resumeTick: Int,
                                   onPage: (String) -> Unit) {
    val ctx = LocalContext.current
    var apps by remember(period) { mutableStateOf<List<ScreenApp>?>(null) }
    var loaded by remember(period) { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    LaunchedEffect(period, resumeTick) {
        apps = withContext(Dispatchers.IO) { Apps.screenTime(ctx, days) }
        loaded = true
    }
    val list = apps
    val total = list?.sumOf { it.ms } ?: 0L
    val maxMs = list?.firstOrNull()?.ms ?: 1L
    @Composable fun AppRow(app: ScreenApp) {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            AppIcon(app.pkg, 28)
            Spacer(Modifier.width(10.dp))
            T(app.label, 13, Ocean.Text, true, Modifier.weight(1f))
            Box(Modifier.width(64.dp).height(6.dp).clip(RoundedCornerShape(99.dp))
                .background(Ocean.Bg)) {
                Box(Modifier.fillMaxWidth((app.ms.toFloat() / maxMs).coerceIn(0f, 1f))
                    .fillMaxHeight().clip(RoundedCornerShape(99.dp))
                    .background(Ocean.Orange))
            }
            Spacer(Modifier.width(10.dp))
            T(fmtMs(app.ms), 12, Ocean.Muted, true,
                Modifier.width(58.dp))
        }
    }
    CompactCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.PhoneAndroid, null, tint = Ocean.Orange,
                modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            T("Screen time · ${period.lowercase()}", 14, Ocean.Text, true,
                Modifier.weight(1f))
            if (loaded && list != null) T(fmtMs(total), 15, Ocean.Orange, true)
        }
        Spacer(Modifier.height(6.dp))
        when {
            !loaded -> T("Loading", 12, Ocean.Muted)
            list == null -> Row(verticalAlignment = Alignment.CenterVertically) {
                T("Usage access is off", 12, Ocean.Muted, modifier = Modifier.weight(1f))
                SmallBtn("Allow", Ocean.Orange) { onPage("Settings") }
            }
            list.isEmpty() -> T("No data yet", 12, Ocean.Muted)
            else -> {
                list.take(3).forEach { AppRow(it) }
                if (list.size > 3) {
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp))
                        .clickable { showAll = true }.padding(vertical = 6.dp),
                        contentAlignment = Alignment.Center) {
                        T("See all apps", 13, Ocean.Orange, true)
                    }
                }
            }
        }
    }
    if (showAll && list != null) Sheet("Screen time", { showAll = false }) {
        list.forEach { AppRow(it) }
    }
}

@Composable fun StudyChart(period: String, goalMin: Int, studySessions: List<SessionRec>, dayMs: (Int) -> Long) {
    // Bar values in ms + labels, per period.
    val (title, values, labels) = when (period) {
        "Day" -> {
            val todayKey = Prefs.dayKey(System.currentTimeMillis())
            val blocks = LongArray(6)
            studySessions.filter { Prefs.dayKey(it.start) == todayKey }.forEach { s ->
                val hour = Calendar.getInstance().apply { timeInMillis = s.start }.get(Calendar.HOUR_OF_DAY)
                blocks[(hour / 4).coerceIn(0, 5)] += s.minutes * 60000L
            }
            Triple("Today by time of day", blocks.toList(), listOf("12a", "4a", "8a", "12p", "4p", "8p"))
        }
        "Week" -> Triple("Last 7 days",
            (6 downTo 0).map { dayMs(-it) },
            (6 downTo 0).map { val c = Calendar.getInstance().apply { add(Calendar.DATE, -it) }
                SimpleDateFormat("EEE", Locale.US).format(c.time) })
        else -> Triple("Last 30 days",
            (29 downTo 0).map { dayMs(-it) },
            (29 downTo 0).map { val c = Calendar.getInstance().apply { add(Calendar.DATE, -it) }
                if (it % 7 == 0 || it == 29) "${c.get(Calendar.DAY_OF_MONTH)}" else "" })
    }
    val goalMs = goalMin * 60000L
    val maxV = maxOf(values.maxOrNull() ?: 0L, if (period == "Day") 0L else goalMs, 3600000L)
    val empty = values.all { it <= 0 }
    val chartH = if (empty) 56 else 116 // smaller chart when empty
    CompactCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            T(title, 15, Ocean.Text, true, Modifier.weight(1f))
            if (goalMin > 0 && period != "Day") T("— goal ${fmtMin(goalMin)}/day", 11, Ocean.Orange, true)
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height((chartH + 30).dp)) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(if (period == "Month") 3.dp else 8.dp),
                verticalAlignment = Alignment.Bottom) {
                values.forEachIndexed { i, v ->
                    val isLast = i == values.lastIndex
                    val barH = (chartH * v / maxV).toInt().coerceAtLeast(if (v > 0) 6 else 3)
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom) {
                        if (period != "Month" && !empty) T(if (v > 0) fmtMs(v) else "", 10, Ocean.Muted)
                        Spacer(Modifier.height(4.dp))
                        Box(Modifier.fillMaxWidth().height(barH.dp)
                            .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                            .background(when {
                                v <= 0 -> SolidColor(Ocean.Border)
                                isLast -> SolidColor(Ocean.Orange)
                                else -> SolidColor(Ocean.DeepOrange)
                            }))
                        Spacer(Modifier.height(5.dp))
                        T(labels[i], if (period == "Month") 9 else 11, if (isLast) Ocean.Orange else Ocean.Muted, isLast)
                    }
                }
            }
            if (!empty && goalMin > 0 && period != "Day" && goalMs in 1..maxV) {
                val y = (chartH - (chartH * goalMs / maxV).toInt() + 16).coerceAtLeast(0)
                Box(Modifier.fillMaxWidth().offset(y = y.dp).height(2.dp)
                    .background(Ocean.Orange.copy(alpha = .85f)))
            }
        }
    }
}

@Composable fun CalendarHeatmap(selected: String?, onSelect: (String) -> Unit) {
    // Orange calendar: date numbers in every cell, orange intensity grows
    // with study time that day. Tap a date to see the day below.
    val ctx = LocalContext.current
    var monthOffset by remember { mutableStateOf(0) }
    val cal = Calendar.getInstance().apply { add(Calendar.MONTH, monthOffset); set(Calendar.DAY_OF_MONTH, 1) }
    val daysInMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
    val firstDow = cal.get(Calendar.DAY_OF_WEEK) - 1
    val todayKey = Prefs.dayKey(System.currentTimeMillis())
    fun level(ms: Long): Float = when {
        ms <= 0 -> .10f
        ms < 30 * 60000L -> .30f
        ms < 60 * 60000L -> .50f
        ms < 120 * 60000L -> .75f
        else -> 1f
    }
    CompactCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SmallBtn("‹", Ocean.Orange, enabled = monthOffset > -24) { if (monthOffset > -24) monthOffset-- }
            T(SimpleDateFormat("MMMM yyyy", Locale.US).format(cal.time), 14, Ocean.Text, true,
                Modifier.weight(1f).padding(horizontal = 8.dp))
            // Future months have no study yet: really disabled, not a fake control.
            SmallBtn("›", Ocean.Orange, enabled = monthOffset < 0) { if (monthOffset < 0) monthOffset++ }
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            listOf("S", "M", "T", "W", "T", "F", "S").forEach {
                Box(Modifier.weight(1f).height(16.dp), contentAlignment = Alignment.Center) {
                    T(it, 10, Ocean.Orange, true)
                }
            }
        }
        Spacer(Modifier.height(2.dp))
        val cells = firstDow + daysInMonth
        val rows = (cells + 6) / 7
        for (row in 0 until rows) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                for (col in 0 until 7) {
                    val day = row * 7 + col - firstDow + 1
                    if (day !in 1..daysInMonth) Box(Modifier.weight(1f).aspectRatio(1.35f))
                    else {
                        val c = Calendar.getInstance().apply { add(Calendar.MONTH, monthOffset); set(Calendar.DAY_OF_MONTH, day) }
                        val key = Prefs.dayKey(c.timeInMillis)
                        val ms = Prefs.dailyMs(ctx, key, true)
                        val isToday = key == todayKey
                        val future = key > todayKey
                        val alpha = level(ms)
                        Box(Modifier.weight(1f).aspectRatio(1.35f).clip(RoundedCornerShape(8.dp))
                            .background(if (future) Ocean.Muted.copy(alpha = .05f)
                                        else Ocean.Orange.copy(alpha = alpha))
                            .border(when { isToday -> 2.dp; selected == key -> 2.dp; else -> 1.dp },
                                when { isToday -> Ocean.Text; selected == key -> Ocean.Orange
                                       else -> Ocean.Orange.copy(alpha = .14f) },
                                RoundedCornerShape(8.dp))
                            .clickable(enabled = !future) { onSelect(key) },
                            contentAlignment = Alignment.Center) {
                            T("$day", 11, when {
                                future -> Ocean.Muted
                                alpha >= .75f -> Ocean.OnOrange
                                ms > 0 -> Ocean.Text
                                else -> Ocean.Muted
                            }, isToday || selected == key || ms > 0)
                        }
                    }
                }
            }
            if (row < rows - 1) Spacer(Modifier.height(3.dp))
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End) {
            T("Less", 10, Ocean.Muted); Spacer(Modifier.width(5.dp))
            listOf(.10f, .30f, .50f, .75f, 1f).forEach { a ->
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(3.dp)).background(Ocean.Orange.copy(alpha = a)))
                Spacer(Modifier.width(4.dp))
            }
            T("More", 10, Ocean.Muted)
        }
    }
}

@Composable fun ManualSheet(onDone: () -> Unit) {
    val ctx = LocalContext.current
    var minutes by remember { mutableStateOf(60) }
    var dateMs by remember { mutableStateOf(System.currentTimeMillis()) }
    Sheet("Add study time", onDone) {
        T("How long did you study?", 14, Ocean.Text, true); Spacer(Modifier.height(6.dp))
        DurationPicker(minutes, maxHours = 12) { minutes = it }
        Spacer(Modifier.height(10.dp))
        GhostBtn("Date: ${SimpleDateFormat("d MMM yyyy", Locale.US).format(Date(dateMs))}", Modifier.fillMaxWidth(), Ocean.Orange) {
            val cal = Calendar.getInstance().apply { timeInMillis = dateMs }
            DatePickerDialog(ctx, { _, y, m, d ->
                dateMs = Calendar.getInstance().apply { set(y, m, d, 12, 0, 0) }.timeInMillis
            }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).apply {
                datePicker.maxDate = System.currentTimeMillis() // no future study
            }.show()
        }
        Spacer(Modifier.height(12.dp))
        PrimaryBtn("Save manual time", Modifier.fillMaxWidth()) {
            val endOfToday = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 23); set(Calendar.MINUTE, 59); set(Calendar.SECOND, 59)
            }.timeInMillis
            when {
                minutes <= 0 -> toast(ctx, "Pick hours / minutes first")
                dateMs > endOfToday -> toast(ctx, "Study time cannot be added to a future date")
                else -> { Prefs.addManual(ctx, dateMs, minutes, ""); toast(ctx, "Added ${fmtMin(minutes)}"); onDone() }
            }
        }
    }
}

// ---------- Weekly report: build / Download (MediaStore) / Share ----------

fun buildWeeklyReportBitmap(ctx: android.content.Context): Bitmap {
    val bmp = Bitmap.createBitmap(1080, 1350, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    fun paint(c:Int,size:Float=40f,bold:Boolean=false)=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=c;textSize=size;isFakeBoldText=bold;typeface=android.graphics.Typeface.create("sans-serif",if(bold)android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)}
    val white=Ocean.Text.toArgb(); val accentC=Ocean.DeepOrange.toArgb()
    val mutedC=Ocean.Muted.toArgb(); val orangeC=Ocean.Orange.toArgb()
    // flat theme background + card
    canvas.drawRect(0f,0f,1080f,1350f,Paint().apply{color=Ocean.Bg.toArgb()})
    canvas.drawRoundRect(42f,42f,1038f,1308f,56f,56f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Ocean.Card.toArgb()})
    canvas.drawRoundRect(42f,42f,1038f,1308f,56f,56f,Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE;strokeWidth=3f;color=Ocean.Border.toArgb()})
    // soft orange glow dots
    val bub=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Ocean.DeepOrange.copy(alpha=.12f).toArgb()}
    listOf(Triple(930f,150f,54f),Triple(980f,250f,28f),Triple(860f,300f,18f),Triple(130f,1210f,34f)).forEach{(x,y,r)->canvas.drawCircle(x,y,r,bub)}
    // rounded logo
    try {
        val d=ctx.getDrawable(R.drawable.logo_flat)
        if(d!=null){val save=canvas.save();val path=android.graphics.Path().apply{addRoundRect(84f,84f,244f,244f,42f,42f,android.graphics.Path.Direction.CW)};canvas.clipPath(path);d.setBounds(84,84,244,244);d.draw(canvas);canvas.restoreToCount(save)}
    } catch (_: Exception) {}
    val days=(6 downTo 0).map{off->Calendar.getInstance().apply{add(Calendar.DATE,-off)}}
    val vals=days.map{Prefs.dailyMs(ctx,Prefs.dayKey(it.timeInMillis),true)}
    val weekMs=vals.sum(); val goal=Prefs.getInt(ctx,"dailyGoalMin",0)
    val df=SimpleDateFormat("d MMM",Locale.US)
    canvas.drawText("BlockOn",282f,158f,paint(white,76f,true))
    canvas.drawText("Weekly study report",282f,222f,paint(accentC,46f,true))
    canvas.drawText("${df.format(days.first().time)} – ${df.format(days.last().time)} ${SimpleDateFormat("yyyy",Locale.US).format(days.last().time)}",84f,320f,paint(mutedC,40f))
    // compact stat cards: study / streak / best day
    val stats=listOf(Triple("STUDY",fmtMs(weekMs),accentC),Triple("STREAK","${StreakFreeze.streakWithFreeze(ctx)} days",orangeC),Triple("BEST DAY",fmtMs(vals.maxOrNull()?:0L),white))
    stats.forEachIndexed{i,(label,value,col)->
        val x=84f+i*312f
        canvas.drawRoundRect(x,356f,x+288f,540f,36f,36f,Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Ocean.Bg.toArgb()})
        canvas.drawRoundRect(x,356f,x+288f,540f,36f,36f,Paint(Paint.ANTI_ALIAS_FLAG).apply{style=Paint.Style.STROKE;strokeWidth=2f;color=Ocean.Border.toArgb()})
        val lp=paint(mutedC,30f,true); canvas.drawText(label,x+144f-lp.measureText(label)/2,410f,lp)
        var vs=54f; val vp=paint(col,vs,true); while(vp.measureText(value)>252f&&vs>30f){vs-=4f;vp.textSize=vs}
        canvas.drawText(value,x+144f-vp.measureText(value)/2,492f,vp)
    }
    var infoY=606f
    if(goal>0){val g="Daily goal ${fmtMin(goal)}  ·  Week goal ${fmtMin(goal*7)}";val gp=paint(mutedC,36f);canvas.drawText(g,540f-gp.measureText(g)/2,infoY,gp);infoY+=52f}
    // Screen time vs last week, only when Usage access gives real data.
    try {
        val nowMs=System.currentTimeMillis()
        val dayStart=Calendar.getInstance().apply{set(Calendar.HOUR_OF_DAY,0);set(Calendar.MINUTE,0);set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0)}.timeInMillis
        val thisWeek=Apps.screenTimeRange(ctx,dayStart-6*86400000L,nowMs)?.sumOf{it.ms} ?: 0L
        val lastWeekMs=Apps.screenTimeRange(ctx,dayStart-13*86400000L,dayStart-6*86400000L)?.sumOf{it.ms} ?: 0L
        if(thisWeek>0 && lastWeekMs>0){
            val pct=((thisWeek-lastWeekMs)*100/lastWeekMs).toInt()
            val line="Screen time ${fmtMs(thisWeek)}  ·  ${if(pct>0)"+$pct" else "$pct"}% vs last week"
            val lp2=paint(mutedC,36f);canvas.drawText(line,540f-lp2.measureText(line)/2,infoY,lp2);infoY+=52f
        }
    } catch (_: Exception) {}
    // chart filling middle
    val baseY=1088f; val chartTop=maxOf(650f,infoY+30f); val chartH=baseY-chartTop
    val maxV=maxOf(vals.maxOrNull()?:0L,goal*60000L,3600000L)
    // gridlines
    val grid=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Ocean.Border.toArgb();strokeWidth=2f}
    for(k in 0..3){val y=baseY-chartH*k/3f;canvas.drawLine(84f,y,996f,y,grid)}
    if(goal>0){val gy=baseY-chartH*(goal*60000L)/maxV;canvas.drawRoundRect(84f,gy-3f,996f,gy+3f,3f,3f,paint(orangeC));canvas.drawText("goal",84f,gy-18f,paint(orangeC,32f,true))}
    vals.forEachIndexed{i,v->
        val x=96f+i*128f; val h=(chartH*v/maxV).coerceAtLeast(if(v>0)26f else 10f)
        val barPaint=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=if(i==6)orangeC else accentC}
        canvas.drawRoundRect(x,baseY-h,x+88f,baseY,26f,26f,barPaint)
        val label=if(v>0)fmtMs(v) else "0"
        var ls=32f;val lp=paint(if(i==6)orangeC else white,ls,true);while(lp.measureText(label)>118f&&ls>22f){ls-=2f;lp.textSize=ls}
        canvas.drawText(label,x+44f-lp.measureText(label)/2,baseY-h-18f,lp)
        val day=SimpleDateFormat("EEE",Locale.US).format(days[i].time);val dp=paint(if(i==6)orangeC else mutedC,38f,i==6)
        canvas.drawText(day,x+44f-dp.measureText(day)/2,baseY+56f,dp)
    }
    canvas.drawLine(84f,1184f,996f,1184f,grid)
    canvas.drawText("by Miskatul Islam Miskat",84f,1248f,paint(mutedC,38f))
    val site="blockon.pages.dev";val sp=paint(accentC,40f,true);canvas.drawText(site,996f-sp.measureText(site),1248f,sp)
    return bmp
}

@Suppress("DEPRECATION")
fun downloadWeeklyReport(ctx: android.content.Context) {
    try {
        val bmp = buildWeeklyReportBitmap(ctx)
        val name = "blockon-weekly-${Prefs.dayKey(System.currentTimeMillis())}.png"
        val resolver = ctx.contentResolver
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, name)
                put(MediaStore.Downloads.MIME_TYPE, "image/png")
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/BlockOn")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("insert failed")
            resolver.openOutputStream(uri)?.use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                ?: throw IllegalStateException("open failed")
            values.clear(); values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "BlockOn")
            if (!dir.exists()) dir.mkdirs()
            val file = File(dir, name)
            FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.DATA, file.absolutePath)
            }
            resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        }
        bmp.recycle()
        toast(ctx, "Saved to Downloads/BlockOn")
    } catch (e: Exception) { toast(ctx, "Could not save report") }
}

fun shareWeeklyReport(ctx: android.content.Context) {
    try {
        val bmp = buildWeeklyReportBitmap(ctx)
        val file = File(ctx.cacheDir, "blockon-weekly.png")
        FileOutputStream(file).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bmp.recycle()
        val uri = FileProvider.getUriForFile(ctx, "com.miskatul.blockon.files", file)
        val i = Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        ctx.startActivity(Intent.createChooser(i, "Share weekly report"))
    } catch (e: Exception) { toast(ctx, "Could not create report card") }
}
