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
    private var lastAlertAt = 0L
    private var lastAlertAmount = -1
    private val channelId = "ola_offer_alerts"
    private val prefs by lazy { getSharedPreferences("mani_fire", MODE_PRIVATE) }
    private var windowManager: WindowManager? = null
    private var bubble: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "Ola ride offer alerts", NotificationManager.IMPORTANCE_HIGH)
                .apply { description = "Alerts for accessible Ola offers of ₹100 or more"; enableVibration(true) }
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
                Toast.makeText(this@OlaAssistService, if (next) "Mani Fire ON" else "Mani Fire OFF", Toast.LENGTH_SHORT).show()
            }
        }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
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
            bubbleParams = params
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
        if (!prefs.getBoolean("monitor_on", false)) return
        if (event?.packageName?.toString() != "com.olacabs.oladriver") return
        val root = rootInActiveWindow ?: return
        val text = StringBuilder()
        collectText(root, text, 0)
        val amount = findHighestRupeeAmount(text.toString()) ?: return
        if (amount < 100) return
        val now = System.currentTimeMillis()
        if (amount == lastAlertAmount && now - lastAlertAt < 12_000) return
        lastAlertAmount = amount
        lastAlertAt = now
        sendOfferAlert(amount)
    }

    private fun sendOfferAlert(amount: Int) {
        val manager = getSystemService(NotificationManager::class.java)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, channelId)
            else @Suppress("DEPRECATION") Notification.Builder(this)
        val notification = builder.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Ola offer detected: ₹$amount")
            .setContentText("₹100+ offer found. Review the trip and tap Accept yourself.")
            .setAutoCancel(true).build()
        try {
            manager.notify(1001, notification)
        } catch (_: SecurityException) {
            Toast.makeText(this, "Ola offer detected: ₹$amount — review and accept manually", Toast.LENGTH_LONG).show()
        }
    }

    private fun collectText(node: AccessibilityNodeInfo?, out: StringBuilder, depth: Int) {
        if (node == null || depth > 18) return
        node.text?.let { out.append(it).append(' ') }
        node.contentDescription?.let { out.append(it).append(' ') }
        for (i in 0 until node.childCount) collectText(node.getChild(i), out, depth + 1)
    }

    private fun findHighestRupeeAmount(source: String): Int? {
        val regex = Regex("(?:₹|Rs\\.?\\s*|INR\\s*)([0-9]{2,5})", RegexOption.IGNORE_CASE)
        return regex.findAll(source).mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }.maxOrNull()
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        try { bubble?.let { windowManager?.removeView(it) } } catch (_: Exception) { }
        bubble = null
        super.onDestroy()
    }
}