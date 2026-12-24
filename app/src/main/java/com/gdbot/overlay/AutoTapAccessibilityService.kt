package com.gdbot.overlay

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent

class AutoTapAccessibilityService : AccessibilityService() {

    @Volatile
    private var lastTapElapsedMs: Long = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not used; gestures are dispatched on demand by OverlayBotService.
    }

    override fun onInterrupt() {
        // Required override.
    }

    override fun onDestroy() {
        if (instance === this) {
            instance = null
        }
        super.onDestroy()
    }

    /**
     * Dispatches a single tap or press-and-hold gesture at (x, y).
     * @param durationMs Hold length in ms (40-50 ms for cube jump, longer for ship/wave).
     * @param minGapMs Minimum cooldown between consecutive dispatches.
     */
    fun performTap(x: Float, y: Float, durationMs: Long = 45L, minGapMs: Long = 80L): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (now - lastTapElapsedMs < minGapMs) return false
        lastTapElapsedMs = now

        val clampedDuration = durationMs.coerceIn(20L, 4000L)
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, clampedDuration)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    companion object {
        @Volatile
        var instance: AutoTapAccessibilityService? = null
    }
}
