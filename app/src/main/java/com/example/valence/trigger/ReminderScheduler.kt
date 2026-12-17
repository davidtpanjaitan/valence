package com.example.valence.trigger

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import androidx.core.net.toUri
import androidx.room.withTransaction
import com.example.valence.MainActivity
import com.example.valence.alarm.AlarmNotifications
import com.example.valence.alarm.AlarmReceiver
import com.example.valence.alarm.RingingAlarm
import com.example.valence.data.Place
import com.example.valence.data.Reminder
import com.example.valence.data.ValenceDatabase
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/**
 * The only place that registers reminder alarms, and the only place that decides a reminder has rung.
 * [sync] is safe to call at any time: it rebuilds every alarm from the database.
 */
class ReminderScheduler(private val context: Context, private val database: ValenceDatabase) {
    private val alarmManager = context.getSystemService(AlarmManager::class.java)
    private val reminders = database.reminders()
    private val places = database.places()
    private val geofences = Geofences(context)
    private val syncLock = Mutex()

    /** Pass [forceGeofences] when Play services may have dropped them, such as after a restart. */
    suspend fun sync(forceGeofences: Boolean = false) = syncLock.withLock {
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        for (reminder in reminders.getAll()) {
            if (markLapsed(reminder.id, now, zone)) {
                if (reminder.placeId == null) AlarmNotifications.showMissed(context, reminder.id, headline(reminder))
                cancelAlarm(reminder.id, AlarmReceiver.ACTION_RING)
                cancelAlarm(reminder.id, AlarmReceiver.ACTION_WINDOW)
            } else {
                scheduleRing(reminder, now, zone)
            }
            scheduleSnooze(reminder)
        }
        syncPlaces(forceGeofences)
    }

    private suspend fun syncPlaces(forceGeofences: Boolean) {
        val places = places.getAll().associateBy { it.id }
        val wanted = reminders.getAll()
            .filter { !it.done && it.placeId != null }
            .mapNotNull { reminder -> places[reminder.placeId]?.let { reminder.id to it } }
            .toMap()
        geofences.sync(wanted, forceGeofences)
        val watching = activePlaceWindows().isNotEmpty() && context.hasLocationAlways()
        if (watching) {
            WindowMonitorService.start(context)
        } else if (WindowMonitorService.isRunning) {
            WindowMonitorService.stop(context)
        }
    }

    /** Reminders whose time range is running now, with their places. */
    suspend fun activePlaceWindows(): List<Pair<Reminder, Place>> {
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        return reminders.getAll()
            .filter { it.placeId != null && TriggerEvaluator.activeWindow(it.spec, now, zone) != null }
            .mapNotNull { reminder -> places.get(checkNotNull(reminder.placeId))?.let { reminder to it } }
    }

    /** Re-reads the reminder so an edit made during [sync] is not overwritten. */
    private suspend fun markLapsed(reminderId: Long, now: Instant, zone: ZoneId): Boolean = database.withTransaction {
        val reminder = reminders.get(reminderId) ?: return@withTransaction false
        TriggerEvaluator.hasLapsed(reminder.spec, now, zone).also { lapsed ->
            if (lapsed) reminders.update(reminder.copy(done = true))
        }
    }

    /** Geofences and GPS checks for a removed reminder are cleaned up by the next [sync]. */
    fun cancel(reminder: Reminder) {
        cancelAlarm(reminder.id, AlarmReceiver.ACTION_RING)
        cancelAlarm(reminder.id, AlarmReceiver.ACTION_WINDOW)
        cancelAlarm(reminder.id, AlarmReceiver.ACTION_SNOOZE_RING)
    }

    /** Returns the alarm to ring, or null if this alarm is stale or already handled. */
    suspend fun onTimeAlarm(reminderId: Long): RingingAlarm? =
        settle(reminderId) { TriggerEvaluator.onTimeAlarm(it.spec, Instant.now(), ZoneId.systemDefault()) }
            .also { sync() }

    /** Returns the alarm to ring if this news about the phone's location completes the reminder. */
    suspend fun onPlaceSignal(reminderId: Long, signal: PlaceSignal): RingingAlarm? =
        settle(reminderId) { TriggerEvaluator.onPlaceSignal(it.spec, signal, Instant.now(), ZoneId.systemDefault()) }
            ?.also { sync() }

    suspend fun onSnoozeAlarm(reminderId: Long): RingingAlarm? = database.withTransaction {
        val reminder = reminders.get(reminderId) ?: return@withTransaction null
        val until = reminder.snoozedUntil ?: return@withTransaction null
        if (until > System.currentTimeMillis() + 5_000) return@withTransaction null
        reminders.update(reminder.copy(snoozedUntil = null))
        RingingAlarm(reminder.id, reminder.noteId, headline(reminder))
    }

    suspend fun snooze(reminderId: Long) {
        val updated = database.withTransaction {
            reminders.get(reminderId)
                ?.copy(snoozedUntil = System.currentTimeMillis() + SNOOZE.toMillis())
                ?.also { reminders.update(it) }
        }
        updated?.let(::scheduleSnooze)
    }

    /** Applies an outcome in one transaction, so two triggers arriving together cannot both ring. */
    private suspend fun settle(reminderId: Long, evaluate: (Reminder) -> Outcome): RingingAlarm? =
        database.withTransaction {
            val reminder = reminders.get(reminderId) ?: return@withTransaction null
            when (val outcome = evaluate(reminder)) {
                Outcome.Ignore -> null
                is Outcome.RememberInside -> {
                    reminders.update(reminder.copy(lastInsideDay = outcome.day))
                    null
                }
                is Outcome.Ring -> {
                    reminders.update(
                        reminder.copy(lastFiredDay = outcome.day, done = reminder.repeatDays.isEmpty(), snoozedUntil = null),
                    )
                    RingingAlarm(reminder.id, reminder.noteId, headline(reminder))
                }
            }
        }

    private suspend fun headline(reminder: Reminder): String =
        database.notes().get(reminder.noteId)?.headline.orEmpty()

    private fun scheduleRing(reminder: Reminder, now: Instant, zone: ZoneId) {
        val next = TriggerEvaluator.nextOccurrence(reminder.spec, now, zone)
        if (next != null && next.end == null) {
            setAlarm(next.start.toEpochMilli(), reminder.id, AlarmReceiver.ACTION_RING)
        } else {
            cancelAlarm(reminder.id, AlarmReceiver.ACTION_RING)
        }
        if (next?.end != null) {
            // Wake at the start of the range to begin GPS checks, then at the end to stop them.
            val edge = if (next.start > now) next.start else next.end
            setWindowAlarm(edge.toEpochMilli(), reminder.id)
        } else {
            cancelAlarm(reminder.id, AlarmReceiver.ACTION_WINDOW)
        }
    }

    private fun scheduleSnooze(reminder: Reminder) {
        val until = reminder.snoozedUntil
        if (until == null) {
            cancelAlarm(reminder.id, AlarmReceiver.ACTION_SNOOZE_RING)
        } else {
            setAlarm(until, reminder.id, AlarmReceiver.ACTION_SNOOZE_RING)
        }
    }

    /** Rings a sample alarm so the user can check that their phone lets it through. */
    fun scheduleTest(delay: Duration) =
        setAlarm(System.currentTimeMillis() + delay.toMillis(), TEST_ID, AlarmReceiver.ACTION_TEST)

    private fun canSetAlarms(): Boolean =
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || alarmManager.canScheduleExactAlarms())
            .also { if (!it) Log.w(TAG, "Exact alarms are not allowed") }

    /** Unlike [setAlarm], this does not show an alarm icon, because nothing rings at this moment. */
    private fun setWindowAlarm(atMillis: Long, reminderId: Long) {
        if (!canSetAlarms()) return
        alarmManager.setExactAndAllowWhileIdle(
            AlarmManager.RTC_WAKEUP, atMillis,
            checkNotNull(pendingIntent(reminderId, AlarmReceiver.ACTION_WINDOW, PendingIntent.FLAG_UPDATE_CURRENT)),
        )
    }

    private fun setAlarm(atMillis: Long, reminderId: Long, action: String) {
        if (!canSetAlarms()) return
        val openApp = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        alarmManager.setAlarmClock(
            AlarmManager.AlarmClockInfo(atMillis, openApp),
            checkNotNull(pendingIntent(reminderId, action, PendingIntent.FLAG_UPDATE_CURRENT)),
        )
    }

    private fun cancelAlarm(reminderId: Long, action: String) {
        pendingIntent(reminderId, action, PendingIntent.FLAG_NO_CREATE)?.let {
            alarmManager.cancel(it)
            it.cancel()
        }
    }

    private fun pendingIntent(reminderId: Long, action: String, flag: Int): PendingIntent? {
        // The data URI keeps each reminder's PendingIntent distinct.
        val intent = Intent(context, AlarmReceiver::class.java)
            .setAction(action)
            .setData("valence://reminder/$reminderId".toUri())
        return PendingIntent.getBroadcast(context, 0, intent, flag or PendingIntent.FLAG_IMMUTABLE)
    }

    companion object {
        const val TEST_ID = 0L
        val SNOOZE: Duration = Duration.ofMinutes(10)
        private const val TAG = "ReminderScheduler"
    }
}
