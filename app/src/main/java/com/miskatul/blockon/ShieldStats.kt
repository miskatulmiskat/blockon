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
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.*
import androidx.core.content.FileProvider
import com.miskatul.blockon.ui.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*

// ---------- Compact shared bits (Shield + Stats) ----------

@Composable fun CompactCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null,
                                  content: @Composable ColumnScope.() -> Unit) {
    var m = modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Ocean.Card)
        .border(1.dp, Ocean.Border, RoundedCornerShape(24.dp))
    if (onClick != null) m = m.clickable { onClick() }
    Column(m.padding(horizontal = 18.dp, vertical = 16.dp), content = content)
}

@Composable fun SectionTitle(text: String,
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

/** Label + preset duration chips. Preset tap selects directly;
 *  only Custom opens the wheel sheet. */
@Composable private fun BigTimeRow(label: String, valueMin: Int, locked: Boolean,
                                 presetsMin: List<Int> = listOf(5, 10, 15, 30, 60),
                                 onChange: (Int) -> Unit) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        T(label, 15, Ocean.Text, true)
        Spacer(Modifier.height(6.dp))
        PresetDurationRow(label, valueMin, presetsMin, locked,
            onLocked = { toast(ctx, "Locked while routine / focus is running") },
            onChange = onChange)
    }
}

/** Cycle use/pause preset chips. Preset tap selects directly;
 *  only Custom opens the wheel sheet. */
@Composable private fun CycleRows(useMin: Int, pauseMin: Int, locked: Boolean,
                                onUse: (Int) -> Unit, onPause: (Int) -> Unit) {
    val ctx = LocalContext.current
    val lockedToast = { toast(ctx, "Locked while routine / focus is running") }
    Spacer(Modifier.height(8.dp))
    T("Use", 13, Ocean.Muted, true); Spacer(Modifier.height(6.dp))
    PresetDurationRow("Use", useMin, listOf(5, 10, 15, 30), locked,
        onLocked = lockedToast, onChange = onUse)
    Spacer(Modifier.height(10.dp))
    T("Pause", 13, Ocean.Muted, true); Spacer(Modifier.height(6.dp))
    PresetDurationRow("Pause", pauseMin, listOf(5, 10, 15, 30), locked,
        onLocked = lockedToast, onChange = onPause)
}


// ---------- Scroll time (routine) / duration (Study manual) ----------

/** Compact time button: shows the time, tap opens the shared clock
 *  sheet (AM/PM + hour/minute wheels, any custom time). Value is
 *  minutes from midnight. Used by the routine editor and task
 *  coaching/reminder times. */
@Composable fun WaveTimeRow(label: String, mins: Int, onChange: (Int) -> Unit) {
    var open by remember(label) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(Ocean.Bg)
        .border(1.dp, Ocean.Border, RoundedCornerShape(18.dp))
        .clickable { open = true }
        .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            T(label, 12, Ocean.Muted, true)
            T(fmtClockMin(mins), 18, Ocean.Orange, true)
        }
        Icon(Icons.Filled.ExpandMore, "Pick $label time", tint = Ocean.Orange,
            modifier = Modifier.size(22.dp))
    }
    if (open) ClockTimePickerSheet("$label time", mins,
        onDismiss = { open = false }) { onChange(it); open = false }
}

/** " · 1h 20m today" for picker rows; empty when unused/unknown. */
fun usageTodayLabel(usageMs: Long): String =
    if (usageMs >= 60000L) " · ${fmtMin((usageMs / 60000).toInt())} today" else ""

/** Routine length in minutes; overnight routines (end before start) wrap past midnight. */
fun routineDurationMin(r: Routine): Int =
    if (r.endMin > r.startMin) r.endMin - r.startMin else r.endMin + 1440 - r.startMin

/** Duration wheels: hours + minutes. Value is total minutes. */
@Composable fun DurationPicker(totalMin: Int, maxHours: Int, onChange: (Int) -> Unit) {
    // Quick presets + wheels below for any custom value.
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(30, 60, 90, 120).filter { it <= maxHours * 60 }.forEach { preset ->
            val sel = totalMin == preset
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(999.dp))
                .background(if (sel) Ocean.Orange else Ocean.Bg)
                .border(1.dp, if (sel) Ocean.Orange else Ocean.Border, RoundedCornerShape(999.dp))
                .clickable(role = Role.Button) { onChange(preset) }
                .semantics { contentDescription = fmtMin(preset); selected = sel }
                .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center) {
                T(fmtMin(preset), 13, if (sel) Ocean.OnOrange else Ocean.Muted, true)
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    DurationWheel(hours = (totalMin / 60).coerceIn(0, maxHours), minutes = totalMin % 60,
        maxHours = maxHours, onChange = { h, m -> onChange(h * 60 + m) },
        modifier = Modifier.fillMaxWidth())
    Spacer(Modifier.height(6.dp))
    // Always a concrete value (0 min, never "none").
    T("Selected: ${fmtMin(totalMin)}", 13, Ocean.Orange, true)
}

/** Shield health, minimal: NOTHING when everything is on (no
 *  "Shield healthy 7/7" card). Only when something is actually
 *  broken: one compact card, one Fix row per missing permission,
 *  using the same ShieldHealth.openFix flow as before. */
@Composable private fun ShieldFixCard(refresh: Int) {
    val ctx = LocalContext.current
    var resumeTick by remember { mutableStateOf(0) }
    OnResumeEffect { resumeTick++ } // re-check after returning from Settings
    // Service can die while Shield is open: re-check alive state.
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(3000); resumeTick++ } }
    val missing = remember(refresh, resumeTick) { ShieldHealth.missing(ctx) }
    // Toggle on but service dead (EMUI froze it): Settings says on,
    // blocking is not. Heartbeat decides, not the toggle alone.
    val accDead = remember(refresh, resumeTick) {
        Perms.accessibility(ctx) && !Perms.accessibilityAlive(ctx)
    }
    val accOff = missing.any { it.id == "accessibility" } || accDead
    if (missing.isEmpty() && !accDead) return
    val coreOff = accOff || missing.any { it.id in setOf("usage", "overlay") }
    CompactCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Warning, null, tint = Ocean.DeepOrange,
                modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            T(if (coreOff) "Blocking is off" else "Shield needs fixing",
                14, Ocean.DeepOrange, true)
        }
        if (accOff) T(
            "Accessibility " + (if (accDead) "not running" else "off") +
                " — Reels, websites, 10s pause and instant routine/limit " +
                "blocking are off. Focus backup still guards apps.",
            12, Ocean.DeepOrange)
        missing.forEach { item ->
            Row(Modifier.fillMaxWidth().padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                T(item.label, 13, Ocean.Text, modifier = Modifier.weight(1f))
                SmallBtn("Fix", Ocean.Orange) { ShieldHealth.openFix(ctx, item) }
            }
        }
        if (accDead) Row(Modifier.fillMaxWidth().padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically) {
            T("Accessibility service stopped — turn it off and on",
                13, Ocean.Text, modifier = Modifier.weight(1f))
            SmallBtn("Fix", Ocean.Orange) {
                ShieldHealth.openFix(ctx, ShieldHealthItem("accessibility",
                    "Accessibility", false,
                    Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)))
            }
        }
    }
}

/** Smart suggestion, compact: one small row + two small pills.
 *  "Not now" hides it for the rest of today (date pref), it can
 *  come back tomorrow. Accepting still sets the limit as before. */
@Composable private fun SmartSuggestionCompact(refresh: Int, onAccepted: () -> Unit) {
    val ctx = LocalContext.current
    val today = remember(refresh) { Prefs.dayKey(System.currentTimeMillis()) }
    var hidden by remember(refresh) {
        mutableStateOf(Prefs.getStr(ctx, "smartSuggestHiddenDay", "") == today)
    }
    val suggestion by produceState<LimitSuggestion?>(null, refresh) {
        value = if (hidden) null
            else withContext(Dispatchers.IO) { SmartSuggestion.find(ctx) }
    }
    val sug = suggestion
    if (sug == null || hidden) return
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Ocean.Card)
        .border(1.dp, Ocean.Border, RoundedCornerShape(20.dp))
        .padding(horizontal = 14.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppIcon(sug.pkg, 32); Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                T(sug.label, 14, Ocean.Text, true)
                T(when {
                    sug.opensToday > 0 -> "Opened ${sug.opensToday}× today" +
                        (if (sug.screenMinToday > 0) " · ${fmtMin(sug.screenMinToday)}" else "")
                    sug.screenMinToday > 0 -> "Used ${fmtMin(sug.screenMinToday)} today"
                    else -> "Used a lot today"
                } + " · limit ${fmtMin(sug.suggestedLimitMin)}?", 11, Ocean.Muted)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(999.dp))
                .background(Ocean.Orange)
                .clickable(role = Role.Button) {
                    if (SmartSuggestion.accept(ctx, sug)) {
                        toast(ctx, "Limit set for ${sug.label}"); hidden = true; onAccepted()
                    } else toast(ctx, "Locked while routine / focus is running")
                }.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                T("Set limit", 13, Ocean.OnOrange, true)
            }
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(999.dp))
                .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp))
                .clickable(role = Role.Button) {
                    Prefs.setStr(ctx, "smartSuggestHiddenDay", today); hidden = true
                }.padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                T("Not now", 13, Ocean.Orange, true)
            }
        }
    }
}

// ---------- Shield Home (premium list + sub-pages) ----------

/** Back row for Shield sub-pages. English, minimal. */
@Composable private fun ShieldBackRow(onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp))
        .clickable(role = Role.Button) { onBack() }
        .semantics { contentDescription = "Back to Shield" }
        .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.Filled.ArrowBack, null, tint = Ocean.Orange,
            modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        T("Shield", 15, Ocean.Orange, true)
    }
}

/** "Active now" banner: orange gradient, pulsing dot, terse text. */
@Composable private fun ShieldActiveBanner(title: String, summary: String) {
    val pulse = rememberInfiniteTransition(label = "shieldPulse")
    val dotAlpha by pulse.animateFloat(0.35f, 1f,
        infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "dot")
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
        .background(Brush.horizontalGradient(
            listOf(Ocean.DeepOrange, Ocean.Orange, Ocean.DeepOrange)))
        .border(1.dp, Ocean.Orange.copy(alpha = .55f), RoundedCornerShape(20.dp))
        .padding(horizontal = 16.dp, vertical = 13.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).graphicsLayer(alpha = dotAlpha)
                .clip(CircleShape).background(Ocean.OnOrange))
            Spacer(Modifier.width(8.dp))
            T(title, 15, Ocean.OnOrange, true)
        }
        if (summary.isNotBlank()) T(summary, 12, Ocean.OnOrange)
    }
}

/** One premium feature row: gradient icon tile, title, short
 *  summary, master switch first, then chevron. Row tap opens the
 *  feature page; the switch toggles without opening it. Rows rise
 *  in one by one. */
@Composable private fun ShieldFeatureRow(
    index: Int,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tileColors: List<Color>,
    title: String,
    summary: String,
    checked: Boolean,
    onChecked: (Boolean) -> Unit,
    onOpen: () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { kotlinx.coroutines.delay(index * 70L); visible = true }
    val press = remember { MutableInteractionSource() }
    val down by press.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) .98f else 1f, label = "rowPress")
    AnimatedVisibility(visible,
        enter = fadeIn(tween(350)) + slideInVertically(tween(350)) { it / 3 }) {
        Row(Modifier.fillMaxWidth().graphicsLayer(scaleX = scale, scaleY = scale)
            .clip(RoundedCornerShape(18.dp))
            .background(Ocean.Card.copy(alpha = .82f))
            .border(1.dp, Ocean.Orange.copy(alpha = .18f), RoundedCornerShape(18.dp))
            .clickable(interactionSource = press,
                indication = LocalIndication.current, role = Role.Button) { onOpen() }
            .semantics { contentDescription = "Open $title" }
            .padding(horizontal = 13.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(13.dp))
                .background(Brush.linearGradient(tileColors))
                .border(1.dp, Ocean.Text.copy(alpha = .20f), RoundedCornerShape(13.dp)),
                contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Ocean.Text, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                T(title, 15, Ocean.Text, true)
                T(summary, 12, Ocean.Muted)
            }
            OceanSwitch(checked, "$title on off", onChecked)
            Spacer(Modifier.width(2.dp))
            Icon(Icons.Filled.ChevronRight, null, tint = Ocean.Muted,
                modifier = Modifier.size(20.dp))
        }
    }
}

// ---------- Shield ----------

@Composable fun ShieldTab(refresh: Int, onPage: (String) -> Unit, bump: () -> Unit) {
    val ctx = LocalContext.current
    // PIN protects Shield changes too, not only Settings: with a PIN
    // set, Shield stays locked until it is entered (per visit).
    var pinUnlocked by remember { mutableStateOf(Prefs.pinHash(ctx).isEmpty()) }
    var showPin by remember { mutableStateOf(false) }
    if (!pinUnlocked) {
        Column(Modifier.fillMaxSize()) {
            Header("Shield", onPage)
            Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center) {
                LogoImage(56)
                Spacer(Modifier.height(12.dp))
                T("Shield locked", 22, Ocean.Text, true)
                Spacer(Modifier.height(6.dp))
                T("Enter PIN to change Shield.", 13, Ocean.Muted)
                Spacer(Modifier.height(14.dp))
                PrimaryBtn("Enter PIN", Modifier.fillMaxWidth()) { showPin = true }
            }
        }
        if (showPin) PinSheet("unlock", onDone = { ok ->
            showPin = false; if (ok) pinUnlocked = true
        })
        return
    }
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
    // Routine + its Sleep-toggle membership, for Undo.
    var deletedRoutine by remember {
        mutableStateOf<Triple<Routine, Boolean, Boolean>?>(null) }
    var websiteBlock by remember(rk) { mutableStateOf(Prefs.getBool(ctx, "websiteBlock", true)) }
    var reelsBlock by remember(rk) { mutableStateOf(Prefs.getBool(ctx, "reelsBlock")) }
    var pauseOn by remember(rk) { mutableStateOf(Prefs.getBool(ctx, "pauseOn")) }
    var pauseApps by remember(rk) { mutableStateOf(Prefs.getSet(ctx, "pauseApps")) }
    val activeRoutineId = remember(routines, rk) { Prefs.routineActiveNow(ctx)?.id }
    // While a routine / focus / study session is running, Shield
    // cannot be edited or deleted out from under it.
    val shieldLocked = activeRoutineId != null || Prefs.sessionBlockingNow(ctx)
    var reelsCycleOn by remember(rk) { mutableStateOf(Prefs.reelsCycleOn(ctx)) }
    var reelsUse by remember(rk) { mutableStateOf(Prefs.reelsCycleUseMin(ctx)) }
    var reelsPause by remember(rk) { mutableStateOf(Prefs.reelsCyclePauseMin(ctx)) }
    var reelsCap by remember(rk) { mutableStateOf(Prefs.reelsCycleCapMin(ctx)) }
    var waitTick by remember { mutableStateOf(0) }
    // Shield Home navigation: "Home" or one feature page name.
    var shieldPage by rememberSaveable { mutableStateOf("Home") }
    val shieldScroll = remember(shieldPage) { ScrollState(0) }
    BackHandler(shieldPage != "Home") { shieldPage = "Home" }
    // Master-switch state for features whose card owns its switch;
    // refreshed whenever Home is shown again.
    var adultOn by remember(rk) { mutableStateOf(AdultShield.on(ctx)) }
    var smartOn by remember(rk) { mutableStateOf(SmartBreak.on(ctx)) }
    var smartMins by remember(rk) { mutableStateOf(SmartBreak.minutes(ctx)) }
    LaunchedEffect(shieldPage) {
        if (shieldPage == "Home") {
            adultOn = AdultShield.on(ctx)
            smartOn = SmartBreak.on(ctx)
            smartMins = SmartBreak.minutes(ctx)
        }
    }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(1000); waitTick++ } }
    // Turning a blocker OFF needs a 5-minute wait (not Routine).
    fun guardedOff(key: String, label: String, turnOff: () -> Unit) {
        if (Prefs.requestTurnOff(ctx, key)) turnOff()
        else toast(ctx, "Wait ${((Prefs.offWaitLeftMs(ctx, key) + 59999) / 60000)} min to turn off $label")
    }
    /** Weakening a limit (more Use, less Pause, higher cap) waits
     *  the same 5 minutes as turning a blocker off. Strengthening
     *  is always instant. First tap starts the wait; tap again
     *  after it to apply. */
    fun guardedWeaken(key: String, label: String, apply: () -> Unit) {
        if (Prefs.requestTurnOff(ctx, key)) apply()
        else toast(ctx, "Wait ${((Prefs.offWaitLeftMs(ctx, key) + 59999) / 60000)} min, then set $label again")
    }
    @Composable fun WaitNote(key: String) {
        val left = remember(waitTick, key) { Prefs.offWaitLeftMs(ctx, key) }
        if (left > 0) T("Turning off in ${left / 60000}:${(left / 1000 % 60).toString().padStart(2, '0')}",
            12, Ocean.DeepOrange, true)
    }
    Column(Modifier.fillMaxSize().verticalScroll(shieldScroll)) {
        Header("Shield", onPage)
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Health/fix only when actually broken; suggestion compact.
            ShieldFixCard(rk)
            SmartSuggestionCompact(rk) { limits = Prefs.limits(ctx); bump() }
            when (shieldPage) {
            "Home" -> {
                T("All protections", 13, Ocean.Muted, true)
                val activeRoutine = routines.firstOrNull { it.id == activeRoutineId }
                val onCount = listOf(routines.any { it.on }, limits.isNotEmpty(),
                    adultOn, smartOn, websiteBlock, reelsBlock, pauseOn).count { it }
                ShieldActiveBanner(
                    if (activeRoutine != null) "Active now: ${activeRoutine.name}"
                    else "$onCount of 7 protections on",
                    listOfNotNull(
                        if (limits.isNotEmpty()) "${limits.size} app limits" else null,
                        if (reelsBlock) "Reels on" else null,
                        if (pauseOn) "Pause on" else null,
                        if (adultOn) "Adult Shield on" else null
                    ).joinToString(" · "))
                ShieldFeatureRow(0, Icons.Filled.Schedule,
                    listOf(Color(0xFF7C3AED), Color(0xFF4C1D95)),
                    "Routines",
                    if (routines.isEmpty()) "None" else "${routines.count { it.on }} on",
                    routines.any { it.on },
                    onChecked = { v ->
                        if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                        else if (routines.isEmpty()) { toast(ctx, "Add a routine first"); shieldPage = "Routines" }
                        else {
                            routines = routines.map { it.copy(on = v) }.toMutableList()
                            Prefs.setRoutines(ctx, routines)
                        }
                    },
                    onOpen = { shieldPage = "Routines" })
                ShieldFeatureRow(1, Icons.Filled.Apps,
                    listOf(Ocean.Orange, Ocean.DeepOrange),
                    "App limits",
                    if (limits.isEmpty()) "None" else "${limits.size} apps",
                    limits.isNotEmpty(),
                    onChecked = { v ->
                        if (v && limits.isEmpty()) shieldPage = "Limits"
                        else if (!v) toast(ctx, "Delete limits inside")
                    },
                    onOpen = { shieldPage = "Limits" })
                ShieldFeatureRow(2, Icons.Filled.Shield,
                    listOf(Color(0xFF22C55E), Color(0xFF166534)),
                    "Adult Shield", if (adultOn) "On" else "Off", adultOn,
                    onChecked = { v ->
                        if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                        else if (v) { Prefs.cancelTurnOff(ctx, "adult"); adultOn = true; Prefs.setBool(ctx, "adultShieldOn", true) }
                        else guardedOff("adult", "Adult Shield") { adultOn = false; Prefs.setBool(ctx, "adultShieldOn", false) }
                    },
                    onOpen = { shieldPage = "Adult" })
                ShieldFeatureRow(3, Icons.Filled.SelfImprovement,
                    listOf(Color(0xFFEAB308), Color(0xFFA16207)),
                    "Smart Break", if (smartOn) "Every $smartMins min" else "Off", smartOn,
                    onChecked = { v ->
                        if (v) { Prefs.cancelTurnOff(ctx, "smartBreak"); smartOn = true; SmartBreak.setOn(ctx, true) }
                        else guardedOff("smartBreak", "Smart Break") { smartOn = false; SmartBreak.setOn(ctx, false) }
                    },
                    onOpen = { shieldPage = "SmartBreak" })
                ShieldFeatureRow(4, Icons.Filled.Language,
                    listOf(Color(0xFF06B6D4), Color(0xFF155E75)),
                    "Websites",
                    if (!websiteBlock) "Off" else "${websites.size} sites",
                    websiteBlock,
                    onChecked = { v ->
                        if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                        else if (v) { Prefs.cancelTurnOff(ctx, "website"); websiteBlock = true; Prefs.setBool(ctx, "websiteBlock", true) }
                        else guardedOff("website", "Websites") { websiteBlock = false; Prefs.setBool(ctx, "websiteBlock", false) }
                    },
                    onOpen = { shieldPage = "Websites" })
                ShieldFeatureRow(5, Icons.Filled.PlayCircle,
                    listOf(Color(0xFFEC4899), Color(0xFF9D174D)),
                    "Reels / Shorts",
                    if (!reelsBlock) "Off"
                    else if (reelsCycleOn) "Cycle · ${fmtMin(reelsCap)}/day" else "Always",
                    reelsBlock,
                    onChecked = { v ->
                        if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                        else if (v) { Prefs.cancelTurnOff(ctx, "reels"); reelsBlock = true; Prefs.setBool(ctx, "reelsBlock", true) }
                        else guardedOff("reels", "Reels / Shorts") { reelsBlock = false; Prefs.setBool(ctx, "reelsBlock", false) }
                    },
                    onOpen = { shieldPage = "Reels" })
                ShieldFeatureRow(6, Icons.Filled.Timer,
                    listOf(Color(0xFFA855F7), Color(0xFF6B21A8)),
                    "10-second pause",
                    if (pauseOn) "${pauseApps.size} apps" else "Off", pauseOn,
                    onChecked = { v ->
                        if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                        else { pauseOn = v; Prefs.setBool(ctx, "pauseOn", v) }
                    },
                    onOpen = { shieldPage = "Pause" })
            }
            "Routines" -> {
                ShieldBackRow { shieldPage = "Home" }
            // 1) Routines first
            SectionTitle("Routines", Icons.Filled.Schedule,
                if (routines.isEmpty()) "" else "${routines.count { it.on }} on")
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
                        OceanSwitch(r.on, "${r.name} routine") { v ->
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
                                deletedRoutine = Triple(r,
                                    r.id.toString() in Prefs.getSet(ctx, "sleepRoutineIds"),
                                    r.id.toString() in Prefs.getSet(ctx, "nonSleepRoutineIds"))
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
            if (deletedRoutine != null) CompactCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("Routine deleted", 13, Ocean.Muted, modifier = Modifier.weight(1f))
                    SmallBtn("Undo", Ocean.Orange) {
                        if (shieldLocked) { toast(ctx, "Locked while routine / focus is running"); return@SmallBtn }
                        val d = deletedRoutine!!
                        if (routines.none { it.id == d.first.id }) {
                            routines = (routines + d.first).toMutableList()
                            Prefs.setRoutines(ctx, routines)
                            if (d.second) Prefs.setSet(ctx, "sleepRoutineIds",
                                Prefs.getSet(ctx, "sleepRoutineIds") + d.first.id.toString())
                            if (d.third) Prefs.setSet(ctx, "nonSleepRoutineIds",
                                Prefs.getSet(ctx, "nonSleepRoutineIds") + d.first.id.toString())
                        }
                        deletedRoutine = null
                    }
                }
            }
            GhostBtn("+ Add routine", Modifier.fillMaxWidth()) {
                if (!shieldLocked) newRoutine = true
            }
            if (routines.any { it.on })
                PermWarning(listOf("accessibility", "alarms", "overlay"))

            }
            "Limits" -> {
                ShieldBackRow { shieldPage = "Home" }
            // 2) App limits, with its cycle joined here (no separate
            // Cycle section): Use typed /30, Pause typed /10, each
            // app's own limit (default 1h) = fully off for the day.
            SectionTitle("App limits", Icons.Filled.Apps, if (limits.isEmpty()) "" else "${limits.size}")
            if (limits.isNotEmpty())
                PermWarning(listOf("accessibility", "usage", "overlay"))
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
                            if (pkg in Prefs.bag(ctx))
                                T("In Bag — limit & pause do not apply",
                                    12, Ocean.DeepOrange, true)
                            val rule = Prefs.appCycleRule(ctx, pkg)
                            T(if (rule != null)
                                "Cycle: ${fmtMin(rule.first)} use · " +
                                    "${fmtMin(rule.second)} pause · " +
                                    "${fmtMin(limitMin)}/day"
                              else "Cycle: ${fmtMin(limitMin)}/day",
                                12, Ocean.Orange, true)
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
            PrimaryBtn("+ Add app", Modifier.fillMaxWidth()) {
                if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                else showAddLimit = true
            }
            }
            "Adult" -> {
                ShieldBackRow { shieldPage = "Home" }
            AdultShieldCard(shieldLocked, ::guardedOff) { WaitNote(it) }
            }
            "SmartBreak" -> {
                ShieldBackRow { shieldPage = "Home" }
            // Smart Break (moved from Task): continuous-use rest guard.
            SectionTitle("Smart Break", Icons.Filled.SelfImprovement,
                if (SmartBreak.on(ctx)) "${SmartBreak.minutes(ctx)} min" else "Off")
            if (SmartBreak.on(ctx)) PermWarning(listOf("accessibility", "overlay"))
            CompactCard { SmartBreakCard(::guardedOff) }
            }
            "Websites" -> {
                ShieldBackRow { shieldPage = "Home" }
            // 3) Websites / Reels / 10-second pause — all directly
            // visible on Shield, nothing hidden behind "More".
            SectionTitle("Websites", Icons.Filled.Language, if (websites.isEmpty()) "" else "${websites.size}")
            if (websiteBlock && websites.isNotEmpty()) PermWarning(listOf("accessibility", "overlay"))
            CompactCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("Block websites", 17, modifier = Modifier.weight(1f))
                    OceanSwitch(websiteBlock, "Block websites") {
                        if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                        else if (it) { Prefs.cancelTurnOff(ctx, "website"); websiteBlock = true; Prefs.setBool(ctx, "websiteBlock", true) }
                        else guardedOff("website", "Websites") { websiteBlock = false; Prefs.setBool(ctx, "websiteBlock", false) }
                    }
                }
                WaitNote("website")
                if (websites.isEmpty()) T(
                    if (websiteBlock) "On, but no sites added — nothing is blocked yet"
                    else "Off · no sites added", 12, Ocean.DeepOrange, true)
                if (websiteBlock) websites.forEach { site ->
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
                if (websiteBlock) Spacer(Modifier.height(8.dp))
                if (websiteBlock) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RoundedField("example.com", newSite, Modifier.weight(1f), enabled = !shieldLocked) { newSite = it }
                    SmallBtn("Add", Ocean.Orange) {
                        if (shieldLocked) { toast(ctx, "Locked while routine / focus is running"); return@SmallBtn }
                        val s = Prefs.normalizeSite(newSite)
                        if (!s.contains(".") || s.contains(" ")) toast(ctx, "Enter a valid website like facebook.com")
                        else { websites = (websites + s).distinct().sorted(); Prefs.setSet(ctx, "websites", websites); newSite = "" }
                    }
                }
            }

            }
            "Reels" -> {
                ShieldBackRow { shieldPage = "Home" }
            // 4) Reels / Shorts
            SectionTitle("Reels / Shorts", Icons.Filled.PlayCircle, if (reelsBlock) "On" else "Off")
            if (reelsBlock) PermWarning(listOf("accessibility", "overlay"))
            CompactCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T("Block Reels / Shorts", 17, Ocean.Text, true)
                    }
                    OceanSwitch(reelsBlock, "Block Reels Shorts") {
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
                            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(99.dp))
                                .background(if (sel) Ocean.Orange else Ocean.Bg)
                                .border(1.dp, if (sel) Ocean.Orange else Ocean.Border, RoundedCornerShape(99.dp))
                                .semantics { contentDescription = label; selected = sel }
                                .clickable(role = Role.Tab) {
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
                        onUse = { v -> reelsUse = v; Prefs.setInt(ctx, "reelsCycleUseMin", v) },
                        onPause = { v -> reelsPause = v; Prefs.setInt(ctx, "reelsCyclePauseMin", v) })
                    if (reelsCycleOn) Box(Modifier.fillMaxWidth().height(1.dp).background(Ocean.Border.copy(alpha = .6f)))
                    if (reelsCycleOn) BigTimeRow("Daily limit", reelsCap, shieldLocked,
                        presetsMin = listOf(30, 60, 120, 180)) { v ->
                        val nv = v.coerceAtLeast(1)
                        reelsCap = nv; Prefs.setInt(ctx, "reelsCycleCapMin", nv)
                    }
                }
            }

            }
            "Pause" -> {
                ShieldBackRow { shieldPage = "Home" }
            // 5) 10-second pause (app list collapsed by default, tap to expand)
            SectionTitle("10-second pause", Icons.Filled.Timer, if (pauseOn) "On" else "Off")
            CompactCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T("10-second pause", 17, modifier = Modifier.weight(1f))
                    OceanSwitch(pauseOn, "10-second pause") {
                        if (shieldLocked) toast(ctx, "Locked while routine / focus is running")
                        else { pauseOn = it; Prefs.setBool(ctx, "pauseOn", it) }
                    }
                }
                if (pauseOn) {
                    Spacer(Modifier.height(8.dp))
                    T("Apps · ${pauseApps.size} selected", 13, Ocean.Orange, true)
                    Spacer(Modifier.height(6.dp))
                    PauseAppsEditor(pauseApps, shieldLocked) { pauseApps = it }
                }
            }
            }
            }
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
            OceanSwitch(app.pkg in selected, "Pause ${app.label}") { v ->
                if (locked) { toast(ctx, "Locked while routine / focus is running"); return@OceanSwitch }
                if (v && app.pkg in Prefs.bag(ctx))
                    toast(ctx, "${app.label} is in Bag — pause will not apply")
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
    var useMin by remember { mutableStateOf(
        existingPkg?.let { Prefs.appCycleRule(ctx, it)?.first }
            ?: Prefs.appCycleUseMin(ctx)) }
    var pauseMin by remember { mutableStateOf(
        existingPkg?.let { Prefs.appCycleRule(ctx, it)?.second }
            ?: Prefs.appCyclePauseMin(ctx)) }
    var pickUse by remember { mutableStateOf(false) }
    var pickPause by remember { mutableStateOf(false) }
    // Most-used today first, so the apps worth limiting are on top.
    val apps = remember { Apps.byUsageToday(ctx, Apps.launchable(ctx)) }
    Sheet(if (existingPkg == null) "Add app limit" else "Edit limit", onDone) {
        if (pkg == null) {
            RoundedField("Search apps", query) { query = it }; Spacer(Modifier.height(6.dp))
            val debounced = rememberDebounced(query)
            val shown = remember(debounced, apps) {
                apps.filter { it.first.label.contains(debounced, true) }.take(20)
            }
            shown.forEach { (app, usageMs) ->
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Ocean.Bg)
                    .clickable { pkg = app.pkg }.padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    AppIcon(app.pkg, 34); Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        T(app.label, 14, Ocean.Text, true)
                        val opensN = Prefs.opensToday(ctx, app.pkg)
                        val parts = listOfNotNull(
                            usageTodayLabel(usageMs).removePrefix(" · ").ifEmpty { null },
                            if (opensN > 0) "opened ${opensN}x" else null)
                        if (parts.isNotEmpty())
                            T(parts.joinToString(" · "), 11, Ocean.Orange)
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(pkg!!, 38); Spacer(Modifier.width(10.dp))
                T(Apps.label(ctx, pkg!!), 17, Ocean.Text, true, Modifier.weight(1f))
                if (existingPkg == null) SmallBtn("Change", Ocean.Orange) { pkg = null }
            }
            Spacer(Modifier.height(10.dp))
            T("Daily total", 13, Ocean.Muted, true)
            Spacer(Modifier.height(6.dp))
            // Presets + Custom (wheel dialog, any hour/minute).
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30 to "30m", 60 to "1h", 120 to "2h").forEach { (m, label) ->
                    val sel = minutes == m
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                        .background(if (sel) Ocean.Orange else Ocean.Bg)
                        .border(1.dp, if (sel) Ocean.Orange else Ocean.Border, RoundedCornerShape(999.dp))
                        .clickable { minutes = m }
                        .padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                        T(label, 14, if (sel) Ocean.OnOrange else Ocean.Muted, true)
                    }
                }
                val customSel = minutes !in listOf(30, 60, 120)
                Box(Modifier.weight(1.4f).clip(RoundedCornerShape(999.dp))
                    .background(if (customSel) Ocean.Orange else Ocean.Bg)
                    .border(1.dp, if (customSel) Ocean.Orange else Ocean.Border, RoundedCornerShape(999.dp))
                    .clickable { customOpen = true }
                    .padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                    T(if (customSel) fmtMin(minutes) else "Custom", 14,
                        if (customSel) Ocean.OnOrange else Ocean.Muted, true)
                }
            }
            if (customOpen) DurationPickerSheet("Custom limit", minutes,
                presetsMin = listOf(15, 30, 45, 60, 90, 120), minMin = 5, saveLabel = "Done",
                onDismiss = { customOpen = false }) { minutes = it; customOpen = false }
            Spacer(Modifier.height(10.dp))
            T("Use per session", 13, Ocean.Muted, true)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5, 15, 30, 60).forEach { m ->
                    val sel = useMin == m
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                        .background(if (sel) Ocean.Orange else Ocean.Bg)
                        .border(1.dp, if (sel) Ocean.Orange else Ocean.Border, RoundedCornerShape(999.dp))
                        .clickable { useMin = m }
                        .padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                        T(fmtMin(m), 14, if (sel) Ocean.OnOrange else Ocean.Muted, true)
                    }
                }
                val cs = useMin !in listOf(5, 15, 30, 60)
                Box(Modifier.weight(1.4f).clip(RoundedCornerShape(999.dp))
                    .background(if (cs) Ocean.Orange else Ocean.Bg)
                    .border(1.dp, if (cs) Ocean.Orange else Ocean.Border, RoundedCornerShape(999.dp))
                    .clickable { pickUse = true }
                    .padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                    T(if (cs) fmtMin(useMin) else "Custom", 14,
                        if (cs) Ocean.OnOrange else Ocean.Muted, true)
                }
            }
            if (pickUse) DurationPickerSheet("Use time", useMin,
                presetsMin = listOf(5, 10, 15, 30, 45, 60), saveLabel = "Done",
                onDismiss = { pickUse = false }) { useMin = it; pickUse = false }
            Spacer(Modifier.height(10.dp))
            T("Pause", 13, Ocean.Muted, true)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(5, 10, 15, 30).forEach { m ->
                    val sel = pauseMin == m
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                        .background(if (sel) Ocean.Orange else Ocean.Bg)
                        .border(1.dp, if (sel) Ocean.Orange else Ocean.Border, RoundedCornerShape(999.dp))
                        .clickable { pauseMin = m }
                        .padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                        T(fmtMin(m), 14, if (sel) Ocean.OnOrange else Ocean.Muted, true)
                    }
                }
                val cs = pauseMin !in listOf(5, 10, 15, 30)
                Box(Modifier.weight(1.4f).clip(RoundedCornerShape(999.dp))
                    .background(if (cs) Ocean.Orange else Ocean.Bg)
                    .border(1.dp, if (cs) Ocean.Orange else Ocean.Border, RoundedCornerShape(999.dp))
                    .clickable { pickPause = true }
                    .padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                    T(if (cs) fmtMin(pauseMin) else "Custom", 14,
                        if (cs) Ocean.OnOrange else Ocean.Muted, true)
                }
            }
            if (pickPause) DurationPickerSheet("Pause time", pauseMin,
                presetsMin = listOf(5, 10, 15, 30, 45, 60), saveLabel = "Done",
                onDismiss = { pickPause = false }) { pauseMin = it; pickPause = false }
            Spacer(Modifier.height(10.dp))
            RoundedField("Open-count limit (optional)", opens, numeric = true) { raw ->
                val n = raw.take(4).toIntOrNull()
                opens = when { n == null -> ""; n > 999 -> "999"; else -> n.toString() }
            }
            T("Opened ${Prefs.opensToday(ctx, pkg!!)}x today", 11, Ocean.Muted)
            Spacer(Modifier.height(10.dp))
            PrimaryBtn("Save limit", Modifier.fillMaxWidth()) {
                if (lockRunning(ctx)) toast(ctx, "Locked while routine / focus is running")
                else if (minutes < 5) toast(ctx, "Pick a limit of at least 5 min")
                else {
                    // Raising an existing limit (or open-count, or
                    // removing the open-count) waits 5 minutes, the
                    // same protection as deleting it. New/lower is
                    // instant. First tap starts the wait.
                    val oldMin = existingPkg?.let { Prefs.limits(ctx)[it] }
                    val oldOpens = existingPkg?.let { Prefs.openLimits(ctx)[it] }
                    val o = opens.toIntOrNull()?.takeIf { it > 0 }
                    val oldRule = existingPkg?.let { Prefs.appCycleRule(ctx, it) }
                    val weakening = (oldMin != null && minutes > oldMin) ||
                        (oldOpens != null && (o == null || o > oldOpens)) ||
                        (oldRule != null && (useMin > oldRule.first ||
                            pauseMin < oldRule.second))
                    if (weakening && !Prefs.requestTurnOff(ctx, "limitInc:$pkg")) {
                        toast(ctx, "Wait ${((Prefs.offWaitLeftMs(ctx, "limitInc:$pkg") + 59999) / 60000)} min, then save again")
                    } else {
                        val m = Prefs.limits(ctx); m[pkg!!] = minutes; Prefs.setLimits(ctx, m)
                        val om = Prefs.openLimits(ctx)
                        if (o != null) om[pkg!!] = o else om.remove(pkg!!)
                        Prefs.setOpenLimits(ctx, om)
                        Prefs.setAppCycleRule(ctx, pkg!!, useMin, pauseMin)
                        Prefs.setBool(ctx, "appCycleOn", true)
                        if (pkg!! in Prefs.bag(ctx))
                            toast(ctx, "In Bag — limit will not apply")
                        onDone()
                    }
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
            if (sleep) {
                T("No Bag, no Home — fully blocked.", 12, Ocean.Muted)
            } else {
                // Routine (study): Bag apps stay usable — pick them here.
                var bagTick by remember { mutableStateOf(0) }
                var bagOpen by remember { mutableStateOf(false) }
                if (bagTick < 0) T("", 1)
                val bagApps = Prefs.bag(ctx)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        T("Bag apps", 14, Ocean.Text, true)
                        T(if (bagApps.isEmpty()) "None — all apps blocked"
                          else bagApps.joinToString(", ") { Apps.label(ctx, it) },
                            12, Ocean.Muted)
                    }
                    bagApps.take(4).forEach { pkg ->
                        AppIcon(pkg, 30); Spacer(Modifier.width(4.dp))
                    }
                    SmallBtn("Edit", Ocean.Orange) { bagOpen = true }
                }
                if (bagOpen) Sheet("Bag apps", { bagOpen = false; bagTick++ }) {
                    BagEditor { bagOpen = false; bagTick++ }
                }
            }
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
    val studySessions = Prefs.history(ctx).filter { it.type == "Study" }
    // Calendar stays hidden until tapped; reports live in one Download sheet.
    var showCalendar by remember { mutableStateOf(false) }
    var showDownload by remember { mutableStateOf(false) }
    // Parent scope: report work must survive the sheet closing.
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // One streak only: small chip + gear + bell, top-right.
        Header("Stats", onPage, streak = StreakFreeze.streakWithFreeze(ctx), settings = true)
        Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Seg(listOf("Day", "Week", "Month"), period) { period = it }

            // Study + goal hero
            CompactCard {
                T("Study · ${period.lowercase()}", 13, Ocean.Orange, true)
                T(fmtMs(studyTotal), 30, Ocean.Text, true)
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(99.dp)).background(Ocean.Bg)) {
                    if (goalFrac > 0f) Box(Modifier.fillMaxWidth(goalFrac).fillMaxHeight().clip(RoundedCornerShape(99.dp))
                        .background(SolidColor(Ocean.DeepOrange)))
                }
                Spacer(Modifier.height(8.dp))
                T(if (goal > 0) "Goal ${fmtMin(periodGoalMin)} · ${(goalFrac * 100).toInt()}%"
                  else "No daily goal", 13, Ocean.Muted)
            }

            ScreenTimeCard(period, daysCount, resumeTick, onPage)

            StudyChart(period, goal, studySessions) { dayMs(it) }

            // Calendar hidden by default; tap header to preview/expand.
            CompactCard(onClick = { showCalendar = !showCalendar }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp))
                        .background(Ocean.Orange.copy(alpha = .14f))
                        .border(1.dp, Ocean.Border, RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.CalendarMonth, null, tint = Ocean.Orange,
                            modifier = Modifier.size(19.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    T("Calendar", 15, Ocean.Text, true, Modifier.weight(1f))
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

            // One Download option: Weekly + Monthly inside the sheet.
            CompactCard(onClick = { showDownload = true }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(34.dp).clip(RoundedCornerShape(11.dp))
                        .background(Ocean.Orange.copy(alpha = .14f))
                        .border(1.dp, Ocean.Border, RoundedCornerShape(11.dp)),
                        contentAlignment = Alignment.Center) {
                        Icon(Icons.Filled.Download, null, tint = Ocean.Orange,
                            modifier = Modifier.size(19.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    T("Download", 15, Ocean.Text, true, Modifier.weight(1f))
                    Icon(Icons.Filled.ChevronRight, "Download report",
                        tint = Ocean.Orange, modifier = Modifier.size(24.dp))
                }
            }


            CreatorSupportCard(onPage)

            Spacer(Modifier.height(16.dp))
        }
    }
    if (showDownload) {
        val task = TaskStats.daySummary(ctx)
        DownloadReportSheet(task.done, task.total,
            onDone = { showDownload = false },
            onAction = { weekly, share ->
                scope.launch(Dispatchers.IO) {
                    when {
                        weekly && share -> shareWeeklyReport(ctx)
                        weekly -> downloadWeeklyReport(ctx)
                        share -> MonthlyReport.share(ctx, 0, task.done, task.total)
                        else -> MonthlyReport.download(ctx, 0, task.done, task.total)
                    }
                }
            })
    }
}

/** One sheet for both reports: Weekly / Monthly preview, then
 *  Download / Share (existing weekly + monthly generation reused). */
@Composable private fun DownloadReportSheet(taskDone: Int?, taskTotal: Int?,
                                          onDone: () -> Unit,
                                          onAction: (weekly: Boolean, share: Boolean) -> Unit) {
    val ctx = LocalContext.current
    var kind by remember { mutableStateOf("Weekly") }
    val bmp by produceState<Bitmap?>(null, kind) {
        value = null
        value = withContext(Dispatchers.IO) {
            if (kind == "Weekly") buildWeeklyReportBitmap(ctx)
            else MonthlyReport.bitmap(ctx, 0, taskDone, taskTotal)
        }
    }
    Sheet("Download", onDone) {
        Seg(listOf("Weekly", "Monthly"), kind) { kind = it }
        Spacer(Modifier.height(14.dp))
        val b = bmp
        if (b == null) {
            T("Loading", 14, Ocean.Muted)
        } else {
            Image(b.asImageBitmap(), "$kind report preview",
                modifier = Modifier.fillMaxWidth().aspectRatio(1080f / 1350f)
                    .clip(RoundedCornerShape(Ocean.RadiusCard))
                    .border(1.dp, Ocean.Border, RoundedCornerShape(Ocean.RadiusCard)))
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PrimaryBtn("Download", Modifier.weight(1f)) {
                    onAction(kind == "Weekly", false); onDone()
                }
                GhostBtn("Share", Modifier.weight(1f), Ocean.Orange) {
                    onAction(kind == "Weekly", true); onDone()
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
                    .background(Ocean.DeepOrange))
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
            // Loading state: placeholder rows at final height, so
            // the card does not jump when data lands.
            !loaded -> Column {
                repeat(3) {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(28.dp).clip(RoundedCornerShape(Ocean.RadiusChip))
                            .background(Ocean.Border.copy(alpha = .5f)))
                        Spacer(Modifier.width(10.dp))
                        Box(Modifier.weight(1f).height(12.dp)
                            .clip(RoundedCornerShape(Ocean.RadiusPill))
                            .background(Ocean.Border.copy(alpha = .5f)))
                    }
                }
                T("Loading", 12, Ocean.Muted)
            }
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
            // Single source: dailyMs(0) is today's total (hero and
            // Week/Month use it too). History only shapes the
            // intraday distribution; blocks are clipped to today
            // and scaled so they sum to that total exactly.
            val dayStart = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            val dayEnd = Calendar.getInstance().apply {
                timeInMillis = dayStart; add(Calendar.DATE, 1)
            }.timeInMillis
            val blocks = LongArray(6)
            studySessions.forEach { s ->
                var from = maxOf(s.start, dayStart)
                val to = minOf(maxOf(s.end, s.start + s.minutes * 60000L), dayEnd)
                while (from < to) {
                    val hour = Calendar.getInstance().apply {
                        timeInMillis = from }.get(Calendar.HOUR_OF_DAY)
                    val blockEnd = dayStart + ((hour / 4) + 1) * 4 * 3600000L
                    val segEnd = minOf(to, blockEnd)
                    blocks[(hour / 4).coerceIn(0, 5)] += segEnd - from
                    from = segEnd
                }
            }
            val total = dayMs(0).coerceAtLeast(0)
            val hist = blocks.sum()
            when {
                total == 0L -> blocks.fill(0)
                hist == 0L -> {
                    val hour = Calendar.getInstance()
                        .get(Calendar.HOUR_OF_DAY)
                    blocks[(hour / 4).coerceIn(0, 5)] = total
                }
                hist != total -> {
                    var assigned = 0L
                    for (i in blocks.indices) {
                        blocks[i] = blocks[i] * total / hist
                        assigned += blocks[i]
                    }
                    val top = blocks.indices.maxByOrNull { blocks[it] } ?: 0
                    blocks[top] += total - assigned
                }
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
    // Compact graph; empty state is a small strip, not a big box.
    val chartH = if (empty) 36 else 88
    // Highlight = current time block (Day: this 4h block, not
    // always 8p; Week/Month: today = last bar).
    val highlight = if (period == "Day")
        (Calendar.getInstance().get(Calendar.HOUR_OF_DAY) / 4).coerceIn(0, 5)
    else values.lastIndex
    CompactCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            T(title, 15, Ocean.Text, true, Modifier.weight(1f))
            if (goalMin > 0 && period != "Day") T("— goal ${fmtMin(goalMin)}/day", 11, Ocean.Orange, true)
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height((chartH + 26).dp)) {
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(if (period == "Month") 3.dp else 8.dp),
                verticalAlignment = Alignment.Bottom) {
                values.forEachIndexed { i, v ->
                    val isLast = i == highlight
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
                val y = (chartH - (chartH * goalMs / maxV).toInt() + 14).coerceAtLeast(0)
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
                else -> {
                    val added = Prefs.addManual(ctx, dateMs, minutes, "")
                    if (added > 0) { toast(ctx, "Added ${fmtMin(added)}"); onDone() }
                    else toast(ctx, "Nothing to add for that date yet")
                }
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
