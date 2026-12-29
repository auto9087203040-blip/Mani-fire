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
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestAlertPermission()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 28, 28, 28)
        }
        layout.addView(TextView(this).apply {
            text = "Mani Fire\\n\\nOla offer helper\\nMinimum fare: ₹100\\n\\nWhen an accessible Ola offer is ₹100 or more, Mani Fire sends a clear alert. Please check the offer and tap Accept yourself. Automatic acceptance and Shizuku hiding are not included."
            textSize = 18f
            gravity = Gravity.CENTER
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
                    try {
                        startActivity(launch)
                    } catch (_: ActivityNotFoundException) {
                        openOlaStore()
                    }
                } else {
                    openOlaStore()
                }
            }
        })
        setContentView(layout)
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