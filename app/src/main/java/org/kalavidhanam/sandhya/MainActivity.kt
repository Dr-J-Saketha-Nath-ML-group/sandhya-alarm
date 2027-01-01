package org.kalavidhanam.sandhya

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.IntentCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.ZoneId
import java.time.Instant
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private var settingsAnchor: View? = null
    private var pendingSoundEvent: String? = null
    private var explainingBackground = false
    private var previewPlayer: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())

    companion object {
        private const val REQ_LOCATION = 10
        private const val REQ_NOTIFICATIONS = 11
        private const val REQ_STARTUP = 12
        private const val REQ_BG_LOCATION = 13
        private const val REQ_RINGTONE = 20
        private const val REQ_AUDIO_FILE = 21
        private const val STATE_PENDING = "pendingSoundEvent"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        pendingSoundEvent = savedInstanceState?.getString(STATE_PENDING)
        AlarmService.ensureChannel(this)

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(32))
        }
        scroll = ScrollView(this).apply {
            setBackgroundColor(Palette.bg)
            addView(content)
        }
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        setContentView(scroll)

        // First launch: ask for location (to compute the timings) and notifications (to ring) together.
        if (savedInstanceState == null) {
            val wanted = mutableListOf<String>()
            if (!hasLocationPermission() && prefs.lat == null) wanted += Manifest.permission.ACCESS_COARSE_LOCATION
            if (Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) wanted += Manifest.permission.POST_NOTIFICATIONS
            if (wanted.isNotEmpty()) requestPermissions(wanted.toTypedArray(), REQ_STARTUP)
        }
    }

    override fun onResume() {
        super.onResume()
        if (hasLocationPermission()) refreshLocation(silent = true)
        val lat = prefs.lat
        val lng = prefs.lng
        if (prefs.autoLang == null && lat != null && lng != null) {
            LanguageResolver.resolve(this, lat, lng) { lang ->
                prefs.autoLang = lang.code
                if (!isFinishing) render()
            }
        }
        if (prefs.followLocation && hasLocationPermission() &&
            !LocationCheck.hasBackgroundPermission(this) && !prefs.backgroundLocationAsked
        ) {
            askBackgroundLocation()
        }
        Scheduler.plan(this)
        render()
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 60_000L - System.currentTimeMillis() % 60_000L + 500L)
    }

    override fun onPause() {
        handler.removeCallbacks(tick)
        stopPreview()
        super.onPause()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_PENDING, pendingSoundEvent)
    }

    // ---------- UI ----------

    private object Palette {
        val bg = Color.rgb(0xFB, 0xF6, 0xEE)
        val card = Color.WHITE
        val stroke = Color.rgb(0xEF, 0xE4, 0xD3)
        val ink = Color.rgb(0x2B, 0x1D, 0x12)
        val muted = Color.rgb(0x8A, 0x77, 0x65)
        val saffron = Color.rgb(0xC2, 0x56, 0x1A)
        val maroon = Color.rgb(0x7A, 0x2E, 0x0E)
        val highlight = Color.rgb(0xFC, 0xEB, 0xDC)
        val warnBg = Color.rgb(0xFF, 0xF1, 0xDC)
        val divider = Color.rgb(0xF3, 0xEC, 0xE1)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun label(s: String, size: Float = 15f, bold: Boolean = false, color: Int = Palette.ink) =
        TextView(this).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun rounded(color: Int, radiusDp: Int = 16, strokeColor: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (strokeColor != null) setStroke(dp(1), strokeColor)
    }

    /** A white rounded card added to the page; returns its inner column. */
    private fun card(title: String? = null, bg: Int = Palette.card): LinearLayout {
        if (title != null) {
            content.addView(label(title.uppercase(Locale.ENGLISH), 12f, bold = true, color = Palette.muted).apply {
                letterSpacing = 0.08f
                setPadding(dp(4), dp(22), 0, dp(8))
            })
        }
        val c = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(bg, 16, if (bg == Palette.card) Palette.stroke else null)
            setPadding(dp(16), dp(4), dp(16), dp(4))
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply {
                if (title == null) topMargin = dp(14)
            }
        }
        content.addView(c)
        return c
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(Palette.divider)
        layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(1))
    }

    private fun weighted(v: View): View = v.apply {
        layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
    }

    private fun column(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        views.forEach { addView(it) }
    }

    private fun row(vararg views: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        views.forEach { addView(it) }
    }

    /** A settings line: title (+ optional subtitle) on the left, an optional trailing view on the right. */
    private fun settingRow(title: String, subtitle: String? = null, trailing: View? = null, onClick: (() -> Unit)? = null): View {
        val texts = column(label(title, 16f)).apply {
            if (subtitle != null) addView(label(subtitle, 13f, color = Palette.muted).apply { setPadding(0, dp(2), 0, 0) })
        }
        val r = row(weighted(texts)).apply {
            minimumHeight = dp(56)
            setPadding(0, dp(10), 0, dp(10))
            if (trailing != null) addView(trailing)
            if (onClick != null) {
                isClickable = true
                setOnClickListener { onClick() }
            }
        }
        return r
    }

    private fun chevron(text: String = "") = label(if (text.isEmpty()) "›" else "$text  ›", 15f, color = Palette.saffron)

    private fun styledSwitch(checked: Boolean, onChange: (Boolean) -> Unit) = Switch(this).apply {
        isChecked = checked
        val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
        thumbTintList = ColorStateList(states, intArrayOf(Palette.saffron, Color.rgb(0xF5, 0xF0, 0xE8)))
        trackTintList = ColorStateList(states, intArrayOf(Color.rgb(0xE8, 0xB0, 0x8A), Color.rgb(0xD9, 0xCF, 0xC2)))
        setOnCheckedChangeListener { _, on -> onChange(on) }
    }

    /** Title bar: app name and place on the left, a round alarm-settings button on the right. */
    private fun header(): View {
        val lat = prefs.lat
        val lng = prefs.lng
        val place = if (lat != null && lng != null) String.format(Locale.US, "%.2f°, %.2f°", lat, lng) else "Location not set"
        val title = column(
            label("Sandhyā Alarm", 24f, bold = true, color = Palette.maroon),
            label("$place  ·  ${prefs.lang.nativeName}", 13f, color = Palette.muted),
        )
        val icon = getDrawable(R.drawable.ic_alarm_settings)?.mutate()
        val goToSettings = TextView(this).apply {
            text = "Alarms"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTypeface(typeface, Typeface.BOLD)
            background = rounded(Palette.saffron, 22)
            setPadding(dp(14), dp(10), dp(16), dp(10))
            setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null)
            compoundDrawablePadding = dp(6)
            gravity = Gravity.CENTER_VERTICAL
            contentDescription = "Go to alarm settings"
            isClickable = true
            setOnClickListener {
                settingsAnchor?.let { a -> scroll.post { scroll.smoothScrollTo(0, (a.top - dp(8)).coerceAtLeast(0)) } }
            }
        }
        return row(weighted(title), goToSettings).apply { setPadding(dp(4), dp(8), 0, dp(4)) }
    }

    private fun render() {
        content.removeAllViews()
        content.addView(header())

        // Permissions that stop alarms from working
        val problems = permissionProblems()
        if (problems.isNotEmpty()) {
            val c = card(bg = Palette.warnBg)
            problems.forEachIndexed { i, (msg, action) ->
                if (i > 0) c.addView(divider())
                c.addView(settingRow(msg, trailing = chevron("Fix"), onClick = action))
            }
        }

        renderTimeline()
        renderAlarmSettings()
        renderPlaceAndLanguage()

        content.addView(label(
            "Times are the actual event times; each alarm rings the chosen minutes earlier (0–5) and only once. " +
                "Tomorrow's alarms are prepared every night for your saved location; open the app after travelling to update it.",
            12f, color = Palette.muted
        ).apply { setPadding(dp(4), dp(18), dp(4), 0) })
    }

    /** All events from now to now + 25 h, grouped by day; the next one is highlighted. */
    private fun renderTimeline() {
        val lat = prefs.lat ?: return
        val lng = prefs.lng ?: return
        val zone = ZoneId.systemDefault()
        val now = System.currentTimeMillis()
        val end = now + 25 * 3600_000L
        val today = LocalDate.now(zone)
        val items = (0L..2L).flatMap { off ->
            val d = today.plusDays(off)
            Timings.forDate(d, lat, lng, zone)?.map { (e, t) -> Triple(d, e, t) } ?: emptyList()
        }.filter { it.third in (now + 1)..end }.sortedBy { it.third }
        if (items.isEmpty()) return

        val c = card("Next 25 hours")
        val lang = prefs.lang
        val dayFmt = DateTimeFormatter.ofPattern("EEEE, d MMM", Locale.ENGLISH)
        val tFmt = DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
        var lastDate: LocalDate? = null
        items.forEachIndexed { i, (_, e, t) ->
            val date = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
            if (date != lastDate) {
                val dayText = when (date) {
                    today -> "Today"
                    today.plusDays(1) -> "Tomorrow · " + dayFmt.format(date)
                    else -> dayFmt.format(date)
                }
                c.addView(label(dayText, 12f, bold = true, color = Palette.saffron).apply {
                    setPadding(0, dp(if (lastDate == null) 10 else 16), 0, dp(4))
                })
                lastDate = date
            } else {
                c.addView(divider())
            }
            val first = i == 0
            val on = prefs.masterEnabled && prefs.isEnabled(e)
            val time = label(tFmt.format(Instant.ofEpochMilli(t)), if (first) 22f else 16f, bold = true,
                color = if (first) Palette.saffron else Palette.ink).apply {
                minWidth = dp(if (first) 74 else 62)
            }
            val names = column(label(e.title(lang), if (first) 17f else 15f, bold = first))
            val sub = buildList {
                if (lang != AppLang.EN) add(e.titleEn)
                if (first) add("in " + untilText(t - now))
            }.joinToString("  ·  ")
            if (sub.isNotEmpty()) names.addView(label(sub, 12f, color = Palette.muted))
            val state = label(if (on) "" else "off", 11f, bold = true, color = Palette.muted).apply {
                if (!on) {
                    background = rounded(Palette.divider, 10)
                    setPadding(dp(8), dp(2), dp(8), dp(2))
                }
            }
            val r = row(time, weighted(names), state).apply {
                setPadding(dp(if (first) 12 else 0), dp(if (first) 12 else 9), dp(if (first) 12 else 0), dp(if (first) 12 else 9))
                if (first) background = rounded(Palette.highlight, 12)
                if (!on && !first) alpha = 0.6f
            }
            c.addView(r)
        }
        c.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, dp(8)) })
    }

    private fun renderAlarmSettings() {
        val lang = prefs.lang
        // The header button scrolls to this section title.
        val c = card("Alarm settings")
        settingsAnchor = content.getChildAt(content.indexOfChild(c) - 1)

        val master = prefs.masterEnabled
        c.addView(settingRow(
            "All alarms",
            if (master) "Each event below can be switched on or off"
            else "Paused: nothing rings. Your choices below are kept for when you turn this back on.",
            styledSwitch(master) { on -> prefs.masterEnabled = on; Scheduler.plan(this); render() },
        ))

        for (e in SandhyaEvent.entries) {
            c.addView(divider())
            val title = label(e.title(lang), 16f)
            val texts = column(title)
            if (lang != AppLang.EN) texts.addView(label(e.titleEn, 12f, color = Palette.muted))
            texts.addView(label("♪  " + soundName(e) + "  ›", 13f, color = Palette.saffron).apply {
                setPadding(0, dp(4), dp(8), 0)
                isClickable = true
                setOnClickListener { soundDialog(e) }
            })
            val sw = styledSwitch(prefs.isEnabled(e)) { on -> prefs.setEnabled(e, on); Scheduler.plan(this); render() }
            // Name + sound beside the switch; the "Ring before" selector gets its own full-width line below.
            val block = column(row(weighted(texts), sw), leadSelector(e)).apply { setPadding(0, dp(10), 0, dp(12)) }
            if (!master) {
                sw.isEnabled = false
                block.alpha = 0.45f
            }
            c.addView(block)
        }

        c.addView(divider())
        c.addView(settingRow("Vibrate", trailing = styledSwitch(prefs.vibrate) { on -> prefs.vibrate = on }))
        c.addView(divider())
        c.addView(settingRow("Ring for", "Stops by itself after this long",
            chevron("${prefs.ringMinutes} min")) { ringDurationDialog() })
    }

    /** "Ring before (min)  0 1 2 3 4 5" on its own line; the buttons share the width, so all six always fit. */
    private fun leadSelector(e: SandhyaEvent): View {
        val current = prefs.leadMinutes(e)
        val r = row(label("Ring before\n(min)", 12f, color = Palette.muted).apply { setPadding(0, 0, dp(10), 0) })
        for (m in 0..Prefs.MAX_LEAD_MINUTES) {
            val selected = m == current
            r.addView(label(m.toString(), 15f, bold = selected, color = if (selected) Color.WHITE else Palette.ink).apply {
                gravity = Gravity.CENTER
                background = if (selected) rounded(Palette.saffron, 16) else rounded(Palette.bg, 16, Palette.stroke)
                layoutParams = LinearLayout.LayoutParams(0, dp(34), 1f).apply {
                    marginStart = dp(3)
                    marginEnd = dp(3)
                }
                contentDescription = "Ring $m minutes before"
                isClickable = true
                setOnClickListener {
                    if (m != prefs.leadMinutes(e)) {
                        prefs.setLeadMinutes(e, m)
                        Scheduler.plan(this@MainActivity)
                        render()
                    }
                }
            })
        }
        return r.apply { setPadding(0, dp(10), 0, 0) }
    }

    private fun renderPlaceAndLanguage() {
        val c = card("Place & language")
        val lat = prefs.lat
        val lng = prefs.lng
        c.addView(settingRow(
            "Location",
            if (lat != null && lng != null) String.format(Locale.US, "%.4f°, %.4f°", lat, lng) + updatedText() else "Not set: timings can't be calculated",
            chevron("Change"),
        ) { locationDialog() })
        c.addView(divider())
        val following = prefs.followLocation && LocationCheck.hasBackgroundPermission(this)
        c.addView(settingRow(
            "Follow my location (hourly)",
            if (following) "On: every hour the app checks where you are and updates the alarms if you've moved"
            else if (prefs.followLocation) "Needs location access \"Allow all the time\": tap to grant"
            else "For travel: keeps alarm times right as you move",
            styledSwitch(prefs.followLocation) { on -> setFollowLocation(on) },
        ) { if (prefs.followLocation && !following) askBackgroundLocation() })
        c.addView(divider())
        val auto = prefs.langSetting == "auto"
        c.addView(settingRow(
            "Shloka language",
            prefs.lang.nativeName + if (auto) " · automatic, by location" else "",
            chevron(),
        ) { languageDialog() })
    }

    private fun setFollowLocation(on: Boolean) {
        prefs.followLocation = on
        if (on && !LocationCheck.hasBackgroundPermission(this)) askBackgroundLocation()
        Scheduler.plan(this)
        render()
    }

    /** Explains, then asks for "Allow all the time" (Android shows it on a settings page from Android 11). */
    private fun askBackgroundLocation() {
        if (!hasLocationPermission()) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION)
            return
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        if (explainingBackground) return
        explainingBackground = true
        prefs.backgroundLocationAsked = true
        AlertDialog.Builder(this)
            .setOnDismissListener { explainingBackground = false }
            .setTitle("Follow my location")
            .setMessage(
                "To keep the alarm times right while you travel, Sandhyā Alarm checks your approximate location " +
                    "once an hour, even when the app is closed.\n\n" +
                    "Your location is used only on this phone to calculate the timings. It is never sent anywhere.\n\n" +
                    "On the next screen, choose \"Allow all the time\"."
            )
            .setPositiveButton("Continue") { _, _ ->
                requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), REQ_BG_LOCATION)
            }
            .setNegativeButton("Not now") { _, _ ->
                prefs.followLocation = false
                Scheduler.plan(this)
                render()
            }
            .show()
    }

    private fun updatedText(): String {
        val t = prefs.locationTime
        if (t <= 0L) return ""
        val ago = (System.currentTimeMillis() - t) / 60_000L
        val text = when {
            ago < 1 -> "just now"
            ago < 60 -> "$ago min ago"
            ago < 48 * 60 -> "${ago / 60} h ago"
            else -> "${ago / 1440} days ago"
        }
        return "\nUpdated $text"
    }

    private fun locationDialog() {
        AlertDialog.Builder(this)
            .setTitle("Location")
            .setItems(arrayOf("Use current location", "Enter latitude & longitude")) { _, i ->
                if (i == 0) requestLocation() else manualLocationDialog()
            }
            .show()
    }

    private fun untilText(ms: Long): String {
        val mins = (ms + 59_999) / 60_000
        val h = mins / 60
        val m = mins % 60
        return if (h > 0) "${h} h ${m} min" else "${m} min"
    }

    private val tick = object : Runnable {
        override fun run() {
            val y = scroll.scrollY
            render()
            scroll.post { scroll.scrollTo(0, y) }
            val now = System.currentTimeMillis()
            handler.postDelayed(this, 60_000L - now % 60_000L + 500L)
        }
    }

    private fun soundName(e: SandhyaEvent): String = when (prefs.soundUri(e)) {
        null -> "Default alarm"
        Prefs.SILENT -> "Silent"
        else -> prefs.soundLabel(e) ?: "Custom"
    }

    // ---------- Permissions ----------

    private fun permissionProblems(): List<Pair<String, () -> Unit>> {
        val list = mutableListOf<Pair<String, () -> Unit>>()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            list += "Allow notifications (needed to ring)" to {
                requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQ_NOTIFICATIONS)
            }
        }
        if (!Scheduler.canScheduleExact(this) && Build.VERSION.SDK_INT >= 31) {
            list += "Allow alarms & reminders" to {
                startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:$packageName")))
            }
        }
        if (Build.VERSION.SDK_INT >= 34) {
            val nm = getSystemService(NotificationManager::class.java)
            if (!nm.canUseFullScreenIntent()) {
                list += "Allow full-screen alarms (to show the shloka)" to {
                    startActivity(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, Uri.parse("package:$packageName")))
                }
            }
        }
        if (prefs.lat == null && !hasLocationPermission()) {
            list += "Allow location (to calculate sunrise and sunset)" to { requestLocation() }
        }
        return list
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val i = permissions.indexOf(Manifest.permission.ACCESS_COARSE_LOCATION)
        if (i >= 0) {
            if (grantResults.getOrNull(i) == PackageManager.PERMISSION_GRANTED) {
                refreshLocation(silent = false)
                if (prefs.followLocation && !LocationCheck.hasBackgroundPermission(this)) askBackgroundLocation()
            }
            else toast("Without location, please enter your coordinates manually.")
        }
        if (requestCode == REQ_BG_LOCATION) Scheduler.plan(this)
        render()
    }

    // ---------- Location ----------

    private fun hasLocationPermission() =
        checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun requestLocation() {
        if (hasLocationPermission()) refreshLocation(silent = false)
        else requestPermissions(arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION), REQ_LOCATION)
    }

    private fun saveLocation(loc: Location) = setLocation(loc.latitude, loc.longitude)

    private fun setLocation(lat: Double, lng: Double) {
        prefs.lat = lat
        prefs.lng = lng
        prefs.locationTime = System.currentTimeMillis()
        Scheduler.plan(this)
        render()
        LanguageResolver.resolve(this, lat, lng) { lang ->
            prefs.autoLang = lang.code
            if (!isFinishing) render()
        }
    }

    @SuppressLint("MissingPermission")
    private fun refreshLocation(silent: Boolean) {
        if (!hasLocationPermission()) return
        val lm = getSystemService(LocationManager::class.java)
        val providers = lm.getProviders(true)
        if (providers.isEmpty()) {
            if (!silent) toast("Turn on location in the phone settings.")
            return
        }
        val best = providers.mapNotNull { lm.getLastKnownLocation(it) }.maxByOrNull { it.time }
        val fresh = best != null && System.currentTimeMillis() - best.time < 6 * 3600_000L
        if (best != null && fresh) {
            // On app open: same rule as the hourly check (update only beyond 10 km).
            // "Use current location" (not silent): always take the new position.
            if (!silent || LocationCheck.movedFar(prefs, best)) saveLocation(best)
            return
        }
        // On a routine app open we already have a location: don't start a new fix.
        if (silent && prefs.lat != null) return
        val provider = when {
            LocationManager.NETWORK_PROVIDER in providers -> LocationManager.NETWORK_PROVIDER
            Build.VERSION.SDK_INT >= 31 && LocationManager.FUSED_PROVIDER in providers -> LocationManager.FUSED_PROVIDER
            else -> providers.first()
        }
        if (!silent) toast("Finding your location…")
        if (Build.VERSION.SDK_INT >= 30) {
            lm.getCurrentLocation(provider, null, mainExecutor) { loc ->
                if (loc != null) saveLocation(loc)
                else if (!silent) toast("Could not get a location. Try again, or enter it manually.")
            }
        } else {
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    lm.removeUpdates(this)
                    saveLocation(location)
                }
                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }
            lm.requestLocationUpdates(provider, 0L, 0f, listener, Looper.getMainLooper())
        }
    }

    private fun manualLocationDialog() {
        val latBox = EditText(this).apply {
            hint = "Latitude, e.g. 17.4065"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            prefs.lat?.let { setText(it.toString()) }
        }
        val lngBox = EditText(this).apply {
            hint = "Longitude, e.g. 78.4772"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL or InputType.TYPE_NUMBER_FLAG_SIGNED
            prefs.lng?.let { setText(it.toString()) }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
            addView(latBox); addView(lngBox)
        }
        AlertDialog.Builder(this)
            .setTitle("Location")
            .setView(box)
            .setPositiveButton("Save") { _, _ ->
                val la = latBox.text.toString().trim().toDoubleOrNull()
                val lo = lngBox.text.toString().trim().toDoubleOrNull()
                if (la == null || lo == null || la !in -90.0..90.0 || lo !in -180.0..180.0) {
                    toast("Please enter valid numbers.")
                } else {
                    setLocation(la, lo)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun languageDialog() {
        val langs = AppLang.entries
        val items = arrayOf("Automatic (by location)") + langs.map { it.nativeName }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Language of shlokas")
            .setItems(items) { _, i ->
                prefs.langSetting = if (i == 0) "auto" else langs[i - 1].code
                render()
            }
            .show()
    }

    private fun ringDurationDialog() {
        val options = intArrayOf(1, 2, 3, 5, 10, 15)
        AlertDialog.Builder(this)
            .setTitle("Ring duration")
            .setItems(options.map { "$it min" }.toTypedArray()) { _, i -> prefs.ringMinutes = options[i]; render() }
            .show()
    }

    // ---------- Sounds ----------

    private fun soundDialog(e: SandhyaEvent) {
        val items = arrayOf("System alarm / ringtone sounds…", "Audio file on this phone…", "Default alarm", "Silent", "Test this sound")
        AlertDialog.Builder(this)
            .setTitle("${e.titleEn}: sound")
            .setItems(items) { _, which ->
                when (which) {
                    0 -> pickSystemSound(e)
                    1 -> pickAudioFile(e)
                    2 -> { prefs.setSound(e, null, null); render() }
                    3 -> { prefs.setSound(e, Prefs.SILENT, "Silent"); render() }
                    4 -> preview(e)
                }
            }
            .show()
    }

    private fun pickSystemSound(e: SandhyaEvent) {
        pendingSoundEvent = e.key
        val current = prefs.soundUri(e)?.takeIf { it != Prefs.SILENT }?.let { Uri.parse(it) }
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, e.titleEn)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, true)
            .putExtra(RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM))
            .putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, current)
        try {
            startActivityForResult(intent, REQ_RINGTONE)
        } catch (_: Exception) {
            toast("No ringtone picker on this phone; choose an audio file instead.")
        }
    }

    private fun pickAudioFile(e: SandhyaEvent) {
        pendingSoundEvent = e.key
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("audio/*")
        startActivityForResult(intent, REQ_AUDIO_FILE)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val e = SandhyaEvent.byKey(pendingSoundEvent) ?: return
        pendingSoundEvent = null
        if (resultCode != RESULT_OK || data == null) return
        when (requestCode) {
            REQ_RINGTONE -> {
                val uri = IntentCompat.getParcelableExtra(data, RingtoneManager.EXTRA_RINGTONE_PICKED_URI, Uri::class.java)
                when {
                    uri == null -> prefs.setSound(e, Prefs.SILENT, "Silent")
                    RingtoneManager.isDefault(uri) -> prefs.setSound(e, null, null)
                    else -> {
                        val title = try { RingtoneManager.getRingtone(this, uri)?.getTitle(this) } catch (_: Exception) { null }
                        prefs.setSound(e, uri.toString(), title ?: "System sound")
                    }
                }
            }
            REQ_AUDIO_FILE -> {
                val uri = data.data ?: return
                try {
                    contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } catch (_: SecurityException) { }
                prefs.setSound(e, uri.toString(), displayName(uri) ?: "Audio file")
            }
        }
        render()
    }

    private fun displayName(uri: Uri): String? = try {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    } catch (_: Exception) { null }

    private fun preview(e: SandhyaEvent) {
        stopPreview()
        val s = prefs.soundUri(e)
        if (s == Prefs.SILENT) { toast("This event is set to silent."); return }
        val uri = s?.let { Uri.parse(it) } ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) ?: return
        try {
            previewPlayer = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build())
                setDataSource(this@MainActivity, uri)
                prepare()
                start()
            }
            handler.postDelayed(stopPreviewRunnable, 8000)
        } catch (_: Exception) {
            toast("Could not play this sound.")
        }
    }

    private val stopPreviewRunnable = Runnable { stopPreview() }

    private fun stopPreview() {
        handler.removeCallbacks(stopPreviewRunnable)
        previewPlayer?.let { try { it.stop() } catch (_: Exception) { }; it.release() }
        previewPlayer = null
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}
