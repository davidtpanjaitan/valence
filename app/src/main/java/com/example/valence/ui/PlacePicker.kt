package com.example.valence.ui

import android.Manifest
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.valence.R
import com.example.valence.data.Place

val PRECISE_LOCATION = arrayOf(
    Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION,
)

/** Choose a saved place for a reminder, or add one on the map. */
@Composable
fun PlaceDialog(places: List<Place>, suggestedName: String, onPick: (Place) -> Unit, onDismiss: () -> Unit) {
    // With nothing to choose from, or a new name that was just spoken, go straight to the map.
    var onMap by remember { mutableStateOf(places.isEmpty() || suggestedName.isNotEmpty()) }
    if (onMap) {
        PlaceMapDialog(null, suggestedName, onPick, onDismiss)
        return
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.choose_place)) },
        text = {
            Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                places.forEach { place ->
                    Column(Modifier.fillMaxWidth().clickable { onPick(place) }.padding(vertical = 10.dp)) {
                        Text(place.name, style = MaterialTheme.typography.titleMedium)
                        Text(
                            stringResource(R.string.radius, place.radiusMeters),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton({ onMap = true }) { Text(stringResource(R.string.add_on_map)) } },
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
