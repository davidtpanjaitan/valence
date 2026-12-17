package com.example.valence.ui

import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Context
import android.location.LocationManager
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import androidx.core.location.LocationManagerCompat
import com.example.valence.trigger.hasLocationAlways

/** What the phone currently allows. Anything false can stop or weaken an alarm. */
data class AlarmReadiness(
    val notifications: Boolean,
    val exactAlarms: Boolean,
    val fullScreen: Boolean,
    val battery: Boolean,
    val volume: Boolean,
    /** Only matters for reminders with a place. */
    val location: Boolean,
) {
    val canRing: Boolean get() = notifications && exactAlarms && fullScreen && volume

    companion object {
        fun check(context: Context): AlarmReadiness {
            val notifications = context.getSystemService(NotificationManager::class.java)
            return AlarmReadiness(
                notifications = notifications.areNotificationsEnabled(),
                exactAlarms = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                    context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms(),
                fullScreen = Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE ||
                    notifications.canUseFullScreenIntent(),
                battery = context.getSystemService(PowerManager::class.java)
                    .isIgnoringBatteryOptimizations(context.packageName),
                volume = context.getSystemService(AudioManager::class.java)
                    .getStreamVolume(AudioManager.STREAM_ALARM) > 0,
                location = context.hasLocationAlways() && LocationManagerCompat.isLocationEnabled(
                    context.getSystemService(LocationManager::class.java),
                ),
            )
        }
    }
}
