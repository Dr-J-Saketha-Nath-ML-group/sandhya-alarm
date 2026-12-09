package org.kalavidhanam.sandhya

import java.time.LocalDate
import java.time.ZoneId

/** The eleven daily events, in time order. */
enum class SandhyaEvent(val key: String, val titleSa: String, val titleEn: String) {
    BRAHMA_MUHURTA("a", "ब्राह्म-मुहूर्तः", "Brāhma-muhūrta"),
    PRATAH_START("b", "प्रातः-सन्ध्या आरम्भः", "Prātaḥ-sandhyā begins"),
    PRATAR_ARGHYA_END("k", "प्रातरर्घ्य-उत्तमकाल-समाप्तिः", "Prātar-arghya uttama-kāla ends"),
    SUNRISE("c", "सूर्योदयः", "Sunrise"),
    PRATAH_END("d", "प्रातः-सन्ध्या समाप्तिः", "Prātaḥ-sandhyā ends"),
    MADHYAHNIKA_START("e", "माध्याह्निक-सन्ध्या आरम्भः", "Mādhyāhnika-sandhyā begins"),
    DINA_MADHYA("f", "दिन-मध्यम्", "Midday (dina-madhya)"),
    MADHYAHNIKA_END("g", "माध्याह्निक-सन्ध्या समाप्तिः", "Mādhyāhnika-sandhyā ends"),
    SAYAM_START("h", "सायं-सन्ध्या आरम्भः", "Sāyaṃ-sandhyā begins"),
    SUNSET("i", "सूर्यास्तमयः", "Sunset"),
    SAYAM_END("j", "सायं-सन्ध्या समाप्तिः", "Sāyaṃ-sandhyā ends");

    companion object {
        fun byKey(key: String?): SandhyaEvent? = entries.firstOrNull { it.key == key }
    }
}

/**
 * Same formulas as ghatika-clock.web.app:
 *  night(D) = sunset(D−1) → sunrise(D), day(D) = sunrise(D) → sunset(D), each split into 15 muhūrtas.
 *  (a) brāhma-muhūrta      = night 13/15        (b) prātaḥ-sandhyā start = night 14/15
 *  (k) prātar-arghya uttama-kāla ends = halfway between (b) and sunrise
 *  (c) sunrise                                  (d) prātaḥ-sandhyā end   = day 4/15
 *  (e) mādhyāhnika start   = day 5/15           (f) dina-madhya          = day 1/2
 *  (g) mādhyāhnika end     = day 13/15          (h) sāyaṃ-sandhyā start  = day 14/15
 *  (i) sunset                                   (j) sāyaṃ-sandhyā end    = next night 1/15
 * Times are truncated to the minute, as the site displays them.
 */
object Timings {
    fun forDate(date: LocalDate, lat: Double, lng: Double, zone: ZoneId): Map<SandhyaEvent, Long>? {
        fun noon(d: LocalDate) = d.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        val today = SunCalc.getTimes(noon(date), lat, lng)
        val rise = today.sunrise ?: return null
        val set = today.sunset ?: return null
        val setYesterday = SunCalc.getTimes(noon(date.minusDays(1)), lat, lng).sunset ?: return null
        val riseTomorrow = SunCalc.getTimes(noon(date.plusDays(1)), lat, lng).sunrise ?: return null

        fun part(a: Long, b: Long, num: Int, den: Int): Long = a + (b - a) * num / den
        fun minute(t: Long): Long = t - Math.floorMod(t, 60_000L)

        val pratahStart = part(setYesterday, rise, 14, 15)
        val raw = linkedMapOf(
            SandhyaEvent.BRAHMA_MUHURTA to part(setYesterday, rise, 13, 15),
            SandhyaEvent.PRATAH_START to pratahStart,
            SandhyaEvent.PRATAR_ARGHYA_END to pratahStart + (rise - pratahStart) / 2,
            SandhyaEvent.SUNRISE to rise,
            SandhyaEvent.PRATAH_END to part(rise, set, 4, 15),
            SandhyaEvent.MADHYAHNIKA_START to part(rise, set, 5, 15),
            SandhyaEvent.DINA_MADHYA to part(rise, set, 1, 2),
            SandhyaEvent.MADHYAHNIKA_END to part(rise, set, 13, 15),
            SandhyaEvent.SAYAM_START to part(rise, set, 14, 15),
            SandhyaEvent.SUNSET to set,
            SandhyaEvent.SAYAM_END to part(set, riseTomorrow, 1, 15),
        )
        val out = LinkedHashMap<SandhyaEvent, Long>()
        for ((k, v) in raw) out[k] = minute(v)
        return out
    }
}
