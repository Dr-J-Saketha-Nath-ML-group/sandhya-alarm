package org.kalavidhanam.sandhya

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Plays the sound, vibrates and shows the full-screen ringing page for one event. */
class AlarmService : Service() {
    companion object {
        const val ACTION_START = "org.kalavidhanam.sandhya.START"
        /** Silences the alarm; the ringing screen (and its timer) stays open. */
        const val ACTION_STOP = "org.kalavidhanam.sandhya.STOP"
        /** Silences the alarm and closes the ringing screen. */
        const val ACTION_DISMISS = "org.kalavidhanam.sandhya.DISMISS"
        const val CHANNEL_ID = "sandhya_alarms"
        private const val NOTIFICATION_ID = 42

        fun ensureChannel(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java)
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val ch = NotificationChannel(CHANNEL_ID, "Sandhyā alarms", NotificationManager.IMPORTANCE_HIGH)
                ch.setSound(null, null) // the service plays the chosen sound itself
                ch.enableVibration(false)
                ch.lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                nm.createNotificationChannel(ch)
            }
        }

        fun timeText(t: Long): String =
            DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()).format(Instant.ofEpochMilli(t))
    }

    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private val autoStop = Runnable { stopAlarm(closeScreen = false) }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val event = SandhyaEvent.byKey(intent.getStringExtra(Scheduler.EXTRA_EVENT))
                if (event == null) {
                    stopSelf()
                    return START_NOT_STICKY
                }
                val time = intent.getLongExtra(Scheduler.EXTRA_TIME, System.currentTimeMillis())
                startRinging(event, time)
            }
            ACTION_DISMISS -> stopAlarm(closeScreen = true)
            else -> stopAlarm(closeScreen = false)
        }
        return START_NOT_STICKY
    }

    private fun startRinging(event: SandhyaEvent, time: Long) {
        ensureChannel(this)
        val ringIntent = Intent(this, RingingActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
            .putExtra(Scheduler.EXTRA_EVENT, event.key)
            .putExtra(Scheduler.EXTRA_TIME, time)
        val ringPi = PendingIntent.getActivity(
            this, 2, ringIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPi = PendingIntent.getService(
            this, 3, Intent(this, AlarmService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val shloka = Shlokas.get(this, event.key)
        val lang = Prefs(this).lang
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sun)
            .setContentTitle("${event.title(lang)} · ${timeText(time)}")
            .setContentText(shloka?.text(lang)?.lineSequence()?.firstOrNull() ?: event.titleEn)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(ringPi)
            .setFullScreenIntent(ringPi, true)
            .addAction(0, lang.stop, stopPi)
            .build()

        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, type)

        // Also try to open the ringing page directly (works when the app is allowed to).
        try { startActivity(ringIntent) } catch (_: Exception) { }

        acquireWakeLock()
        val prefs = Prefs(this)
        playSound(prefs.soundUri(event))
        if (prefs.vibrate) startVibration()
        handler.removeCallbacks(autoStop)
        handler.postDelayed(autoStop, prefs.ringMinutes * 60_000L)
    }

    private fun playSound(uriString: String?) {
        releasePlayer()
        if (uriString == Prefs.SILENT) return
        val default = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        val chosen = uriString?.let { Uri.parse(it) }
        for (uri in listOfNotNull(chosen, default).distinct()) {
            try {
                val mp = MediaPlayer()
                mp.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                mp.setDataSource(this, uri)
                mp.isLooping = true
                mp.prepare()
                mp.start()
                player = mp
                return
            } catch (_: Exception) {
                // try the next option (e.g. the chosen file was deleted)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun startVibration() {
        val v = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
            getSystemService(VibratorManager::class.java).defaultVibrator
        else getSystemService(Vibrator::class.java)
        vibrator = v
        val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM).build()
        v?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 700, 900), 0), attrs)
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java)
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "sandhya:ringing").apply {
            setReferenceCounted(false)
            acquire(15 * 60_000L)
        }
    }

    private fun releasePlayer() {
        player?.let {
            try { it.stop() } catch (_: Exception) { }
            it.release()
        }
        player = null
    }

    private fun stopAlarm(closeScreen: Boolean) {
        handler.removeCallbacks(autoStop)
        releasePlayer()
        vibrator?.cancel()
        vibrator = null
        wakeLock?.let { if (it.isHeld) it.release() }
        wakeLock = null
        if (closeScreen) RingingActivity.finishCurrent() else RingingActivity.markSilenced()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoStop)
        releasePlayer()
        vibrator?.cancel()
        wakeLock?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }
}
