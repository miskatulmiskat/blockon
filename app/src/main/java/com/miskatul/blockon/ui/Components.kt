package com.miskatul.blockon.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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

enum class Mood { HAPPY, SLEEPING, CHEER, WORRIED, LOVE }

@Composable
fun Misku(mood: Mood, modifier: Modifier = Modifier, animate: Boolean = true) {
    val bob = if (animate) {
        val t by rememberInfiniteTransition(label = "misku").animateFloat(-2f, 2f,
            infiniteRepeatable(tween(1800), RepeatMode.Reverse), label = "bob"); t
    } else 0f
    Canvas(modifier.size(140.dp)) {
        val u = size.minDimension / 100f
        fun p(x: Float, y: Float) = Offset(x * u, y * u)
        fun s(w: Float, h: Float) = Size(w * u, h * u)
        val ink = Color(0xFF14181F); val line = Stroke(2.5f * u, cap = StrokeCap.Round)
        translate(top = bob * u) {
            drawCircle(ink, 13 * u, p(23f, 24f)); drawCircle(ink, 13 * u, p(77f, 24f))
            drawCircle(Color.White, 38 * u, p(50f, 54f))
            rotate(30f, p(36f, 50f)) { drawOval(ink, p(27f, 38f), s(18f, 24f)) }
            rotate(-30f, p(64f, 50f)) { drawOval(ink, p(55f, 38f), s(18f, 24f)) }
            for (x in listOf(37f, 63f)) when (mood) {
                Mood.SLEEPING -> drawArc(Color.White, 20f, 140f, false, p(x - 5f, 45f), s(10f, 8f), style = line)
                Mood.CHEER -> drawArc(Color.White, 200f, 140f, false, p(x - 5f, 46f), s(10f, 8f), style = line)
                else -> { drawCircle(Color.White, 5 * u, p(x, 49f)); drawCircle(ink, 3 * u, p(x, 49.5f)); drawCircle(Color.White, 1.2f * u, p(x + 1f, 48f)) }
            }
            drawRoundRect(Ocean.Aqua.copy(alpha = 0.15f), p(21f, 37f), s(58f, 24f), CornerRadius(12 * u))
            drawRoundRect(Ocean.Aqua, p(21f, 37f), s(58f, 24f), CornerRadius(12 * u), style = Stroke(3 * u))
            drawLine(Ocean.Orange, p(90f, 22f), p(90f, 66f), 5 * u, StrokeCap.Round)
            drawLine(Ocean.Orange, p(90f, 66f), p(72f, 74f), 5 * u, StrokeCap.Round)
            val sad = mood == Mood.WORRIED
            drawOval(ink, p(45f, 63f), s(10f, 6f))
            drawArc(ink, if (sad) 200f else 20f, 140f, false, p(43f, if (sad) 74f else 66f), s(14f, 10f), style = line)
            drawCircle(Color(0x66FF6F91), 5 * u, p(25f, 66f)); drawCircle(Color(0x66FF6F91), 5 * u, p(75f, 66f))
            if (sad) { drawLine(ink, p(28f, 35f), p(40f, 30f), 2.5f * u, StrokeCap.Round); drawLine(ink, p(60f, 30f), p(72f, 35f), 2.5f * u, StrokeCap.Round) }
            if (mood == Mood.SLEEPING) drawPath(Path().apply { moveTo(82*u,4*u); lineTo(94*u,4*u); lineTo(82*u,15*u); lineTo(94*u,15*u) }, Ocean.Aqua, style = line)
            if (mood == Mood.LOVE) drawPath(Path().apply { moveTo(50*u,99*u); cubicTo(32*u,88*u,40*u,76*u,50*u,84*u); cubicTo(60*u,76*u,68*u,88*u,50*u,99*u); close() }, Ocean.Danger)
            if (mood == Mood.CHEER) { drawCircle(Ocean.Aqua, 3*u, p(14f,20f)); drawCircle(Ocean.Orange, 3*u, p(86f,14f)); drawCircle(Ocean.Aqua, 2.5f*u, p(80f,86f)) }
        }
    }
}

@Composable
fun DepthDial(minutes: Int, onChange: (Int) -> Unit, onTypeExact: () -> Unit, modifier: Modifier = Modifier,
              maxMinutes: Int = 720, haptics: Boolean = true, animate: Boolean = true) {
    val haptic = LocalHapticFeedback.current
    val latest by rememberUpdatedState(minutes); val send by rememberUpdatedState(onChange); val buzz by rememberUpdatedState(haptics)
    val phase = if (animate) {
        val t by rememberInfiniteTransition(label = "wave").animateFloat(0f, 2f * PI.toFloat(),
            infiniteRepeatable(tween(2600, easing = LinearEasing)), label = "phase"); t
    } else 0f
    val level by animateFloatAsState((minutes / 120f).coerceIn(0.08f, 0.9f), label = "level")
    Box(modifier.size(280.dp).pointerInput(maxMinutes) {
        var last = 0f; var value = 0f; var sent = 0
        fun angle(p: Offset) = atan2(p.y - size.height / 2f, p.x - size.width / 2f) * 180f / PI.toFloat()
        detectDragGestures(onDragStart = { last = angle(it); sent = latest; value = latest.toFloat() }) { touch, _ ->
            touch.consume(); val now = angle(touch.position)
            value = (value + ((now - last + 540f) % 360f - 180f) / 6f).coerceIn(1f, maxMinutes.toFloat())
            last = now; val next = value.roundToInt()
            if (next != sent) { sent = next; if (buzz) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove); send(next) }
        }
    }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val ring = 18.dp.toPx(); val r = size.minDimension / 2 - ring; val inner = r - ring
            // ticks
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
                // bubbles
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
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            val zone = when { minutes < 45 -> "Shallow"; minutes < 90 -> "Reef"; minutes < 120 -> "Deep"; else -> "Abyss" }
            Text("$zone dive", color = Ocean.Aqua, fontSize = 18.sp, fontFamily = SpaceGrotesk)
            Text(if (minutes < 60) "$minutes" else "${minutes / 60}:${(minutes % 60).toString().padStart(2, '0')}",
                Modifier.clickable(onClick = onTypeExact), color = Ocean.Text, fontSize = 64.sp, fontWeight = FontWeight.Bold, fontFamily = SpaceGrotesk)
            Text(if (minutes < 60) "minutes · tap to type" else "hours · tap to type", color = Ocean.Muted, fontSize = 13.sp, fontFamily = SpaceGrotesk)
        }
    }
}
