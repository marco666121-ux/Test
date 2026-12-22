package tech.opena.giflens

import android.app.StatusBarManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val scheme = darkColorScheme(
                primary = GifLensColors.Accent,
                onPrimary = GifLensColors.Canvas,
                background = GifLensColors.Canvas,
                surface = GifLensColors.Surface,
                onBackground = GifLensColors.InkPrimary,
                onSurface = GifLensColors.InkPrimary
            )
            MaterialTheme(colorScheme = scheme) {
                GifLensAppRoot()
            }
        }
    }
}

private fun requestAddQuickSettingsTile(context: Context) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val sbm = context.getSystemService(StatusBarManager::class.java)
        if (sbm != null) {
            sbm.requestAddTileService(
                ComponentName(context, GifQuickTileService::class.java),
                "GIF Lens",
                android.graphics.drawable.Icon.createWithResource(context, R.drawable.ic_tile_gif),
                context.mainExecutor
            ) { result ->
                when (result) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED ->
                        Toast.makeText(context, "GIF Lens added to your Notification Bar!", Toast.LENGTH_SHORT).show()
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED ->
                        Toast.makeText(context, "GIF Lens is already in your Notification Bar", Toast.LENGTH_SHORT).show()
                    else ->
                        Toast.makeText(context, "Swipe down › Edit › add GIF Lens tile", Toast.LENGTH_LONG).show()
                }
            }
            return
        }
    }
    Toast.makeText(context, "Swipe down your Notification Bar › tap Edit › add GIF Lens", Toast.LENGTH_LONG).show()
}

@Composable
fun GifLensAppRoot() {
    val context = LocalContext.current
    val store = remember { GifLensStore(context) }
    var showTour by remember { mutableStateOf(!store.hasSeenOnboarding()) }

    AnimatedContent(
        targetState = showTour,
        transitionSpec = {
            fadeIn(tween(GifLensMotion.StandardMs)) togetherWith fadeOut(tween(GifLensMotion.FastMs))
        },
        label = "root"
    ) { inTour ->
        if (inTour) {
            GuidedSetupPagerScreen(
                onFinish = {
                    store.setSeenOnboarding(true)
                    showTour = false
                }
            )
        } else {
            GifLensHome(
                store = store,
                onReplayTour = { showTour = true }
            )
        }
    }
}

/**
 * 4-page swipeable & button-controlled setup pager shown before entering the main app:
 * Page 0: How GIF Lens works (animated demo)
 * Page 1: Enable Appear on Top (live button + visual demo)
 * Page 2: Enable Instant Capture / Accessibility (live button + visual demo)
 * Page 3: Add Notification Bar Button (one-tap Quick Tile button + visual demo)
 */
@Composable
fun GuidedSetupPagerScreen(onFinish: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val pagerState = rememberPagerState(pageCount = { 4 })

    var overlayGranted by remember { mutableStateOf(Settings.canDrawOverlays(context)) }
    var accessibilityGranted by remember { mutableStateOf(GifAccessibilityService.isEnabled()) }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                overlayGranted = Settings.canDrawOverlays(context)
                accessibilityGranted = GifAccessibilityService.isEnabled()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(GifLensColors.Canvas)
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = GifLensSpace.Lg, vertical = GifLensSpace.Md)
    ) {
        // Top header with logo + watermark + Skip
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(id = R.drawable.ic_giflens_logo),
                    contentDescription = "GIF Lens logo",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(32.dp)
                        .clip(RoundedCornerShape(GifLensRadius.Inner))
                        .background(GifLensColors.Canvas)
                )
                Spacer(Modifier.width(GifLensSpace.Sm))
                Column {
                    Text(
                        "GIF Lens",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = GifLensColors.InkPrimary
                    )
                    Text(
                        "by hani mohd",
                        fontSize = 11.sp,
                        color = GifLensColors.InkSecondary
                    )
                }
            }
            Box(
                modifier = Modifier
                    .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                    .clip(RoundedCornerShape(GifLensRadius.Pill))
                    .clickable(role = Role.Button, onClick = onFinish)
                    .padding(horizontal = GifLensSpace.Md),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    "Skip",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = GifLensColors.InkSecondary
                )
            }
        }

        Spacer(Modifier.height(GifLensSpace.Sm))

        // Horizontal Pager for setup & demos
        HorizontalPager(
            state = pagerState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) { page ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = GifLensSpace.Xs),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                when (page) {
                    0 -> {
                        HowItWorksDemo()
                        Spacer(Modifier.height(GifLensSpace.Xl))
                        Text(
                            "Circle any GIF to get its name",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = GifLensColors.InkPrimary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(GifLensSpace.Sm))
                        Text(
                            "Use the floating pop-up or the notification bar button anytime.",
                            fontSize = 14.sp,
                            lineHeight = 21.sp,
                            color = GifLensColors.InkSecondary,
                            textAlign = TextAlign.Center
                        )
                    }

                    1 -> {
                        OverlayPermissionDemo(isEnabled = overlayGranted)
                        Spacer(Modifier.height(GifLensSpace.Lg))
                        Text(
                            "1. Allow Floating Pop-Up",
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            color = GifLensColors.InkPrimary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(GifLensSpace.Sm))
                        SetupStatusBadge(enabled = overlayGranted, readyText = "Pop-up permission enabled", pendingText = "Required for floating button")
                        Spacer(Modifier.height(GifLensSpace.Lg))
                        LiquidButton(
                            text = if (overlayGranted) "Pop-Up Enabled" else "Enable Pop-Up Permission",
                            onClick = {
                                val intent = Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${context.packageName}")
                                )
                                context.startActivity(intent)
                            },
                            primary = !overlayGranted,
                            icon = if (overlayGranted) Icons.Default.CheckCircle else Icons.Default.Settings,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    2 -> {
                        AccessibilityPermissionDemo(isEnabled = accessibilityGranted)
                        Spacer(Modifier.height(GifLensSpace.Lg))
                        Text(
                            "2. Enable Instant Capture",
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            color = GifLensColors.InkPrimary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(GifLensSpace.Sm))
                        SetupStatusBadge(enabled = accessibilityGranted, readyText = "Instant capture enabled", pendingText = "Required to circle GIFs with zero popups")
                        Spacer(Modifier.height(GifLensSpace.Lg))
                        LiquidButton(
                            text = if (accessibilityGranted) "Instant Capture Enabled" else "Enable Instant Capture",
                            onClick = {
                                context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                            },
                            primary = !accessibilityGranted,
                            icon = if (accessibilityGranted) Icons.Default.CheckCircle else Icons.Default.Settings,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    else -> {
                        QuickTileDemo(compact = false)
                        Spacer(Modifier.height(GifLensSpace.Lg))
                        Text(
                            "3. Notification Bar Button",
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            color = GifLensColors.InkPrimary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(GifLensSpace.Sm))
                        Text(
                            "Add the GIF Lens button right next to Wi-Fi and Flashlight.",
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            color = GifLensColors.InkSecondary,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(GifLensSpace.Lg))
                        LiquidButton(
                            text = "Add to Notification Bar",
                            onClick = { requestAddQuickSettingsTile(context) },
                            primary = true,
                            icon = Icons.Default.Notifications,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }

        // Pager dots
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = GifLensSpace.Md),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            repeat(4) { i ->
                val active = i == pagerState.currentPage
                val dotW by animateDpAsState(
                    targetValue = if (active) 28.dp else 8.dp,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = GifLensMotion.SpringStiffness
                    ),
                    label = "pager_dot"
                )
                Box(
                    modifier = Modifier
                        .padding(horizontal = GifLensSpace.Xs)
                        .height(8.dp)
                        .width(dotW)
                        .clip(CircleShape)
                        .then(
                            if (active) Modifier.background(GifLensColors.logoButtonBrush())
                            else Modifier.background(GifLensColors.Hairline)
                        )
                )
            }
        }

        // Pager Back / Next / Enter App buttons
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(GifLensSpace.Sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (pagerState.currentPage > 0) {
                LiquidButton(
                    text = "Back",
                    onClick = {
                        scope.launch {
                            pagerState.animateScrollToPage(pagerState.currentPage - 1)
                        }
                    },
                    primary = false,
                    icon = Icons.Default.ArrowBack,
                    modifier = Modifier.weight(0.42f)
                )
            }
            val isLast = pagerState.currentPage == 3
            LiquidButton(
                text = if (isLast) "Open GIF Lens" else "Next",
                onClick = {
                    if (isLast) {
                        onFinish()
                    } else {
                        scope.launch {
                            pagerState.animateScrollToPage(pagerState.currentPage + 1)
                        }
                    }
                },
                primary = true,
                icon = if (isLast) Icons.Default.Bolt else Icons.Default.ArrowForward,
                modifier = Modifier.weight(if (pagerState.currentPage > 0) 0.58f else 1f)
            )
        }

        CreatorWatermark()
    }
}

@Composable
private fun SetupStatusBadge(
    enabled: Boolean,
    readyText: String,
    pendingText: String
) {
    Surface(
        shape = RoundedCornerShape(GifLensRadius.Pill),
        color = if (enabled) GifLensColors.Accent.copy(alpha = 0.14f) else GifLensColors.SurfaceRaised,
        border = BorderStroke(
            1.dp,
            if (enabled) GifLensColors.Accent.copy(alpha = 0.5f) else GifLensColors.Hairline
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = if (enabled) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                contentDescription = null,
                tint = if (enabled) GifLensColors.Accent else GifLensColors.Warning,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = if (enabled) readyText else pendingText,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (enabled) GifLensColors.Accent else GifLensColors.InkSecondary
            )
        }
    }
}

@Composable
fun GifLensHome(
    store: GifLensStore,
    onReplayTour: () -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }
    val tabs = remember {
        listOf(
            LiquidTabItem("Finder", Icons.Default.Bolt),
            LiquidTabItem("Style", Icons.Default.Palette),
            LiquidTabItem("History", Icons.Default.History)
        )
    }

    Scaffold(
        containerColor = GifLensColors.Canvas,
        topBar = {
            Column(modifier = Modifier.statusBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = GifLensSpace.Lg, vertical = GifLensSpace.Md),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_giflens_logo),
                        contentDescription = "GIF Lens logo",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(GifLensRadius.Inner))
                            .background(GifLensColors.Canvas)
                    )
                    Spacer(Modifier.width(GifLensSpace.Md))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "GIF Lens",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = GifLensColors.InkPrimary
                        )
                        Text(
                            "by hani mohd",
                            fontSize = 11.sp,
                            letterSpacing = 0.3.sp,
                            color = GifLensColors.InkSecondary
                        )
                    }
                    IconButton(
                        onClick = onReplayTour,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            Icons.Default.HelpOutline,
                            contentDescription = "Replay setup guide",
                            tint = GifLensColors.InkSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                HorizontalDivider(color = GifLensColors.Hairline, thickness = 1.dp)
            }
        },
        bottomBar = {
            LiquidBottomTabs(
                items = tabs,
                selectedIndex = tab,
                onSelect = { tab = it }
            )
        }
    ) { padding ->
        AnimatedContent(
            targetState = tab,
            transitionSpec = {
                val direction = if (targetState > initialState) 1 else -1
                (slideInHorizontally(tween(GifLensMotion.StandardMs)) { it / 6 * direction } +
                    fadeIn(tween(GifLensMotion.StandardMs))) togetherWith
                    (slideOutHorizontally(tween(GifLensMotion.FastMs)) { -it / 6 * direction } +
                        fadeOut(tween(GifLensMotion.FastMs)))
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = GifLensSpace.Lg, vertical = GifLensSpace.Md),
            label = "home_tabs"
        ) { current ->
            when (current) {
                0 -> FinderTab()
                1 -> StyleCustomizeTab(store)
                else -> HistoryTab(store)
            }
        }
    }
}

/**
 * Clean, visual Finder screen with two first-class options:
 * 1) Floating Pop-Up (ON / OFF + live visual preview)
 * 2) Notification Bar Button (one-tap Add + visual Quick Settings preview)
 */
@Composable
fun FinderTab() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var bubbleOn by remember { mutableStateOf(GifBubbleService.isRunning) }
    var instantCaptureOn by remember { mutableStateOf(GifAccessibilityService.isEnabled()) }

    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                bubbleOn = GifBubbleService.isRunning
                instantCaptureOn = GifAccessibilityService.isEnabled()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    fun toggleBubble() {
        if (!Settings.canDrawOverlays(context)) {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            context.startActivity(intent)
            Toast.makeText(context, "Allow GIF Lens to appear on top", Toast.LENGTH_LONG).show()
        } else if (bubbleOn) {
            context.stopService(Intent(context, GifBubbleService::class.java))
            bubbleOn = false
        } else {
            val svc = Intent(context, GifBubbleService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(svc)
            } else {
                context.startService(svc)
            }
            bubbleOn = true
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(GifLensSpace.Lg)
    ) {
        // OPTION 1: Floating Pop-Up Button (Visual Demo + ON/OFF Toggle)
        StaggeredEntrance(delayMs = 0) {
            LiquidGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                rainbowRim = bubbleOn,
                strong = true
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(GifLensSpace.Lg),
                    verticalArrangement = Arrangement.spacedBy(GifLensSpace.Md)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Floating Pop-Up",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = GifLensColors.InkPrimary
                            )
                            Spacer(Modifier.height(2.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(if (bubbleOn) GifLensColors.Accent else GifLensColors.InkSecondary)
                                )
                                Text(
                                    if (bubbleOn) "On" else "Off",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (bubbleOn) GifLensColors.Accent else GifLensColors.InkSecondary
                                )
                            }
                        }
                        LiquidToggle(
                            checked = bubbleOn,
                            onCheckedChange = { toggleBubble() },
                            contentDesc = "Turn floating pop-up on or off"
                        )
                    }

                    FloatingPopupDemo(isOn = bubbleOn)

                    LiquidButton(
                        text = if (bubbleOn) "Turn Pop-Up Off" else "Turn Pop-Up On",
                        onClick = { toggleBubble() },
                        primary = !bubbleOn,
                        icon = Icons.Default.Bolt,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // OPTION 2: Notification Bar Button (Visual Demo + One-Tap Add)
        StaggeredEntrance(delayMs = 70) {
            LiquidGlassPanel(
                modifier = Modifier.fillMaxWidth(),
                strong = true
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(GifLensSpace.Lg),
                    verticalArrangement = Arrangement.spacedBy(GifLensSpace.Md)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Notification Bar Button",
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                color = GifLensColors.InkPrimary
                            )
                            Text(
                                "No pop-up needed · pull down & tap",
                                fontSize = 12.sp,
                                color = GifLensColors.InkSecondary
                            )
                        }
                    }

                    QuickTileDemo(compact = true)

                    LiquidButton(
                        text = "Add to Notification Bar",
                        onClick = { requestAddQuickSettingsTile(context) },
                        primary = true,
                        icon = Icons.Default.Notifications,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        // Compact Instant Capture check row (only prominent if not yet enabled)
        StaggeredEntrance(delayMs = 120) {
            LiquidGlassPanel(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 58.dp)
                        .clickable(role = Role.Button) {
                            context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                        }
                        .padding(horizontal = GifLensSpace.Lg, vertical = GifLensSpace.Md),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Instant Capture",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = GifLensColors.InkPrimary,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        shape = RoundedCornerShape(GifLensRadius.Pill),
                        color = if (instantCaptureOn) GifLensColors.Accent.copy(alpha = 0.14f)
                        else GifLensColors.Warning.copy(alpha = 0.14f),
                        border = BorderStroke(
                            1.dp,
                            if (instantCaptureOn) GifLensColors.Accent.copy(alpha = 0.45f)
                            else GifLensColors.Warning.copy(alpha = 0.45f)
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = if (instantCaptureOn) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                                contentDescription = null,
                                tint = if (instantCaptureOn) GifLensColors.Accent else GifLensColors.Warning,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = if (instantCaptureOn) "Ready" else "Enable",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (instantCaptureOn) GifLensColors.Accent else GifLensColors.Warning
                            )
                        }
                    }
                    Spacer(Modifier.width(GifLensSpace.Xs))
                    Icon(
                        Icons.Default.ChevronRight,
                        contentDescription = "Open accessibility settings",
                        tint = GifLensColors.InkSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        CreatorWatermark(prefix = "GIF Lens")
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StyleCustomizeTab(store: GifLensStore) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var style by remember { mutableStateOf(store.loadBubbleStyle()) }
    var customBmp by remember { mutableStateOf(store.loadCustomBubbleBitmap()) }

    fun applyAndNotify(updated: BubbleStyle) {
        style = updated
        store.saveBubbleStyle(updated)
        if (GifBubbleService.isRunning) {
            val intent = Intent(context, GifBubbleService::class.java).apply {
                action = GifBubbleService.ACTION_REFRESH_STYLE
            }
            context.startService(intent)
        }
    }

    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val bmp = BitmapFactory.decodeStream(stream)
                    if (bmp != null) {
                        store.saveCustomBubbleBitmap(bmp)
                        customBmp = store.loadCustomBubbleBitmap()
                        applyAndNotify(style.copy(hasCustomImage = true, imageZoom = 1.0f))
                        Toast.makeText(context, "Icon updated", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    val isRainbow = style.accent == "rainbow"
    val targetAccentColor = when (style.accent) {
        "cyan" -> GifLensColors.AccentCyan
        "purple" -> GifLensColors.AccentPurple
        "coral" -> GifLensColors.AccentCoral
        "minimal" -> GifLensColors.Hairline
        else -> GifLensColors.Accent
    }
    val animatedAccent by animateColorAsState(
        targetValue = targetAccentColor,
        animationSpec = tween(GifLensMotion.StandardMs),
        label = "preview_accent"
    )
    val animatedHeight by animateDpAsState(
        targetValue = style.sizeDp.dp,
        animationSpec = spring(
            dampingRatio = GifLensMotion.SpringDamping,
            stiffness = GifLensMotion.SpringStiffness
        ),
        label = "preview_h"
    )
    val animatedWidth by animateDpAsState(
        targetValue = if (style.shape == "pill") (style.sizeDp * 1.45f).dp else style.sizeDp.dp,
        animationSpec = spring(
            dampingRatio = GifLensMotion.SpringDamping,
            stiffness = GifLensMotion.SpringStiffness
        ),
        label = "preview_w"
    )
    val previewShape = when (style.shape) {
        "squircle" -> RoundedCornerShape(GifLensRadius.Panel)
        else -> CircleShape
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(GifLensSpace.Lg)
    ) {
        StaggeredEntrance(delayMs = 0) {
            LiquidGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(156.dp),
                accentTint = if (isRainbow) null else animatedAccent,
                rainbowRim = isRainbow,
                strong = true
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(style) {
                            detectTransformGestures { _, _, zoom, _ ->
                                if (zoom != 1f) {
                                    val nextZoom = (style.imageZoom * zoom).coerceIn(0.5f, 2.5f)
                                    applyAndNotify(style.copy(imageZoom = nextZoom))
                                }
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val borderMod = if (isRainbow) {
                        Modifier.border(2.5.dp, GifLensColors.logoSpectrumBrush(), previewShape)
                    } else {
                        Modifier.border(2.5.dp, animatedAccent, previewShape)
                    }

                    Box(
                        modifier = Modifier
                            .width(animatedWidth)
                            .height(animatedHeight)
                            .alpha(style.opacity)
                            .clip(previewShape)
                            .background(GifLensColors.Canvas)
                            .then(borderMod)
                            .padding(2.dp)
                            .clip(previewShape),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = customBmp
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Custom floating icon preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer(
                                        scaleX = style.imageZoom,
                                        scaleY = style.imageZoom
                                    )
                            )
                        } else {
                            Image(
                                painter = painterResource(id = R.drawable.ic_giflens_logo),
                                contentDescription = "GIF Lens logo preview",
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer(
                                        scaleX = style.imageZoom,
                                        scaleY = style.imageZoom
                                    )
                            )
                        }
                    }

                    Text(
                        text = "Pinch preview or use zoom below",
                        fontSize = 11.sp,
                        color = GifLensColors.InkSecondary,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = GifLensSpace.Sm)
                    )
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(GifLensSpace.Sm),
            modifier = Modifier.fillMaxWidth()
        ) {
            LiquidButton(
                text = "Pick image",
                onClick = { imagePicker.launch("image/*") },
                primary = true,
                icon = Icons.Default.Image,
                modifier = Modifier.weight(1f)
            )
            if (customBmp != null) {
                LiquidButton(
                    text = "Reset",
                    onClick = {
                        store.clearCustomBubbleBitmap()
                        customBmp = null
                        applyAndNotify(style.copy(hasCustomImage = false, imageZoom = 1.0f))
                    },
                    primary = false,
                    icon = Icons.Default.RestartAlt
                )
            }
        }

        // Image Zoom Editor
        StaggeredEntrance(delayMs = 45) {
            LiquidGlassPanel(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(GifLensSpace.Lg),
                    verticalArrangement = Arrangement.spacedBy(GifLensSpace.Sm)
                ) {
                    LiquidSlider(
                        label = "Image zoom",
                        valueText = "${(style.imageZoom * 100).roundToInt()}%",
                        value = style.imageZoom,
                        valueRange = 0.5f..2.5f,
                        onValueChange = { applyAndNotify(style.copy(imageZoom = it)) }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(GifLensSpace.Sm),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LiquidButton(
                            text = "Zoom out",
                            onClick = {
                                val next = (style.imageZoom - 0.15f).coerceIn(0.5f, 2.5f)
                                applyAndNotify(style.copy(imageZoom = next))
                            },
                            primary = false,
                            icon = Icons.Default.Remove,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 56.dp, minHeight = 52.dp)
                                .clip(RoundedCornerShape(GifLensRadius.Control))
                                .background(GifLensColors.SurfaceRaised)
                                .border(1.dp, GifLensColors.Hairline, RoundedCornerShape(GifLensRadius.Control))
                                .clickable(role = Role.Button) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    applyAndNotify(style.copy(imageZoom = 1.0f))
                                }
                                .padding(horizontal = GifLensSpace.Md),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "100%",
                                style = TextStyle(
                                    fontFeatureSettings = "tnum",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = GifLensColors.InkPrimary
                                )
                            )
                        }
                        LiquidButton(
                            text = "Zoom in",
                            onClick = {
                                val next = (style.imageZoom + 0.15f).coerceIn(0.5f, 2.5f)
                                applyAndNotify(style.copy(imageZoom = next))
                            },
                            primary = false,
                            icon = Icons.Default.Add,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        StaggeredEntrance(delayMs = 80) {
            LiquidGlassPanel(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(GifLensSpace.Lg),
                    verticalArrangement = Arrangement.spacedBy(GifLensSpace.Md)
                ) {
                    LiquidSlider(
                        label = "Size",
                        valueText = "${style.sizeDp} dp",
                        value = style.sizeDp.toFloat(),
                        valueRange = 40f..96f,
                        onValueChange = { applyAndNotify(style.copy(sizeDp = it.roundToInt())) }
                    )

                    HorizontalDivider(color = GifLensColors.Hairline, thickness = 1.dp)

                    LiquidSlider(
                        label = "Opacity",
                        valueText = "${(style.opacity * 100).roundToInt()}%",
                        value = style.opacity,
                        valueRange = 0.2f..1.0f,
                        onValueChange = { applyAndNotify(style.copy(opacity = it)) }
                    )
                }
            }
        }

        StaggeredEntrance(delayMs = 120) {
            LiquidGlassPanel(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(GifLensSpace.Lg),
                    verticalArrangement = Arrangement.spacedBy(GifLensSpace.Md)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(GifLensSpace.Sm)) {
                        Text(
                            "Shape",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = GifLensColors.InkPrimary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(GifLensSpace.Sm),
                            verticalArrangement = Arrangement.spacedBy(GifLensSpace.Sm)
                        ) {
                            listOf("circle" to "Circle", "squircle" to "Squircle", "pill" to "Pill").forEach { (id, label) ->
                                LiquidChip(
                                    label = label,
                                    selected = style.shape == id,
                                    onClick = { applyAndNotify(style.copy(shape = id)) }
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = GifLensColors.Hairline, thickness = 1.dp)

                    Column(verticalArrangement = Arrangement.spacedBy(GifLensSpace.Sm)) {
                        Text(
                            "Border",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = GifLensColors.InkPrimary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(GifLensSpace.Sm),
                            verticalArrangement = Arrangement.spacedBy(GifLensSpace.Sm)
                        ) {
                            LiquidChip(
                                label = "Logo",
                                selected = style.accent == "rainbow",
                                rainbowSwatch = true,
                                onClick = { applyAndNotify(style.copy(accent = "rainbow")) }
                            )
                            listOf(
                                Triple("mint", "Mint", GifLensColors.Accent),
                                Triple("cyan", "Cyan", GifLensColors.AccentCyan),
                                Triple("purple", "Purple", GifLensColors.AccentPurple),
                                Triple("coral", "Coral", GifLensColors.AccentCoral),
                                Triple("minimal", "Dark", GifLensColors.Hairline)
                            ).forEach { (id, label, swatch) ->
                                LiquidChip(
                                    label = label,
                                    selected = style.accent == id,
                                    swatchColor = swatch,
                                    onClick = { applyAndNotify(style.copy(accent = id)) }
                                )
                            }
                        }
                    }
                }
            }
        }

        CreatorWatermark(prefix = "GIF Lens")
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryTab(store: GifLensStore) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    var items by remember { mutableStateOf(store.loadHistory()) }

    if (items.isEmpty()) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(GifLensSpace.Lg))
            LiquidGlassPanel(modifier = Modifier.padding(GifLensSpace.Lg)) {
                Column(
                    modifier = Modifier.padding(GifLensSpace.Xl),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(GifLensSpace.Sm)
                ) {
                    Icon(
                        Icons.Default.History,
                        contentDescription = null,
                        tint = GifLensColors.InkSecondary,
                        modifier = Modifier.size(32.dp)
                    )
                    Text(
                        "No saved GIFs yet",
                        color = GifLensColors.InkPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        "Circle a GIF on Instagram and your matches will appear here.",
                        color = GifLensColors.InkSecondary,
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
            CreatorWatermark(prefix = "GIF Lens")
        }
    } else {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(GifLensSpace.Sm)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = GifLensSpace.Xs),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val countLabel = if (items.size == 1) "1 saved GIF · swipe left to delete"
                else "${items.size} saved GIFs · swipe left to delete"
                Text(
                    countLabel,
                    style = TextStyle(
                        fontFeatureSettings = "tnum",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = GifLensColors.InkSecondary
                    )
                )
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 36.dp)
                        .clip(RoundedCornerShape(GifLensRadius.Pill))
                        .clickable(role = Role.Button) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            store.clearHistory()
                            items = emptyList()
                        }
                        .padding(horizontal = GifLensSpace.Sm),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "Clear all",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = GifLensColors.AccentCoral
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(GifLensSpace.Sm)
            ) {
                itemsIndexed(
                    items = items,
                    key = { _, item -> item.timestamp }
                ) { _, item ->
                    val dismissState = rememberSwipeToDismissBoxState(
                        confirmValueChange = { value ->
                            if (value == SwipeToDismissBoxValue.EndToStart) {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                store.deleteHistoryItem(item.timestamp)
                                items = items.filterNot { it.timestamp == item.timestamp }
                                true
                            } else {
                                false
                            }
                        }
                    )

                    SwipeToDismissBox(
                        state = dismissState,
                        enableDismissFromStartToEnd = false,
                        backgroundContent = {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(RoundedCornerShape(GifLensRadius.Control))
                                    .background(GifLensColors.DestructiveSurface)
                                    .border(
                                        1.dp,
                                        GifLensColors.AccentCoral.copy(alpha = 0.5f),
                                        RoundedCornerShape(GifLensRadius.Control)
                                    )
                                    .padding(horizontal = GifLensSpace.Lg),
                                contentAlignment = Alignment.CenterEnd
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        "Delete",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = GifLensColors.AccentCoral
                                    )
                                    Icon(
                                        Icons.Default.Delete,
                                        contentDescription = "Delete saved GIF",
                                        tint = GifLensColors.AccentCoral,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    ) {
                        LiquidGlassPanel(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(GifLensRadius.Control)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 60.dp)
                                    .clickable(role = Role.Button) {
                                        val top = item.keywords.firstOrNull() ?: item.title
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("GIPHY Search", top))
                                        Toast.makeText(context, "Copied \"$top\"", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(horizontal = GifLensSpace.Lg, vertical = GifLensSpace.Md),
                                verticalArrangement = Arrangement.spacedBy(GifLensSpace.Xs)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        item.title,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = GifLensColors.InkPrimary,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Icon(
                                        Icons.Default.ContentCopy,
                                        contentDescription = "Copy search term",
                                        tint = GifLensColors.AccentCyan,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Text(
                                    item.keywords.joinToString(" · "),
                                    fontSize = 13.sp,
                                    lineHeight = 18.sp,
                                    color = GifLensColors.InkSecondary
                                )
                            }
                        }
                    }
                }
                item {
                    CreatorWatermark(prefix = "GIF Lens")
                }
            }
        }
    }
}
