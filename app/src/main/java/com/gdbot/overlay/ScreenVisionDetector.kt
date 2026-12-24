package com.gdbot.overlay

import android.graphics.PixelFormat
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import kotlin.math.abs

/**
 * Captures screen frames via MediaProjection and analyzes ONLY the hollow interior
 * of the Sensor Box overlay. Maps screen coordinates proportionally onto the active
 * ImageReader dimensions so portrait/landscape switches never misalign.
 */
class ScreenVisionDetector(
    private val mediaProjection: MediaProjection,
    initialWidth: Int,
    initialHeight: Int,
    initialDensity: Int,
    private val screenSizeProvider: () -> Pair<Int, Int>,
    private val sensorRectProvider: () -> Rect,
    private val onSignalSample: (score: Int, threshold: Int) -> Unit,
    private val onObstacleDetected: () -> Unit
) {
    private val captureScale = 2
    @Volatile
    private var capWidth = (initialWidth / captureScale).coerceAtLeast(160)
    @Volatile
    private var capHeight = (initialHeight / captureScale).coerceAtLeast(160)
    private var screenDensity = initialDensity

    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private var imageReader: ImageReader? = null
    private var virtualDisplay: VirtualDisplay? = null

    @Volatile
    var isActive: Boolean = false

    /** Sensitivity 1..100 (default 72 -> threshold ~16). */
    @Volatile
    var sensitivity: Int = 72

    @Volatile
    private var lastTriggerMs: Long = 0L

    @Volatile
    private var lastUiUpdateMs: Long = 0L

    private var baselineLuma: Float = -1f
    private var baselineEdge: Float = -1f

    private val projectionCallback = object : MediaProjection.Callback() {
        override fun onStop() {
            stop()
        }
    }

    fun start() {
        if (workerThread != null) return
        val thread = HandlerThread("GDVisionThread").also { it.start() }
        val handler = Handler(thread.looper)
        workerThread = thread
        workerHandler = handler

        mediaProjection.registerCallback(projectionCallback, handler)

        val reader = createImageReader(capWidth, capHeight, handler)
        imageReader = reader

        virtualDisplay = mediaProjection.createVirtualDisplay(
            "GDVisionCapture",
            capWidth,
            capHeight,
            screenDensity,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            handler
        )
    }

    fun resize(newScreenWidth: Int, newScreenHeight: Int, newDensity: Int) {
        val nextW = (newScreenWidth / captureScale).coerceAtLeast(160)
        val nextH = (newScreenHeight / captureScale).coerceAtLeast(160)
        if (nextW == capWidth && nextH == capHeight) return

        val handler = workerHandler ?: return
        handler.post {
            capWidth = nextW
            capHeight = nextH
            screenDensity = newDensity
            baselineLuma = -1f
            baselineEdge = -1f

            val oldReader = imageReader
            val newReader = createImageReader(capWidth, capHeight, handler)
            imageReader = newReader

            try {
                virtualDisplay?.resize(capWidth, capHeight, screenDensity)
                virtualDisplay?.surface = newReader.surface
            } catch (_: Exception) {
            }
            try {
                oldReader?.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun createImageReader(width: Int, height: Int, handler: Handler): ImageReader {
        return ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2).apply {
            setOnImageAvailableListener({ r ->
                val image = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                try {
                    if (isActive) {
                        analyzeFrame(image)
                    } else {
                        baselineLuma = -1f
                        baselineEdge = -1f
                    }
                } finally {
                    image.close()
                }
            }, handler)
        }
    }

    fun currentThreshold(): Float = (45f - sensitivity * 0.40f).coerceIn(5f, 44f)

    private fun analyzeFrame(image: android.media.Image) {
        val imgW = image.width
        val imgH = image.height
        val (scrW, scrH) = screenSizeProvider()
        if (scrW <= 0 || scrH <= 0) return

        // Auto-sync capture orientation if Geometry Dash rotated into landscape.
        val screenIsLandscape = scrW > scrH
        val imageIsLandscape = imgW > imgH
        if (screenIsLandscape != imageIsLandscape) {
            resize(scrW, scrH, screenDensity)
            return
        }

        val rect = sensorRectProvider()
        val scaleX = imgW.toFloat() / scrW.toFloat()
        val scaleY = imgH.toFloat() / scrH.toFloat()

        val left = (rect.left * scaleX).toInt().coerceIn(2, imgW - 4)
        val top = (rect.top * scaleY).toInt().coerceIn(2, imgH - 4)
        val right = (rect.right * scaleX).toInt().coerceIn(left + 2, imgW - 2)
        val bottom = (rect.bottom * scaleY).toInt().coerceIn(top + 2, imgH - 2)

        val plane = image.planes[0]
        val buffer = plane.buffer
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride

        var sumLuma = 0f
        var sumEdge = 0f
        var count = 0
        val step = 2

        var y = top
        while (y < bottom) {
            var prevLuma = -1f
            var x = left
            while (x < right) {
                val offset = y * rowStride + x * pixelStride
                if (offset + 2 < buffer.capacity()) {
                    val r = buffer.get(offset).toInt() and 0xFF
                    val g = buffer.get(offset + 1).toInt() and 0xFF
                    val b = buffer.get(offset + 2).toInt() and 0xFF
                    val luma = 0.299f * r + 0.587f * g + 0.114f * b
                    sumLuma += luma
                    if (prevLuma >= 0f) {
                        sumEdge += abs(luma - prevLuma)
                    }
                    prevLuma = luma
                    count++
                }
                x += step
            }
            y += step
        }

        if (count == 0) return
        val avgLuma = sumLuma / count
        val avgEdge = sumEdge / count

        if (baselineLuma < 0f) {
            baselineLuma = avgLuma
            baselineEdge = avgEdge
            return
        }

        val lumaDelta = abs(avgLuma - baselineLuma)
        val edgeDelta = (avgEdge - baselineEdge).coerceAtLeast(0f)
        val anomalyScore = lumaDelta * 0.65f + edgeDelta * 1.55f

        // Adapt slowly to GD background shifts without absorbing brief spikes.
        baselineLuma = baselineLuma * 0.94f + avgLuma * 0.06f
        baselineEdge = baselineEdge * 0.92f + avgEdge * 0.08f

        val threshold = currentThreshold()
        val now = SystemClock.elapsedRealtime()
        if (now - lastUiUpdateMs > 120L) {
            lastUiUpdateMs = now
            onSignalSample(anomalyScore.toInt(), threshold.toInt())
        }

        if (anomalyScore >= threshold && now - lastTriggerMs > 220L) {
            lastTriggerMs = now
            onObstacleDetected()
        }
    }

    fun stop() {
        isActive = false
        try {
            virtualDisplay?.release()
        } catch (_: Exception) {
        }
        try {
            imageReader?.close()
        } catch (_: Exception) {
        }
        try {
            mediaProjection.unregisterCallback(projectionCallback)
            mediaProjection.stop()
        } catch (_: Exception) {
        }
        workerThread?.quitSafely()
        virtualDisplay = null
        imageReader = null
        workerThread = null
        workerHandler = null
    }
}
