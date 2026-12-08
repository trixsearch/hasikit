package com.trixsearch.hasikit.ui.theme

import androidx.compose.ui.graphics.Color

/*
 * v1.1.2 Pixel theme — palette imported verbatim from PixelPlayerOSS
 * (https://github.com/PixelPlayerHQ/PixelPlayerOSS, ui/theme/Color.kt) so Hasikit
 * matches the reference app's look. The old palette was Amazon-Prime blue.
 */
// Dark scheme tokens
val PixelPurpleDark = Color(0xFF1E1234)     // background
val PixelPurplePrimary = Color(0xFFAB47BC) // primary
val PixelPink = Color(0xFFF06292)           // secondary
val PixelOrange = Color(0xFFFF8A65)         // tertiary
val PixelLightPurple = Color(0xFFE1BEE7)    // onSurface
val PixelWhite = Color(0xFFFFFFFF)
val PixelBlack = Color(0xFF000000)
val PixelSurface = Color(0xFF2A1F40)        // surface
val PixelSurfaceVariant = Color(0xFF35284F) // surfaceVariant (slightly lighter surface)
val PixelDarkOutline = Color(0xFF5B4A78)

// Light scheme tokens
val LightBackground = Color(0xFFF7F2FF)
val LightSurface = Color(0xFFFBF8FF)
val LightSurfaceVariant = Color(0xFFE8DEF9)
val LightOnSurface = Color(0xFF1E1237)
val LightOnSurfaceVariant = Color(0xFF4D4165)
val LightPrimary = Color(0xFF6C4FF5)
val LightPrimaryContainer = Color(0xFFE3DBFF)
val LightOnPrimaryContainer = Color(0xFF23005C)
val LightOutline = Color(0xFF78659A)

// Signature gradient used by buttons, loaders and focus accents (pink → purple)
val PixelGradient = listOf(PixelPurplePrimary, PixelPink)
