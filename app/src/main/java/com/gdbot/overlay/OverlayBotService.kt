package com.gdbot.overlay

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import androidx.core.app.NotificationCompat

class OverlayBotService : Service() {

    enum class BotMode { VISION, MACRO }

    private lateinit var windowManager: WindowManager
    private lateinit var macroEngine: MacroEngine
    private val mainHandler = Handler(Looper.getMainLooper())

    private var controlView: View? = null
    private var sensorView: View? = null
    private var visionDetector: ScreenVisionDetector? = null

    private var currentMode: BotMode = BotMode.VISION
    private var isMinimized: Boolean = false

    private var screenWidth: Int = 1080
    private var screenHeight: Int = 2400
    private var screenDensity: Int = 420

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        macroEngine = MacroEngine(this)
        updateDisplayMetrics()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateDisplayMetrics()
        visionDetector?.resize(screenWidth, screenHeight, screenDensity)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startAsForegroundService()

        if (controlView == null) {
            createControlOverlay()
            createSensorOverlay()
        }

        if (intent?.action == ACTION_START && visionDetector == null) {
            val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, -1)
            @Suppress("DEPRECATION")
            val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
            } else {
                intent.getParcelableExtra(EXTRA_RESULT_DATA)
            }

            if (resultCode != -1 && resultData != null) {
                val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                val projection = mgr.getMediaProjection(resultCode, resultData)
                if (projection != null) {
                    updateDisplayMetrics()
                    visionDetector = ScreenVisionDetector(
                        mediaProjection = projection,
                        initialWidth = screenWidth,
                        initialHeight = screenHeight,
                        initialDensity = screenDensity,
                        sensorRectProvider = { getSensorRectOnScreen() },
                        onObstacleDetected = { triggerVisionJump() }
                    ).also { it.start() }
                }
            }
        }
        return START_STICKY
    }

    private fun startAsForegroundService() {
        val channelId = "gd_overlay_bot_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "GD Overlay Bot",
                NotificationManager.IMPORTANCE_LOW
            )
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("GD Overlay Bot Running")
            .setContentText("Floating controls active over Geometry Dash")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    @Suppress("DEPRECATION")
    private fun updateDisplayMetrics() {
        val dm = DisplayMetrics()
        windowManager.defaultDisplay.getRealMetrics(dm)
        screenWidth = dm.widthPixels
        screenHeight = dm.heightPixels
        screenDensity = dm.densityDpi
    }

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    private fun createControlOverlay() {
        val view = LayoutInflater.from(this).inflate(R.layout.overlay_control_panel, null)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 32
            y = 80
        }

        val dragHeader = view.findViewById<View>(R.id.dragHeader)
        val controlsContainer = view.findViewById<LinearLayout>(R.id.controlsContainer)
        val tvStatus = view.findViewById<TextView>(R.id.tvStatus)
        val btnMinimize = view.findViewById<TextView>(R.id.btnMinimize)
        val btnClose = view.findViewById<TextView>(R.id.btnClose)
        val btnMode = view.findViewById<Button>(R.id.btnMode)
        val btnToggleRun = view.findViewById<Button>(R.id.btnToggleRun)
        val btnRecord = view.findViewById<Button>(R.id.btnRecord)
        val visionSettingsRow = view.findViewById<View>(R.id.visionSettingsRow)
        val tvSensitivity = view.findViewById<TextView>(R.id.tvSensitivity)
        val seekSensitivity = view.findViewById<SeekBar>(R.id.seekSensitivity)
        val btnMacroTapPad = view.findViewById<Button>(R.id.btnMacroTapPad)

        attachDragListener(dragHeader, view, params)

        btnMinimize.setOnClickListener {
            isMinimized = !isMinimized
            controlsContainer.visibility = if (isMinimized) View.GONE else View.VISIBLE
            btnMinimize.text = if (isMinimized) "+" else "—"
        }

        btnClose.setOnClickListener {
            stopSelf()
        }

        btnMode.setOnClickListener {
            stopAllBotActivity(btnToggleRun, btnRecord, btnMacroTapPad, tvStatus)
            currentMode = if (currentMode == BotMode.VISION) BotMode.MACRO else BotMode.VISION
            if (currentMode == BotMode.VISION) {
                btnMode.text = "VISION"
                visionSettingsRow.visibility = View.VISIBLE
                btnRecord.visibility = View.GONE
                btnMacroTapPad.visibility = View.GONE
                sensorView?.visibility = View.VISIBLE
                tvStatus.text = "IDLE"
            } else {
                btnMode.text = "MACRO"
                visionSettingsRow.visibility = View.GONE
                btnRecord.visibility = View.VISIBLE
                sensorView?.visibility = View.GONE
                tvStatus.text = "${macroEngine.eventCount()} TAPS"
            }
        }

        seekSensitivity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val clamped = progress.coerceIn(1, 100)
                tvSensitivity.text = "Spike Sensitivity: $clamped"
                visionDetector?.sensitivity = clamped
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnToggleRun.setOnClickListener {
            if (currentMode == BotMode.VISION) {
                val detector = visionDetector
                if (detector == null) {
                    tvStatus.text = "NO CAPTURE"
                    return@setOnClickListener
                }
                detector.isActive = !detector.isActive
                if (detector.isActive) {
                    btnToggleRun.text = "STOP"
                    tvStatus.text = "VISION ON"
                } else {
                    btnToggleRun.text = "START"
                    tvStatus.text = "IDLE"
                }
            } else {
                if (macroEngine.isPlaying) {
                    macroEngine.stopPlayback()
                    btnToggleRun.text = "START"
                    tvStatus.text = "${macroEngine.eventCount()} TAPS"
                } else {
                    if (macroEngine.isRecording) {
                        macroEngine.stopRecording()
                        btnRecord.text = "REC"
                        btnMacroTapPad.visibility = View.GONE
                    }
                    updateDisplayMetrics()
                    val tapX = screenWidth * 0.78f
                    val tapY = screenHeight * 0.65f
                    btnToggleRun.text = "STOP"
                    tvStatus.text = "PLAYING"
                    macroEngine.startPlayback(tapX, tapY) {
                        mainHandler.post {
                            btnToggleRun.text = "START"
                            tvStatus.text = "DONE (${macroEngine.eventCount()})"
                        }
                    }
                }
            }
        }

        btnRecord.setOnClickListener {
            if (macroEngine.isRecording) {
                macroEngine.stopRecording()
                btnRecord.text = "REC"
                btnMacroTapPad.visibility = View.GONE
                tvStatus.text = "SAVED (${macroEngine.eventCount()})"
            } else {
                macroEngine.startRecording()
                btnRecord.text = "END"
                btnToggleRun.text = "START"
                btnMacroTapPad.visibility = View.VISIBLE
                tvStatus.text = "REC (0)"
            }
        }

        btnMacroTapPad.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    macroEngine.onPadDown()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val count = macroEngine.onPadUp()
                    tvStatus.text = "REC ($count)"
                    true
                }
                else -> false
            }
        }

        windowManager.addView(view, params)
        controlView = view
    }

    @SuppressLint("ClickableViewAccessibility", "InflateParams")
    private fun createSensorOverlay() {
        val view = LayoutInflater.from(this).inflate(R.layout.overlay_sensor_box, null)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (screenWidth * 0.42f).toInt()
            y = (screenHeight * 0.58f).toInt()
        }

        attachDragListener(view, view, params)
        windowManager.addView(view, params)
        sensorView = view
    }

    private fun getSensorRectOnScreen(): Rect {
        val view = sensorView ?: return Rect(400, 500, 480, 580)
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        // Sample inside the box border so the overlay's own border doesn't trigger detection.
        val inset = 10
        return Rect(
            loc[0] + inset,
            loc[1] + inset,
            (loc[0] + view.width - inset).coerceAtLeast(loc[0] + inset + 4),
            (loc[1] + view.height - inset).coerceAtLeast(loc[1] + inset + 4)
        )
    }

    private fun triggerVisionJump() {
        updateDisplayMetrics()
        // Tap an open area on the right side of the screen (away from the top-left HUD).
        val tapX = screenWidth * 0.80f
        val tapY = screenHeight * 0.65f
        AutoTapAccessibilityService.instance?.performTap(tapX, tapY, durationMs = 45L, minGapMs = 180L)

        mainHandler.post {
            sensorView?.setBackgroundResource(R.drawable.sensor_box_triggered)
            mainHandler.postDelayed({
                sensorView?.setBackgroundResource(R.drawable.sensor_box_idle)
            }, 140L)
        }
    }

    private fun stopAllBotActivity(
        btnToggleRun: Button,
        btnRecord: Button,
        btnMacroTapPad: View,
        tvStatus: TextView
    ) {
        visionDetector?.isActive = false
        macroEngine.stopPlayback()
        if (macroEngine.isRecording) {
            macroEngine.stopRecording()
        }
        btnToggleRun.text = "START"
        btnRecord.text = "REC"
        btnMacroTapPad.visibility = View.GONE
        tvStatus.text = "IDLE"
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachDragListener(
        handle: View,
        rootView: View,
        params: WindowManager.LayoutParams
    ) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        handle.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).toInt()
                    params.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager.updateViewLayout(rootView, params)
                    true
                }
                else -> false
            }
        }
    }

    override fun onDestroy() {
        visionDetector?.stop()
        visionDetector = null
        macroEngine.stopPlayback()
        controlView?.let { windowManager.removeView(it) }
        sensorView?.let { windowManager.removeView(it) }
        controlView = null
        sensorView = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_START = "com.gdbot.overlay.ACTION_START"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        private const val NOTIFICATION_ID = 1042
    }
}
