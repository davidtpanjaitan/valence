package com.example.valence.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.valence.R
import com.example.valence.ValenceApp
import com.example.valence.speech.Recorder
import com.example.valence.speech.SpeechLanguage
import com.example.valence.speech.Transcriber
import com.example.valence.speech.Transcript
import com.example.valence.ui.theme.Orbit
import com.example.valence.ui.theme.OrbitButton
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

sealed interface VoiceState {
    data object Idle : VoiceState
    data object Listening : VoiceState
    data object Reading : VoiceState
    data class Heard(val transcript: Transcript) : VoiceState
    data class Failed(val message: Int) : VoiceState
}

class VoiceViewModel(private val context: Context, private val transcriber: Transcriber) : ViewModel() {
    private val preferences = context.getSharedPreferences("speech", Context.MODE_PRIVATE)
    private var recorder: Recorder? = null
    private var job: Job? = null

    var state by mutableStateOf<VoiceState>(VoiceState.Idle)
        private set
    var level by mutableFloatStateOf(0f)
        private set
    var language by mutableStateOf(
        SpeechLanguage.entries.find { it.code == preferences.getString("language", null) } ?: SpeechLanguage.AUTO,
    )
        private set

    fun chooseLanguage(value: SpeechLanguage) {
        language = value
        preferences.edit { putString("language", value.code) }
    }

    fun fail(message: Int) {
        state = VoiceState.Failed(message)
    }

    fun listen() {
        if (!transcriber.isSupported) return fail(R.string.voice_unsupported)
        val recorder = Recorder().also { this.recorder = it }
        state = VoiceState.Listening
        job = viewModelScope.launch {
            launch { transcriber.warmUp() }
            val samples = recorder.record { level = it }
            level = 0f
            state = when {
                samples == null -> VoiceState.Failed(R.string.voice_no_microphone)
                Recorder.isSilent(samples) -> VoiceState.Failed(R.string.voice_silent)
                else -> {
                    state = VoiceState.Reading
                    val heard = transcriber.transcribe(samples, language)
                    if (heard == null || heard.text.isEmpty()) VoiceState.Failed(R.string.voice_silent) else VoiceState.Heard(heard)
                }
            }
        }
    }

    /** Ends the recording and starts turning it into text. */
    fun finish() {
        recorder?.stop()
    }

    /** Throws away whatever is in progress. */
    fun reset() {
        recorder?.stop()
        job?.cancel()
        state = VoiceState.Idle
        level = 0f
    }

    override fun onCleared() = reset()

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as ValenceApp
                VoiceViewModel(app, app.container.transcriber)
            }
        }
    }
}

/** Listens straight away, then hands over the text. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceSheet(onText: (Transcript) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val model: VoiceViewModel = viewModel(factory = VoiceViewModel.Factory)
    val deliver by rememberUpdatedState(onText)
    val state = model.state

    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) model.listen() else model.fail(R.string.voice_denied)
    }
    fun start() {
        val allowed = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (allowed) model.listen() else askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
    }
    LaunchedEffect(Unit) { if (model.state == VoiceState.Idle) start() }
    LaunchedEffect(state) {
        if (state is VoiceState.Heard) {
            model.reset()
            deliver(state.transcript)
        }
    }
    // Android silences the microphone in the background, so keep what was said up to now.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { model.finish() }

    ModalBottomSheet(
        onDismissRequest = {
            model.reset()
            onDismiss()
        },
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded)),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            val swell by animateFloatAsState(1f + model.level * 0.25f, label = "level")
            Box(Modifier.size(200.dp), contentAlignment = Alignment.Center) {
                Orbit(Modifier.fillMaxSize().graphicsLayer { scaleX = swell; scaleY = swell })
            }
            Text(
                stringResource(
                    when (state) {
                        VoiceState.Reading, is VoiceState.Heard -> R.string.voice_reading
                        is VoiceState.Failed -> state.message
                        else -> R.string.voice_listening
                    },
                ),
                style = MaterialTheme.typography.titleLarge,
                textAlign = TextAlign.Center,
            )
            if (state is VoiceState.Listening) {
                Text(
                    stringResource(R.string.voice_example),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            if (state is VoiceState.Listening || state is VoiceState.Failed) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SpeechLanguage.entries.forEach { option ->
                        FilterChip(
                            selected = model.language == option,
                            onClick = { model.chooseLanguage(option) },
                            label = {
                                Text(
                                    stringResource(
                                        when (option) {
                                            SpeechLanguage.AUTO -> R.string.language_auto
                                            SpeechLanguage.ENGLISH -> R.string.language_english
                                            SpeechLanguage.INDONESIAN -> R.string.language_indonesian
                                        },
                                    ),
                                )
                            },
                        )
                    }
                }
                OrbitButton(
                    { if (state is VoiceState.Listening) model.finish() else start() },
                    Modifier.fillMaxWidth().height(60.dp),
                ) {
                    Text(
                        stringResource(if (state is VoiceState.Listening) R.string.voice_done else R.string.voice_retry),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
            }
        }
    }
}
