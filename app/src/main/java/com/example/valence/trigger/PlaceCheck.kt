package com.example.valence.trigger

/** Turns a GPS reading into "inside", "outside" or "can't tell". */
object PlaceCheck {
    private const val MAX_ERROR_METERS = 100f
    private const val MIN_MARGIN_METERS = 25f

    /** About 90 km/h. Checks are spaced so the phone can't cross the boundary unnoticed for long. */
    private const val MAX_SPEED = 25f
    private const val MIN_INTERVAL_SECONDS = 15L
    private const val MAX_INTERVAL_SECONDS = 180L

    /**
     * Returns null when the reading is too vague to act on, or too close to the edge.
     * Leaving needs a clear margin so that GPS drift at the edge does not count as leaving.
     */
    fun signal(distanceMeters: Float, accuracyMeters: Float, radiusMeters: Int): PlaceSignal? = when {
        accuracyMeters > maxOf(MAX_ERROR_METERS, radiusMeters.toFloat()) -> null
        distanceMeters <= radiusMeters -> PlaceSignal.INSIDE
        distanceMeters > radiusMeters + maxOf(MIN_MARGIN_METERS, accuracyMeters) -> PlaceSignal.OUTSIDE
        else -> null
    }

    /** How long to wait before looking again, given the distance to the nearest boundary. */
    fun intervalSeconds(metersToBoundary: Float): Long =
        (metersToBoundary / MAX_SPEED).toLong().coerceIn(MIN_INTERVAL_SECONDS, MAX_INTERVAL_SECONDS)
}
