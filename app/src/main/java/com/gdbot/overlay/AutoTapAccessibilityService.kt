package com.gdbot.overlay

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent

class AutoTapAccessibilityService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())

    @Volatile
    private var lastTapElapsedMs: Long = 0L

    @Volatile
    var isHolding: Boolean = false
        private set

    private var activeHoldStroke: GestureDescription.StrokeDescription? = null
    private var holdX: Float = 0f
    private var holdY: Float = 0f

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Gestures are triggered directly by OverlayBotService.
    }

    override fun onInterrupt() {
        stopHold()
    }

    override fun onDestroy() {
        stopHold()
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    /** Single tap or timed press-and-hold. */
    fun performTap(
        x: Float,
        y: Float,
        durationMs: Long = 45L,
        minGapMs: Long = 40L,
        onDispatched: (() -> Unit)? = null
    ): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastTapElapsedMs < minGapMs) return false
        lastTapElapsedMs = now

        val clampedDuration = durationMs.coerceIn(20L, 4000L)
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, clampedDuration)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        val ok = dispatchGesture(gesture, null, null)
        if (ok) onDispatched?.invoke()
        return ok
    }

    /** Rapid double-click (two taps separated by gapMs) for double-orb / UFO jumps. */
    fun performDoubleTap(
        x: Float,
        y: Float,
        tapDurationMs: Long = 40L,
        gapMs: Long = 125L,
        onDispatched: (() -> Unit)? = null
    ): Boolean {
        val firstOk = performTap(x, y, durationMs = tapDurationMs, minGapMs = 15L, onDispatched = onDispatched)
        if (!firstOk) return false
        handler.postDelayed({
            performTap(x, y, durationMs = tapDurationMs, minGapMs = 15L, onDispatched = onDispatched)
        }, gapMs)
        return true
    }

    /**
     * Starts a seamless continuous press-and-hold ("one click and hold") using Android 8+
     * StrokeDescription continuation so the virtual finger never lifts until stopHold() is called.
     */
    fun startHold(x: Float, y: Float): Boolean {
        if (isHolding) return true
        isHolding = true
        holdX = x
        holdY = y

        val path = Path().apply { moveTo(x, y) }
        val firstStroke = GestureDescription.StrokeDescription(path, 0L, 350L, true)
        activeHoldStroke = firstStroke
        return dispatchHoldSegment(firstStroke)
    }

    private fun dispatchHoldSegment(stroke: GestureDescription.StrokeDescription): Boolean {
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                val current = activeHoldStroke ?: return
                val path = Path().apply { moveTo(holdX, holdY) }
                if (isHolding) {
                    val next = current.continueStroke(path, 0L, 350L, true)
                    activeHoldStroke = next
                    dispatchHoldSegment(next)
                } else {
                    // Release cleanly without leaving the finger stuck down.
                    val release = current.continueStroke(path, 0L, 25L, false)
                    activeHoldStroke = null
                    dispatchGesture(GestureDescription.Builder().addStroke(release).build(), null, null)
                }
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                isHolding = false
                activeHoldStroke = null
            }
        }, handler)
    }

    fun stopHold() {
        isHolding = false
    }

    companion object {
        @Volatile
        var instance: AutoTapAccessibilityService? = null
    }
}
