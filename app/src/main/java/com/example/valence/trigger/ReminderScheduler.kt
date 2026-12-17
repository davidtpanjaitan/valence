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
    private val syncLock = Mutex()

    suspend fun sync() = syncLock.withLock {
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        for (reminder in reminders.getAll()) {
            if (markLapsed(reminder.id, now, zone)) {
                if (reminder.placeId == null) AlarmNotifications.showMissed(context, reminder.id, headline(reminder))
                cancelAlarm(reminder.id, AlarmReceiver.ACTION_RING)
            } else {
                scheduleRing(reminder, now, zone)
            }
            scheduleSnooze(reminder)
        }
    }

    /** Re-reads the reminder so an edit made during [sync] is not overwritten. */
    private suspend fun markLapsed(reminderId: Long, now: Instant, zone: ZoneId): Boolean = database.withTransaction {
        val reminder = reminders.get(reminderId) ?: return@withTransaction false
        TriggerEvaluator.hasLapsed(reminder.spec, now, zone).also { lapsed ->
            if (lapsed) reminders.update(reminder.copy(done = true))
        }
    }

    fun cancel(reminder: Reminder) {
        cancelAlarm(reminder.id, AlarmReceiver.ACTION_RING)
        cancelAlarm(reminder.id, AlarmReceiver.ACTION_SNOOZE_RING)
    }

    /** Returns the alarm to ring, or null if this alarm is stale or already handled. */
    suspend fun onTimeAlarm(reminderId: Long): RingingAlarm? =
        settle(reminderId) { TriggerEvaluator.onTimeAlarm(it.spec, Instant.now(), ZoneId.systemDefault()) }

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
    private suspend fun settle(reminderId: Long, evaluate: (Reminder) -> Outcome): RingingAlarm? {
        val ringing = database.withTransaction {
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
        sync()
        return ringing
    }

    private suspend fun headline(reminder: Reminder): String =
        database.notes().get(reminder.noteId)?.headline.orEmpty()

    private fun scheduleRing(reminder: Reminder, now: Instant, zone: ZoneId) {
        val next = TriggerEvaluator.nextOccurrence(reminder.spec, now, zone)
        if (next == null || reminder.placeId != null) {
            cancelAlarm(reminder.id, AlarmReceiver.ACTION_RING)
        } else {
            setAlarm(next.start.toEpochMilli(), reminder.id, AlarmReceiver.ACTION_RING)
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

    private fun setAlarm(atMillis: Long, reminderId: Long, action: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !alarmManager.canScheduleExactAlarms()) {
            Log.w(TAG, "Exact alarms are not allowed; reminder $reminderId was not scheduled")
            return
        }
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
