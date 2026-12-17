package com.example.valence.alarm

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.valence.R
import com.example.valence.container
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RingingAlarm(val reminderId: Long, val noteId: Long, val title: String) {
    fun displayTitle(context: Context) = title.ifEmpty { context.getString(R.string.untitled_reminder) }
}

/** Plays the alarm until it is dismissed, snoozed or times out. Alarms that overlap wait their turn. */
class AlarmService : Service() {
    private val handler = Handler(Looper.getMainLooper())
    private val timeout = Runnable(::onTimeout)
    private var player: MediaPlayer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getLongExtra(EXTRA_REMINDER_ID, -1) ?: -1
        when (intent?.action) {
            ACTION_RING -> {
                val alarm = RingingAlarm(id, intent.getLongExtra(EXTRA_NOTE_ID, 0), intent.getStringExtra(EXTRA_TITLE).orEmpty())
                queue.update { current -> current.filter { it.reminderId != id } + alarm }
                showCurrent()
                startNoise()
            }
            ACTION_SNOOZE -> {
                val container = container
                container.appScope.launch { container.scheduler.snooze(id) }
                finish(id)
            }
            ACTION_DISMISS -> finish(id)
        }
        if (queue.value.isEmpty()) stopSelf(startId)
        return START_REDELIVER_INTENT
    }

    private fun showCurrent() {
        val current = queue.value.firstOrNull() ?: return
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED
        } else {
            0
        }
        ServiceCompat.startForeground(this, AlarmNotifications.RINGING_ID, AlarmNotifications.ringing(this, current), type)
    }

    private fun finish(reminderId: Long) {
        queue.update { current -> current.filter { it.reminderId != reminderId } }
        if (queue.value.isNotEmpty()) {
            showCurrent()
            startNoise()
        }
    }

    private fun startNoise() {
        handler.removeCallbacks(timeout)
        handler.postDelayed(timeout, TIMEOUT_MILLIS)
        if (player != null) return
        player = createPlayer()
        val pattern = VibrationEffect.createWaveform(longArrayOf(0, 600, 600), 0)
        val vibrator = getSystemService(Vibrator::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(pattern, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(pattern, AUDIO)
        }
    }

    /** Tries the phone's alarm sound first, then other system sounds that may still be readable. */
    private fun createPlayer(): MediaPlayer? = listOfNotNull(
        Settings.System.DEFAULT_ALARM_ALERT_URI,
        RingtoneManager.getValidRingtoneUri(this),
        Settings.System.DEFAULT_RINGTONE_URI,
        Settings.System.DEFAULT_NOTIFICATION_URI,
    ).firstNotNullOfOrNull { uri ->
        val candidate = MediaPlayer()
        try {
            candidate.setAudioAttributes(AUDIO)
            candidate.setWakeMode(this, PowerManager.PARTIAL_WAKE_LOCK)
            candidate.setDataSource(this, uri)
            candidate.isLooping = true
            candidate.prepare()
            candidate.start()
            candidate
        } catch (e: Exception) {
            Log.w(TAG, "Could not play $uri", e)
            candidate.release()
            null
        }
    }

    private fun onTimeout() {
        queue.value.filter { it.reminderId != 0L }.forEach {
            AlarmNotifications.showMissed(this, it.reminderId, it.title)
        }
        queue.value = emptyList()
        stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacks(timeout)
        player?.release()
        player = null
        getSystemService(Vibrator::class.java).cancel()
        queue.value = emptyList()
        super.onDestroy()
    }

    companion object {
        const val ACTION_RING = "ring"
        const val ACTION_DISMISS = "dismiss"
        const val ACTION_SNOOZE = "snooze"
        private const val EXTRA_REMINDER_ID = "reminderId"
        private const val EXTRA_NOTE_ID = "noteId"
        private const val EXTRA_TITLE = "title"
        private const val TIMEOUT_MILLIS = 10 * 60 * 1000L
        private const val TAG = "AlarmService"

        private val AUDIO: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        private val queue = MutableStateFlow<List<RingingAlarm>>(emptyList())

        /** Alarms ringing now. The first one is on screen. */
        val ringing: StateFlow<List<RingingAlarm>> = queue.asStateFlow()

        fun intent(context: Context, action: String, reminderId: Long): Intent =
            Intent(context, AlarmService::class.java).setAction(action).putExtra(EXTRA_REMINDER_ID, reminderId)

        fun ring(context: Context, alarm: RingingAlarm) = ContextCompat.startForegroundService(
            context,
            intent(context, ACTION_RING, alarm.reminderId)
                .putExtra(EXTRA_NOTE_ID, alarm.noteId)
                .putExtra(EXTRA_TITLE, alarm.title),
        )
    }
}
