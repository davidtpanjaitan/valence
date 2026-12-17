package com.example.valence.ui

import android.database.sqlite.SQLiteConstraintException
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.valence.R
import com.example.valence.container
import com.example.valence.data.Place
import com.example.valence.map.OfflineMapState
import com.example.valence.ui.theme.OrbitButton
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val notes = context.container.notes
    val places by notes.places.collectAsStateWithLifecycle(null)
    val maps by context.container.offlineMaps.states.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Place?>(null) }
    val inUse = stringResource(R.string.place_in_use)
    // Picks up any map that could not be saved earlier.
    LaunchedEffect(Unit) { notes.refreshOfflineMaps() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.saved_places)) },
                navigationIcon = {
                    IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            OrbitButton({ adding = true }, Modifier.height(56.dp)) {
                Icon(Icons.Default.Add, null, Modifier.padding(start = 20.dp))
                Text(
                    stringResource(R.string.add_place), Modifier.padding(start = 10.dp, end = 24.dp),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        },
    ) { insets ->
        LazyColumn(
            Modifier.fillMaxSize().padding(insets),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Text(
                    stringResource(if (places?.isEmpty() == true) R.string.places_empty else R.string.places_intro),
                    Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            items(places.orEmpty(), key = { it.id }) { place ->
                PlaceRow(
                    place, maps[place.id],
                    onClick = { editing = place },
                    onDelete = {
                        scope.launch {
                            try {
                                notes.deletePlace(place.id)
                            } catch (_: SQLiteConstraintException) {
                                snackbar.showSnackbar(inUse)
                            }
                        }
                    },
                )
            }
        }
    }
    if (adding || editing != null) {
        val close = {
            adding = false
            editing = null
        }
        PlaceMapDialog(editing, "", onSaved = { close() }, onDismiss = close)
    }
}

@Composable
private fun PlaceRow(place: Place, map: OfflineMapState?, onClick: () -> Unit, onDelete: () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Default.Place, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(place.name, style = MaterialTheme.typography.titleMedium)
                val status = stringResource(
                    when (map) {
                        OfflineMapState.SAVED -> R.string.map_saved
                        OfflineMapState.SAVING -> R.string.map_saving
                        OfflineMapState.WAITING, null -> R.string.map_waiting
                    },
                )
                Text(
                    "${stringResource(R.string.radius, place.radiusMeters)} · $status",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onDelete) { Icon(Icons.Default.Delete, stringResource(R.string.delete_place, place.name)) }
        }
    }
}
