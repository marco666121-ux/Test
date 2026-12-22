package tech.opena.giflens

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.core.app.NotificationCompat
import kotlin.math.abs

class GifBubbleService : Service() {

    companion object {
        const val ACTION_REFRESH_STYLE = "tech.opena.giflens.REFRESH_STYLE"

        @Volatile
        var isRunning: Boolean = false
            private set

        @Volatile
        var bubbleViewRef: View? = null

        private const val CHANNEL_ID = "giflens_bubble_channel"
        private const val NOTIF_ID = 201
    }

    private lateinit var windowManager: WindowManager
    private lateinit var store: GifLensStore
    private var bubbleView: View? = null
    private var layoutParams: WindowManager.LayoutParams? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        store = GifLensStore(this)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, buildNotification())
        }
        attachBubble()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_REFRESH_STYLE) {
            applyStyleToBubble()
        }
        return START_STICKY
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(
                CHANNEL_ID,
                "GIF Lens Floating Button",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
        }
    }

    private fun buildNotification(): Notification {
        val scanIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MotionCaptureActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val largeLogo = runCatching {
            BitmapFactory.decodeResource(resources, R.drawable.ic_giflens_logo)
        }.getOrNull()

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("GIF Lens Ready")
            .setContentText("Tap to circle any GIF on screen")
            .setSubText("by hani mohd")
            .setSmallIcon(R.drawable.ic_tile_gif)
            .setLargeIcon(largeLogo)
            .setContentIntent(scanIntent)
            .setOngoing(true)
            .build()
    }

    private fun attachBubble() {
        val view = LayoutInflater.from(this).inflate(R.layout.floating_gif_bubble, null)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 420
        }

        var startX = 0
        var startY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false

        view.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    startX = params.x
                    startY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    params.x = startX + dx
                    params.y = startY + dy
                    windowManager.updateViewLayout(v, params)
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().scaleX(1f).scaleY(1f).setDuration(110).start()
                    if (event.action == MotionEvent.ACTION_UP && !moved) {
                        startActivity(Intent(this, MotionCaptureActivity::class.java).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION) })
                    }
                    true
                }
                else -> false
            }
        }

        layoutParams = params
        bubbleView = view
        bubbleViewRef = view
        windowManager.addView(view, params)
        applyStyleToBubble()
    }

    private fun applyStyleToBubble() {
        val view = bubbleView ?: return
        val params = layoutParams ?: return
        val style = store.loadBubbleStyle()
        val density = resources.displayMetrics.density

        val hPx = (style.sizeDp * density).toInt()
        val wPx = if (style.shape == "pill") (style.sizeDp * 1.45f * density).toInt() else hPx

        params.width = wPx
        params.height = hPx
        view.alpha = style.opacity

        val cornerRadius = when (style.shape) {
            "squircle" -> (16f * density)
            else -> (hPx / 2f)
        }
        val innerCornerRadius = (cornerRadius - 2f * density).coerceAtLeast(4f * density)

        val outerBg = if (style.accent == "rainbow") {
            GradientDrawable(
                GradientDrawable.Orientation.TL_BR,
                intArrayOf(
                    Color.parseColor("#00FF99"),
                    Color.parseColor("#00CCFF"),
                    Color.parseColor("#9933FF"),
                    Color.parseColor("#FF6666"),
                    Color.parseColor("#FFF35C")
                )
            ).apply {
                shape = GradientDrawable.RECTANGLE
                this.cornerRadius = cornerRadius
            }
        } else {
            val accentColor = when (style.accent) {
                "cyan" -> Color.parseColor("#00CCFF")
                "purple" -> Color.parseColor("#9933FF")
                "coral" -> Color.parseColor("#FF6666")
                "minimal" -> Color.parseColor("#2E2E2E")
                else -> Color.parseColor("#00FF99")
            }
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                this.cornerRadius = cornerRadius
                setColor(accentColor)
            }
        }
        view.background = outerBg

        val clipContainer = view.findViewById<FrameLayout>(R.id.bubbleImageClip)
        val img = view.findViewById<ImageView>(R.id.imgBubbleCustom)
        val tv = view.findViewById<TextView>(R.id.tvBubbleLabel)
        val customBmp = store.loadCustomBubbleBitmap()

        tv.visibility = View.GONE
        img.visibility = View.VISIBLE
        if (customBmp != null) {
            img.scaleType = ImageView.ScaleType.CENTER_CROP
            img.setImageBitmap(customBmp)
        } else {
            img.scaleType = ImageView.ScaleType.FIT_CENTER
            img.setImageResource(R.drawable.ic_giflens_logo)
        }

        // Apply live zoom in / zoom out cleanly inside clipped inner container
        img.scaleX = style.imageZoom
        img.scaleY = style.imageZoom

        clipContainer.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, innerCornerRadius)
            }
        }
        clipContainer.clipToOutline = true

        runCatching { windowManager.updateViewLayout(view, params) }
    }

    override fun onDestroy() {
        isRunning = false
        bubbleViewRef = null
        bubbleView?.let { runCatching { windowManager.removeView(it) } }
        super.onDestroy()
    }
}
