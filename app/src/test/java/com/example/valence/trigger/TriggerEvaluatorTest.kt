package com.example.valence.trigger

import com.example.valence.trigger.PlaceSignal.ENTERED
import com.example.valence.trigger.PlaceSignal.EXITED
import com.example.valence.trigger.PlaceSignal.INSIDE
import com.example.valence.trigger.PlaceSignal.OUTSIDE
import com.example.valence.trigger.Transition.ARRIVE
import com.example.valence.trigger.Transition.LEAVE
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

class TriggerEvaluatorTest {
    private val zone = ZoneId.of("Asia/Jakarta")
    private val thursday = LocalDate.of(2026, 12, 17)

    private fun at(time: String, day: LocalDate = thursday, zone: ZoneId = this.zone): Instant =
        day.atTime(LocalTime.parse(time)).atZone(zone).toInstant()

    private fun timeOnly(time: String = "09:00") = TriggerSpec(date = thursday, start = LocalTime.parse(time))

    private fun ranged(transition: Transition, start: String = "17:00", end: String = "20:00") = TriggerSpec(
        hasPlace = true, transition = transition, date = thursday,
        start = LocalTime.parse(start), end = LocalTime.parse(end),
    )

    private fun place(spec: TriggerSpec, signal: PlaceSignal, now: Instant) =
        TriggerEvaluator.onPlaceSignal(spec, signal, now, zone)

    // Time only

    @Test fun `time reminder rings at its time`() {
        assertEquals(at("09:00"), TriggerEvaluator.nextOccurrence(timeOnly(), at("08:00"), zone)?.start)
        assertEquals(Outcome.Ring(thursday), TriggerEvaluator.onTimeAlarm(timeOnly(), at("09:00"), zone))
    }

    @Test fun `time reminder does not ring early`() =
        assertEquals(Outcome.Ignore, TriggerEvaluator.onTimeAlarm(timeOnly(), at("08:59"), zone))

    @Test fun `time reminder rings if slightly late and lapses after that`() {
        assertEquals(Outcome.Ring(thursday), TriggerEvaluator.onTimeAlarm(timeOnly(), at("09:09"), zone))
        assertFalse(TriggerEvaluator.hasLapsed(timeOnly(), at("09:09"), zone))
        assertEquals(Outcome.Ignore, TriggerEvaluator.onTimeAlarm(timeOnly(), at("09:11"), zone))
        assertTrue(TriggerEvaluator.hasLapsed(timeOnly(), at("09:11"), zone))
    }

    @Test fun `duplicate time alarm does not ring twice`() =
        assertEquals(
            Outcome.Ignore,
            TriggerEvaluator.onTimeAlarm(timeOnly().copy(lastFiredDay = thursday), at("09:00"), zone),
        )

    @Test fun `done reminder never rings`() {
        assertNull(TriggerEvaluator.nextOccurrence(timeOnly().copy(done = true), at("08:00"), zone))
        val done = ranged(ARRIVE).copy(done = true)
        assertEquals(Outcome.Ignore, place(done, ENTERED, at("18:00")))
    }

    // Repeats

    @Test fun `weekday repeat moves to the next chosen day after ringing`() {
        val spec = timeOnly().copy(date = null, repeatDays = setOf(DayOfWeek.THURSDAY, DayOfWeek.MONDAY))
        assertEquals(thursday, TriggerEvaluator.nextOccurrence(spec, at("08:00"), zone)?.day)
        val fired = spec.copy(lastFiredDay = thursday)
        assertEquals(thursday.plusDays(4), TriggerEvaluator.nextOccurrence(fired, at("09:00"), zone)?.day)
    }

    @Test fun `single weekday repeat wraps to next week`() {
        val spec = timeOnly().copy(date = null, repeatDays = setOf(DayOfWeek.THURSDAY), lastFiredDay = thursday)
        assertEquals(thursday.plusWeeks(1), TriggerEvaluator.nextOccurrence(spec, at("09:01"), zone)?.day)
        assertFalse(TriggerEvaluator.hasLapsed(spec, at("12:00"), zone))
    }

    // Place only

    @Test fun `place-only arrive rings on entering, not on already being there`() {
        val spec = TriggerSpec(hasPlace = true, transition = ARRIVE)
        assertEquals(Outcome.Ring(thursday), place(spec, ENTERED, at("12:00")))
        assertEquals(Outcome.Ignore, place(spec, INSIDE, at("12:00")))
        assertEquals(Outcome.Ignore, place(spec, EXITED, at("12:00")))
    }

    @Test fun `place-only leave rings on exiting only`() {
        val spec = TriggerSpec(hasPlace = true, transition = LEAVE)
        assertEquals(Outcome.Ring(thursday), place(spec, EXITED, at("12:00")))
        assertEquals(Outcome.Ignore, place(spec, OUTSIDE, at("12:00")))
        assertEquals(Outcome.Ignore, place(spec, ENTERED, at("12:00")))
    }

    // Place and range, arrive

    @Test fun `arrive needs both place and range`() {
        assertEquals(Outcome.Ignore, place(ranged(ARRIVE), ENTERED, at("16:59")))
        assertEquals(Outcome.Ring(thursday), place(ranged(ARRIVE), ENTERED, at("18:00")))
        assertEquals(Outcome.Ignore, place(ranged(ARRIVE), ENTERED, at("20:00")))
        assertEquals(Outcome.Ignore, place(ranged(ARRIVE), OUTSIDE, at("18:00")))
    }

    @Test fun `arrive rings when already there as the range starts`() =
        assertEquals(Outcome.Ring(thursday), place(ranged(ARRIVE), INSIDE, at("17:00")))

    @Test fun `arrive rings once per range`() =
        assertEquals(Outcome.Ignore, place(ranged(ARRIVE).copy(lastFiredDay = thursday), ENTERED, at("18:30")))

    @Test fun `range alarm alone never rings a place reminder`() =
        assertEquals(Outcome.Ignore, TriggerEvaluator.onTimeAlarm(ranged(ARRIVE), at("17:00"), zone))

    // Place and range, leave

    @Test fun `leave rings after being inside during the range`() {
        assertEquals(Outcome.RememberInside(thursday), place(ranged(LEAVE), INSIDE, at("17:00")))
        val seen = ranged(LEAVE).copy(lastInsideDay = thursday)
        assertEquals(Outcome.Ignore, place(seen, INSIDE, at("17:30")))
        assertEquals(Outcome.Ring(thursday), place(seen, OUTSIDE, at("18:00")))
    }

    @Test fun `leave does not ring if already gone when the range starts`() {
        assertEquals(Outcome.Ignore, place(ranged(LEAVE), EXITED, at("16:30")))
        assertEquals(Outcome.Ignore, place(ranged(LEAVE), OUTSIDE, at("17:00")))
        val yesterday = ranged(LEAVE).copy(lastInsideDay = thursday.minusDays(1))
        assertEquals(Outcome.Ignore, place(yesterday, OUTSIDE, at("17:00")))
    }

    @Test fun `leave rings on an exit event during the range`() =
        assertEquals(Outcome.Ring(thursday), place(ranged(LEAVE), EXITED, at("18:00")))

    // Midnight and time zones

    @Test fun `range crossing midnight belongs to the day it started`() {
        val spec = ranged(ARRIVE, "22:00", "02:00")
        val friday = thursday.plusDays(1)
        assertEquals(Outcome.Ring(thursday), place(spec, ENTERED, at("01:30", friday)))
        assertEquals(Outcome.Ignore, place(spec, ENTERED, at("02:00", friday)))
        val repeating = spec.copy(date = null, repeatDays = setOf(DayOfWeek.THURSDAY))
        assertEquals(Outcome.Ring(thursday), place(repeating, ENTERED, at("01:30", friday)))
        assertEquals(Outcome.Ignore, place(repeating.copy(lastFiredDay = thursday), ENTERED, at("01:30", friday)))
    }

    @Test fun `one-off range lapses when it ends`() {
        assertFalse(TriggerEvaluator.hasLapsed(ranged(ARRIVE), at("19:59"), zone))
        assertTrue(TriggerEvaluator.hasLapsed(ranged(ARRIVE), at("20:00"), zone))
        assertFalse(TriggerEvaluator.hasLapsed(TriggerSpec(hasPlace = true), at("20:00"), zone))
    }

    @Test fun `reminder follows local time after a time zone change`() {
        val makassar = ZoneId.of("Asia/Makassar")
        assertEquals(
            at("09:00", zone = makassar),
            TriggerEvaluator.nextOccurrence(timeOnly(), at("06:00"), makassar)?.start,
        )
    }

    @Test fun `time skipped by daylight saving still rings that day`() {
        val newYork = ZoneId.of("America/New_York")
        val springForward = LocalDate.of(2026, 3, 8)
        val spec = TriggerSpec(date = springForward, start = LocalTime.of(2, 30))
        assertEquals(
            at("03:30", springForward, newYork),
            TriggerEvaluator.nextOccurrence(spec, at("00:00", springForward, newYork), newYork)?.start,
        )
    }
}
