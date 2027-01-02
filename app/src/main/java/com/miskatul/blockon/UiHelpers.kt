package com.miskatul.blockon

import androidx.compose.foundation.interaction.collectIsPressedAsState
import android.content.*
import android.net.Uri
import android.widget.ImageView
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import com.miskatul.blockon.ui.DialerIcon
import com.miskatul.blockon.ui.Ocean
import com.miskatul.blockon.ui.SpaceGrotesk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable fun OceanBg(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Ocean.Bg), content = content)
}
@Composable fun T(text: String, size: Int = 16, color: Color = Ocean.Text, bold: Boolean = false, modifier: Modifier = Modifier) {
    Text(text, modifier, color = color, fontSize = size.sp, fontFamily = SpaceGrotesk, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
}
@Composable fun OceanCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    var m = modifier.fillMaxWidth().clip(RoundedCornerShape(Ocean.RadiusCard)).background(Ocean.Card).border(1.dp, Ocean.Border, RoundedCornerShape(Ocean.RadiusCard))
    if (onClick != null) m = m.clickable { onClick() }
    Column(m.padding(18.dp), content = content)
}
@Composable fun PrimaryBtn(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val click by rememberUpdatedState(onClick)
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) .96f else 1f, label = "press")
    Box(modifier.heightIn(min = 48.dp).scale(scale).clip(RoundedCornerShape(999.dp))
        .background(if (enabled) SolidColor(Ocean.Orange) else SolidColor(Ocean.Border))
        .clearAndSetSemantics {
            contentDescription = text; role = Role.Button
            if (!enabled) disabled()
            onClick(label = text) { if (enabled) click(); enabled }
        }
        .pointerInput(enabled) { detectTapGestures(onPress = {
            pressed = true
            // A press cancelled by scrolling must not fire the click.
            val released = tryAwaitRelease(); pressed = false
            if (released && enabled) click()
        }) }
        .padding(horizontal = 22.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
        T(text, 16, Ocean.OnOrange, true)
    }
}
@Composable fun GhostBtn(text: String, modifier: Modifier = Modifier, color: Color = Ocean.Orange, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    val down by press.collectIsPressedAsState()
    val size by animateFloatAsState(if (down) .96f else 1f, label = "ghostPress")
    Box(modifier.heightIn(min = 48.dp).scale(size).clip(RoundedCornerShape(999.dp)).border(1.dp, if (color == Ocean.Danger) Ocean.Danger else Ocean.Border, RoundedCornerShape(999.dp))
        .clickable(interactionSource = press, indication = androidx.compose.foundation.LocalIndication.current, role = Role.Button) { onClick() }.padding(horizontal = 18.dp, vertical = 12.dp), contentAlignment = Alignment.Center) { T(text, 15, color, true) }
}
/** Small themed pill button (onboarding Skip / Back, header Support). */
@Composable fun SmallBtn(text: String, color: Color = Ocean.Orange, enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(999.dp)).background(Ocean.Card)
        .border(1.dp, if (color == Ocean.Danger) Ocean.Danger else Ocean.Border, RoundedCornerShape(999.dp))
        .clickable(enabled = enabled, role = Role.Button) { onClick() }
        .padding(horizontal = 14.dp, vertical = 9.dp), contentAlignment = Alignment.Center) {
        T(text, 13, if (enabled) color else Ocean.Muted, true)
    }
}
@Composable fun Seg(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp)).background(Ocean.Card).padding(4.dp)) {
        options.forEach { o ->
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(999.dp))
                .background(if (o == selected) SolidColor(Ocean.Orange) else SolidColor(Ocean.Black.copy(alpha = 0f)))
                .semantics { contentDescription = o; this.selected = (o == selected) }
                .clickable(role = Role.Tab) { onSelect(o) }.padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                T(o, 15, if (o == selected) Ocean.OnOrange else Ocean.Muted, o == selected)
            }
        }
    }
}
/** Compact Timer/Pomodoro switch for the one-page Home. */
@Composable fun SegSmall(options: List<String>, selected: String, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    Row(modifier.clip(RoundedCornerShape(999.dp)).background(Ocean.Card)
        .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp)).padding(3.dp)) {
        options.forEach { o ->
            Box(Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                .background(if (o == selected) SolidColor(Ocean.Orange) else SolidColor(Ocean.Black.copy(alpha = 0f)))
                .heightIn(min = 48.dp)
                .semantics { contentDescription = o; this.selected = (o == selected) }
                .clickable(role = Role.Tab) { onSelect(o) }.padding(vertical = 9.dp), contentAlignment = Alignment.Center) {
                T(o, 14, if (o == selected) Ocean.OnOrange else Ocean.Muted, o == selected)
            }
        }
    }
}
@Composable fun OceanSwitch(checked: Boolean, label: String? = null,
                             onChange: (Boolean) -> Unit) {
    Switch(checked, onChange,
        modifier = if (label != null)
            Modifier.semantics { contentDescription = label } else Modifier,
        colors = SwitchDefaults.colors(
        checkedThumbColor = Ocean.OnOrange, checkedTrackColor = Ocean.Orange,
        uncheckedThumbColor = Ocean.Muted, uncheckedTrackColor = Ocean.Card, uncheckedBorderColor = Ocean.Border))
}
@Composable fun AppIcon(pkg: String, size: Int = 44) {
    val ctx = LocalContext.current
    // Load once per package: reloading the drawable on every recomposition
    // (e.g. each keystroke in search) is a main source of keyboard lag.
    val icon = remember(pkg) { Apps.icon(ctx, pkg) }
    // key(pkg) + update: when a list row is reused for a different
    // package (search/filter shifting rows), the ImageView must be
    // rebound to that package's icon, not keep the previous app's.
    key(pkg) {
        AndroidView(factory = { c -> ImageView(c).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                setImageDrawable(icon)
            } },
            update = { it.setImageDrawable(icon) },
            modifier = Modifier.size(size.dp))
    }
}

/** Debounced copy of [value] for search filtering: typing stays instant,
 *  the (heavier) list filter runs only after a short pause. */
@Composable fun rememberDebounced(value: String, delayMs: Long = 180): String {
    var out by remember { mutableStateOf(value) }
    LaunchedEffect(value) { delay(delayMs); out = value }
    return out
}
@Composable fun LogoImage(size: Int = 44) {
    androidx.compose.foundation.Image(
        painter = androidx.compose.ui.res.painterResource(R.drawable.logo_flat),
        contentDescription = "BlockOn logo", modifier = Modifier.size(size.dp).clip(RoundedCornerShape(12.dp)))
}
fun toast(c: Context, msg: String) = Toast.makeText(c, msg, Toast.LENGTH_SHORT).show()
fun openUrl(c: Context, url: String) { try { c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) } catch (_: Exception) { toast(c, "No app to open this link") } }
fun copyText(c: Context, text: String, msg: String = "Number copied") {
    val cm = c.getSystemService(ClipboardManager::class.java)
    cm?.setPrimaryClip(ClipData.newPlainText("BlockOn", text)); toast(c, msg)
}
@Composable fun HoldButton(text: String, seconds: Int = 1, modifier: Modifier = Modifier, onShortTap: () -> Unit = {}, danger: Boolean = false, heightDp: Int = 64, onComplete: () -> Unit) {
    val complete by rememberUpdatedState(onComplete)
    val shortTap by rememberUpdatedState(onShortTap)
    val haptic = LocalHapticFeedback.current
    var progress by remember { mutableStateOf(0f) }
    val holdScale by animateFloatAsState(if (progress > 0f) .98f else 1f, label = "hold")
    val scope = rememberCoroutineScope()
    Box(modifier.fillMaxWidth().height(heightDp.dp).scale(holdScale).clip(RoundedCornerShape(999.dp))
        .background(if (danger) SolidColor(Ocean.Danger.copy(alpha = .25f))
                    else SolidColor(Ocean.Orange))
        .border(if (danger) 1.dp else 0.dp, Ocean.Danger.copy(alpha = .6f), RoundedCornerShape(999.dp))
        .clearAndSetSemantics {
            contentDescription = "$text. Hold for $seconds seconds."
            role = Role.Button
            onClick(label = text) { complete(); true }
        }
        .pointerInput(seconds) {
            detectTapGestures(onPress = {
                val job = scope.launch {
                    val start = System.currentTimeMillis()
                    while (true) {
                        progress = ((System.currentTimeMillis() - start) / (seconds * 1000f)).coerceIn(0f, 1f)
                        if (progress >= 1f) break
                        delay(16)
                    }
                }
                val released = tryAwaitRelease()
                job.cancel()
                if (progress >= 1f) { progress = 0f; haptic.performHapticFeedback(HapticFeedbackType.LongPress); complete() }
                else { progress = 0f; if (released) shortTap() }
            })
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress).align(Alignment.CenterStart).background(Ocean.OnOrange.copy(alpha = .25f)))
        T(text, if (heightDp < 64) 15 else 18, if (danger) Ocean.Danger else Ocean.OnOrange, true)
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Sheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Ocean.Card,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().statusBarsPadding().imePadding().navigationBarsPadding()
            .padding(horizontal = 20.dp).padding(top = 8.dp, bottom = 24.dp)
            .verticalScroll(rememberScrollState())) {
            T(title, 20, Ocean.Text, true); Spacer(Modifier.height(12.dp)); content()
        }
    }
}
/**
 * Full-screen page (previous Bag layout): no bottom-sheet box, no
 * clipped header/Done under the status bar. Content scrolls inside.
 */
@Composable fun FullScreenSheet(onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(Ocean.Bg)
            .statusBarsPadding().imePadding().navigationBarsPadding()
            .padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 20.dp)
            .verticalScroll(rememberScrollState()), content = content)
    }
}
@Composable fun NumField(label: String, value: String, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(value, { onChange(it.filter { ch -> ch.isDigit() }) }, label = { Text(label, fontFamily = SpaceGrotesk) },
        singleLine = true, shape = RoundedCornerShape(Ocean.RadiusChip),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Ocean.Text, unfocusedTextColor = Ocean.Text,
            focusedBorderColor = Ocean.Orange, unfocusedBorderColor = Ocean.Border, focusedLabelColor = Ocean.Orange, unfocusedLabelColor = Ocean.Muted),
        modifier = Modifier.fillMaxWidth())
}
@Composable fun TextFieldOcean(label: String, value: String, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(value, onChange, label = { Text(label, fontFamily = SpaceGrotesk) },
        singleLine = true, shape = RoundedCornerShape(Ocean.RadiusChip),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Ocean.Text, unfocusedTextColor = Ocean.Text,
            focusedBorderColor = Ocean.Orange, unfocusedBorderColor = Ocean.Border, focusedLabelColor = Ocean.Orange, unfocusedLabelColor = Ocean.Muted),
        modifier = Modifier.fillMaxWidth())
}

/* ---------------- Scroll wheel picker (reusable) ---------------- */

/**
 * Vertical scroll wheel: the selected value sits centred in a highlighted
 * pill; drag/fling or tap a row to choose. Built on LazyColumn with snap
 * fling, so scrolling is smooth, settles exactly on a value, and nested
 * scrolling inside a sheet/page works. [onSelect] fires live as the
 * centred value changes while scrolling; external [selectedIndex]
 * changes (chips, presets) animate the wheel without echoing
 * intermediate values back. Default height shows five rows (180dp max,
 * even inside a fill-height column — a bounded but tall parent must
 * never stretch the wheel full-page); a shorter height in [modifier]
 * shrinks the rows to fit.
 */
@Composable fun WheelPicker(values: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val totalH = if (maxHeight == Dp.Infinity) 220.dp else maxHeight.coerceAtMost(240.dp)
        if (values.isEmpty()) { Box(Modifier.fillMaxWidth().height(totalH)); return@BoxWithConstraints }
        val itemH = totalH / 5
        val density = LocalDensity.current
        val itemPx = with(density) { itemH.toPx() }.coerceAtLeast(1f)
        val haptic = LocalHapticFeedback.current
        val wheelCtx = LocalContext.current
        val hapticsOn = remember { Prefs.getBool(wheelCtx, "haptics", true) }
        val scope = rememberCoroutineScope()
        val select by rememberUpdatedState(onSelect)
        val selected by rememberUpdatedState(selectedIndex)
        val state = rememberLazyListState(
            initialFirstVisibleItemIndex = selectedIndex.coerceIn(0, values.lastIndex)
        )
        // Last index this wheel reported (or was told to go to). An
        // external change is one that differs from it; our own reports
        // coming back through the parent must not re-animate the wheel.
        var lastReported by remember { mutableIntStateOf(selectedIndex.coerceIn(0, values.lastIndex)) }
        // Non-null while animating to an external/tapped target: centre
        // changes in between are not reported, so the parent value (and
        // this wheel) cannot chase intermediate rows.
        var programmaticTarget by remember { mutableStateOf<Int?>(null) }

        fun centerIndex(): Int {
            val pos = state.firstVisibleItemIndex +
                state.firstVisibleItemScrollOffset / itemPx
            return pos.roundToInt().coerceIn(0, values.lastIndex)
        }

        // Live reporting while the user scrolls/flings.
        LaunchedEffect(state, values.size, itemPx) {
            snapshotFlow { centerIndex() }.collect { i ->
                if (programmaticTarget == null && i != lastReported) {
                    lastReported = i
                    if (hapticsOn) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    select(i)
                }
            }
        }
        // Follow external changes when not scrolling; also recover if the
        // value list shrank below the current position.
        LaunchedEffect(selectedIndex, values.size) {
            val target = selectedIndex.coerceIn(0, values.lastIndex)
            if (target != lastReported && !state.isScrollInProgress) {
                lastReported = target
                programmaticTarget = target
                try {
                    state.animateScrollToItem(target)
                } catch (_: CancellationException) {
                    // User grabbed the wheel mid-animation; reporting
                    // resumes from wherever it settles.
                } finally {
                    if (programmaticTarget == target) programmaticTarget = null
                }
            }
        }
        // Snap backstop: if a scroll ends between rows (snap fling
        // normally prevents this), settle exactly on the nearest value
        // and make sure the parent holds that value.
        LaunchedEffect(state.isScrollInProgress, values.size) {
            if (!state.isScrollInProgress && programmaticTarget == null) {
                val i = centerIndex()
                val offset = state.firstVisibleItemIndex * itemPx +
                    state.firstVisibleItemScrollOffset
                if (abs(offset - i * itemPx) > 1f) {
                    programmaticTarget = i
                    try { state.animateScrollToItem(i) }
                    catch (_: CancellationException) {}
                    finally { if (programmaticTarget == i) programmaticTarget = null }
                }
                if (i != lastReported) { lastReported = i; select(i) }
                else if (selected.coerceIn(0, values.lastIndex) != i) select(i)
            }
        }

        Box(Modifier.fillMaxWidth().height(totalH).clip(RoundedCornerShape(18.dp)),
            contentAlignment = Alignment.Center) {
            // highlighted pill exactly on the centre row
            Box(Modifier.fillMaxWidth().height(itemH).clip(RoundedCornerShape(999.dp))
                .background(Ocean.Bg)
                .border(1.dp, Ocean.Orange.copy(alpha = .55f), RoundedCornerShape(999.dp)))
            // Continuous centre position for distance-based fade/scale.
            val centerPos by remember(state, itemPx) {
                derivedStateOf {
                    state.firstVisibleItemIndex +
                        state.firstVisibleItemScrollOffset / itemPx
                }
            }
            LazyColumn(
                state = state,
                flingBehavior = rememberSnapFlingBehavior(state),
                contentPadding = PaddingValues(vertical = (totalH - itemH) / 2),
                modifier = Modifier.fillMaxSize()
            ) {
                items(values.size) { i ->
                    val dist = abs(i - centerPos)
                    Box(Modifier.fillMaxWidth().height(itemH)
                        .clickable(remember { MutableInteractionSource() }, null) {
                            if (i != centerIndex()) {
                                lastReported = i
                                programmaticTarget = i
                                select(i)
                                scope.launch {
                                    try { state.animateScrollToItem(i) }
                                    catch (_: CancellationException) {}
                                    finally {
                                        if (programmaticTarget == i) programmaticTarget = null
                                    }
                                }
                            }
                        }, contentAlignment = Alignment.Center) {
                        Text(values[i],
                            color = if (dist < 0.5f) Ocean.Orange else Ocean.Muted,
                            fontSize = (if (dist < 0.5f)
                                (itemH.value * 0.62f).coerceIn(16f, 28f)
                            else (itemH.value * 0.54f).coerceIn(14f, 23f)).sp,
                            fontWeight = if (dist < 0.5f) FontWeight.Bold else FontWeight.Normal,
                            fontFamily = SpaceGrotesk, maxLines = 1,
                            modifier = Modifier.graphicsLayer(
                                alpha = (1f - dist * 0.28f).coerceIn(0.25f, 1f),
                                scaleX = 1f - dist * 0.07f, scaleY = 1f - dist * 0.07f))
                    }
                }
            }
        }
    }
}

/**
 * Hours + minutes scroll wheels with labels; both centre pills sit on the
 * same row, with the colon centred on that row too. The wheels shrink to
 * fit a narrow [modifier] width.
 */
@Composable fun DurationWheel(hours: Int, minutes: Int, maxHours: Int, onChange: (Int, Int) -> Unit, modifier: Modifier = Modifier, wheelHeight: Dp = 220.dp) {
    val maxH = maxHours.coerceAtLeast(0)
    val h = hours.coerceIn(0, maxH)
    val m = minutes.coerceIn(0, 59)
    val hourValues = remember(maxH) { (0..maxH).map { it.toString().padStart(2, '0') } }
    val minuteValues = remember { (0..59).map { it.toString().padStart(2, '0') } }
    // Latest values for the wheel callbacks: a fast scroll must not
    // report the other wheel's value from an older composition.
    val curH by rememberUpdatedState(h)
    val curM by rememberUpdatedState(m)
    val change by rememberUpdatedState(onChange)
    BoxWithConstraints(modifier) {
        val wheelW = if (maxWidth == Dp.Infinity) 84.dp
            else ((maxWidth - 22.dp) / 2).coerceIn(64.dp, 128.dp)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(18.dp), contentAlignment = Alignment.Center) { T("hours", 12, Ocean.Muted, true) }
                WheelPicker(hourValues, h, { change(it, curM) }, Modifier.width(wheelW).height(wheelHeight))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(18.dp))
                Box(Modifier.width(22.dp).height(wheelHeight), contentAlignment = Alignment.Center) {
                    T(":", 26, Ocean.Muted, true)
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(18.dp), contentAlignment = Alignment.Center) { T("minutes", 12, Ocean.Muted, true) }
                WheelPicker(minuteValues, m, { change(curH, it) }, Modifier.width(wheelW).height(wheelHeight))
            }
        }
    }
}


/* ---------------- Shared time-picker sheets ----------------
 * One picker design for every time choice in the app: big selected
 * value, quick preset chips, smooth scroll wheels (any custom value),
 * one Save/Done button. Clock times get AM/PM + :00/:15/:30/:45
 * minute chips; durations get minute presets. Callers keep their own
 * storage/validation rules via [minMin] and the save callback. */

private fun clockLabel(mins: Int): String {
    val h24 = (mins / 60).coerceIn(0, 23); val m = mins % 60
    val h = if (h24 % 12 == 0) 12 else h24 % 12
    return "$h:${m.toString().padStart(2, '0')} ${if (h24 < 12) "AM" else "PM"}"
}

@Composable private fun PickerChips(labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, label ->
            val sel = i == selected
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(999.dp))
                .background(if (sel) Ocean.Orange else Ocean.Bg)
                .border(1.dp, if (sel) Ocean.Orange else Ocean.Border, RoundedCornerShape(999.dp))
                .clickable(role = Role.Button) { onPick(i) }
                .padding(horizontal = 6.dp, vertical = 10.dp), contentAlignment = Alignment.Center) {
                T(label, 13, if (sel) Ocean.OnOrange else Ocean.Muted, true)
            }
        }
    }
}


/** Preset duration chips + Custom. Preset tap selects directly and
 *  never opens a picker; only Custom opens the wheel sheet. */
@Composable fun PresetDurationRow(label: String, valueMin: Int,
                                presetsMin: List<Int>, locked: Boolean = false,
                                maxHours: Int = 99,
                                onLocked: () -> Unit = {},
                                onChange: (Int) -> Unit) {
    var customOpen by remember(label) { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        presetsMin.forEach { m ->
            val sel = valueMin == m
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(RoundedCornerShape(999.dp))
                .background(if (sel) Ocean.Orange else Ocean.Bg)
                .border(1.dp, if (sel) Ocean.Orange else Ocean.Border, RoundedCornerShape(999.dp))
                .semantics { contentDescription = "$label ${fmtMin(m)}"; selected = sel }
                .clickable(role = Role.Button) { if (locked) onLocked() else onChange(m) }
                .padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                T(fmtMin(m), 13, if (sel) Ocean.OnOrange else Ocean.Muted, true)
            }
        }
        val customSel = valueMin !in presetsMin
        Box(Modifier.weight(1.4f).heightIn(min = 48.dp).clip(RoundedCornerShape(999.dp))
            .background(if (customSel) Ocean.Orange else Ocean.Bg)
            .border(1.dp, if (customSel) Ocean.Orange else Ocean.Border, RoundedCornerShape(999.dp))
            .semantics { contentDescription = "$label Custom"; selected = customSel }
            .clickable(role = Role.Button) { if (locked) onLocked() else customOpen = true }
            .padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
            T(if (customSel) fmtMin(valueMin) else "Custom", 13,
                if (customSel) Ocean.OnOrange else Ocean.Muted, true)
        }
    }
    if (customOpen) DurationPickerSheet(label, valueMin, maxHours = maxHours,
        presetsMin = presetsMin, saveLabel = "Done",
        onDismiss = { customOpen = false }) { onChange(it); customOpen = false }
}

/** Duration sheet: preset chips + hours/minutes wheels (custom kept).
 *  Value is total minutes; Save refuses anything under [minMin]. */
@Composable fun DurationPickerSheet(title: String, initialMin: Int, maxHours: Int = 99,
                                  presetsMin: List<Int> = listOf(5, 10, 15, 30, 60),
                                  minMin: Int = 1, saveLabel: String = "Save",
                                  onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    val ctx = LocalContext.current
    var draft by remember(title, initialMin) { mutableStateOf(initialMin.coerceIn(0, maxHours * 60 + 59)) }
    Sheet(title, onDismiss) {
        T(fmtMin(draft), 28, Ocean.Orange, true)
        Spacer(Modifier.height(8.dp))
        DurationWheel(hours = (draft / 60).coerceIn(0, maxHours), minutes = draft % 60,
            maxHours = maxHours, onChange = { h, m -> draft = h * 60 + m },
            modifier = Modifier.fillMaxWidth(), wheelHeight = 180.dp)
        Spacer(Modifier.height(12.dp))
        PrimaryBtn(saveLabel, Modifier.fillMaxWidth()) {
            if (draft < minMin) toast(ctx, "Pick at least ${fmtMin(minMin)}")
            else onSave(draft)
        }
    }
}

/** Clock-time sheet: AM/PM toggle + hour/minute wheels (any custom
 *  time) + :00/:15/:30/:45 minute chips. Value is minutes from
 *  midnight (0–1439). */
@Composable fun ClockTimePickerSheet(title: String, initialMin: Int,
                                   onDismiss: () -> Unit, onSave: (Int) -> Unit) {
    var draft by remember(title, initialMin) { mutableStateOf(initialMin.coerceIn(0, 1439)) }
    val h24 = draft / 60; val minute = draft % 60
    val pm = h24 >= 12; val h12 = if (h24 % 12 == 0) 12 else h24 % 12
    fun emit(h: Int, m: Int, isPm: Boolean) { draft = ((h % 12) + if (isPm) 12 else 0) * 60 + m }
    Sheet(title, onDismiss) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            T(clockLabel(draft), 28, Ocean.Orange, true, Modifier.weight(1f))
            Row(Modifier.clip(RoundedCornerShape(999.dp)).background(Ocean.Bg)
                .border(1.dp, Ocean.Border, RoundedCornerShape(999.dp)).padding(3.dp)) {
                listOf("AM", "PM").forEach { ap ->
                    val sel = (ap == "PM") == pm
                    Box(Modifier.clip(RoundedCornerShape(999.dp))
                        .background(if (sel) Ocean.Orange else Ocean.Black.copy(alpha = 0f))
                        .semantics { contentDescription = ap; selected = sel }
                        .clickable(role = Role.Tab) { emit(h12, minute, ap == "PM") }
                        .heightIn(min = 48.dp).padding(horizontal = 18.dp, vertical = 9.dp),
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
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(18.dp), contentAlignment = Alignment.Center) { T("hour", 12, Ocean.Muted, true) }
                WheelPicker(hourValues, h12 - 1, { emit(it + 1, minute, pm) },
                    Modifier.width(112.dp).height(180.dp))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(18.dp))
                Box(Modifier.width(24.dp).height(180.dp), contentAlignment = Alignment.Center) {
                    T(":", 30, Ocean.Muted, true)
                }
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.height(18.dp), contentAlignment = Alignment.Center) { T("minutes", 12, Ocean.Muted, true) }
                WheelPicker(minuteValues, minute, { emit(h12, it, pm) },
                    Modifier.width(112.dp).height(180.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        PrimaryBtn("Done", Modifier.fillMaxWidth()) { onSave(draft) }
    }
}

/** Permission honesty: when a feature is set but a permission it
 *  needs is off, say so on the card with a Fix button. Other
 *  features keep working; nothing fails silently. */
@Composable fun PermWarning(needed: List<String>) {
    val ctx = LocalContext.current
    var tick by remember { mutableStateOf(0) }
    OnResumeEffect { tick++ }
    val missing = remember(tick, needed) {
        needed.filter { id ->
            when (id) {
                "accessibility" -> !Perms.accessibilityAlive(ctx)
                "usage" -> !Perms.usage(ctx)
                "overlay" -> !Perms.overlay(ctx)
                "notifications" -> !Perms.notifications(ctx)
                "alarms" -> !Perms.alarms(ctx)
                else -> false
            }
        }
    }
    if (missing.isEmpty()) return
    val index = mapOf("accessibility" to 0, "usage" to 1, "overlay" to 2,
        "notifications" to 3, "alarms" to 4)
    Spacer(Modifier.height(8.dp))
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
        .background(Ocean.DeepOrange.copy(alpha = .12f))
        .border(1.dp, Ocean.DeepOrange, RoundedCornerShape(14.dp))
        .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        T("⚠ Not working — permission needed", 13, Ocean.DeepOrange, true,
            Modifier.weight(1f))
        SmallBtn("Fix", Ocean.Orange) {
            openPermission(ctx, index[missing.first()] ?: 0)
        }
    }
}

/* ---------------- Local inbox (bell) ---------------- */

data class InboxItem(val id: String, val title: String, val body: String, val at: Long, val read: Boolean,
    val link: String = "", val linkTitle: String = "")

object InboxStore {
    private fun load(c: Context): MutableList<InboxItem> {
        val out = mutableListOf<InboxItem>()
        try {
            val a = JSONArray(Prefs.getStr(c, "inboxJson", "[]"))
            for (i in 0 until a.length()) { val o = a.getJSONObject(i)
                out.add(InboxItem(o.optString("id"), o.optString("title"), o.optString("body"), o.optLong("at"), o.optBoolean("read"),
                    o.optString("link"), o.optString("linkTitle"))) }
        } catch (_: Exception) {}
        return out
    }
    private fun save(c: Context, list: List<InboxItem>) {
        val a = JSONArray()
        list.take(50).forEach { val o = JSONObject()
            o.put("id", it.id); o.put("title", it.title); o.put("body", it.body); o.put("at", it.at); o.put("read", it.read)
            o.put("link", it.link); o.put("linkTitle", it.linkTitle); a.put(o) }
        Prefs.setStr(c, "inboxJson", a.toString())
    }
    /**
     * Notification preview inbox. One-time reset (4.8.0): all old
     * notifications are deleted and a single Welcome notification is
     * seeded, with a WhatsApp Channel link card. Future notifications
     * can carry any link card via [InboxItem.link] / [InboxItem.linkTitle].
     * Returns all items, newest first.
     */
    fun items(c: Context): List<InboxItem> {
        if (!Prefs.getBool(c, "inboxWelcome480")) {
            val welcome = InboxItem(
                "welcome", "Welcome to BlockOn",
                "Break your addiction, focus deep, and watch your study grow.\n\n" +
                "Join the WhatsApp Channel for app updates, new features and study tips.",
                System.currentTimeMillis(), false,
                "https://whatsapp.com/channel/0029Vb9hs0ZAInPjTiDNqH3X", "Miskatul Miskat \u26A1")
            save(c, listOf(welcome))
            Prefs.setBool(c, "inboxWelcome480", true)
            return listOf(welcome)
        }
        return load(c).sortedByDescending { it.at }
    }
    fun unread(c: Context): Int = items(c).count { !it.read }
    fun markRead(c: Context, id: String) { save(c, load(c).map { if (it.id == id) it.copy(read = true) else it }) }
}

/**
 * Calendar days from today to the exam date (day-start to day-start),
 * so Settings and the header pill always agree: exam tomorrow = 1,
 * today = 0, yesterday = -1, whatever the time of day. The header
 * should use this same function.
 */
fun examDaysLeft(examMs: Long, nowMs: Long = System.currentTimeMillis()): Int =
    BlockOnLogic.examDaysLeft(examMs, nowMs)

/** True while a routine / focus / study lock is running: Shield and
 *  Settings data edits (reset, import, Bag) stay locked until it ends. */
fun lockRunning(c: Context): Boolean =
    Prefs.routineActiveNow(c) != null || Prefs.sessionBlockingNow(c)

/** Runs [action] every time the screen resumes, so permission and
 *  lock states never go stale after returning from system Settings. */
@Composable fun OnResumeEffect(action: () -> Unit) {
    val ctx = LocalContext.current
    val latest by rememberUpdatedState(action)
    DisposableEffect(ctx) {
        val activity = ctx as? androidx.activity.ComponentActivity
        if (activity == null) {
            onDispose { }
        } else {
            val observer = object : androidx.lifecycle.DefaultLifecycleObserver {
                override fun onResume(owner: androidx.lifecycle.LifecycleOwner) { latest() }
            }
            activity.lifecycle.addObserver(observer)
            onDispose { activity.lifecycle.removeObserver(observer) }
        }
    }
}
