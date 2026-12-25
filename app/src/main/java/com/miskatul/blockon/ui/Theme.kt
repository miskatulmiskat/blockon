package com.miskatul.blockon.ui

import androidx.compose.ui.graphics.Color

/**
 * The one BlockOn theme. Every colour in the app comes from here —
 * no hard-coded colours anywhere else. Flat background, flat cards
 * with a 1dp border, orange for the one main action / selected tab
 * or chip / active switch, deep orange for progress rings, charts
 * and the water animation. Text on orange is always [OnOrange].
 * (Object/property names kept for call-site compatibility; [Aqua]
 * is the deep-orange progress/water accent, [BgTop] is flat [Bg].)
 */
object Ocean {
    val Bg = Color(0xFF0C0A0A)
    val BgTop = Bg
    val Card = Color(0xFF171212)
    val Border = Color(0xFF2C221E)
    val Orange = Color(0xFFFF8A2B)
    val DeepOrange = Color(0xFFF4511E)
    val Aqua = DeepOrange
    val Text = Color(0xFFFFF4EA)
    val Muted = Color(0xFFA89B93)
    val Danger = Color(0xFFFF4D5E)
    val OnOrange = Color(0xFF1A0E05)
    val Black = Color(0xFF000000)
    /** Brand colour for the WhatsApp link card only. */
    val WhatsApp = Color(0xFF25D366)
}
