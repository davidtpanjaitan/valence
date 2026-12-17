package com.example.valence.map

import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.location.Location
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.IOException

/** Where the phone is now, or null if it can't tell. Works without a connection. */
@SuppressLint("MissingPermission") // Callers check first.
suspend fun currentLocation(context: Context): Location? = try {
    LocationServices.getFusedLocationProviderClient(context).getCurrentLocation(
        CurrentLocationRequest.Builder()
            .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            .setMaxUpdateAgeMillis(10_000)
            .setDurationMillis(30_000)
            .build(),
        null,
    ).await()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}

data class FoundAddress(val address: String, val latitude: Double, val longitude: Double)

/** Looks up a place by name, nearest area first. Needs a connection. Returns null when there is none. */
suspend fun findAddress(context: Context, query: String, latitude: Double, longitude: Double): List<FoundAddress>? =
    withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) return@withContext null
        val geocoder = Geocoder(context)
        try {
            @Suppress("DEPRECATION") // The replacement needs Android 13, and this is already off the main thread.
            val nearby = geocoder.getFromLocationName(
                query, 5,
                (latitude - 1).coerceAtLeast(-90.0), (longitude - 1).coerceAtLeast(-180.0),
                (latitude + 1).coerceAtMost(90.0), (longitude + 1).coerceAtMost(180.0),
            ).orEmpty()
            @Suppress("DEPRECATION")
            val found = nearby.ifEmpty { geocoder.getFromLocationName(query, 5).orEmpty() }
            found.map { address ->
                FoundAddress(address.getAddressLine(0) ?: query, address.latitude, address.longitude)
            }
        } catch (_: IOException) {
            null
        }
    }
