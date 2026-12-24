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
 * Captures frames via MediaProjection and watches the screen region under the
 * draggable Sensor Box overlay for high-contrast spike/obstacle changes.
 * Automatically resizes when the device rotates into landscape mode for Geometry Dash.
 */
class ScreenVisionDetector(
    private val mediaProjection: MediaProjection,
    initialWidth: Int,
    initialHeight: Int,
    initialDensity: Int,
    private val sensorRectProvider: () -> Rect,
    private val onObstacleDetected: () -> Unit
) {
    private val captureScale = 2 // Downscale 2x for fast, low-latency sampling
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

    /** Sensitivity 1..100 (higher = more sensitive to obstacle contrast). */
    @Volatile
    var sensitivity: Int = 38

    @Volatile
    private var lastTriggerMs: Long = 0L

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

        // Android 14+ requires registering a callback before createVirtualDisplay.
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

    private fun analyzeFrame(image: android.media.Image) {
        val imgW = image.width
        val imgH = image.height
        val rect = sensorRectProvider()
        val left = (rect.left / captureScale).coerceIn(2, imgW - 4)
        val top = (rect.top / captureScale).coerceIn(2, imgH - 4)
        val right = (rect.right / captureScale).coerceIn(left + 2, imgW - 2)
        val bottom = (rect.bottom / captureScale).coerceIn(top + 2, imgH - 2)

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
        val anomalyScore = lumaDelta * 0.7f + edgeDelta * 1.4f

        // Smoothly track Geometry Dash's changing background colors.
        baselineLuma = baselineLuma * 0.92f + avgLuma * 0.08f
        baselineEdge = baselineEdge * 0.90f + avgEdge * 0.10f

        // Map sensitivity (1..100) to trigger threshold (65 down to 8).
        val threshold = (68f - sensitivity * 0.6f).coerceIn(8f, 65f)
        val now = SystemClock.elapsedRealtime()
        if (anomalyScore >= threshold && now - lastTriggerMs > 240L) {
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
