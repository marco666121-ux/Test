package com.gdbot.overlay

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var tvOverlayStatus: TextView
    private lateinit var tvAccessibilityStatus: TextView

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(this, OverlayBotService::class.java).apply {
                action = OverlayBotService.ACTION_START_WITH_VISION
                putExtra(OverlayBotService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(OverlayBotService.EXTRA_RESULT_DATA, result.data)
            }
            launchService(serviceIntent)
        } else {
            Toast.makeText(this, "Screen capture denied. You can still use Controls Only mode.", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvOverlayStatus = findViewById(R.id.tvOverlayStatus)
        tvAccessibilityStatus = findViewById(R.id.tvAccessibilityStatus)

        findViewById<Button>(R.id.btnGrantOverlay).setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        findViewById<Button>(R.id.btnEnableAccessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        findViewById<Button>(R.id.btnLaunchOverlay).setOnClickListener {
            if (!verifyPrerequisites()) return@setOnClickListener
            val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
        }

        findViewById<Button>(R.id.btnLaunchControlsOnly).setOnClickListener {
            if (!verifyPrerequisites()) return@setOnClickListener
            val serviceIntent = Intent(this, OverlayBotService::class.java).apply {
                action = OverlayBotService.ACTION_START_CONTROLS_ONLY
            }
            launchService(serviceIntent)
        }

        findViewById<Button>(R.id.btnStopOverlay).setOnClickListener {
            stopService(Intent(this, OverlayBotService::class.java))
            Toast.makeText(this, "Overlay bot stopped.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun verifyPrerequisites(): Boolean {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Step 1: Grant Overlay permission first.", Toast.LENGTH_SHORT).show()
            return false
        }
        if (AutoTapAccessibilityService.instance == null) {
            Toast.makeText(this, "Step 2: Turn ON GD Overlay Bot in Accessibility settings.", Toast.LENGTH_LONG).show()
            return false
        }
        return true
    }

    private fun launchService(intent: Intent) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent)
        } else {
            startService(intent)
        }
        Toast.makeText(this, "Floating bot ready! Open Geometry Dash.", Toast.LENGTH_SHORT).show()
        moveTaskToBack(true)
    }

    override fun onResume() {
        super.onResume()
        refreshPermissionStatus()
    }

    private fun refreshPermissionStatus() {
        val overlayOk = Settings.canDrawOverlays(this)
        val accessibilityOk = AutoTapAccessibilityService.instance != null

        tvOverlayStatus.text = if (overlayOk) {
            "1. Overlay Permission: GRANTED"
        } else {
            "1. Overlay Permission: NOT GRANTED"
        }

        tvAccessibilityStatus.text = if (accessibilityOk) {
            "2. Accessibility Auto-Tap: ENABLED"
        } else {
            "2. Accessibility Auto-Tap: DISABLED (Required to touch screen)"
        }
    }
}
