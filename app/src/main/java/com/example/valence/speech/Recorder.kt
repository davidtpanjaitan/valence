package com.example.valence.speech

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.sqrt

/** Records speech into memory in the format Whisper expects. */
class Recorder {
    @Volatile
    private var stopping = false

    fun stop() {
        stopping = true
    }

    /**
     * Records until [stop] is called or the time limit is reached. Returns null if the microphone is not available.
     * [onLevel] gets the loudness from 0 to 1 about ten times a second. With [untilQuiet], recording also ends
     * by itself once the user has said something short and paused.
     */
    @SuppressLint("MissingPermission") // Callers check first.
    suspend fun record(untilQuiet: Boolean = false, onLevel: (Float) -> Unit): FloatArray? = withContext(Dispatchers.IO) {
        val minimum = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minimum <= 0) return@withContext null
        val microphone = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, SAMPLE_RATE),
        )
        if (microphone.state != AudioRecord.STATE_INITIALIZED) {
            microphone.release()
            return@withContext null
        }
        try {
            microphone.startRecording()
            var samples = ShortArray(SAMPLE_RATE * 30)
            var count = 0
            val chunk = ShortArray(SAMPLE_RATE / 10)
            val limit = if (untilQuiet) SAMPLE_RATE * MAX_PHRASE_SECONDS else MAX_SAMPLES
            var peak = 0f
            var spoken = 0
            var quiet = 0
            while (!stopping && count < limit) {
                coroutineContext.ensureActive()
                val read = microphone.read(chunk, 0, chunk.size)
                if (read < 0) break
                if (count + read > samples.size) samples = samples.copyOf(minOf(samples.size * 2, MAX_SAMPLES + chunk.size))
                chunk.copyInto(samples, count, 0, read)
                count += read
                val loudness = loudness(chunk, read)
                onLevel((loudness / 0.12f).coerceIn(0f, 1f))
                peak = maxOf(peak, loudness)
                // Compared with the voice itself, so a noisy room does not count as talking.
                if (loudness > maxOf(SPEECH_LEVEL, peak * 0.15f)) {
                    spoken++
                    quiet = 0
                } else {
                    quiet++
                }
                if (untilQuiet && spoken >= 3 && quiet >= 9) break
            }
            FloatArray(count) { samples[it] / 32768f }
        } finally {
            runCatching { microphone.stop() }
            microphone.release()
        }
    }

    private fun loudness(chunk: ShortArray, size: Int): Float {
        if (size == 0) return 0f
        var sum = 0.0
        for (i in 0 until size) sum += chunk[i].toDouble() * chunk[i]
        return (sqrt(sum / size) / 32768).toFloat()
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val MAX_SECONDS = 180
        private const val MAX_PHRASE_SECONDS = 6
        private const val SPEECH_LEVEL = 0.008f
        private const val MAX_SAMPLES = SAMPLE_RATE * MAX_SECONDS

        /** True when nobody spoke. Whisper tends to invent words for silence. */
        fun isSilent(samples: FloatArray): Boolean {
            val window = SAMPLE_RATE / 10
            return samples.size < window * 3 || (0..samples.size - window step window).none { from ->
                var sum = 0.0
                for (i in from until from + window) sum += samples[i].toDouble() * samples[i]
                sqrt(sum / window) > SPEECH_LEVEL
            }
        }
    }
}
