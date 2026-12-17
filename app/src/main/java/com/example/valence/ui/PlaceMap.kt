package com.example.valence.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.valence.R
import com.example.valence.container
import com.example.valence.data.Place
import com.example.valence.map.FoundAddress
import com.example.valence.map.MapSource
import com.example.valence.map.currentLocation
import com.example.valence.map.findAddress
import com.example.valence.speech.PlaceNames
import com.example.valence.trigger.hasPreciseLocation
import com.example.valence.ui.theme.OrbitButton
import kotlinx.coroutines.launch
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapLibreMapOptions
import org.maplibre.android.maps.MapView
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt

private const val STREET_ZOOM = 15.5

/** Full-screen map for adding a place or changing one. The pin stays in the middle and the map moves under it. */
@Composable
fun PlaceMapDialog(initial: Place?, suggestedName: String, onSaved: (Place) -> Unit, onDismiss: () -> Unit) {
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            PlaceMap(initial, suggestedName, onSaved, onDismiss)
        }
    }
}

@Composable
private fun PlaceMap(initial: Place?, suggestedName: String, onSaved: (Place) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var pixelsPerMeter by remember { mutableFloatStateOf(0f) }
    var name by rememberSaveable { mutableStateOf(initial?.name ?: suggestedName) }
    var radius by rememberSaveable { mutableFloatStateOf((initial?.radiusMeters ?: 150).toFloat()) }
    var heardAs by rememberSaveable { mutableStateOf(initial?.heardAs.orEmpty()) }
    var teaching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<FoundAddress>>(emptyList()) }
    var message by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    fun moveTo(latitude: Double, longitude: Double) {
        map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(latitude, longitude), STREET_ZOOM))
    }
    fun locate() {
        busy = true
        message = null
        scope.launch {
            val here = currentLocation(context)
            if (here == null) message = R.string.location_failed else moveTo(here.latitude, here.longitude)
            busy = false
        }
    }
    fun search() {
        val center = map?.cameraPosition?.target ?: return
        if (query.isBlank()) return
        focus.clearFocus()
        busy = true
        message = null
        scope.launch {
            val found = findAddress(context, query.trim(), center.latitude, center.longitude)
            results = found.orEmpty()
            message = if (found == null) R.string.search_offline else if (found.isEmpty()) R.string.search_nothing else null
            busy = false
        }
    }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (context.hasPreciseLocation()) locate() else message = R.string.location_denied
    }
    // A new place starts where the user is. Without permission they can still move the map by hand.
    LaunchedEffect(map != null) {
        if (map != null && initial == null && context.hasPreciseLocation()) locate()
    }

    Column(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            MapCanvas(
                start = initial?.let { LatLng(it.latitude, it.longitude) },
                onReady = { map = it },
                onMove = { pixelsPerMeter = it },
            )
            RadiusAndPin(radius * pixelsPerMeter)
            Column(
                Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextField(
                    query, { query = it }, Modifier.fillMaxWidth().shadow(8.dp, RoundedCornerShape(28.dp)),
                    placeholder = { Text(stringResource(R.string.search_place)) },
                    leadingIcon = {
                        IconButton(onDismiss) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                    },
                    trailingIcon = { if (busy) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp) },
                    singleLine = true,
                    shape = RoundedCornerShape(28.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { search() }),
                    colors = TextFieldDefaults.colors(
                        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
                    ),
                )
                message?.let { Panel { Text(stringResource(it), Modifier.padding(16.dp)) } }
                if (results.isNotEmpty()) {
                    Panel {
                        Column {
                            results.forEach { result ->
                                Text(
                                    result.address,
                                    Modifier.fillMaxWidth().clickable {
                                        moveTo(result.latitude, result.longitude)
                                        if (name.isBlank()) name = query.trim()
                                        results = emptyList()
                                    }.padding(horizontal = 16.dp, vertical = 14.dp),
                                    maxLines = 2,
                                )
                            }
                        }
                    }
                }
            }
            FilledTonalIconButton(
                { if (context.hasPreciseLocation()) locate() else askLocation.launch(PRECISE_LOCATION) },
                Modifier.align(Alignment.BottomEnd).padding(16.dp).size(52.dp),
            ) { Icon(painterResource(R.drawable.ic_my_location), stringResource(R.string.where_i_am)) }
            Text(
                stringResource(R.string.map_credit),
                Modifier.align(Alignment.BottomStart).padding(6.dp)
                    .background(Color.White.copy(alpha = 0.75f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                style = MaterialTheme.typography.labelSmall,
                color = Color.Black,
            )
        }
        Column(
            Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            OutlinedTextField(
                name, { name = it }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.name_place)) },
                placeholder = { Text(stringResource(R.string.place_name_hint)) },
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                singleLine = true,
                trailingIcon = {
                    IconButton({ teaching = true }) {
                        Icon(painterResource(R.drawable.ic_mic), stringResource(R.string.teach_name))
                    }
                },
                supportingText = if (heardAs.isEmpty()) {
                    { Text(stringResource(R.string.teach_name_hint)) }
                } else null,
            )
            if (heardAs.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(R.string.heard_as), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    heardAs.forEach { version ->
                        InputChip(
                            selected = false,
                            onClick = { heardAs = heardAs - version },
                            label = { Text(version) },
                            trailingIcon = {
                                Icon(Icons.Default.Close, stringResource(R.string.forget_version, version), Modifier.size(18.dp))
                            },
                        )
                    }
                }
            }
            Text(
                stringResource(R.string.radius, radius.roundToInt()), Modifier.padding(top = 8.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Slider(radius, { radius = it }, valueRange = 100f..1000f, steps = 17)
            val target = map
            OrbitButton(
                {
                    val center = target?.cameraPosition?.target
                    if (center != null && name.isNotBlank() && !saving) {
                        saving = true
                        // A name that came from speech and was then corrected is one more way it is heard.
                        val versions = PlaceNames.learn(name, heardAs + suggestedName)
                        val place = Place(
                            initial?.id ?: 0, name.trim(), center.latitude, center.longitude, radius.roundToInt(), versions,
                        )
                        scope.launch { onSaved(context.container.notes.savePlace(place)) }
                    }
                },
                Modifier.fillMaxWidth().height(56.dp),
            ) {
                Text(
                    stringResource(if (name.isBlank()) R.string.name_first else R.string.save_place),
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }
    }
    if (teaching) {
        PlaceNameDialog(
            onHeard = { transcripts ->
                teaching = false
                if (name.isBlank()) name = PlaceNames.suggest(transcripts)
                heardAs = PlaceNames.learn(name, heardAs + transcripts)
            },
            onDismiss = { teaching = false },
        )
    }
}

@Composable
private fun Panel(content: @Composable () -> Unit) =
    Surface(Modifier.fillMaxWidth(), RoundedCornerShape(20.dp), shadowElevation = 8.dp, content = content)

/** The circle is the area that counts as being there. */
@Composable
private fun RadiusAndPin(radiusPixels: Float) {
    // The map is light in both themes, so this doesn't follow the theme.
    val color = Color(0xFF5A22E0)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            drawCircle(color.copy(alpha = 0.18f), radiusPixels)
            drawCircle(color, radiusPixels, style = Stroke(2.dp.toPx()))
        }
        // Raised by half its height, so the tip is on the exact spot.
        Icon(Icons.Default.LocationOn, null, Modifier.padding(bottom = 44.dp).size(48.dp), tint = color)
    }
}

@Composable
private fun MapCanvas(start: LatLng?, onReady: (MapLibreMap) -> Unit, onMove: (Float) -> Unit) {
    val context = LocalContext.current
    val background = MaterialTheme.colorScheme.background.toArgb()
    val view = remember {
        MapSource.prepare(context)
        // Indonesia, until something better is known.
        val camera = CameraPosition.Builder()
            .target(start ?: LatLng(-2.5, 118.0)).zoom(if (start == null) 3.5 else STREET_ZOOM).build()
        MapView(
            context,
            MapLibreMapOptions.createFromAttributes(context)
                .camera(camera)
                .textureMode(true) // A dialog can't show the default surface reliably.
                .foregroundLoadColor(background)
                .rotateGesturesEnabled(false)
                .tiltGesturesEnabled(false)
                .compassEnabled(false)
                .logoEnabled(false)
                .attributionEnabled(false), // Shown as text instead.
        )
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(view, lifecycle) {
        view.onCreate(null)
        var started = false
        var resumed = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart().also { started = true }
                Lifecycle.Event.ON_RESUME -> view.onResume().also { resumed = true }
                Lifecycle.Event.ON_PAUSE -> if (resumed) view.onPause().also { resumed = false }
                Lifecycle.Event.ON_STOP -> if (started) view.onStop().also { started = false }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        view.getMapAsync { map ->
            fun measure() {
                val center = map.cameraPosition.target ?: return
                val degrees = 1_000 / (111_320 * cos(Math.toRadians(center.latitude)))
                val from = map.projection.toScreenLocation(center)
                val to = map.projection.toScreenLocation(LatLng(center.latitude, center.longitude + degrees))
                onMove(abs(to.x - from.x) / 1_000)
            }
            map.setStyle(MapSource.STYLE)
            map.addOnCameraMoveListener(::measure)
            map.addOnCameraIdleListener(::measure)
            measure()
            onReady(map)
        }
        onDispose {
            lifecycle.removeObserver(observer)
            if (resumed) view.onPause()
            if (started) view.onStop()
            view.onDestroy()
        }
    }
    AndroidView({ view }, Modifier.fillMaxSize())
}
