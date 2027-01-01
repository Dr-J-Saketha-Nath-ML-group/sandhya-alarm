package org.kalavidhanam.sandhya

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

/**
 * "Follow my location": every hour, on the hour, look up where the phone is. If it has moved
 * (more than 10 km), save the new place, recalculate the timings and reschedule the alarms.
 * Needs location permission "Allow all the time", because the check runs while the app is closed.
 */
object LocationCheck {
    const val ACTION_CHECK = "org.kalavidhanam.sandhya.LOCATION_CHECK"
    private const val REQUEST_CODE = 9002
    /** Recalculate only after moving more than this (10 km shifts sunrise by well under a minute). */
    const val MOVED_METERS = 10_000f

    /** True if [loc] is more than [MOVED_METERS] from the place of the last calculation (or none is saved). */
    fun movedFar(prefs: Prefs, loc: Location): Boolean {
        val lat = prefs.lat ?: return true
        val lng = prefs.lng ?: return true
        val d = FloatArray(1)
        Location.distanceBetween(lat, lng, loc.latitude, loc.longitude, d)
        return d[0] > MOVED_METERS
    }

    fun hasBackgroundPermission(context: Context): Boolean {
        val fg = context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val bg = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED
        return fg && bg
    }

    private fun pending(context: Context, flags: Int): PendingIntent? = PendingIntent.getBroadcast(
        context, REQUEST_CODE,
        Intent(context, AlarmReceiver::class.java).setAction(ACTION_CHECK),
        flags or PendingIntent.FLAG_IMMUTABLE
    )

    /** Schedules the next check at the top of the next hour, or cancels checks if the feature is off. */
    fun schedule(context: Context) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(AlarmManager::class.java)
        if (!Prefs(ctx).followLocation || !hasBackgroundPermission(ctx)) {
            pending(ctx, PendingIntent.FLAG_NO_CREATE)?.let { am.cancel(it); it.cancel() }
            return
        }
        val now = System.currentTimeMillis()
        val nextHour = now - Math.floorMod(now, 3_600_000L) + 3_600_000L
        val pi = pending(ctx, PendingIntent.FLAG_UPDATE_CURRENT) ?: return
        if (Scheduler.canScheduleExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextHour, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextHour, pi)
    }

    /** Runs one check (from the hourly alarm). Calls [done] when finished. */
    @SuppressLint("MissingPermission")
    fun check(context: Context, done: () -> Unit) {
        val ctx = context.applicationContext
        val prefs = Prefs(ctx)
        if (!prefs.followLocation || !hasBackgroundPermission(ctx)) { done(); return }
        val lm = ctx.getSystemService(LocationManager::class.java)
        val providers = try { lm.getProviders(true) } catch (_: Exception) { emptyList<String>() }
        if (providers.isEmpty()) { done(); return }

        var finished = false
        val main = Handler(Looper.getMainLooper())
        fun finish(loc: Location?) {
            if (finished) return
            finished = true
            if (loc != null) applyLocation(ctx, loc, done) else done()
        }

        val last = providers.mapNotNull { p -> try { lm.getLastKnownLocation(p) } catch (_: Exception) { null } }
            .maxByOrNull { it.time }
        val recent = last != null && System.currentTimeMillis() - last.time < 30 * 60_000L
        if (recent || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) { finish(last); return }

        // Ask for a fresh fix, but give up after 20 s and use the last known one.
        val provider = when {
            LocationManager.NETWORK_PROVIDER in providers -> LocationManager.NETWORK_PROVIDER
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && LocationManager.FUSED_PROVIDER in providers -> LocationManager.FUSED_PROVIDER
            else -> providers.first()
        }
        val cancel = CancellationSignal()
        main.postDelayed({ cancel.cancel(); finish(last) }, 20_000L)
        try {
            lm.getCurrentLocation(provider, cancel, Executors.newSingleThreadExecutor()) { loc ->
                main.post { finish(loc ?: last) }
            }
        } catch (_: Exception) {
            finish(last)
        }
    }

    private fun applyLocation(ctx: Context, loc: Location, done: () -> Unit) {
        val prefs = Prefs(ctx)
        val oldLat = prefs.lat
        val oldLng = prefs.lng
        val moved = oldLat == null || oldLng == null || movedFar(prefs, loc)
        if (!moved) { done(); return }
        prefs.lat = loc.latitude
        prefs.lng = loc.longitude
        prefs.locationTime = System.currentTimeMillis()
        Scheduler.plan(ctx)
        // Keep the automatic shloka language in step with the new state.
        LanguageResolver.resolve(ctx, loc.latitude, loc.longitude) { lang ->
            prefs.autoLang = lang.code
            done()
        }
    }
}
