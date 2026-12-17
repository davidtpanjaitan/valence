package com.example.valence.ui

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.location.Location
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.valence.R
import com.example.valence.container
import com.example.valence.data.Place
import com.example.valence.trigger.hasPreciseLocation
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlin.math.roundToInt

val PRECISE_LOCATION = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
)

/** Choose a saved place, or save the phone's current spot as a new one. */
@Composable
fun PlaceDialog(places: List<Place>, suggestedName: String, onPick: (Place) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<Int?>(null) }
    var locating by remember { mutableStateOf(false) }
    var found by remember { mutableStateOf<Location?>(null) }

    fun locate() {
        locating = true
        message = null
        scope.launch {
            found = currentLocation(context)
            if (found == null) message = R.string.location_failed
            locating = false
        }
    }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (context.hasPreciseLocation()) locate() else message = R.string.location_denied
    }

    found?.let { spot ->
        NewPlaceDialog(
            suggestedName,
            onSave = { name, radius ->
                scope.launch {
                    onPick(
                        context.container.notes.addPlace(
                            Place(name = name, latitude = spot.latitude, longitude = spot.longitude, radiusMeters = radius),
                        ),
                    )
                }
            },
            onDismiss = onDismiss,
        )
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.choose_place)) },
        text = {
            Column {
                Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                    places.forEach { place ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onPick(place) },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(vertical = 10.dp)) {
                                Text(place.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    stringResource(R.string.radius, place.radiusMeters),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                            IconButton({
                                scope.launch {
                                    try {
                                        context.container.notes.deletePlace(place.id)
                                    } catch (_: SQLiteConstraintException) {
                                        message = R.string.place_in_use
                                    }
                                }
                            }) { Icon(Icons.Default.Delete, stringResource(R.string.delete_place, place.name)) }
                        }
                    }
                }
                message?.let { Text(stringResource(it), Modifier.padding(top = 8.dp), color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton({ if (context.hasPreciseLocation()) locate() else askLocation.launch(PRECISE_LOCATION) }, enabled = !locating) {
                Text(stringResource(if (locating) R.string.finding_location else R.string.add_current_place))
            }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun NewPlaceDialog(suggestedName: String, onSave: (String, Int) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(suggestedName) }
    var radius by remember { mutableFloatStateOf(150f) }
    var saving by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.name_place)) },
        text = {
            Column {
                OutlinedTextField(
                    name, { name = it }, Modifier.fillMaxWidth(),
                    placeholder = { Text(stringResource(R.string.place_name_hint)) }, singleLine = true,
                )
                Text(stringResource(R.string.radius, radius.roundToInt()), Modifier.padding(top = 20.dp))
                Slider(radius, { radius = it }, valueRange = 100f..1000f, steps = 17)
            }
        },
        confirmButton = {
            TextButton({
                saving = true
                onSave(name.trim(), radius.roundToInt())
            }, enabled = name.isNotBlank() && !saving) { Text(stringResource(R.string.save)) }
        },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@SuppressLint("MissingPermission") // Callers check first.
private suspend fun currentLocation(context: Context): Location? = try {
    LocationServices.getFusedLocationProviderClient(context).getCurrentLocation(
        CurrentLocationRequest.Builder()
            .setPriority(Priority.PRIORITY_HIGH_ACCURACY)
            .setMaxUpdateAgeMillis(10_000)
            .setDurationMillis(30_000)
            .build(),
        null,
    ).await()
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    null
}
