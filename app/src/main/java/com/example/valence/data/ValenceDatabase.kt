package com.example.valence.data

import androidx.room.AutoMigration
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.Update
import kotlinx.coroutines.flow.Flow
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

@Dao
interface NoteDao {
    @Transaction
    @Query("SELECT * FROM Note ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<NoteWithReminder>>

    @Transaction
    @Query("SELECT * FROM Note WHERE id = :id")
    fun observe(id: Long): Flow<NoteWithReminder?>

    @Query("SELECT * FROM Note WHERE id = :id")
    suspend fun get(id: Long): Note?

    @Insert
    suspend fun insert(note: Note): Long

    @Query("UPDATE Note SET title = :title, body = :body, updatedAt = :updatedAt WHERE id = :id")
    suspend fun updateText(id: Long, title: String, body: String, updatedAt: Long)

    @Query("DELETE FROM Note WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM Reminder")
    suspend fun getAll(): List<Reminder>

    @Query("SELECT * FROM Reminder WHERE id = :id")
    suspend fun get(id: Long): Reminder?

    @Query("SELECT * FROM Reminder WHERE noteId = :noteId")
    suspend fun getForNote(noteId: Long): Reminder?

    @Insert
    suspend fun insert(reminder: Reminder): Long

    @Update
    suspend fun update(reminder: Reminder)

    @Query("DELETE FROM Reminder WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface PlaceDao {
    @Query("SELECT * FROM Place ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<Place>>

    @Query("SELECT * FROM Place ORDER BY name COLLATE NOCASE")
    suspend fun getAll(): List<Place>

    @Query("SELECT * FROM Place WHERE id = :id")
    suspend fun get(id: Long): Place?

    @Insert
    suspend fun insert(place: Place): Long

    @Update
    suspend fun update(place: Place)

    @Query("DELETE FROM Place WHERE id = :id")
    suspend fun delete(id: Long)
}

class Converters {
    @TypeConverter fun dateToLong(value: LocalDate?): Long? = value?.toEpochDay()
    @TypeConverter fun longToDate(value: Long?): LocalDate? = value?.let(LocalDate::ofEpochDay)
    @TypeConverter fun timeToInt(value: LocalTime?): Int? = value?.let { it.hour * 60 + it.minute }
    @TypeConverter fun intToTime(value: Int?): LocalTime? = value?.let { LocalTime.of(it / 60, it % 60) }

    @TypeConverter fun linesToText(value: List<String>): String = value.joinToString("\n")
    @TypeConverter fun textToLines(value: String): List<String> = value.lines().filter(String::isNotBlank)

    /** Bit 0 is Monday. */
    @TypeConverter fun daysToMask(value: Set<DayOfWeek>): Long = value.fold(0L) { mask, day -> mask or (1L shl day.ordinal) }
    @TypeConverter fun maskToDays(value: Long): Set<DayOfWeek> =
        DayOfWeek.entries.filterTo(mutableSetOf()) { value and (1L shl it.ordinal) != 0L }
}

@Database(
    entities = [Note::class, Place::class, Reminder::class],
    version = 2,
    autoMigrations = [AutoMigration(from = 1, to = 2)], // Adds Place.heardAs.
)
@TypeConverters(Converters::class)
abstract class ValenceDatabase : RoomDatabase() {
    abstract fun notes(): NoteDao
    abstract fun reminders(): ReminderDao
    abstract fun places(): PlaceDao
}
