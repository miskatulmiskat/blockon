package com.miskatul.blockon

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
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable fun OceanBg(content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Ocean.BgTop, Ocean.Bg))), content = content)
}
@Composable fun T(text: String, size: Int = 16, color: Color = Ocean.Text, bold: Boolean = false, modifier: Modifier = Modifier) {
    Text(text, modifier, color = color, fontSize = size.sp, fontFamily = SpaceGrotesk, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
}
@Composable fun OceanCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    var m = modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Ocean.Card).border(1.dp, Ocean.Muted.copy(alpha = .18f), RoundedCornerShape(24.dp))
    if (onClick != null) m = m.clickable { onClick() }
    Column(m.padding(18.dp), content = content)
}
@Composable fun PrimaryBtn(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val click by rememberUpdatedState(onClick)
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) .96f else 1f, label = "press")
    Box(modifier.scale(scale).clip(RoundedCornerShape(999.dp))
        .background(if (enabled) Brush.horizontalGradient(listOf(Color(0xFFFFB36E), Ocean.Orange)) else Brush.horizontalGradient(listOf(Color.Gray, Color.Gray)))
        .pointerInput(enabled) { detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false; if (enabled) click() }) }
        .padding(horizontal = 22.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
        T(text, 16, Color(0xFF1A0E00), true)
    }
}
@Composable fun GhostBtn(text: String, modifier: Modifier = Modifier, color: Color = Ocean.Orange, onClick: () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(999.dp)).border(1.dp, color.copy(alpha = .6f), RoundedCornerShape(999.dp))
        .clickable { onClick() }.padding(horizontal = 18.dp, vertical = 11.dp), contentAlignment = Alignment.Center) { T(text, 15, color, true) }
}
/** Small themed pill button (onboarding Skip / Back, header Support). */
@Composable fun SmallBtn(text: String, color: Color = Ocean.Orange, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(999.dp)).background(color.copy(alpha = .14f))
        .border(1.dp, color.copy(alpha = .55f), RoundedCornerShape(999.dp))
        .clickable { onClick() }.padding(horizontal = 14.dp, vertical = 7.dp), contentAlignment = Alignment.Center) {
        T(text, 13, color, true)
    }
}
@Composable fun Chip(text: String, selected: Boolean, color: Color = Ocean.Orange, onClick: () -> Unit) {
    Box(Modifier.clip(RoundedCornerShape(999.dp))
        .background(if (selected) color else Ocean.Card)
        .border(1.dp, if (selected) color else Ocean.Muted.copy(alpha = .3f), RoundedCornerShape(999.dp))
        .clickable { onClick() }.padding(horizontal = 16.dp, vertical = 9.dp)) {
        T(text, 14, if (selected) Color(0xFF10131A) else Ocean.Text, selected)
    }
}
@Composable fun Seg(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(999.dp)).background(Ocean.Card).padding(4.dp)) {
        options.forEach { o ->
            Box(Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                .background(if (o == selected) Brush.horizontalGradient(listOf(Color(0xFFFFB36E), Ocean.Orange)) else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent)))
                .clickable { onSelect(o) }.padding(vertical = 11.dp), contentAlignment = Alignment.Center) {
                T(o, 15, if (o == selected) Color(0xFF1A0E00) else Ocean.Muted, o == selected)
            }
        }
    }
}
/** Compact Timer/Pomodoro switch for the one-page Home. */
@Composable fun SegSmall(options: List<String>, selected: String, modifier: Modifier = Modifier, onSelect: (String) -> Unit) {
    Row(modifier.clip(RoundedCornerShape(999.dp)).background(Ocean.Card)
        .border(1.dp, Ocean.Muted.copy(alpha = .2f), RoundedCornerShape(999.dp)).padding(3.dp)) {
        options.forEach { o ->
            Box(Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                .background(if (o == selected) Brush.horizontalGradient(listOf(Color(0xFFFFB36E), Ocean.Orange)) else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent)))
                .clickable { onSelect(o) }.padding(vertical = 7.dp), contentAlignment = Alignment.Center) {
                T(o, 14, if (o == selected) Color(0xFF1A0E00) else Ocean.Muted, o == selected)
            }
        }
    }
}
@Composable fun OceanSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    Switch(checked, onChange, colors = SwitchDefaults.colors(
        checkedThumbColor = Color.White, checkedTrackColor = Ocean.Orange,
        uncheckedThumbColor = Ocean.Muted, uncheckedTrackColor = Ocean.Card, uncheckedBorderColor = Ocean.Muted))
}
@Composable fun SettingRow(title: String, sub: String = "", trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) { T(title, 16); if (sub.isNotEmpty()) T(sub, 13, Ocean.Muted) }
        trailing()
    }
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
    var progress by remember { mutableStateOf(0f) }
    val scope = rememberCoroutineScope()
    Box(modifier.fillMaxWidth().height(heightDp.dp).clip(RoundedCornerShape(999.dp))
        .background(if (danger) Brush.horizontalGradient(listOf(Ocean.Danger.copy(alpha = .25f), Ocean.Danger.copy(alpha = .25f)))
                    else Brush.horizontalGradient(listOf(Color(0xFFFFB36E), Ocean.Orange)))
        .border(if (danger) 1.dp else 0.dp, Ocean.Danger.copy(alpha = .6f), RoundedCornerShape(999.dp))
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
                if (progress >= 1f) { progress = 0f; complete() }
                else { progress = 0f; if (released) shortTap() }
            })
        }, contentAlignment = Alignment.Center) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(progress).align(Alignment.CenterStart).background(Color.White.copy(alpha = .35f)))
        T(text, if (heightDp < 64) 15 else 18, if (danger) Ocean.Danger else Color(0xFF1A0E00), true)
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
        Column(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Ocean.BgTop, Ocean.Bg)))
            .statusBarsPadding().imePadding().navigationBarsPadding()
            .padding(horizontal = 20.dp).padding(top = 14.dp, bottom = 20.dp)
            .verticalScroll(rememberScrollState()), content = content)
    }
}
@Composable fun NumField(label: String, value: String, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(value, { onChange(it.filter { ch -> ch.isDigit() }) }, label = { Text(label, fontFamily = SpaceGrotesk) },
        singleLine = true, shape = RoundedCornerShape(18.dp),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Ocean.Text, unfocusedTextColor = Ocean.Text,
            focusedBorderColor = Ocean.Orange, unfocusedBorderColor = Ocean.Muted, focusedLabelColor = Ocean.Orange, unfocusedLabelColor = Ocean.Muted),
        modifier = Modifier.fillMaxWidth())
}
@Composable fun TextFieldOcean(label: String, value: String, onChange: (String) -> Unit) {
    val focus = LocalFocusManager.current
    OutlinedTextField(value, onChange, label = { Text(label, fontFamily = SpaceGrotesk) },
        singleLine = true, shape = RoundedCornerShape(18.dp),
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Ocean.Text, unfocusedTextColor = Ocean.Text,
            focusedBorderColor = Ocean.Orange, unfocusedBorderColor = Ocean.Muted, focusedLabelColor = Ocean.Orange, unfocusedLabelColor = Ocean.Muted),
        modifier = Modifier.fillMaxWidth())
}

/* ---------------- Hours / minutes picker (reusable) ---------------- */

@Composable private fun StepperColumn(value: Int, label: String, onStep: (Int) -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(44.dp, 34.dp).clip(RoundedCornerShape(12.dp)).background(Ocean.Bg)
            .border(1.dp, Ocean.Orange.copy(alpha = .5f), RoundedCornerShape(12.dp))
            .clickable { onStep(1) }, contentAlignment = Alignment.Center) { T("+", 20, Ocean.Orange, true) }
        T(value.toString().padStart(2, '0'), 40, Ocean.Text, true)
        T(label, 12, Ocean.Muted)
        Spacer(Modifier.height(4.dp))
        Box(Modifier.size(44.dp, 34.dp).clip(RoundedCornerShape(12.dp)).background(Ocean.Bg)
            .border(1.dp, Ocean.Muted.copy(alpha = .45f), RoundedCornerShape(12.dp))
            .clickable { onStep(-1) }, contentAlignment = Alignment.Center) { T("−", 20, Ocean.Muted, true) }
    }
}

/**
 * Inline wheel-like hours/minutes fields: +/− steppers with the label under
 * each number. [totalMinutes] is the single source of truth; minutes step by
 * [minuteStep] (wrapping into hours), hours step by 1. Total is clamped to
 * [minMinutes]..[maxMinutes].
 */
@Composable fun HourMinuteFields(totalMinutes: Int, maxMinutes: Int = 720, minMinutes: Int = 1,
                             minuteStep: Int = 5, onChange: (Int) -> Unit) {
    fun emit(next: Int) = onChange(next.coerceIn(minMinutes, maxMinutes))
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.Center) {
        StepperColumn(totalMinutes / 60, "hours") { d -> emit(totalMinutes + d * 60) }
        T(":", 34, Ocean.Muted, true, Modifier.padding(horizontal = 8.dp, vertical = 34.dp))
        StepperColumn(totalMinutes % 60, "minutes") { d -> emit(totalMinutes + d * minuteStep) }
    }
}

/**
 * Bottom-sheet hours/minutes picker used when the dial is tapped.
 * Steppers plus quick chips; confirm returns total minutes.
 */
@Composable fun HourMinutePicker(title: String = "Set time", initialMinutes: Int, maxMinutes: Int = 720,
                             minMinutes: Int = 1, onDismiss: () -> Unit, onConfirm: (Int) -> Unit) {
    var total by remember(initialMinutes, minMinutes, maxMinutes) { mutableStateOf(initialMinutes.coerceIn(minMinutes, maxMinutes)) }
    Sheet(title, onDismiss) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            HourMinuteFields(total, maxMinutes, minMinutes) { total = it }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0, 5, 10, 15, 25, 30, 45).forEach { m ->
                Box(Modifier.weight(1f).clip(RoundedCornerShape(999.dp))
                    .background(if (total % 60 == m) Ocean.Orange else Ocean.Bg)
                    .border(1.dp, if (total % 60 == m) Ocean.Orange else Ocean.Muted.copy(alpha = .35f), RoundedCornerShape(999.dp))
                    .clickable { total = ((total / 60) * 60 + m).coerceIn(minMinutes, maxMinutes) }
                    .padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                    T("$m", 13, if (total % 60 == m) Color(0xFF10131A) else Ocean.Text, total % 60 == m)
                }
            }
        }
        T("minutes", 12, Ocean.Muted, modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp))
        Spacer(Modifier.height(12.dp))
        T("Total: ${fmtMin(total)}", 15, Ocean.Orange, true, Modifier.align(Alignment.CenterHorizontally))
        Spacer(Modifier.height(14.dp))
        PrimaryBtn("Set time", Modifier.fillMaxWidth()) { onConfirm(total); onDismiss() }
    }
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
        val totalH = if (maxHeight == Dp.Infinity) 180.dp else maxHeight.coerceAtMost(180.dp)
        if (values.isEmpty()) { Box(Modifier.fillMaxWidth().height(totalH)); return@BoxWithConstraints }
        val itemH = totalH / 5
        val density = LocalDensity.current
        val itemPx = with(density) { itemH.toPx() }.coerceAtLeast(1f)
        val haptic = LocalHapticFeedback.current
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
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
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
                .background(Ocean.Orange.copy(alpha = .16f))
                .border(1.dp, Ocean.Orange.copy(alpha = .65f), RoundedCornerShape(999.dp)))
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
                            color = if (dist < 0.5f) Ocean.Text else Ocean.Muted,
                            fontSize = (if (dist < 0.5f)
                                (itemH.value * 0.6f).coerceIn(14f, 22f)
                            else (itemH.value * 0.52f).coerceIn(12f, 19f)).sp,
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
@Composable fun DurationWheel(hours: Int, minutes: Int, maxHours: Int, onChange: (Int, Int) -> Unit, modifier: Modifier = Modifier, wheelHeight: Dp = 180.dp) {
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
            else ((maxWidth - 22.dp) / 2).coerceIn(52.dp, 96.dp)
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

/* ---------------- Compact bag row (Home + session) ---------------- */

/**
 * One compact row: custom dialer icon (always allowed) + up to 4 bag apps +
 * dashed empty slots. Tapping phone/bag launches them; tapping a dashed
 * slot (or the row when [onEdit] is set and [launch] is false) edits the bag.
 */
@Composable fun BagRow(launch: Boolean = true, onEdit: (() -> Unit)? = null) {
    val ctx = LocalContext.current
    val bag = Prefs.bag(ctx).toList()
    Row(Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp,
            if (onEdit == null) Alignment.CenterHorizontally else Alignment.Start),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(15.dp))
            .clickable {
                if (launch) try { ctx.startActivity(Intent(Intent.ACTION_DIAL)) } catch (_: Exception) {}
                else onEdit?.invoke()
            }, contentAlignment = Alignment.Center) {
            DialerIcon(Modifier.size(48.dp))
        }
        bag.forEach { pkg ->
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(15.dp)).background(Ocean.Bg)
                .clickable {
                    if (launch) ctx.packageManager.getLaunchIntentForPackage(pkg)?.let { ctx.startActivity(it) }
                    else onEdit?.invoke()
                }, contentAlignment = Alignment.Center) { AppIcon(pkg, 38) }
        }
        repeat((4 - bag.size).coerceAtLeast(0)) {
            Box(Modifier.size(48.dp).clip(RoundedCornerShape(15.dp))
                .drawBehind {
                    drawRoundRect(Ocean.Muted.copy(alpha = .55f), Offset(1f, 1f),
                        Size(size.width - 2f, size.height - 2f), CornerRadius(15.dp.toPx()),
                        style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(9f, 7f))))
                }
                .clickable { onEdit?.invoke() }, contentAlignment = Alignment.Center) {
                T("+", 22, Ocean.Orange, true)
            }
        }
        if (onEdit != null) {
            Spacer(Modifier.weight(1f))
            SmallBtn("Edit") { onEdit() }
        }
    }
}

/* ---------------- Local inbox (bell) ---------------- */

data class InboxItem(val id: String, val title: String, val body: String, val at: Long, val read: Boolean)

object InboxStore {
    private fun load(c: Context): MutableList<InboxItem> {
        val out = mutableListOf<InboxItem>()
        try {
            val a = JSONArray(Prefs.getStr(c, "inboxJson", "[]"))
            for (i in 0 until a.length()) { val o = a.getJSONObject(i)
                out.add(InboxItem(o.optString("id"), o.optString("title"), o.optString("body"), o.optLong("at"), o.optBoolean("read"))) }
        } catch (_: Exception) {}
        return out
    }
    private fun save(c: Context, list: List<InboxItem>) {
        val a = JSONArray()
        list.take(50).forEach { val o = JSONObject()
            o.put("id", it.id); o.put("title", it.title); o.put("body", it.body); o.put("at", it.at); o.put("read", it.read); a.put(o) }
        Prefs.setStr(c, "inboxJson", a.toString())
    }
    /** Seeds update notes once, locally. Returns all items, newest first. */
    fun items(c: Context): List<InboxItem> {
        val list = load(c)
        if (!Prefs.getBool(c, "inboxSeed470")) {
            list.add(0, InboxItem("v470", "BlockOn 4.7.0 is here",
                "Bag full-screen, Study goal and Sessions fixed, scroll time pickers back, correct app icons, and a new landscape timer.",
                System.currentTimeMillis(), false))
            save(c, list); Prefs.setBool(c, "inboxSeed470", true)
        }
        if (!Prefs.getBool(c, "inboxSeed450")) {
            list.add(0, InboxItem("v460", "BlockOn 4.6.0 is here",
                "Session finish, Pomodoro, Study, Shield, Achievement and Donation improved. Smooth everywhere.",
                System.currentTimeMillis(), false))
            save(c, list); Prefs.setBool(c, "inboxSeed450", true)
        }
        if (!Prefs.getBool(c, "inboxSeed432")) {
            list.add(0, InboxItem("v433", "BlockOn 4.3.3 is here",
                "New Pomodoro — big Focus card, Break and Cycles cards, a journey bar, and an animated wave slider to set your time.",
                System.currentTimeMillis(), false))
            list.add(0, InboxItem("v432", "BlockOn 4.3.2 is here",
                "A redesigned weekly study report card, smoother keyboard, " +
                "and setup and block-screen fixes. " +
                "Thank you for diving with BlockOn.",
                System.currentTimeMillis(), false))
            save(c, list); Prefs.setBool(c, "inboxSeed432", true)
        }
        if (!Prefs.getBool(c, "inboxSeed430")) {
            list.add(0, InboxItem("v430", "BlockOn 4.3.0 is here",
                "Scroll-wheel time pickers, a cleaner header and bottom bar, and " +
                "a flip timer with Pomodoro built in. " +
                "Thank you for diving with BlockOn.",
                System.currentTimeMillis(), false))
            save(c, list); Prefs.setBool(c, "inboxSeed430", true)
        }
        return list.sortedByDescending { it.at }
    }
    fun unread(c: Context): Int = items(c).count { !it.read }
    fun markAllRead(c: Context) { save(c, load(c).map { it.copy(read = true) }) }
    fun markRead(c: Context, id: String) { save(c, load(c).map { if (it.id == id) it.copy(read = true) else it }) }
}
