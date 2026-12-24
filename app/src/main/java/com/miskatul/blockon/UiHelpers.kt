package com.miskatul.blockon

import android.content.*
import android.net.Uri
import android.widget.ImageView
import android.widget.Toast
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import com.miskatul.blockon.ui.Ocean
import com.miskatul.blockon.ui.SpaceGrotesk
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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
@Composable fun GhostBtn(text: String, modifier: Modifier = Modifier, color: Color = Ocean.Aqua, onClick: () -> Unit) {
    Box(modifier.clip(RoundedCornerShape(999.dp)).border(1.dp, color.copy(alpha = .6f), RoundedCornerShape(999.dp))
        .clickable { onClick() }.padding(horizontal = 18.dp, vertical = 11.dp), contentAlignment = Alignment.Center) { T(text, 15, color, true) }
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
    AndroidView(factory = { c -> ImageView(c).apply { setImageDrawable(Apps.icon(c, pkg)) } },
        modifier = Modifier.size(size.dp), update = { it.setImageDrawable(Apps.icon(ctx, pkg)) })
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
@Composable fun HoldButton(text: String, seconds: Int = 1, modifier: Modifier = Modifier, onComplete: () -> Unit, onShortTap: () -> Unit = {}) {
    val complete by rememberUpdatedState(onComplete)
    val shortTap by rememberUpdatedState(onShortTap)
    var progress by remember { mutableStateOf(0f) }
    val scope = rememberCoroutineScope()
    Box(modifier.fillMaxWidth().height(64.dp).clip(RoundedCornerShape(999.dp))
        .background(Brush.horizontalGradient(listOf(Color(0xFFFFB36E), Ocean.Orange)))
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
        T(text, 18, Color(0xFF1A0E00), true)
    }
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable fun Sheet(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = Ocean.Card) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).padding(bottom = 32.dp)
            .verticalScroll(rememberScrollState())) {
            T(title, 20, Ocean.Text, true); Spacer(Modifier.height(12.dp)); content()
        }
    }
}
@Composable fun NumField(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, { onChange(it.filter { ch -> ch.isDigit() }) }, label = { Text(label, fontFamily = SpaceGrotesk) },
        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Ocean.Text, unfocusedTextColor = Ocean.Text,
            focusedBorderColor = Ocean.Aqua, unfocusedBorderColor = Ocean.Muted, focusedLabelColor = Ocean.Aqua, unfocusedLabelColor = Ocean.Muted),
        modifier = Modifier.fillMaxWidth())
}
@Composable fun TextFieldOcean(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value, onChange, label = { Text(label, fontFamily = SpaceGrotesk) },
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = Ocean.Text, unfocusedTextColor = Ocean.Text,
            focusedBorderColor = Ocean.Aqua, unfocusedBorderColor = Ocean.Muted, focusedLabelColor = Ocean.Aqua, unfocusedLabelColor = Ocean.Muted),
        modifier = Modifier.fillMaxWidth())
}
