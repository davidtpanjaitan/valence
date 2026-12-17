package com.example.valence.map

import android.content.Context
import android.util.Log
import com.example.valence.data.Place
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition
import kotlin.coroutines.resume
import kotlin.math.cos

/** Maps come from OpenFreeMap, which is free and needs no key. */
object MapSource {
    const val STYLE = "https://tiles.openfreemap.org/styles/liberty"

    /** OpenFreeMap has no more detail beyond this. The map enlarges these tiles when zoomed in further. */
    const val MAX_ZOOM = 14.0

    /** OpenFreeMap allows up to 3,000 tiles per download. An area for one place needs far fewer. */
    const val MAX_TILES = 3_000L

    private var ready = false

    /** Must run before any map is shown or downloaded. */
    @Synchronized
    fun prepare(context: Context) {
        if (ready) return
        MapLibre.getInstance(context.applicationContext)
        // OpenFreeMap asks apps to name themselves and to use at most four requests at a time.
        HttpRequestUtil.setOkHttpClient(
            OkHttpClient.Builder()
                .dispatcher(Dispatcher().apply { maxRequests = 4; maxRequestsPerHost = 4 })
                .addInterceptor { chain ->
                    chain.proceed(chain.request().newBuilder().header("User-Agent", "Valence/1.0 (Android)").build())
                }
                .build(),
        )
        ready = true
    }
}

enum class OfflineMapState { SAVING, WAITING, SAVED }

/** Keeps a map of the area around every saved place on the phone. */
class OfflineMaps(private val context: Context) {
    private val lock = Mutex()
    private val regions = mutableMapOf<Long, OfflineRegion>()
    private val current = MutableStateFlow<Map<Long, OfflineMapState>>(emptyMap())

    /** Progress by place id. */
    val states: StateFlow<Map<Long, OfflineMapState>> = current.asStateFlow()

    /** Downloads what is missing and deletes maps of places that were moved or removed. */
    suspend fun sync(places: List<Place>) = lock.withLock {
        // MapLibre only accepts these calls on the main thread.
        withContext(Dispatchers.Main) {
            MapSource.prepare(context)
            val manager = OfflineManager.getInstance(context)
            manager.setOfflineMapboxTileCountLimit(MapSource.MAX_TILES)
            val wanted = places.associateBy(::key)
            val existing = manager.regions() ?: return@withContext
            val kept = mutableSetOf<String>()
            for (region in existing) {
                val key = region.metadata.toString(Charsets.UTF_8)
                val place = wanted[key]
                if (place == null || !kept.add(key)) region.remove() else follow(place.id, region)
            }
            for ((key, place) in wanted) {
                if (key !in kept) manager.create(place, key)?.let { follow(place.id, it) }
            }
            val ids = places.mapTo(mutableSetOf()) { it.id }
            regions.keys.retainAll(ids)
            current.update { it.filterKeys(ids::contains) }
        }
    }

    private suspend fun follow(placeId: Long, region: OfflineRegion) {
        regions[placeId] = region
        if (region.isSaved()) {
            current.update { it + (placeId to OfflineMapState.SAVED) }
            return
        }
        current.update { it + (placeId to OfflineMapState.SAVING) }
        region.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                if (status.isComplete) {
                    region.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    Log.i(TAG, "Saved ${status.completedTileCount} tiles, ${status.completedResourceSize / 1024} KB")
                }
                report(if (status.isComplete) OfflineMapState.SAVED else OfflineMapState.SAVING)
            }

            // MapLibre keeps trying by itself once there is a connection.
            override fun onError(error: OfflineRegionError) = report(OfflineMapState.WAITING)

            override fun mapboxTileCountLimitExceeded(limit: Long) = report(OfflineMapState.WAITING)

            private fun report(state: OfflineMapState) = current.update {
                if (regions[placeId] === region) it + (placeId to state) else it
            }
        })
        region.setDownloadState(OfflineRegion.STATE_ACTIVE)
    }

    /** Changes when the place moves or the app switches to another map style, so the map is saved again. */
    private fun key(place: Place) = place.run { "$id,$latitude,$longitude,$radiusMeters,${MapSource.STYLE}" }

    private suspend fun OfflineManager.regions(): List<OfflineRegion>? = suspendCancellableCoroutine { next ->
        listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
            override fun onList(offlineRegions: Array<OfflineRegion>?) = next.resume(offlineRegions?.toList().orEmpty())
            override fun onError(error: String) {
                Log.w(TAG, "Could not list offline maps: $error")
                next.resume(null)
            }
        })
    }

    private suspend fun OfflineManager.create(place: Place, key: String): OfflineRegion? {
        val area = OfflineTilePyramidRegionDefinition(
            MapSource.STYLE, around(place), 0.0, MapSource.MAX_ZOOM, context.resources.displayMetrics.density, false,
        )
        return suspendCancellableCoroutine { next ->
            createOfflineRegion(area, key.toByteArray(), object : OfflineManager.CreateOfflineRegionCallback {
                override fun onCreate(offlineRegion: OfflineRegion) = next.resume(offlineRegion)
                override fun onError(error: String) {
                    Log.w(TAG, "Could not save an offline map: $error")
                    next.resume(null)
                }
            })
        }
    }

    private suspend fun OfflineRegion.isSaved(): Boolean = suspendCancellableCoroutine { next ->
        getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
            override fun onStatus(status: OfflineRegionStatus?) = next.resume(status?.isComplete == true)
            override fun onError(error: String?) = next.resume(false)
        })
    }

    private suspend fun OfflineRegion.remove() = suspendCancellableCoroutine { next ->
        setObserver(null)
        delete(object : OfflineRegion.OfflineRegionDeleteCallback {
            override fun onDelete() = next.resume(Unit)
            override fun onError(error: String) = next.resume(Unit)
        })
    }

    /** At least 3 km in every direction, so there are streets around the place to recognise. */
    private fun around(place: Place): LatLngBounds {
        val reach = maxOf(3_000.0, place.radiusMeters * 4.0)
        val latitude = reach / METERS_PER_DEGREE
        val longitude = reach / (METERS_PER_DEGREE * cos(Math.toRadians(place.latitude)).coerceAtLeast(0.01))
        return LatLngBounds.from(
            place.latitude + latitude, place.longitude + longitude, place.latitude - latitude, place.longitude - longitude,
        )
    }

    private companion object {
        const val METERS_PER_DEGREE = 111_320.0
        const val TAG = "OfflineMaps"
    }
}
