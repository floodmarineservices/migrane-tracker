package com.barryflood.migrane.core

/**
 * Rules-based plain-language summary. No generative model, no clinical advice, no ranking of treatments.
 */
object Narrative {

    private val words = listOf("no", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten")

    fun count(n: Int) = if (n in words.indices) words[n] else n.toString()
    private fun cap(s: String) = s.replaceFirstChar { it.uppercase() }
    private fun plural(n: Int, one: String, many: String = one + "s") = if (n == 1) one else many

    fun duration(minutes: Long): String {
        val h = minutes / 60; val m = minutes % 60
        return when {
            h == 0L -> "$m min"
            m == 0L -> "$h h"
            else -> "$h h $m min"
        }
    }

    fun pct(x: Double?) = x?.let { formatFixed1(it) + "%" } ?: "n/a"

    fun attacks(r: ReportSnapshot, periodWord: String = "in this period"): List<String> = buildList {
        val n = r.migraineAttacksStarted
        add(if (n == 0) "No migraines started $periodWord." else "${cap(count(n))} ${plural(n, "migraine")} started $periodWord.")
        if (r.migrainesPastMidnight > 0) add("${cap(count(r.migrainesPastMidnight))} continued past midnight.")
        if (r.migraineEpisodesWithoutPain > 0) add("${cap(count(r.migraineEpisodesWithoutPain))} was recorded without head pain.".let {
            if (r.migraineEpisodesWithoutPain == 1) it else it.replace(" was ", " were ")
        })
        if (r.completedMigraines > 0) {
            val med = r.medianCompletedMigraineMinutes!!
            add(
                "The ${count(r.completedMigraines)} completed ${plural(r.completedMigraines, "attack")} lasted " +
                    "${duration(r.completedMigraineMinutes)} in total, with a median duration of ${duration(kotlin.math.round(med).toLong())}."
            )
        }
        if (r.ongoingMigraines > 0) add("${cap(count(r.ongoingMigraines))} ${plural(r.ongoingMigraines, "attack is", "attacks are")} still open.")
        add("You recorded head pain on ${count(r.anyHeadPainDays)} ${plural(r.anyHeadPainDays, "day")}.")
    }

    fun medicines(r: ReportSnapshot): List<String> = buildList {
        val f = r.acuteFollowUps
        add(
            "You logged ${count(r.acuteDoses)} acute ${plural(r.acuteDoses, "dose")} across ${count(r.acuteUseDays)} ${plural(r.acuteUseDays, "day")}, " +
                "and preventive medicine on ${r.preventiveTakenDays} ${plural(r.preventiveTakenDays, "day")}" +
                (if (r.preventiveSkippedDays > 0) " with ${count(r.preventiveSkippedDays)} skipped ${plural(r.preventiveSkippedDays, "entry", "entries")}." else ".")
        )
        if (f.recorded > 0) add("${cap(count(f.better))} of ${count(f.recorded)} recorded follow-ups said “better”.")
        if (f.missing > 0) add("${cap(count(f.missing))} acute ${plural(f.missing, "dose")} had no follow-up.")
    }

    fun comparison(c: Comparison, label: String = c.spec.factor.replace('_', ' ')): List<String> {
        val cp = c.spec.checkpoint.toString().take(5)
        if (c.status == ComparisonStatus.INSUFFICIENT_DATA) return listOf(
            "Not enough comparable mornings yet to compare $label. ${c.eligible} ${plural(c.eligible, "morning")} had a $cp check-in and complete follow-up."
        )
        return listOf(
            "${cap(label)} recorded at $cp was followed by migraine within ${c.spec.horizonHours} hours on " +
                "${c.with.onsets} of ${c.with.eligible} mornings (${pct(c.with.percent1dp)}).",
            "Without ${label.substringAfterLast(' ')} the figure was ${c.without.onsets} of ${c.without.eligible} (${pct(c.without.percent1dp)}).",
            "The difference was ${formatFixed1(c.differencePp1dp!!)} percentage points.",
            "Only ${c.eligible} mornings had a comparable check-in and complete follow-up. These figures cannot establish the cause of an attack or predict the next one.",
        )
    }
}

/** Dot decimal, exactly one fractional digit, sign preserved. */
fun formatFixed1(x: Double): String {
    val tenths = kotlin.math.round(x * 10).toLong()
    val sign = if (tenths < 0) "-" else ""
    val a = kotlin.math.abs(tenths)
    return "$sign${a / 10}.${a % 10}"
}
