package com.example.valence.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.valence.alarm.runAsync
import com.example.valence.container
import com.example.valence.data.Reminder
import kotlinx.coroutines.flow.first
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/**
 * Drives reminders from adb, so alarms can be tested with the phone locked:
 *
 *     adb shell am broadcast -n com.example.valence/.debug.TestReceiver -a create --es title "[test]" --ei minutes 1
 *     adb shell am broadcast -n com.example.valence/.debug.TestReceiver -a state --el note 5
 *     adb shell am broadcast -n com.example.valence/.debug.TestReceiver -a delete --el note 5
 */
class TestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val notes = context.container.notes
        val noteId = intent.getLongExtra("note", -1)
        runAsync(context) { result ->
            result.resultData = when (intent.action) {
                "create" -> {
                    val at = LocalDateTime.now().plusMinutes(intent.getIntExtra("minutes", 1).toLong())
                        .truncatedTo(ChronoUnit.MINUTES)
                    val repeats = intent.getBooleanExtra("repeat", false)
                    val id = notes.create(intent.getStringExtra("title") ?: "[test]", "")
                    notes.setReminder(
                        Reminder(
                            noteId = id,
                            date = at.toLocalDate().takeUnless { repeats },
                            repeatDays = if (repeats) setOf(at.dayOfWeek) else emptySet(),
                            startTime = at.toLocalTime(),
                        ),
                    )
                    "note=$id at=$at"
                }
                "state" -> notes.observe(noteId).first()?.reminder
                    ?.run { "done=$done lastFiredDay=$lastFiredDay snoozedUntil=$snoozedUntil" } ?: "none"
                "delete" -> "deleted".also { notes.delete(noteId) }
                else -> "unknown action"
            }
        }
    }
}
