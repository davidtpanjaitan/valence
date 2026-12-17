package com.example.valence.data

import com.example.valence.map.OfflineMaps
import com.example.valence.speech.ParsedReminder
import com.example.valence.speech.PlaceNames
import com.example.valence.speech.ReminderParser
import com.example.valence.trigger.ReminderScheduler
import kotlinx.coroutines.flow.Flow
import java.time.LocalDateTime

class NoteRepository(
    database: ValenceDatabase,
    private val scheduler: ReminderScheduler,
    private val offlineMaps: OfflineMaps,
) {
    private val notes = database.notes()
    private val reminders = database.reminders()
    private val placeDao = database.places()

    val places: Flow<List<Place>> = placeDao.observeAll()

    fun observeAll(): Flow<List<NoteWithReminder>> = notes.observeAll()

    fun observe(id: Long): Flow<NoteWithReminder?> = notes.observe(id)

    suspend fun get(id: Long): Note? = notes.get(id)

    suspend fun create(title: String, body: String): Long {
        val now = System.currentTimeMillis()
        return notes.insert(Note(title = title, body = body, createdAt = now, updatedAt = now))
    }

    /** What a spoken text asks to be reminded of, if anything. */
    suspend fun findReminder(text: String): ParsedReminder? =
        ReminderParser.parse(text, LocalDateTime.now(), spokenNames(placeDao.getAll()))

    /** Every way to say a saved place. A real name always beats a misheard version of another one. */
    private fun spokenNames(places: List<Place>): Map<String, Long> {
        val names = places.associate { it.name to it.id }
        val taken = names.keys.map(PlaceNames::normalize)
        return places.flatMap { place -> (place.heardAs - taken.toSet()).map { it to place.id } }.toMap() + names
    }

    /** Stores a spoken note. The words are always kept in full, in case something was misheard. */
    suspend fun createFromSpeech(text: String): Long = create(title = findReminder(text)?.task.orEmpty(), body = text)

    suspend fun updateText(id: Long, title: String, body: String) =
        notes.updateText(id, title, body, System.currentTimeMillis())

    suspend fun delete(noteId: Long) {
        val reminder = reminders.getForNote(noteId)
        reminder?.let(scheduler::cancel)
        notes.delete(noteId)
        if (reminder != null) scheduler.sync()
    }

    /** Adds or changes a place. Reminders that use it follow along, and its map is saved for offline use. */
    suspend fun savePlace(place: Place): Place {
        val saved = if (place.id == 0L) place.copy(id = placeDao.insert(place)) else place.also { placeDao.update(it) }
        scheduler.sync()
        refreshOfflineMaps()
        return saved
    }

    suspend fun refreshOfflineMaps() = offlineMaps.sync(placeDao.getAll())

    suspend fun getPlaces(): List<Place> = placeDao.getAll()

    /** Fails if a reminder still uses the place. */
    suspend fun deletePlace(placeId: Long) {
        placeDao.delete(placeId)
        refreshOfflineMaps()
    }

    /** Deletes a note that has no text left and no reminder. */
    suspend fun deleteIfBare(noteId: Long) {
        if (reminders.getForNote(noteId) == null) notes.delete(noteId)
    }

    /** Replaces the note's reminder. The new one starts fresh, so it can ring again today. */
    suspend fun setReminder(reminder: Reminder) {
        val existing = reminders.getForNote(reminder.noteId)
        val fresh = reminder.copy(
            id = existing?.id ?: 0,
            done = false,
            lastFiredDay = null,
            lastInsideDay = null,
            snoozedUntil = null,
        )
        if (existing == null) reminders.insert(fresh) else reminders.update(fresh)
        scheduler.sync()
    }

    suspend fun removeReminder(noteId: Long) {
        val existing = reminders.getForNote(noteId) ?: return
        scheduler.cancel(existing)
        reminders.delete(existing.id)
        scheduler.sync()
    }
}
