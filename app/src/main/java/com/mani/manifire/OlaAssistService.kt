package com.mani.manifire

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.Path
import android.accessibilityservice.GestureDescription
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


object RideRules {
    val allowedPackages = setOf(
        "com.rapido.rider",
        "com.ind.redtaxi.driverapp",
        "com.ubercab.driver",
        "com.vaigaimeter.vaigaimeterauto"
    )

    private const val NUM = """(\d+(?:\.\d+)?)"""
    private const val KM = """\s*(?:kms?\b|கி\.?மீ\.?|கிலோமீட்டர்)"""

    private val patterns = listOf(
        // Vaigai: "3.6 km 1.1 km" (pickup, trip)
        Regex("$NUM$KM\\s+$NUM$KM", RegexOption.IGNORE_CASE) to 2,
        Regex("\\b(?:drop|trip)\\s*[:\\-]?\\s*$NUM$KM", RegexOption.IGNORE_CASE) to 1,
        Regex("$NUM$KM\\s*(?:trip|drop)\\b", RegexOption.IGNORE_CASE) to 1
    )

    /** Trip distance தெரியவில்லை என்றால் null; அப்போது தட்டக்கூடாது. */
    fun tripKm(text: String): Float? {
        for ((regex, group) in patterns) {
            val km = regex.find(text)?.groupValues?.get(group)?.toFloatOrNull()
            if (km != null) return km
        }
        return null
    }

    private val acceptLabel = Regex(
        """^(?:ஏற்றுக்கொள்|(?:accept|i'?m interested|confirm|match)(?![a-z]))""",
        RegexOption.IGNORE_CASE
    )

    fun isAcceptLabel(label: String): Boolean {
        val s = label.trim().replace("’", "'")
        return acceptLabel.containsMatchIn(s) && !s.startsWith("accept in", ignoreCase = true)
    }
}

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
    private val prefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "monitor_on") refreshBubble()
    }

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
        prefs.registerOnSharedPreferenceChangeListener(prefsListener)
        refreshBubble()
    }

    private fun createBubbleIfAllowed() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || !Settings.canDrawOverlays(this)) return
        if (bubble != null) return
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val bubbleSize = (84 * resources.displayMetrics.density).toInt()
        val view = TextView(this).apply {
            text = "🛺\nOFF"
            textSize = 17f
            gravity = Gravity.CENTER
            setTextColor(0xFFFFFFFF.toInt())
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setPadding(4, 4, 4, 4)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF555555.toInt())
                setStroke((3 * resources.displayMetrics.density).toInt(), 0xFFFFFFFF.toInt())
            }
            elevation = 12 * resources.displayMetrics.density
            contentDescription = "Mani Fire large floating ON OFF button"
        }
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE
        val display = resources.displayMetrics
        val params = WindowManager.LayoutParams(
            bubbleSize,
            bubbleSize,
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
        if (!enabled) {
            bubble?.let { view ->
                try { windowManager?.removeView(view) } catch (_: Exception) { }
            }
            bubble = null
            bubbleParams = null
            return
        }

        if (bubble == null) createBubbleIfAllowed()
        bubble?.apply {
            text = "🛺\nON"
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF16833B.toInt())
                setStroke((3 * resources.displayMetrics.density).toInt(), 0xFFFFFFFF.toInt())
            }
            visibility = android.view.View.VISIBLE
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Bubble refresh is handled by the preference listener; do not spend time
        // updating the overlay for every accessibility event.
        if (!prefs.getBoolean("monitor_on", false) || event == null) return
        // Ignore high-volume events that do not represent a changed offer/window.
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> Unit
            else -> return
        }

        // Only the four supported driver apps are monitored; Ola is excluded.
        val packageName = event.packageName?.toString() ?: return
        if (packageName !in RideRules.allowedPackages) return
        val appName = when (packageName) {
            "com.rapido.rider" -> "Rapido"
            "com.ind.redtaxi.driverapp" -> "RedTaxi"
            "com.ubercab.driver" -> "Uber"
            "com.vaigaimeter.vaigaimeterauto" -> "Vaigai Rider"
            else -> return
        }
        val prefKey = when (appName) {
            "Rapido" -> "app_rapido"
            "RedTaxi" -> "app_redtaxi"
            "Uber" -> "app_uber"
            else -> "app_vaigai"
        }
        if (!prefs.getBoolean(prefKey, true)) return
        // Never read Mani Fire's own foreground screen. Read only a window owned by
        // the driver app that raised this event, and require a real Accept control.
        val root = try {
            val active = rootInActiveWindow
            if (active?.packageName?.toString() == packageName) active
            else windows.firstOrNull { window ->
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
        // One tree pass collects offer text and locates the Accept control together.
        val details = StringBuilder(256)
        val acceptNode = scanOfferTree(root, details, 0)
        val summary = details.toString().trim().replace(Regex("\\s+"), " ").take(700)
        val className = event.className?.toString() ?: "(unknown window)"
        val accessibilityTree = "Fast scan: single traversal"
        if (acceptNode == null) {
            prefs.edit().putString("diagnostic_last_failure",
                "App: $appName\nReason: ACCEPT_BUTTON_NOT_FOUND\nWindow text: \${summary.take(300)}\nEvent text: $eventText\nTime: \${System.currentTimeMillis()}").apply()
            return
        }

        val fare = findFareAmount(summary)
        val distanceKm = if (appName == "Vaigai Rider") RideRules.tripKm(summary) else findDistanceKm(summary)
        val farePreferenceKey = when (appName) {
            "Rapido" -> "minimum_fare_rapido"
            "RedTaxi" -> "minimum_fare_redtaxi"
            "Uber" -> "minimum_fare_uber"
            else -> "minimum_fare"
        }
        val minimumFare = prefs.getInt(farePreferenceKey, prefs.getInt("minimum_fare", 0)).coerceAtLeast(0)
        val minimumKm = prefs.getFloat("minimum_trip_km", 5f).coerceAtLeast(0.1f)
        // Vaigai Rider: read the visible offer text and qualify only when DROP distance
        // is strictly greater than the configured KM threshold (5.0 itself is excluded).
        val eligible = if (appName == "Vaigai Rider") distanceKm != null && distanceKm > minimumKm
            else fare != null && fare >= minimumFare
        var acceptResult = "Auto-accept: not attempted"
        var preservePreviousDiagnostic = false
        if (eligible) {
            val nowElapsed = SystemClock.elapsedRealtime()
            val nowWall = System.currentTimeMillis()
            val offerValue = if (appName == "Vaigai Rider") (distanceKm!! * 100).toInt() else (fare ?: 0)
            val pickupAddress = extractOfferLocation(summary, "pickup")
            val dropAddress = extractOfferLocation(summary, "drop")
            val key = "$packageName|$offerValue|$pickupAddress|$dropAddress"
            if (key == lastKey && nowElapsed - lastTapTime < DUPLICATE_WINDOW_MS) {
                acceptResult = "Auto-accept: duplicate offer ignored (previous successful tap retained)"
                preservePreviousDiagnostic = true
            } else {
                val tapped = tapAccept(acceptNode)
                if (tapped) {
                    lastKey = key
                    lastTapTime = nowElapsed
                    acceptResult = "Auto-accept: ACCEPT / ஏற்றுக்கொள் tapped"
                    recordRide(appName, fare, distanceKm, true, nowWall, key)
                } else {
                    acceptResult = "Eligible offer, but ACCEPT tap failed"
                    recordRide(appName, fare, distanceKm, false, nowWall, key)
                }
            }
        } else {
            acceptResult = if (appName == "Vaigai Rider") {
                if (distanceKm == null) "Vaigai drop distance not identified; skipped safely"
                else "Vaigai drop distance $distanceKm KM is not above $minimumKm KM"
            } else if (fare == null) "Fare not identified (currency marker missing); skipped safely"
            else "Fare ₹$fare is below minimum ₹$minimumFare"
        }
        if (!preservePreviousDiagnostic) {
            val fareText = fare?.let { "₹$it" } ?: "not found"
            val distanceText = distanceKm?.let { "$it km" } ?: "not found"
            val eventText = event.eventType
            val summaryText = if (summary.isBlank()) "(no readable text)" else summary
            val diagnosticText = "App: $appName\nPackage: $packageName\nDetected fare: $fareText\nDetected drop distance: $distanceText\nMinimum fare: ₹$minimumFare\nMinimum Vaigai drop distance: $minimumKm km\n$acceptResult\nWindow: $className\nEvent type: $eventText\nText: $summaryText\nAccessibility nodes:\n$accessibilityTree\nTime: ${System.currentTimeMillis()}"
            prefs.edit().putString("diagnostic_last_event", diagnosticText).apply()
        }
    }

    private fun recordRide(appName: String, fare: Int?, distanceKm: Float?, accepted: Boolean, timestamp: Long, signature: String) {
        if (signature == lastLoggedSignature && timestamp - lastLoggedAt < DUPLICATE_WINDOW_MS) return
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
            val updated = JSONArray().apply { put(item) }
            val first = (history.length() - 99).coerceAtLeast(0)
            for (i in first until history.length()) updated.put(history.getJSONObject(i))
            prefs.edit().putString("ride_history_json", updated.toString()).apply()
        } catch (_: Exception) { }
    }

    /**
     * Single-pass hot-path scan: gathers visible text for fare/distance filters
     * while locating the first matching Accept control. Avoids walking the same
     * accessibility tree twice on every content-change event.
     */
    private fun scanOfferTree(
        node: AccessibilityNodeInfo?,
        out: StringBuilder,
        depth: Int
    ): AccessibilityNodeInfo? {
        if (node == null || depth > 20) return null
        node.text?.let { out.append(it).append(' ') }
        node.contentDescription?.let { out.append(it).append(' ') }

        val nodeText = node.text?.toString().orEmpty()
        val nodeDescription = node.contentDescription?.toString().orEmpty()
        val label = if (nodeText.isNotEmpty() && nodeDescription.isNotEmpty())
            "$nodeText $nodeDescription" else nodeText + nodeDescription
        var found: AccessibilityNodeInfo? =
            if (label.isNotBlank() && RideRules.isAcceptLabel(label)) node else null

        for (i in 0 until node.childCount) {
            val child = try { node.getChild(i) } catch (_: Exception) { null }
            val childFound = scanOfferTree(child, out, depth + 1)
            if (found == null && childFound != null) found = childFound
        }
        return found
    }

    private fun tapAccept(node: AccessibilityNodeInfo): Boolean {
        var target: AccessibilityNodeInfo? = node
        var depth = 0
        while (target != null && depth <= 6) {
            if (target.isClickable && target.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            target = target.parent
            depth++
        }
        val bounds = Rect()
        node.getBoundsInScreen(bounds)
        if (bounds.isEmpty || bounds.width() <= 0 || bounds.height() <= 0) return false
        val path = Path().apply { moveTo(bounds.exactCenterX(), bounds.exactCenterY()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 50))
            .build()
        return dispatchGesture(gesture, null, null)
    }

    private fun findDropDistanceKm(source: String): Float? {
        val number = "([0-9]+(?:\\.[0-9]+)?)\\s*(?:km|kms|கி\\.?மீ\\.?|கிலோமீட்டர்)"
        val patterns = listOf(
            Regex("(?:drop|destination|to)\\s*[:\\-]?\\s*$number", RegexOption.IGNORE_CASE),
            Regex("$number\\s*(?:drop|destination)", RegexOption.IGNORE_CASE)
        )
        return patterns.firstNotNullOfOrNull { it.find(source)?.groupValues?.getOrNull(1)?.toFloatOrNull() }
    }

    private fun findDistanceKm(source: String): Float? {
        val regex = Regex("([0-9]+(?:\\.[0-9]+)?)\\s*(?:km|kms|கி\\.?மீ\\.?|கிலோமீட்டர்)", RegexOption.IGNORE_CASE)
        return regex.find(source)?.groupValues?.getOrNull(1)?.toFloatOrNull()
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
        prefs.unregisterOnSharedPreferenceChangeListener(prefsListener)
        try {
            bubble?.let { windowManager?.removeView(it) }
        } catch (_: Exception) { }
        bubble = null
        bubbleParams = null
        super.onDestroy()
    }
}
 
/**
 * Optional notification reader. Android requires the user to enable Notification Access
 * manually. This service only reads posted notification text; it cannot alter or reply
 * to driver-app notifications and does not bypass the visible-screen Accept check.
 */
class RideNotificationListenerService : android.service.notification.NotificationListenerService() {
    override fun onNotificationPosted(sbn: android.service.notification.StatusBarNotification?) {
        if (sbn == null || sbn.packageName !in RideRules.allowedPackages) return
        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?.takeIf { it.isNotBlank() }
            ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val combined = listOf(title, text).filter { it.isNotBlank() }.joinToString(" ").take(700)
        if (combined.isBlank()) return
        getSharedPreferences("mani_fire", MODE_PRIVATE).edit()
            .putString("last_driver_notification_package", sbn.packageName)
            .putString("last_driver_notification_text", combined)
            .putLong("last_driver_notification_time", System.currentTimeMillis())
            .apply()
    }
}
