package com.mani.manifire

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.graphics.PixelFormat
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import android.widget.Toast

class OlaAssistService : AccessibilityService() {
    companion object {
        private const val DEFAULT_MINIMUM_FARE = 80
        private const val OFFER_DEBOUNCE_MS = 12_000L
    }

    private var lastActionAt = 0L
    private var lastActionAmount = -1
    private val channelId = "ola_offer_alerts"
    private val prefs by lazy { getSharedPreferences("mani_fire", MODE_PRIVATE) }
    private var windowManager: WindowManager? = null
    private var bubble: TextView? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Ola ride offer alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when an Ola offer of ₹80 or more cannot be accepted automatically"
                enableVibration(true)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        createBubbleIfAllowed()
        refreshBubble()
    }

    private fun createBubbleIfAllowed() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || !Settings.canDrawOverlays(this)) return
        if (bubble != null) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val view = TextView(this).apply {
            text = "MF\nOFF"
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(0xFF555555.toInt())
            setPadding(18, 14, 18, 14)
            setOnClickListener {
                val next = !prefs.getBoolean("monitor_on", false)
                prefs.edit().putBoolean("monitor_on", next).apply()
                refreshBubble()
                Toast.makeText(
                    this@OlaAssistService,
                    if (next) "Mani Fire ON" else "Mani Fire OFF",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = 24
            y = 180
        }
        try {
            windowManager?.addView(view, params)
            bubble = view
        } catch (_: Exception) { }
    }

    private fun refreshBubble() {
        val enabled = prefs.getBoolean("monitor_on", false)
        bubble?.apply {
            text = if (enabled) "MF\nON" else "MF\nOFF"
            setBackgroundColor(if (enabled) 0xFF16833B.toInt() else 0xFF555555.toInt())
            visibility = android.view.View.VISIBLE
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        refreshBubble()
        if (!prefs.getBoolean("monitor_on", false) || event == null) return

        // Diagnostic-only: read fares from selected driver apps. Never taps ACCEPT.
        val packageName = event.packageName?.toString() ?: "(unknown package)"
        val appName = when (packageName) {
            "com.olacabs.oladriver" -> "Ola"
            "com.rapido.rider" -> "Rapido"
            "com.ind.redtaxi.driverapp" -> "RedTaxi"
            else -> return
        }
        val prefKey = when (packageName) {
            "com.rapido.rider" -> "app_rapido"
            "com.ind.redtaxi.driverapp" -> "app_redtaxi"
            else -> "app_ola"
        }
        if (!prefs.getBoolean(prefKey, true)) return
        val details = StringBuilder()
        event.text.forEach { details.append(it).append(' ') }
        val root = rootInActiveWindow
        if (root != null) collectText(root, details, 0)

        val summary = details.toString().trim()
            .replace(Regex("\\s+"), " ")
            .take(700)
        val className = event.className?.toString() ?: "(unknown window)"
        val fare = findFareAmount(summary)
        val minimumFare = prefs.getInt("minimum_fare", DEFAULT_MINIMUM_FARE).coerceAtLeast(1)
        var acceptResult = "Auto-accept: not attempted"
        if ((appName == "Rapido" || appName == "RedTaxi") && fare != null && fare >= minimumFare) {
            val now = System.currentTimeMillis()
            if (now - lastActionAt >= OFFER_DEBOUNCE_MS || fare != lastActionAmount) {
                if (clickAcceptButton(root, 0)) {
                    lastActionAt = now
                    lastActionAmount = fare
                    acceptResult = "Auto-accept: ACCEPT tapped"
                } else acceptResult = "Auto-accept: ACCEPT button not found/clickable"
            } else acceptResult = "Auto-accept: duplicate offer ignored"
        } else if (appName == "Ola") acceptResult = "Ola: diagnostic only (no auto-tap)"
        else if (fare != null) acceptResult = "Below minimum fare ₹$minimumFare"
        prefs.edit().putString("diagnostic_last_event", "App: $appName\\nPackage: $packageName\\nDetected fare: ${fare?.let { "₹$it" } ?: "not found"}\\nMinimum fare: ₹$minimumFare\\n$acceptResult\\nWindow: $className\\nEvent type: ${event.eventType}\\nText: ${if (summary.isBlank()) "(no readable text)" else summary}\\nTime: ${System.currentTimeMillis()}").apply()
    }

    private fun clickAcceptButton(node: AccessibilityNodeInfo?, depth: Int): Boolean {
        if (node == null || depth > 20) return false

        val label = (node.text?.toString() ?: node.contentDescription?.toString() ?: "")
            .trim()
        if (label.equals("ACCEPT", ignoreCase = true)) {
            var target: AccessibilityNodeInfo? = node
            var parentDepth = 0
            while (target != null && parentDepth <= 5) {
                if (target.isClickable &&
                    target.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                ) return true
                target = target.parent
                parentDepth++
            }
        }

        for (i in 0 until node.childCount) {
            if (clickAcceptButton(node.getChild(i), depth + 1)) return true
        }
        return false
    }

    private fun sendOfferAlert(amount: Int) {
        val manager = getSystemService(NotificationManager::class.java)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, channelId)
        else
            @Suppress("DEPRECATION") Notification.Builder(this)
        val notification = builder
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Ola offer detected: ₹$amount")
            .setContentText("₹80+ offer found, but the ACCEPT control was not accessible. Please review and accept manually.")
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(1001, notification)
        } catch (_: SecurityException) {
            Toast.makeText(
                this,
                "Ola offer ₹$amount found, but ACCEPT was not accessible",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun collectText(node: AccessibilityNodeInfo?, out: StringBuilder, depth: Int) {
        if (node == null || depth > 20) return
        node.text?.let { out.append(it).append(' ') }
        node.contentDescription?.let { out.append(it).append(' ') }
        for (i in 0 until node.childCount) {
            collectText(node.getChild(i), out, depth + 1)
        }
    }

    private fun findFareAmount(source: String): Int? {
        // The first rupee amount is the displayed trip fare; later amounts may be per-km rates.
        val regex = Regex("(?:₹|Rs\\.?\\s*|INR\\s*)([0-9]{2,5})", RegexOption.IGNORE_CASE)
        return regex.find(source)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        try {
            bubble?.let { windowManager?.removeView(it) }
        } catch (_: Exception) { }
        bubble = null
        super.onDestroy()
    }
}