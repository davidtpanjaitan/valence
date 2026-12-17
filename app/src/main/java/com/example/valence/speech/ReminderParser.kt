package com.example.valence.speech

import com.example.valence.data.Reminder
import com.example.valence.trigger.Transition
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

/** A reminder heard in speech. It is a suggestion: the user always confirms it. */
data class ParsedReminder(
    /** What to be reminded of, without the words about when and where. */
    val task: String,
    val date: LocalDate? = null,
    val repeatDays: Set<DayOfWeek> = emptySet(),
    val start: LocalTime? = null,
    val end: LocalTime? = null,
    val placeId: Long? = null,
    /** A place that was mentioned but is not saved yet. */
    val unknownPlace: String? = null,
    val transition: Transition = Transition.ARRIVE,
) {
    fun toReminder() = Reminder(
        noteId = 0, placeId = placeId, transition = transition, date = date, repeatDays = repeatDays,
        startTime = start, endTime = end,
    )
}

/** Finds a reminder in English or Indonesian text, using phrase rules so that it works offline. */
object ReminderParser {
    private const val GAP = '\u0000'

    private val NUMBERS = mapOf(
        "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8,
        "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "fifteen" to 15, "twenty" to 20, "thirty" to 30,
        "forty five" to 45, "forty-five" to 45, "forty" to 40,
        "satu" to 1, "dua belas" to 12, "dua puluh" to 20, "dua" to 2, "tiga puluh" to 30, "tiga" to 3, "empat" to 4,
        "lima belas" to 15, "lima" to 5, "enam" to 6, "tujuh" to 7, "delapan" to 8, "sembilan" to 9,
        "sepuluh" to 10, "sebelas" to 11,
    )
    private val MONTHS = listOf(
        "january|januari|jan", "february|februari|feb", "march|maret|mar", "april|apr", "may|mei", "june|juni|jun",
        "july|juli|jul", "august|agustus|aug", "september|sept|sep", "october|oktober|oct", "november|nov",
        "december|desember|dec",
    )
    private val DAYS = listOf(
        "mondays?|senin", "tuesdays?|selasa", "wednesdays?|rabu", "thursdays?|kamis", "fridays?|jum'?at",
        "saturdays?|sabtu", "sundays?|hari minggu|ahad",
    )
    private val HOMES = setOf("home", "house", "rumah")
    private val OFFICES = setOf("office", "work", "kantor")

    private val NUM = "(?:\\d{1,3}|${NUMBERS.keys.sortedByDescending { it.length }.joinToString("|")})"
    private val MONTH = MONTHS.joinToString("|")
    private val DAY = DAYS.joinToString("|")
    private const val PART = "a\\.?\\s?m\\b\\.?|p\\.?\\s?m\\b\\.?|o'?clock|pagi|siang|sore|petang|malam|" +
        "in the (?:morning|afternoon|evening)|at night"
    private const val AT = "(?:at|by|around|about|@|(?:pada |sekitar )?(?:jam|pukul))\\s*"

    // Groups: 1 fraction, 2 hour, 3 minutes, 4 spoken minutes, 5 lewat/kurang, 6 its minutes, 7 part of day
    private val TIME = "(?:(half past|quarter past|quarter to|setengah)\\s+)?\\b($NUM)(?:\\b|(?=[ap]\\.?m\\b))" +
        "(?:\\s?[:.]\\s?([0-5]\\d)(?:\\b|(?=[ap]\\.?m\\b))|\\s+(thirty|fifteen|forty[- ]five)\\b|\\s+(lewat|kurang)\\s+($NUM)(?:\\s+menit)?)?" +
        "(?:\\s*($PART))?"

    private val RANGE = Regex(
        "\\b(?:(between|from|dari|antara)\\s+)?($AT)?$TIME\\s*(?:to|until|till|and|-|–|sampai(?: dengan)?|hingga|dan)\\s*(?:$AT)?$TIME",
    )
    private val CLOCK = Regex("(?:\\b(after|before|setelah|sesudah|sebelum)\\s+)?($AT)?$TIME")
    private val NOON = Regex("\\b(?:at\\s+)?(noon|midnight|tengah hari|tengah malam)\\b")
    private val RELATIVE = Regex(
        "\\b(?:in\\s+(half an|an?|$NUM)\\s+(minute|hour|day)s?|(?:dalam\\s+)?(setengah|$NUM)\\s+(menit|jam|hari)\\s+lagi|" +
            "(?:dalam)\\s+($NUM)\\s+(menit|jam|hari))\\b",
    )
    private val EVERY = Regex(
        "\\b(?:(?:every|each|setiap|tiap)\\s+(?:hari\\s+)?((?:$DAY)(?:(?:\\s*,\\s*|\\s+(?:and|dan)\\s+)(?:$DAY))*)|" +
            "(?:every|setiap|tiap)\\s+(weekday|weekend|day|hari kerja|akhir pekan|hari)|(daily))\\b",
    )
    private val RELATIVE_DAY = Regex(
        "\\b(?:(day after tomorrow|lusa)|(tomorrow|besok|esok)|(today|hari ini|tonight|nanti malam|malam ini|nanti sore|sore ini|nanti siang|siang ini|nanti)|(next week|minggu depan))\\b",
    )
    private val WEEKDAY = Regex("\\b(?:on\\s+|pada\\s+)?(?:(next|this)\\s+)?(?:hari\\s+)?($DAY)(\\s+depan|\\s+ini)?\\b")
    private val MONTH_DATE = Regex(
        "\\b(?:on\\s+|pada\\s+)?(?:the\\s+)?(?:tanggal\\s+)?(?:(\\d{1,2})(?:st|nd|rd|th)?\\s+(?:of\\s+)?($MONTH)|($MONTH)\\s+(?:the\\s+)?(\\d{1,2})(?:st|nd|rd|th)?)\\b",
    )
    private val DAY_OF_MONTH = Regex("\\b(?:pada\\s+)?(?:tanggal\\s+(\\d{1,2})|on\\s+the\\s+(\\d{1,2})(?:st|nd|rd|th))\\b")
    private val LOOSE_PART = Regex(
        "\\b(?:(?:in\\s+the\\s+|this\\s+)?(morning|afternoon|evening|night)|(pagi|siang|sore|petang|malam))(?:\\s+(?:hari|ini))?\\b",
    )
    private val INTENT = Regex(
        "\\b(?:remin[dt] me|reminder|alarm|don'?t (?:let me )?forget|ingatkan|ingetin|pengingat|jangan lupa)\\b",
    )

    private const val WHEN_EN = "\\b(?:when(?:ever)?|once|as soon as|if|after|next time)\\s+(?:i'?m|i am|i|we)\\s+(?:am\\s+)?"
    private const val WHEN_ID = "\\b(?:kalau|kalo|saat|ketika|waktu|begitu|setelah|pas|jika|bila|nanti)\\s+" +
        "(?:(?:saya|aku|gue|gua|kita)\\s+)?(?:(?:sudah|udah)\\s+)?"
    private val ARRIVE = listOf(
        "$WHEN_EN(?:get|arrive|arriving|reach|come|go|at|in|near)\\b\\s*(?:back\\s+)?(?:(?:to|at|in|near)\\s+)?(?:(?:the|my)\\s+)?",
        "$WHEN_ID(?:sampai|sampe|tiba|nyampe|berada|ada|pulang)\\b\\s*(?:(?:di|ke)\\s+)?",
    )
    private val LEAVE = listOf(
        "$WHEN_EN(?:leave|leaving|exit|get out of|go out of|walk out of)\\s+(?:(?:the|my)\\s+)?",
        "$WHEN_ID(?:keluar|pergi|berangkat|cabut|pulang)\\s+dari\\s+",
        "$WHEN_ID(?:meninggalkan|ninggalin|keluar)\\s+",
    )
    private const val ANY_PLACE = "([\\p{L}\\d'-]+(?:\\s+[\\p{L}\\d'-]+){0,4}?)" +
        "(?=\\s*(?:[,.!?\\u0000]|$)|\\s+(?:to|and|remind|untuk|buat|ingatkan|ingetin|tolong|jangan)\\b)"

    private val LEADING = Regex(
        "^(?:[\\s,.!?;:-]+|(?:please|hey|ok(?:ay)?|so|and|can you|could you|tolong|mohon|dan|nanti|" +
            "remin[dt] me(?:\\s+(?:to|that|about))?|(?:set|create|add|make)\\s+(?:me\\s+)?(?:a|an)\\s+(?:reminder|alarm)(?:\\s+(?:to|for|that))?|" +
            "reminder(?:\\s+(?:to|for))?|don'?t (?:let me )?forget(?:\\s+(?:to|about))?|i (?:need|have|want) to|" +
            "(?:ingatkan|ingetin)(?:\\s+(?:saya|aku|gue|gua))?(?:\\s+(?:untuk|buat))?|jangan lupa(?:\\s+(?:untuk|buat))?|" +
            "(?:buat|pasang|setel)(?:kan)?\\s+(?:pengingat|alarm)(?:\\s+(?:untuk|buat))?|pengingat(?:\\s+(?:untuk|buat))?|" +
            "(?:saya|aku)\\s+(?:harus|mau|perlu)|to|untuk)\\b)",
    )
    private val TRAILING = Regex("(?:[\\s,.!?;:-]+|\\b(?:at|on|by|in|the|and|jam|pukul|pada|hari|di|dan|nanti))$")

    /** Returns null when the text does not sound like a reminder. [places] maps saved names, and how they were heard, to ids. */
    fun parse(text: String, now: LocalDateTime, places: Map<String, Long> = emptyMap()): ParsedReminder? {
        val scan = Scan(text)
        val intent = INTENT.containsMatchIn(scan.rest)
        val today = now.toLocalDate()

        val relative = scan.take(RELATIVE)?.let { relativeTo(it, now) }
        val repeatDays = scan.take(EVERY)?.let(::repeatDays).orEmpty()
        val date = scan.takeDate(today)

        val range = if (relative?.time == null) scan.takeRange() else null
        val clock = if (relative?.time == null && range == null) scan.takeClock() else null
        val tonight = Regex("\\b(?:tonight|malam ini|nanti malam)\\b").containsMatchIn(scan.original)
        val sore = Regex("\\b(?:nanti sore|sore ini)\\b").containsMatchIn(scan.original)
        val siang = Regex("\\b(?:nanti siang|siang ini)\\b").containsMatchIn(scan.original)
        val part = scan.take(LOOSE_PART)?.let { it.groupValues[1] + it.groupValues[2] }
            ?: if (tonight) "malam" else if (sore) "sore" else if (siang) "siang" else null

        val place = scan.takePlace(places)
        val specific = relative != null || repeatDays.isNotEmpty() || range != null || clock != null || place != null
        if (!intent && !specific) return null

        val task = scan.task()
        val base = ParsedReminder(
            task, repeatDays = repeatDays, placeId = place?.id, unknownPlace = place?.unknown,
            transition = place?.transition ?: Transition.ARRIVE,
        )

        // Work out the start, end and day.
        if (relative?.time != null) {
            val at = relative.time
            return base.copy(date = at.toLocalDate(), start = at.toLocalTime(), end = place?.let { at.toLocalTime().plusHours(2) })
        }
        val day = relative?.day ?: date?.day
        val start: LocalTime?
        var end: LocalTime? = null
        when {
            range != null -> {
                val pair = range.resolve(day, part, now)
                start = pair.first
                end = pair.second
            }
            clock != null -> {
                val at = clock.time.copy(part = clock.time.part ?: part).resolve(day ?: today.takeIf { repeatDays.isEmpty() }, now)
                start = if (place != null && clock.relation == Relation.BEFORE) now.toLocalTime().truncatedTo(ChronoUnit.MINUTES) else at
                if (place != null) {
                    end = when (clock.relation) {
                        Relation.BEFORE -> at
                        Relation.AFTER -> LocalTime.of(23, 59)
                        Relation.AT -> at.plusHours(2)
                    }
                }
            }
            part != null -> {
                start = defaultTime(part)
                if (place != null) end = start.plusHours(4)
            }
            day != null || repeatDays.isNotEmpty() -> {
                start = if (place != null) LocalTime.MIDNIGHT else LocalTime.of(9, 0)
                if (place != null) end = LocalTime.of(23, 59)
            }
            else -> return base
        }
        if (repeatDays.isNotEmpty()) return base.copy(start = start, end = end)

        val closes = end ?: start
        val late = part in LATE_PARTS || clock?.time?.part in LATE_PARTS
        val resolved = when {
            // "Tonight at 12" means the midnight that ends the day.
            late && start.hour < 5 -> (day ?: today).plusDays(1)
            day == null -> if (closes > start && !today.atTime(closes).isAfter(now) || closes == start && !today.atTime(start).isAfter(now)) today.plusDays(1) else today
            date?.weekday == true && day == today && !today.atTime(closes).isAfter(now) -> today.plusWeeks(1)
            else -> day
        }
        return base.copy(date = resolved, start = start, end = end)
    }

    private val LATE_PARTS = setOf("malam", "night", "at night", "evening", "in the evening")

    private fun defaultTime(part: String): LocalTime = when (part) {
        "morning", "pagi" -> LocalTime.of(9, 0)
        "siang" -> LocalTime.of(12, 0)
        "afternoon" -> LocalTime.of(14, 0)
        "sore", "petang" -> LocalTime.of(16, 0)
        "evening" -> LocalTime.of(18, 0)
        else -> LocalTime.of(20, 0)
    }

    private fun number(word: String): Int = word.toIntOrNull() ?: NUMBERS.getValue(word)

    private class Relative(val time: LocalDateTime?, val day: LocalDate?)

    private fun relativeTo(match: MatchResult, now: LocalDateTime): Relative {
        val g = match.groupValues
        val amount = g[1] + g[3] + g[5]
        val minutesPerUnit = when (g[2] + g[4] + g[6]) {
            "minute", "menit" -> 1
            "hour", "jam" -> 60
            else -> return Relative(null, now.toLocalDate().plusDays(if (amount.startsWith("a")) 1 else number(amount).toLong()))
        }
        val minutes = when (amount) {
            "half an", "setengah" -> minutesPerUnit / 2
            "a", "an" -> minutesPerUnit
            else -> number(amount) * minutesPerUnit
        }
        // Round up, so "in 1 minute" never lands in the minute that is already passing.
        val at = now.plusMinutes(minutes.toLong())
        val whole = at.truncatedTo(ChronoUnit.MINUTES)
        return Relative(if (whole == at) whole else whole.plusMinutes(1), null)
    }

    private fun repeatDays(match: MatchResult): Set<DayOfWeek> {
        val (names, group, _) = match.destructured
        if (names.isNotEmpty()) {
            return DAYS.withIndex().filter { Regex("\\b(?:${it.value})\\b").containsMatchIn(names) || it.index == 6 && names.contains("minggu") }
                .mapTo(mutableSetOf()) { DayOfWeek.of(it.index + 1) }
        }
        val weekend = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        return when (group) {
            "weekday", "hari kerja" -> DayOfWeek.entries.toSet() - weekend
            "weekend", "akhir pekan" -> weekend
            else -> DayOfWeek.entries.toSet()
        }
    }

    private enum class Relation { AT, BEFORE, AFTER }
    private class Clock(val time: SpokenTime, val relation: Relation)
    private class Day(val day: LocalDate, val weekday: Boolean = false)
    private class FoundPlace(val id: Long?, val unknown: String?, val transition: Transition)

    /** A time as spoken. Without [part] or a 24-hour form, "5" may be morning or afternoon. */
    private data class SpokenTime(val hour: Int, val minute: Int, val part: String?, val exact: Boolean) {
        private fun at(h: Int) = LocalTime.of(Math.floorMod(h, 24), minute)

        val fixed: LocalTime?
            get() = when {
                exact -> at(hour)
                part == null || part.startsWith("o") -> null
                part.startsWith("a") && !part.startsWith("at") && part != "afternoon" -> at(hour % 12)
                part.startsWith("p") && part != "pagi" && part != "petang" -> at(hour % 12 + 12)
                else -> when (part.substringAfterLast(' ')) {
                    "pagi", "morning" -> at(hour % 12)
                    "siang" -> at(if (hour in 1..4) hour + 12 else hour)
                    "sore", "petang", "afternoon" -> at(if (hour in 1..7) hour + 12 else hour)
                    else -> at(if (hour in 5..11) hour + 12 else hour % 12)
                }
            }

        val candidates: List<LocalTime>
            get() = fixed?.let(::listOf) ?: if (hour == 12) listOf(at(12)) else listOf(at(hour), at(hour + 12))

        /** Picks the likelier half of the day: the next one today, or waking hours on another day. */
        fun resolve(day: LocalDate?, now: LocalDateTime): LocalTime {
            val options = candidates
            if (day == now.toLocalDate()) options.firstOrNull { day.atTime(it).isAfter(now) }?.let { return it }
            return if (options.size == 1 || hour in 7..11) options.first() else options.last()
        }
    }

    private class Range(val from: SpokenTime, val to: SpokenTime) {
        fun resolve(day: LocalDate?, part: String?, now: LocalDateTime): Pair<LocalTime, LocalTime> {
            val from = from.copy(part = from.part ?: part.takeIf { to.part == null })
            val to = to.copy(part = to.part ?: part)
            if (from.fixed == null && to.fixed != null) {
                // "5 to 8 pm" and "10 to 2 pm": the latest start that comes before the end.
                val end = to.candidates.first()
                return (from.candidates.lastOrNull { it < end } ?: from.candidates.last()) to end
            }
            val start = from.resolve(day, now)
            return start to (to.candidates.firstOrNull { it > start } ?: to.candidates.first())
        }
    }

    private fun spokenTime(g: List<String>): SpokenTime? {
        val (fraction, hourText, minuteText, spokenMinutes) = g
        val hour = number(hourText)
        if (hour > 24) return null
        val offset = when {
            minuteText.isNotEmpty() -> minuteText.toInt()
            spokenMinutes.isNotEmpty() -> number(spokenMinutes)
            g[4] == "lewat" -> number(g[5])
            g[4] == "kurang" -> -number(g[5])
            fraction == "half past" -> 30
            fraction == "quarter past" -> 15
            fraction == "quarter to" -> -15
            fraction == "setengah" -> -30
            else -> 0
        }
        val total = Math.floorMod(hour * 60 + offset, 24 * 60)
        val exact = hour > 12 || hour == 0 || (hourText.length == 2 && hourText.startsWith("0"))
        // Keep "half one" style results on the 12-hour dial so that am and pm still apply.
        val dial = if (!exact && total < 60) total / 60 + 12 else total / 60
        return SpokenTime(dial, total % 60, g[6].ifEmpty { null }, exact)
    }

    /** The text being read. Understood phrases are blanked out, so what remains is the task. */
    private class Scan(text: String) {
        private val source = text.replace('’', '\'').trim()
        val original = source.lowercase().let { if (it.length == source.length) it else source }
        private val chars = StringBuilder(original)
        val rest: String get() = chars.toString()

        private fun blank(range: IntRange) = range.forEach { chars[it] = GAP }

        fun take(regex: Regex): MatchResult? = regex.find(rest)?.also { blank(it.range) }

        fun takeDate(today: LocalDate): Day? {
            take(MONTH_DATE)?.let { m ->
                val dayNumber = (m.groupValues[1] + m.groupValues[4]).toInt()
                val name = m.groupValues[2] + m.groupValues[3]
                val month = MONTHS.indexOfFirst { name in it.split('|') } + 1
                return (0L..1L).map { YearMonth.of(today.year, month).plusYears(it) }
                    .filter { it.isValidDay(dayNumber) }.map { it.atDay(dayNumber) }
                    .firstOrNull { !it.isBefore(today) }?.let { Day(it) }
            }
            take(DAY_OF_MONTH)?.let { m ->
                val dayNumber = (m.groupValues[1] + m.groupValues[2]).toInt()
                return (0L..2L).map { YearMonth.from(today).plusMonths(it) }
                    .filter { it.isValidDay(dayNumber) }.map { it.atDay(dayNumber) }
                    .firstOrNull { !it.isBefore(today) }?.let { Day(it) }
            }
            take(WEEKDAY)?.let { m ->
                val name = m.groupValues[2]
                val index = DAYS.indexOfFirst { Regex(it).matches(name) }
                val later = m.groupValues[1] == "next" || m.groupValues[3].trim() == "depan"
                val target = DayOfWeek.of(index + 1)
                return Day(today.with(if (later) TemporalAdjusters.next(target) else TemporalAdjusters.nextOrSame(target)), weekday = true)
            }
            take(RELATIVE_DAY)?.let { m ->
                val g = m.groupValues
                return Day(
                    today.plusDays(if (g[1].isNotEmpty()) 2 else if (g[2].isNotEmpty()) 1 else if (g[4].isNotEmpty()) 7 else 0),
                )
            }
            return null
        }

        fun takeRange(): Range? {
            for (m in RANGE.findAll(rest)) {
                val g = m.groupValues
                // Two bare numbers, as in "3 to 5 eggs", are not a time.
                val sure = g[1].isNotEmpty() || g[2].isNotEmpty() || g[5].isNotEmpty() || g[9].isNotEmpty() ||
                    g[12].isNotEmpty() || g[16].isNotEmpty()
                if (!sure) continue
                val from = spokenTime(g.subList(3, 10)) ?: continue
                val to = spokenTime(g.subList(10, 17)) ?: continue
                blank(m.range)
                return Range(from, to)
            }
            return null
        }

        fun takeClock(): Clock? {
            take(NOON)?.let {
                val midnight = it.groupValues[1].let { word -> word == "midnight" || word == "tengah malam" }
                return Clock(if (midnight) SpokenTime(12, 0, "malam", false) else SpokenTime(12, 0, null, true), Relation.AT)
            }
            for (m in CLOCK.findAll(rest)) {
                val g = m.groupValues
                val sure = g[2].isNotEmpty() || g[5].isNotEmpty() || g[9].isNotEmpty() || (g[1].isNotEmpty() && g[4].toIntOrNull() != null)
                if (!sure) continue
                val time = spokenTime(g.subList(3, 10)) ?: continue
                blank(m.range)
                return Clock(
                    time,
                    when (g[1]) {
                        "" -> Relation.AT
                        "before", "sebelum" -> Relation.BEFORE
                        else -> Relation.AFTER
                    },
                )
            }
            return null
        }

        fun takePlace(saved: Map<String, Long>): FoundPlace? {
            val names = saved.entries.sortedByDescending { it.key.length }
                .flatMap { (name, id) -> aliases(name.trim().lowercase()).map { it to id } }
            val known = (names.map { it.first } + HOMES + OFFICES).distinct()
                .joinToString("|", "(", ")(?![\\p{L}\\d])") { Regex.escape(it) }
            for ((starts, transition) in listOf(LEAVE to Transition.LEAVE, ARRIVE to Transition.ARRIVE)) {
                for (start in starts) {
                    val match = take(Regex(start + known)) ?: take(Regex(start + ANY_PLACE)) ?: continue
                    return found(match.groupValues[1], names, transition)
                }
            }
            // "Remind me at the office to…" only counts for places that are saved.
            if (names.isEmpty()) return null
            val named = names.joinToString("|", "(", ")(?![\\p{L}\\d])") { Regex.escape(it.first) }
            take(Regex("\\b(?:at|di)\\s+(?:(?:the|my)\\s+)?$named"))?.let { return found(it.groupValues[1], names, Transition.ARRIVE) }
            for (match in Regex("\\b(?:at|di)\\s+(?:(?:the|my)\\s+)?$ANY_PLACE").findAll(rest)) {
                val id = PlaceNames.closest(match.groupValues[1], names) ?: continue
                blank(match.range)
                return FoundPlace(id, null, Transition.ARRIVE)
            }
            return null
        }

        private fun aliases(name: String): Set<String> =
            listOf(HOMES, OFFICES).firstOrNull { name in it } ?: setOf(name)

        private fun found(name: String, saved: List<Pair<String, Long>>, transition: Transition): FoundPlace {
            val id = saved.firstOrNull { it.first == name }?.second
                ?: if (name in HOMES || name in OFFICES) null else PlaceNames.closest(name, saved)
            return FoundPlace(id, name.replaceFirstChar(Char::uppercase).takeIf { id == null }, transition)
        }

        fun task(): String {
            val kept = StringBuilder()
            chars.forEachIndexed { index, char -> if (char != GAP) kept.append(source[index]) else if (kept.lastOrNull() != ' ') kept.append(' ') }
            var task = kept.toString().replace(Regex("\\s+"), " ").replace(Regex("\\s+([,.!?])"), "$1").trim()
            while (true) {
                val lower = task.lowercase()
                val cut = LEADING.find(lower)?.value?.length?.takeIf { it > 0 }
                val end = TRAILING.find(lower)?.value?.length?.takeIf { it > 0 }
                task = if (cut != null) task.drop(cut) else if (end != null) task.dropLast(end) else break
            }
            return task.replaceFirstChar(Char::uppercase)
        }
    }
}
