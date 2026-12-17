package com.example.valence.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.valence.R
import com.example.valence.container
import com.example.valence.trigger.ReminderScheduler
import kotlinx.coroutines.launch

/** Handles exact alarms set by [ReminderScheduler]. */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val reminderId = intent.data?.lastPathSegment?.toLongOrNull() ?: return
        val container = context.container
        runAsync(context) {
            val alarm = when (intent.action) {
                ACTION_RING -> container.scheduler.onTimeAlarm(reminderId)
                ACTION_SNOOZE_RING -> container.scheduler.onSnoozeAlarm(reminderId)
                ACTION_WINDOW -> null.also { container.scheduler.sync() }
                ACTION_TEST -> RingingAlarm(ReminderScheduler.TEST_ID, 0, context.getString(R.string.test_alarm_title))
                else -> null
            }
            if (alarm != null) AlarmService.ring(context, alarm)
        }
    }

    companion object {
        const val ACTION_RING = "com.example.valence.RING"
        const val ACTION_SNOOZE_RING = "com.example.valence.SNOOZE_RING"

        /** A place reminder's time range starts or ends. */
        const val ACTION_WINDOW = "com.example.valence.WINDOW"
        const val ACTION_TEST = "com.example.valence.TEST"
    }
}

/** Alarms are lost on reboot and drift on clock changes, so rebuild them all. */
class RescheduleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action !in HANDLED) return
        runAsync(context) { context.container.scheduler.sync(forceGeofences = true) }
    }

    private companion object {
        val HANDLED = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED",
        )
    }
}

internal fun BroadcastReceiver.runAsync(context: Context, block: suspend (BroadcastReceiver.PendingResult) -> Unit) {
    val pending = goAsync()
    context.container.appScope.launch {
        try {
            block(pending)
        } finally {
            pending.finish()
        }
    }
}
