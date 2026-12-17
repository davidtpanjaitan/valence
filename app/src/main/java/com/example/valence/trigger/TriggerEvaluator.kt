package com.example.valence.trigger

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

enum class Transition { ARRIVE, LEAVE }

/** The parts of a reminder that decide when it rings. */
data class TriggerSpec(
    val hasPlace: Boolean = false,
    val transition: Transition = Transition.ARRIVE,
    /** Day of a one-off reminder. Ignored when [repeatDays] is not empty. */
    val date: LocalDate? = null,
    val repeatDays: Set<DayOfWeek> = emptySet(),
    val start: LocalTime? = null,
    /** End of the time range. At or before [start] means it ends the next day. */
    val end: LocalTime? = null,
    val done: Boolean = false,
    val lastFiredDay: LocalDate? = null,
    /** Last occurrence during which the phone was seen inside the place. */
    val lastInsideDay: LocalDate? = null,
)

/** One scheduled instance of a reminder, identified by the day it starts on. */
data class Occurrence(val day: LocalDate, val start: Instant, val end: Instant?)

enum class PlaceSignal {
    /** The phone crossed the boundary. */
    ENTERED, EXITED,

    /** A location check, with no crossing implied. */
    INSIDE, OUTSIDE,
}

sealed interface Outcome {
    data object Ignore : Outcome
    data class RememberInside(val day: LocalDate) : Outcome
    data class Ring(val day: LocalDate) : Outcome
}

/** Every rule for when a reminder rings. Has no Android dependencies so it can be fully unit tested. */
object TriggerEvaluator {
    /** A time reminder still rings if it is handled this late, for example just after a restart. */
    val LATE_GRACE: Duration = Duration.ofMinutes(10)

    private val EARLY_TOLERANCE: Duration = Duration.ofSeconds(5)

    /** The current or next occurrence that can still ring, or null if there is none. */
    fun nextOccurrence(spec: TriggerSpec, now: Instant, zone: ZoneId): Occurrence? {
        if (spec.done || spec.start == null) return null
        val today = now.atZone(zone).toLocalDate()
        val days = if (spec.repeatDays.isEmpty()) {
            listOfNotNull(spec.date)
        } else {
            // Yesterday's range may still be running if it crosses midnight.
            (-1L..8L).map(today::plusDays).filter { it.dayOfWeek in spec.repeatDays }
        }
        return days
            .filter { spec.lastFiredDay == null || it > spec.lastFiredDay }
            .map { occurrenceOn(spec, it, zone) }
            .firstOrNull { occurrence ->
                if (occurrence.end != null) occurrence.end > now
                else occurrence.start >= now - LATE_GRACE
            }
    }

    /** The time range that is running right now and has not rung yet. */
    fun activeWindow(spec: TriggerSpec, now: Instant, zone: ZoneId): Occurrence? =
        nextOccurrence(spec, now, zone)?.takeIf { it.end != null && it.start <= now }

    /** True when a one-off reminder's time has gone by without it ringing. */
    fun hasLapsed(spec: TriggerSpec, now: Instant, zone: ZoneId): Boolean =
        !spec.done && spec.start != null && nextOccurrence(spec, now, zone) == null

    /** A scheduled alarm went off for a time-only reminder. */
    fun onTimeAlarm(spec: TriggerSpec, now: Instant, zone: ZoneId): Outcome {
        if (spec.hasPlace) return Outcome.Ignore
        val occurrence = nextOccurrence(spec, now, zone) ?: return Outcome.Ignore
        return if (occurrence.start <= now + EARLY_TOLERANCE) Outcome.Ring(occurrence.day) else Outcome.Ignore
    }

    /** New information about where the phone is relative to the reminder's place. */
    fun onPlaceSignal(spec: TriggerSpec, signal: PlaceSignal, now: Instant, zone: ZoneId): Outcome {
        if (!spec.hasPlace || spec.done) return Outcome.Ignore
        val inside = signal == PlaceSignal.ENTERED || signal == PlaceSignal.INSIDE

        if (spec.start == null) {
            // With no time range, only crossing the boundary counts. Already being there does not.
            val crossed = when (spec.transition) {
                Transition.ARRIVE -> signal == PlaceSignal.ENTERED
                Transition.LEAVE -> signal == PlaceSignal.EXITED
            }
            return if (crossed) Outcome.Ring(now.atZone(zone).toLocalDate()) else Outcome.Ignore
        }

        val window = activeWindow(spec, now, zone) ?: return Outcome.Ignore
        return when (spec.transition) {
            Transition.ARRIVE -> if (inside) Outcome.Ring(window.day) else Outcome.Ignore
            Transition.LEAVE -> when {
                inside && spec.lastInsideDay == window.day -> Outcome.Ignore
                inside -> Outcome.RememberInside(window.day)
                signal == PlaceSignal.EXITED || spec.lastInsideDay == window.day -> Outcome.Ring(window.day)
                else -> Outcome.Ignore
            }
        }
    }

    private fun occurrenceOn(spec: TriggerSpec, day: LocalDate, zone: ZoneId): Occurrence {
        val start = checkNotNull(spec.start)
        val end = spec.end?.takeIf { spec.hasPlace }
        return Occurrence(
            day = day,
            start = day.atTime(start).atZone(zone).toInstant(),
            end = end?.let { (if (it > start) day else day.plusDays(1)).atTime(it).atZone(zone).toInstant() },
        )
    }
}
