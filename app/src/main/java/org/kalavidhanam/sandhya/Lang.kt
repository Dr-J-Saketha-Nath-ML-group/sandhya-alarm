package org.kalavidhanam.sandhya

import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.Locale

/** Languages the shlokas, event names and meanings can be shown in. */
enum class AppLang(val code: String, val nativeName: String, val stop: String, val close: String) {
    EN("en", "English (IAST)", "Stop", "Close"),
    HI("hi", "हिन्दी", "रोकें", "बंद करें"),
    MR("mr", "मराठी", "थांबवा", "बंद करा"),
    TE("te", "తెలుగు", "ఆపు", "మూసివేయి"),
    KN("kn", "ಕನ್ನಡ", "ನಿಲ್ಲಿಸು", "ಮುಚ್ಚು"),
    TA("ta", "தமிழ்", "நிறுத்து", "மூடு"),
    ML("ml", "മലയാളം", "നിർത്തുക", "അടയ്ക്കുക"),
    GU("gu", "ગુજરાતી", "અટકાવો", "બંધ કરો"),
    BN("bn", "বাংলা", "থামাও", "বন্ধ করো"),
    OR("or", "ଓଡ଼ିଆ", "ଥମାଅ", "ବନ୍ଦ କର");

    companion object {
        fun byCode(code: String?): AppLang? = entries.firstOrNull { it.code == code }
    }
}

/** Converts Devanagari text into the script of the chosen language. */
object Transliterator {
    private val brahmicBase = mapOf("bn" to 0x0980, "gu" to 0x0A80, "or" to 0x0B00, "te" to 0x0C00, "kn" to 0x0C80, "ml" to 0x0D00)
    private val om = mapOf("bn" to "ওঁ", "gu" to "ૐ", "or" to "ଓଁ", "te" to "ఓం", "kn" to "ಓಂ", "ml" to "ഓം")
    private const val NUKTA = '़'
    private const val VIRAMA = '्'

    fun convert(text: String, lang: AppLang): String = when (lang) {
        AppLang.HI, AppLang.MR -> text
        AppLang.EN -> iast(text)
        AppLang.TA -> tamil(text)
        else -> brahmic(text, lang.code)
    }

    private fun brahmic(s: String, code: String): String {
        val base = brahmicBase[code] ?: return s
        val sb = StringBuilder()
        for (ch in s) {
            val c = ch.code
            when {
                ch == 'ॐ' -> sb.append(om[code])
                ch == NUKTA -> {}
                c in 0x0900..0x097F && c != 0x0964 && c != 0x0965 -> {
                    when {
                        ch == 'व' && (code == "bn" || code == "or") -> sb.append((base + 0x2C).toChar()) // ব / ବ
                        ch == 'य' && code == "or" -> sb.append('ୟ') // ୟ
                        ch == 'ौ' && code == "ml" -> sb.append('ൗ') // modern au sign
                        else -> sb.append((c - 0x0900 + base).toChar())
                    }
                }
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    // Tamil: aspirated/voiced consonants are written with superscript numbers, as in Tamil editions of Sanskrit texts.
    private val taConsonants: Map<Char, Pair<String, String>> = hashMapOf(
        'क' to ("க" to ""), 'ख' to ("க" to "²"), 'ग' to ("க" to "³"), 'घ' to ("க" to "⁴"),
        'ङ' to ("ங" to ""), 'च' to ("ச" to ""), 'छ' to ("ச" to "²"), 'ज' to ("ஜ" to ""),
        'झ' to ("ஜ" to "²"), 'ञ' to ("ஞ" to ""), 'ट' to ("ட" to ""), 'ठ' to ("ட" to "²"),
        'ड' to ("ட" to "³"), 'ढ' to ("ட" to "⁴"), 'ण' to ("ண" to ""), 'त' to ("த" to ""),
        'थ' to ("த" to "²"), 'द' to ("த" to "³"), 'ध' to ("த" to "⁴"), 'न' to ("ந" to ""),
        'प' to ("ப" to ""), 'फ' to ("ப" to "²"), 'ब' to ("ப" to "³"), 'भ' to ("ப" to "⁴"),
        'म' to ("ம" to ""), 'य' to ("ய" to ""), 'र' to ("ர" to ""), 'ल' to ("ல" to ""),
        'व' to ("வ" to ""), 'श' to ("ஶ" to ""), 'ष' to ("ஷ" to ""), 'स' to ("ஸ" to ""),
        'ह' to ("ஹ" to ""), 'ळ' to ("ள" to ""),
    )

    private val taVowels = hashMapOf(
        'अ' to "அ", 'आ' to "ஆ", 'इ' to "இ", 'ई' to "ஈ", 'उ' to "உ", 'ऊ' to "ஊ", 'ऋ' to "ரு", 'ॠ' to "ரூ",
        'ऌ' to "லு", 'ए' to "ஏ", 'ऐ' to "ஐ", 'ओ' to "ஓ", 'औ' to "ஔ",
    )
    private val taSigns = hashMapOf(
        'ा' to "ா", 'ि' to "ி", 'ी' to "ீ", 'ु' to "ு", 'ू' to "ூ", 'ृ' to "்ரு", 'ॄ' to "்ரூ",
        'े' to "ே", 'ै' to "ை", 'ो' to "ோ", 'ौ' to "ௌ", VIRAMA to "்",
    )
    private val taOther = hashMapOf('ं' to "ம்", 'ँ' to "ம்", 'ः' to "ஃ", 'ऽ' to "’", 'ॐ' to "ஓம்")

    private fun tamil(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            val cons = taConsonants[ch]
            if (cons != null) {
                sb.append(cons.first)
                i++
                while (i < s.length && s[i] == NUKTA) i++
                if (i < s.length) taSigns[s[i]]?.let { sb.append(it); i++ }
                sb.append(cons.second)
                continue
            }
            when {
                taVowels[ch] != null -> sb.append(taVowels[ch])
                taSigns[ch] != null -> sb.append(taSigns[ch])
                taOther[ch] != null -> sb.append(taOther[ch])
                ch in '०'..'९' -> sb.append((ch.code - 0x0966 + 0x0BE6).toChar())
                ch == NUKTA -> {}
                else -> sb.append(ch)
            }
            i++
        }
        return sb.toString()
    }

    private val iastConsonants = hashMapOf(
        'क' to "k", 'ख' to "kh", 'ग' to "g", 'घ' to "gh", 'ङ' to "ṅ", 'च' to "c", 'छ' to "ch", 'ज' to "j",
        'झ' to "jh", 'ञ' to "ñ", 'ट' to "ṭ", 'ठ' to "ṭh", 'ड' to "ḍ", 'ढ' to "ḍh", 'ण' to "ṇ", 'त' to "t",
        'थ' to "th", 'द' to "d", 'ध' to "dh", 'न' to "n", 'प' to "p", 'फ' to "ph", 'ब' to "b", 'भ' to "bh",
        'म' to "m", 'य' to "y", 'र' to "r", 'ल' to "l", 'व' to "v", 'श' to "ś", 'ष' to "ṣ", 'स' to "s",
        'ह' to "h", 'ळ' to "ḷ",
    )
    private val iastVowels = hashMapOf(
        'अ' to "a", 'आ' to "ā", 'इ' to "i", 'ई' to "ī", 'उ' to "u", 'ऊ' to "ū", 'ऋ' to "ṛ", 'ॠ' to "ṝ",
        'ऌ' to "ḷ", 'ए' to "e", 'ऐ' to "ai", 'ओ' to "o", 'औ' to "au",
    )
    private val iastSigns = hashMapOf(
        'ा' to "ā", 'ि' to "i", 'ी' to "ī", 'ु' to "u", 'ू' to "ū", 'ृ' to "ṛ", 'ॄ' to "ṝ",
        'े' to "e", 'ै' to "ai", 'ो' to "o", 'ौ' to "au",
    )
    private val iastOther = hashMapOf('ं' to "ṃ", 'ँ' to "m̐", 'ः' to "ḥ", 'ऽ' to "’", '।' to "|", '॥' to "||", 'ॐ' to "oṃ")

    private fun iast(s: String): String {
        val sb = StringBuilder()
        var i = 0
        while (i < s.length) {
            val ch = s[i]
            val cons = iastConsonants[ch]
            if (cons != null) {
                sb.append(cons)
                i++
                while (i < s.length && s[i] == NUKTA) i++
                val sign = if (i < s.length) iastSigns[s[i]] else null
                when {
                    sign != null -> { sb.append(sign); i++ }
                    i < s.length && s[i] == VIRAMA -> i++
                    else -> sb.append('a')
                }
                continue
            }
            when {
                iastVowels[ch] != null -> sb.append(iastVowels[ch])
                iastOther[ch] != null -> sb.append(iastOther[ch])
                ch in '०'..'९' -> sb.append(ch.code - 0x0966)
                ch == NUKTA -> {}
                else -> sb.append(ch)
            }
            i++
        }
        return sb.toString()
    }
}

/** Picks a default language from the state/country of the saved location. */
object LanguageResolver {
    private val byState = mapOf(
        "andhra pradesh" to AppLang.TE, "telangana" to AppLang.TE,
        "karnataka" to AppLang.KN,
        "tamil nadu" to AppLang.TA, "puducherry" to AppLang.TA, "pondicherry" to AppLang.TA,
        "kerala" to AppLang.ML, "lakshadweep" to AppLang.ML,
        "maharashtra" to AppLang.MR, "goa" to AppLang.MR,
        "gujarat" to AppLang.GU,
        "west bengal" to AppLang.BN, "tripura" to AppLang.BN,
        "odisha" to AppLang.OR, "orissa" to AppLang.OR,
    )

    private fun fromAddress(a: Address?, lat: Double, lng: Double): AppLang {
        if (a != null) {
            if (!a.countryCode.equals("IN", ignoreCase = true)) return fromDevice() ?: AppLang.EN
            val state = a.adminArea?.lowercase(Locale.ROOT)?.trim()
            return byState[state] ?: AppLang.HI
        }
        // No geocoder result: inside India's bounding box → device language or Hindi, else English.
        val inIndia = lat in 6.0..37.5 && lng in 68.0..97.5
        return fromDevice() ?: if (inIndia) AppLang.HI else AppLang.EN
    }

    private fun fromDevice(): AppLang? {
        val code = Locale.getDefault().language
        return AppLang.byCode(code)?.takeIf { it != AppLang.EN }
    }

    /** Resolves asynchronously and calls [done] on the main thread. */
    fun resolve(context: Context, lat: Double, lng: Double, done: (AppLang) -> Unit) {
        val main = Handler(Looper.getMainLooper())
        if (!Geocoder.isPresent()) {
            main.post { done(fromAddress(null, lat, lng)) }
            return
        }
        val geocoder = Geocoder(context.applicationContext, Locale.ENGLISH)
        if (Build.VERSION.SDK_INT >= 33) {
            geocoder.getFromLocation(lat, lng, 1, object : Geocoder.GeocodeListener {
                override fun onGeocode(addresses: MutableList<Address>) {
                    main.post { done(fromAddress(addresses.firstOrNull(), lat, lng)) }
                }
                override fun onError(errorMessage: String?) {
                    main.post { done(fromAddress(null, lat, lng)) }
                }
            })
        } else {
            Thread {
                val a = try {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocation(lat, lng, 1)?.firstOrNull()
                } catch (_: Exception) { null }
                main.post { done(fromAddress(a, lat, lng)) }
            }.start()
        }
    }
}
