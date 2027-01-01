package org.kalavidhanam.sandhya

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Expected values were read from ghatika-clock.web.app itself (Asia/Kolkata). */
class TimingsTest {
    private val ist = ZoneId.of("Asia/Kolkata")
    private val fmt = DateTimeFormatter.ofPattern("HH:mm").withZone(ist)

    private fun check(lat: Double, lng: Double, date: String, expected: List<String>) {
        val t = Timings.forDate(LocalDate.parse(date), lat, lng, ist)
        assertNotNull(t)
        val got = SandhyaEvent.entries.map { fmt.format(Instant.ofEpochMilli(t!![it]!!)) }
        assertEquals("$lat,$lng $date", expected, got)
    }

    /** Exact to the second, as the site's own SunCalc gives them (read from the site on 1 Jan 2027). */
    @Test fun exactSeconds() {
        val sec = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ist)
        fun f(t: Long) = sec.format(Instant.ofEpochMilli(t))
        val hyd = Timings.forDate(LocalDate.parse("2027-01-01"), 17.4065, 78.4772, ist)!!
        assertEquals("06:49:36", f(hyd[SandhyaEvent.SUNRISE]!!))
        assertEquals("17:48:16", f(hyd[SandhyaEvent.SUNSET]!!))
        val del = Timings.forDate(LocalDate.parse("2027-01-02"), 28.6139, 77.2090, ist)!!
        assertEquals("07:17:47", f(del[SandhyaEvent.SUNRISE]!!))
        assertEquals("17:30:50", f(del[SandhyaEvent.SUNSET]!!))
    }

    @Test fun hyderabadWinter() = check(17.4065, 78.4772, "2026-12-10",
        listOf("04:54", "05:46", "06:12", "06:38", "09:34", "10:18", "12:08", "16:10", "16:54", "17:38", "18:30"))

    @Test fun hyderabadSummer() = check(17.4065, 78.4772, "2027-06-21",
        listOf("04:18", "05:02", "05:24", "05:46", "09:14", "10:07", "12:17", "17:04", "17:56", "18:48", "19:32"))

    @Test fun delhiWinter() = check(28.6139, 77.2090, "2026-12-10",
        listOf("05:16", "06:11", "06:39", "07:06", "09:50", "10:31", "12:13", "15:58", "16:39", "17:20", "18:15"))

    @Test fun bengaluruEquinox() = check(12.9716, 77.5946, "2027-03-20",
        listOf("04:51", "05:39", "06:03", "06:27", "09:39", "10:27", "12:27", "16:50", "17:38", "18:26", "19:14"))
}
