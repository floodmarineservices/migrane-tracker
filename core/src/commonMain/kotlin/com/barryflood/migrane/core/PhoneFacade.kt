package com.barryflood.migrane.core

import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * A Swift-friendly entry point. Objective-C export has no default arguments and awkward Kotlin time
 * types, so this facade speaks in epoch milliseconds, strings and simple rows.
 */
class PhoneFacade(zoneId: String, newId: () -> String) {
    private val zone = TimeZone.of(zoneId)
    val diary = Diary(DiaryData(), newId)

    data class Row(val epochMillis: Long, val localText: String, val title: String, val linked: Boolean)

    data class OpenEpisode(val id: String, val kind: String, val startedEpochMillis: Long)

    private fun t(ms: Long) = Instant.fromEpochMilliseconds(ms)

    fun logSymptom(code: String, atMillis: Long): String = diary.logSymptom(code, t(atMillis)).id
    fun startHeadache(atMillis: Long): String = diary.startHeadache(t(atMillis)).id

    /** Returns the IDs of unlinked symptoms from the preceding 48 hours to offer as links. */
    fun migraineNow(atMillis: Long): List<String> {
        val open = diary.openEpisode
        if (open != null) {
            if (open.kind == EpisodeKind.HEADACHE) diary.relabelAsMigraine(open.id, t(atMillis), t(atMillis))
            return emptyList()
        }
        val e = diary.startMigraine(t(atMillis))
        return diary.suggestLinks(e.id).map { it.id }
    }

    fun link(symptomIds: List<String>, atMillis: Long) {
        diary.openEpisode?.let { diary.link(symptomIds, it.id, t(atMillis)) }
    }

    fun endOpen(atMillis: Long) { diary.openEpisode?.let { diary.end(it.id, t(atMillis)) } }
    fun undo(): Boolean = diary.undo()

    fun openEpisode(): OpenEpisode? = diary.openEpisode?.let {
        OpenEpisode(it.id, it.kind.name.lowercase(), it.startedAt.toEpochMilliseconds())
    }

    fun timeline(): List<Row> {
        val s = diary.state
        val rows = s.symptoms.map { Row(it.startedAt.toEpochMilliseconds(), local(it.startedAt), "Symptom: " + it.code.replace('_', ' '), it.episodeId != null) } +
            s.episodes.map { Row(it.startedAt.toEpochMilliseconds(), local(it.startedAt), it.kind.name.lowercase().replaceFirstChar { c -> c.uppercase() } + " " + it.status.name.lowercase(), false) }
        return rows.sortedByDescending { it.epochMillis }
    }

    fun monthSummary(year: Int, month: Int, nowMillis: Long): List<String> {
        val r = ReportEngine.build(diary.state, ReportPeriod.month(year, month, zone), t(nowMillis))
        return Narrative.attacks(r, "this month") + Narrative.medicines(r) + r.comparisons.flatMap { Narrative.comparison(it) }
    }

    fun monthCsv(year: Int, month: Int, nowMillis: Long): String =
        CsvExport.write(ReportEngine.build(diary.state, ReportPeriod.month(year, month, zone), t(nowMillis)))

    private fun local(i: Instant) = i.toLocalDateTime(zone).let { "${it.date} ${it.time.toString().take(5)}" }
}
