package org.kalavidhanam.sandhya

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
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
    private var previewPlayer: MediaPlayer? = null
    private val handler = Handler(Looper.getMainLooper())

    companion object {
        private const val REQ_LOCATION = 10
        private const val REQ_NOTIFICATIONS = 11
        private const val REQ_STARTUP = 12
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
            setPadding(dp(16), dp(16), dp(16), dp(32))
        }
        scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(0xFF, 0xF8, 0xEE))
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

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun label(s: String, size: Float = 15f, bold: Boolean = false, color: Int = Color.rgb(0x33, 0x22, 0x11)) =
        TextView(this).apply {
            text = s
            setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun button(s: String, onClick: () -> Unit) = Button(this).apply {
        text = s
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun section(title: String): View {
        val v = label(title, 18f, bold = true, color = Color.rgb(0x8A, 0x3B, 0x12)).apply {
            setPadding(0, dp(20), 0, dp(6))
        }
        content.addView(v)
        return v
    }

    /** Title bar: app name on the left, an "Alarm settings" button on the right that scrolls down to them. */
    private fun header(): View {
        val title = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            addView(label("Sandhyā Alarm", 24f, bold = true, color = Color.rgb(0x8A, 0x3B, 0x12)))
            addView(label("Timings as on ghatika-clock.web.app", 12f))
        }
        val icon = getDrawable(R.drawable.ic_alarm_settings)?.mutate()
        val goToSettings = Button(this).apply {
            text = "Alarm settings"
            isAllCaps = false
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setBackgroundColor(Color.rgb(0xC2, 0x5B, 0x12))
            setPadding(dp(12), dp(8), dp(14), dp(8))
            setCompoundDrawablesRelativeWithIntrinsicBounds(icon, null, null, null)
            compoundDrawablePadding = dp(6)
            contentDescription = "Go to alarm settings"
            setOnClickListener {
                settingsAnchor?.let { a -> scroll.post { scroll.smoothScrollTo(0, a.top) } }
            }
        }
        return row(title, goToSettings)
    }

    private fun row(vararg views: View): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        views.forEach { addView(it) }
    }

    private fun timeText(t: Long?) = t?.let { AlarmService.timeText(it) } ?: "—"

    private fun render() {
        content.removeAllViews()
        content.addView(header())

        // Permissions that block alarms
        val problems = permissionProblems()
        if (problems.isNotEmpty()) {
            section("Needs attention")
            problems.forEach { (msg, action) -> content.addView(button(msg) { action() }) }
        }

        renderTimeline()

        // Location
        section("Location")
        val lat = prefs.lat
        val lng = prefs.lng
        content.addView(label(
            if (lat != null && lng != null) String.format(Locale.US, "%.4f°, %.4f°", lat, lng)
            else "Not set: alarms cannot be calculated yet."
        ))
        content.addView(row(
            button("Use current location") { requestLocation() },
            button("Enter manually") { manualLocationDialog() },
        ))

        // Language
        section("Language of shlokas")
        val auto = prefs.langSetting == "auto"
        content.addView(button(prefs.lang.nativeName + if (auto) "  (automatic, by location)" else "") { languageDialog() })

        // Master + general settings (the header button scrolls here)
        settingsAnchor = section("Alarm settings")
        content.addView(Switch(this).apply {
            text = "All alarms on"
            isChecked = prefs.masterEnabled
            setOnCheckedChangeListener { _, on -> prefs.masterEnabled = on; Scheduler.plan(this@MainActivity) }
        })
        content.addView(Switch(this).apply {
            text = "Vibrate"
            isChecked = prefs.vibrate
            setOnCheckedChangeListener { _, on -> prefs.vibrate = on }
        })
        content.addView(button("Ring for ${prefs.ringMinutes} min before stopping by itself") { ringDurationDialog() })

        // Events
        val upcoming = Scheduler.upcoming(this)
        val today = upcoming.firstOrNull { it.first == LocalDate.now() }?.second
        val tomorrow = upcoming.firstOrNull { it.first == LocalDate.now().plusDays(1) }?.second
        section("Events  (today · tomorrow)")
        val now = System.currentTimeMillis()
        val fired = prefs.fired
        for (e in SandhyaEvent.entries) {
            val box = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(8), 0, dp(8))
            }
            val sw = Switch(this).apply {
                text = if (prefs.lang == AppLang.EN) "(${e.key}) ${e.titleEn}" else "(${e.key}) ${e.title(prefs.lang)}\n${e.titleEn}"
                isChecked = prefs.isEnabled(e)
                setOnCheckedChangeListener { _, on -> prefs.setEnabled(e, on); Scheduler.plan(this@MainActivity) }
            }
            box.addView(sw)
            val tToday = today?.get(e)
            val todayNote = when {
                tToday == null -> ""
                "${LocalDate.now()}:${e.key}" in fired -> " (rang)"
                tToday - Scheduler.LEAD_MS <= now -> " (past)"
                else -> ""
            }
            box.addView(label("${timeText(tToday)}$todayNote  ·  ${timeText(tomorrow?.get(e))}", 14f))
            box.addView(button("Sound: ${soundName(e)}") { soundDialog(e) })
            content.addView(box)
        }
        content.addView(label(
            "Times shown are the actual event times; each alarm rings one minute earlier. " +
                "Each alarm rings once and is not repeated. The next day's alarms are recalculated every night " +
                "for your saved location. Open the app when you travel to update the location.", 12f
        ).apply { setPadding(0, dp(16), 0, 0) })
    }

    /** All events from now to now + 25 h, in time order; the first upcoming one is highlighted. */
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

        section("Next 25 hours")
        val lang = prefs.lang
        val dayFmt = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH)
        val tFmt = DateTimeFormatter.ofPattern("HH:mm").withZone(zone)
        items.forEachIndexed { i, (_, e, t) ->
            val date = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
            val dayText = when (date) {
                today -> "Today"
                today.plusDays(1) -> "Tomorrow"
                else -> dayFmt.format(date)
            }
            val first = i == 0
            val on = prefs.masterEnabled && prefs.isEnabled(e)
            val time = label(tFmt.format(Instant.ofEpochMilli(t)), if (first) 20f else 16f, bold = true,
                color = if (first) Color.WHITE else Color.rgb(0x33, 0x22, 0x11)).apply {
                minWidth = dp(64)
            }
            val names = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                addView(label(e.title(lang), if (first) 17f else 15f, bold = first,
                    color = if (first) Color.WHITE else Color.rgb(0x33, 0x22, 0x11)))
                val sub = buildString {
                    append(dayText)
                    if (lang != AppLang.EN) append(" · ").append(e.titleEn)
                    if (!on) append(" · alarm off")
                    if (first) append(" · in ").append(untilText(t - now))
                }
                addView(label(sub, 12f, color = if (first) Color.rgb(0xFF, 0xE9, 0xC4) else Color.rgb(0x7A, 0x66, 0x55)))
            }
            val rowView = row(time, names).apply {
                setPadding(dp(10), dp(if (first) 12 else 6), dp(10), dp(if (first) 12 else 6))
                if (first) setBackgroundColor(Color.rgb(0xC2, 0x5B, 0x12))
                else if (!on) alpha = 0.55f
            }
            content.addView(rowView)
        }
    }

    private fun untilText(ms: Long): String {
        val mins = (ms + 59_999) / 60_000
        val h = mins / 60
        val m = mins % 60
        return if (h > 0) "${h} h ${m} min" else "${m} min"
    }

    private val tick = object : Runnable {
        override fun run() {
            render()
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
            if (grantResults.getOrNull(i) == PackageManager.PERMISSION_GRANTED) refreshLocation(silent = false)
            else toast("Without location, please enter your coordinates manually.")
        }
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
            if (moved(best)) saveLocation(best) else if (!silent) toast("Location is up to date.")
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

    private fun moved(loc: Location): Boolean {
        val lat = prefs.lat ?: return true
        val lng = prefs.lng ?: return true
        return Math.abs(lat - loc.latitude) > 0.01 || Math.abs(lng - loc.longitude) > 0.01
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
