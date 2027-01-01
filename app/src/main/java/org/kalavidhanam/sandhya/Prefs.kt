package org.kalavidhanam.sandhya

import android.content.Context
import org.json.JSONObject
import java.time.LocalDate

class Prefs(context: Context) {
    private val sp = context.applicationContext.getSharedPreferences("sandhya", Context.MODE_PRIVATE)

    private fun getDouble(key: String): Double? =
        if (sp.contains(key)) java.lang.Double.longBitsToDouble(sp.getLong(key, 0L)) else null

    var lat: Double?
        get() = getDouble("lat")
        set(v) = sp.edit().apply { if (v == null) remove("lat") else putLong("lat", java.lang.Double.doubleToRawLongBits(v)) }.apply()

    var lng: Double?
        get() = getDouble("lng")
        set(v) = sp.edit().apply { if (v == null) remove("lng") else putLong("lng", java.lang.Double.doubleToRawLongBits(v)) }.apply()

    /** When the saved location was last updated (ms), 0 if unknown. */
    var locationTime: Long
        get() = sp.getLong("loc_time", 0L)
        set(v) = sp.edit().putLong("loc_time", v).apply()

    var masterEnabled: Boolean
        get() = sp.getBoolean("master", true)
        set(v) = sp.edit().putBoolean("master", v).apply()

    /** Check the location every hour and follow it (needs "Allow all the time" location). */
    var followLocation: Boolean
        get() = sp.getBoolean("follow_location", true)
        set(v) = sp.edit().putBoolean("follow_location", v).apply()

    /** Whether we have already shown the "Allow all the time" explanation on our own (only once). */
    var backgroundLocationAsked: Boolean
        get() = sp.getBoolean("bg_asked", false)
        set(v) = sp.edit().putBoolean("bg_asked", v).apply()

    var vibrate: Boolean
        get() = sp.getBoolean("vibrate", true)
        set(v) = sp.edit().putBoolean("vibrate", v).apply()

    /** How long an alarm rings before stopping by itself. */
    var ringMinutes: Int
        get() = sp.getInt("ring_minutes", 5)
        set(v) = sp.edit().putInt("ring_minutes", v).apply()

    fun isEnabled(e: SandhyaEvent): Boolean = sp.getBoolean("en_${e.key}", true)
    fun setEnabled(e: SandhyaEvent, on: Boolean) = sp.edit().putBoolean("en_${e.key}", on).apply()

    /** How many minutes before the event its alarm rings (0–5, default 1). */
    fun leadMinutes(e: SandhyaEvent): Int = sp.getInt("lead_${e.key}", 1).coerceIn(0, MAX_LEAD_MINUTES)
    fun setLeadMinutes(e: SandhyaEvent, minutes: Int) =
        sp.edit().putInt("lead_${e.key}", minutes.coerceIn(0, MAX_LEAD_MINUTES)).apply()

    /** null = default alarm sound, [SILENT] = no sound, otherwise a content/ringtone URI. */
    fun soundUri(e: SandhyaEvent): String? = sp.getString("snd_${e.key}", null)
    fun soundLabel(e: SandhyaEvent): String? = sp.getString("sndlabel_${e.key}", null)
    fun setSound(e: SandhyaEvent, uri: String?, label: String?) = sp.edit()
        .putString("snd_${e.key}", uri).putString("sndlabel_${e.key}", label).apply()

    /** Alarm ids ("yyyy-MM-dd:key") that have already rung; they are never scheduled again. */
    val fired: Set<String> get() = sp.getStringSet("fired", emptySet()) ?: emptySet()

    fun markFired(id: String) {
        val cutoff = LocalDate.now().minusDays(3).toString()
        val keep = fired.filter { it.substringBefore(':') >= cutoff }.toMutableSet()
        keep += id
        sp.edit().putStringSet("fired", keep).apply()
    }

    /** "auto" (by location) or an [AppLang] code. */
    var langSetting: String
        get() = sp.getString("lang", "auto") ?: "auto"
        set(v) = sp.edit().putString("lang", v).apply()

    /** Language last resolved from the location. */
    var autoLang: String?
        get() = sp.getString("auto_lang", null)
        set(v) = sp.edit().putString("auto_lang", v).apply()

    val lang: AppLang
        get() = AppLang.byCode(langSetting) ?: AppLang.byCode(autoLang) ?: defaultLang()

    private fun defaultLang(): AppLang =
        AppLang.byCode(java.util.Locale.getDefault().language)?.takeIf { it != AppLang.EN } ?: AppLang.HI

    var scheduledIds: Set<String>
        get() = sp.getStringSet("scheduled", emptySet()) ?: emptySet()
        set(v) = sp.edit().putStringSet("scheduled", HashSet(v)).apply()

    companion object {
        const val SILENT = "silent"
        const val MAX_LEAD_MINUTES = 5
    }
}

data class Shloka(val sanskrit: String, val source: String, val meanings: Map<String, String>) {
    fun text(lang: AppLang): String = Transliterator.convert(sanskrit, lang)
    fun meaning(lang: AppLang): String = meanings[lang.code] ?: meanings["en"] ?: ""
}

fun SandhyaEvent.title(lang: AppLang): String =
    if (lang == AppLang.EN) titleEn else Transliterator.convert(titleSa, lang)

object Shlokas {
    @Volatile private var cache: JSONObject? = null

    fun get(context: Context, key: String): Shloka? {
        val json = cache ?: context.assets.open("shlokas.json").bufferedReader(Charsets.UTF_8)
            .use { JSONObject(it.readText()) }.also { cache = it }
        val o = json.optJSONObject(key) ?: return null
        val meanings = HashMap<String, String>()
        o.optJSONObject("meaning")?.let { m ->
            for (k in m.keys()) meanings[k] = m.optString(k)
        } ?: o.optString("meaning").takeIf { it.isNotEmpty() }?.let { meanings["en"] = it }
        return Shloka(o.optString("sanskrit"), o.optString("source"), meanings)
    }
}
