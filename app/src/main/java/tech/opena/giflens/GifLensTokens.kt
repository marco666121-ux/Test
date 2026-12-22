package tech.opena.giflens

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object GifLensColors {
    val Canvas = Color(0xFF000000)
    val Surface = Color(0xFF111114)
    val SurfaceRaised = Color(0xFF1A1A20)
    val Hairline = Color(0xFF26262E)

    // Liquid Glass translucent layers & specular rim highlights
    val GlassSurface = Color(0xD4141419)
    val GlassSurfaceStrong = Color(0xEB18181F)
    val GlassRimTop = Color(0x47FFFFFF)
    val GlassRimMid = Color(0x14FFFFFF)
    val GlassRimBottom = Color(0x0AFFFFFF)
    val GlassPillActive = Color(0x2BFFFFFF)

    // High-contrast ink tokens (>= 4.5:1 on pitch-black & dark glass)
    val InkPrimary = Color(0xFFFFFFFF)
    val InkSecondary = Color(0xFFB0B0BA)

    // Exact pixel-art logo palette
    val Accent = Color(0xFF00FF99)       // Mint
    val AccentGlow = Color(0x3300FF99)
    val AccentCyan = Color(0xFF00CCFF)   // Cyan
    val AccentPurple = Color(0xFF9933FF) // Purple
    val AccentCoral = Color(0xFFFF6666)  // Coral
    val Warning = Color(0xFFFFF35C)      // Yellow
    val Scrim = Color(0x73000000)

    // High-contrast logo-spectrum gradient for primary buttons (>8:1 contrast with #000000 ink)
    val LogoButtonColors = listOf(
        Color(0xFF00FF99),
        Color(0xFF00D4FF),
        Color(0xFFFFF35C),
        Color(0xFFFF7A7A)
    )

    // Full 5-color pixel-art logo spectrum for rims, borders, and accents
    val LogoSpectrumColors = listOf(
        Color(0xFF00FF99),
        Color(0xFF00CCFF),
        Color(0xFF9933FF),
        Color(0xFFFF6666),
        Color(0xFFFFF35C)
    )

    fun logoButtonBrush(): Brush = Brush.linearGradient(colors = LogoButtonColors)
    fun logoSpectrumBrush(): Brush = Brush.linearGradient(colors = LogoSpectrumColors)

    // Shimmer & destructive swipe tokens
    val ShimmerBase = Color(0xFF1C1C23)
    val ShimmerHighlight = Color(0xFF2E2E3A)
    val DestructiveSurface = Color(0xFF3A1216)
}

object GifLensSpace {
    val Xs = 4.dp
    val Sm = 8.dp
    val Md = 12.dp
    val Lg = 16.dp
    val Xl = 24.dp
    val Xxl = 32.dp
}

object GifLensRadius {
    // Nested radius math: inner = max(4dp, outer - padding)
    val Inner = 10.dp
    val Control = 14.dp
    val Panel = 20.dp
    val Sheet = 24.dp
    val Pill = 999.dp
}

/**
 * Top-of-file tunable motion constants (skydoves/compose-animations pattern):
 * adjusting these literals retunes spring physics & timing across the entire app.
 */
object GifLensMotion {
    const val FastMs = 150
    const val StandardMs = 240
    const val ShimmerMs = 1150
    const val ReticlePulseMs = 1300
    const val PressScale = 0.96f
    const val SpringDamping = 0.72f
    const val SpringStiffness = 520f
}
