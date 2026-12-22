package tech.opena.giflens

import android.graphics.Bitmap
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class GifMatchResult(
    val title: String,
    val explanation: String,
    val searchTerms: List<String>,
    val giphyMatches: List<String> = emptyList()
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
        giphyApiKey: String
    ): GifMatchResult = identifyGifFrames(
        frames = listOf(bitmap),
        geminiApiKey = geminiApiKey,
        giphyApiKey = giphyApiKey
    )

    suspend fun identifyGifFrames(
        frames: List<Bitmap>,
        geminiApiKey: String,
        giphyApiKey: String
    ): GifMatchResult = withContext(Dispatchers.IO) {
        if (geminiApiKey.isBlank()) {
            error("Service temporarily unavailable. Try Share to Google Lens below.")
        }
        if (frames.isEmpty()) {
            error("No GIF frames captured.")
        }

        val isMultiFrame = frames.size > 1
        val maxDim = if (isMultiFrame) 512 else 768

        val prompt = if (isMultiFrame) {
            "You are an expert at identifying animated Instagram and GIPHY comment GIFs and viral memes. " +
                "You are given ${frames.size} chronological frames captured ~1.1 seconds apart from the SAME looping animated GIF in an Instagram comment. " +
                "Analyze the FULL motion, facial expression change, and action across ALL frames together (for example, a baby bursting into laughter, a person nodding/shaking head, or a dramatic reaction shift) — NEVER guess from just one isolated pose. " +
                "Return ONLY valid JSON (no markdown fences) with keys: " +
                "\"title\" (the single canonical, most recognizable name of this exact animated GIF or viral meme), " +
                "\"explanation\" (1 short sentence describing the full animation/action and what meme, person, or show it is from), " +
                "and \"search_terms\" (JSON array of 5 exact, lowercase, 2-4 word GIPHY search phrases ranked best-first that consistently bring up this exact animated GIF in Instagram comment search)."
        } else {
            "You are an expert at identifying Instagram and GIPHY comment GIFs and memes. " +
                "Look at this cropped frame of a GIF from an Instagram comment. " +
                "Return ONLY valid JSON (no markdown fences) with keys: " +
                "\"title\" (short recognizable name of the GIF/meme/scene), " +
                "\"explanation\" (1 short sentence explaining what meme, character, or movie it is from), " +
                "and \"search_terms\" (JSON array of 5 exact, lowercase, 2-4 word GIPHY search phrases ranked best-first that reliably bring up this exact GIF in Instagram comment search)."
        }

        val partsArray = JSONArray().put(JSONObject().put("text", prompt))
        frames.forEachIndexed { idx, bmp ->
            val scaled = scaleDown(bmp, maxDim)
            val baos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 82, baos)
            val base64Img = Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            if (isMultiFrame) {
                partsArray.put(JSONObject().put("text", "Frame ${idx + 1} of ${frames.size}:"))
            }
            partsArray.put(
                JSONObject().put(
                    "inline_data",
                    JSONObject()
                        .put("mime_type", "image/jpeg")
                        .put("data", base64Img)
                )
            )
        }

        val payload = JSONObject().apply {
            put(
                "contents",
                JSONArray().put(JSONObject().put("parts", partsArray))
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("responseMimeType", "application/json")
                    .put("temperature", 0.1)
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
                connectTimeout = 12000
                readTimeout = 25000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("x-goog-api-key", geminiApiKey)
            }
            conn.outputStream.use { it.write(payload) }
            lastCode = conn.responseCode
            rawBody = (if (lastCode in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()

            if (lastCode in 200..299) {
                break
            }
            if (lastCode != 404) {
                break
            }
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

        val parsed = JSONObject(text)
        val title = parsed.optString("title", "Identified GIF")
        val explanation = parsed.optString("explanation", "")
        val termsArr = parsed.optJSONArray("search_terms") ?: JSONArray()
        val terms = List(termsArr.length()) { i -> termsArr.optString(i).trim() }
            .filter { it.isNotBlank() }

        val giphyTitles = if (giphyApiKey.isNotBlank() && terms.isNotEmpty()) {
            terms.take(2).flatMap { q ->
                runCatching { queryGiphyTitles(q, giphyApiKey) }.getOrDefault(emptyList())
            }.distinct().take(4)
        } else {
            emptyList()
        }

        GifMatchResult(
            title = title,
            explanation = explanation,
            searchTerms = terms,
            giphyMatches = giphyTitles
        )
    }

    private fun queryGiphyTitles(query: String, apiKey: String): List<String> {
        val q = URLEncoder.encode(query, "UTF-8")
        val url = URL("https://api.giphy.com/v1/gifs/search?api_key=$apiKey&q=$q&limit=3&rating=pg-13")
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
        }
        if (conn.responseCode !in 200..299) return emptyList()
        val body = conn.inputStream.bufferedReader().use { it.readText() }
        val data = JSONObject(body).optJSONArray("data") ?: return emptyList()
        return List(data.length()) { i ->
            data.optJSONObject(i)?.optString("title").orEmpty().trim()
        }.filter { it.isNotBlank() }
    }

    private fun scaleDown(src: Bitmap, maxDim: Int): Bitmap {
        val w = src.width
        val h = src.height
        if (w <= maxDim && h <= maxDim) return src
        val ratio = maxDim.toFloat() / maxOf(w, h)
        return Bitmap.createScaledBitmap(src, (w * ratio).toInt(), (h * ratio).toInt(), true)
    }
}
