package com.example.valence.data

import com.example.valence.trigger.ReminderScheduler
import kotlinx.coroutines.flow.Flow

class NoteRepository(database: ValenceDatabase, private val scheduler: ReminderScheduler) {
    private val notes = database.notes()
    private val reminders = database.reminders()

    fun observeAll(): Flow<List<NoteWithReminder>> = notes.observeAll()

    fun observe(id: Long): Flow<NoteWithReminder?> = notes.observe(id)

    suspend fun get(id: Long): Note? = notes.get(id)

    suspend fun create(title: String, body: String): Long {
        val now = System.currentTimeMillis()
        return notes.insert(Note(title = title, body = body, createdAt = now, updatedAt = now))
    }

    suspend fun updateText(id: Long, title: String, body: String) =
        notes.updateText(id, title, body, System.currentTimeMillis())

    suspend fun delete(noteId: Long) {
        reminders.getForNote(noteId)?.let(scheduler::cancel)
        notes.delete(noteId)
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
    }
}
