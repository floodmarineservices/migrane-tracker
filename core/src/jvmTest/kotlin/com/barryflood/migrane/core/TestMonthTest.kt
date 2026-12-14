package com.barryflood.migrane.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Section 20: compute from the November 2026 records first, then compare with the fixture's expected block. */
class TestMonthTest {
    private val zone = TimeZone.of(Fixture.root["time_zone"]!!.jsonPrimitive.content)
    private val period = ReportPeriod.month(2026, 11, zone)
    private val report = ReportEngine.build(Fixture.diary, period, generatedAt = Instant.parse("2026-12-01T09:00:00Z"))

    @Test fun periodMatchesFixtureInterval() {
        assertEquals(Instant.parse(Fixture.root["interval_start"]!!.jsonPrimitive.content), period.start)
        assertEquals(Instant.parse(Fixture.root["interval_end_exclusive"]!!.jsonPrimitive.content), period.endExclusive)
    }

    @Test fun coverage() {
        assertEquals(Fixture.expectedInt("calendar_days"), report.calendarDays)
        assertEquals(Fixture.expectedInt("reviewed_days"), report.reviewedDays)
        assertEquals(Fixture.expectedInt("unreviewed_days"), report.unreviewedDays)
        assertEquals(Fixture.expectedInt("confirmed_days_without_headache_or_migraine"), report.confirmedClearDays)
        assertEquals(0, report.conflictDays)
    }

    @Test fun attacksAndDays() {
        assertEquals(Fixture.expectedInt("migraine_attacks_started"), report.migraineAttacksStarted)
        assertEquals(Fixture.expectedInt("migraine_days"), report.migraineDays)
        assertEquals(Fixture.expectedInt("migraine_days_with_pain"), report.migraineDaysWithPain)
        assertEquals(Fixture.expectedInt("migraine_episodes_without_pain"), report.migraineEpisodesWithoutPain)
        assertEquals(Fixture.expectedInt("separate_headache_episodes"), report.separateHeadacheEpisodes)
        assertEquals(Fixture.expectedInt("headache_only_days"), report.headacheOnlyDays)
        assertEquals(Fixture.expectedInt("any_head_pain_days"), report.anyHeadPainDays)
        assertEquals(Fixture.expectedInt("any_headache_or_migraine_days"), report.anyHeadacheOrMigraineDays)
        assertEquals(1, report.migrainesPastMidnight)
    }

    @Test fun durations() {
        assertEquals(Fixture.expectedInt("closed_migraine_minutes").toLong(), report.completedMigraineMinutes)
        assertEquals(Fixture.expectedInt("median_closed_migraine_minutes").toDouble(), report.medianCompletedMigraineMinutes)
    }

    @Test fun medicines() {
        assertEquals(Fixture.expectedInt("acute_doses"), report.acuteDoses)
        assertEquals(Fixture.expectedInt("acute_use_days"), report.acuteUseDays)
        assertEquals(Fixture.expectedInt("preventive_taken_days"), report.preventiveTakenDays)
        assertEquals(Fixture.expectedInt("preventive_skipped_days"), report.preventiveSkippedDays)
        val f = report.acuteFollowUps
        assertEquals(Fixture.expectedInt("follow_ups_acute", "better"), f.better)
        assertEquals(Fixture.expectedInt("follow_ups_acute", "same"), f.same)
        assertEquals(Fixture.expectedInt("follow_ups_acute", "worse"), f.worse)
        assertEquals(Fixture.expectedInt("follow_ups_acute", "missing"), f.missing)
    }

    @Test fun neckStiffnessComparison() {
        val c = report.comparisons.single()
        assertEquals(Fixture.expectedInt("neck_stiffness_08_to_20", "with", "onsets"), c.with.onsets)
        assertEquals(Fixture.expectedInt("neck_stiffness_08_to_20", "with", "eligible"), c.with.eligible)
        assertEquals(Fixture.expectedInt("neck_stiffness_08_to_20", "without", "onsets"), c.without.onsets)
        assertEquals(Fixture.expectedInt("neck_stiffness_08_to_20", "without", "eligible"), c.without.eligible)
        assertEquals(Fixture.expectedDouble("neck_stiffness_08_to_20", "difference_percentage_points_1dp"), c.differencePp1dp)
        val status = Fixture.expected["neck_stiffness_08_to_20"]!!.jsonObject["status"]!!.jsonPrimitive.content
        assertEquals(status, c.status.name.lowercase())
        assertEquals(50.0, c.with.percent1dp); assertEquals(7.1, c.without.percent1dp)
    }

    @Test fun leadTimeAndWeather() {
        assertEquals(Fixture.expectedInt("M1_first_symptom_to_start_minutes").toLong(), report.leadTimesMinutes["M1"])
        val six = report.pressureChanges.single { it.hours == 6 }
        assertEquals(Fixture.expectedDouble("pressure_change_6h_hpa"), six.changeHpa)
        val checkpoint = Instant.parse("2026-11-10T08:00:00Z")
        assertEquals(Fixture.expected["pressure_usable_for_0800_prediction"]!!.jsonPrimitive.boolean, ReportEngine.usableAt(six, checkpoint))
        assertEquals(Fixture.expected["public_forecast_available"]!!.jsonPrimitive.boolean, BuildFlags.PUBLIC_FORECAST_ENABLED)
    }

    @Test fun narrativeMatchesBrief() {
        assertEquals(
            listOf(
                "Four migraines started this month.",
                "One continued past midnight.",
                "One was recorded without head pain.",
                "The four completed attacks lasted 16 h 15 min in total, with a median duration of 3 h 45 min.",
                "You recorded head pain on seven days.",
            ),
            Narrative.attacks(report, "this month"),
        )
        assertEquals(
            listOf(
                "You logged six acute doses across five days, and preventive medicine on 23 days with one skipped entry.",
                "Three of four recorded follow-ups said “better”.",
                "Two acute doses had no follow-up.",
            ),
            Narrative.medicines(report),
        )
        val c = Narrative.comparison(report.comparisons.single())
        assertEquals("Neck stiffness recorded at 08:00 was followed by migraine within 12 hours on 3 of 6 mornings (50.0%).", c[0])
        assertEquals("Without stiffness the figure was 1 of 14 (7.1%).", c[1])
        assertEquals("The difference was 42.9 percentage points.", c[2])
    }

    @Test fun csvContainsEveryContractRow() {
        assertEquals(Fixture.csvHeader, CsvExport.HEADER)
        val aliases = mapOf("episode:M1" to "E1", "symptom:S3" to "S1", "dose:D1" to "RX1")
        val random = CsvExport.RandomIds()
        val ids = CsvExport.IdMapper { kind, id -> aliases["$kind:$id"] ?: if (kind == "weather") "W1" else random.id(kind, id) }
        val text = CsvExport.write(report, ids)
        assertTrue(text.startsWith(CsvExport.BOM))
        assertFalse(text.removePrefix(CsvExport.BOM).contains(CsvExport.BOM))
        assertTrue(text.split("\r\n").dropLast(1).none { it.contains('\n') })
        val ours = CsvExport.parse(text)
        assertTrue(ours.all { it.size == 20 }, "rectangular")
        val expected = CsvExport.parse(Fixture.csvExample.replace("\r\n", "\n").replace("\n", "\r\n"))
        assertEquals(expected.first(), ours.first())
        for (row in expected.drop(1)) assertTrue(row in ours, "missing contract row: $row")
    }

    @Test fun accessCases() {
        val t = Fixture.accessTests
        val firstSave = Instant.parse(t["first_save_utc"]!!.jsonPrimitive.content)
        assertEquals(Instant.parse(t["free_until_exclusive"]!!.jsonPrimitive.content), AccessPolicy.freeUntil(firstSave))
        assertEquals(13, Fixture.accessCases.size)
        for (case in Fixture.accessCases.map { it.jsonObject }) {
            val name = case["name"]!!.jsonPrimitive.content
            val d = AccessPolicy.decide(
                AccessPolicy.Inputs(
                    now = Instant.parse(case["now_utc"]!!.jsonPrimitive.content),
                    firstSaveAt = firstSave,
                    storeState = AccessPolicy.StoreState.valueOf(case["verified_store_state"]!!.jsonPrimitive.content.uppercase()),
                    grantScopes = case["valid_complimentary_scopes"]!!.jsonArray
                        .map { AccessPolicy.GrantScope.valueOf(it.jsonPrimitive.content.uppercase()) }.toSet(),
                )
            )
            val e = case["expected"]!!.jsonObject.mapValues { it.value.jsonPrimitive.boolean }
            val actual = mapOf(
                "new_log" to d.newLog, "download_pdf" to d.downloadPdf, "download_csv" to d.downloadCsv,
                "read_existing" to d.readExisting, "close_active" to d.closeActive,
                "personal_data_request" to d.personalDataRequest, "admin" to d.admin,
            )
            assertEquals(e, actual, name)
        }
    }
}
