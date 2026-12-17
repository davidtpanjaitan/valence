package com.example.valence

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.example.valence.alarm.AlarmNotifications
import com.example.valence.data.NoteRepository
import com.example.valence.data.ValenceDatabase
import com.example.valence.map.OfflineMaps
import com.example.valence.speech.Transcriber
import com.example.valence.trigger.ReminderScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ValenceApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        AlarmNotifications.createChannels(this)
        container.appScope.launch { container.scheduler.sync() }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) container.appScope.launch { container.transcriber.release() }
    }
}

class AppContainer(context: Context) {
    /** For work that must finish even if the screen that started it goes away. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val database = Room.databaseBuilder(context, ValenceDatabase::class.java, "valence.db").build()
    val scheduler = ReminderScheduler(context, database)
    val offlineMaps = OfflineMaps(context)
    val notes = NoteRepository(database, scheduler, offlineMaps)
    val transcriber = Transcriber(context)
}

val Context.container: AppContainer get() = (applicationContext as ValenceApp).container
