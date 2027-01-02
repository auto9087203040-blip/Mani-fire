package com.mani.manifire

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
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

class MainActivity : Activity() {
    private val prefs by lazy { getSharedPreferences("mani_fire", MODE_PRIVATE) }
    private lateinit var status: TextView
    private lateinit var toggle: Button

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
        if (prefs.contains("missed_accept_debug_log")) {
            prefs.edit().remove("missed_accept_debug_log").apply()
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
        fun addAppToggle(label: String, key: String) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), dp(8), dp(8), dp(8))
                val lp = LinearLayout.LayoutParams(-1, -2)
                lp.topMargin = dp(8)
                layoutParams = lp
            }
            val labelView = text(label, 15f, ink, true).apply {
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            }
            val toggleBtn = Button(this).apply {
                isAllCaps = false
                textSize = 14f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(Color.WHITE)
            }
            fun applyState(enabled: Boolean) {
                row.background = rounded(if (enabled) paleGreen else Color.rgb(241, 244, 242), 14)
                labelView.setTextColor(if (enabled) ink else muted)
                toggleBtn.text = if (enabled) "ON" else "OFF"
                toggleBtn.background = rounded(if (enabled) green else Color.rgb(125, 135, 129), 20)
            }
            applyState(prefs.getBoolean(key, true))
            val flip = {
                val next = !prefs.getBoolean(key, true)
                prefs.edit().putBoolean(key, next).apply()
                applyState(next)
                Toast.makeText(this@MainActivity, "$label " + if (next) "ON" else "OFF", Toast.LENGTH_SHORT).show()
            }
            toggleBtn.setOnClickListener { flip() }
            row.setOnClickListener { flip() }
            row.addView(labelView)
            row.addView(toggleBtn, LinearLayout.LayoutParams(dp(78), dp(40)))
            appsCard.addView(row)
        }
        addAppToggle("Rapido Captain", "app_rapido")
        addAppToggle("RedTaxi Driver", "app_redtaxi")
        addAppToggle("Uber Driver", "app_uber")
        addAppToggle("Vaigai Rider", "app_vaigai")
        page.addView(appsCard)

        // Go Home filters rides by destination/drop area only. Each destination has its own switch.
        val goHomeCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = rounded(Color.WHITE, 20, Color.rgb(230, 237, 232))
            val lp = LinearLayout.LayoutParams(-1, -2)
            lp.bottomMargin = dp(12)
            layoutParams = lp
        }
        goHomeCard.addView(text("Go Home Areas", 18f, ink, true))
        goHomeCard.addView(text("Only the DROP / destination is checked. Pickup location is ignored. Turn on Go Home, then enable the destinations you want.", 12f, muted))
        val goHomeToggle = CheckBox(this).apply {
            text = "Go Home ON / OFF"
            textSize = 15f
            setTextColor(ink)
            isChecked = prefs.getBoolean("go_home_enabled", false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("go_home_enabled", checked).apply()
                Toast.makeText(this@MainActivity, if (checked) "Go Home ON" else "Go Home OFF", Toast.LENGTH_SHORT).show()
            }
        }
        goHomeCard.addView(goHomeToggle)

        val areaList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        goHomeCard.addView(areaList)
        val areaInput = EditText(this).apply {
            hint = "Enter new drop area"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            setSingleLine(true)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = rounded(paleGreen, 14)
        }
        fun areaPrefKey(area: String): String =
            "go_home_area_enabled_" + area.trim().lowercase(java.util.Locale.ROOT).replace(Regex("[^a-z0-9]+"), "_").trim('_')
        fun readAreas(): MutableList<String> {
            val saved = prefs.getString("go_home_area_names", null)
            val legacy = prefs.getString("go_home_areas", "").orEmpty()
            val source = saved ?: legacy
            val parsed = source.split(Regex("[,;\\n]+")).map { it.trim() }.filter { it.isNotBlank() }.distinctBy { it.lowercase(java.util.Locale.ROOT) }.toMutableList()
            if (saved == null && parsed.isEmpty()) parsed.addAll(listOf("villapuram", "Avaniyapuram", "TVS nagar", "jeeva nagar", "madura college", "palanganatham", "Dmart", "airport madurai"))
            return parsed
        }
        fun saveAreas(areas: List<String>) {
            prefs.edit().putString("go_home_area_names", areas.joinToString("\n")).apply()
        }
        fun renderAreas() {
            areaList.removeAllViews()
            val areas = readAreas()
            saveAreas(areas)
            areas.forEach { area ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(10), dp(5), dp(6), dp(5))
                    background = rounded(paleGreen, 14)
                    val lp = LinearLayout.LayoutParams(-1, -2)
                    lp.topMargin = dp(7)
                    layoutParams = lp
                }
                val enabled = CheckBox(this).apply {
                    text = area
                    textSize = 15f
                    setTextColor(ink)
                    isChecked = prefs.getBoolean(areaPrefKey(area), true)
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    setOnCheckedChangeListener { _, checked ->
                        prefs.edit().putBoolean(areaPrefKey(area), checked).apply()
                        Toast.makeText(this@MainActivity, "$area " + if (checked) "ON" else "OFF", Toast.LENGTH_SHORT).show()
                    }
                }
                val delete = Button(this).apply {
                    text = "Delete"
                    isAllCaps = false
                    setTextColor(Color.rgb(180, 55, 45))
                    setOnClickListener {
                        saveAreas(readAreas().filterNot { it.equals(area, ignoreCase = true) })
                        renderAreas()
                    }
                }
                row.addView(enabled)
                row.addView(delete, LinearLayout.LayoutParams(dp(82), dp(44)))
                areaList.addView(row)
            }
        }
        renderAreas()
        val addRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        addRow.addView(areaInput, LinearLayout.LayoutParams(0, dp(52), 1f))
        addRow.addView(Button(this).apply {
            text = "Add"
            isAllCaps = false
            setOnClickListener {
                val newArea = areaInput.text.toString().trim()
                if (newArea.isBlank()) {
                    Toast.makeText(this@MainActivity, "Enter a drop area", Toast.LENGTH_SHORT).show()
                } else if (readAreas().any { it.equals(newArea, ignoreCase = true) }) {
                    Toast.makeText(this@MainActivity, "Area already exists", Toast.LENGTH_SHORT).show()
                } else {
                    val updated = readAreas().apply { add(newArea) }
                    saveAreas(updated)
                    prefs.edit().putBoolean(areaPrefKey(newArea), true).apply()
                    areaInput.text.clear()
                    renderAreas()
                }
            }
        }, LinearLayout.LayoutParams(dp(82), dp(52)).apply { leftMargin = dp(8) })
        goHomeCard.addView(addRow)
        page.addView(goHomeCard)

        val logsCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = rounded(Color.WHITE, 20, Color.rgb(230, 237, 232))
            val lp = LinearLayout.LayoutParams(-1, -2)
            lp.bottomMargin = dp(12)
            layoutParams = lp
        }
        logsCard.addView(text("Ride Log", 18f, ink, true))
        logsCard.addView(text("Accepted rides with amount (₹) and kilometers (km).", 12f, muted))
        logsCard.addView(actionButton("View Ride Log") { showLogDialog("Ride Log", "ride_log") })
        page.addView(logsCard)

        val accessCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            background = rounded(Color.WHITE, 20, Color.rgb(230, 237, 232))
            val lp = LinearLayout.LayoutParams(-1, -2)
            lp.topMargin = dp(8)
            lp.bottomMargin = dp(8)
            layoutParams = lp
        }
        accessCard.addView(text("Special App Access", 18f, ink, true))
        accessCard.addView(text("Open each Android permission page and enable Mani Fire. Android requires your approval for every item.", 12f, muted))

        accessCard.addView(actionButton("1. Display over other apps") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            } else Toast.makeText(this, "Display over other apps is already allowed", Toast.LENGTH_SHORT).show()
        })
        accessCard.addView(actionButton("2. Accessibility Access") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        accessCard.addView(actionButton("3. Notification Access") {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        })
        accessCard.addView(actionButton("4. Battery – Unrestricted background") {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                try {
                    startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
                } catch (_: Exception) {
                    startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
                }
            }
        })
        page.addView(accessCard)

        val note = text("Display access keeps the floating bubble visible. Accessibility reads ride screens and performs the Accept tap. Notification Access reads driver-app alerts. Battery exemption can reduce background stopping. These permissions cannot be switched on silently.", 12f, muted)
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

    private fun showLogDialog(title: String, key: String) {
        val entries = RideLogStore.read(this, key)
        AlertDialog.Builder(this)
            .setTitle(title)
            .setMessage(if (entries.isBlank()) "No entries yet." else entries)
            .setPositiveButton("OK", null)
            .setNeutralButton("Clear") { _, _ ->
                prefs.edit().remove(key).apply()
                Toast.makeText(this, "$title cleared", Toast.LENGTH_SHORT).show()
            }
            .show()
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
        status.text = if (enabled) "ON  •  Monitoring active" else "OFF  •  Monitoring paused"
        status.setTextColor(if (enabled) green else muted)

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