package com.mani.manifire

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("mani_fire", MODE_PRIVATE) }
    private lateinit var status: TextView
    private lateinit var toggle: Button
    private lateinit var diagnostic: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestAlertPermission()
        buildScreen()
        refreshState()
    }

    private fun buildScreen() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(24, 28, 24, 28)
        }
        layout.addView(TextView(this).apply {
            text = "MANI FIRE\nOla Offer Helper\nMinimum fare: ₹80"
            textSize = 23f
            gravity = Gravity.CENTER
        })
        status = TextView(this).apply {
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(8, 24, 8, 24)
        }
        layout.addView(status)
        diagnostic = TextView(this).apply {
            textSize = 13f
            setPadding(8, 12, 8, 12)
            text = "Popup diagnostic: waiting for Android events..."
        }
        layout.addView(diagnostic)
        layout.addView(Button(this).apply {
            text = "Refresh diagnostic"
            setOnClickListener { refreshState() }
        })
        toggle = Button(this)
        toggle.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Please allow Display over other apps first", Toast.LENGTH_LONG).show()
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                return@setOnClickListener
            }
            val enabled = !prefs.getBoolean("monitor_on", false)
            prefs.edit().putBoolean("monitor_on", enabled).apply()
            refreshState()
        }
        layout.addView(toggle)
        layout.addView(Button(this).apply {
            text = "Allow Floating Bubble"
            setOnClickListener {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this@MainActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } else {
                    Toast.makeText(this@MainActivity, "Floating permission already allowed", Toast.LENGTH_SHORT).show()
                }
            }
        })
        layout.addView(Button(this).apply {
            text = "Enable Accessibility"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })
        layout.addView(Button(this).apply {
            text = "Open Ola"
            setOnClickListener {
                val launch = packageManager.getLaunchIntentForPackage("com.olacabs.oladriver")
                if (launch != null) {
                    try { startActivity(launch) } catch (_: ActivityNotFoundException) { openOlaStore() }
                } else openOlaStore()
            }
        })
        layout.addView(TextView(this).apply {
            text = "\nWhen ON, Mani Fire checks Ola offers and attempts to tap the visible ACCEPT control for fares of ₹80 or more. If Ola does not expose that control to Android Accessibility, it sends an alert for manual acceptance. The floating bubble switches monitoring OFF."
            textSize = 14f
            gravity = Gravity.CENTER
        })
        setContentView(layout)
    }

    private fun refreshState() {
        val enabled = prefs.getBoolean("monitor_on", false)
        toggle.text = if (enabled) "TURN OFF" else "TURN ON"
        status.text = if (enabled) "STATUS: ON  •  Diagnostic mode (no auto-tap)" else "STATUS: OFF  •  Monitoring paused"
        diagnostic.text = prefs.getString("diagnostic_last_event", "Popup diagnostic: waiting for Android events...")
    }

    override fun onResume() {
        super.onResume()
        if (::toggle.isInitialized) refreshState()
    }

    private fun requestAlertPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
    }

    private fun openOlaStore() {
        Toast.makeText(this, "Ola Driver app not found. Opening Play Store.", Toast.LENGTH_LONG).show()
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=com.olacabs.oladriver")))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=com.olacabs.oladriver")))
        }
    }
}