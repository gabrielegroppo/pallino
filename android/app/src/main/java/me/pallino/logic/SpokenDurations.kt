package me.pallino.logic

import me.pallino.logic.add.durationToken
import me.pallino.logic.add.findDuration

/*
 * How long a task takes, as it is said, written as it is typed ("~2h"), in English and Italian:
 *   studiare due ore dalle 16 → studiare ~2h alle 16, dalle 16 alle 18 → ~2h alle 16
 *   call Anna for half an hour → call Anna ~30m, from 4 to 6 pm → ~2h at 4 pm
 * "In two hours", "due ore prima" and "ogni due ore" say when, not how long: they are left as they are.
 */

private const val B = "(?<![\\p{L}\\p{N};:.,~])"
private const val E = "(?![\\p{L}\\p{N}])"
private val IC = setOf(RegexOption.IGNORE_CASE)

private val NUMBERS = mapOf(
    "due" to 2, "tre" to 3, "quattro" to 4, "cinque" to 5, "sei" to 6, "sette" to 7, "otto" to 8, "nove" to 9, "dieci" to 10, "dodici" to 12, "quindici" to 15,
    "venti" to 20, "venticinque" to 25, "trenta" to 30, "trentacinque" to 35, "quaranta" to 40, "quarantacinque" to 45, "cinquanta" to 50, "sessanta" to 60, "novanta" to 90,
    "una decina di" to 10, "una quindicina di" to 15, "una ventina di" to 20, "una trentina di" to 30, "una quarantina di" to 40,
    "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "twelve" to 12, "fifteen" to 15,
    "twenty" to 20, "twenty-five" to 25, "thirty" to 30, "thirty-five" to 35, "forty" to 40, "forty-five" to 45, "fifty" to 50, "sixty" to 60, "ninety" to 90,
)
private val N = "\\d{1,3}|" + NUMBERS.keys.sortedByDescending { it.length }.joinToString("|") { it.replace("-", "[ -]") }
private const val MINUTE = "(?:minuti|minutes|minute|mins|min)"

/** Groups: an hour, a couple of them, how many (1.5 too), "and a half" before the hours; then what goes past them, in words or in minutes. */
private val HOURS = Regex(
    "$B(?:(un['’]\\s?or(?:a|etta)|una ora|an hour)|(un paio (?:d['’]\\s?|di )ore|a couple (?:of )?hours)|(\\d{1,2}[.,]5|$N)( and a half)?[ -]?(?:ore|ora|orette|hours|hour|hrs|hr|h))" +
        "(?:\\s+(?:e|and)\\s+(mezz[ao]|a half|un quarto|a quarter|tre quarti|three quarters)|(?:\\s+(?:e|and))?\\s+($N)\\s?$MINUTE" +
        // "un'ora e venti", but not "un'ora e venti esercizi"
        "|\\s+(?:e|and)\\s+($N)(?=\\s*(?:$|[,.;])|\\s+(?:dalle|alle|domani|oggi|di|from|at|tomorrow|today)\\b))?$E",
    IC,
)
private val MINUTES = Regex("$B($N)[ -]?$MINUTE$E", IC)
private val PARTS = listOf(
    30 to "mezz['’]?\\s?or(?:a|etta)|mezza ora|half an hour|(?:a )?half[ -]hour",
    45 to "tre quarti d['’]\\s?ora|three[ -]quarters of an hour",
    15 to "(?:un )?quarto d['’]\\s?ora|(?:a )?quarter of an hour",
).map { (minutes, words) -> minutes to Regex("$B(?:$words)$E", IC) }

/** What goes with a length and leaves with it: "for about two hours", "un film di due ore". */
private val AROUND = Regex("(?:$B(?:per|for|di|da|of|circa|quasi|almeno|about|around|roughly|at least|(?:mi )?ci (?:vogliono|vuole|metto)|dura|it (?:will )?takes?|lasting)\\s+)+$", IC)
private val SURELY = Regex("$B(?:per|for)$E", IC)
private val WHEN_BEFORE = Regex("$B(?:tra|fra|in|entro|within|after|dopo|ogni|every|each|next|last|past|prossim[ei]|ultim[ei]|alle|ore|at)\\s+$", IC)
private val WHEN_AFTER = Regex("^\\s+(?:prima|before|dopo|after|fa|ago|later|earlier|early|from now|in anticipo)$E", IC)

private fun number(said: String): Int = said.toIntOrNull() ?: said.lowercase().replace(Regex("\\s+"), " ").let { NUMBERS[it] ?: NUMBERS[it.replace(' ', '-')] } ?: 0

private fun minutesOf(m: MatchResult): Int {
    val g = m.groupValues
    val hours = when {
        g[1].isNotEmpty() -> 60
        g[2].isNotEmpty() -> 120
        g[3].any { it == '.' || it == ',' } -> (g[3].replace(',', '.').toDouble() * 60).toInt()
        else -> number(g[3]) * 60
    }
    val past = g[5].lowercase().let { if (it.isEmpty()) 0 else if (it.startsWith("mezz") || it == "a half") 30 else if (it.startsWith("t")) 45 else 15 }
    return hours + past + (if (g[4].isNotEmpty()) 30 else 0) + number(g[6]) + number(g[7])
}

/** [text] with the first length said in it after "~", and the hour it starts at as it is typed. */
internal fun durationFromSpeech(text: String): String {
    if (findDuration(text) != null) return text
    val clear = halvesFromSpeech(text)
    val ranged = rangeFromSpeech(clear)
    return startFromSpeech(if (ranged != clear) ranged else lengthFromSpeech(clear))
}

private fun lengthFromSpeech(text: String): String {
    val said = HOURS.findAll(text).map { it.range to minutesOf(it) } + MINUTES.findAll(text).map { it.range to number(it.groupValues[1]) } +
        PARTS.flatMap { (minutes, words) -> words.findAll(text).map { it.range to minutes } }
    // of two that start together the longer: "un'ora e mezza" is no "un'ora"
    for ((range, minutes) in said.sortedWith(compareBy({ it.first.first }, { -it.first.last }))) {
        if (minutes !in 1..MAX_MINUTES) continue
        val around = AROUND.find(text.take(range.first))
        val before = text.take(around?.range?.first ?: range.first)
        val after = text.drop(range.last + 1)
        val sure = around != null && SURELY.containsMatchIn(around.value)
        // "10 ore 16" is the hour of the 10th
        if (WHEN_BEFORE.containsMatchIn(before) || Regex("^\\s+\\d").containsMatchIn(after) || (!sure && WHEN_AFTER.containsMatchIn(after))) continue
        // "un'ora di yoga" is yoga
        val rest = if (around == null) after.replace(Regex("^\\s+(?:di|of)(?=\\s)", IC), "") else after.replace(Regex("^\\s+(?:circa|or so)$E", IC), "")
        // a length alone is no task to give it to
        return if ((before + rest).count { it.isLetter() } < 2) text else "${before.trimEnd(' ', ',')} ~${durationToken(minutes)}$rest"
    }
    return text
}

private const val MAX_MINUTES = me.pallino.data.MAX_DURATION_MINUTES
private const val HOUR = "(\\d{1,2})(?:[:.](\\d{2}))?"
private val RANGE = Regex("$B(?:dalle)\\s+(?:ore\\s+)?$HOUR\\s+(?:fino\\s+)?alle\\s+(?:ore\\s+)?$HOUR$E", IC)
private val ENGLISH_RANGE = Regex("$B(?:from)\\s+$HOUR\\s?(am|pm)?\\s+(?:to|until|till)\\s+$HOUR\\s?(am|pm)?$E", IC)

/** "Alle 16 e mezza" is "alle 16:30". */
private fun halvesFromSpeech(text: String): String = Regex("$B(d?alle\\s+(?:ore\\s+)?\\d{1,2})\\s+e\\s+mezz[ao]$E", IC).replace(text) { it.groupValues[1] + ":30" }

/** "Dalle 16 alle 18", "from 4 to 6 pm": the hour it starts, and how long it is till the other. */
private fun rangeFromSpeech(text: String): String {
    fun minutes(hour: String, minute: String) = (hour.toInt() * 60 + (minute.toIntOrNull() ?: 0)).takeIf { hour.toInt() <= 24 && (minute.toIntOrNull() ?: 0) < 60 }
    // "dalle 11 all'1" goes past noon, "dalle 22 alle 2" past midnight
    fun length(start: Int, end: Int) = generateSequence(end - start) { it + HALF_DAY }.first { it > 0 }
    RANGE.find(text)?.let { m ->
        val (h, min, endH, endMin) = m.destructured
        val start = minutes(h, min) ?: return text
        val end = minutes(endH, endMin) ?: return text
        return text.replaceRange(m.range, "~${durationToken(length(start, end))} alle $h${if (min.isEmpty()) "" else ":$min"}")
    }
    ENGLISH_RANGE.find(text)?.let { m ->
        val (h, min, half, endH, endMin, endHalf) = m.destructured
        val start = minutes(h, min) ?: return text
        val end = minutes(endH, endMin) ?: return text
        val length = length(start, end)
        val clock = "$h${if (min.isEmpty()) "" else ":$min"}"
        if (half.isEmpty() && endHalf.isEmpty()) return if (min.isEmpty() || endMin.isEmpty()) text else text.replaceRange(m.range, "~${durationToken(length)} at $clock")
        // "from 11 to 1 pm" starts in the morning
        val startHalf = half.ifEmpty { if (start % HALF_DAY < end % HALF_DAY) endHalf else if (endHalf.equals("pm", ignoreCase = true)) "am" else "pm" }
        return text.replaceRange(m.range, "~${durationToken(length)} at $clock $startHalf")
    }
    return text
}

private const val HALF_DAY = 12 * 60

/** "Dalle 16" and "from 4 pm" are when it starts, as "alle 16" and "at 4 pm" are. */
private fun startFromSpeech(text: String): String = text
    .replace(Regex("$B(?:a partire\\s+)?dalle(?=\\s+(?:ore\\s+)?\\d)", IC), "alle")
    .replace(Regex("$B(?:starting\\s+)?(?:from|starting at)(?=\\s+\\d{1,2}(?::\\d{2})?(?:\\s?(?:am|pm)|(?<=:\\d\\d))$E)", IC), "at")
