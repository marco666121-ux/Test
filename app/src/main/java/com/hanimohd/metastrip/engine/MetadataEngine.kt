package com.hanimohd.metastrip.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.zip.CRC32

enum class ImageFormatType { PNG, JPEG }

data class MetaChunk(
    val id: String = UUID.randomUUID().toString(),
    val type: String,
    val marker: Int = 0, // JPEG marker byte (e.g., 0xE1, 0xFE)
    val data: ByteArray,
    val isMeta: Boolean,
    val edited: Boolean = false
) {
    val isPlainText: Boolean get() = type == "tEXt" || type == "COM"
    val isLengthSensitive: Boolean get() = type in setOf("caBX", "c2pa", "jumb", "APP11")

    fun readableText(maxBytes: Int = 6000): String {
        val limit = minOf(data.size, maxBytes)
        val sb = StringBuilder(limit)
        for (i in 0 until limit) {
            val b = data[i].toInt() and 0xFF
            sb.append(if (b in 32..126) b.toChar() else ' ')
        }
        return sb.toString().replace(Regex("\\s+"), " ").trim()
    }

    fun hexPreview(maxBytes: Int = 384): String {
        val limit = minOf(data.size, maxBytes)
        val sb = StringBuilder()
        var i = 0
        while (i < limit) {
            val end = minOf(i + 16, limit)
            sb.append(String.format("%04x: ", i))
            for (j in i until end) {
                sb.append(String.format("%02x ", data[j].toInt() and 0xFF))
            }
            if (end - i < 16) {
                repeat(16 - (end - i)) { sb.append("   ") }
            }
            sb.append(" |")
            for (j in i until end) {
                val b = data[j].toInt() and 0xFF
                sb.append(if (b in 32..126) b.toChar() else '.')
            }
            sb.append("|\n")
            i += 16
        }
        if (data.size > limit) {
            sb.append("... (${data.size - limit} more bytes)")
        }
        return sb.toString().trimEnd()
    }

    fun isAiSignal(): Boolean {
        if (type in setOf("caBX", "c2pa", "jumb", "APP11")) return true
        return MetadataEngine.AI_REGEX.containsMatchIn(readableText())
    }

    fun detectedAiTerms(): List<String> {
        val text = readableText().lowercase()
        return MetadataEngine.COMMON_AI_TERMS.filter { text.contains(it.lowercase()) }
    }
}

data class ExifSummaryItem(
    val label: String,
    val value: String
)

data class LoadedImageState(
    val fileName: String,
    val format: ImageFormatType,
    val width: Int,
    val height: Int,
    val originalBytes: ByteArray,
    val previewUri: Uri,
    val pngChunks: List<MetaChunk> = emptyList(),
    val jpgSegments: List<MetaChunk> = emptyList(),
    val jpgTail: ByteArray = ByteArray(0),
    val exifSummary: List<ExifSummaryItem> = emptyList()
) {
    val metaChunks: List<MetaChunk>
        get() = if (format == ImageFormatType.PNG) {
            pngChunks.filter { it.isMeta }
        } else {
            jpgSegments.filter { it.isMeta }
        }

    val aiSignalCount: Int
        get() = metaChunks.count { it.isAiSignal() }

    fun estimatedByteSize(): Int {
        return if (format == ImageFormatType.PNG) {
            8 + pngChunks.sumOf { 12 + it.data.size }
        } else {
            2 + jpgTail.size + jpgSegments.sumOf { 4 + it.data.size }
        }
    }
}

object MetadataEngine {
    val AI_REGEX = Regex(
        "c2pa|jumb|c2ma|trainedAlgorithmicMedia|DigitalSourceType|ChatGPT|OpenAI|DALL-E|Midjourney|Firefly|Gemini",
        RegexOption.IGNORE_CASE
    )
    val COMMON_AI_TERMS = listOf(
        "ChatGPT", "OpenAI", "DALL-E", "Midjourney", "Firefly", "Gemini", "trainedAlgorithmicMedia", "c2pa"
    )
    private val PNG_META_TYPES = setOf("caBX", "c2pa", "jumb", "tEXt", "iTXt", "zTXt", "eXIf", "tIME")

    fun formatBytes(bytes: Int): String {
        return when {
            bytes < 1024 -> "$bytes B"
            bytes < 1024 * 1024 -> String.format("%.1f KB", bytes / 1024.0)
            else -> String.format("%.2f MB", bytes / (1024.0 * 1024.0))
        }
    }

    fun resolveFileName(context: Context, uri: Uri): String {
        var name = "image.png"
        runCatching {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) {
                    cursor.getString(idx)?.let { if (it.isNotBlank()) name = it }
                }
            }
        }
        return name
    }

    fun loadFromUri(context: Context, uri: Uri): Result<LoadedImageState> = runCatching {
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: error("Unable to read image bytes")
        val fileName = resolveFileName(context, uri)
        loadFromBytes(context, bytes, fileName, uri)
    }

    fun loadFromBytes(
        context: Context,
        bytes: ByteArray,
        fileName: String,
        sourceUri: Uri? = null
    ): LoadedImageState {
        require(bytes.size >= 12) { "File is too small to be a valid PNG or JPEG." }

        val format = when {
            bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
                bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte() -> ImageFormatType.PNG
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> ImageFormatType.JPEG
            else -> error("Unsupported format. Pick a PNG or JPEG image.")
        }

        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)

        val exifSummary = extractExifSummary(bytes)

        val previewUri = sourceUri ?: run {
            val ext = if (format == ImageFormatType.PNG) "png" else "jpg"
            val cacheFile = File(context.cacheDir, "preview_${System.currentTimeMillis()}.$ext")
            cacheFile.writeBytes(bytes)
            Uri.fromFile(cacheFile)
        }

        return if (format == ImageFormatType.PNG) {
            LoadedImageState(
                fileName = fileName,
                format = format,
                width = opts.outWidth.coerceAtLeast(1),
                height = opts.outHeight.coerceAtLeast(1),
                originalBytes = bytes,
                previewUri = previewUri,
                pngChunks = parsePng(bytes),
                exifSummary = exifSummary
            )
        } else {
            val (segments, tail) = parseJpeg(bytes)
            LoadedImageState(
                fileName = fileName,
                format = format,
                width = opts.outWidth.coerceAtLeast(1),
                height = opts.outHeight.coerceAtLeast(1),
                originalBytes = bytes,
                previewUri = previewUri,
                jpgSegments = segments,
                jpgTail = tail,
                exifSummary = exifSummary
            )
        }
    }

    private fun extractExifSummary(bytes: ByteArray): List<ExifSummaryItem> {
        val list = mutableListOf<ExifSummaryItem>()
        runCatching {
            val exif = ExifInterface(ByteArrayInputStream(bytes))
            val tags = listOf(
                "Camera" to listOf(ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL),
                "Software" to listOf(ExifInterface.TAG_SOFTWARE),
                "Artist" to listOf(ExifInterface.TAG_ARTIST),
                "Copyright" to listOf(ExifInterface.TAG_COPYRIGHT),
                "Captured" to listOf(ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME),
                "Description" to listOf(ExifInterface.TAG_IMAGE_DESCRIPTION)
            )
            for ((label, keys) in tags) {
                val value = keys.mapNotNull { exif.getAttribute(it)?.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .joinToString(" ")
                if (value.isNotBlank()) list.add(ExifSummaryItem(label, value))
            }
            val latLong = exif.latLong
            if (latLong != null) {
                list.add(
                    ExifSummaryItem(
                        "GPS Location",
                        String.format("%.4f, %.4f", latLong[0], latLong[1])
                    )
                )
            }
        }
        return list
    }

    fun parsePng(bytes: ByteArray): List<MetaChunk> {
        val chunks = mutableListOf<MetaChunk>()
        var o = 8
        while (o + 12 <= bytes.size) {
            val len = ((bytes[o].toInt() and 0xFF) shl 24) or
                ((bytes[o + 1].toInt() and 0xFF) shl 16) or
                ((bytes[o + 2].toInt() and 0xFF) shl 8) or
                (bytes[o + 3].toInt() and 0xFF)
            if (len < 0 || o + 12 + len > bytes.size) break
            val type = String(bytes, o + 4, 4, StandardCharsets.ISO_8859_1)
            val data = bytes.copyOfRange(o + 8, o + 8 + len)
            chunks.add(
                MetaChunk(
                    type = type,
                    data = data,
                    isMeta = type in PNG_META_TYPES
                )
            )
            if (type == "IEND") break
            o += 12 + len
        }
        return chunks
    }

    fun buildPng(chunks: List<MetaChunk>): ByteArray {
        val sig = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
        val total = sig.size + chunks.sumOf { 12 + it.data.size }
        val buf = ByteBuffer.allocate(total)
        buf.put(sig)
        val crc = CRC32()
        for (ch in chunks) {
            val typeBytes = ch.type.toByteArray(StandardCharsets.ISO_8859_1)
            buf.putInt(ch.data.size)
            buf.put(typeBytes)
            buf.put(ch.data)
            crc.reset()
            crc.update(typeBytes)
            crc.update(ch.data)
            buf.putInt(crc.value.toInt())
        }
        return buf.array()
    }

    fun parseJpeg(bytes: ByteArray): Pair<List<MetaChunk>, ByteArray> {
        val segments = mutableListOf<MetaChunk>()
        var o = 2
        while (o + 4 <= bytes.size) {
            if ((bytes[o].toInt() and 0xFF) != 0xFF) break
            val marker = bytes[o + 1].toInt() and 0xFF
            if (marker == 0xDA || marker == 0xD9) break
            val len = ((bytes[o + 2].toInt() and 0xFF) shl 8) or (bytes[o + 3].toInt() and 0xFF)
            if (len < 2 || o + 2 + len > bytes.size) break
            val data = bytes.copyOfRange(o + 4, o + 2 + len)
            val isMeta = (marker in 0xE1..0xEF && marker != 0xE2) || marker == 0xFE
            val label = if (marker == 0xFE) "COM" else "APP${marker - 0xE0}"
            segments.add(
                MetaChunk(
                    type = label,
                    marker = marker,
                    data = data,
                    isMeta = isMeta
                )
            )
            o += 2 + len
        }
        val tail = bytes.copyOfRange(o, bytes.size)
        return segments to tail
    }

    fun buildJpeg(segments: List<MetaChunk>, tail: ByteArray): ByteArray {
        val total = 2 + tail.size + segments.sumOf { 4 + it.data.size }
        val out = ByteArray(total)
        out[0] = 0xFF.toByte()
        out[1] = 0xD8.toByte()
        var o = 2
        for (s in segments) {
            out[o] = 0xFF.toByte()
            out[o + 1] = s.marker.toByte()
            val len = s.data.size + 2
            out[o + 2] = ((len shr 8) and 0xFF).toByte()
            out[o + 3] = (len and 0xFF).toByte()
            System.arraycopy(s.data, 0, out, o + 4, s.data.size)
            o += 4 + s.data.size
        }
        System.arraycopy(tail, 0, out, o, tail.size)
        return out
    }

    fun replaceBytesAscii(
        sourceBytes: ByteArray,
        findStr: String,
        replaceStr: String,
        keepLength: Boolean
    ): Pair<ByteArray, Int> {
        val findBytes = findStr.toByteArray(StandardCharsets.UTF_8)
        if (findBytes.isEmpty()) return sourceBytes to 0
        var repBytes = replaceStr.toByteArray(StandardCharsets.UTF_8)

        if (keepLength) {
            val padded = ByteArray(findBytes.size) { 0x20 }
            val copyLen = minOf(repBytes.size, findBytes.size)
            System.arraycopy(repBytes, 0, padded, 0, copyLen)
            repBytes = padded
        }

        val out = ByteArrayOutputStream(sourceBytes.size)
        var i = 0
        var count = 0
        while (i < sourceBytes.size) {
            var match = i + findBytes.size <= sourceBytes.size
            if (match) {
                for (j in findBytes.indices) {
                    if (sourceBytes[i + j] != findBytes[j]) {
                        match = false
                        break
                    }
                }
            }
            if (match) {
                out.write(repBytes)
                i += findBytes.size
                count++
            } else {
                out.write(sourceBytes[i].toInt())
                i++
            }
        }
        return out.toByteArray() to count
    }

    fun addCustomTag(state: LoadedImageState, keyRaw: String, valRaw: String): LoadedImageState {
        val key = keyRaw.trim().ifBlank { "Author" }
        val value = valRaw.trim()
        return if (state.format == ImageFormatType.PNG) {
            val kb = key.toByteArray(StandardCharsets.UTF_8)
            val vb = value.toByteArray(StandardCharsets.UTF_8)
            val data = ByteArray(kb.size + 1 + vb.size)
            System.arraycopy(kb, 0, data, 0, kb.size)
            data[kb.size] = 0
            System.arraycopy(vb, 0, data, kb.size + 1, vb.size)
            val newChunk = MetaChunk(type = "tEXt", data = data, isMeta = true, edited = true)
            val mutable = state.pngChunks.toMutableList()
            val iendIdx = mutable.indexOfFirst { it.type == "IEND" }
            if (iendIdx >= 0) mutable.add(iendIdx, newChunk) else mutable.add(newChunk)
            state.copy(pngChunks = mutable)
        } else {
            val data = "$key: $value".toByteArray(StandardCharsets.UTF_8)
            val newSeg = MetaChunk(type = "COM", marker = 0xFE, data = data, isMeta = true, edited = true)
            state.copy(jpgSegments = state.jpgSegments + newSeg)
        }
    }

    fun buildEditedBytes(state: LoadedImageState): ByteArray {
        return if (state.format == ImageFormatType.PNG) {
            buildPng(state.pngChunks)
        } else {
            buildJpeg(state.jpgSegments, state.jpgTail)
        }
    }

    fun buildCleanJpegBytes(sourceBytes: ByteArray, quality: Int = 95): ByteArray {
        val rawBitmap = BitmapFactory.decodeByteArray(sourceBytes, 0, sourceBytes.size)
            ?: error("Could not decode image for clean export.")
        val cleanBmp = Bitmap.createBitmap(rawBitmap.width, rawBitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(cleanBmp)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(rawBitmap, 0f, 0f, null)
        val baos = ByteArrayOutputStream()
        cleanBmp.compress(Bitmap.CompressFormat.JPEG, quality.coerceIn(70, 100), baos)
        rawBitmap.recycle()
        cleanBmp.recycle()
        return baos.toByteArray()
    }

    fun saveToGallery(
        context: Context,
        bytes: ByteArray,
        displayName: String,
        mimeType: String
    ): Result<Uri> = runCatching {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/MetaStrip")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create MediaStore entry")
        resolver.openOutputStream(uri)?.use { it.write(bytes) }
            ?: error("Could not write image to Gallery")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
        uri
    }

    fun writeShareableFile(context: Context, bytes: ByteArray, fileName: String): Uri {
        val outFile = File(context.cacheDir, fileName)
        outFile.writeBytes(bytes)
        return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
    }

    fun createDemoAiPng(context: Context): LoadedImageState {
        val bmp = Bitmap.createBitmap(720, 460, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.drawColor(Color.parseColor("#0B1222"))
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = Color.parseColor("#2238BDF8")
        canvas.drawCircle(540f, 130f, 140f, paint)
        paint.color = Color.parseColor("#2210B981")
        canvas.drawCircle(160f, 340f, 150f, paint)
        paint.color = Color.parseColor("#F8FAFC")
        paint.textSize = 44f
        paint.isFakeBoldText = true
        canvas.drawText("Sample AI-Tagged PNG", 58f, 205f, paint)
        paint.color = Color.parseColor("#94A3B8")
        paint.textSize = 24f
        paint.isFakeBoldText = false
        canvas.drawText("Embedded demo caBX / C2PA + Software + Author chunks", 58f, 252f, paint)

        val baos = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
        bmp.recycle()

        val baseChunks = parsePng(baos.toByteArray()).toMutableList()
        val iendIdx = baseChunks.indexOfFirst { it.type == "IEND" }.coerceAtLeast(0)

        fun makeText(k: String, v: String): MetaChunk {
            val kb = k.toByteArray(StandardCharsets.UTF_8)
            val vb = v.toByteArray(StandardCharsets.UTF_8)
            val d = ByteArray(kb.size + 1 + vb.size)
            System.arraycopy(kb, 0, d, 0, kb.size)
            d[kb.size] = 0
            System.arraycopy(vb, 0, d, kb.size + 1, vb.size)
            return MetaChunk(type = "tEXt", data = d, isMeta = true)
        }

        val c2paDemo = MetaChunk(
            type = "caBX",
            data = "jumb c2pa.assertions DigitalSourceType:trainedAlgorithmicMedia claim_generator:ChatGPT/OpenAI-Image-Gen".toByteArray(StandardCharsets.UTF_8),
            isMeta = true
        )

        baseChunks.add(iendIdx, makeText("Author", "Demo Creator"))
        baseChunks.add(iendIdx, makeText("Software", "ChatGPT Image Generator"))
        baseChunks.add(iendIdx, c2paDemo)

        val finalBytes = buildPng(baseChunks)
        return loadFromBytes(context, finalBytes, "sample_ai_tagged.png")
    }
}
