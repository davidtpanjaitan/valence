package com.example.valence.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.example.valence.R
import com.example.valence.container
import com.example.valence.trigger.hasLocationAlways
import com.example.valence.trigger.hasPreciseLocation
import java.time.Duration

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SetupScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var ready by remember { mutableStateOf(AlarmReadiness.check(context)) }
    // The user changes most of these in system settings, so look again each time they return.
    LifecycleResumeEffect(Unit) {
        ready = AlarmReadiness.check(context)
        onPauseOrDispose {}
    }
    val packageUri = Uri.fromParts("package", context.packageName, null)
    val appSettings = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, packageUri)
    val notificationSettings = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        ready = AlarmReadiness.check(context)
        if (!granted) context.open(notificationSettings, appSettings)
    }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        ready = AlarmReadiness.check(context)
        if (granted.values.none { it }) context.open(appSettings)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.setup)) },
                navigationIcon = {
                    IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
                },
            )
        },
    ) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                stringResource(R.string.setup_intro),
                Modifier.padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            CheckedRow(R.string.setup_notifications, R.string.setup_notifications_why, ready.notifications) {
                if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                else context.open(notificationSettings, appSettings)
            }
            CheckedRow(R.string.setup_exact, R.string.setup_exact_why, ready.exactAlarms) {
                if (Build.VERSION.SDK_INT >= 31) {
                    context.open(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, packageUri), appSettings)
                }
            }
            CheckedRow(R.string.setup_full_screen, R.string.setup_full_screen_why, ready.fullScreen) {
                if (Build.VERSION.SDK_INT >= 34) {
                    context.open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, packageUri), appSettings)
                }
            }
            CheckedRow(R.string.setup_battery, R.string.setup_battery_why, ready.battery) {
                context.open(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS), appSettings)
            }
            CheckedRow(R.string.setup_volume, R.string.setup_volume_why, ready.volume) {
                context.open(Intent(Settings.ACTION_SOUND_SETTINGS), appSettings)
            }
            CheckedRow(R.string.setup_location, R.string.setup_location_why, ready.location) {
                if (context.hasLocationAlways()) {
                    context.open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS), appSettings)
                } else if (context.hasPreciseLocation() && Build.VERSION.SDK_INT >= 29) {
                    askLocation.launch(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION))
                } else {
                    askLocation.launch(PRECISE_LOCATION)
                }
            }
            if (isXiaomi) XiaomiSteps(appSettings)
            Button(
                { context.container.scheduler.scheduleTest(Duration.ofSeconds(10)) },
                Modifier.fillMaxWidth().padding(top = 12.dp).height(52.dp),
            ) { Text(stringResource(R.string.test_alarm)) }
            Text(
                stringResource(R.string.test_alarm_hint),
                Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private val isXiaomi = Build.MANUFACTURER.equals("Xiaomi", ignoreCase = true)

@Composable
private fun XiaomiSteps(appSettings: Intent) {
    val context = LocalContext.current
    Column(Modifier.padding(start = 4.dp, top = 14.dp, end = 4.dp, bottom = 2.dp)) {
        Text(stringResource(R.string.setup_xiaomi), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.setup_xiaomi_why), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    TickedRow("autostart", R.string.setup_autostart, R.string.setup_autostart_why) {
        val autostart = ComponentName(
            "com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity",
        )
        context.open(Intent().setComponent(autostart), appSettings)
    }
    TickedRow("miui_permissions", R.string.setup_miui_permissions, R.string.setup_miui_permissions_why) {
        context.open(
            Intent("miui.intent.action.APP_PERM_EDITOR").putExtra("extra_pkgname", context.packageName), appSettings,
        )
    }
}

@Composable
private fun CheckedRow(title: Int, why: Int, allowed: Boolean, onOpen: () -> Unit) = SettingRow(title, why) {
    if (allowed) {
        Icon(
            Icons.Default.Check, stringResource(R.string.allowed),
            Modifier.padding(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    } else {
        TextButton(onOpen) { Text(stringResource(R.string.open_settings)) }
    }
}

/** For settings the app cannot read. The user keeps track of them. */
@Composable
private fun TickedRow(key: String, title: Int, why: Int, onOpen: () -> Unit) {
    val preferences = LocalContext.current.getSharedPreferences("setup", Context.MODE_PRIVATE)
    var ticked by remember { mutableStateOf(preferences.getBoolean(key, false)) }
    SettingRow(title, why) {
        TextButton(onOpen) { Text(stringResource(R.string.open_settings)) }
        Checkbox(ticked, {
            ticked = it
            preferences.edit { putBoolean(key, it) }
        })
    }
}

@Composable
private fun SettingRow(title: Int, why: Int, trailing: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
                Text(
                    stringResource(why),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            trailing()
        }
    }
}

/** Opens the first screen this phone has. */
private fun Context.open(vararg intents: Intent) {
    for (intent in intents) {
        try {
            startActivity(intent)
            return
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
    }
}
