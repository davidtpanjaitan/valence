package com.example.valence.alarm

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.valence.R
import com.example.valence.trigger.ReminderScheduler
import com.example.valence.ui.formatTime
import com.example.valence.ui.theme.Orbit
import com.example.valence.ui.theme.OrbitButton
import com.example.valence.ui.theme.ValenceTheme
import com.example.valence.ui.theme.spaceGlow
import kotlinx.coroutines.delay
import java.time.LocalTime

/** Full-screen alarm, shown over the lock screen. */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON,
            )
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContent {
            val ringing by AlarmService.ringing.collectAsStateWithLifecycle()
            val current = ringing.firstOrNull()
            LaunchedEffect(current == null) { if (current == null) finishAndRemoveTask() }
            ValenceTheme {
                if (current != null) {
                    AlarmScreen(
                        title = current.displayTitle(this),
                        onSnooze = { send(AlarmService.ACTION_SNOOZE, current) }
                            .takeIf { current.reminderId != ReminderScheduler.TEST_ID },
                        onDismiss = { send(AlarmService.ACTION_DISMISS, current) },
                    )
                }
            }
        }
    }

    private fun send(action: String, alarm: RingingAlarm) {
        startService(AlarmService.intent(this, action, alarm.reminderId))
    }

    companion object {
        fun intent(context: Context): Intent = Intent(context, AlarmActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_USER_ACTION)
    }
}

@Composable
private fun AlarmScreen(title: String, onSnooze: (() -> Unit)?, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = LocalTime.now()
            delay(1_000)
        }
    }
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().spaceGlow(1.6f).safeDrawingPadding().padding(horizontal = 28.dp, vertical = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.weight(1f))
            // Weighted so the buttons are measured first and always stay on screen.
            Box(Modifier.weight(4f, fill = false).aspectRatio(1f), contentAlignment = Alignment.Center) {
                Orbit(Modifier.fillMaxSize())
                Text(formatTime(context, now), style = MaterialTheme.typography.displayLarge)
            }
            Spacer(Modifier.height(20.dp))
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (onSnooze != null) {
                    OutlinedButton(onSnooze, Modifier.fillMaxWidth().height(64.dp)) {
                        Text(stringResource(R.string.snooze_minutes, ReminderScheduler.SNOOZE.toMinutes().toInt()))
                    }
                }
                OrbitButton(onDismiss, Modifier.fillMaxWidth().height(72.dp)) {
                    Text(stringResource(R.string.dismiss), style = MaterialTheme.typography.titleLarge)
                }
            }
        }
    }
}
