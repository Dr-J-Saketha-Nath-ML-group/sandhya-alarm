package org.kalavidhanam.sandhya

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin

/**
 * Port of the modified SunCalc used by https://ghatika-clock.web.app (Kāla-vidhānam):
 *  - sunrise = moment the sun's centre is at −1/3° (rising),
 *  - sunset  = moment the sun's centre is at +1/3° (setting),
 *  - no atmospheric refraction.
 * Original SunCalc (c) 2011-2015 Vladimir Agafonkin, BSD-2-Clause.
 */
object SunCalc {
    private const val RAD = PI / 180.0
    private const val DAY_MS = 86_400_000.0
    private const val J1970 = 2440588.0
    private const val J2000 = 2451545.0
    private const val J0 = 0.0009
    private const val OBLIQUITY = RAD * 23.4397

    class SunTimes(val sunrise: Long?, val sunset: Long?)

    private fun toDays(ms: Long): Double = ms / DAY_MS - 0.5 + J1970 - J2000
    private fun fromJulian(j: Double): Long = ((j + 0.5 - J1970) * DAY_MS).toLong()

    private fun solarMeanAnomaly(d: Double): Double = RAD * (357.5291 + 0.98560028 * d)

    private fun eclipticLongitude(m: Double): Double {
        val c = RAD * (1.9148 * sin(m) + 0.02 * sin(2 * m) + 0.0003 * sin(3 * m))
        return m + c + RAD * 102.9372 + PI
    }

    private fun declination(l: Double): Double = asin(sin(OBLIQUITY) * sin(l))

    /** Sun times for the solar day nearest to [dateMs] (pass local noon of the wanted date). */
    fun getTimes(dateMs: Long, lat: Double, lng: Double): SunTimes {
        val lw = RAD * -lng
        val phi = RAD * lat
        val d = toDays(dateMs)
        val n = Math.round(d - J0 - lw / (2 * PI)).toDouble()
        val ds = J0 + lw / (2 * PI) + n
        val m = solarMeanAnomaly(ds)
        val l = eclipticLongitude(m)
        val dec = declination(l)
        val jNoon = J2000 + ds + 0.0053 * sin(m) - 0.0069 * sin(2 * l)

        fun setJ(h: Double): Double? {
            val x = (sin(h) - sin(phi) * sin(dec)) / (cos(phi) * cos(dec))
            if (x.isNaN() || x < -1.0 || x > 1.0) return null // polar day / night
            val w = acos(x)
            val a = J0 + (w + lw) / (2 * PI) + n
            return J2000 + a + 0.0053 * sin(m) - 0.0069 * sin(2 * l)
        }

        val sunrise = setJ(-RAD / 3.0)?.let { fromJulian(jNoon - (it - jNoon)) }
        val sunset = setJ(RAD / 3.0)?.let { fromJulian(it) }
        return SunTimes(sunrise, sunset)
    }
}
