package com.example.valence.alarm

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.valence.MainActivity
import com.example.valence.R
import com.example.valence.trigger.ReminderScheduler

object AlarmNotifications {
    const val RINGING_ID = 1
    const val MONITOR_ID = 2
    private const val MISSED_TAG = "missed"
    private const val CHANNEL_ALARM = "alarm"
    private const val CHANNEL_MISSED = "missed"
    private const val CHANNEL_MONITOR = "monitor"

    fun createChannels(context: Context) {
        val alarm = NotificationChannel(
            CHANNEL_ALARM, context.getString(R.string.channel_alarm), NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            // AlarmService plays the sound and vibration itself.
            setSound(null, null)
            enableVibration(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        val missed = NotificationChannel(
            CHANNEL_MISSED, context.getString(R.string.channel_missed), NotificationManager.IMPORTANCE_DEFAULT,
        )
        val monitor = NotificationChannel(
            CHANNEL_MONITOR, context.getString(R.string.channel_monitor), NotificationManager.IMPORTANCE_LOW,
        )
        context.getSystemService(NotificationManager::class.java)
            .createNotificationChannels(listOf(alarm, missed, monitor))
    }

    fun ringing(context: Context, alarm: RingingAlarm): Notification {
        val fullScreen = PendingIntent.getActivity(
            context, 0, AlarmActivity.intent(context), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CHANNEL_ALARM)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(alarm.displayTitle(context))
            .setContentText(context.getString(R.string.alarm_ringing))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setOngoing(true)
            .setContentIntent(fullScreen)
            .setFullScreenIntent(fullScreen, true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                if (alarm.reminderId != ReminderScheduler.TEST_ID) {
                    addAction(0, context.getString(R.string.snooze), action(context, AlarmService.ACTION_SNOOZE, alarm))
                }
                addAction(0, context.getString(R.string.dismiss), action(context, AlarmService.ACTION_DISMISS, alarm))
            }
            .build()
    }

    /** Shown while GPS is being checked during a place reminder's time range. */
    fun monitoring(context: Context): Notification = NotificationCompat.Builder(context, CHANNEL_MONITOR)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(context.getString(R.string.monitor_title))
        .setContentText(context.getString(R.string.monitor_body))
        .setContentIntent(openApp(context))
        .setOngoing(true)
        .build()

    private fun openApp(context: Context): PendingIntent = PendingIntent.getActivity(
        context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    fun showMissed(context: Context, reminderId: Long, title: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        val notification = NotificationCompat.Builder(context, CHANNEL_MISSED)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title.ifEmpty { context.getString(R.string.untitled_reminder) })
            .setContentText(context.getString(R.string.alarm_missed))
            .setContentIntent(openApp(context))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(context).notify(MISSED_TAG, reminderId.toInt(), notification)
    }

    private fun action(context: Context, action: String, alarm: RingingAlarm): PendingIntent =
        PendingIntent.getService(
            context,
            alarm.reminderId.toInt(),
            AlarmService.intent(context, action, alarm.reminderId),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
}
