package com.mani.manifire

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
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
    private var lastAutoAcceptAt = 0L
    private var lastAutoAcceptAmount = -1
    private val channelId = "ola_offer_alerts"
    private val minimumFare = 100
    private val autoAcceptCooldownMs = 15_000L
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
                Toast.makeText(this@OlaAssistService, if (next) "Mani Fire AUTO ACCEPT ON" else "Mani Fire OFF", Toast.LENGTH_SHORT).show()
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
            text = if (enabled) "MF\nAUTO" else "MF\nOFF"
            setBackgroundColor(if (enabled) 0xFF16833B.toInt() else 0xFF555555.toInt())
            visibility = android.view.View.VISIBLE
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        refreshBubble()
        if (!prefs.getBoolean("monitor_on", false)) return
        if (event?.packageName?.toString() != "com.olacabs.oladriver") return

        val root = rootInActiveWindow ?: return
        val screenText = StringBuilder()
        collectText(root, screenText, 0)
        val amount = findHighestRupeeAmount(screenText.toString()) ?: return
        if (amount < minimumFare) return

        val now = System.currentTimeMillis()
        if (amount == lastAutoAcceptAmount && now - lastAutoAcceptAt < autoAcceptCooldownMs) return

        val acceptNode = findAcceptNode(root, 0) ?: run {
            if (amount != lastAlertAmount || now - lastAlertAt >= 12_000L) {
                lastAlertAmount = amount
                lastAlertAt = now
                sendOfferAlert(amount)
            }
            return
        }

        attemptAccept(acceptNode, amount, now)
    }

    private fun findAcceptNode(node: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
        if (node == null || depth > 22 || !node.isVisibleToUser || !node.isEnabled) return null

        val label = buildString {
            node.text?.let { append(it).append(' ') }
            node.contentDescription?.let { append(it) }
        }.trim()

        if (label.contains(Regex("\\baccept\\b", RegexOption.IGNORE_CASE))) return node

        for (i in 0 until node.childCount) {
            val found = findAcceptNode(node.getChild(i), depth + 1)
            if (found != null) return found
        }
        return null
    }

    private fun attemptAccept(target: AccessibilityNodeInfo, amount: Int, now: Long) {
        // First use the app's exposed accessibility click action.
        if (target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            lastAutoAcceptAt = now
            lastAutoAcceptAmount = amount
            Toast.makeText(this, "Mani Fire: ₹$amount — Accept tap sent", Toast.LENGTH_SHORT).show()
            return
        }

        // Some app layouts expose the label but put click handling on a parent.
        var clickableParent: AccessibilityNodeInfo? = target.parent
        repeat(5) {
            if (clickableParent != null && clickableParent!!.isEnabled &&
                clickableParent!!.isClickable &&
                clickableParent!!.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                lastAutoAcceptAt = now
                lastAutoAcceptAmount = amount
                Toast.makeText(this, "Mani Fire: ₹$amount — Accept clicked", Toast.LENGTH_SHORT).show()
                return
            }
            clickableParent = clickableParent?.parent
        }

        // Last Accessibility-only fallback: tap the center of the labelled Accept control.
        val bounds = Rect()
        target.getBoundsInScreen(bounds)
        if (bounds.width() <= 0 || bounds.height() <= 0) {
            sendOfferAlert(amount)
            return
        }

        val path = Path().apply {
            moveTo(bounds.exactCenterX(), bounds.exactCenterY())
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 100))
            .build()

        lastAutoAcceptAt = now
        lastAutoAcceptAmount = amount
        val dispatched = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                Toast.makeText(this@OlaAssistService, "Mani Fire: ₹$amount — Accept gesture sent", Toast.LENGTH_SHORT).show()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                Toast.makeText(this@OlaAssistService, "Accept gesture cancelled. Please check Ola manually.", Toast.LENGTH_LONG).show()
            }
        }, null)

        if (!dispatched) {
            lastAutoAcceptAt = 0L
            lastAutoAcceptAmount = -1
            sendOfferAlert(amount)
        }
    }

    private fun sendOfferAlert(amount: Int) {
        val manager = getSystemService(NotificationManager::class.java)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, channelId)
            else @Suppress("DEPRECATION") Notification.Builder(this)
        val notification = builder.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Ola offer detected: ₹$amount")
            .setContentText("No usable Accept control was found. Please review and accept manually.")
            .setAutoCancel(true).build()
        try {
            manager.notify(1001, notification)
        } catch (_: SecurityException) {
            Toast.makeText(this, "Ola offer ₹$amount detected — please review manually", Toast.LENGTH_LONG).show()
        }
    }

    private fun collectText(node: AccessibilityNodeInfo?, out: StringBuilder, depth: Int) {
        if (node == null || depth > 22) return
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
