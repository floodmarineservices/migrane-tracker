package com.barryflood.migrane.core

import java.io.File
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Test adapter for fixtures/test-month-2026-11.json. Maps the fixture's domain objects onto the
 * core model. The fixture is synthetic and must never be loaded into a production build.
 */
object Fixture {
    val root: JsonObject by lazy {
        val f = generateSequence(File("").absoluteFile) { it.parentFile }
            .map { File(it, "fixtures/test-month-2026-11.json") }.first { it.exists() }
        Json.parseToJsonElement(f.readText()).jsonObject
    }

    private fun JsonObject.str(k: String) = this[k]?.takeIf { it != JsonNull }?.jsonPrimitive?.contentOrNull
    private fun JsonObject.inst(k: String) = str(k)?.let { Instant.parse(it) }

    val diary: DiaryData by lazy {
        val episodes = root["episodes"]!!.jsonArray.map { it.jsonObject }.map { e ->
            Episode(
                id = e.str("id")!!,
                kind = EpisodeKind.valueOf(e.str("kind")!!.uppercase()),
                startedAt = e.inst("started_at")!!,
                endedAt = e.inst("ended_at"),
                status = if (e.inst("ended_at") != null) EpisodeStatus.ENDED else EpisodeStatus.ACTIVE,
                painIntervals = e["pain_intervals"]!!.jsonArray.map { p ->
                    val a = p.jsonArray; Interval(Instant.parse(a[0].jsonPrimitive.content), Instant.parse(a[1].jsonPrimitive.content))
                },
                painStatus = PainStatus.valueOf(e.str("pain_status")!!.uppercase()),
                peakPain = e["peak_pain_0_to_10"]?.jsonPrimitive?.int,
                classificationHistory = e["classification_history"]!!.jsonArray.map { it.jsonObject }.map { c ->
                    ClassificationChange(c.inst("at")!!, EpisodeKind.valueOf(c.str("kind")!!.uppercase()), c.inst("confirmed_start"))
                },
            )
        }
        val symptoms = root["symptoms"]!!.jsonArray.map { it.jsonObject }.map { s ->
            SymptomEvent(
                id = s.str("id")!!, code = s.str("symptom")!!, startedAt = s.inst("started_at")!!,
                recordedAt = s.inst("recorded_at")!!, endedAt = s.inst("ended_at"),
                episodeId = s.str("episode_id"), linkConfirmedAt = s.inst("link_confirmed_at"),
            )
        }
        val doses = root["medication_events"]!!.jsonArray.map { it.jsonObject }.map { d ->
            val fu = d["follow_up"]?.takeIf { it != JsonNull }?.jsonObject
            DoseEvent(
                id = d.str("id")!!, medicineName = d.str("name")!!,
                purpose = MedicinePurpose.valueOf(d.str("purpose")!!.uppercase()),
                status = DoseStatus.valueOf(d.str("status")!!.uppercase()),
                takenAt = d.inst("taken_at"), recordedAt = d.inst("recorded_at") ?: d.inst("taken_at")!!,
                amount = d.str("amount"), unit = d.str("unit"), episodeId = d.str("episode_id"),
                followUp = fu?.let { FollowUp(it.inst("at")!!, FollowUpOutcome.valueOf(it.str("status")!!.uppercase())) },
            )
        }
        val reviews = root["day_reviews"]!!.jsonArray.map { it.jsonObject }.map { r ->
            val ci = r["morning_check_in"]?.takeIf { it != JsonNull }?.jsonObject
            DayReview(
                date = LocalDate.parse(r.str("date")!!), completeThrough = r.inst("complete_through")!!,
                reviewedAt = r.inst("reviewed_at")!!,
                morningCheckIn = ci?.let {
                    MorningCheckIn(it.inst("as_of")!!, it.filterKeys { k -> k != "as_of" }.mapValues { (_, v) ->
                        if (v.jsonPrimitive.boolean) Truth.YES else Truth.NO
                    })
                },
                confirmedNoHeadacheOrMigraine = r["confirmed_no_headache_or_migraine"]!!.jsonPrimitive.boolean,
            )
        }
        val w = root["weather"]!!.jsonObject
        val weather = WeatherSeries(
            provider = w.str("provider")!!, areaToken = w.str("place_token")!!,
            samples = w["samples"]!!.jsonArray.map { it.jsonObject }.map {
                PressureSample(it.inst("valid_at")!!, it["pressure_msl"]!!.jsonPrimitive.content.toDouble())
            },
            availableAt = w.inst("available_at")!!,
        )
        DiaryData(episodes, symptoms, doses, reviews, listOf(weather))
    }

    val expected: JsonObject get() = root["expected"]!!.jsonObject
    fun expectedInt(vararg path: String): Int {
        var o: JsonObject = expected
        for (k in path.dropLast(1)) o = o[k]!!.jsonObject
        return o[path.last()]!!.jsonPrimitive.int
    }
    fun expectedDouble(vararg path: String): Double {
        var o: JsonObject = expected
        for (k in path.dropLast(1)) o = o[k]!!.jsonObject
        return o[path.last()]!!.jsonPrimitive.content.toDouble()
    }

    val csvExample: String get() = root["csv_contract"]!!.jsonObject.str("example_text_without_bom")!!
    val csvHeader: List<String> get() = root["csv_contract"]!!.jsonObject["csv_contract".let { "header" }]!!.jsonArray.map { it.jsonPrimitive.content }
    val accessTests: JsonObject get() = root["access_tests"]!!.jsonObject
    val accessCases: JsonArray get() = accessTests["cases"]!!.jsonArray
}
