package com.example.valence.speech

import android.content.Context
import android.content.res.AssetManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.concurrent.thread
import kotlin.coroutines.resume

enum class SpeechLanguage(val code: String) { AUTO("auto"), ENGLISH("en"), INDONESIAN("id") }

/** What was heard. The recording stays in memory only, so it can be read again in the other language. */
class Transcript(val text: String, val language: SpeechLanguage, val samples: FloatArray) {
    val otherLanguage: SpeechLanguage
        get() = if (language == SpeechLanguage.ENGLISH) SpeechLanguage.INDONESIAN else SpeechLanguage.ENGLISH
}

/** Calls into the bundled whisper.cpp library. Only touch this after checking [Transcriber.isSupported]. */
internal object WhisperLib {
    init {
        System.loadLibrary("valence_speech")
    }

    external fun open(assets: AssetManager, name: String): Long
    external fun transcribe(handle: Long, samples: FloatArray, language: String, threads: Int): ByteArray?
    external fun setCancelled(handle: Long, cancelled: Boolean)
    external fun close(handle: Long)
}

/** Turns recorded speech into text on the phone. Nothing is sent anywhere or kept. */
class Transcriber(private val context: Context) {
    private val lock = Mutex()
    private var handle = 0L

    /** Speech that was just turned into a note, for the screen that opens next. */
    @Volatile
    var latest: Transcript? = null

    /** The library needs processor instructions that phones have had since about 2018. */
    val isSupported: Boolean by lazy {
        "arm64-v8a" in Build.SUPPORTED_ABIS && runCatching {
            val features = File("/proc/cpuinfo").readLines().first { it.startsWith("Features") }.split(' ')
            "asimddp" in features && "asimdhp" in features
        }.getOrDefault(false)
    }

    /** Loads the model ahead of time, so it is ready when the user stops talking. */
    suspend fun warmUp() {
        lock.withLock { withContext(Dispatchers.Default) { ensureOpen() } }
    }

    /** Returns null if the speech could not be read. Cancelling the coroutine stops the work. */
    suspend fun transcribe(samples: FloatArray, language: SpeechLanguage): Transcript? = lock.withLock {
        val ready = withContext(Dispatchers.Default) { ensureOpen() }
        if (!ready) return null
        // Whisper hears very short clips poorly unless they are padded with silence.
        val padded = if (samples.size < MIN_SAMPLES) samples.copyOf(MIN_SAMPLES) else samples
        val startedAt = System.nanoTime()
        val bytes = runCancellable { WhisperLib.transcribe(handle, padded, language.code, THREADS) }
        val seconds = samples.size / Recorder.SAMPLE_RATE.toFloat()
        Log.i(TAG, "Read %.1f s of speech in %.1f s".format(seconds, (System.nanoTime() - startedAt) / 1e9))
        val result = bytes?.toString(Charsets.UTF_8) ?: return null
        val used = SpeechLanguage.entries.first { it.code == result.take(2) }
        Transcript(clean(result.drop(2)), used, samples)
    }

    /** Frees about 200 MB. The model loads again when needed. */
    suspend fun release() = lock.withLock {
        if (handle != 0L) WhisperLib.close(handle)
        handle = 0
    }

    private fun ensureOpen(): Boolean {
        if (handle == 0L && isSupported) handle = WhisperLib.open(context.assets, MODEL)
        return handle != 0L
    }

    /** Waits for the native call to return even when cancelled, because it is still using the model. */
    private suspend fun runCancellable(block: () -> ByteArray?): ByteArray? = withContext(Dispatchers.Default) {
        val current = handle
        var worker: Thread? = null
        WhisperLib.setCancelled(current, false)
        try {
            suspendCancellableCoroutine { continuation ->
                continuation.invokeOnCancellation { WhisperLib.setCancelled(current, true) }
                worker = thread(name = "whisper") {
                    val result = runCatching(block).getOrNull()
                    if (continuation.isActive) continuation.resume(result)
                }
            }
        } finally {
            worker?.join()
        }
    }

    internal companion object {
        private const val TAG = "Transcriber"
        private const val MODEL = "ggml-base-q5_1.bin"
        private const val THREADS = 4
        private const val MIN_SAMPLES = Recorder.SAMPLE_RATE * 2

        /** Whisper describes sounds in brackets, such as "[Music]" or "(wind)". Those are not words. */
        fun clean(text: String): String = text
            .replace(Regex("\\[[^\\]]*]|\\([^)]*\\)|♪"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
