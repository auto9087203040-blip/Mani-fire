package com.mani.manifire

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

class OlaAssistService : AccessibilityService() {
    private var lastAlertAt = 0L
    private var lastAlertAmount = -1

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
        Toast.makeText(this, "Ola offer detected: ₹$amount or more — review and accept manually", Toast.LENGTH_LONG).show()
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
