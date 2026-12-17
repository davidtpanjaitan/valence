package com.example.valence.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.valence.R
import com.example.valence.container
import com.example.valence.data.NoteWithReminder
import com.example.valence.data.ReminderWithPlace
import kotlinx.coroutines.launch
import com.example.valence.ui.theme.OrbitBrush
import com.example.valence.ui.theme.OrbitButton
import com.example.valence.ui.theme.spaceGlow

@Composable
fun HomeScreen(onOpenNote: (Long) -> Unit, onSpokenNote: (Long) -> Unit, onNewNote: () -> Unit, onPlaces: () -> Unit, onSetup: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var speaking by rememberSaveable { mutableStateOf(false) }
    val notes by remember { context.container.notes.observeAll() }.collectAsStateWithLifecycle(null)
    var ready by remember { mutableStateOf(AlarmReadiness.check(context)) }
    LifecycleResumeEffect(Unit) {
        ready = AlarmReadiness.check(context)
        onPauseOrDispose {}
    }
    val loaded = notes ?: return
    val live = loaded.mapNotNull { it.reminder?.reminder }.filter { it.isLive }
    val showBanner = live.isNotEmpty() && (!ready.canRing || (!ready.location && live.any { it.placeId != null }))

    Scaffold(
        modifier = Modifier.spaceGlow(),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        floatingActionButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalButton(onNewNote, Modifier.height(56.dp)) {
                    Icon(Icons.Default.Add, null)
                    Text(
                        stringResource(R.string.new_note), Modifier.padding(start = 8.dp),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                OrbitButton({ speaking = true }, Modifier.size(72.dp)) {
                    Icon(painterResource(R.drawable.ic_mic), stringResource(R.string.talk), Modifier.size(30.dp))
                }
            }
        },
    ) { insets ->
        LazyVerticalStaggeredGrid(
            columns = StaggeredGridCells.Adaptive(160.dp),
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp, end = 16.dp,
                top = insets.calculateTopPadding() + 8.dp,
                bottom = insets.calculateBottomPadding() + 96.dp,
            ),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalItemSpacing = 10.dp,
        ) {
            item(span = StaggeredGridItemSpan.FullLine) {
                Row(Modifier.padding(start = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.app_name), Modifier.weight(1f), style = MaterialTheme.typography.headlineLarge)
                    IconButton(onPlaces) { Icon(Icons.Default.Place, stringResource(R.string.saved_places)) }
                    IconButton(onSetup) { Icon(Icons.Default.Settings, stringResource(R.string.setup)) }
                }
            }
            if (showBanner) {
                item(span = StaggeredGridItemSpan.FullLine) { SetupBanner(onSetup) }
            }
            if (loaded.isEmpty()) {
                item(span = StaggeredGridItemSpan.FullLine) { EmptyNotes() }
            }
            items(loaded, key = { it.note.id }) { NoteCard(it, onClick = { onOpenNote(it.note.id) }) }
        }
    }

    if (speaking) {
        VoiceSheet(
            onText = { heard ->
                speaking = false
                context.container.transcriber.latest = heard
                scope.launch { onSpokenNote(context.container.notes.createFromSpeech(heard.text)) }
            },
            onDismiss = { speaking = false },
        )
    }
}

@Composable
private fun SetupBanner(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Text(stringResource(R.string.setup_banner), Modifier.fillMaxWidth().padding(16.dp))
    }
}

@Composable
private fun EmptyNotes() {
    Column(
        Modifier.fillMaxWidth().padding(top = 96.dp, start = 32.dp, end = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(painterResource(R.drawable.valence_mark), null, Modifier.width(220.dp))
        Spacer(Modifier.height(20.dp))
        Text(stringResource(R.string.home_empty_title), style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.home_empty_body),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun NoteCard(item: NoteWithReminder, onClick: () -> Unit) {
    val title = item.note.title.trim()
    val body = item.note.body.trim()
    val live = item.reminder?.reminder?.isLive == true
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = if (live) BorderStroke(1.5.dp, OrbitBrush) else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (title.isNotEmpty() || body.isEmpty()) {
                Text(
                    title.ifEmpty { stringResource(R.string.untitled_note) },
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (body.isNotEmpty()) {
                Text(
                    body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 8,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            item.reminder?.let { ReminderLabel(it) }
        }
    }
}

@Composable
fun ReminderLabel(item: ReminderWithPlace, modifier: Modifier = Modifier) {
    val color = with(MaterialTheme.colorScheme) { if (item.reminder.isLive) primary else onSurfaceVariant }
    val icon = if (item.place == null) Icons.Default.Notifications else Icons.Default.Place
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box { Icon(icon, null, Modifier.size(16.dp), tint = color) }
        Spacer(Modifier.width(6.dp))
        Text(item.summary(LocalContext.current), style = MaterialTheme.typography.labelLarge, color = color)
    }
}
