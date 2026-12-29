package com.mani.manifire

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

class OlaAssistService : AccessibilityService() {
    private var lastAlertAt = 0L
    private var lastAlertAmount = -1
    private val channelId = "ola_offer_alerts"

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Ola ride offer alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when an accessible Ola offer is ₹100 or more"
                enableVibration(true)
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        if (event.packageName?.toString() != "com.olacabs.oladriver") return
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
        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }.setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Ola offer detected: ₹$amount")
            .setContentText("₹100+ offer found. Review the ride and tap Accept yourself.")
            .setStyle(Notification.BigTextStyle().bigText(
                "Mani Fire detected an accessible Ola fare of ₹$amount. Check the pickup, drop and other details, then tap Accept yourself if you want the ride."
            ))
            .setAutoCancel(true)
            .build()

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
}