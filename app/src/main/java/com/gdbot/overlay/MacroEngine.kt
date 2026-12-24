package com.gdbot.overlay

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class TapEvent(
    val offsetMs: Long,
    val durationMs: Long
)

class MacroEngine(private val context: Context) {

    private val handler = Handler(Looper.getMainLooper())
    private val events = mutableListOf<TapEvent>()

    private var recordStartMs: Long = 0L
    private var currentPressDownMs: Long = -1L

    var isRecording: Boolean = false
        private set

    var isPlaying: Boolean = false
        private set

    init {
        loadFromDisk()
    }

    fun eventCount(): Int = events.size

    fun startRecording() {
        stopPlayback()
        events.clear()
        recordStartMs = SystemClock.elapsedRealtime()
        currentPressDownMs = -1L
        isRecording = true
    }

    fun onPadDown() {
        if (!isRecording) return
        currentPressDownMs = SystemClock.elapsedRealtime()
    }

    fun onPadUp(): Int {
        if (!isRecording || currentPressDownMs < 0L) return events.size
        val now = SystemClock.elapsedRealtime()
        val offset = (currentPressDownMs - recordStartMs).coerceAtLeast(0L)
        val duration = (now - currentPressDownMs).coerceIn(30L, 4000L)
        events.add(TapEvent(offsetMs = offset, durationMs = duration))
        currentPressDownMs = -1L
        return events.size
    }

    fun stopRecording() {
        if (!isRecording) return
        isRecording = false
        currentPressDownMs = -1L
        saveToDisk()
    }

    fun startPlayback(
        tapXProvider: () -> Float,
        tapYProvider: () -> Float,
        onTapFired: () -> Unit,
        onFinished: () -> Unit
    ) {
        if (events.isEmpty()) {
            onFinished()
            return
        }
        stopPlayback()
        isPlaying = true

        val sorted = events.sortedBy { it.offsetMs }
        for (evt in sorted) {
            handler.postDelayed({
                if (isPlaying) {
                    AutoTapAccessibilityService.instance?.performTap(
                        x = tapXProvider(),
                        y = tapYProvider(),
                        durationMs = evt.durationMs,
                        minGapMs = 15L,
                        onDispatched = onTapFired
                    )
                }
            }, evt.offsetMs)
        }

        val totalDuration = (sorted.last().offsetMs + sorted.last().durationMs + 250L)
        handler.postDelayed({
            isPlaying = false
            onFinished()
        }, totalDuration)
    }

    fun stopPlayback() {
        isPlaying = false
        handler.removeCallbacksAndMessages(null)
    }

    private fun macroFile(): File = File(context.filesDir, "gd_macro_latest.json")

    private fun saveToDisk() {
        try {
            val arr = JSONArray()
            for (e in events) {
                arr.put(JSONObject().apply {
                    put("offsetMs", e.offsetMs)
                    put("durationMs", e.durationMs)
                })
            }
            macroFile().writeText(arr.toString(2))
        } catch (_: Exception) {
        }
    }

    private fun loadFromDisk() {
        try {
            val file = macroFile()
            if (!file.exists()) return
            val arr = JSONArray(file.readText())
            events.clear()
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                events.add(
                    TapEvent(
                        offsetMs = obj.getLong("offsetMs"),
                        durationMs = obj.getLong("durationMs")
                    )
                )
            }
        } catch (_: Exception) {
        }
    }
}
