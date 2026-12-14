package com.barryflood.migrane.core

import kotlin.random.Random
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.toLocalDateTime

/**
 * CSV export contract, schema version 1. One rectangular UTF-8 file with BOM, comma separators,
 * CRLF line endings and the same 20 columns on every row.
 */
object CsvExport {

    const val SCHEMA_VERSION = 1
    const val BOM = "﻿"

    val HEADER = listOf(
        "schema_version", "period_start", "period_end", "report_zone", "row_type", "record_id", "episode_id",
        "local_date", "local_time", "started_at", "ended_at", "recorded_at", "metric", "value", "unit",
        "status", "numerator", "denominator", "source", "notes",
    )

    enum class Scope { FULL, SUMMARY_ONLY, DIARY_ROWS_ONLY }

    /** Export-local identifiers. Real exports use random IDs so files cannot be joined back to the account. */
    fun interface IdMapper { fun id(kind: String, sourceId: String): String }

    class RandomIds(private val random: Random = Random.Default) : IdMapper {
        private val seen = mutableMapOf<String, String>()
        override fun id(kind: String, sourceId: String) = seen.getOrPut("$kind:$sourceId") {
            (1..10).joinToString("") { "0123456789abcdefghjkmnpqrstvwxyz"[random.nextInt(32)].toString() }
        }
    }

    /** A cell is either a number (written as is, sign preserved) or untrusted text (quoted and neutralised). */
    sealed interface Cell
    data class Num(val text: String) : Cell
    data class Text(val text: String) : Cell
    private val blank = Text("")

    data class Row(val cells: Map<String, Cell>)

    fun rows(r: ReportSnapshot, ids: IdMapper = RandomIds(), scope: Scope = Scope.FULL): List<List<Cell>> {
        val zone = r.period.zone
        val common = mapOf(
            "schema_version" to Num(SCHEMA_VERSION.toString()),
            "period_start" to Text(r.period.firstDate.toString()),
            "period_end" to Text(r.period.lastDate.toString()),
            "report_zone" to Text(zone.id),
        )
        val out = mutableListOf<List<Cell>>()
        fun add(vararg pairs: Pair<String, Cell?>) {
            val m = common + pairs.filter { it.second != null }.associate { it.first to it.second!! }
            out += HEADER.map { m[it] ?: blank }
        }
        fun ts(t: Instant?) = t?.let { Text(it.toString()) }
        fun localDate(t: Instant): LocalDate = t.toLocalDateTime(zone).date
        fun localTime(t: Instant) = t.toLocalDateTime(zone).time.let {
            Text("${pad(it.hour)}:${pad(it.minute)}:${pad(it.second)}")
        }
        fun ep(id: String?) = id?.let { Text(ids.id("episode", it)) }

        if (scope != Scope.DIARY_ROWS_ONLY) {
            fun summary(metric: String, value: Number?, unit: String) =
                add("row_type" to Text("summary"), "metric" to Text(metric), "value" to value?.let { Num(numText(it)) }, "unit" to Text(unit))
            summary("calendar_days", r.calendarDays, "days")
            summary("reviewed_days", r.reviewedDays, "days")
            summary("unreviewed_days", r.unreviewedDays, "days")
            summary("confirmed_clear_days", r.confirmedClearDays, "days")
            summary("migraine_attacks_started", r.migraineAttacksStarted, "attacks")
            summary("migraine_days", r.migraineDays, "days")
            summary("migraine_days_with_pain", r.migraineDaysWithPain, "days")
            summary("migraine_episodes_without_pain", r.migraineEpisodesWithoutPain, "attacks")
            summary("headache_episodes", r.separateHeadacheEpisodes, "episodes")
            summary("unsure_episodes", r.unsureEpisodes, "episodes")
            summary("headache_only_days", r.headacheOnlyDays, "days")
            summary("head_pain_days", r.anyHeadPainDays, "days")
            summary("headache_or_migraine_days", r.anyHeadacheOrMigraineDays, "days")
            summary("completed_migraine_minutes", r.completedMigraineMinutes, "min")
            summary("median_completed_migraine_minutes", r.medianCompletedMigraineMinutes, "min")
            summary("acute_doses", r.acuteDoses, "doses")
            summary("acute_use_days", r.acuteUseDays, "days")
            summary("preventive_taken_days", r.preventiveTakenDays, "days")
            summary("preventive_skipped_days", r.preventiveSkippedDays, "days")
            summary("acute_follow_up_better", r.acuteFollowUps.better, "doses")
            summary("acute_follow_up_same", r.acuteFollowUps.same, "doses")
            summary("acute_follow_up_worse", r.acuteFollowUps.worse, "doses")
            summary("acute_follow_up_missing", r.acuteFollowUps.missing, "doses")
        }

        if (scope != Scope.SUMMARY_ONLY) {
            for (e in r.episodes) {
                val start = e.migraineStart ?: e.startedAt
                val status = buildString {
                    append(e.status.name.lowercase())
                    if (e.startedAt < r.period.start) append(";carry_in")
                }
                add(
                    "row_type" to Text("episode"), "record_id" to ep(e.id), "episode_id" to ep(e.id),
                    "local_date" to Text(localDate(start).toString()), "local_time" to localTime(start),
                    "started_at" to ts(start), "ended_at" to ts(e.endedAt),
                    "metric" to Text(e.kind.name.lowercase()), "value" to e.endedAt?.let { Num(((it - start).inWholeMinutes).toString()) },
                    "unit" to Text("min"), "status" to Text(status), "source" to Text("manual"),
                )
                e.painIntervals.forEachIndexed { i, p ->
                    add(
                        "row_type" to Text("pain"), "record_id" to Text(ids.id("pain", "${e.id}#$i")), "episode_id" to ep(e.id),
                        "local_date" to Text(localDate(p.start).toString()), "local_time" to localTime(p.start),
                        "started_at" to ts(p.start), "ended_at" to ts(p.end), "metric" to Text("head_pain"),
                        "value" to Num(((p.end - p.start).inWholeMinutes).toString()), "unit" to Text("min"), "source" to Text("manual"),
                    )
                }
            }
            for (s in r.symptoms) add(
                "row_type" to Text("symptom"), "record_id" to Text(ids.id("symptom", s.id)), "episode_id" to ep(s.episodeId),
                "local_date" to Text(localDate(s.startedAt).toString()), "local_time" to localTime(s.startedAt),
                "started_at" to ts(s.startedAt), "ended_at" to ts(s.endedAt), "recorded_at" to ts(s.recordedAt),
                "metric" to Text(s.customLabel ?: s.code), "source" to Text("manual"),
            )
            for (d in r.doses) {
                val rid = Text(ids.id("dose", d.id))
                add(
                    "row_type" to Text("medicine"), "record_id" to rid, "episode_id" to ep(d.episodeId),
                    "local_date" to Text(localDate(d.diaryTime).toString()), "local_time" to localTime(d.diaryTime),
                    "started_at" to ts(d.takenAt), "metric" to Text(d.medicineName),
                    "value" to d.amount?.let { Num(it) }, "unit" to d.unit?.let { Text(it) },
                    "status" to Text(d.status.name.lowercase()), "source" to Text("manual"),
                )
                d.followUp?.let { f ->
                    add(
                        "row_type" to Text("outcome"), "record_id" to rid, "episode_id" to ep(d.episodeId),
                        "local_date" to Text(localDate(f.at).toString()), "local_time" to localTime(f.at),
                        "started_at" to ts(f.at), "metric" to Text("relief"), "value" to f.painScore?.let { Num(it.toString()) },
                        "status" to Text(f.outcome.name.lowercase()), "source" to Text("manual"),
                    )
                }
            }
            for (p in r.pressureChanges.filter { it.hours == 6 }) add(
                "row_type" to Text("weather"), "record_id" to Text(ids.id("weather", "${p.areaToken}@${p.at}")),
                "local_date" to Text(localDate(p.at).toString()), "local_time" to localTime(p.at),
                "started_at" to ts(p.at), "recorded_at" to ts(p.availableAt), "metric" to Text("pressure_change_${p.hours}h"),
                "value" to Num(formatFixed1(p.changeHpa)), "unit" to Text("hPa"), "source" to Text(p.provider),
            )
        }

        if (scope != Scope.DIARY_ROWS_ONLY) {
            for (c in r.comparisons) for ((suffix, rate) in listOf("present" to c.with, "absent" to c.without)) add(
                "row_type" to Text("pattern"), "metric" to Text("${c.spec.factor}_${suffix}_${c.spec.horizonHours}h"),
                "value" to rate.percent1dp?.let { Num(formatFixed1(it)) }, "unit" to Text("percent"),
                "status" to Text(c.status.name.lowercase()),
                "numerator" to Num(rate.onsets.toString()), "denominator" to Num(rate.eligible.toString()),
            )
        }
        return out
    }

    /** The full file: BOM, header and rows, CRLF line endings. */
    fun write(r: ReportSnapshot, ids: IdMapper = RandomIds(), scope: Scope = Scope.FULL): String = buildString {
        append(BOM)
        append(HEADER.joinToString(",")).append("\r\n")
        for (row in rows(r, ids, scope)) append(row.joinToString(",") { encode(it) }).append("\r\n")
    }

    fun encode(c: Cell): String = when (c) {
        is Num -> c.text
        is Text -> quote(neutralise(c.text))
    }

    /** Untrusted text that a spreadsheet would read as a formula gets a leading apostrophe. */
    fun neutralise(s: String): String {
        val firstSignificant = s.firstOrNull { !(it.isWhitespace() || it.code < 0x20 || it.code == 0x7F) }
        val risky = firstSignificant != null && firstSignificant in "=+-@" || s.firstOrNull()?.let { it == '\t' || it == '\r' } == true
        return if (risky) "'$s" else s
    }

    fun quote(s: String) =
        if (s.any { it == ',' || it == '"' || it == '\r' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    /** Parses CSV text back into rows (used by tests and the PDF/screen parity checks). */
    fun parse(text: String): List<List<String>> {
        val src = text.removePrefix(BOM)
        val rows = mutableListOf<List<String>>(); var row = mutableListOf<String>(); val cell = StringBuilder()
        var i = 0; var inQuotes = false
        while (i < src.length) {
            val ch = src[i]
            when {
                inQuotes && ch == '"' && i + 1 < src.length && src[i + 1] == '"' -> { cell.append('"'); i++ }
                ch == '"' -> inQuotes = !inQuotes
                !inQuotes && ch == ',' -> { row += cell.toString(); cell.clear() }
                !inQuotes && ch == '\r' && i + 1 < src.length && src[i + 1] == '\n' -> {
                    row += cell.toString(); cell.clear(); rows += row; row = mutableListOf(); i++
                }
                else -> cell.append(ch)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); rows += row }
        return rows
    }

    private fun pad(n: Int) = n.toString().padStart(2, '0')
    private fun numText(n: Number): String = when (n) {
        is Double -> if (n % 1.0 == 0.0) n.toLong().toString() else n.toString()
        else -> n.toString()
    }
}
