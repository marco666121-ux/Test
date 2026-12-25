package com.hanimohd.metastrip.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object GlassColors {
    val BgDeep = Color(0xFF05070D)
    val BgMid = Color(0xFF0A1020)
    val SurfaceGlass = Color(0x14FFFFFF)
    val SurfaceGlassStrong = Color(0x1FFFFFFF)
    val SurfaceDark = Color(0xCC0D1426)
    val BorderTop = Color(0x47FFFFFF)
    val BorderBottom = Color(0x12FFFFFF)
    val TextPrimary = Color(0xFFF8FAFC)
    val TextSecondary = Color(0xFF94A3B8)
    val TextDim = Color(0xFF64748B)
    val Cyan = Color(0xFF38BDF8)
    val Indigo = Color(0xFF818CF8)
    val Emerald = Color(0xFF10B981)
    val Rose = Color(0xFFF43F5E)
    val Amber = Color(0xFFF59E0B)
}

private val LiquidDarkScheme = darkColorScheme(
    primary = GlassColors.Cyan,
    secondary = GlassColors.Emerald,
    tertiary = GlassColors.Indigo,
    background = GlassColors.BgDeep,
    surface = GlassColors.BgMid,
    error = GlassColors.Rose,
    onPrimary = Color(0xFF04131E),
    onSecondary = Color(0xFF021B11),
    onBackground = GlassColors.TextPrimary,
    onSurface = GlassColors.TextPrimary
)

@Composable
fun MetaStripTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LiquidDarkScheme,
        content = content
    )
}

@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    accentBorder: Color? = null,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val borderBrush = if (accentBorder != null) {
        Brush.linearGradient(
            listOf(accentBorder.copy(alpha = 0.65f), accentBorder.copy(alpha = 0.18f))
        )
    } else {
        Brush.linearGradient(listOf(GlassColors.BorderTop, GlassColors.BorderBottom))
    }

    val fillBrush = Brush.verticalGradient(
        listOf(
            Color(0x1EFFFFFF),
            Color(0x0DFFFFFF)
        )
    )

    Box(
        modifier = modifier
            .clip(shape)
            .background(GlassColors.SurfaceDark)
            .background(fillBrush)
            .border(width = 1.dp, brush = borderBrush, shape = shape)
            .padding(contentPadding),
        content = content
    )
}
