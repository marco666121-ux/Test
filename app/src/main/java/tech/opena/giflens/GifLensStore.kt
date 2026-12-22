package tech.opena.giflens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class SavedGifResult(
    val title: String,
    val keywords: List<String>,
    val timestamp: Long
)

data class BubbleStyle(
    val sizeDp: Int = 58,
    val opacity: Float = 0.95f,
    val shape: String = "circle",
    val accent: String = "rainbow",
    val hasCustomImage: Boolean = false,
    val imageZoom: Float = 1.0f
)

class GifLensStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("giflens_prefs", Context.MODE_PRIVATE)
    private val customImageFile: File get() = File(context.filesDir, "custom_bubble.png")

    fun hasSeenOnboarding(): Boolean = prefs.getBoolean("seen_onboarding_v3", false)
    fun setSeenOnboarding(seen: Boolean = true) = prefs.edit().putBoolean("seen_onboarding_v3", seen).apply()

    fun loadBubbleStyle(): BubbleStyle = BubbleStyle(
        sizeDp = prefs.getInt("bubble_size_dp", 58).coerceIn(40, 96),
        opacity = prefs.getFloat("bubble_opacity", 0.95f).coerceIn(0.2f, 1.0f),
        shape = prefs.getString("bubble_shape", "circle") ?: "circle",
        accent = prefs.getString("bubble_accent", "rainbow") ?: "rainbow",
        hasCustomImage = customImageFile.exists(),
        imageZoom = prefs.getFloat("bubble_image_zoom", 1.0f).coerceIn(0.5f, 2.5f)
    )

    fun saveBubbleStyle(style: BubbleStyle) {
        prefs.edit()
            .putInt("bubble_size_dp", style.sizeDp.coerceIn(40, 96))
            .putFloat("bubble_opacity", style.opacity.coerceIn(0.2f, 1.0f))
            .putString("bubble_shape", style.shape)
            .putString("bubble_accent", style.accent)
            .putFloat("bubble_image_zoom", style.imageZoom.coerceIn(0.5f, 2.5f))
            .apply()
    }

    fun saveCustomBubbleBitmap(bitmap: Bitmap) {
        val maxDim = 512
        val scale = minOf(maxDim.toFloat() / bitmap.width, maxDim.toFloat() / bitmap.height, 1f)
        val outW = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val outH = (bitmap.height * scale).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(bitmap, outW, outH, true)
        customImageFile.outputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    fun loadCustomBubbleBitmap(): Bitmap? {
        if (!customImageFile.exists()) return null
        return runCatching { BitmapFactory.decodeFile(customImageFile.absolutePath) }.getOrNull()
    }

    fun clearCustomBubbleBitmap() {
        if (customImageFile.exists()) customImageFile.delete()
    }

    fun loadHistory(): List<SavedGifResult> {
        val arr = JSONArray(prefs.getString("history", "[]") ?: "[]")
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            val kwArr = o.optJSONArray("keywords") ?: JSONArray()
            val kws = List(kwArr.length()) { j -> kwArr.optString(j) }
            SavedGifResult(
                title = o.optString("title"),
                keywords = kws,
                timestamp = o.optLong("timestamp", 0L)
            )
        }.sortedByDescending { it.timestamp }
    }

    private fun saveHistoryList(items: List<SavedGifResult>) {
        val arr = JSONArray()
        items.take(50).forEach { r ->
            val kwArr = JSONArray()
            r.keywords.forEach { kwArr.put(it) }
            arr.put(
                JSONObject()
                    .put("title", r.title)
                    .put("keywords", kwArr)
                    .put("timestamp", r.timestamp)
            )
        }
        prefs.edit().putString("history", arr.toString()).apply()
    }

    fun addHistory(item: SavedGifResult) {
        saveHistoryList(listOf(item) + loadHistory())
    }

    fun deleteHistoryItem(timestamp: Long) {
        saveHistoryList(loadHistory().filterNot { it.timestamp == timestamp })
    }

    fun clearHistory() {
        prefs.edit().putString("history", "[]").apply()
    }
}
