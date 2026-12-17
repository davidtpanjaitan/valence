package com.example.valence.ui

import android.Manifest
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.valence.R
import com.example.valence.container
import com.example.valence.data.Reminder
import com.example.valence.trigger.Transition
import com.example.valence.trigger.hasLocationAlways
import com.example.valence.trigger.hasPreciseLocation
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit

/**
 * Edits a reminder. [initial] may be an existing reminder or a suggestion to confirm.
 * [suggestedPlace] is a place name that was mentioned but is not saved yet.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderSheet(
    initial: Reminder?,
    canRemove: Boolean,
    onSave: (Reminder) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
    suggestedPlace: String? = null,
) {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val places by context.container.notes.places.collectAsStateWithLifecycle(emptyList())
    val suggested = remember { LocalDateTime.now().plusHours(1).truncatedTo(ChronoUnit.HOURS) }

    var usePlace by remember { mutableStateOf(initial?.placeId != null || suggestedPlace != null) }
    var useTime by remember { mutableStateOf(initial?.startTime != null || !usePlace) }
    var placeId by remember { mutableStateOf(initial?.placeId) }
    var transition by remember { mutableStateOf(initial?.transition ?: Transition.ARRIVE) }
    var start by remember { mutableStateOf(initial?.startTime ?: suggested.toLocalTime()) }
    var end by remember { mutableStateOf(initial?.endTime ?: start.plusHours(2)) }
    var date by remember {
        mutableStateOf(initial?.date?.takeIf { !it.isBefore(LocalDate.now()) } ?: suggested.toLocalDate())
    }
    var days by remember { mutableStateOf(initial?.repeatDays.orEmpty()) }
    var dialog by remember { mutableStateOf<SheetDialog?>(null) }

    val place = places.find { it.id == placeId }
    val endsNextDay = !end.isAfter(start)
    val lastMoment = if (usePlace) (if (endsNextDay) date.plusDays(1) else date).atTime(end) else date.atTime(start)
    val passed = useTime && days.isEmpty() && !lastMoment.isAfter(LocalDateTime.now())
    val valid = !passed && (useTime || usePlace) && (!usePlace || place != null) && !(usePlace && useTime && start == end)

    fun save() = onSave(
        Reminder(
            noteId = 0,
            placeId = placeId.takeIf { usePlace },
            transition = transition,
            date = date.takeIf { useTime && days.isEmpty() },
            repeatDays = if (useTime) days else emptySet(),
            startTime = start.takeIf { useTime },
            endTime = end.takeIf { useTime && usePlace },
        ),
    )
    // The reminder is saved whatever the user answers. The home screen says so if it can't ring yet.
    val askAlways = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { save() }
    fun saveOrAskLocation() {
        if (usePlace && !context.hasLocationAlways()) dialog = SheetDialog.ALWAYS else save()
    }
    val askPrecise = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (Build.VERSION.SDK_INT >= 29 && context.hasPreciseLocation()) {
            askAlways.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        } else {
            save()
        }
    }
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        saveOrAskLocation()
    }

    ModalBottomSheet(
        onDismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.reminder), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                FilterChip(useTime, { useTime = !useTime }, { Text(stringResource(R.string.time)) })
                FilterChip(usePlace, { usePlace = !usePlace }, { Text(stringResource(R.string.place)) })
            }
            if (usePlace) {
                ValueRow(
                    stringResource(R.string.place),
                    place?.name ?: suggestedPlace?.let { stringResource(R.string.add_named_place, it) }
                        ?: stringResource(R.string.choose_place),
                ) { dialog = SheetDialog.PLACE }
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    Transition.entries.forEachIndexed { index, option ->
                        SegmentedButton(
                            selected = transition == option,
                            onClick = { transition = option },
                            shape = SegmentedButtonDefaults.itemShape(index, Transition.entries.size),
                        ) { Text(stringResource(if (option == Transition.ARRIVE) R.string.arrive else R.string.leave)) }
                    }
                }
            }
            if (useTime) {
                ValueRow(
                    stringResource(if (usePlace) R.string.from else R.string.time), formatTime(context, start),
                ) { dialog = SheetDialog.START }
                if (usePlace) {
                    val until = formatTime(context, end)
                    ValueRow(
                        stringResource(R.string.until),
                        if (endsNextDay) stringResource(R.string.next_day, until) else until,
                    ) { dialog = SheetDialog.END }
                }
                if (days.isEmpty()) {
                    ValueRow(stringResource(R.string.date), formatDate(context, date)) { dialog = SheetDialog.DATE }
                }
                Text(
                    stringResource(if (days.isEmpty()) R.string.repeat else R.string.repeat_weekly),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    DayOfWeek.entries.forEach { day ->
                        val name = day.getDisplayName(TextStyle.FULL, locale)
                        FilterChip(
                            selected = day in days,
                            onClick = { days = if (day in days) days - day else days + day },
                            label = {
                                Text(
                                    day.getDisplayName(TextStyle.NARROW, locale), Modifier.fillMaxWidth(),
                                    textAlign = TextAlign.Center,
                                )
                            },
                            modifier = Modifier.weight(1f).semantics { contentDescription = name },
                        )
                    }
                }
            } else if (usePlace) {
                Text(stringResource(R.string.place_only_hint), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (passed) Text(stringResource(R.string.time_passed), color = MaterialTheme.colorScheme.error)
            Button(
                onClick = {
                    if (Build.VERSION.SDK_INT >= 33 && !AlarmReadiness.check(context).notifications) {
                        askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        saveOrAskLocation()
                    }
                },
                enabled = valid,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) { Text(stringResource(R.string.save)) }
            if (canRemove) {
                TextButton(onRemove, Modifier.fillMaxWidth()) { Text(stringResource(R.string.remove)) }
            }
        }
    }

    val close = { dialog = null }
    when (dialog) {
        SheetDialog.START -> TimeDialog(start, { start = it; close() }, close)
        SheetDialog.END -> TimeDialog(end, { end = it; close() }, close)
        SheetDialog.DATE -> DateDialog(date, { date = it; close() }, close)
        SheetDialog.PLACE -> PlaceDialog(places, suggestedPlace.orEmpty(), { placeId = it.id; close() }, close)
        SheetDialog.ALWAYS -> AlertDialog(
            onDismissRequest = close,
            title = { Text(stringResource(R.string.always_title)) },
            text = { Text(stringResource(R.string.always_body)) },
            confirmButton = {
                TextButton({
                    close()
                    if (Build.VERSION.SDK_INT >= 29 && context.hasPreciseLocation()) {
                        askAlways.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                    } else {
                        askPrecise.launch(PRECISE_LOCATION)
                    }
                }) { Text(stringResource(R.string.continue_label)) }
            },
            dismissButton = {
                TextButton({
                    close()
                    save()
                }) { Text(stringResource(R.string.not_now)) }
            },
        )
        null -> Unit
    }
}

private enum class SheetDialog { START, END, DATE, PLACE, ALWAYS }

@Composable
private fun ValueRow(label: String, value: String, onClick: () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(initial: LocalTime, onPick: (LocalTime) -> Unit, onDismiss: () -> Unit) {
    val state = rememberTimePickerState(
        initial.hour, initial.minute, DateFormat.is24HourFormat(LocalContext.current),
    )
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton({ onPick(LocalTime.of(state.hour, state.minute)) }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
        text = { TimePicker(state) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DateDialog(initial: LocalDate, onPick: (LocalDate) -> Unit, onDismiss: () -> Unit) {
    // The picker works in UTC midnights, whatever the phone's time zone.
    fun LocalDate.utcMillis() = atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val today = remember { LocalDate.now() }
    val state = rememberDatePickerState(
        initialSelectedDateMillis = initial.utcMillis(),
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= today.utcMillis()
            override fun isSelectableYear(year: Int) = year >= today.year
        },
    )
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton({
                val millis = state.selectedDateMillis
                if (millis == null) onDismiss()
                else onPick(Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate())
            }) { Text(stringResource(R.string.ok)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    ) { DatePicker(state) }
}
