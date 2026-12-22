package tech.opena.giflens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs
import kotlin.math.ceil

data class GiphyCandidateMatch(
    val id: String,
    val title: String,
    val username: String,
    val searchPhrase: String,
    val url: String,
    val thumbnail: Bitmap?,
    val isExactMatch: Boolean = false
)

data class GifMatchResult(
    val title: String,
    val explanation: String,
    val searchTerms: List<String>,
    val giphyMatches: List<String> = emptyList(),
    val visualMatches: List<GiphyCandidateMatch> = emptyList(),
    val isVisuallyVerified: Boolean = false
)

private data class RawGiphyCandidate(
    val id: String,
    val title: String,
    val username: String,
    val slug: String,
    val url: String,
    val thumbUrl: String,
    val sourceQuery: String
)

private data class ScoredGiphyCandidate(
    val raw: RawGiphyCandidate,
    val bitmap: Bitmap,
    val colorDistance: Float
)

private data class VisualVerificationResult(
    val bestIndices: List<Int>,
    val exactMatch: Boolean,
    val verifiedTitle: String,
    val verifiedExplanation: String
)

object GifFinderEngine {

    private val MODEL_CHAIN = listOf(
        "gemini-3.5-flash-lite",
        "gemini-helium",
        "gemini-3.8-flash",
        "gemini-2.5-flash-lite"
    )

    suspend fun identifyGif(
        bitmap: Bitmap,
        geminiApiKey: String,
        giphyApiKey: String,
        onStage: (String) -> Unit = {}
    ): GifMatchResult = identifyGifFrames(
        frames = listOf(bitmap),
        geminiApiKey = geminiApiKey,
        giphyApiKey = giphyApiKey,
        onStage = onStage
    )

    suspend fun identifyGifFrames(
        frames: List<Bitmap>,
        geminiApiKey: String,
        giphyApiKey: String,
        onStage: (String) -> Unit = {}
    ): GifMatchResult = withContext(Dispatchers.IO) {
        if (geminiApiKey.isBlank()) {
            error("Service temporarily unavailable. Try Share to Google Lens below.")
        }
        if (frames.isEmpty()) {
            error("No GIF frames captured.")
        }

        val totalFrames = frames.size
        val useContactSheet = totalFrames >= 6

        withContext(Dispatchers.Main) {
            onStage(
                if (totalFrames > 1) "Reading $totalFrames-frame motion..."
                else "Analyzing GIF frame..."
            )
        }

        // Build contact sheet once and keep it alive for Stage 3 visual verification
        val contactSheet: Bitmap? = if (useContactSheet) buildContactSheet(frames) else null

        try {
            // =================================================================
            // STAGE 1: Analyze motion + generate diverse high-recall GIPHY queries
            // =================================================================
            val stage1Prompt = if (useContactSheet) {
                "You are an expert at identifying animated Instagram and GIPHY comment GIFs and viral memes. " +
                    "You are given: (1) a numbered chronological contact sheet showing ALL $totalFrames consecutive frames (~8 FPS) of ONE looping animated GIF in exact order from frame 1 to frame $totalFrames, and (2) 6 high-resolution keyframes sampled across the motion. " +
                    "Carefully trace the EXACT motion, limb/paw/hand trajectory, and facial expression change across frames 1 through $totalFrames. " +
                    "Distinguish similar actions accurately (e.g. rapid alternating punches/jabs = boxing/fighting, NOT dancing; side-to-side sway = dancing; bursting into laughter = laughing). " +
                    "Return ONLY valid JSON (no markdown fences) with keys: " +
                    "\"title\" (the single canonical, most recognizable name of this exact animated GIF or viral meme), " +
                    "\"explanation\" (1 short sentence describing the exact motion/action seen across the frames and what meme, animal, character, or clip it is), " +
                    "and \"search_terms\" (JSON array of 5 DIVERSE, lowercase, 2-4 word GIPHY search phrases ranked best-first using different synonyms/angles so GIPHY search is guaranteed to return this exact GIF)."
            } else if (totalFrames > 1) {
                "You are an expert at identifying animated Instagram and GIPHY comment GIFs and viral memes. " +
                    "You are given $totalFrames chronological frames from the SAME looping animated GIF. " +
                    "Analyze the FULL motion and expression change across all frames together — never guess from one static pose. " +
                    "Return ONLY valid JSON (no markdown fences) with keys: " +
                    "\"title\", \"explanation\", and \"search_terms\" (JSON array of 5 diverse, lowercase, 2-4 word GIPHY search phrases ranked best-first)."
            } else {
                "You are an expert at identifying Instagram and GIPHY comment GIFs and memes. " +
                    "Look at this cropped frame of a GIF from an Instagram comment. " +
                    "Return ONLY valid JSON (no markdown fences) with keys: " +
                    "\"title\" (short recognizable name of the GIF/meme/scene), " +
                    "\"explanation\" (1 short sentence explaining what meme, character, or movie it is from), " +
                    "and \"search_terms\" (JSON array of 5 diverse, lowercase, 2-4 word GIPHY search phrases ranked best-first)."
            }

            val stage1Parts = JSONArray().put(JSONObject().put("text", stage1Prompt))
            if (useContactSheet && contactSheet != null) {
                stage1Parts.put(
                    JSONObject().put(
                        "text",
                        "Full $totalFrames-frame chronological motion grid (numbered 1 to $totalFrames):"
                    )
                )
                stage1Parts.put(makeImagePart(contactSheet, quality = 84))

                val keyCount = 6
                val indices = List(keyCount) { i ->
                    ((i.toFloat() / (keyCount - 1)) * (totalFrames - 1)).toInt().coerceIn(0, totalFrames - 1)
                }.distinct()
                indices.forEach { idx ->
                    val scaled = scaleDown(frames[idx], 448)
                    stage1Parts.put(JSONObject().put("text", "Keyframe #${idx + 1} of $totalFrames:"))
                    stage1Parts.put(makeImagePart(scaled, quality = 80))
                    if (scaled !== frames[idx]) scaled.recycle()
                }
            } else {
                val maxDim = if (totalFrames > 1) 512 else 768
                frames.forEachIndexed { idx, bmp ->
                    val scaled = scaleDown(bmp, maxDim)
                    if (totalFrames > 1) {
                        stage1Parts.put(JSONObject().put("text", "Frame ${idx + 1} of $totalFrames:"))
                    }
                    stage1Parts.put(makeImagePart(scaled, quality = 82))
                    if (scaled !== bmp) scaled.recycle()
                }
            }

            val stage1Json = callGeminiJson(stage1Parts, geminiApiKey, temperature = 0.1)
            var finalTitle = stage1Json.optString("title", "Identified GIF").trim().ifBlank { "Identified GIF" }
            var finalExplanation = stage1Json.optString("explanation", "").trim()
            val termsArr = stage1Json.optJSONArray("search_terms") ?: JSONArray()
            val aiTerms = List(termsArr.length()) { i -> termsArr.optString(i).trim() }
                .filter { it.isNotBlank() }
                .distinct()

            if (giphyApiKey.isBlank() || aiTerms.isEmpty()) {
                return@withContext GifMatchResult(
                    title = finalTitle,
                    explanation = finalExplanation,
                    searchTerms = aiTerms
                )
            }

            // =================================================================
            // STAGE 2: Parallel Real GIPHY Fetch + On-Device Color Pre-Filter
            // =================================================================
            withContext(Dispatchers.Main) {
                onStage("Searching GIPHY database...")
            }

            val rawCandidates = fetchGiphyCandidatesParallel(
                queries = aiTerms.take(4),
                apiKey = giphyApiKey
            )

            if (rawCandidates.isEmpty()) {
                return@withContext GifMatchResult(
                    title = finalTitle,
                    explanation = finalExplanation,
                    searchTerms = aiTerms
                )
            }

            // Compute fast 8x8 color signature of the user's middle captured frame
            val refFrame = frames[frames.size / 2]
            val refSig = computeColorSignature(refFrame)

            // Download candidate thumbnails in parallel & rank by visual color distance
            val downloaded = downloadAndScoreCandidatesParallel(
                candidates = rawCandidates.take(24),
                refSignature = refSig
            )

            if (downloaded.isEmpty()) {
                val fallbackTitles = rawCandidates.mapNotNull { cleanGiphyTitle(it.title).ifBlank { null } }
                    .distinct().take(4)
                return@withContext GifMatchResult(
                    title = finalTitle,
                    explanation = finalExplanation,
                    searchTerms = aiTerms,
                    giphyMatches = fallbackTitles
                )
            }

            // Keep top 16 closest candidates for the 4x4 Visual Verification Board
            val boardCandidates = downloaded.take(16)
            // Recycle any extra bitmaps beyond top 16
            downloaded.drop(16).forEach { it.bitmap.recycle() }

            // =================================================================
            // STAGE 3: Visual Verification Against Real GIPHY Candidate Board
            // =================================================================
            withContext(Dispatchers.Main) {
                onStage("Visually matching real GIFs...")
            }

            val candidateBoard = buildGiphyCandidateBoard(boardCandidates)
            val verification = try {
                verifyAgainstCandidateBoard(
                    refContactSheet = contactSheet,
                    refKeyframe = refFrame,
                    candidateBoard = candidateBoard,
                    candidateCount = boardCandidates.size,
                    geminiApiKey = geminiApiKey
                )
            } catch (_: Throwable) {
                null
            } finally {
                candidateBoard.recycle()
            }

            // =================================================================
            // STAGE 4: Build Verified GIPHY Matches & Real Instagram Search Tags
            // =================================================================
            val selectedIndices = verification?.bestIndices
                ?.filter { it in 1..boardCandidates.size }
                ?.distinct()
                ?.take(4)
                .orEmpty()

            val isVisuallyVerified = selectedIndices.isNotEmpty()
            val winnerCandidates = if (isVisuallyVerified) {
                selectedIndices.map { boardCandidates[it - 1] }
            } else {
                boardCandidates.take(4)
            }

            // Recycle bitmaps we are NOT returning to the UI
            val keptIds = winnerCandidates.map { it.raw.id }.toSet()
            boardCandidates.forEach { cand ->
                if (cand.raw.id !in keptIds) {
                    cand.bitmap.recycle()
                }
            }

            val visualMatches = winnerCandidates.mapIndexed { idx, scored ->
                val phrase = buildBestInstagramSearchPhrase(scored.raw)
                GiphyCandidateMatch(
                    id = scored.raw.id,
                    title = cleanGiphyTitle(scored.raw.title).ifBlank { phrase },
                    username = scored.raw.username,
                    searchPhrase = phrase,
                    url = scored.raw.url,
                    thumbnail = scored.bitmap,
                    isExactMatch = isVisuallyVerified && idx == 0 && (verification?.exactMatch == true)
                )
            }

            // Upgrade title & explanation if visual verification found a better exact match
            if (isVisuallyVerified && verification != null) {
                if (verification.verifiedTitle.isNotBlank()) {
                    finalTitle = verification.verifiedTitle
                } else if (visualMatches.firstOrNull()?.title?.isNotBlank() == true) {
                    finalTitle = visualMatches.first().title
                }
                if (verification.verifiedExplanation.isNotBlank()) {
                    finalExplanation = verification.verifiedExplanation
                }
            }

            // Merge real GIPHY search tags first, then creator-boosted tags, then AI fallback tags
            val mergedTerms = LinkedHashSet<String>()
            if (isVisuallyVerified) {
                visualMatches.forEach { m ->
                    if (m.searchPhrase.isNotBlank()) mergedTerms.add(m.searchPhrase.lowercase())
                }
                // Add creator-boosted tag for top #1 match if creator username exists
                val topMatch = visualMatches.firstOrNull()
                if (topMatch != null && topMatch.username.isNotBlank()) {
                    val shortWords = topMatch.searchPhrase
                        .split(" ")
                        .filter { it.length > 2 && !it.equals(topMatch.username, ignoreCase = true) }
                        .take(2)
                        .joinToString(" ")
                    if (shortWords.isNotBlank()) {
                        mergedTerms.add("${topMatch.username.lowercase()} $shortWords")
                    }
                }
            }
            aiTerms.forEach { mergedTerms.add(it.lowercase()) }

            val giphyTitles = visualMatches.map { it.title }.filter { it.isNotBlank() }.distinct()

            GifMatchResult(
                title = finalTitle,
                explanation = finalExplanation,
                searchTerms = mergedTerms.take(6),
                giphyMatches = giphyTitles,
                visualMatches = visualMatches,
                isVisuallyVerified = isVisuallyVerified
            )
        } finally {
            contactSheet?.recycle()
        }
    }

    private suspend fun fetchGiphyCandidatesParallel(
        queries: List<String>,
        apiKey: String
    ): List<RawGiphyCandidate> = coroutineScope {
        val jobs = queries.map { q ->
            async(Dispatchers.IO) {
                runCatching { queryGiphyCandidates(q, apiKey, limit = 8) }
                    .getOrDefault(emptyList())
            }
        }
        val seenIds = HashSet<String>()
        val result = ArrayList<RawGiphyCandidate>()
        jobs.awaitAll().flatten().forEach { cand ->
            if (cand.id.isNotBlank() && cand.thumbUrl.isNotBlank() && seenIds.add(cand.id)) {
                result.add(cand)
            }
        }
        result
    }

    private fun queryGiphyCandidates(
        query: String,
        apiKey: String,
        limit: Int
    ): List<RawGiphyCandidate> {
        val q = URLEncoder.encode(query, "UTF-8")
        val url = URL("https://api.giphy.com/v1/gifs/search?api_key=$apiKey&q=$q&limit=$limit&rating=pg-13")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6500
            readTimeout = 6500
        }
        if (conn.responseCode !in 200..299) return emptyList()
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val data = JSONObject(body).optJSONArray("data") ?: return emptyList()

        return List(data.length()) { i ->
            val obj = data.optJSONObject(i) ?: return@List null
            val id = obj.optString("id").trim()
            val title = obj.optString("title").trim()
            val username = obj.optString("username").trim()
            val slug = obj.optString("slug").trim()
            val pageUrl = obj.optString("url").trim()
            val images = obj.optJSONObject("images")
            val thumbUrl = images?.optJSONObject("fixed_width_small_still")?.optString("url").orEmpty()
                .ifBlank { images?.optJSONObject("fixed_width_still")?.optString("url").orEmpty() }
                .ifBlank { images?.optJSONObject("downsized_still")?.optString("url").orEmpty() }
                .ifBlank { images?.optJSONObject("original_still")?.optString("url").orEmpty() }

            if (id.isBlank() || thumbUrl.isBlank()) null
            else RawGiphyCandidate(
                id = id,
                title = title,
                username = username,
                slug = slug,
                url = pageUrl,
                thumbUrl = thumbUrl,
                sourceQuery = query
            )
        }.filterNotNull()
    }

    private suspend fun downloadAndScoreCandidatesParallel(
        candidates: List<RawGiphyCandidate>,
        refSignature: IntArray
    ): List<ScoredGiphyCandidate> = coroutineScope {
        val jobs = candidates.map { cand ->
            async(Dispatchers.IO) {
                val bmp = downloadBitmap(cand.thumbUrl) ?: return@async null
                val sig = computeColorSignature(bmp)
                val dist = signatureDistance(refSignature, sig)
                ScoredGiphyCandidate(cand, bmp, dist)
            }
        }
        jobs.awaitAll()
            .filterNotNull()
            .sortedBy { it.colorDistance }
    }

    private fun downloadBitmap(urlStr: String): Bitmap? = runCatching {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 5000
            instanceFollowRedirects = true
        }
        if (conn.responseCode !in 200..299) return null
        val bytes = conn.inputStream.use { it.readBytes() }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }.getOrNull()

    /**
     * Fast 8x8 RGB spatial color signature for on-device visual pre-filtering.
     */
    private fun computeColorSignature(bmp: Bitmap): IntArray {
        val tiny = Bitmap.createScaledBitmap(bmp, 8, 8, true)
        val pixels = IntArray(64)
        tiny.getPixels(pixels, 0, 8, 0, 0, 8, 8)
        if (tiny !== bmp) tiny.recycle()
        return pixels
    }

    private fun signatureDistance(a: IntArray, b: IntArray): Float {
        var total = 0L
        val len = minOf(a.size, b.size)
        for (i in 0 until len) {
            val pa = a[i]
            val pb = b[i]
            total += abs(Color.red(pa) - Color.red(pb)) +
                abs(Color.green(pa) - Color.green(pb)) +
                abs(Color.blue(pa) - Color.blue(pb))
        }
        return total.toFloat() / len.coerceAtLeast(1)
    }

    private fun buildGiphyCandidateBoard(candidates: List<ScoredGiphyCandidate>): Bitmap {
        val cols = 4
        val rows = ceil(candidates.size.toDouble() / cols).toInt().coerceAtLeast(1)
        val cellW = 192
        val cellH = 192
        val pad = 6

        val totalW = cols * cellW + (cols + 1) * pad
        val totalH = rows * cellH + (rows + 1) * pad
        val board = Bitmap.createBitmap(totalW, totalH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(board)
        canvas.drawColor(Color.BLACK)

        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(220, 0, 0, 0)
            style = Paint.Style.FILL
        }
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0, 255, 153)
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(0, 255, 153)
            textSize = 24f
            isFakeBoldText = true
        }

        candidates.forEachIndexed { idx, scored ->
            val r = idx / cols
            val c = idx % cols
            val left = pad + c * (cellW + pad)
            val top = pad + r * (cellH + pad)
            val dst = Rect(left, top, left + cellW, top + cellH)
            canvas.drawBitmap(scored.bitmap, null, dst, null)
            val badgeW = if (idx + 1 >= 10) 54f else 42f
            canvas.drawRect(left.toFloat(), top.toFloat(), left + badgeW, top + 34f, badgePaint)
            canvas.drawRect(left.toFloat(), top.toFloat(), left + badgeW, top + 34f, borderPaint)
            canvas.drawText("#${idx + 1}", left + 7f, top + 26f, textPaint)
        }
        return board
    }

    private fun verifyAgainstCandidateBoard(
        refContactSheet: Bitmap?,
        refKeyframe: Bitmap,
        candidateBoard: Bitmap,
        candidateCount: Int,
        geminiApiKey: String
    ): VisualVerificationResult {
        val prompt = "You are a visual GIF verification engine. " +
            "Image 1 is the user's captured GIF (contact sheet or frame). " +
            "The last image is a numbered grid of $candidateCount REAL GIPHY candidate GIFs labeled #1 through #$candidateCount. " +
            "Visually compare the subject (exact person, animal, or character), background, lighting, colors, and action. " +
            "Find which numbered GIPHY candidate(s) are the EXACT SAME GIF or closest visual match. " +
            "Return ONLY valid JSON (no markdown fences) with keys: " +
            "\"best_indices\" (JSON array of up to 4 integers from 1 to $candidateCount ranked best visual match first; empty array [] if none match), " +
            "\"exact_match\" (boolean: true if the first candidate in best_indices is clearly the EXACT same GIF as the user's capture), " +
            "\"verified_title\" (short recognizable name of the matched GIF, or empty string if unsure), " +
            "\"verified_explanation\" (1 short sentence explaining the exact GIF/meme, or empty string if unsure)."

        val parts = JSONArray().put(JSONObject().put("text", prompt))
        if (refContactSheet != null) {
            parts.put(JSONObject().put("text", "User's captured GIF motion grid:"))
            parts.put(makeImagePart(refContactSheet, quality = 78))
        }
        val scaledRef = scaleDown(refKeyframe, 384)
        parts.put(JSONObject().put("text", "User's captured GIF close-up frame:"))
        parts.put(makeImagePart(scaledRef, quality = 80))
        if (scaledRef !== refKeyframe) scaledRef.recycle()

        parts.put(JSONObject().put("text", "Real GIPHY Candidate Board (#1 to #$candidateCount):"))
        parts.put(makeImagePart(candidateBoard, quality = 82))

        val parsed = callGeminiJson(parts, geminiApiKey, temperature = 0.05)
        val arr = parsed.optJSONArray("best_indices") ?: JSONArray()
        val indices = List(arr.length()) { i -> arr.optInt(i, -1) }.filter { it in 1..candidateCount }
        return VisualVerificationResult(
            bestIndices = indices,
            exactMatch = parsed.optBoolean("exact_match", false),
            verifiedTitle = parsed.optString("verified_title", "").trim(),
            verifiedExplanation = parsed.optString("verified_explanation", "").trim()
        )
    }

    private fun buildBestInstagramSearchPhrase(raw: RawGiphyCandidate): String {
        val cleaned = cleanGiphyTitle(raw.title)
        if (cleaned.length in 3..38) {
            return cleaned.lowercase()
        }
        // Fallback to cleaned slug words (strip trailing GIPHY hash ID)
        val slugParts = raw.slug.split("-").dropLast(1).filter {
            it.length > 1 && it.lowercase() !in setOf("gif", "gifs", "by", "the", "a")
        }
        val slugPhrase = slugParts.take(4).joinToString(" ").trim()
        if (slugPhrase.isNotBlank()) return slugPhrase.lowercase()
        return raw.sourceQuery.lowercase()
    }

    private fun cleanGiphyTitle(rawTitle: String): String {
        var s = rawTitle.trim()
        // Strip trailing "GIF by <creator>" or "GIF"
        s = s.replace(Regex("\\s+GIF\\s+by\\s+.*$", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("\\s+Sticker\\s+by\\s+.*$", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("\\s+GIF$", RegexOption.IGNORE_CASE), "")
        s = s.replace(Regex("[^A-Za-z0-9\\s'@-]"), " ")
        s = s.replace(Regex("\\s+"), " ").trim()
        return s
    }

    private fun callGeminiJson(
        partsArray: JSONArray,
        geminiApiKey: String,
        temperature: Double
    ): JSONObject {
        val payload = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(JSONObject().put("parts", partsArray))
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("responseMimeType", "application/json")
                    .put("temperature", temperature)
            )
        }.toString().toByteArray(Charsets.UTF_8)

        var lastCode = 0
        var rawBody = ""
        for (modelId in MODEL_CHAIN) {
            val endpoint = URL(
                "https://generativelanguage.googleapis.com/v1beta/models/$modelId:generateContent"
            )
            val conn = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 15000
                readTimeout = 30000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", geminiApiKey)
            }
            conn.outputStream.use { it.write(payload) }
            lastCode = conn.responseCode
            rawBody = (if (lastCode in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (lastCode in 200..299) break
            if (lastCode != 404) break
        }

        if (lastCode !in 200..299) {
            if (lastCode == 429) {
                error("Rate limit reached. Wait a moment or tap Share to Google Lens.")
            } else {
                error("Could not identify GIF right now (code $lastCode). Try again or use Google Lens.")
            }
        }

        val root = JSONObject(rawBody)
        val text = root.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts")
            ?.optJSONObject(0)
            ?.optString("text")
            .orEmpty()
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()

        return JSONObject(text)
    }

    private fun buildContactSheet(frames: List<Bitmap>): Bitmap {
        val cols = 4
        val rows = ceil(frames.size.toDouble() / cols).toInt().coerceAtLeast(1)
        val first = frames.first()
        val aspect = (first.height.toFloat() / first.width.coerceAtLeast(1)).coerceIn(0.55f, 1.5f)
        val cellW = 240
        val cellH = (cellW * aspect).toInt().coerceIn(132, 320)
        val pad = 4

        val totalW = cols * cellW + (cols + 1) * pad
        val totalH = rows * cellH + (rows + 1) * pad
        val sheet = Bitmap.createBitmap(totalW, totalH, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(sheet)
        canvas.drawColor(Color.BLACK)

        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(195, 0, 0, 0)
            style = Paint.Style.FILL
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 22f
            isFakeBoldText = true
        }

        frames.forEachIndexed { idx, bmp ->
            val r = idx / cols
            val c = idx % cols
            val left = pad + c * (cellW + pad)
            val top = pad + r * (cellH + pad)
            val dst = Rect(left, top, left + cellW, top + cellH)
            canvas.drawBitmap(bmp, null, dst, null)
            canvas.drawRect(left.toFloat(), top.toFloat(), (left + 40).toFloat(), (top + 30).toFloat(), badgePaint)
            canvas.drawText("${idx + 1}", left + 8f, top + 23f, textPaint)
        }
        return sheet
    }

    private fun makeImagePart(bmp: Bitmap, quality: Int): JSONObject {
        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, quality, baos)
        val b64 = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
        return JSONObject().put(
            "inline_data",
            JSONObject()
                .put("mime_type", "image/jpeg")
                .put("data", b64)
        )
    }

    private fun scaleDown(src: Bitmap, maxDim: Int): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= maxDim && h <= maxDim) return src
        val ratio = maxDim.toFloat() / maxOf(w, h)
        return Bitmap.createScaledBitmap(src, (w * ratio).toInt(), (h * ratio).toInt(), true)
    }
}
