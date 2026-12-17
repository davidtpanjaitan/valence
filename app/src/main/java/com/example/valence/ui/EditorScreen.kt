package com.example.valence.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.valence.R
import com.example.valence.speech.SpeechLanguage

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(onBack: () -> Unit) {
    val model: EditorViewModel = viewModel(factory = EditorViewModel.Factory)
    val reminder by model.reminder.collectAsStateWithLifecycle()
    var showReminder by rememberSaveable { mutableStateOf(false) }
    var speaking by rememberSaveable { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val bodyFocus = remember { FocusRequester() }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { model.flush() }
    LaunchedEffect(model.loaded) { if (model.loaded && model.isNew) bodyFocus.requestFocus() }

    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
                actions = {
                    IconButton({ speaking = true }) {
                        Icon(painterResource(R.drawable.ic_mic), stringResource(R.string.talk))
                    }
                    IconButton({ confirmDelete = true }) { Icon(Icons.Default.Delete, stringResource(R.string.delete)) }
                },
            )
        },
    ) { insets ->
        Column(Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState())) {
            val current = reminder
            PlainField(
                model.title, model::onTitleChange, stringResource(R.string.title_hint),
                MaterialTheme.typography.headlineSmall,
            )
            AssistChip(
                onClick = { showReminder = true },
                label = {
                    Text(current?.summary(LocalContext.current) ?: stringResource(R.string.add_reminder))
                },
                leadingIcon = {
                    Icon(
                        Icons.Default.Notifications, null,
                        tint = if (current?.reminder?.isLive != true) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.primary,
                    )
                },
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            model.redoable?.let { heard ->
                val english = heard.language == SpeechLanguage.ENGLISH
                TextButton(model::redoInOtherLanguage, Modifier.padding(horizontal = 8.dp), enabled = !model.redoing) {
                    Text(
                        stringResource(
                            if (model.redoing) R.string.voice_reading
                            else if (english) R.string.redo_in_indonesian
                            else R.string.redo_in_english,
                        ),
                    )
                }
            }
            PlainField(
                model.body, model::onBodyChange, stringResource(R.string.body_hint),
                MaterialTheme.typography.bodyLarge, Modifier.focusRequester(bodyFocus),
            )
        }
    }

    if (speaking) {
        VoiceSheet(
            onText = {
                speaking = false
                model.onSpoken(it)
            },
            onDismiss = { speaking = false },
        )
    }
    val suggestion = model.suggestion
    if (suggestion != null || showReminder) {
        fun close() {
            showReminder = false
            model.clearSuggestion()
        }
        ReminderSheet(
            initial = suggestion?.toReminder() ?: reminder?.reminder,
            suggestedPlace = suggestion?.unknownPlace,
            canRemove = reminder != null,
            onSave = {
                model.setReminder(it)
                close()
            },
            onRemove = {
                model.removeReminder()
                close()
            },
            onDismiss = ::close,
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.delete_note_title)) },
            text = { Text(stringResource(R.string.delete_note_body)) },
            confirmButton = {
                TextButton({
                    model.delete()
                    onBack()
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton({ confirmDelete = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun PlainField(
    value: String,
    onValueChange: (String) -> Unit,
    hint: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
) {
    TextField(
        value, onValueChange, modifier.fillMaxWidth(),
        textStyle = style,
        placeholder = { Text(hint, style = style) },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}
