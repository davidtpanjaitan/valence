package com.example.valence.data

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.example.valence.trigger.Transition
import com.example.valence.trigger.TriggerSpec
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime

@Entity
data class Note(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String = "",
    val body: String = "",
    val createdAt: Long,
    val updatedAt: Long,
) {
    /** What an alarm for this note says. */
    val headline: String
        get() = title.trim().ifEmpty { body.trim().lineSequence().first() }
}

@Entity
data class Place(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Int = 150,
    /** Other ways the speech model writes this name, learned from the user saying it. */
    @ColumnInfo(defaultValue = "") val heardAs: List<String> = emptyList(),
)

@Entity(
    foreignKeys = [
        ForeignKey(Note::class, ["id"], ["noteId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Place::class, ["id"], ["placeId"], onDelete = ForeignKey.RESTRICT),
    ],
    indices = [Index("noteId", unique = true), Index("placeId")],
)
data class Reminder(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val noteId: Long,
    val placeId: Long? = null,
    val transition: Transition = Transition.ARRIVE,
    val date: LocalDate? = null,
    val repeatDays: Set<DayOfWeek> = emptySet(),
    val startTime: LocalTime? = null,
    val endTime: LocalTime? = null,
    val done: Boolean = false,
    val lastFiredDay: LocalDate? = null,
    val lastInsideDay: LocalDate? = null,
    val snoozedUntil: Long? = null,
) {
    /** Still waiting to ring, either for the first time or after a snooze. */
    val isLive: Boolean get() = !done || snoozedUntil != null

    val spec: TriggerSpec
        get() = TriggerSpec(
            hasPlace = placeId != null,
            transition = transition,
            date = date,
            repeatDays = repeatDays,
            start = startTime,
            end = endTime,
            done = done,
            lastFiredDay = lastFiredDay,
            lastInsideDay = lastInsideDay,
        )
}

data class ReminderWithPlace(
    @Embedded val reminder: Reminder,
    @Relation(parentColumn = "placeId", entityColumn = "id") val place: Place?,
)

data class NoteWithReminder(
    @Embedded val note: Note,
    @Relation(entity = Reminder::class, parentColumn = "id", entityColumn = "noteId") val reminder: ReminderWithPlace?,
)
