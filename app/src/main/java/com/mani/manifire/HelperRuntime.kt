package com.mani.manifire

import android.content.ComponentName
import android.content.Context
import android.provider.Settings

/**
 * In-app permission/status helper. It reports Android-granted capabilities;
 * it never attempts to bypass Android or another app's touch protections.
 */
object HelperRuntime {
    @Volatile var accessibilityConnected: Boolean = false

    fun accessibilityEnabled(context: Context): Boolean {
        val expected = ComponentName(context, OlaAssistService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        return enabled.split(':').any { it.equals(expected, ignoreCase = true) }
    }

    fun status(context: Context): String {
        val accessibility = if (accessibilityEnabled(context)) "ON" else "OFF"
        val overlay = if (Settings.canDrawOverlays(context)) "ON" else "OFF"
        val connected = if (accessibilityConnected) "CONNECTED" else "WAITING"
        return "Built-in Helper\nAccessibility permission: $accessibility\nFloating window permission: $overlay\nHelper service: $connected\n\nAndroid controls these permissions. The helper cannot override Ola's touch protection."
    }
}
