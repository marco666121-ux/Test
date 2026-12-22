package tech.opena.giflens

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Display
import android.view.View
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast

class GifAccessibilityService : AccessibilityService() {

    companion object {
        private const val BURST_FRAME_COUNT = 3
        private const val BURST_INTERVAL_MS = 1150L

        @Volatile
        var instance: GifAccessibilityService? = null
            private set

        @Volatile
        private var isCapturing: Boolean = false

        fun isEnabled(): Boolean = instance != null

        fun triggerCapture(context: Context, delayMs: Long = 120L) {
            val svc = instance
            if (svc == null) {
                Toast.makeText(
                    context.applicationContext,
                    "Turn on 'GifLens Instant Capture' in Accessibility Settings once",
                    Toast.LENGTH_LONG
                ).show()
                val settingsIntent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(settingsIntent)
                return
            }

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
                Toast.makeText(
                    context.applicationContext,
                    "Instant capture requires Android 11 or newer",
                    Toast.LENGTH_SHORT
                ).show()
                return
            }

            if (isCapturing) return
            isCapturing = true

            val mainHandler = Handler(Looper.getMainLooper())
            mainHandler.post {
                GifBubbleService.bubbleViewRef?.visibility = View.INVISIBLE
                Toast.makeText(
                    svc.applicationContext,
                    "Capturing full GIF animation...",
                    Toast.LENGTH_SHORT
                ).show()
            }

            val capturedFrames = mutableListOf<Bitmap>()

            fun finishBurst() {
                isCapturing = false
                mainHandler.post {
                    GifBubbleService.bubbleViewRef?.visibility = View.VISIBLE
                }

                if (capturedFrames.isNotEmpty()) {
                    CaptureOverlayActivity.pendingScreenshots = capturedFrames.toList()
                    val overlayIntent = Intent(svc, CaptureOverlayActivity::class.java).apply {
                        addFlags(
                            Intent.FLAG_ACTIVITY_NEW_TASK or
                                Intent.FLAG_ACTIVITY_NO_ANIMATION or
                                Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                        )
                    }
                    svc.startActivity(overlayIntent)
                } else {
                    mainHandler.post {
                        Toast.makeText(
                            svc.applicationContext,
                            "Could not capture GIF frames. Try again.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }

            fun captureFrame(frameIndex: Int) {
                svc.takeScreenshot(
                    Display.DEFAULT_DISPLAY,
                    svc.mainExecutor,
                    object : TakeScreenshotCallback {
                        override fun onSuccess(screenshot: ScreenshotResult) {
                            var softBitmap: Bitmap? = null
                            try {
                                val hwBitmap = Bitmap.wrapHardwareBuffer(
                                    screenshot.hardwareBuffer,
                                    screenshot.colorSpace
                                )
                                softBitmap = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
                                hwBitmap?.recycle()
                            } catch (_: Throwable) {
                                softBitmap = null
                            } finally {
                                runCatching { screenshot.hardwareBuffer.close() }
                            }

                            if (softBitmap != null) {
                                capturedFrames.add(softBitmap)
                            }

                            if (frameIndex + 1 < BURST_FRAME_COUNT) {
                                mainHandler.postDelayed(
                                    { captureFrame(frameIndex + 1) },
                                    BURST_INTERVAL_MS
                                )
                            } else {
                                finishBurst()
                            }
                        }

                        override fun onFailure(errorCode: Int) {
                            // If we already have at least 1 frame, proceed smoothly instead of failing.
                            if (capturedFrames.isNotEmpty()) {
                                finishBurst()
                            } else {
                                isCapturing = false
                                mainHandler.post {
                                    GifBubbleService.bubbleViewRef?.visibility = View.VISIBLE
                                    Toast.makeText(
                                        svc.applicationContext,
                                        "Capture failed (code $errorCode). Try again.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    }
                )
            }

            mainHandler.postDelayed({ captureFrame(0) }, delayMs)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not needed; service is used strictly for on-demand screenshot burst capture.
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        isCapturing = false
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        isCapturing = false
        super.onDestroy()
    }
}
