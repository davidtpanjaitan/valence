package com.example.valence.trigger

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.example.valence.alarm.AlarmService
import com.example.valence.alarm.runAsync
import com.example.valence.container
import com.example.valence.data.Place
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await

fun Context.hasLocationAlways(): Boolean = granted(Manifest.permission.ACCESS_FINE_LOCATION) &&
    (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || granted(Manifest.permission.ACCESS_BACKGROUND_LOCATION))

fun Context.hasPreciseLocation(): Boolean = granted(Manifest.permission.ACCESS_FINE_LOCATION)

private fun Context.granted(permission: String) =
    ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

/** Keeps Play services geofences in step with the active place reminders. */
class Geofences(private val context: Context) {
    private val client = LocationServices.getGeofencingClient(context)
    private val registered = context.getSharedPreferences("geofences", Context.MODE_PRIVATE)

    /**
     * Registers only what changed, because registering again can swallow a crossing in progress.
     * Pass [force] when Play services may have lost them, such as after a restart.
     */
    @SuppressLint("MissingPermission") // Checked by hasLocationAlways.
    suspend fun sync(wanted: Map<Long, Place>, force: Boolean) {
        if (!context.hasLocationAlways()) {
            registered.edit { clear() }
            return
        }
        val before = registered.all
        val after = wanted.entries.take(MAX_GEOFENCES)
            .associate { (id, place) -> id.toString() to place.run { "$latitude,$longitude,$radiusMeters" } }
        val stale = before.keys - after.keys
        val changed = after.filter { (id, shape) -> force || before[id] != shape }.keys
        try {
            if (stale.isNotEmpty()) client.removeGeofences(stale.toList()).await()
            if (changed.isNotEmpty()) {
                val request = GeofencingRequest.Builder()
                    .setInitialTrigger(0)
                    .addGeofences(changed.map { geofence(it, wanted.getValue(it.toLong())) })
                    .build()
                client.addGeofences(request, pendingIntent()).await()
            }
            registered.edit {
                clear()
                after.forEach { (id, shape) -> putString(id, shape) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Usually location is switched off. Forget everything so the next sync tries again.
            Log.w(TAG, "Could not update geofences", e)
            registered.edit { clear() }
        }
    }

    private fun geofence(id: String, place: Place): Geofence = Geofence.Builder()
        .setRequestId(id)
        .setCircularRegion(place.latitude, place.longitude, place.radiusMeters.toFloat())
        .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_ENTER or Geofence.GEOFENCE_TRANSITION_EXIT)
        .setExpirationDuration(Geofence.NEVER_EXPIRE)
        .build()

    private fun pendingIntent(): PendingIntent {
        // Play services fills in the event, so this one has to be mutable.
        val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(
            context, 0, Intent(context, GeofenceReceiver::class.java), PendingIntent.FLAG_UPDATE_CURRENT or mutable,
        )
    }

    private companion object {
        const val MAX_GEOFENCES = 100
        const val TAG = "Geofences"
    }
}

class GeofenceReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        val scheduler = context.container.scheduler
        runAsync(context) {
            if (event.hasError()) {
                scheduler.sync(forceGeofences = true)
                return@runAsync
            }
            val signal = when (event.geofenceTransition) {
                Geofence.GEOFENCE_TRANSITION_ENTER -> PlaceSignal.ENTERED
                Geofence.GEOFENCE_TRANSITION_EXIT -> PlaceSignal.EXITED
                else -> return@runAsync
            }
            event.triggeringGeofences.orEmpty().mapNotNull { it.requestId.toLongOrNull() }.forEach { id ->
                scheduler.onPlaceSignal(id, signal)?.let { AlarmService.ring(context, it) }
            }
        }
    }
}
