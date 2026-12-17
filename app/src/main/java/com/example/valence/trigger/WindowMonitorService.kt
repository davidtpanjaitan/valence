package com.example.valence.trigger

import android.annotation.SuppressLint
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.location.Location
import android.os.Build
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.valence.alarm.AlarmNotifications
import com.example.valence.alarm.AlarmService
import com.example.valence.container
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs

/**
 * Checks GPS while a reminder with both a place and a time range is inside its range.
 * Unlike Play services geofences, this works with no network at all.
 */
class WindowMonitorService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val client by lazy { LocationServices.getFusedLocationProviderClient(this) }
    private val lock = Mutex()
    private var intervalSeconds = 0L

    private val callback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val location = result.lastLocation ?: return
            scope.launch { lock.withLock { check(location) } }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            ServiceCompat.startForeground(
                this, AlarmNotifications.MONITOR_ID, AlarmNotifications.monitoring(this),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0,
            )
        } catch (e: RuntimeException) {
            Log.w(TAG, "Not allowed to check location now", e)
            stopSelf()
            return START_NOT_STICKY
        }
        isRunning = true
        scope.launch {
            lock.withLock {
                if (container.scheduler.activePlaceWindows().isEmpty()) stopSelf() else listen(FIRST_INTERVAL_SECONDS)
            }
        }
        return START_STICKY
    }

    private suspend fun check(location: Location) {
        val scheduler = container.scheduler
        var nearest = Float.MAX_VALUE
        for ((reminder, place) in scheduler.activePlaceWindows()) {
            val distance = FloatArray(1)
            Location.distanceBetween(location.latitude, location.longitude, place.latitude, place.longitude, distance)
            nearest = minOf(nearest, abs(distance[0] - place.radiusMeters))
            val signal = PlaceCheck.signal(distance[0], location.accuracy, place.radiusMeters) ?: continue
            scheduler.onPlaceSignal(reminder.id, signal)?.let { AlarmService.ring(this, it) }
        }
        if (scheduler.activePlaceWindows().isEmpty()) stopSelf() else listen(PlaceCheck.intervalSeconds(nearest))
    }

    @SuppressLint("MissingPermission") // The scheduler only starts this with the permission granted.
    private fun listen(seconds: Long) {
        if (seconds == intervalSeconds) return
        intervalSeconds = seconds
        val request = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, seconds * 1000)
            .setMinUpdateIntervalMillis(seconds * 500)
            .setWaitForAccurateLocation(false)
            .build()
        client.requestLocationUpdates(request, callback, Looper.getMainLooper())
    }

    override fun onDestroy() {
        isRunning = false
        client.removeLocationUpdates(callback)
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val FIRST_INTERVAL_SECONDS = 5L
        private const val TAG = "WindowMonitor"

        @Volatile
        var isRunning = false
            private set

        /** Also makes a running monitor look at its reminders again. */
        fun start(context: Context) {
            try {
                ContextCompat.startForegroundService(context, Intent(context, WindowMonitorService::class.java))
            } catch (e: RuntimeException) {
                Log.w(TAG, "Could not start from the background", e)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, WindowMonitorService::class.java))
        }
    }
}
