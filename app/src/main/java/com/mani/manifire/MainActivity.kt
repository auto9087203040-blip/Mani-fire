package com.mani.manifire

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.text.InputType
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("mani_fire", MODE_PRIVATE) }
    private lateinit var status: TextView
    private lateinit var toggle: Button
    private lateinit var diagnostic: TextView
    private lateinit var rideHistory: TextView

    private val green = Color.rgb(18, 132, 66)
    private val darkGreen = Color.rgb(8, 67, 39)
    private val paleGreen = Color.rgb(230, 247, 235)
    private val ink = Color.rgb(27, 37, 32)
    private val muted = Color.rgb(100, 112, 105)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestAlertPermission()
        // Default to zero; the driver can change the threshold at any time.
        if (!prefs.getBoolean("fare_manual_setup_done", false)) {
            prefs.edit().putInt("minimum_fare", 0).putBoolean("fare_manual_setup_done", true).apply()
        }
        buildScreen()
        refreshState()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Int = 20, stroke: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radius).toFloat()
            if (stroke != 0) setStroke(dp(1), stroke)
        }

    private fun text(value: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = value
            textSize = size
            setTextColor(color)
            if (bold) typeface = Typeface.DEFAULT_BOLD
        }

    private fun buildScreen() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(18), dp(18), dp(28))
            setBackgroundColor(Color.rgb(247, 250, 248))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(22), dp(18), dp(22))
            background = rounded(darkGreen, 24)
        }
        val logo = ImageView(this).apply {
            setImageResource(R.drawable.ic_mani_fire)
            scaleType = ImageView.ScaleType.CENTER_INSIDE
            background = rounded(Color.WHITE, 50, Color.rgb(112, 210, 135))
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(dp(76), dp(76))
            contentDescription = "Mani Fire auto-rickshaw logo"
        }
        header.addView(logo)
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), 0, 0, 0)
        }
        brand.addView(text("Mani Fire", 25f, Color.WHITE, true))
        brand.addView(text("Ride Assistant", 14f, Color.rgb(204, 239, 214)))
        header.addView(brand)
        page.addView(header, LinearLayout.LayoutParams(-1, -2))

        val intro = text("Simple control. Clear status.", 14f, muted)
        intro.setPadding(dp(4), dp(18), dp(4), dp(12))
        page.addView(intro)

        val statusCard = card()
        val statusInfo = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
        statusInfo.addView(text("Mani Fire status", 18f, ink, true))
        status = text("STATUS: OFF", 15f, muted, true)
        statusInfo.addView(status)
        statusCard.addView(statusInfo)
        toggle = Button(this).apply {
            text = "TURN ON"
            isAllCaps = false
            setTextColor(Color.WHITE)
            background = rounded(green, 24)
            setOnClickListener { toggleMonitoring() }
        }
        statusCard.addView(toggle, LinearLayout.LayoutParams(dp(112), dp(48)))
        page.addView(statusCard)

        // Separate thresholds: Vaigai uses trip KM; the other three use fare amounts.
        fun addThresholdCard(title: String, subtitle: String, key: String, isKm: Boolean) {
            val thresholdCard = card()
            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            info.addView(text(title, 16f, ink, true))
            info.addView(text(subtitle, 12f, muted))
            thresholdCard.addView(info)
            val input = EditText(this).apply {
                inputType = InputType.TYPE_CLASS_NUMBER or (if (isKm) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0)
                setSingleLine(true)
                textSize = 20f
                setTextColor(darkGreen)
                gravity = Gravity.CENTER
                setPadding(dp(6), dp(8), dp(6), dp(8))
                background = rounded(paleGreen, 14)
                setText(if (isKm) prefs.getFloat(key, 5f).toString().removeSuffix(".0") else prefs.getInt(key, prefs.getInt("minimum_fare", 0)).toString())
            }
            thresholdCard.addView(input, LinearLayout.LayoutParams(dp(82), dp(52)))
            thresholdCard.addView(Button(this).apply {
                text = "Save"
                isAllCaps = false
                setOnClickListener {
                    if (isKm) {
                        val value = input.text.toString().toFloatOrNull()
                        if (value == null || value < 0.1f) Toast.makeText(this@MainActivity, "Enter valid KM", Toast.LENGTH_SHORT).show()
                        else {
                            prefs.edit().putFloat(key, value).apply()
                            Toast.makeText(this@MainActivity, "$title saved: $value KM", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        val value = input.text.toString().toIntOrNull()
                        if (value == null || value < 0) Toast.makeText(this@MainActivity, "Enter valid amount", Toast.LENGTH_SHORT).show()
                        else {
                            prefs.edit().putInt(key, value).apply()
                            Toast.makeText(this@MainActivity, "$title saved: ₹$value", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }, LinearLayout.LayoutParams(dp(76), dp(48)))
            page.addView(thresholdCard)
        }

        addThresholdCard("Vaigai Rider – Minimum KM", "Accept only trips ABOVE this drop distance", "minimum_trip_km", true)
        addThresholdCard("Rapido – Minimum Amount (₹)", "Accept when fare is this amount or higher", "minimum_fare_rapido", false)
        addThresholdCard("RedTaxi – Minimum Amount (₹)", "Accept when fare is this amount or higher", "minimum_fare_redtaxi", false)
        addThresholdCard("Uber Driver – Minimum Amount (₹)", "Accept when fare is this amount or higher", "minimum_fare_uber", false)
        val appsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(12))
            background = rounded(Color.WHITE, 20, Color.rgb(230, 237, 232))
            val lp = LinearLayout.LayoutParams(-1, -2)
            lp.bottomMargin = dp(12)
            layoutParams = lp
        }
        appsCard.addView(text("Apps to monitor", 17f, ink, true))
        appsCard.addView(text("Choose which driver apps Mani Fire should read.", 12f, muted))
        fun addAppCheck(label: String, key: String) {
            val check = CheckBox(this).apply {
                text = label
                textSize = 15f
                setTextColor(ink)
                isChecked = prefs.getBoolean(key, true)
                setOnCheckedChangeListener { _, checked ->
                    prefs.edit().putBoolean(key, checked).apply()
                }
            }
            appsCard.addView(check)
        }
        addAppCheck("Rapido Captain", "app_rapido")
        addAppCheck("RedTaxi Driver", "app_redtaxi")
        addAppCheck("Uber Driver", "app_uber")
        addAppCheck("Vaigai Rider app", "app_vaigai")
        addAppCheck("Vaigai Rider auto-accept ON / OFF", "vaigai_rider_enabled")
        page.addView(appsCard)

        val diagCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = rounded(Color.WHITE, 20, Color.rgb(230, 237, 232))
        }
        diagCard.addView(text("Popup diagnostics", 17f, ink, true))
        diagnostic = text("Waiting for Android events...", 13f, muted)
        diagnostic.setPadding(0, dp(10), 0, dp(10))
        diagCard.addView(diagnostic)
        val refresh = Button(this).apply {
            text = "Refresh diagnostic"
            isAllCaps = false
            setTextColor(green)
            background = rounded(paleGreen, 14)
            setOnClickListener { refreshState() }
        }
        diagCard.addView(refresh, LinearLayout.LayoutParams(-1, dp(48)))
        page.addView(diagCard)

        val historyCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = rounded(Color.WHITE, 20, Color.rgb(230, 237, 232))
            val lp = LinearLayout.LayoutParams(-1, -2)
            lp.topMargin = dp(12)
            lp.bottomMargin = dp(12)
            layoutParams = lp
        }
        historyCard.addView(text("Ride History / Trip Log", 18f, ink, true))
        rideHistory = text("No ride records yet.", 13f, muted)
        rideHistory.setPadding(0, dp(10), 0, dp(10))
        historyCard.addView(rideHistory)
        historyCard.addView(Button(this).apply {
            text = "Refresh ride history"
            isAllCaps = false
            setTextColor(green)
            background = rounded(paleGreen, 14)
            setOnClickListener { refreshState() }
        }, LinearLayout.LayoutParams(-1, dp(48)))
        page.addView(historyCard)

        page.addView(actionButton("Allow floating bubble") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else Toast.makeText(this, "Floating permission already allowed", Toast.LENGTH_SHORT).show()
        })
        page.addView(actionButton("Enable Accessibility") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        page.addView(actionButton("Allow Notification Access") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        page.addView(actionButton("Battery – Allow background running") {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        })

        val note = text("Enable Accessibility, Notification Access and allow background running for the fastest monitoring. Notification Access reads alerts; Accessibility performs the on-screen Accept tap.", 12f, muted)
        note.gravity = Gravity.CENTER
        note.setPadding(dp(8), dp(18), dp(8), 0)
        page.addView(note)

        val scroll = ScrollView(this).apply { addView(page) }
        setContentView(scroll)
    }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16), dp(16), dp(16), dp(16))
        background = rounded(Color.WHITE, 20, Color.rgb(230, 237, 232))
        val lp = LinearLayout.LayoutParams(-1, -2)
        lp.bottomMargin = dp(12)
        layoutParams = lp
    }

    private fun actionButton(label: String, action: () -> Unit): Button = Button(this).apply {
        text = label
        isAllCaps = false
        setTextColor(darkGreen)
        background = rounded(Color.WHITE, 16, Color.rgb(220, 232, 224))
        setOnClickListener { action() }
        val lp = LinearLayout.LayoutParams(-1, dp(52))
        lp.topMargin = dp(10)
        layoutParams = lp
    }

    private fun toggleMonitoring() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "Please allow Display over other apps first", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        val enabled = !prefs.getBoolean("monitor_on", false)
        prefs.edit().putBoolean("monitor_on", enabled).apply()
        refreshState()
    }

    private fun refreshState() {
        if (!::toggle.isInitialized) return
        val enabled = prefs.getBoolean("monitor_on", false)
        toggle.text = if (enabled) "TURN OFF" else "TURN ON"
        toggle.background = rounded(if (enabled) Color.rgb(174, 64, 55) else green, 24)
        status.text = if (enabled) "ON  •  Diagnostic mode" else "OFF  •  Monitoring paused"
        status.setTextColor(if (enabled) green else muted)
        val currentDiagnostic = prefs.getString("diagnostic_last_event", "Waiting for Android events...") ?: "Waiting for Android events..."
        val lastFailure = prefs.getString("diagnostic_last_failure", null)
        diagnostic.text = if (lastFailure.isNullOrBlank()) currentDiagnostic
            else "$currentDiagnostic\n\nLast detection issue (kept separately):\n$lastFailure"
        if (::rideHistory.isInitialized) rideHistory.text = buildRideHistoryText()
    }

    private fun buildRideHistoryText(): String {
        val history = try { JSONArray(prefs.getString("ride_history_json", "[]") ?: "[]") } catch (_: Exception) { JSONArray() }
        var accepted = 0
        var missed = 0
        for (i in 0 until history.length()) {
            val status = history.optJSONObject(i)?.optString("status")
            if (status == "ACCEPT_TAPPED") accepted++
            if (status == "MISSED") missed++
        }
        val lines = mutableListOf("Accept button tapped: $accepted    Tap missed: $missed", "ACCEPT TAPPED does not confirm ride allocation; verify in the driver app.", "Showing latest ${history.length()} recorded eligible trips", "")
        val timeFormat = java.text.SimpleDateFormat("dd MMM, hh:mm a", java.util.Locale.getDefault())
        for (i in 0 until history.length()) {
            val item = history.optJSONObject(i) ?: continue
            val app = item.optString("app", "Unknown app")
            val fare = if (item.isNull("fare")) null else item.optInt("fare")
            val km = if (item.isNull("km")) null else item.optDouble("km")
            val status = if (item.optString("status") == "ACCEPT_TAPPED") "ACCEPT TAPPED (ride unconfirmed)" else "TAP MISSED"
            val detail = if (app == "Vaigai Rider") "${km?.let { String.format(java.util.Locale.getDefault(), "%.1f KM", it) } ?: "KM not read"}"
                else fare?.let { "₹$it" } ?: "Fare not read"
            val time = timeFormat.format(java.util.Date(item.optLong("time")))
            lines.add("$time  •  $app  •  $detail  •  $status")
        }
        return lines.joinToString("\n")
    }

    override fun onResume() {
        super.onResume()
        if (::toggle.isInitialized) refreshState()
    }

    private fun requestAlertPermission() {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1001)
        }
    }
}