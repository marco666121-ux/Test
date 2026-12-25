package com.hanimohd.metastrip

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.hanimohd.metastrip.engine.ImageFormatType
import com.hanimohd.metastrip.engine.LoadedImageState
import com.hanimohd.metastrip.engine.MetaChunk
import com.hanimohd.metastrip.engine.MetadataEngine
import com.hanimohd.metastrip.ui.GlassColors
import com.hanimohd.metastrip.ui.LiquidGlassCard
import com.hanimohd.metastrip.ui.MetaStripTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class StudioTab(val label: String, val icon: ImageVector) {
    INSPECT("Inspect", Icons.Rounded.VerifiedUser),
    TAGS("Tags", Icons.Rounded.Code),
    BATCH("Batch", Icons.Rounded.AutoFixHigh)
}

private enum class TagFilter(val label: String) {
    ALL("All"),
    AI("AI / C2PA"),
    TEXT("Plain Text"),
    BINARY("Binary")
}

class MainActivity : ComponentActivity() {
    private val sharedSingleUri = mutableStateOf<Uri?>(null)
    private val sharedBatchUris = mutableStateOf<List<Uri>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleIncomingIntent(intent)

        setContent {
            MetaStripTheme {
                MetaStripApp(
                    incomingSingleUri = sharedSingleUri.value,
                    incomingBatchUris = sharedBatchUris.value,
                    onConsumedIncoming = {
                        sharedSingleUri.value = null
                        sharedBatchUris.value = emptyList()
                    }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    @Suppress("DEPRECATION")
    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                if (uri != null) sharedSingleUri.value = uri
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                }
                if (!uris.isNullOrEmpty()) sharedBatchUris.value = uris
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MetaStripApp(
    incomingSingleUri: Uri?,
    incomingBatchUris: List<Uri>,
    onConsumedIncoming: () -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeTab by remember { mutableStateOf(StudioTab.INSPECT) }
    var imageState by remember { mutableStateOf<LoadedImageState?>(null) }
    var jpegQuality by remember { mutableFloatStateOf(95f) }
    var showZoomDialog by remember { mutableStateOf(false) }
    var showAddTagSheet by remember { mutableStateOf(false) }
    var showDeleteAllConfirm by remember { mutableStateOf(false) }

    // Batch state
    var batchUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var batchRunning by remember { mutableStateOf(false) }
    var batchDoneCount by remember { mutableIntStateOf(0) }

    fun notify(msg: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
        }
    }

    fun loadSingleUri(uri: Uri) {
        scope.launch {
            val res = withContext(Dispatchers.IO) { MetadataEngine.loadFromUri(context, uri) }
            res.onSuccess {
                imageState = it
                activeTab = StudioTab.INSPECT
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                notify("Loaded ${it.fileName}")
            }.onFailure {
                notify(it.message ?: "Failed to load image")
            }
        }
    }

    LaunchedEffect(incomingSingleUri, incomingBatchUris) {
        if (incomingSingleUri != null) {
            loadSingleUri(incomingSingleUri)
            onConsumedIncoming()
        } else if (incomingBatchUris.isNotEmpty()) {
            batchUris = incomingBatchUris
            activeTab = StudioTab.BATCH
            onConsumedIncoming()
            notify("Loaded ${incomingBatchUris.size} images for batch cleaning")
        }
    }

    val singlePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) loadSingleUri(uri)
    }

    val batchPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(30)
    ) { uris ->
        if (uris.isNotEmpty()) {
            batchUris = uris
            batchDoneCount = 0
            notify("Selected ${uris.size} images")
        }
    }

    val bgBrush = Brush.radialGradient(
        colors = listOf(Color(0xFF0E1B33), GlassColors.BgDeep),
        radius = 1200f
    )

    Scaffold(
        containerColor = Color.Transparent,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = Color(0xEE101C33),
                    contentColor = GlassColors.TextPrimary,
                    shape = RoundedCornerShape(14.dp)
                )
            }
        },
        topBar = {
            TopStudioHeader(
                hasImage = imageState != null,
                onReset = {
                    val cur = imageState ?: return@TopStudioHeader
                    scope.launch {
                        val restored = withContext(Dispatchers.IO) {
                            MetadataEngine.loadFromBytes(context, cur.originalBytes, cur.fileName, cur.previewUri)
                        }
                        imageState = restored
                        notify("Restored original unmodified file")
                    }
                },
                onPickNew = {
                    singlePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            )
        },
        bottomBar = {
            LiquidBottomDock(
                activeTab = activeTab,
                tagCount = imageState?.metaChunks?.size ?: 0,
                aiCount = imageState?.aiSignalCount ?: 0,
                onSelect = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    activeTab = it
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(bgBrush)
                .padding(innerPadding)
        ) {
            when (activeTab) {
                StudioTab.INSPECT -> InspectScreen(
                    state = imageState,
                    jpegQuality = jpegQuality,
                    onQualityChange = { jpegQuality = it },
                    onPickImage = {
                        singlePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onLoadDemo = {
                        scope.launch {
                            val demo = withContext(Dispatchers.IO) { MetadataEngine.createDemoAiPng(context) }
                            imageState = demo
                            notify("Loaded sample AI-tagged PNG")
                        }
                    },
                    onZoom = { showZoomDialog = true },
                    onOpenTags = { activeTab = StudioTab.TAGS },
                    onOpenAddTag = { showAddTagSheet = true },
                    onStripAiOnly = {
                        val cur = imageState ?: return@InspectScreen
                        val updated = if (cur.format == ImageFormatType.PNG) {
                            cur.copy(pngChunks = cur.pngChunks.filterNot { it.isMeta && it.isAiSignal() })
                        } else {
                            cur.copy(jpgSegments = cur.jpgSegments.filterNot { it.isMeta && it.isAiSignal() })
                        }
                        val removed = cur.metaChunks.size - updated.metaChunks.size
                        imageState = updated
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        notify("Stripped $removed AI / C2PA chunk${if (removed == 1) "" else "s"}")
                    },
                    onSaveEdited = {
                        val cur = imageState ?: return@InspectScreen
                        scope.launch {
                            val res = withContext(Dispatchers.IO) {
                                val bytes = MetadataEngine.buildEditedBytes(cur)
                                val ext = if (cur.format == ImageFormatType.PNG) "png" else "jpg"
                                val mime = if (cur.format == ImageFormatType.PNG) "image/png" else "image/jpeg"
                                val base = cur.fileName.substringBeforeLast('.')
                                MetadataEngine.saveToGallery(context, bytes, "${base}_edited.$ext", mime)
                            }
                            res.onSuccess {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                notify("Saved lossless file to Pictures/MetaStrip")
                            }.onFailure {
                                notify("Save failed: ${it.message}")
                            }
                        }
                    },
                    onExportCleanJpeg = { shareAfter ->
                        val cur = imageState ?: return@InspectScreen
                        scope.launch {
                            val cleanResult = withContext(Dispatchers.IO) {
                                runCatching {
                                    val cleanBytes = MetadataEngine.buildCleanJpegBytes(
                                        MetadataEngine.buildEditedBytes(cur),
                                        jpegQuality.toInt()
                                    )
                                    val base = cur.fileName.substringBeforeLast('.')
                                    if (shareAfter) {
                                        val shareUri = MetadataEngine.writeShareableFile(context, cleanBytes, "${base}_clean.jpg")
                                        shareUri to cleanBytes.size
                                    } else {
                                        val savedUri = MetadataEngine.saveToGallery(
                                            context, cleanBytes, "${base}_clean.jpg", "image/jpeg"
                                        ).getOrThrow()
                                        savedUri to cleanBytes.size
                                    }
                                }
                            }
                            cleanResult.onSuccess { (uri, size) ->
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                if (shareAfter) {
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "image/jpeg"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Share Clean Image"))
                                } else {
                                    notify("Saved 100% clean JPEG (${MetadataEngine.formatBytes(size)}) to Gallery")
                                }
                            }.onFailure {
                                notify("Export failed: ${it.message}")
                            }
                        }
                    }
                )

                StudioTab.TAGS -> TagsInspectorScreen(
                    state = imageState,
                    showDeleteAllConfirm = showDeleteAllConfirm,
                    onPickImage = {
                        singlePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onOpenAddTag = { showAddTagSheet = true },
                    onRequestDeleteAll = { showDeleteAllConfirm = true },
                    onDismissDeleteAll = { showDeleteAllConfirm = false },
                    onConfirmDeleteAll = {
                        val cur = imageState ?: return@TagsInspectorScreen
                        imageState = if (cur.format == ImageFormatType.PNG) {
                            cur.copy(pngChunks = cur.pngChunks.filterNot { it.isMeta })
                        } else {
                            cur.copy(jpgSegments = cur.jpgSegments.filterNot { it.isMeta })
                        }
                        showDeleteAllConfirm = false
                        notify("Deleted all metadata tags")
                    },
                    onDeleteChunk = { target ->
                        val cur = imageState ?: return@TagsInspectorScreen
                        imageState = if (cur.format == ImageFormatType.PNG) {
                            cur.copy(pngChunks = cur.pngChunks.filterNot { it.id == target.id })
                        } else {
                            cur.copy(jpgSegments = cur.jpgSegments.filterNot { it.id == target.id })
                        }
                        notify("Deleted ${target.type} chunk")
                    },
                    onUpdatePlainText = { target, newText ->
                        val cur = imageState ?: return@TagsInspectorScreen
                        val newBytes = if (target.type == "tEXt") {
                            val sep = newText.indexOf(':')
                            val k = if (sep > 0) newText.substring(0, sep).trim() else "Comment"
                            val v = if (sep > 0) newText.substring(sep + 1).trim() else newText
                            val kb = k.toByteArray()
                            val vb = v.toByteArray()
                            ByteArray(kb.size + 1 + vb.size).apply {
                                System.arraycopy(kb, 0, this, 0, kb.size)
                                this[kb.size] = 0
                                System.arraycopy(vb, 0, this, kb.size + 1, vb.size)
                            }
                        } else {
                            newText.toByteArray()
                        }
                        imageState = replaceChunkData(cur, target.id, newBytes)
                        notify("Updated ${target.type} text")
                    },
                    onReplaceInsideChunk = { target, findStr, repStr ->
                        val cur = imageState ?: return@TagsInspectorScreen
                        if (findStr.isBlank()) {
                            notify("Enter text to find first")
                            return@TagsInspectorScreen
                        }
                        val (patched, count) = MetadataEngine.replaceBytesAscii(
                            target.data, findStr, repStr, target.isLengthSensitive
                        )
                        if (count == 0) {
                            notify(""$findStr" not found in ${target.type}")
                        } else {
                            imageState = replaceChunkData(cur, target.id, patched)
                            notify("Replaced $count match${if (count == 1) "" else "es"} in ${target.type}")
                        }
                    },
                    onCopyText = { text ->
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("MetaStrip Tag", text))
                        notify("Copied tag content")
                    }
                )

                StudioTab.BATCH -> BatchCleanScreen(
                    uris = batchUris,
                    running = batchRunning,
                    doneCount = batchDoneCount,
                    jpegQuality = jpegQuality.toInt(),
                    onPickBatch = {
                        batchPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onClearBatch = {
                        batchUris = emptyList()
                        batchDoneCount = 0
                    },
                    onRunBatch = {
                        if (batchUris.isEmpty() || batchRunning) return@BatchCleanScreen
                        batchRunning = true
                        batchDoneCount = 0
                        scope.launch {
                            var ok = 0
                            for (uri in batchUris) {
                                val saved = withContext(Dispatchers.IO) {
                                    runCatching {
                                        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                                            ?: error("Read failed")
                                        val clean = MetadataEngine.buildCleanJpegBytes(bytes, jpegQuality.toInt())
                                        val base = MetadataEngine.resolveFileName(context, uri).substringBeforeLast('.')
                                        MetadataEngine.saveToGallery(context, clean, "${base}_clean.jpg", "image/jpeg").getOrThrow()
                                    }
                                }
                                if (saved.isSuccess) ok++
                                batchDoneCount = ok
                            }
                            batchRunning = false
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            notify("Cleaned & saved $ok / ${batchUris.size} images to Pictures/MetaStrip")
                        }
                    }
                )
            }
        }
    }

    // Add Custom Tag Bottom Sheet
    if (showAddTagSheet && imageState != null) {
        AddCustomTagSheet(
            onDismiss = { showAddTagSheet = false },
            onAdd = { k, v ->
                imageState = MetadataEngine.addCustomTag(imageState!!, k, v)
                showAddTagSheet = false
                notify("Added "$k: $v"")
            }
        )
    }

    // Zoom Lightbox Dialog
    if (showZoomDialog && imageState != null) {
        Dialog(
            onDismissRequest = { showZoomDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xE604060C))
                    .clickable { showZoomDialog = false }
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                AsyncImage(
                    model = imageState!!.previewUri,
                    contentDescription = "Zoomed preview",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                )
                FilledTonalButton(
                    onClick = { showZoomDialog = false },
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Close")
                }
            }
        }
    }
}

private fun replaceChunkData(state: LoadedImageState, chunkId: String, newBytes: ByteArray): LoadedImageState {
    return if (state.format == ImageFormatType.PNG) {
        state.copy(pngChunks = state.pngChunks.map { if (it.id == chunkId) it.copy(data = newBytes, edited = true) else it })
    } else {
        state.copy(jpgSegments = state.jpgSegments.map { if (it.id == chunkId) it.copy(data = newBytes, edited = true) else it })
    }
}

@Composable
private fun TopStudioHeader(
    hasImage: Boolean,
    onReset: () -> Unit,
    onPickNew: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xD905070D))
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.linearGradient(listOf(GlassColors.Cyan, GlassColors.Indigo))),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Shield, contentDescription = null, tint = Color(0xFF03101D), modifier = Modifier.size(21.dp))
            }
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("MetaStrip Studio", fontWeight = FontWeight.Bold, fontSize = 17.sp, color = GlassColors.TextPrimary)
                    Text(
                        "OFFLINE",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = GlassColors.Emerald,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(GlassColors.Emerald.copy(alpha = 0.16f))
                            .padding(horizontal = 7.dp, vertical = 2.dp)
                    )
                }
                Text("by hani mohd • PNG/JPEG & C2PA", fontSize = 11.sp, color = GlassColors.TextSecondary)
            }
        }
        if (hasImage) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconButton(
                    onClick = onReset,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(GlassColors.SurfaceGlass)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Reset", tint = GlassColors.TextPrimary, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = onPickNew,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(GlassColors.Cyan.copy(alpha = 0.2f))
                ) {
                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = "New Image", tint = GlassColors.Cyan, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun LiquidBottomDock(
    activeTab: StudioTab,
    tagCount: Int,
    aiCount: Int,
    onSelect: (StudioTab) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0xE60C1324))
                .border(1.dp, Brush.linearGradient(listOf(GlassColors.BorderTop, GlassColors.BorderBottom)), RoundedCornerShape(28.dp))
                .padding(6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            StudioTab.values().forEach { tab ->
                val selected = tab == activeTab
                val pillBg = if (selected) GlassColors.Cyan.copy(alpha = 0.2f) else Color.Transparent
                val tint = if (selected) GlassColors.Cyan else GlassColors.TextSecondary
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(22.dp))
                        .background(pillBg)
                        .clickable { onSelect(tab) }
                        .padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(tab.icon, contentDescription = tab.label, tint = tint, modifier = Modifier.size(19.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tab.label, color = tint, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                    if (tab == StudioTab.TAGS && tagCount > 0) {
                        Spacer(Modifier.width(5.dp))
                        Text(
                            "$tagCount",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (aiCount > 0) GlassColors.Rose else GlassColors.Cyan,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (aiCount > 0) GlassColors.Rose.copy(alpha = 0.2f) else GlassColors.Cyan.copy(alpha = 0.2f))
                                .padding(horizontal = 6.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InspectScreen(
    state: LoadedImageState?,
    jpegQuality: Float,
    onQualityChange: (Float) -> Unit,
    onPickImage: () -> Unit,
    onLoadDemo: () -> Unit,
    onZoom: () -> Unit,
    onOpenTags: () -> Unit,
    onOpenAddTag: () -> Unit,
    onStripAiOnly: () -> Unit,
    onSaveEdited: () -> Unit,
    onExportCleanJpeg: (Boolean) -> Unit
) {
    val scroll = rememberScrollState()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (state == null) {
            LiquidGlassCard(
                modifier = Modifier.fillMaxWidth(),
                accentBorder = GlassColors.Cyan,
                contentPadding = PaddingValues(24.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(GlassColors.Cyan.copy(alpha = 0.16f))
                            .border(1.dp, GlassColors.Cyan.copy(alpha = 0.4f), RoundedCornerShape(22.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.ImageSearch, contentDescription = null, tint = GlassColors.Cyan, modifier = Modifier.size(34.dp))
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("Inspect & Strip Hidden Tags", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = GlassColors.TextPrimary)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Pick a PNG or JPEG—or share directly from Gallery, ChatGPT, or Instagram into MetaStrip Studio.",
                        fontSize = 13.sp,
                        color = GlassColors.TextSecondary
                    )
                    Spacer(Modifier.height(20.dp))
                    Button(
                        onClick = onPickImage,
                        modifier = Modifier.fillMaxWidth().height(50.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.PhotoLibrary, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Pick Image from Gallery", fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onLoadDemo,
                        modifier = Modifier.fillMaxWidth().height(46.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = GlassColors.Cyan)
                        Spacer(Modifier.width(8.dp))
                        Text("Try Sample AI-Tagged PNG", color = GlassColors.TextPrimary)
                    }
                }
            }

            // Capabilities highlight cards
            FeatureTile(Icons.Rounded.Radar, "C2PA & AI Signal Radar", "Detects caBX, c2pa, JUMBF, EXIF, and ChatGPT/Gemini/Midjourney strings.")
            FeatureTile(Icons.Rounded.Memory, "Lossless Binary Engine", "Edits PNG chunks with real CRC32 checksums and length-safe C2PA patching.")
            FeatureTile(Icons.Rounded.Share, "Direct Gallery & Share", "Exports straight to Pictures/MetaStrip or shares cleanly to Instagram.")
        } else {
            // Preview + Telemetry Card
            LiquidGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(210.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color(0xFF070B14))
                            .clickable { onZoom() }
                    ) {
                        AsyncImage(
                            model = state.previewUri,
                            contentDescription = state.fileName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                        Text(
                            state.format.name,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = GlassColors.TextPrimary,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp)
                                .clip(CircleShape)
                                .background(Color(0xCC05070D))
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                        Text(
                            "Tap to zoom",
                            fontSize = 10.sp,
                            color = GlassColors.TextSecondary,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(10.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xB305070D))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(state.fileName, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(10.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        StatChip("RES", "${state.width}×${state.height}", Modifier.weight(1f))
                        StatChip("SIZE", MetadataEngine.formatBytes(state.estimatedByteSize()), Modifier.weight(1f))
                        StatChip("TAGS", "${state.metaChunks.size}", Modifier.weight(1f))
                    }

                    Spacer(Modifier.height(12.dp))
                    val aiCount = state.aiSignalCount
                    val shieldColor = when {
                        aiCount > 0 -> GlassColors.Rose
                        state.metaChunks.isEmpty() -> GlassColors.Emerald
                        else -> GlassColors.Cyan
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(shieldColor.copy(alpha = 0.14f))
                            .border(1.dp, shieldColor.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            if (aiCount > 0) Icons.Rounded.WarningAmber else Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = shieldColor
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                when {
                                    aiCount > 0 -> "$aiCount AI / C2PA Signal${if (aiCount > 1) "s" else ""} Found"
                                    state.metaChunks.isEmpty() -> "100% Metadata-Clean"
                                    else -> "No AI Signals • ${state.metaChunks.size} Standard Tag${if (state.metaChunks.size == 1) "" else "s"}"
                                },
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = shieldColor
                            )
                            Text(
                                if (aiCount > 0) "Strip AI chunks below or export a 100% clean JPEG."
                                else "Ready to save to Gallery or share.",
                                fontSize = 11.sp,
                                color = GlassColors.TextSecondary
                            )
                        }
                    }
                }
            }

            // Quick Actions Card
            LiquidGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (state.aiSignalCount > 0) {
                        Button(
                            onClick = onStripAiOnly,
                            colors = ButtonDefaults.buttonColors(containerColor = GlassColors.Amber, contentColor = Color(0xFF1F1200)),
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.GppBad, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Strip AI / C2PA Signals Only", fontWeight = FontWeight.Bold)
                        }
                    }

                    Button(
                        onClick = onSaveEdited,
                        modifier = Modifier.fillMaxWidth().height(48.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Save Edited File (Lossless)", fontWeight = FontWeight.Bold)
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { onExportCleanJpeg(false) },
                            colors = ButtonDefaults.buttonColors(containerColor = GlassColors.Emerald, contentColor = Color(0xFF021C11)),
                            modifier = Modifier.weight(1f).height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Clean JPEG", fontWeight = FontWeight.Bold)
                        }
                        FilledTonalButton(
                            onClick = { onExportCleanJpeg(true) },
                            modifier = Modifier.height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share Clean", modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share")
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Clean JPEG Quality", fontSize = 12.sp, color = GlassColors.TextSecondary)
                        Spacer(Modifier.width(10.dp))
                        Slider(
                            value = jpegQuality,
                            onValueChange = onQualityChange,
                            valueRange = 70f..100f,
                            modifier = Modifier.weight(1f)
                        )
                        Text("${jpegQuality.toInt()}%", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onOpenTags, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                            Text("Inspect ${state.metaChunks.size} Tags")
                        }
                        OutlinedButton(onClick = onOpenAddTag, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp)) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add Tag")
                        }
                    }
                }
            }

            // Parsed EXIF Summary (via AndroidX ExifInterface)
            if (state.exifSummary.isNotEmpty()) {
                LiquidGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("EXIF Snapshot", fontWeight = FontWeight.Bold, fontSize = 14.sp, color = GlassColors.Cyan)
                        state.exifSummary.forEach { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(item.label, fontSize = 12.sp, color = GlassColors.TextSecondary)
                                Text(item.value, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun FeatureTile(icon: ImageVector, title: String, subtitle: String) {
    LiquidGlassCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp, contentPadding = PaddingValues(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, contentDescription = null, tint = GlassColors.Cyan, modifier = Modifier.size(22.dp))
            Column {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = GlassColors.TextPrimary)
                Text(subtitle, fontSize = 12.sp, color = GlassColors.TextSecondary)
            }
        }
    }
}

@Composable
private fun StatChip(label: String, value: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x80060913))
            .border(1.dp, GlassColors.BorderBottom, RoundedCornerShape(12.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(label, fontSize = 10.sp, color = GlassColors.TextDim, fontWeight = FontWeight.Bold)
        Text(value, fontSize = 12.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun TagsInspectorScreen(
    state: LoadedImageState?,
    showDeleteAllConfirm: Boolean,
    onPickImage: () -> Unit,
    onOpenAddTag: () -> Unit,
    onRequestDeleteAll: () -> Unit,
    onDismissDeleteAll: () -> Unit,
    onConfirmDeleteAll: () -> Unit,
    onDeleteChunk: (MetaChunk) -> Unit,
    onUpdatePlainText: (MetaChunk, String) -> Unit,
    onReplaceInsideChunk: (MetaChunk, String, String) -> Unit,
    onCopyText: (String) -> Unit
) {
    if (state == null) {
        Box(modifier = Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
            LiquidGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Text("No image loaded", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(Modifier.height(6.dp))
                    Text("Pick a PNG or JPEG first to inspect its binary chunks.", fontSize = 13.sp, color = GlassColors.TextSecondary)
                    Spacer(Modifier.height(14.dp))
                    Button(onClick = onPickImage, shape = RoundedCornerShape(12.dp)) { Text("Choose Image") }
                }
            }
        }
        return
    }

    var search by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(TagFilter.ALL) }

    val metas = state.metaChunks
    val filtered = remember(metas, search, filter) {
        val q = search.trim().lowercase()
        metas.filter { m ->
            val passFilter = when (filter) {
                TagFilter.ALL -> true
                TagFilter.AI -> m.isAiSignal()
                TagFilter.TEXT -> m.isPlainText
                TagFilter.BINARY -> !m.isPlainText
            }
            val passSearch = q.isEmpty() || m.type.lowercase().contains(q) || m.readableText().lowercase().contains(q)
            passFilter && passSearch
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 10.dp, bottom = 20.dp)
    ) {
        item {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("Search chunks or text...", fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                )
                FilledTonalIconButton(onClick = onOpenAddTag, modifier = Modifier.size(50.dp)) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add Tag")
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TagFilter.values().forEach { f ->
                    FilterChip(
                        selected = filter == f,
                        onClick = { filter = f },
                        label = { Text(f.label, fontSize = 12.sp) }
                    )
                }
                if (metas.isNotEmpty()) {
                    AssistChip(
                        onClick = onRequestDeleteAll,
                        label = { Text("Delete All", color = GlassColors.Rose, fontSize = 12.sp) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteSweep, contentDescription = null, tint = GlassColors.Rose, modifier = Modifier.size(16.dp)) }
                    )
                }
            }
        }

        item {
            AnimatedVisibility(visible = showDeleteAllConfirm, enter = fadeIn(), exit = fadeOut()) {
                LiquidGlassCard(accentBorder = GlassColors.Rose, cornerRadius = 14.dp) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Remove all ${metas.size} tags?", color = GlassColors.Rose, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = onDismissDeleteAll) { Text("Cancel") }
                            Button(
                                onClick = onConfirmDeleteAll,
                                colors = ButtonDefaults.buttonColors(containerColor = GlassColors.Rose)
                            ) { Text("Delete", color = Color.White) }
                        }
                    }
                }
            }
        }

        if (filtered.isEmpty()) {
            item {
                LiquidGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(
                            if (metas.isEmpty()) "Zero metadata chunks remain" else "No chunks match this filter",
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (metas.isEmpty()) "Your file is clean. Tap + to add a custom Author/Copyright tag." else "Try switching back to All.",
                            fontSize = 12.sp,
                            color = GlassColors.TextSecondary
                        )
                    }
                }
            }
        } else {
            items(filtered, key = { it.id }) { chunk ->
                TagChunkCard(
                    chunk = chunk,
                    onDelete = { onDeleteChunk(chunk) },
                    onCopy = { onCopyText(chunk.readableText()) },
                    onUpdatePlain = { onUpdatePlainText(chunk, it) },
                    onReplace = { f, r -> onReplaceInsideChunk(chunk, f, r) }
                )
            }
        }
    }
}

@Composable
private fun TagChunkCard(
    chunk: MetaChunk,
    onDelete: () -> Unit,
    onCopy: () -> Unit,
    onUpdatePlain: (String) -> Unit,
    onReplace: (String, String) -> Unit
) {
    val isAi = chunk.isAiSignal()
    var hexMode by remember(chunk.id) { mutableStateOf(false) }
    var plainDraft by remember(chunk.id, chunk.data) {
        mutableStateOf(String(chunk.data, Charsets.ISO_8859_1).replace("\u0000", ": "))
    }
    val detectedTerms = remember(chunk.id, chunk.data) { chunk.detectedAiTerms() }
    var findText by remember(chunk.id) { mutableStateOf(detectedTerms.firstOrNull() ?: "") }
    var replaceText by remember(chunk.id) { mutableStateOf("") }

    LiquidGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentBorder = if (isAi) GlassColors.Rose else null,
        cornerRadius = 18.dp
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        chunk.type,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = if (chunk.isPlainText) GlassColors.Cyan else GlassColors.TextPrimary,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(GlassColors.SurfaceGlassStrong)
                            .padding(horizontal = 9.dp, vertical = 3.dp)
                    )
                    Text(MetadataEngine.formatBytes(chunk.data.size), fontSize = 11.sp, color = GlassColors.TextSecondary, fontFamily = FontFamily.Monospace)
                    if (isAi) {
                        Text(
                            "AI / C2PA",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = GlassColors.Rose,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(GlassColors.Rose.copy(alpha = 0.2f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                    if (chunk.edited) {
                        Text(
                            "EDITED",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = GlassColors.Emerald,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(GlassColors.Emerald.copy(alpha = 0.2f))
                                .padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                Row {
                    IconButton(onClick = onCopy, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy", tint = GlassColors.TextSecondary, modifier = Modifier.size(16.dp))
                    }
                    IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete", tint = GlassColors.Rose, modifier = Modifier.size(18.dp))
                    }
                }
            }

            if (chunk.isPlainText) {
                OutlinedTextField(
                    value = plainDraft,
                    onValueChange = { plainDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = LocalTextStyle.current.copy(fontFamily = FontFamily.Monospace, fontSize = 12.sp),
                    minLines = 2,
                    shape = RoundedCornerShape(12.dp)
                )
                Button(
                    onClick = { onUpdatePlain(plainDraft) },
                    modifier = Modifier.align(Alignment.End),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Update Tag Text", fontSize = 12.sp)
                }
            } else {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (chunk.isLengthSensitive) "Length-safe C2PA binary patch" else "Binary payload",
                        fontSize = 11.sp,
                        color = GlassColors.TextDim
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(selected = !hexMode, onClick = { hexMode = false }, label = { Text("ASCII", fontSize = 11.sp) })
                        FilterChip(selected = hexMode, onClick = { hexMode = true }, label = { Text("HEX", fontSize = 11.sp) })
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 68.dp, max = 150.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Color(0x9905070D))
                        .border(1.dp, GlassColors.BorderBottom, RoundedCornerShape(12.dp))
                        .verticalScroll(rememberScrollState())
                        .padding(10.dp)
                ) {
                    Text(
                        text = if (hexMode) chunk.hexPreview() else chunk.readableText().ifBlank { "(binary data)" },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = GlassColors.TextSecondary
                    )
                }

                if (detectedTerms.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        detectedTerms.take(5).forEach { term ->
                            AssistChip(
                                onClick = { findText = term },
                                label = { Text(term, fontSize = 11.sp, color = GlassColors.Rose) }
                            )
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = findText,
                        onValueChange = { findText = it },
                        label = { Text("Find", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    OutlinedTextField(
                        value = replaceText,
                        onValueChange = { replaceText = it },
                        label = { Text("Replace", fontSize = 11.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )
                }

                Button(
                    onClick = { onReplace(findText, replaceText) },
                    modifier = Modifier.align(Alignment.End),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text("Find & Replace", fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun BatchCleanScreen(
    uris: List<Uri>,
    running: Boolean,
    doneCount: Int,
    jpegQuality: Int,
    onPickBatch: () -> Unit,
    onClearBatch: () -> Unit,
    onRunBatch: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        LiquidGlassCard(modifier = Modifier.fillMaxWidth(), accentBorder = GlassColors.Emerald) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.AutoFixHigh, contentDescription = null, tint = GlassColors.Emerald)
                    Column {
                        Text("Batch Metadata Stripper", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text("Strip AI, EXIF & GPS from up to 30 photos in 1 tap.", fontSize = 12.sp, color = GlassColors.TextSecondary)
                    }
                }

                Button(
                    onClick = onPickBatch,
                    enabled = !running,
                    modifier = Modifier.fillMaxWidth().height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (uris.isEmpty()) "Select Multiple Photos" else "Change Selection (${uris.size})", fontWeight = FontWeight.Bold)
                }

                if (uris.isNotEmpty()) {
                    Text("Selected ${uris.size} images • Clean JPEG quality: $jpegQuality%", fontSize = 12.sp, color = GlassColors.TextSecondary)
                    if (running || doneCount > 0) {
                        LinearProgressIndicator(
                            progress = { if (uris.isEmpty()) 0f else doneCount.toFloat() / uris.size.toFloat() },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(CircleShape),
                            color = GlassColors.Emerald
                        )
                        Text("Processed $doneCount / ${uris.size}", fontSize = 12.sp, fontFamily = FontFamily.Monospace, color = GlassColors.Emerald)
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onRunBatch,
                            enabled = !running,
                            colors = ButtonDefaults.buttonColors(containerColor = GlassColors.Emerald, contentColor = Color(0xFF021C11)),
                            modifier = Modifier.weight(1f).height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(if (running) "Cleaning..." else "Clean All & Save", fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onClearBatch,
                            enabled = !running,
                            modifier = Modifier.height(48.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text("Clear")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddCustomTagSheet(
    onDismiss: () -> Unit,
    onAdd: (String, String) -> Unit
) {
    val presets = listOf("Author", "Software", "Copyright", "Creator", "Description")
    var key by remember { mutableStateOf("Author") }
    var value by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = Color(0xFF0D1426)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Add Custom Metadata Tag", fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                presets.forEach { p ->
                    FilterChip(selected = key == p, onClick = { key = p }, label = { Text(p) })
                }
            }
            OutlinedTextField(
                value = key,
                onValueChange = { key = it },
                label = { Text("Tag Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text("Tag Value (e.g. hani mohd)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            )
            Button(
                onClick = { if (value.isNotBlank()) onAdd(key, value) },
                enabled = value.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                Text("Add Tag to Image", fontWeight = FontWeight.Bold)
            }
        }
    }
}
