package com.miskatul.blockon.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miskatul.blockon.R
import kotlin.math.*

object Ocean {
    val Bg = Color(0xFF040814); val BgTop = Color(0xFF0E2A4F); val Card = Color(0xFF0C1F3D)
    val Orange = Color(0xFFFF8A2B); val Aqua = Color(0xFF3EF2D0); val Text = Color(0xFFEAF4FF)
    val Muted = Color(0xFF8FB0CC); val Danger = Color(0xFFFF5C6C)
}
val SpaceGrotesk = FontFamily(Font(R.font.space_grotesk))

/** BlockOn shield mark (replaces the old mascot everywhere in these files). */
@Composable
fun ShieldMark(modifier: Modifier = Modifier, color: Color = Ocean.Orange) {
    Canvas(modifier.size(120.dp)) {
        val u = size.minDimension / 100f
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        val shield = Path().apply {
            moveTo(50f * u, 4f * u)
            cubicTo(62f * u, 12f * u, 74f * u, 15f * u, 88f * u, 16f * u)
            cubicTo(88f * u, 48f * u, 80f * u, 78f * u, 50f * u, 96f * u)
            cubicTo(20f * u, 78f * u, 12f * u, 48f * u, 12f * u, 16f * u)
            cubicTo(26f * u, 15f * u, 38f * u, 12f * u, 50f * u, 4f * u)
            close()
        }
        drawPath(shield, Brush.verticalGradient(listOf(color, color.copy(alpha = .72f))))
        // power symbol cut into the shield
        drawArc(Color(0xFF1A0E00), -55f, 290f, false, p(33f, 30f), Size(34f * u, 34f * u),
            style = Stroke(7f * u, cap = StrokeCap.Round))
        drawLine(Color(0xFF1A0E00), p(50f, 24f), p(50f, 46f), 7f * u, StrokeCap.Round)
    }
}

/** Custom, distinct dialer icon: green rounded square + white handset. */
@Composable
fun DialerIcon(modifier: Modifier = Modifier) {
    Canvas(modifier.size(44.dp)) {
        val u = size.minDimension / 100f
        drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF2EE06F), Color(0xFF12A94B))),
            cornerRadius = CornerRadius(26f * u))
        val handset = Path().apply {
            // classic handset silhouette, drawn in a 100x100 box
            moveTo(30f * u, 18f * u)
            cubicTo(26f * u, 18f * u, 22f * u, 21f * u, 22f * u, 26f * u)
            cubicTo(22f * u, 50f * u, 50f * u, 78f * u, 74f * u, 78f * u)
            cubicTo(79f * u, 78f * u, 82f * u, 74f * u, 82f * u, 70f * u)
            lineTo(82f * u, 62f * u)
            cubicTo(82f * u, 58f * u, 79f * u, 55f * u, 75f * u, 54f * u)
            lineTo(62f * u, 51f * u)
            cubicTo(58f * u, 50f * u, 54f * u, 52f * u, 52f * u, 56f * u)
            cubicTo(44f * u, 50f * u, 38f * u, 44f * u, 33f * u, 36f * u)
            cubicTo(37f * u, 34f * u, 39f * u, 30f * u, 38f * u, 26f * u)
            lineTo(35f * u, 21f * u)
            cubicTo(34f * u, 19f * u, 32f * u, 18f * u, 30f * u, 18f * u)
            close()
        }
        drawPath(handset, Color.White)
    }
}

/** Custom settings icon: three sliders with knobs (not the stock gear). */
@Composable
fun SlidersIcon(modifier: Modifier = Modifier, color: Color = Ocean.Aqua) {
    Canvas(modifier.size(24.dp)) {
        val u = size.minDimension / 100f
        val rows = listOf(26f to 66f, 50f to 34f, 74f to 58f)
        rows.forEach { (y, knobX) ->
            drawLine(color.copy(alpha = .45f), Offset(10f * u, y * u), Offset(90f * u, y * u), 8f * u, StrokeCap.Round)
            drawCircle(color, 13f * u, Offset(knobX * u, y * u))
            drawCircle(Ocean.Bg, 5.5f * u, Offset(knobX * u, y * u))
        }
    }
}

/** Custom bell icon for the header inbox. */
@Composable
fun BellIcon(modifier: Modifier = Modifier, color: Color = Ocean.Text) {
    Canvas(modifier.size(24.dp)) {
        val u = size.minDimension / 100f
        val bell = Path().apply {
            moveTo(50f * u, 10f * u)
            cubicTo(68f * u, 10f * u, 76f * u, 24f * u, 76f * u, 44f * u)
            cubicTo(76f * u, 60f * u, 80f * u, 68f * u, 86f * u, 74f * u)
            lineTo(14f * u, 74f * u)
            cubicTo(20f * u, 68f * u, 24f * u, 60f * u, 24f * u, 44f * u)
            cubicTo(24f * u, 24f * u, 32f * u, 10f * u, 50f * u, 10f * u)
            close()
        }
        drawPath(bell, color)
        drawCircle(color, 8f * u, Offset(50f * u, 86f * u))
    }
}

/**
 * Porthole time dial. Drag around the ring to change minutes; a tap anywhere
 * on the dial calls [onTap] (callers open the hours/minutes picker).
 * Centre shows hours and minutes with a label under each — no zone name,
 * no tap-to-type text.
 */
@Composable
fun DepthDial(minutes: Int, onChange: (Int) -> Unit, onTap: () -> Unit = {}, modifier: Modifier = Modifier.size(280.dp),
              maxMinutes: Int = 720, haptics: Boolean = true, animate: Boolean = true) {
    val haptic = LocalHapticFeedback.current
    val latest by rememberUpdatedState(minutes); val send by rememberUpdatedState(onChange)
    val buzz by rememberUpdatedState(haptics); val tap by rememberUpdatedState(onTap)
    var lastDragEnd by remember { mutableStateOf(0L) }
    val phase = if (animate) {
        val t by rememberInfiniteTransition(label = "wave").animateFloat(0f, 2f * PI.toFloat(),
            infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "phase"); t
    } else 0f
    val level by animateFloatAsState((minutes / 180f).coerceIn(0.08f, 0.9f), label = "level")
    Box(modifier
        .pointerInput(maxMinutes) {
            var last = 0f; var value = 0f; var sent = 0
            fun angle(p: Offset) = atan2(p.y - size.height / 2f, p.x - size.width / 2f) * 180f / PI.toFloat()
            detectDragGestures(
                onDragStart = { last = angle(it); sent = latest; value = latest.toFloat() },
                onDragEnd = { lastDragEnd = System.currentTimeMillis() },
                onDragCancel = { lastDragEnd = System.currentTimeMillis() }
            ) { touch, _ ->
                touch.consume(); val now = angle(touch.position)
                value = (value + ((now - last + 540f) % 360f - 180f) / 6f).coerceIn(1f, maxMinutes.toFloat())
                last = now; val next = value.roundToInt()
                if (next != sent) { sent = next; if (buzz) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); send(next) }
            }
        }
        .pointerInput(Unit) {
            detectTapGestures(onTap = {
                // a tap that ends a ring drag must not also open the picker
                if (System.currentTimeMillis() - lastDragEnd > 350) tap()
            })
        }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val ring = 16.dp.toPx(); val r = size.minDimension / 2 - ring; val inner = r - ring
            for (i in 0 until 60 step 5) {
                val a = (i * 6 - 90) * PI.toFloat() / 180f
                drawLine(if (i <= minutes % 60) Ocean.Aqua else Ocean.Muted.copy(alpha = .4f),
                    Offset(center.x + (r + ring * .8f) * cos(a), center.y + (r + ring * .8f) * sin(a)),
                    Offset(center.x + (r + ring * 1.25f) * cos(a), center.y + (r + ring * 1.25f) * sin(a)), 3f, StrokeCap.Round)
            }
            clipPath(Path().apply { addOval(Rect(center, inner)) }) {
                val top = center.y + inner - 2 * inner * level
                val water = Path().apply {
                    moveTo(center.x - inner, center.y + inner); var x = center.x - inner
                    while (x <= center.x + inner + 8f) { lineTo(x, top + 6.dp.toPx() * sin(x / 36.dp.toPx() + phase)); x += 8f }
                    lineTo(center.x + inner, center.y + inner); close()
                }
                drawPath(water, Brush.verticalGradient(listOf(Ocean.Aqua.copy(alpha = .35f), Ocean.Aqua.copy(alpha = .08f))))
                for (i in 0 until 8) {
                    val bx = center.x - inner + (i * 37 % 100) / 100f * 2 * inner
                    val by = center.y + inner - ((phase * 20 + i * 29) % (2 * inner * level).coerceAtLeast(1f))
                    if (by > top) drawCircle(Ocean.Text.copy(alpha = .35f), 3f + i % 3 * 2f, Offset(bx, by), style = Stroke(1.5f))
                }
            }
            drawCircle(Ocean.Card, r, style = Stroke(ring))
            val sweep = if (minutes % 60 == 0 && minutes > 0) 360f else (minutes % 60) * 6f
            drawArc(Brush.sweepGradient(listOf(Ocean.Aqua, Ocean.Orange, Ocean.Aqua)), -90f, sweep, false,
                topLeft = Offset(center.x - r, center.y - r), size = Size(2 * r, 2 * r), style = Stroke(ring, cap = StrokeCap.Round))
            val a = (sweep - 90f) * PI.toFloat() / 180f
            drawCircle(Ocean.Orange, ring * .85f, Offset(center.x + r * cos(a), center.y + r * sin(a)))
            drawCircle(Color.White, ring * .55f, Offset(center.x + r * cos(a), center.y + r * sin(a)))
        }
        Row(verticalAlignment = Alignment.Top) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("${minutes / 60}", color = Ocean.Text, fontSize = 56.sp,
                    fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk, maxLines = 1)
                Text("hours", color = Ocean.Muted, fontSize = 13.sp, fontFamily = SpaceGrotesk, maxLines = 1)
            }
            Text(":", color = Ocean.Muted, fontSize = 48.sp, fontWeight = FontWeight.Bold,
                fontFamily = SpaceGrotesk, modifier = Modifier.padding(horizontal = 4.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text((minutes % 60).toString().padStart(2, '0'), color = Ocean.Text, fontSize = 56.sp,
                    fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk, maxLines = 1)
                Text("minutes", color = Ocean.Muted, fontSize = 13.sp, fontFamily = SpaceGrotesk, maxLines = 1)
            }
        }
    }
}
