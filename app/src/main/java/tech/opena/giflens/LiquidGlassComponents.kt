package tech.opena.giflens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/**
 * Specular rim brush inspired by AndroidLiquidGlass backdrop highlights.
 */
fun liquidGlassBorderBrush(accentTint: Color? = null, useRainbow: Boolean = false): Brush =
    if (useRainbow) {
        Brush.linearGradient(
            colors = GifLensColors.LogoSpectrumColors.map { it.copy(alpha = 0.72f) }
        )
    } else {
        Brush.linearGradient(
            colors = listOf(
                accentTint?.copy(alpha = 0.55f) ?: GifLensColors.GlassRimTop,
                GifLensColors.GlassRimMid,
                GifLensColors.GlassRimBottom
            )
        )
    }

/**
 * Translucent dark Liquid Glass container with specular rim and subtle top sheen.
 */
@Composable
fun LiquidGlassPanel(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(GifLensRadius.Panel),
    accentTint: Color? = null,
    rainbowRim: Boolean = false,
    strong: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val bgBrush = remember(accentTint, strong) {
        val base = if (strong) GifLensColors.GlassSurfaceStrong else GifLensColors.GlassSurface
        val topTint = accentTint?.copy(alpha = 0.12f) ?: Color(0x12FFFFFF)
        Brush.verticalGradient(
            colors = listOf(topTint, base, base)
        )
    }

    Column(
        modifier = modifier
            .clip(shape)
            .background(if (strong) GifLensColors.GlassSurfaceStrong else GifLensColors.GlassSurface)
            .background(bgBrush)
            .border(
                width = 1.dp,
                brush = liquidGlassBorderBrush(accentTint, useRainbow = rainbowRim),
                shape = shape
            ),
        content = content
    )
}

/**
 * Tactile Liquid Glass button with colorful logo-spectrum primary fill, spring press physics,
 * haptic feedback, and loading state.
 */
@Composable
fun LiquidButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = true,
    icon: ImageVector? = null,
    isLoading: Boolean = false,
    enabled: Boolean = true
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled && !isLoading) GifLensMotion.PressScale else 1f,
        animationSpec = spring(
            dampingRatio = GifLensMotion.SpringDamping,
            stiffness = GifLensMotion.SpringStiffness
        ),
        label = "liquid_btn_scale"
    )

    val contentColor by animateColorAsState(
        targetValue = if (primary) GifLensColors.Canvas else GifLensColors.InkPrimary,
        animationSpec = tween(GifLensMotion.FastMs),
        label = "liquid_btn_fg"
    )

    val shape = RoundedCornerShape(GifLensRadius.Control)
    val borderBrush = if (primary) {
        Brush.linearGradient(listOf(Color(0xAAFFFFFF), Color(0x33000000)))
    } else {
        liquidGlassBorderBrush()
    }

    val bgModifier = if (primary) {
        Modifier.background(GifLensColors.logoButtonBrush())
    } else {
        Modifier.background(GifLensColors.GlassSurfaceStrong)
    }

    Box(
        modifier = modifier
            .scale(scale)
            .defaultMinSize(minHeight = 52.dp)
            .clip(shape)
            .then(bgModifier)
            .border(1.dp, borderBrush, shape)
            .clickable(
                enabled = enabled && !isLoading,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = GifLensSpace.Lg, vertical = GifLensSpace.Md),
        contentAlignment = Alignment.Center
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                strokeWidth = 2.dp,
                color = contentColor
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (icon != null) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = contentColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(GifLensSpace.Sm))
                }
                Text(
                    text = text,
                    color = contentColor,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

/**
 * Liquid Glass pill switch with colorful logo-spectrum active track and spring-animated knob.
 */
@Composable
fun LiquidToggle(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    contentDesc: String,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 24.dp else 4.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = GifLensMotion.SpringStiffness
        ),
        label = "toggle_offset"
    )
    val thumbWidth by animateDpAsState(
        targetValue = if (pressed) 28.dp else 24.dp,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "toggle_squash"
    )

    val trackBgModifier = if (checked) {
        Modifier.background(GifLensColors.logoButtonBrush())
    } else {
        Modifier.background(GifLensColors.SurfaceRaised)
    }

    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 54.dp, minHeight = 48.dp)
            .semantics { contentDescription = contentDesc }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Switch
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(54.dp)
                .height(32.dp)
                .clip(RoundedCornerShape(GifLensRadius.Pill))
                .then(trackBgModifier)
                .border(
                    width = 1.dp,
                    brush = liquidGlassBorderBrush(useRainbow = checked),
                    shape = RoundedCornerShape(GifLensRadius.Pill)
                ),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .offset(x = if (checked && pressed) 22.dp else thumbOffset)
                    .width(thumbWidth)
                    .height(24.dp)
                    .clip(CircleShape)
                    .background(if (checked) GifLensColors.Canvas else GifLensColors.InkPrimary)
            )
        }
    }
}

/**
 * Liquid Glass labeled slider with tabular numeric badge.
 */
@Composable
fun LiquidSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(GifLensSpace.Xs)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = GifLensColors.InkPrimary
            )
            Surface(
                shape = RoundedCornerShape(GifLensRadius.Pill),
                color = GifLensColors.SurfaceRaised,
                border = BorderStroke(1.dp, GifLensColors.Hairline)
            ) {
                Text(
                    text = valueText,
                    style = TextStyle(
                        fontFeatureSettings = "tnum",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = GifLensColors.AccentCyan
                    ),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = GifLensColors.InkPrimary,
                activeTrackColor = GifLensColors.AccentCyan,
                inactiveTrackColor = GifLensColors.Hairline
            )
        )
    }
}

/**
 * Liquid Glass selectable chip with optional solid or multicolor logo-spectrum swatch dot.
 */
@Composable
fun LiquidChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    swatchColor: Color? = null,
    rainbowSwatch: Boolean = false
) {
    val haptic = LocalHapticFeedback.current
    val bg by animateColorAsState(
        targetValue = if (selected) GifLensColors.GlassPillActive else GifLensColors.SurfaceRaised,
        animationSpec = tween(GifLensMotion.FastMs),
        label = "chip_bg"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) GifLensColors.InkPrimary else GifLensColors.InkSecondary,
        animationSpec = tween(GifLensMotion.FastMs),
        label = "chip_fg"
    )
    val shape = RoundedCornerShape(GifLensRadius.Pill)

    Row(
        modifier = modifier
            .defaultMinSize(minHeight = 44.dp)
            .clip(shape)
            .background(bg)
            .border(
                width = 1.dp,
                brush = liquidGlassBorderBrush(
                    accentTint = if (selected && !rainbowSwatch) swatchColor ?: GifLensColors.AccentCyan else null,
                    useRainbow = selected && rainbowSwatch
                ),
                shape = shape
            )
            .clickable(role = Role.RadioButton) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (rainbowSwatch) {
            Box(
                modifier = Modifier
                    .size(11.dp)
                    .clip(CircleShape)
                    .background(GifLensColors.logoSpectrumBrush())
                    .border(1.dp, Color(0x66FFFFFF), CircleShape)
            )
        } else if (swatchColor != null) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(swatchColor)
                    .border(1.dp, Color(0x55FFFFFF), CircleShape)
            )
        }
        Text(
            text = label,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = textColor
        )
    }
}

data class LiquidTabItem(
    val label: String,
    val icon: ImageVector
)

/**
 * Floating Liquid Glass capsule bottom bar with spring-sliding active pill indicator
 * ringed by the logo color spectrum.
 */
@Composable
fun LiquidBottomTabs(
    items: List<LiquidTabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val capsuleShape = RoundedCornerShape(GifLensRadius.Pill)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = GifLensSpace.Lg, vertical = GifLensSpace.Md),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .clip(capsuleShape)
                .background(GifLensColors.GlassSurfaceStrong)
                .border(1.dp, liquidGlassBorderBrush(), capsuleShape)
                .padding(4.dp)
        ) {
            val tabWidth = maxWidth / items.size
            val indicatorOffset by animateDpAsState(
                targetValue = tabWidth * selectedIndex,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = GifLensMotion.SpringStiffness
                ),
                label = "liquid_tab_pill"
            )

            Box(
                modifier = Modifier
                    .offset(x = indicatorOffset)
                    .width(tabWidth)
                    .fillMaxHeight()
                    .clip(capsuleShape)
                    .background(GifLensColors.GlassPillActive)
                    .border(1.2.dp, liquidGlassBorderBrush(useRainbow = true), capsuleShape)
            )

            Row(modifier = Modifier.fillMaxSize()) {
                items.forEachIndexed { idx, item ->
                    val selected = idx == selectedIndex
                    val iconScale by animateFloatAsState(
                        targetValue = if (selected) 1.08f else 0.96f,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioMediumBouncy,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "tab_icon_scale"
                    )
                    val tint by animateColorAsState(
                        targetValue = if (selected) GifLensColors.InkPrimary else GifLensColors.InkSecondary,
                        animationSpec = tween(GifLensMotion.FastMs),
                        label = "tab_tint"
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(capsuleShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Tab
                            ) {
                                if (!selected) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(idx)
                                }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                            tint = tint,
                            modifier = Modifier
                                .size(20.dp)
                                .scale(iconScale)
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = item.label,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = tint
                        )
                    }
                }
            }
        }
    }
}

/**
 * Tasteful, high-craft creator watermark placed cleanly across app screens.
 */
@Composable
fun CreatorWatermark(
    modifier: Modifier = Modifier,
    prefix: String? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = GifLensSpace.Sm),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            GifLensColors.LogoSpectrumColors.forEach { dotColor ->
                Box(
                    modifier = Modifier
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(dotColor.copy(alpha = 0.85f))
                )
            }
        }
        Spacer(Modifier.width(GifLensSpace.Sm))
        Text(
            text = if (prefix != null) "$prefix · by hani mohd" else "by hani mohd",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.4.sp,
            color = GifLensColors.InkSecondary
        )
    }
}

/**
 * Animated diagonal shimmer skeleton block for loading states.
 */
@Composable
fun ShimmerBox(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = GifLensRadius.Inner
) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val translate by transition.animateFloat(
        initialValue = -300f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = GifLensMotion.ShimmerMs, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "shimmer_x"
    )
    val brush = Brush.linearGradient(
        colors = listOf(
            GifLensColors.ShimmerBase,
            GifLensColors.ShimmerHighlight,
            GifLensColors.ShimmerBase
        ),
        start = Offset(translate, 0f),
        end = Offset(translate + 260f, 120f)
    )
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(cornerRadius))
            .background(brush)
    )
}

/**
 * Subtle staggered entrance for cards and sections (compose-animations pattern).
 */
@Composable
fun StaggeredEntrance(
    delayMs: Int = 0,
    content: @Composable () -> Unit
) {
    var visible by remember { mutableStateOf(delayMs == 0) }
    LaunchedEffect(Unit) {
        if (delayMs > 0) delay(delayMs.toLong())
        visible = true
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(GifLensMotion.StandardMs, easing = FastOutSlowInEasing)) +
            slideInVertically(
                animationSpec = tween(GifLensMotion.StandardMs, easing = FastOutSlowInEasing),
                initialOffsetY = { it / 8 }
            )
    ) {
        content()
    }
}
