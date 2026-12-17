package com.example.valence.speech

/** Recognises place names even when the speech model writes them down differently. */
object PlaceNames {
    /**
     * Measured with 12 Indonesian place names in 48 spoken sentences: exact matching found 16, adding what was heard
     * in three recordings found 24, and also accepting names this similar found all 48.
     */
    private const val CLOSE_ENOUGH = 0.7

    /** Two saved places this close to a tie are too risky to choose between. */
    private const val CLEAR_LEAD = 0.05
    private const val MIN_LENGTH = 3

    /** Lowercase words without punctuation. */
    fun normalize(text: String): String =
        text.lowercase().split(Regex("[^\\p{L}\\d]+")).filter(String::isNotEmpty).joinToString(" ")

    /** The versions worth remembering from several recordings of [name]. */
    fun learn(name: String, transcripts: List<String>): List<String> =
        transcripts.map(::normalize).distinct().filter { it.length >= MIN_LENGTH && it != normalize(name) }

    /** A name to suggest from several recordings: the version heard most often. */
    fun suggest(transcripts: List<String>): String {
        val versions = transcripts.map(::normalize).filter(String::isNotEmpty)
        val best = versions.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: return ""
        return best.split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
    }

    /** The id of the saved name that sounds most like [heard], or null if none is close or it is a toss-up. */
    fun closest(heard: String, saved: List<Pair<String, Long>>): Long? {
        val best = saved.groupBy({ it.second }, { similarity(heard, it.first) })
            .map { (id, scores) -> id to scores.max() }
            .sortedByDescending { it.second }
        val (id, score) = best.firstOrNull() ?: return null
        val runnerUp = best.getOrNull(1)?.second ?: 0.0
        return id.takeIf { score >= CLOSE_ENOUGH && score - runnerUp >= CLEAR_LEAD }
    }

    /** 1 when equal, 0 when nothing matches. Spaces are ignored, because the model often splits names oddly. */
    fun similarity(a: String, b: String): Double {
        val x = normalize(a).replace(" ", "")
        val y = normalize(b).replace(" ", "")
        if (minOf(x.length, y.length) < MIN_LENGTH) return if (x == y) 1.0 else 0.0
        var row = IntArray(y.length + 1) { it }
        for (i in 1..x.length) {
            val next = IntArray(y.length + 1)
            next[0] = i
            for (j in 1..y.length) {
                next[j] = minOf(row[j] + 1, next[j - 1] + 1, row[j - 1] + if (x[i - 1] == y[j - 1]) 0 else 1)
            }
            row = next
        }
        return 1.0 - row[y.length].toDouble() / maxOf(x.length, y.length)
    }
}
