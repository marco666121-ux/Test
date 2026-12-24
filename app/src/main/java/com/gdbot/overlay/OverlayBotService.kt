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
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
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
    enum class VisionAction(val label: String) {
        SINGLE_TAP("ACT: 1-TAP"),
        DOUBLE_TAP("ACT: 2x TAP"),
        SHORT_HOLD("ACT: HOLD")
    }

    private lateinit var windowManager: WindowManager
    private lateinit var macroEngine: MacroEngine
    private val mainHandler = Handler(Looper.getMainLooper())

    private var controlView: View? = null
    private var sensorView: View? = null
    private var sensorParams: WindowManager.LayoutParams? = null
    private var tapPulseView: View? = null
    private var tapPulseParams: WindowManager.LayoutParams? = null

    private var visionDetector: ScreenVisionDetector? = null
    private var tvSignalReadout: TextView? = null
    private var tvAccBadge: TextView? = null

    private var currentMode: BotMode = BotMode.VISION
    private var currentVisionAction: VisionAction = VisionAction.SINGLE_TAP
    private var isMinimized: Boolean = false
    private var isSpamming: Boolean = false

    private var screenWidth: Int = 1080
    private var screenHeight: Int = 2400
    private var screenDensity: Int = 420

    private val spamRunnable = object : Runnable {
        override fun run() {
            if (!isSpamming) return
            val (tx, ty) = currentTapPoint()
            AutoTapAccessibilityService.instance?.performTap(
                x = tx,
                y = ty,
                durationMs = 35L,
                minGapMs = 20L,
                onDispatched = { flashTapPulse(tx, ty) }
            )
            mainHandler.postDelayed(this, 110L)
        }
    }

    private val statusMonitorRunnable = object : Runnable {
        override fun run() {
            val accOk = AutoTapAccessibilityService.instance != null
            tvAccBadge?.let { badge ->
                badge.text = if (accOk) "TAP OK" else "NO ACC!"
                badge.setTextColor(if (accOk) Color.parseColor("#00E676") else Color.parseColor("#FF5252"))
            }
            mainHandler.postDelayed(this, 1000L)
        }
    }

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
        val withVision = intent?.action == ACTION_START_WITH_VISION
        startAsForegroundService(withVision)

        if (controlView == null) {
            createControlOverlay()
            createSensorOverlay()
            createTapPulseOverlay()
            mainHandler.post(statusMonitorRunnable)
        }

        if (withVision && visionDetector == null) {
            val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, -1) ?: -1
            @Suppress("DEPRECATION")
            val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
            } else {
                intent?.getParcelableExtra(EXTRA_RESULT_DATA)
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
                        screenSizeProvider = {
                            updateDisplayMetrics()
                            Pair(screenWidth, screenHeight)
                        },
                        sensorRectProvider = { getSensorRectOnScreen() },
                        onSignalSample = { score, thr ->
                            mainHandler.post {
                                val sens = visionDetector?.sensitivity ?: 72
                                tvSignalReadout?.text = "SIG: $score / THR: $thr  (Sens: $sens)"
                            }
                        },
                        onObstacleDetected = { triggerVisionAction() }
                    ).also { it.start() }
                }
            }
        }
        return START_STICKY
    }

    private fun startAsForegroundService(withMediaProjection: Boolean) {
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
            .setContentTitle("GD Overlay Bot v2 Running")
            .setContentText("Floating controls active over Geometry Dash")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && withMediaProjection) {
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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            screenWidth = bounds.width()
            screenHeight = bounds.height()
            screenDensity = resources.configuration.densityDpi
        } else {
            val dm = DisplayMetrics()
            windowManager.defaultDisplay.getRealMetrics(dm)
            screenWidth = dm.widthPixels
            screenHeight = dm.heightPixels
            screenDensity = dm.densityDpi
        }
    }

    private fun currentTapPoint(): Pair<Float, Float> {
        updateDisplayMetrics()
        // Always tap in the lower-right open area away from the top-left HUD.
        return Pair(screenWidth * 0.82f, screenHeight * 0.72f)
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
            x = 24
            y = 48
        }

        val dragHeader = view.findViewById<View>(R.id.dragHeader)
        val controlsContainer = view.findViewById<LinearLayout>(R.id.controlsContainer)
        val tvStatus = view.findViewById<TextView>(R.id.tvStatus)
        val btnMinimize = view.findViewById<TextView>(R.id.btnMinimize)
        val btnClose = view.findViewById<TextView>(R.id.btnClose)

        val btnOneTap = view.findViewById<Button>(R.id.btnOneTap)
        val btnDoubleTap = view.findViewById<Button>(R.id.btnDoubleTap)
        val btnHoldToggle = view.findViewById<Button>(R.id.btnHoldToggle)
        val btnSpamToggle = view.findViewById<Button>(R.id.btnSpamToggle)

        val btnMode = view.findViewById<Button>(R.id.btnMode)
        val btnVisionAction = view.findViewById<Button>(R.id.btnVisionAction)
        val btnToggleRun = view.findViewById<Button>(R.id.btnToggleRun)
        val btnRecord = view.findViewById<Button>(R.id.btnRecord)
        val visionSettingsRow = view.findViewById<View>(R.id.visionSettingsRow)
        val seekSensitivity = view.findViewById<SeekBar>(R.id.seekSensitivity)
        val btnMacroTapPad = view.findViewById<Button>(R.id.btnMacroTapPad)

        tvAccBadge = view.findViewById(R.id.tvAccBadge)
        tvSignalReadout = view.findViewById(R.id.tvSignalReadout)

        tvAccBadge?.setOnClickListener {
            if (AutoTapAccessibilityService.instance == null) {
                val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                startActivity(intent)
            }
        }

        attachDragListener(dragHeader, view, params)

        btnMinimize.setOnClickListener {
            isMinimized = !isMinimized
            controlsContainer.visibility = if (isMinimized) View.GONE else View.VISIBLE
            btnMinimize.text = if (isMinimized) "+" else "—"
        }

        btnClose.setOnClickListener { stopSelf() }

        // 1-TAP instant jump / test button
        btnOneTap.setOnClickListener {
            val acc = AutoTapAccessibilityService.instance
            if (acc == null) {
                tvStatus.text = "ENABLE ACC!"
                return@setOnClickListener
            }
            val (tx, ty) = currentTapPoint()
            acc.performTap(tx, ty, durationMs = 45L, minGapMs = 15L) { flashTapPulse(tx, ty) }
            tvStatus.text = "1-TAP!"
        }

        // 2x TAP (Double Click)
        btnDoubleTap.setOnClickListener {
            val acc = AutoTapAccessibilityService.instance
            if (acc == null) {
                tvStatus.text = "ENABLE ACC!"
                return@setOnClickListener
            }
            val (tx, ty) = currentTapPoint()
            acc.performDoubleTap(tx, ty, tapDurationMs = 40L, gapMs = 125L) { flashTapPulse(tx, ty) }
            tvStatus.text = "2x TAP!"
        }

        // 1-Click & Hold toggle (continuous finger hold for Ship / Wave / Robot)
        btnHoldToggle.setOnClickListener {
            val acc = AutoTapAccessibilityService.instance
            if (acc == null) {
                tvStatus.text = "ENABLE ACC!"
                return@setOnClickListener
            }
            if (acc.isHolding) {
                acc.stopHold()
                btnHoldToggle.text = "HOLD"
                tvStatus.text = "RELEASED"
            } else {
                stopSpam(btnSpamToggle)
                val (tx, ty) = currentTapPoint()
                acc.startHold(tx, ty)
                flashTapPulse(tx, ty)
                btnHoldToggle.text = "HOLDING"
                tvStatus.text = "HOLD ON"
            }
        }

        // Spam tap toggle (for UFO / fast wave)
        btnSpamToggle.setOnClickListener {
            val acc = AutoTapAccessibilityService.instance
            if (acc == null) {
                tvStatus.text = "ENABLE ACC!"
                return@setOnClickListener
            }
            if (isSpamming) {
                stopSpam(btnSpamToggle)
                tvStatus.text = "IDLE"
            } else {
                acc.stopHold()
                btnHoldToggle.text = "HOLD"
                isSpamming = true
                btnSpamToggle.text = "STOP SPAM"
                tvStatus.text = "SPAMMING"
                mainHandler.post(spamRunnable)
            }
        }

        // Cycle Vision trigger action (1-Tap -> 2x Tap -> Short Hold)
        btnVisionAction.setOnClickListener {
            val values = VisionAction.values()
            currentVisionAction = values[(currentVisionAction.ordinal + 1) % values.size]
            btnVisionAction.text = currentVisionAction.label
        }

        btnMode.setOnClickListener {
            stopAllBotActivity(btnToggleRun, btnRecord, btnHoldToggle, btnSpamToggle, btnMacroTapPad, tvStatus)
            currentMode = if (currentMode == BotMode.VISION) BotMode.MACRO else BotMode.VISION
            if (currentMode == BotMode.VISION) {
                btnMode.text = "VISION"
                btnVisionAction.visibility = View.VISIBLE
                visionSettingsRow.visibility = View.VISIBLE
                btnRecord.visibility = View.GONE
                btnMacroTapPad.visibility = View.GONE
                sensorView?.visibility = View.VISIBLE
                tvStatus.text = "IDLE"
            } else {
                btnMode.text = "MACRO"
                btnVisionAction.visibility = View.GONE
                visionSettingsRow.visibility = View.GONE
                btnRecord.visibility = View.VISIBLE
                sensorView?.visibility = View.GONE
                tvStatus.text = "${macroEngine.eventCount()} TAPS"
            }
        }

        seekSensitivity.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                val clamped = progress.coerceIn(1, 100)
                visionDetector?.sensitivity = clamped
                val thr = visionDetector?.currentThreshold()?.toInt() ?: (45 - (clamped * 0.40f).toInt())
                tvSignalReadout?.text = "SIG: -- / THR: $thr  (Sens: $clamped)"
            }
            override fun onStartTrackingTouch(seekBar: SeekBar?) {}
            override fun onStopTrackingTouch(seekBar: SeekBar?) {}
        })

        btnToggleRun.setOnClickListener {
            if (AutoTapAccessibilityService.instance == null) {
                tvStatus.text = "ENABLE ACC!"
                return@setOnClickListener
            }
            if (currentMode == BotMode.VISION) {
                val detector = visionDetector
                if (detector == null) {
                    tvStatus.text = "NO CAPTURE"
                    return@setOnClickListener
                }
                detector.isActive = !detector.isActive
                setSensorTouchable(!detector.isActive)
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
                    if (macroEngine.eventCount() == 0) {
                        tvStatus.text = "REC FIRST!"
                        return@setOnClickListener
                    }
                    btnToggleRun.text = "STOP"
                    tvStatus.text = "PLAYING"
                    macroEngine.startPlayback(
                        tapXProvider = { currentTapPoint().first },
                        tapYProvider = { currentTapPoint().second },
                        onTapFired = {
                            val (tx, ty) = currentTapPoint()
                            flashTapPulse(tx, ty)
                        },
                        onFinished = {
                            mainHandler.post {
                                btnToggleRun.text = "START"
                                tvStatus.text = "DONE (${macroEngine.eventCount()})"
                            }
                        }
                    )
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
            y = (screenHeight * 0.56f).toInt()
        }

        attachDragListener(view, view, params)
        windowManager.addView(view, params)
        sensorView = view
        sensorParams = params
    }

    @SuppressLint("InflateParams")
    private fun createTapPulseOverlay() {
        val view = LayoutInflater.from(this).inflate(R.layout.overlay_tap_pulse, null)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
        }
        windowManager.addView(view, params)
        tapPulseView = view
        tapPulseParams = params
    }

    private fun flashTapPulse(x: Float, y: Float) {
        mainHandler.post {
            val view = tapPulseView ?: return@post
            val params = tapPulseParams ?: return@post
            params.x = (x - 45).toInt().coerceAtLeast(0)
            params.y = (y - 45).toInt().coerceAtLeast(0)
            try {
                windowManager.updateViewLayout(view, params)
                view.visibility = View.VISIBLE
                mainHandler.postDelayed({ view.visibility = View.INVISIBLE }, 130L)
            } catch (_: Exception) {
            }
        }
    }

    private fun setSensorTouchable(touchable: Boolean) {
        val view = sensorView ?: return
        val params = sensorParams ?: return
        params.flags = if (touchable) {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        } else {
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        }
        try {
            windowManager.updateViewLayout(view, params)
        } catch (_: Exception) {
        }
    }

    private fun getSensorRectOnScreen(): Rect {
        val view = sensorView ?: return Rect(400, 500, 480, 580)
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        // Inset past the 2dp border so only pure Geometry Dash pixels are sampled.
        val inset = 12
        return Rect(
            loc[0] + inset,
            loc[1] + inset,
            (loc[0] + view.width - inset).coerceAtLeast(loc[0] + inset + 6),
            (loc[1] + view.height - inset).coerceAtLeast(loc[1] + inset + 6)
        )
    }

    private fun triggerVisionAction() {
        val acc = AutoTapAccessibilityService.instance ?: return
        val (tx, ty) = currentTapPoint()
        when (currentVisionAction) {
            VisionAction.SINGLE_TAP -> acc.performTap(tx, ty, durationMs = 45L, minGapMs = 150L) {
                flashTapPulse(tx, ty)
            }
            VisionAction.DOUBLE_TAP -> acc.performDoubleTap(tx, ty, tapDurationMs = 40L, gapMs = 120L) {
                flashTapPulse(tx, ty)
            }
            VisionAction.SHORT_HOLD -> acc.performTap(tx, ty, durationMs = 260L, minGapMs = 280L) {
                flashTapPulse(tx, ty)
            }
        }

        mainHandler.post {
            sensorView?.setBackgroundResource(R.drawable.sensor_box_triggered)
            mainHandler.postDelayed({
                sensorView?.setBackgroundResource(R.drawable.sensor_box_idle)
            }, 130L)
        }
    }

    private fun stopSpam(btnSpamToggle: Button) {
        isSpamming = false
        mainHandler.removeCallbacks(spamRunnable)
        btnSpamToggle.text = "SPAM"
    }

    private fun stopAllBotActivity(
        btnToggleRun: Button,
        btnRecord: Button,
        btnHoldToggle: Button,
        btnSpamToggle: Button,
        btnMacroTapPad: View,
        tvStatus: TextView
    ) {
        visionDetector?.isActive = false
        setSensorTouchable(true)
        macroEngine.stopPlayback()
        if (macroEngine.isRecording) macroEngine.stopRecording()
        AutoTapAccessibilityService.instance?.stopHold()
        stopSpam(btnSpamToggle)

        btnToggleRun.text = "START"
        btnRecord.text = "REC"
        btnHoldToggle.text = "HOLD"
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
        isSpamming = false
        mainHandler.removeCallbacksAndMessages(null)
        AutoTapAccessibilityService.instance?.stopHold()
        visionDetector?.stop()
        visionDetector = null
        macroEngine.stopPlayback()
        controlView?.let { windowManager.removeView(it) }
        sensorView?.let { windowManager.removeView(it) }
        tapPulseView?.let { windowManager.removeView(it) }
        controlView = null
        sensorView = null
        tapPulseView = null
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_WITH_VISION = "com.gdbot.overlay.ACTION_START_WITH_VISION"
        const val ACTION_START_CONTROLS_ONLY = "com.gdbot.overlay.ACTION_START_CONTROLS_ONLY"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        private const val NOTIFICATION_ID = 1042
    }
}
