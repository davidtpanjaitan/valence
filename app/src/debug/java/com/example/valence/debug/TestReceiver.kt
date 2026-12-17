package com.example.valence.debug

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.valence.alarm.runAsync
import com.example.valence.container
import com.example.valence.data.Place
import com.example.valence.data.Reminder
import com.example.valence.alarm.AlarmService
import com.example.valence.map.currentLocation
import com.example.valence.speech.SpeechLanguage
import com.example.valence.trigger.Transition
import kotlinx.coroutines.flow.first
import java.nio.ByteBuffer
import java.nio.ByteOrder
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
                // Place reminder around lat/lng, or around the phone with `--ez here true` (never printed), whose range starts in `minutes` and lasts `length` minutes.
                "create-place" -> {
                    val from = LocalDateTime.now().plusMinutes(intent.getIntExtra("minutes", 1).toLong())
                        .truncatedTo(ChronoUnit.MINUTES)
                    val until = from.plusMinutes(intent.getIntExtra("length", 5).toLong())
                    val anyTime = intent.getBooleanExtra("anytime", false)
                    val here = if (intent.getBooleanExtra("here", false)) currentLocation(context) else null
                    val place = notes.savePlace(
                        Place(
                            name = "[test] place",
                            latitude = here?.latitude ?: intent.getStringExtra("lat")!!.toDouble(),
                            longitude = here?.longitude ?: intent.getStringExtra("lng")!!.toDouble(),
                        ),
                    )
                    val id = notes.create(intent.getStringExtra("title") ?: "[test]", "")
                    notes.setReminder(
                        Reminder(
                            noteId = id,
                            placeId = place.id,
                            transition = if (intent.getBooleanExtra("leave", false)) Transition.LEAVE else Transition.ARRIVE,
                            date = from.toLocalDate().takeUnless { anyTime },
                            startTime = from.toLocalTime().takeUnless { anyTime },
                            endTime = until.toLocalTime().takeUnless { anyTime },
                        ),
                    )
                    "note=$id place=${place.id} $from..$until"
                }
                "delete-places" -> notes.getPlaces().filter { it.name == "[test] place" }
                    .onEach { notes.deletePlace(it.id) }.size.toString()
                // Moves the test places about 11 km north, which looks the same to the app as the phone leaving them.
                "move-places" -> notes.getPlaces().filter { it.name == "[test] place" }
                    .onEach { notes.savePlace(it.copy(latitude = it.latitude + 0.1)) }.size.toString()
                "stop-ringing" -> context.stopService(Intent(context, AlarmService::class.java)).toString()
                "state" -> notes.observe(noteId).first()?.reminder?.reminder
                    ?.run { "done=$done lastFiredDay=$lastFiredDay lastInsideDay=$lastInsideDay snoozedUntil=$snoozedUntil" } ?: "none"
                // Reads 16 kHz mono 16-bit samples from this app's files directory.
                "transcribe" -> {
                    val bytes = context.filesDir.resolve(intent.getStringExtra("file")!!).readBytes()
                    val shorts = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    val samples = FloatArray(shorts.remaining()) { shorts.get(it) / 32768f }
                    val language = SpeechLanguage.valueOf(intent.getStringExtra("language") ?: "AUTO")
                    val text = context.container.transcriber.transcribe(samples, language)
                    "${text?.language}: ${text?.text} => ${text?.let { notes.findReminder(it.text) }}"
                }
                "delete" -> "deleted".also { notes.delete(noteId) }
                else -> "unknown action"
            }
        }
    }
}
