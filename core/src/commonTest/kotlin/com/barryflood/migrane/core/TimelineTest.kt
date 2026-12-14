package com.barryflood.migrane.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Instant
import kotlinx.datetime.TimeZone

class TimelineTest {
    private var n = 0
    private fun diary() = Diary { "id${++n}" }
    private fun t(s: String) = Instant.parse("2026-11-${s}:00Z")
    private val london = TimeZone.of("Europe/London")

    /** The brief's first acceptance test. */
    @Test fun firstAcceptanceTest() {
        val d = diary()
        val stiff = d.logSymptom("neck_stiffness", t("03T07:10"))
        val m = d.startMigraine(t("03T09:45"))
        assertEquals(listOf(stiff), d.suggestLinks(m.id))
        d.link(listOf(stiff.id), m.id, t("03T09:46"))
        assertEquals(t("03T07:10"), d.state.symptoms.single().startedAt)
        assertEquals(t("03T09:45"), d.episode(m.id).startedAt)
        d.end(m.id, t("03T14:15"))

        val other = d.logSymptom("neck_stiffness", t("08T07:10"))
        d.resolveSymptom(other.id, t("08T10:00"))

        val r = ReportEngine.build(d.state, ReportPeriod.month(2026, 11, london), t("30T12:00"))
        assertEquals(1, r.migraineAttacksStarted)
        assertEquals(155L, r.leadTimesMinutes[m.id])
        assertEquals("2 h 35 min", Narrative.duration(r.leadTimesMinutes[m.id]!!))
        assertEquals(270L, r.completedMigraineMinutes)
        assertEquals(2, r.symptoms.size)
    }

    /** Section 04 walk-through: 07:10 symptoms, 09:45 migraine, 10:00 dose, 14:15 end. */
    @Test fun walkThrough() {
        val d = diary()
        val neck = d.logSymptom("neck_stiffness", t("03T07:10"))
        val light = d.logSymptom("light_sensitivity", t("03T07:10"))
        assertTrue(d.state.episodes.isEmpty())
        val m = d.startMigraine(t("03T09:45"))
        d.link(listOf(neck.id, light.id), m.id, t("03T09:46"))
        d.logDose(DoseEvent("dose1", "Example A", MedicinePurpose.ACUTE, DoseStatus.TAKEN, t("03T10:00"), t("03T10:00"), "1", "unit", m.id,
            FollowUp(t("03T12:00"), FollowUpOutcome.BETTER)))
        d.end(m.id, t("03T14:15"))
        assertEquals(270L, d.episode(m.id).durationMinutes)
        // A lingering symptom stays open until explicitly resolved.
        assertNull(d.state.symptoms.first { it.id == neck.id }.endedAt)
        // Unlinking keeps both entries.
        d.unlink(neck.id)
        assertEquals(2, d.state.symptoms.size); assertEquals(1, d.state.episodes.size)
    }

    @Test fun relabelKeepsIdAndCountsOnce() {
        val d = diary()
        val h = d.startHeadache(t("10T18:30"))
        assertFailsWith<IllegalStateException> { d.startMigraine(t("10T19:15")) }
        d.relabelAsMigraine(h.id, t("10T19:15"), migraineBegan = t("10T18:30"))
        val e = d.episode(h.id)
        assertEquals(EpisodeKind.MIGRAINE, e.kind)
        assertEquals(t("10T18:30"), e.startedAt)
        assertEquals(2, e.classificationHistory.size)
        d.end(h.id, t("11T02:30"))
        val r = ReportEngine.build(d.state, ReportPeriod.month(2026, 11, london), t("30T12:00"))
        assertEquals(1, r.migraineAttacksStarted); assertEquals(0, r.separateHeadacheEpisodes)
        assertEquals(2, r.migraineDays)
    }

    @Test fun twoAttacksSameDateAreTwoStartsOneDay() {
        val d = diary()
        val a = d.startMigraine(t("05T08:00")); d.end(a.id, t("05T09:00"))
        val b = d.startMigraine(t("05T15:00")); d.end(b.id, t("05T16:00"))
        val r = ReportEngine.build(d.state, ReportPeriod.month(2026, 11, london), t("30T12:00"))
        assertEquals(2, r.migraineAttacksStarted); assertEquals(1, r.migraineDays)
    }

    @Test fun deleteKeepsLinkedEntriesAndUndoRestores() {
        val d = diary()
        val s = d.logSymptom("nausea", t("05T07:00"))
        val m = d.startMigraine(t("05T08:00"))
        d.link(listOf(s.id), m.id, t("05T08:01"))
        d.deleteEpisode(m.id)
        assertEquals(null, d.state.symptoms.single().episodeId)
        assertTrue(d.undo())
        assertEquals(m.id, d.state.symptoms.single().episodeId)
    }

    @Test fun endedEpisodeCanBeReopened() {
        val d = diary()
        val m = d.startMigraine(t("05T08:00")); d.end(m.id, t("05T09:00"))
        d.reopen(m.id)
        assertEquals(EpisodeStatus.ACTIVE, d.episode(m.id).status)
        assertFailsWith<IllegalArgumentException> { d.end(m.id, t("05T07:00")) }
    }

    @Test fun autumnClockChangeDayHas25Hours() {
        // Europe/London leaves BST on 25 October 2026.
        val p = ReportPeriod(kotlinx.datetime.LocalDate(2026, 10, 25), kotlinx.datetime.LocalDate(2026, 10, 25), london)
        assertEquals(25L, (p.endExclusive - p.start).inWholeHours)
        val spring = ReportPeriod(kotlinx.datetime.LocalDate(2026, 3, 29), kotlinx.datetime.LocalDate(2026, 3, 29), london)
        assertEquals(23L, (spring.endExclusive - spring.start).inWholeHours)
    }

    @Test fun emptyMonthKeepsZeroes() {
        val r = ReportEngine.build(DiaryData(), ReportPeriod.month(2026, 2, london), Instant.parse("2026-03-01T00:00:00Z"))
        assertEquals(28, r.calendarDays); assertEquals(0, r.migraineAttacksStarted); assertEquals(28, r.unreviewedDays)
        val csv = CsvExport.parse(CsvExport.write(r))
        assertTrue(csv.any { it[12] == "migraine_attacks_started" && it[13] == "0" })
        assertTrue(csv.all { it.size == 20 })
        assertEquals(listOf("No migraines started this month.", "You recorded head pain on no days."), Narrative.attacks(r, "this month"))
    }

    @Test fun csvQuotingAndFormulaNeutralising() {
        assertEquals("\"a,b\"", CsvExport.quote("a,b"))
        assertEquals("\"say \"\"hi\"\"\"", CsvExport.quote("say \"hi\""))
        assertEquals("\"line1\nline2\"", CsvExport.quote("line1\nline2"))
        assertEquals("'=SUM(A1)", CsvExport.neutralise("=SUM(A1)"))
        assertEquals("' \t+1", CsvExport.neutralise(" \t+1"))
        assertEquals("'\u0001@x", CsvExport.neutralise("\u0001@x"))
        assertEquals("Café ☕", CsvExport.neutralise("Café ☕"))
        assertEquals("-5.5", CsvExport.encode(CsvExport.Num("-5.5")))
        assertEquals("'-5.5", CsvExport.encode(CsvExport.Text("-5.5")))
    }

    @Test fun clearDayConflictLeavesComparisons() {
        val d = diary()
        val m = d.startMigraine(t("05T10:00")); d.end(m.id, t("05T11:00"))
        val review = DayReview(kotlinx.datetime.LocalDate(2026, 11, 5), t("06T00:00"), t("06T07:00"),
            MorningCheckIn(t("05T08:00"), mapOf("neck_stiffness" to Truth.YES)), confirmedNoHeadacheOrMigraine = true)
        val r = ReportEngine.build(d.state.copy(dayReviews = listOf(review)), ReportPeriod.month(2026, 11, london), t("30T12:00"))
        assertEquals(1, r.conflictDays); assertEquals(0, r.confirmedClearDays)
        assertEquals(0, r.comparisons.single().eligible)
        assertEquals(ComparisonStatus.INSUFFICIENT_DATA, r.comparisons.single().status)
    }
}
