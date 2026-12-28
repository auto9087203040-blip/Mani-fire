package com.mani.manifire

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(28, 28, 28, 28)
        }
        layout.addView(TextView(this).apply {
            text = "Mani Fire\n\nOla offer helper\nMinimum fare: ₹100\n\nThis version detects qualifying visible offers and alerts you. You must review and tap Accept yourself."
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
                if (launch != null) startActivity(launch)
            }
        })
        setContentView(layout)
    }
}
