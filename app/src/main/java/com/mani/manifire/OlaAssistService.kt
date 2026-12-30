package com.mani.manifire

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

class OlaAssistService : AccessibilityService() {
    companion object {
        private const val DUPLICATE_WINDOW_MS = 30_000L
    }

    private var lastKey = ""
    private var lastTapTime = 0L
    private var lastLoggedSignature = ""
    private var lastLoggedAt = 0L
    private val channelId = "ola_offer_alerts"
    private val prefs by lazy { getSharedPreferences("mani_fire", MODE_PRIVATE) }
    private var windowManager: WindowManager? = null
    private var bubble: TextView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Ola ride offer alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when an eligible ride offer cannot be accepted automatically"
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
        }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val display = resources.displayMetrics
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = prefs.getInt("bubble_x", (display.widthPixels * 0.72f).toInt()).coerceIn(0, display.widthPixels)
            y = prefs.getInt("bubble_y", 180).coerceIn(0, display.heightPixels)
        }
        view.setOnTouchListener(object : android.view.View.OnTouchListener {
            private var downRawX = 0f
            private var downRawY = 0f
            private var startX = 0
            private var startY = 0
            private var dragged = false
            private val touchSlop = ViewConfiguration.get(this@OlaAssistService).scaledTouchSlop

            override fun onTouch(v: android.view.View, event: MotionEvent): Boolean {
                val wm = windowManager ?: return false
                val lp = bubbleParams ?: params
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        downRawX = event.rawX
                        downRawY = event.rawY
                        startX = lp.x
                        startY = lp.y
                        dragged = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - downRawX).toInt()
                        val dy = (event.rawY - downRawY).toInt()
                        if (!dragged && (kotlin.math.abs(dx) > touchSlop || kotlin.math.abs(dy) > touchSlop)) dragged = true
                        if (dragged) {
                            lp.x = (startX + dx).coerceIn(0, (resources.displayMetrics.widthPixels - v.width).coerceAtLeast(0))
                            lp.y = (startY + dy).coerceIn(0, (resources.displayMetrics.heightPixels - v.height).coerceAtLeast(0))
                            try { wm.updateViewLayout(v, lp) } catch (_: Exception) { }
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (dragged) {
                            prefs.edit().putInt("bubble_x", lp.x).putInt("bubble_y", lp.y).apply()
                        } else {
                            val next = !prefs.getBoolean("monitor_on", false)
                            prefs.edit().putBoolean("monitor_on", next).apply()
                            refreshBubble()
                            Toast.makeText(
                                this@OlaAssistService,
                                if (next) "Mani Fire ON" else "Mani Fire OFF",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        return true
                    }
                    MotionEvent.ACTION_CANCEL -> return true
                }
                return true
            }
        })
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
        if (!prefs.getBoolean("monitor_on", false) || event == null) return

        // Read offer details only from the five explicitly selected driver apps.
        val packageName = event.packageName?.toString() ?: "(unknown package)"
        val appName = when (packageName) {
            "com.olacabs.oladriver" -> "Ola"
            "com.rapido.rider" -> "Rapido"
            "com.ind.redtaxi.driverapp" -> "RedTaxi"
            "com.ubercab.driver" -> "Uber"
            "com.vaigaimeter.vaigaimeterauto" -> "Vaigai Meter"
            else -> return
        }
        val prefKey = when (appName) {
            "Ola" -> "app_ola"
            "Rapido" -> "app_rapido"
            "RedTaxi" -> "app_redtaxi"
            "Uber" -> "app_uber"
            else -> "app_vaigai"
        }
        if (!prefs.getBoolean(prefKey, true)) return
        // Never read Mani Fire's own foreground screen. Read only a window owned by
        // the driver app that raised this event, and require a real Accept control.
        val root = try {
            windows.firstOrNull { window ->
                try { window.root?.packageName?.toString() == packageName } catch (_: Exception) { false }
            }?.root
        } catch (_: Exception) {
            null
        }
        val eventText = event.text.joinToString(" ").trim().take(300)
        if (root == null) {
            prefs.edit().putString(
                "diagnostic_last_failure",
                "App: $appName\nReason: APP_WINDOW_NOT_FOUND\nDetails: No accessibility window matched the event package.\nEvent text: $eventText\nTime: ${System.currentTimeMillis()}"
            ).apply()
            return
        }
        if (!hasAcceptButton(root, 0)) {
            val visibleText = StringBuilder()
            collectText(root, visibleText, 0)
            prefs.edit().putString(
                "diagnostic_last_failure",
                "App: $appName\nReason: ACCEPT_BUTTON_NOT_FOUND\nDetails: Matching app window found, but ACCEPT / ஏற்றுக்கொள் was not present.\nWindow text: ${visibleText.toString().trim().replace(Regex("\\s+"), " ").take(300)}\nEvent text: $eventText\nTime: ${System.currentTimeMillis()}"
            ).apply()
            return
        }

        val details = StringBuilder()
        collectText(root, details, 0)
        val summary = details.toString().trim()
            .replace(Regex("\\s+"), " ")
            .take(700)
        val className = event.className?.toString() ?: "(unknown window)"
        val accessibilityTree = if (appName == "Ola") dumpAccessibilityTree(root) else "Node details are captured for Ola only."
        val fare = findFareAmount(summary)
        val distanceKm = findDistanceKm(summary)
        val minimumFare = prefs.getInt("minimum_fare", 0).coerceAtLeast(0)
        val minimumKm = prefs.getFloat("vaigai_min_km", 5f).coerceAtLeast(0.1f)
        val eligible = if (appName == "Vaigai Meter") distanceKm != null && distanceKm > minimumKm
            else fare != null && fare >= minimumFare
        var acceptResult = "Auto-accept: not attempted"
        var preservePreviousDiagnostic = false
        if (eligible) {
            val nowElapsed = SystemClock.elapsedRealtime()
            val nowWall = System.currentTimeMillis()
            val offerValue = if (appName == "Vaigai Meter") (distanceKm!! * 100).toInt() else fare!!
            val pickupAddress = extractOfferLocation(summary, "pickup")
            val dropAddress = extractOfferLocation(summary, "drop")
            val key = "$packageName|$offerValue|$pickupAddress|$dropAddress"

            if (key == lastKey && nowElapsed - lastTapTime < DUPLICATE_WINDOW_MS) {
                acceptResult = "Auto-accept: duplicate offer ignored (previous successful tap retained)"
                preservePreviousDiagnostic = true
            } else {
                val tapped = clickAcceptButton(root, 0)
                if (tapped) {
                    lastKey = key
                    lastTapTime = nowElapsed
                    acceptResult = "Auto-accept: ACCEPT / ஏற்றுக்கொள் tapped"
                    recordRide(appName, fare, distanceKm, true, nowWall, key)
                } else {
                    acceptResult = "Eligible offer, but ACCEPT / ஏற்றுக்கொள் button not found/clickable"
                    recordRide(appName, fare, distanceKm, false, nowWall, key)
                }
            }
        } else {
            acceptResult = if (appName == "Vaigai Meter") "Vaigai distance not above $minimumKm KM" else "Fare below ₹$minimumFare or not found"
        }
        if (!preservePreviousDiagnostic) {
            prefs.edit().putString("diagnostic_last_event", "App: $appName\nPackage: $packageName\nDetected fare: \${fare?.let { "₹$it" } ?: "not found"}\nMinimum fare: ₹$minimumFare\n$acceptResult\nWindow: $className\nEvent type: \${event.eventType}\nText: \${if (summary.isBlank()) "(no readable text)" else summary}\nAccessibility nodes:\n$accessibilityTree\nTime: \${System.currentTimeMillis()}").apply()
        }

    private fun recordRide(appName: String, fare: Int?, distanceKm: Float?, accepted: Boolean, timestamp: Long, signature: String) {
        if (signature == lastLoggedSignature && timestamp - lastLoggedAt < OFFER_DEBOUNCE_MS) return
        lastLoggedSignature = signature
        lastLoggedAt = timestamp
        try {
            val history = JSONArray(prefs.getString("ride_history_json", "[]") ?: "[]")
            val item = JSONObject().apply {
                put("app", appName)
                put("fare", fare ?: JSONObject.NULL)
                put("km", distanceKm ?: JSONObject.NULL)
                put("status", if (accepted) "ACCEPT_TAPPED" else "MISSED")
                put("time", timestamp)
            }
            val updated = JSONArray()
            updated.put(item)
            val start = (history.length() - 99).coerceAtLeast(0)
            for (i in start until history.length()) updated.put(history.getJSONObject(i))
            prefs.edit().putString("ride_history_json", updated.toString()).apply()
        } catch (_: Exception) { }
    }

    private fun hasAcceptButton(node: AccessibilityNodeInfo?, depth: Int): Boolean {
        if (node == null || depth > 20) return false
        val label = (node.text?.toString() ?: node.contentDescription?.toString() ?: "").trim()
        if (label.equals("ACCEPT", ignoreCase = true) ||
            label.equals("ஏற்றுக்கொள்", ignoreCase = true)
        ) return true
        for (i in 0 until node.childCount) {
            if (hasAcceptButton(node.getChild(i), depth + 1)) return true
        }
        return false
    }

    private fun clickAcceptButton(node: AccessibilityNodeInfo?, depth: Int): Boolean {
        if (node == null || depth > 20) return false

        val label = (node.text?.toString() ?: node.contentDescription?.toString() ?: "")
            .trim()
        if (label.equals("ACCEPT", ignoreCase = true) || label.equals("ஏற்றுக்கொள்", ignoreCase = true)) {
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

    // Read-only diagnostic snapshot of the visible Ola accessibility tree.
    // This does not click controls or send data off the device.
    private fun dumpAccessibilityTree(root: AccessibilityNodeInfo?): String {
        if (root == null) return "(rootInActiveWindow is null)"
        val out = StringBuilder()
        var count = 0
        fun visit(node: AccessibilityNodeInfo?, depth: Int) {
            if (node == null || depth > 12 || count >= 80) return
            count++
            val indent = "  ".repeat(depth.coerceAtMost(8))
            val textValue = node.text?.toString()?.replace(Regex("\\s+"), " ")?.take(90).orEmpty()
            val description = node.contentDescription?.toString()?.replace(Regex("\\s+"), " ")?.take(90).orEmpty()
            val viewId = try { node.viewIdResourceName.orEmpty() } catch (_: Exception) { "" }
            val bounds = Rect()
            try { node.getBoundsInScreen(bounds) } catch (_: Exception) { }
            val classValue = node.className?.toString()?.substringAfterLast('.') ?: "?"
            out.append(indent)
                .append("class=").append(classValue)
                .append(" | text=").append(if (textValue.isBlank()) "-" else textValue)
                .append(" | desc=").append(if (description.isBlank()) "-" else description)
                .append(" | id=").append(if (viewId.isBlank()) "-" else viewId)
                .append(" | clickable=").append(node.isClickable)
                .append(" | enabled=").append(node.isEnabled)
                .append(" | bounds=[").append(bounds.left).append(",").append(bounds.top).append(",").append(bounds.right).append(",").append(bounds.bottom).append("]")
                .append("\n")
            for (i in 0 until node.childCount) {
                if (count >= 80) break
                try { visit(node.getChild(i), depth + 1) } catch (_: Exception) { }
            }
        }
        try { visit(root, 0) } catch (e: Exception) {
            out.append("Tree read error: ").append(e.javaClass.simpleName)
        }
        if (count >= 80) out.append("... node limit reached")
        return out.toString().take(9000)
    }

    private fun extractOfferLocation(source: String, kind: String): String {
        val pattern = if (kind == "pickup") {
            Regex("(?:pickup|pick\\s*up|from)\\s*[:\\-]?\\s*(.{3,100}?)(?=\\s+(?:drop|to|fare|₹|Rs\\.?|INR)\\b|$)", RegexOption.IGNORE_CASE)
        } else {
            Regex("(?:drop|to)\\s*[:\\-]?\\s*(.{3,100}?)(?=\\s+(?:pickup|pick\\s*up|fare|₹|Rs\\.?|INR)\\b|$)", RegexOption.IGNORE_CASE)
        }
        return pattern.find(source)?.groupValues?.getOrNull(1)?.trim()?.replace(Regex("\\s+"), " ") ?: ""
    }

    private fun findDistanceKm(source: String): Float? {
        val regex = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*(?:km|kms|கி\\.?மீ\\.?|கிலோமீட்டர்)", RegexOption.IGNORE_CASE)
        return regex.find(source)?.groupValues?.getOrNull(1)?.toFloatOrNull()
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
            .setContentText("Eligible offer found, but the ACCEPT control was not accessible. Please review and accept manually.")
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
        bubbleParams = null
        super.onDestroy()
    }
}