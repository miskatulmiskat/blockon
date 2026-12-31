package com.miskatul.blockon.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

/**
 * The one BlockOn theme. Every colour in the app comes from here —
 * no hard-coded colours anywhere else. Flat background, flat cards
 * with a 1dp border, orange for the one main action / selected tab
 * or chip / active switch, deep orange for progress rings, charts
 * and the water animation. Text on orange is always [OnOrange].
 * (Object/property names kept for call-site compatibility; [BgTop] is flat [Bg].)
 */
object Ocean {
    val Bg = Color(0xFF0C0A0A)
    val BgTop = Bg
    // Elevation layer: card sits one step above the flat bg
    // (identity unchanged — same warm near-black family).
    val Card = Color(0xFF1C1512)
    val Border = Color(0xFF33261F)
    val Orange = Color(0xFFFF8A2B)
    val DeepOrange = Color(0xFFF4511E)
    val Text = Color(0xFFFFF4EA)
    val Muted = Color(0xFFA89B93)
    val Danger = Color(0xFFFF4D5E)
    val OnOrange = Color(0xFF1A0E05)
    val Black = Color(0xFF000000)
    /** Brand colour for the WhatsApp link card only. */
    val WhatsApp = Color(0xFF25D366)

    // Radius tokens — the only three shapes: chip / card / pill.
    val RadiusChip = 16.dp
    val RadiusCard = 24.dp
    val RadiusPill = 999.dp
    // Spacing grid (multiples of 4): tight / normal / section.
    val SpaceS = 8.dp
    val SpaceM = 12.dp
    val SpaceL = 16.dp
}
