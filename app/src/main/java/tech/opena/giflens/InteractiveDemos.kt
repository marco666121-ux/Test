package tech.opena.giflens

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Animated visual phone mockup showing how circling a GIF copies its GIPHY name.
 */
@Composable
fun HowItWorksDemo(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "how_it_works")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "demo_cycle"
    )

    val sweepAngle = ((progress - 0.12f) / 0.42f).coerceIn(0f, 1f) * 360f
    val showResult = progress > 0.58f
    val resultAlpha = ((progress - 0.58f) / 0.14f).coerceIn(0f, 1f)

    LiquidGlassPanel(
        modifier = modifier
            .fillMaxWidth()
            .height(210.dp),
        rainbowRim = true,
        strong = true
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(GifLensColors.Canvas)
                .padding(GifLensSpace.Md)
        ) {
            // Mock comment feed card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .background(GifLensColors.Hairline)
                    )
                    Box(
                        modifier = Modifier
                            .width(88.dp)
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(GifLensColors.SurfaceRaised)
                    )
                }

                // Mock GIF box inside comment
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.76f)
                        .height(100.dp)
                        .align(Alignment.CenterHorizontally)
                        .clip(RoundedCornerShape(14.dp))
                        .background(GifLensColors.SurfaceRaised)
                        .border(1.dp, GifLensColors.Hairline, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "GIF",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Black,
                            color = GifLensColors.InkPrimary.copy(alpha = 0.25f)
                        )
                        Text(
                            "Instagram comment",
                            fontSize = 11.sp,
                            color = GifLensColors.InkSecondary
                        )
                    }

                    // Animated colorful circle-to-search lasso
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        if (sweepAngle > 4f) {
                            val pad = 12f
                            drawArc(
                                brush = GifLensColors.logoSpectrumBrush(),
                                startAngle = -90f,
                                sweepAngle = sweepAngle,
                                useCenter = false,
                                topLeft = Offset(pad, pad),
                                size = Size(size.width - pad * 2, size.height - pad * 2),
                                style = Stroke(width = 7f, cap = StrokeCap.Round)
                            )
                        }
                    }
                }
            }

            // Floating GIF Lens bubble on right edge
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(GifLensColors.Canvas)
                    .border(2.dp, GifLensColors.logoSpectrumBrush(), CircleShape)
                    .padding(3.dp),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_giflens_logo),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Animated copied result chip
            if (showResult) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .alpha(resultAlpha)
                        .clip(RoundedCornerShape(GifLensRadius.Pill))
                        .background(GifLensColors.logoButtonBrush())
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Text(
                        "Copied GIPHY name",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        color = GifLensColors.Canvas
                    )
                }
            }
        }
    }
}

/**
 * Animated visual demo showing how to flip "Appear on top" ON in Android Settings.
 */
@Composable
fun OverlayPermissionDemo(
    isEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "overlay_demo")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2000, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "overlay_phase"
    )
    val demoOn = isEnabled || phase > 0.45f

    LiquidGlassPanel(
        modifier = modifier
            .fillMaxWidth()
            .height(190.dp),
        rainbowRim = isEnabled,
        strong = true
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(GifLensColors.Canvas)
                .padding(GifLensSpace.Lg),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "Settings  ›  Appear on top",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = GifLensColors.InkSecondary
            )

            // Mock Android settings row for GIF Lens
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(GifLensRadius.Control))
                    .background(GifLensColors.SurfaceRaised)
                    .border(
                        1.dp,
                        if (demoOn) GifLensColors.Accent.copy(alpha = 0.6f) else GifLensColors.Hairline,
                        RoundedCornerShape(GifLensRadius.Control)
                    )
                    .padding(horizontal = GifLensSpace.Md, vertical = GifLensSpace.Md),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_giflens_logo),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(GifLensColors.Canvas)
                )
                Spacer(Modifier.width(GifLensSpace.Md))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "GIF Lens",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = GifLensColors.InkPrimary
                    )
                    Text(
                        if (demoOn) "Allowed" else "Tap to allow",
                        fontSize = 11.sp,
                        color = if (demoOn) GifLensColors.Accent else GifLensColors.InkSecondary
                    )
                }
                DemoAnimatedSwitch(on = demoOn)
            }

            // Bottom subtle status hint
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(if (isEnabled) GifLensColors.Accent else GifLensColors.AccentCyan)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (isEnabled) "Pop-up permission is ON" else "Find GIF Lens and turn the switch ON",
                    fontSize = 12.sp,
                    color = if (isEnabled) GifLensColors.Accent else GifLensColors.InkSecondary
                )
            }
        }
    }
}

/**
 * Animated visual demo showing Accessibility -> Installed apps -> GifLens Instant Capture ON,
 * including the Samsung/Android 13+ 3-dot Restricted Settings hint.
 */
@Composable
fun AccessibilityPermissionDemo(
    isEnabled: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "acc_demo")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "acc_phase"
    )
    val demoOn = isEnabled || phase > 0.45f

    LiquidGlassPanel(
        modifier = modifier
            .fillMaxWidth()
            .height(210.dp),
        rainbowRim = isEnabled,
        strong = true
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(GifLensColors.Canvas)
                .padding(GifLensSpace.Lg),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "Accessibility  ›  Installed apps",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = GifLensColors.InkSecondary
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(GifLensRadius.Control))
                    .background(GifLensColors.SurfaceRaised)
                    .border(
                        1.dp,
                        if (demoOn) GifLensColors.Accent.copy(alpha = 0.6f) else GifLensColors.Hairline,
                        RoundedCornerShape(GifLensRadius.Control)
                    )
                    .padding(horizontal = GifLensSpace.Md, vertical = GifLensSpace.Md),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_giflens_logo),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(GifLensColors.Canvas)
                )
                Spacer(Modifier.width(GifLensSpace.Md))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "GifLens Instant Capture",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = GifLensColors.InkPrimary
                    )
                    Text(
                        if (demoOn) "On" else "Off",
                        fontSize = 11.sp,
                        color = if (demoOn) GifLensColors.Accent else GifLensColors.InkSecondary
                    )
                }
                DemoAnimatedSwitch(on = demoOn)
            }

            // Compact visual hint for Android 13+ Restricted Settings
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(GifLensColors.Surface)
                    .border(1.dp, GifLensColors.Hairline, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    Icons.Default.MoreVert,
                    contentDescription = null,
                    tint = GifLensColors.Warning,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    "Greyed out? App info › ⋮ › Allow restricted settings",
                    fontSize = 11.sp,
                    color = GifLensColors.InkSecondary
                )
            }
        }
    }
}

/**
 * Visual Quick Settings / Notification Bar shade demo highlighting the GIF Lens tile.
 */
@Composable
fun QuickTileDemo(
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "tile_demo")
    val pulse by transition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "tile_pulse"
    )

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(GifLensRadius.Control))
            .background(GifLensColors.Canvas)
            .border(1.dp, GifLensColors.Hairline, RoundedCornerShape(GifLensRadius.Control))
            .padding(if (compact) GifLensSpace.Md else GifLensSpace.Lg),
        verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 10.dp)
    ) {
        // Fake status bar handle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Notification Bar · Quick Settings",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = GifLensColors.InkSecondary
            )
            Box(
                modifier = Modifier
                    .width(24.dp)
                    .height(3.dp)
                    .clip(CircleShape)
                    .background(GifLensColors.Hairline)
            )
        }

        // Row 1: Wi-Fi + Bluetooth
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MockQuickTile(
                icon = Icons.Default.Wifi,
                label = "Wi-Fi",
                active = false,
                modifier = Modifier.weight(1f)
            )
            MockQuickTile(
                icon = Icons.Default.Bluetooth,
                label = "Bluetooth",
                active = false,
                modifier = Modifier.weight(1f)
            )
        }

        // Row 2: Flashlight + GIF Lens (highlighted!)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MockQuickTile(
                icon = Icons.Default.FlashlightOn,
                label = "Flashlight",
                active = false,
                modifier = Modifier.weight(1f)
            )
            Row(
                modifier = Modifier
                    .weight(1f)
                    .scale(pulse)
                    .height(44.dp)
                    .clip(RoundedCornerShape(GifLensRadius.Pill))
                    .background(GifLensColors.logoButtonBrush())
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.ic_tile_gif),
                    contentDescription = "GIF Lens notification tile",
                    tint = GifLensColors.Canvas,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    "GIF Lens",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = GifLensColors.Canvas
                )
            }
        }
    }
}

@Composable
private fun MockQuickTile(
    icon: ImageVector,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .height(44.dp)
            .clip(RoundedCornerShape(GifLensRadius.Pill))
            .background(if (active) GifLensColors.GlassPillActive else GifLensColors.SurfaceRaised)
            .border(1.dp, GifLensColors.Hairline, RoundedCornerShape(GifLensRadius.Pill))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = GifLensColors.InkSecondary,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = GifLensColors.InkSecondary
        )
    }
}

/**
 * Compact visual preview of the Floating Pop-Up bubble hovering over an app screen.
 */
@Composable
fun FloatingPopupDemo(
    isOn: Boolean,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "popup_demo")
    val bobY by transition.animateFloat(
        initialValue = -3f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(
            animation = tween(1400, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "popup_bob"
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(92.dp)
            .clip(RoundedCornerShape(GifLensRadius.Control))
            .background(GifLensColors.Canvas)
            .border(1.dp, GifLensColors.Hairline, RoundedCornerShape(GifLensRadius.Control))
            .padding(horizontal = GifLensSpace.Md, vertical = GifLensSpace.Sm)
    ) {
        // Subtle mock screen content lines
        Column(
            modifier = Modifier
                .align(Alignment.CenterStart)
                .fillMaxWidth(0.68f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.55f)
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(GifLensColors.SurfaceRaised)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(GifLensColors.SurfaceRaised)
                    .border(1.dp, GifLensColors.Hairline, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    "  Tap bubble over any app",
                    fontSize = 11.sp,
                    color = GifLensColors.InkSecondary
                )
            }
        }

        // Floating bubble icon on right
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .offset(y = if (isOn) bobY.dp else 0.dp)
                .alpha(if (isOn) 1f else 0.35f)
                .size(50.dp)
                .clip(CircleShape)
                .background(GifLensColors.Canvas)
                .border(
                    width = 2.dp,
                    brush = if (isOn) GifLensColors.logoSpectrumBrush()
                    else androidx.compose.ui.graphics.Brush.linearGradient(
                        listOf(GifLensColors.Hairline, GifLensColors.Hairline)
                    ),
                    shape = CircleShape
                )
                .padding(3.dp),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_giflens_logo),
                contentDescription = "Floating bubble preview",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun DemoAnimatedSwitch(on: Boolean) {
    val thumbX by animateDpAsState(
        targetValue = if (on) 20.dp else 3.dp,
        animationSpec = tween(260, easing = FastOutSlowInEasing),
        label = "demo_sw_x"
    )
    val trackBg by animateColorAsState(
        targetValue = if (on) GifLensColors.Accent else GifLensColors.Hairline,
        animationSpec = tween(260),
        label = "demo_sw_bg"
    )

    Box(
        modifier = Modifier
            .width(42.dp)
            .height(24.dp)
            .clip(CircleShape)
            .background(trackBg),
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbX)
                .size(18.dp)
                .clip(CircleShape)
                .background(if (on) GifLensColors.Canvas else GifLensColors.InkPrimary),
            contentAlignment = Alignment.Center
        ) {
            if (on) {
                Icon(
                    Icons.Default.Check,
                    contentDescription = null,
                    tint = GifLensColors.Accent,
                    modifier = Modifier.size(11.dp)
                )
            }
        }
    }
}
