package com.example.valence.ui

import android.content.Context
import android.text.format.DateFormat
import com.example.valence.R
import com.example.valence.data.ReminderWithPlace
import com.example.valence.trigger.Transition
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

fun formatTime(context: Context, time: LocalTime): String =
    time.format(DateTimeFormatter.ofPattern(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a"))

fun formatDate(context: Context, date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
    today -> context.getString(R.string.today)
    today.plusDays(1) -> context.getString(R.string.tomorrow)
    else -> {
        val pattern = if (date.year == today.year) "EEEMMMd" else "EEEMMMdy"
        date.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(Locale.getDefault(), pattern)))
    }
}

fun formatDays(context: Context, days: Set<DayOfWeek>): String =
    if (days.size == 7) context.getString(R.string.every_day)
    else days.sorted().joinToString { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }

fun ReminderWithPlace.summary(context: Context): String = with(reminder) {
    val where = place?.let {
        context.getString(if (transition == Transition.ARRIVE) R.string.arriving_at else R.string.leaving_from, it.name)
    }
    val day = if (repeatDays.isNotEmpty()) formatDays(context, repeatDays) else date?.let { formatDate(context, it) }
    val time = startTime?.let { start ->
        val from = formatTime(context, start)
        if (place != null && endTime != null) "$from–${formatTime(context, endTime)}" else from
    }
    val text = listOfNotNull(where, day, time).joinToString(" · ")
    if (isLive) text else context.getString(R.string.done_prefix, text)
}
