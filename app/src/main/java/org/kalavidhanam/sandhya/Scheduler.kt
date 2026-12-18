package org.kalavidhanam.sandhya

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import java.time.LocalDate
import java.time.ZoneId

/**
 * Plans one-shot alarms for the rest of today and for all of tomorrow.
 * Runs every night shortly after midnight, after every alarm, on boot, and whenever settings change.
 * An alarm that has rung is recorded in [Prefs.fired] and never scheduled again.
 */
object Scheduler {
    const val ACTION_FIRE = "org.kalavidhanam.sandhya.FIRE"
    const val ACTION_PLAN = "org.kalavidhanam.sandhya.PLAN"
    const val EXTRA_EVENT = "event"
    const val EXTRA_TIME = "time"
    const val EXTRA_ID = "id"
    private const val PLAN_REQUEST_CODE = 9001

    /** When an event's alarm rings: its actual time minus the user's chosen lead (0–5 min). */
    fun ringTime(p: Prefs, e: SandhyaEvent, eventTime: Long): Long = eventTime - p.leadMinutes(e) * 60_000L

    fun canScheduleExact(context: Context): Boolean {
        val am = context.getSystemService(AlarmManager::class.java)
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
    }

    private fun fireIntent(context: Context, id: String): Intent =
        Intent(context, AlarmReceiver::class.java)
            .setAction(ACTION_FIRE)
            .setData(Uri.parse("sandhya://alarm/$id"))

    private fun cancel(context: Context, am: AlarmManager, id: String) {
        val pi = PendingIntent.getBroadcast(
            context, 0, fireIntent(context, id),
            PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE
        )
        if (pi != null) {
            am.cancel(pi)
            pi.cancel()
        }
    }

    /** Upcoming alarms, for display: date to (event to time). */
    fun upcoming(context: Context): List<Pair<LocalDate, Map<SandhyaEvent, Long>>> {
        val p = Prefs(context)
        val lat = p.lat ?: return emptyList()
        val lng = p.lng ?: return emptyList()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        return (0L..1L).mapNotNull { off ->
            val d = today.plusDays(off)
            Timings.forDate(d, lat, lng, zone)?.let { d to it }
        }
    }

    @Synchronized
    fun plan(context: Context) {
        val ctx = context.applicationContext
        val p = Prefs(ctx)
        val am = ctx.getSystemService(AlarmManager::class.java)
        val now = System.currentTimeMillis()
        val exact = canScheduleExact(ctx)

        for (id in p.scheduledIds) cancel(ctx, am, id)
        val scheduled = HashSet<String>()

        if (p.masterEnabled && exact) {
            val fired = p.fired
            val show = PendingIntent.getActivity(
                ctx, 1, Intent(ctx, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            for ((date, times) in upcoming(ctx)) {
                for ((event, t) in times) {
                    val ringAt = ringTime(p, event, t)
                    if (!p.isEnabled(event) || ringAt <= now) continue
                    val id = "$date:${event.key}"
                    if (id in fired) continue
                    val intent = fireIntent(ctx, id)
                        .putExtra(EXTRA_EVENT, event.key)
                        .putExtra(EXTRA_TIME, t)
                        .putExtra(EXTRA_ID, id)
                    val pi = PendingIntent.getBroadcast(
                        ctx, 0, intent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    am.setAlarmClock(AlarmManager.AlarmClockInfo(ringAt, show), pi)
                    scheduled += id
                }
            }
        }
        p.scheduledIds = scheduled

        // Re-plan every night a few minutes after midnight, so the next day's alarms always exist.
        val zone = ZoneId.systemDefault()
        val next = LocalDate.now(zone).plusDays(1).atTime(0, 5).atZone(zone).toInstant().toEpochMilli()
        val planPi = PendingIntent.getBroadcast(
            ctx, PLAN_REQUEST_CODE,
            Intent(ctx, AlarmReceiver::class.java).setAction(ACTION_PLAN),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, planPi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, planPi)

        LocationCheck.schedule(ctx)
    }
}
