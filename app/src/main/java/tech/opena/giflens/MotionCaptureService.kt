package tech.opena.giflens

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.view.View
import android.widget.Toast
import androidx.core.app.NotificationCompat

class MotionCaptureService : Service() {

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"

        private const val TARGET_FRAMES = 20
        private const val SAMPLE_INTERVAL_MS = 115L
        private const val MAX_DURATION_MS = 3800L
        private const val MAX_CAPTURE_WIDTH = 720
        private const val CHANNEL_ID = "giflens_motion_capture"
        private const val NOTIF_ID = 305

        @Volatile
        var isCapturing: Boolean = false
            private set
    }

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var workerThread: HandlerThread? = null
    private var workerHandler: Handler? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    private val frames = mutableListOf<Bitmap>()
    private var lastSampleMs = 0L
    private var finished = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (isCapturing) return START_NOT_STICKY
        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            stopSelf()
            return START_NOT_STICKY
        }

        isCapturing = true
        finished = false
        frames.clear()
        lastSampleMs = 0L

        createChannel()
        val notif = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIF_ID, notif)
        }

        mainHandler.post {
            GifBubbleService.bubbleViewRef?.visibility = View.INVISIBLE
            Toast.makeText(
                applicationContext,
                "Capturing 20-frame GIF motion...",
                Toast.LENGTH_SHORT
            ).show()
        }

        // Wait 220ms so the system dialog finishes dismissing before recording frames
        mainHandler.postDelayed({
            startProjectionCapture(resultCode, resultData)
        }, 220L)

        return START_NOT_STICKY
    }

    private fun startProjectionCapture(resultCode: Int, resultData: Intent) {
        try {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = mpm.getMediaProjection(resultCode, resultData)
            if (projection == null) {
                completeAndLaunchOverlay()
                return
            }
            mediaProjection = projection

            val thread = HandlerThread("GifLensMotionCapture").apply { start() }
            workerThread = thread
            val handler = Handler(thread.looper)
            workerHandler = handler

            // Required on Android 14+ BEFORE createVirtualDisplay
            projection.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    completeAndLaunchOverlay()
                }
            }, handler)

            val metrics = resources.displayMetrics
            val rawW = metrics.widthPixels.coerceAtLeast(360)
            val rawH = metrics.heightPixels.coerceAtLeast(640)
            val scale = minOf(1f, MAX_CAPTURE_WIDTH.toFloat() / rawW)
            val capW = ((rawW * scale).toInt() / 2) * 2
            val capH = ((rawH * scale).toInt() / 2) * 2
            val dpi = metrics.densityDpi

            val reader = ImageReader.newInstance(capW, capH, PixelFormat.RGBA_8888, 3)
            imageReader = reader

            reader.setOnImageAvailableListener({ r ->
                val img = runCatching { r.acquireLatestImage() }.getOrNull() ?: return@setOnImageAvailableListener
                try {
                    if (finished) return@setOnImageAvailableListener
                    val now = System.currentTimeMillis()
                    if (now - lastSampleMs < SAMPLE_INTERVAL_MS) return@setOnImageAvailableListener
                    lastSampleMs = now

                    val plane = img.planes[0]
                    val buffer = plane.buffer
                    val pixelStride = plane.pixelStride
                    val rowStride = plane.rowStride
                    val rowPadding = rowStride - pixelStride * capW
                    val paddedWidth = capW + rowPadding / pixelStride

                    val paddedBmp = Bitmap.createBitmap(paddedWidth, capH, Bitmap.Config.ARGB_8888)
                    paddedBmp.copyPixelsFromBuffer(buffer)
                    val cleanBmp = if (paddedWidth != capW) {
                        val cropped = Bitmap.createBitmap(paddedBmp, 0, 0, capW, capH)
                        paddedBmp.recycle()
                        cropped
                    } else {
                        paddedBmp
                    }

                    synchronized(frames) {
                        if (!finished && frames.size < TARGET_FRAMES) {
                            frames.add(cleanBmp)
                            if (frames.size >= TARGET_FRAMES) {
                                completeAndLaunchOverlay()
                            }
                        } else {
                            cleanBmp.recycle()
                        }
                    }
                } catch (_: Throwable) {
                    // Ignore transient frame errors
                } finally {
                    runCatching { img.close() }
                }
            }, handler)

            virtualDisplay = projection.createVirtualDisplay(
                "GifLensMotion",
                capW,
                capH,
                dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                reader.surface,
                null,
                handler
            )

            // Safety timeout in case the screen is static and produces fewer frames
            mainHandler.postDelayed({
                if (!finished) {
                    completeAndLaunchOverlay()
                }
            }, MAX_DURATION_MS)
        } catch (_: Throwable) {
            completeAndLaunchOverlay()
        }
    }

    private fun completeAndLaunchOverlay() {
        val captured: List<Bitmap>
        synchronized(frames) {
            if (finished) return
            finished = true
            captured = frames.toList()
            frames.clear()
        }

        runCatching { imageReader?.setOnImageAvailableListener(null, null) }
        runCatching { virtualDisplay?.release() }
        runCatching { imageReader?.close() }
        runCatching { mediaProjection?.stop() }
        runCatching { workerThread?.quitSafely() }
        virtualDisplay = null
        imageReader = null
        mediaProjection = null
        workerThread = null
        workerHandler = null
        isCapturing = false

        mainHandler.post {
            GifBubbleService.bubbleViewRef?.visibility = View.VISIBLE
            if (captured.isNotEmpty()) {
                CaptureOverlayActivity.pendingScreenshots = captured
                val overlayIntent = Intent(this, CaptureOverlayActivity::class.java).apply {
                    addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION or
                            Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS
                    )
                }
                startActivity(overlayIntent)
            } else {
                Toast.makeText(
                    applicationContext,
                    "No motion frames captured. Try again.",
                    Toast.LENGTH_SHORT
                ).show()
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "GIF Motion Capture",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(): Notification {
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("GIF Lens")
            .setContentText("Recording 20-frame GIF animation...")
            .setSmallIcon(R.drawable.ic_tile_gif)
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        isCapturing = false
        super.onDestroy()
    }
}
