package com.example.valence.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.valence.ValenceApp
import com.example.valence.data.NoteRepository
import com.example.valence.data.Reminder
import com.example.valence.data.ReminderWithPlace
import com.example.valence.speech.ParsedReminder
import com.example.valence.speech.Transcriber
import com.example.valence.speech.Transcript
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Edits one note. Changes save themselves; a new note is stored once it has content. */
class EditorViewModel(
    private val saved: SavedStateHandle,
    private val notes: NoteRepository,
    private val appScope: CoroutineScope,
    private val transcriber: Transcriber,
) : ViewModel() {
    private val idFlow: StateFlow<Long> = saved.getStateFlow(KEY_ID, NEW)
    private val saveLock = Mutex()
    private var pendingSave: Job? = null
    private var dirty = false
    private var deleted = false

    var title by mutableStateOf("")
        private set
    var body by mutableStateOf("")
        private set
    var loaded by mutableStateOf(false)
        private set

    /** A reminder heard in speech, waiting for the user to confirm it. */
    var suggestion by mutableStateOf<ParsedReminder?>(null)
        private set

    /** The last thing dictated here, kept while the note is open so it can be read in the other language. */
    private var heard by mutableStateOf<Transcript?>(null)
    var redoing by mutableStateOf(false)
        private set

    /** Null once the dictated words have been edited, because redoing would undo those edits. */
    val redoable: Transcript? get() = heard?.takeIf { it.text in body }

    @OptIn(ExperimentalCoroutinesApi::class)
    val reminder: StateFlow<ReminderWithPlace?> = idFlow
        .flatMapLatest { id -> if (id == NEW) flowOf(null) else notes.observe(id).map { it?.reminder } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val isNew: Boolean get() = idFlow.value == NEW

    init {
        viewModelScope.launch {
            notes.get(idFlow.value)?.let {
                title = it.title
                body = it.body
                if (saved.get<Boolean>(KEY_SPOKEN) == true) {
                    suggestion = notes.findReminder(it.body)
                    heard = transcriber.latest
                }
                transcriber.latest = null
            }
            loaded = true
        }
    }

    fun onTitleChange(value: String) {
        title = value
        scheduleSave()
    }

    fun onBodyChange(value: String) {
        body = value
        scheduleSave()
    }

    /** Adds dictated words to the end of the note. */
    fun onSpoken(transcript: Transcript) {
        val text = transcript.text
        heard = transcript
        viewModelScope.launch {
            val found = notes.findReminder(text)
            if (title.isBlank() && body.isBlank() && found != null) title = found.task
            onBodyChange(if (body.isBlank()) text else "${body.trimEnd()}\n$text")
            if (reminder.value?.reminder?.isLive != true) suggestion = found
        }
    }

    /** Reads the last recording again in the other language and replaces what it said before. */
    fun redoInOtherLanguage() {
        val old = redoable ?: return
        if (redoing) return
        redoing = true
        viewModelScope.launch {
            val new = transcriber.transcribe(old.samples, old.otherLanguage)
            val at = body.lastIndexOf(old.text)
            if (new != null && new.text.isNotEmpty() && at >= 0) {
                val found = notes.findReminder(new.text)
                if (title == notes.findReminder(old.text)?.task.orEmpty()) title = found?.task.orEmpty()
                onBodyChange(body.replaceRange(at, at + old.text.length, new.text))
                heard = new
                if (reminder.value?.reminder?.isLive != true) suggestion = found
            }
            redoing = false
        }
    }

    fun clearSuggestion() {
        suggestion = null
        saved[KEY_SPOKEN] = false
    }

    private fun scheduleSave() {
        dirty = true
        pendingSave?.cancel()
        pendingSave = viewModelScope.launch {
            delay(400)
            flush()
        }
    }

    /** Saves now, surviving this screen being closed. */
    fun flush() {
        if (!dirty || deleted) return
        dirty = false
        appScope.launch { store() }
    }

    private suspend fun store(evenIfEmpty: Boolean = false): Long = saveLock.withLock {
        val id = idFlow.value
        when {
            id != NEW -> id.also { notes.updateText(it, title, body) }
            evenIfEmpty || title.isNotBlank() || body.isNotBlank() ->
                notes.create(title, body).also { saved[KEY_ID] = it }
            else -> NEW
        }
    }

    fun setReminder(reminder: Reminder) {
        dirty = false
        appScope.launch { notes.setReminder(reminder.copy(noteId = store(evenIfEmpty = true))) }
    }

    fun removeReminder() {
        appScope.launch { notes.removeReminder(idFlow.value) }
    }

    fun delete() {
        deleted = true
        pendingSave?.cancel()
        appScope.launch { saveLock.withLock { notes.delete(idFlow.value) } }
    }

    override fun onCleared() {
        flush()
        // An existing note that was emptied out is discarded, unless it still has a reminder.
        if (!deleted && title.isBlank() && body.isBlank() && !isNew && loaded) {
            appScope.launch { saveLock.withLock { notes.deleteIfBare(idFlow.value) } }
        }
    }

    companion object {
        const val NEW = -1L
        private const val KEY_ID = "id"
        private const val KEY_SPOKEN = "spoken"

        val Factory = viewModelFactory {
            initializer {
                val container = (this[APPLICATION_KEY] as ValenceApp).container
                EditorViewModel(createSavedStateHandle(), container.notes, container.appScope, container.transcriber)
            }
        }
    }
}
