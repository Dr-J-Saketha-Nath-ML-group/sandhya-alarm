package org.kalavidhanam.sandhya

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Scheduler.ACTION_FIRE -> {
                val key = intent.getStringExtra(Scheduler.EXTRA_EVENT)
                val id = intent.getStringExtra(Scheduler.EXTRA_ID)
                val time = intent.getLongExtra(Scheduler.EXTRA_TIME, System.currentTimeMillis())
                if (id != null) Prefs(context).markFired(id)
                // Skip alarms delivered very late (e.g. the phone was off at the time).
                val late = System.currentTimeMillis() - time > 30 * 60_000L
                if (key != null && !late) {
                    val service = Intent(context, AlarmService::class.java)
                        .setAction(AlarmService.ACTION_START)
                        .putExtra(Scheduler.EXTRA_EVENT, key)
                        .putExtra(Scheduler.EXTRA_TIME, time)
                    ContextCompat.startForegroundService(context, service)
                }
                Scheduler.plan(context)
            }
            Scheduler.ACTION_PLAN -> Scheduler.plan(context)
            LocationCheck.ACTION_CHECK -> {
                val result = goAsync()
                LocationCheck.schedule(context) // next hour
                LocationCheck.check(context) { result.finish() }
            }
        }
    }
}

/** Re-creates alarms after reboot, app update, time/zone change or exact-alarm permission change. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Scheduler.plan(context)
    }
}
