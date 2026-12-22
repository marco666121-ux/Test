package tech.opena.giflens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.max
import kotlin.math.min

class CaptureOverlayActivity : ComponentActivity() {

    companion object {
        const val EXTRA_TRIGGER_DELAY_MS = "trigger_delay_ms"

        @Volatile
        var pendingScreenshots: List<Bitmap> = emptyList()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val triggerDelay = intent.getLongExtra(EXTRA_TRIGGER_DELAY_MS, 0L)
        if (triggerDelay > 0L) {
            GifAccessibilityService.triggerCapture(applicationContext, delayMs = triggerDelay)
            finish()
            return
        }

        val frames = pendingScreenshots
        pendingScreenshots = emptyList()
        if (frames.isEmpty()) {
            finish()
            return
        }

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
                CircleSelectGifScreen(
                    screenshots = frames,
                    onClose = { finish() }
                )
            }
        }
    }
}

@Composable
fun CircleSelectGifScreen(
    screenshots: List<Bitmap>,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val store = remember { GifLensStore(context) }

    val baseFrame = screenshots.first()
    val imageBitmaps = remember(screenshots) { screenshots.map { it.asImageBitmap() } }

    var activeFrameIdx by remember { mutableIntStateOf(0) }
    LaunchedEffect(screenshots.size) {
        if (screenshots.size > 1) {
            while (true) {
                delay(if (screenshots.size >= 6) 110L else 550L)
                activeFrameIdx = (activeFrameIdx + 1) % screenshots.size
            }
        }
    }

    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    val strokePoints = remember { mutableStateListOf<Offset>() }

    var croppedFrames by remember { mutableStateOf<List<Bitmap>>(emptyList()) }
    val croppedImageBitmaps = remember(croppedFrames) { croppedFrames.map { it.asImageBitmap() } }
    var isSearching by remember { mutableStateOf(false) }
    var searchStage by remember { mutableStateOf("Reading GIF motion...") }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var matchResult by remember { mutableStateOf<GifMatchResult?>(null) }

    val reticleTransition = rememberInfiniteTransition(label = "reticle_pulse")
    val reticleAlpha by reticleTransition.animateFloat(
        initialValue = 0.45f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(GifLensMotion.ReticlePulseMs, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "reticle_alpha"
    )

    fun copyTermAndClose(term: String) {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("GIPHY Search", term))
        Toast.makeText(context, "Copied \"$term\"", Toast.LENGTH_SHORT).show()
        onClose()
    }

    fun cropAndIdentify() {
        if (strokePoints.size < 4 || canvasSize.width == 0 || canvasSize.height == 0) return

        val minX = strokePoints.minOf { it.x }
        val maxX = strokePoints.maxOf { it.x }
        val minY = strokePoints.minOf { it.y }
        val maxY = strokePoints.maxOf { it.y }

        val scaleX = baseFrame.width.toFloat() / canvasSize.width
        val scaleY = baseFrame.height.toFloat() / canvasSize.height

        val left = max(0, (minX * scaleX).toInt() - 12)
        val top = max(0, (minY * scaleY).toInt() - 12)
        val right = min(baseFrame.width, (maxX * scaleX).toInt() + 12)
        val bottom = min(baseFrame.height, (maxY * scaleY).toInt() + 12)

        val w = right - left
        val h = bottom - top
        if (w < 40 || h < 40) {
            Toast.makeText(context, "Draw a larger circle around the GIF", Toast.LENGTH_SHORT).show()
            strokePoints.clear()
            return
        }

        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)

        val crops = screenshots.mapNotNull { frame ->
            runCatching {
                val safeLeft = left.coerceIn(0, (frame.width - 1).coerceAtLeast(0))
                val safeTop = top.coerceIn(0, (frame.height - 1).coerceAtLeast(0))
                val safeW = w.coerceAtMost(frame.width - safeLeft)
                val safeH = h.coerceAtMost(frame.height - safeTop)
                if (safeW >= 20 && safeH >= 20) {
                    Bitmap.createBitmap(frame, safeLeft, safeTop, safeW, safeH)
                } else null
            }.getOrNull()
        }

        if (crops.isEmpty()) return

        croppedFrames = crops
        isSearching = true
        searchStage = if (crops.size > 1) "Reading ${crops.size}-frame motion..." else "Analyzing GIF..."
        errorMsg = null
        matchResult = null

        scope.launch {
            try {
                val res = GifFinderEngine.identifyGifFrames(
                    frames = crops,
                    geminiApiKey = SecretVault.geminiKey(),
                    giphyApiKey = SecretVault.giphyKey(),
                    onStage = { stage -> searchStage = stage }
                )
                matchResult = res
                store.addHistory(
                    SavedGifResult(
                        title = res.title,
                        keywords = res.searchTerms,
                        timestamp = System.currentTimeMillis()
                    )
                )
            } catch (e: Throwable) {
                errorMsg = e.message ?: "Could not identify GIF"
            } finally {
                isSearching = false
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Image(
            bitmap = imageBitmaps[activeFrameIdx.coerceIn(0, imageBitmaps.lastIndex)],
            contentDescription = "Captured screen animation",
            contentScale = ContentScale.FillBounds,
            modifier = Modifier
                .fillMaxSize()
                .onSizeChanged { canvasSize = it }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { start ->
                            strokePoints.clear()
                            strokePoints.add(start)
                            matchResult = null
                            errorMsg = null
                        },
                        onDrag = { change, _ ->
                            strokePoints.add(change.position)
                        },
                        onDragEnd = {
                            cropAndIdentify()
                        }
                    )
                }
        )

        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(GifLensColors.Scrim)
            if (strokePoints.size > 1) {
                val path = Path().apply {
                    moveTo(strokePoints.first().x, strokePoints.first().y)
                    strokePoints.drop(1).forEach { lineTo(it.x, it.y) }
                }
                drawPath(
                    path = path,
                    brush = GifLensColors.logoSpectrumBrush(),
                    alpha = 0.30f,
                    style = Stroke(width = 18f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    path = path,
                    brush = GifLensColors.logoSpectrumBrush(),
                    style = Stroke(width = 6.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                )

                val minX = strokePoints.minOf { it.x }
                val maxX = strokePoints.maxOf { it.x }
                val minY = strokePoints.minOf { it.y }
                val maxY = strokePoints.maxOf { it.y }
                val boxW = maxX - minX
                val boxH = maxY - minY

                if (boxW > 24f && boxH > 24f) {
                    val activeAlpha = if (isSearching) reticleAlpha else 0.9f
                    drawRect(
                        color = GifLensColors.AccentCyan.copy(alpha = if (isSearching) 0.14f * activeAlpha else 0.12f),
                        topLeft = Offset(minX, minY),
                        size = Size(boxW, boxH)
                    )

                    val cornerLen = min(32f, min(boxW, boxH) * 0.25f)
                    val bracketColor = GifLensColors.Accent.copy(alpha = activeAlpha)
                    val sw = 6f
                    drawLine(bracketColor, Offset(minX, minY), Offset(minX + cornerLen, minY), sw, StrokeCap.Round)
                    drawLine(bracketColor, Offset(minX, minY), Offset(minX, minY + cornerLen), sw, StrokeCap.Round)
                    drawLine(bracketColor, Offset(maxX, minY), Offset(maxX - cornerLen, minY), sw, StrokeCap.Round)
                    drawLine(bracketColor, Offset(maxX, minY), Offset(maxX, minY + cornerLen), sw, StrokeCap.Round)
                    drawLine(bracketColor, Offset(minX, maxY), Offset(minX + cornerLen, maxY), sw, StrokeCap.Round)
                    drawLine(bracketColor, Offset(minX, maxY), Offset(minX, maxY - cornerLen), sw, StrokeCap.Round)
                    drawLine(bracketColor, Offset(maxX, maxY), Offset(maxX - cornerLen, maxY), sw, StrokeCap.Round)
                    drawLine(bracketColor, Offset(maxX, maxY), Offset(maxX, maxY - cornerLen), sw, StrokeCap.Round)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(GifLensSpace.Lg),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            LiquidGlassPanel(
                shape = RoundedCornerShape(GifLensRadius.Pill),
                rainbowRim = true,
                strong = true
            ) {
                val pillLabel = when {
                    isSearching -> searchStage
                    screenshots.size > 1 -> "Circle the GIF · ${screenshots.size} frames"
                    else -> "Circle the GIF"
                }
                Text(
                    text = pillLabel,
                    color = GifLensColors.InkPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = GifLensSpace.Lg, vertical = GifLensSpace.Md)
                )
            }

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(GifLensColors.GlassSurfaceStrong)
                    .border(1.dp, liquidGlassBorderBrush(), CircleShape)
                    .clickable(role = Role.Button, onClick = onClose),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = "Close capture overlay",
                    tint = GifLensColors.InkPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        val showSheet = isSearching || matchResult != null || errorMsg != null
        AnimatedVisibility(
            visible = showSheet,
            enter = slideInVertically(
                animationSpec = spring(
                    dampingRatio = GifLensMotion.SpringDamping,
                    stiffness = GifLensMotion.SpringStiffness
                ),
                initialOffsetY = { it }
            ) + fadeIn(tween(GifLensMotion.FastMs)),
            exit = slideOutVertically(tween(GifLensMotion.FastMs)) { it } +
                fadeOut(tween(GifLensMotion.FastMs)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            val sheetShape = RoundedCornerShape(
                topStart = GifLensRadius.Sheet,
                topEnd = GifLensRadius.Sheet
            )
            LiquidGlassPanel(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 620.dp),
                shape = sheetShape,
                rainbowRim = matchResult != null,
                strong = true
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding()
                        .padding(GifLensSpace.Lg),
                    verticalArrangement = Arrangement.spacedBy(GifLensSpace.Md)
                ) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .width(36.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(GifLensColors.Hairline)
                    )

                    if (isSearching) {
                        Column(verticalArrangement = Arrangement.spacedBy(GifLensSpace.Md)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(GifLensSpace.Sm)
                            ) {
                                if (croppedImageBitmaps.isNotEmpty()) {
                                    Image(
                                        bitmap = croppedImageBitmaps[activeFrameIdx.coerceIn(0, croppedImageBitmaps.lastIndex)],
                                        contentDescription = "Captured animation preview",
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .border(1.dp, GifLensColors.AccentCyan, RoundedCornerShape(10.dp))
                                    )
                                }
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = GifLensColors.AccentCyan
                                )
                                Text(
                                    searchStage,
                                    color = GifLensColors.InkPrimary,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                            ShimmerBox(
                                modifier = Modifier
                                    .fillMaxWidth(0.65f)
                                    .height(22.dp)
                            )
                            ShimmerBox(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(96.dp),
                                cornerRadius = GifLensRadius.Control
                            )
                            ShimmerBox(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp),
                                cornerRadius = GifLensRadius.Control
                            )
                        }
                    }

                    errorMsg?.let { err ->
                        Text(
                            err,
                            color = GifLensColors.AccentCoral,
                            fontSize = 14.sp,
                            lineHeight = 20.sp
                        )
                    }

                    matchResult?.let { res ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(GifLensSpace.Md),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (croppedImageBitmaps.isNotEmpty()) {
                                Image(
                                    bitmap = croppedImageBitmaps[activeFrameIdx.coerceIn(0, croppedImageBitmaps.lastIndex)],
                                    contentDescription = "Animated GIF crop preview",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(1.5.dp, GifLensColors.logoSpectrumBrush(), RoundedCornerShape(12.dp))
                                )
                            }
                            Column(
                                verticalArrangement = Arrangement.spacedBy(GifLensSpace.Xs),
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        res.title,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = GifLensColors.InkPrimary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (res.isVisuallyVerified) {
                                        Icon(
                                            Icons.Default.Verified,
                                            contentDescription = "Visually matched on GIPHY",
                                            tint = GifLensColors.Accent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                                if (res.explanation.isNotBlank()) {
                                    Text(
                                        res.explanation,
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        color = GifLensColors.InkSecondary
                                    )
                                }
                            }
                        }

                        // Real visually-matched GIPHY thumbnails strip (1-tap to copy its exact tag!)
                        if (res.visualMatches.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = if (res.isVisuallyVerified) {
                                        "MATCHED ON GIPHY · TAP TO COPY TAG"
                                    } else {
                                        "CLOSEST GIPHY MATCHES · TAP TO COPY"
                                    },
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.8.sp,
                                    color = if (res.isVisuallyVerified) GifLensColors.Accent else GifLensColors.InkSecondary
                                )

                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    itemsIndexed(res.visualMatches) { idx, candidate ->
                                        val isTop = idx == 0
                                        val cardShape = RoundedCornerShape(14.dp)
                                        Column(
                                            modifier = Modifier
                                                .width(116.dp)
                                                .clip(cardShape)
                                                .background(GifLensColors.SurfaceRaised)
                                                .border(
                                                    width = if (isTop) 1.5.dp else 1.dp,
                                                    color = if (isTop) GifLensColors.Accent else GifLensColors.Hairline,
                                                    shape = cardShape
                                                )
                                                .clickable(role = Role.Button) {
                                                    copyTermAndClose(candidate.searchPhrase)
                                                }
                                                .padding(6.dp),
                                            verticalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .height(86.dp)
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(GifLensColors.Canvas)
                                            ) {
                                                val thumbBmp = candidate.thumbnail
                                                if (thumbBmp != null) {
                                                    val imgBmp = remember(candidate.id) { thumbBmp.asImageBitmap() }
                                                    Image(
                                                        bitmap = imgBmp,
                                                        contentDescription = candidate.title,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                }
                                                if (isTop) {
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.TopStart)
                                                            .padding(4.dp)
                                                            .clip(RoundedCornerShape(6.dp))
                                                            .background(GifLensColors.Accent)
                                                            .padding(horizontal = 5.dp, vertical = 2.dp)
                                                    ) {
                                                        Text(
                                                            text = if (candidate.isExactMatch) "EXACT" else "#1 MATCH",
                                                            color = GifLensColors.Canvas,
                                                            fontSize = 9.sp,
                                                            fontWeight = FontWeight.ExtraBold
                                                        )
                                                    }
                                                }
                                            }

                                            Text(
                                                text = candidate.searchPhrase,
                                                color = GifLensColors.InkPrimary,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                                lineHeight = 14.sp
                                            )

                                            if (candidate.username.isNotBlank()) {
                                                Text(
                                                    text = "@${candidate.username}",
                                                    color = GifLensColors.AccentCyan,
                                                    fontSize = 10.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        val topTerm = res.searchTerms.firstOrNull()
                        if (topTerm != null) {
                            LiquidButton(
                                text = topTerm,
                                onClick = { copyTermAndClose(topTerm) },
                                primary = true,
                                icon = Icons.Default.ContentCopy,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }

                        val moreTerms = res.searchTerms.drop(1)
                        if (moreTerms.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(GifLensRadius.Control))
                                    .background(GifLensColors.SurfaceRaised)
                                    .border(1.dp, GifLensColors.Hairline, RoundedCornerShape(GifLensRadius.Control))
                            ) {
                                moreTerms.forEachIndexed { idx, term ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 46.dp)
                                            .clickable(role = Role.Button) { copyTermAndClose(term) }
                                            .padding(horizontal = GifLensSpace.Lg, vertical = GifLensSpace.Sm),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            term,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = GifLensColors.InkPrimary,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Icon(
                                            Icons.Default.ContentCopy,
                                            contentDescription = "Copy $term",
                                            tint = GifLensColors.InkSecondary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    if (idx < moreTerms.lastIndex) {
                                        HorizontalDivider(color = GifLensColors.Hairline, thickness = 1.dp)
                                    }
                                }
                            }
                        }
                    }

                    croppedFrames.firstOrNull()?.let { crop ->
                        LiquidButton(
                            text = "Search in Google Lens",
                            onClick = { shareCroppedBitmap(context, crop) },
                            primary = false,
                            icon = Icons.Default.Share,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    CreatorWatermark(prefix = "GIF Lens")
                }
            }
        }
    }
}

private fun shareCroppedBitmap(context: Context, bitmap: Bitmap) {
    val dir = File(context.cacheDir, "crops").apply { mkdirs() }
    val file = File(dir, "gif_crop.jpg")
    file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "image/jpeg"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Search GIF with"))
}
