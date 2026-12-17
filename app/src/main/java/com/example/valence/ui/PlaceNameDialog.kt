package com.example.valence.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.example.valence.R
import com.example.valence.container
import com.example.valence.speech.Recorder
import com.example.valence.speech.SpeechLanguage
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay

private const val TIMES = 3

/**
 * Listens to a place's name three times. Each recording is read as English and as Indonesian, because a reminder that
 * mentions the place may be spoken in either.
 */
@Composable
fun PlaceNameDialog(onHeard: (List<String>) -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val transcriber = context.container.transcriber
    val deliver by rememberUpdatedState(onHeard)
    var allowed by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED,
        )
    }
    var done by remember { mutableIntStateOf(0) }
    var missed by remember { mutableStateOf(false) }
    var level by remember { mutableFloatStateOf(0f) }
    var problem by remember { mutableStateOf<Int?>(null) }

    val askMicrophone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) allowed = true else problem = R.string.voice_denied
    }
    LaunchedEffect(allowed) {
        if (!transcriber.isSupported) {
            problem = R.string.voice_unsupported
            return@LaunchedEffect
        }
        if (!allowed) {
            askMicrophone.launch(Manifest.permission.RECORD_AUDIO)
            return@LaunchedEffect
        }
        // Reading starts while the user is still talking, so there is less to wait for at the end.
        val readings = mutableListOf<Deferred<String?>>()
        while (done < TIMES) {
            val samples = Recorder().record(untilQuiet = true) { level = it }
            level = 0f
            if (samples == null) {
                problem = R.string.voice_no_microphone
                return@LaunchedEffect
            }
            missed = Recorder.isSilent(samples)
            if (missed) continue
            for (language in listOf(SpeechLanguage.ENGLISH, SpeechLanguage.INDONESIAN)) {
                readings += async { transcriber.transcribe(samples, language)?.text }
            }
            done++
            delay(250)
        }
        deliver(readings.awaitAll().filterNotNull())
    }
    // Android silences the microphone in the background.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { if (allowed) onDismiss() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.teach_title)) },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Text(stringResource(R.string.teach_intro))
                Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    repeat(TIMES) { index ->
                        val swell = if (index == done) 1f + level * 0.6f else 1f
                        Box(
                            Modifier.size(22.dp).graphicsLayer { scaleX = swell; scaleY = swell }.background(
                                if (index < done) MaterialTheme.colorScheme.primary
                                else if (index == done) MaterialTheme.colorScheme.tertiary
                                else MaterialTheme.colorScheme.outlineVariant,
                                CircleShape,
                            ),
                        )
                    }
                }
                val failed = problem
                Text(
                    when {
                        failed != null -> stringResource(failed)
                        done == TIMES -> stringResource(R.string.voice_reading)
                        missed -> stringResource(R.string.teach_again, done + 1)
                        else -> stringResource(R.string.teach_listening, done + 1)
                    },
                    Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center,
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
