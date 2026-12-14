package com.barryflood.migrane.core

import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Instant
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.atTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime

/** Inclusive local dates, converted to a half-open UTC interval through an IANA zone. */
data class ReportPeriod(val firstDate: LocalDate, val lastDate: LocalDate, val zone: TimeZone) {
    init { require(lastDate >= firstDate) { "Period must end on or after its first date" } }

    val start: Instant get() = firstDate.atStartOfDayIn(zone)
    val endExclusive: Instant get() = lastDate.plus(DatePeriod(days = 1)).atStartOfDayIn(zone)
    val calendarDays: Int get() = firstDate.daysUntil(lastDate) + 1
    val dates: List<LocalDate> get() = (0 until calendarDays).map { firstDate.plus(DatePeriod(days = it)) }

    operator fun contains(t: Instant) = t >= start && t < endExclusive
    operator fun contains(d: LocalDate) = d in firstDate..lastDate

    companion object {
        fun month(year: Int, month: Int, zone: TimeZone): ReportPeriod {
            val first = LocalDate(year, month, 1)
            val next = first.plus(DatePeriod(months = 1))
            return ReportPeriod(first, next.plus(DatePeriod(days = -1)), zone)
        }
    }
}

/** A factor answered at a fixed daily checkpoint, compared against migraine onsets in the following window. */
data class ComparisonSpec(
    val factor: String,
    val checkpoint: LocalTime = LocalTime(8, 0),
    val horizonHours: Int = 12,
    val minEligible: Int = 20,
    val minPerGroup: Int = 5,
    val minOnsets: Int = 3,
)

enum class ComparisonStatus { DESCRIPTIVE_ONLY, INSUFFICIENT_DATA }

data class Rate(val onsets: Int, val eligible: Int) {
    /** Percentage rounded half-up to one decimal place, or null with no eligible windows. */
    val percent1dp: Double? get() = if (eligible == 0) null else round1(onsets * 100.0 / eligible)
}

data class Comparison(
    val spec: ComparisonSpec,
    val with: Rate,
    val without: Rate,
    val excludedWindows: Int,
    val status: ComparisonStatus,
) {
    val eligible get() = with.eligible + without.eligible
    /** Difference of the unrounded rates, rounded once. */
    val differencePp1dp: Double?
        get() = if (with.eligible == 0 || without.eligible == 0) null
        else round1(with.onsets * 100.0 / with.eligible - without.onsets * 100.0 / without.eligible)
}

data class PressureChange(
    val areaToken: String,
    val provider: String,
    val at: Instant,
    val hours: Int,
    val changeHpa: Double,
    val availableAt: Instant,
)

data class FollowUpCounts(val better: Int, val same: Int, val worse: Int, val unsure: Int, val missing: Int) {
    val recorded get() = better + same + worse + unsure
}

data class DaySummary(
    val date: LocalDate,
    val reviewed: Boolean,
    val confirmedClear: Boolean,
    val conflict: Boolean,
    val migraine: Boolean,
    val headache: Boolean,
    val unsure: Boolean,
    val headPain: Boolean,
    val symptom: Boolean,
    val medicine: Boolean,
)

/** One immutable snapshot. The screen, PDF and CSV all render this object and nothing else. */
data class ReportSnapshot(
    val period: ReportPeriod,
    val generatedAt: Instant,
    val days: List<DaySummary>,
    val calendarDays: Int,
    val reviewedDays: Int,
    val unreviewedDays: Int,
    val confirmedClearDays: Int,
    val conflictDays: Int,
    val symptomOnlyDays: Int,
    val migraineAttacksStarted: Int,
    val migraineDays: Int,
    val migraineDaysWithPain: Int,
    val migraineEpisodesWithoutPain: Int,
    val migrainesPastMidnight: Int,
    val ongoingMigraines: Int,
    val carryInMigraines: Int,
    val separateHeadacheEpisodes: Int,
    val unsureEpisodes: Int,
    val headacheOnlyDays: Int,
    val anyHeadPainDays: Int,
    val anyHeadacheOrMigraineDays: Int,
    val completedMigraines: Int,
    val completedMigraineMinutes: Long,
    val medianCompletedMigraineMinutes: Double?,
    val peakPain: Int?,
    val acuteDoses: Int,
    val acuteUseDays: Int,
    val preventiveTakenDays: Int,
    val preventiveSkippedDays: Int,
    val acuteFollowUps: FollowUpCounts,
    /** Episode id -> minutes from the first linked symptom to the (migraine) onset. */
    val leadTimesMinutes: Map<String, Long>,
    val comparisons: List<Comparison>,
    val pressureChanges: List<PressureChange>,
    val includesUnsynced: Boolean,
    val episodes: List<Episode>,
    val symptoms: List<SymptomEvent>,
    val doses: List<DoseEvent>,
)

object ReportEngine {

    fun build(
        data: DiaryData,
        period: ReportPeriod,
        generatedAt: Instant,
        comparisons: List<ComparisonSpec> = listOf(ComparisonSpec("neck_stiffness")),
        includesUnsynced: Boolean = false,
    ): ReportSnapshot {
        val zone = period.zone
        fun localDate(t: Instant) = t.toLocalDateTime(zone).date

        /** Local dates touched by [start, end). An open interval runs to the snapshot time. */
        fun datesTouched(start: Instant, end: Instant?): Set<LocalDate> {
            val e = (end ?: generatedAt).coerceAtMost(period.endExclusive)
            val s = start.coerceAtLeast(period.start)
            if (e < s) return emptySet()
            val last = if (e > s) localDate(e - 1.nanoseconds) else localDate(s)
            var d = localDate(s)
            val out = mutableSetOf<LocalDate>()
            while (d <= last) { if (d in period) out += d; d = d.plus(DatePeriod(days = 1)) }
            return out
        }

        fun episodeDates(e: Episode): Set<LocalDate> = when (e.status) {
            // An unknown end counts only the confirmed start date.
            EpisodeStatus.END_UNKNOWN -> datesTouched(e.startedAt, e.startedAt)
            else -> datesTouched(e.startedAt, e.endedAt)
        }

        fun painDates(e: Episode): Set<LocalDate> =
            if (e.painStatus != PainStatus.PRESENT) emptySet()
            else e.painIntervals.flatMap { datesTouched(it.start, it.end) }.toSet()

        val migraines = data.episodes.filter { it.kind == EpisodeKind.MIGRAINE }
        val headaches = data.episodes.filter { it.kind == EpisodeKind.HEADACHE }
        val unsure = data.episodes.filter { it.kind == EpisodeKind.UNSURE }

        val migrainesStarted = migraines.filter { it.migraineStart!! in period }
        val migraineDays = migraines.flatMap(::episodeDates).toSet()
        val headacheDays = headaches.flatMap(::episodeDates).toSet()
        val unsureDays = unsure.flatMap(::episodeDates).toSet()
        val migrainePainDays = migraines.flatMap(::painDates).toSet()
        val painDays = data.episodes.flatMap(::painDates).toSet()
        val episodeDays = migraineDays + headacheDays + unsureDays

        val completed = migrainesStarted.filter { it.status == EpisodeStatus.ENDED && it.endedAt != null }
        val durations = completed.mapNotNull { it.durationMinutes }.sorted()

        val reviews = data.dayReviews.filter { it.date in period }.associateBy { it.date }
        val conflictDates = reviews.values
            .filter { it.confirmedNoHeadacheOrMigraine && it.date in episodeDays }
            .map { it.date }.toSet()
        val clearDates = reviews.values
            .filter { it.confirmedNoHeadacheOrMigraine && it.date !in conflictDates }
            .map { it.date }.toSet()

        val symptomDates = data.symptoms.map { localDate(it.startedAt) }.filter { it in period }.toSet()
        val doseDates = data.doses.filter { it.status == DoseStatus.TAKEN }.map { localDate(it.diaryTime) }
            .filter { it in period }.toSet()

        val acute = data.doses.filter { it.purpose == MedicinePurpose.ACUTE && it.status == DoseStatus.TAKEN && it.diaryTime in period }
        val preventive = data.doses.filter { it.purpose == MedicinePurpose.PREVENTIVE && it.diaryTime in period }

        val followUps = FollowUpCounts(
            better = acute.count { it.followUp?.outcome == FollowUpOutcome.BETTER },
            same = acute.count { it.followUp?.outcome == FollowUpOutcome.SAME },
            worse = acute.count { it.followUp?.outcome == FollowUpOutcome.WORSE },
            unsure = acute.count { it.followUp?.outcome == FollowUpOutcome.UNSURE },
            missing = acute.count { it.followUp == null },
        )

        val leadTimes = data.episodes.filter { it.startedAt in period }.mapNotNull { ep ->
            val first = data.symptoms.filter { it.episodeId == ep.id }.minOfOrNull { it.startedAt } ?: return@mapNotNull null
            val onset = ep.migraineStart ?: ep.startedAt
            if (first > onset) null else ep.id to (onset - first).inWholeMinutes
        }.toMap()

        val days = period.dates.map { d ->
            DaySummary(
                date = d,
                reviewed = d in reviews,
                confirmedClear = d in clearDates,
                conflict = d in conflictDates,
                migraine = d in migraineDays,
                headache = d in headacheDays,
                unsure = d in unsureDays,
                headPain = d in painDays,
                symptom = d in symptomDates,
                medicine = d in doseDates,
            )
        }

        return ReportSnapshot(
            period = period,
            generatedAt = generatedAt,
            days = days,
            calendarDays = period.calendarDays,
            reviewedDays = reviews.size,
            unreviewedDays = period.calendarDays - reviews.size,
            confirmedClearDays = clearDates.size,
            conflictDays = conflictDates.size,
            symptomOnlyDays = days.count { it.symptom && !it.migraine && !it.headache && !it.unsure },
            migraineAttacksStarted = migrainesStarted.size,
            migraineDays = migraineDays.size,
            migraineDaysWithPain = migrainePainDays.size,
            migraineEpisodesWithoutPain = migrainesStarted.count { it.painStatus == PainStatus.EXPLICITLY_ABSENT },
            migrainesPastMidnight = migrainesStarted.count { e ->
                e.endedAt != null && localDate(e.endedAt - 1.nanoseconds) != localDate(e.startedAt)
            },
            ongoingMigraines = migraines.count { it.status == EpisodeStatus.ACTIVE && it.startedAt < period.endExclusive },
            carryInMigraines = migraines.count { it.startedAt < period.start && it.migraineStart!! < period.start && episodeDates(it).isNotEmpty() },
            separateHeadacheEpisodes = headaches.count { it.startedAt in period },
            unsureEpisodes = unsure.count { it.startedAt in period },
            headacheOnlyDays = (headacheDays - migraineDays).size,
            anyHeadPainDays = painDays.size,
            anyHeadacheOrMigraineDays = (migraineDays + headacheDays).size,
            completedMigraines = completed.size,
            completedMigraineMinutes = durations.sum(),
            medianCompletedMigraineMinutes = median(durations),
            peakPain = migrainesStarted.mapNotNull { it.peakPain }.maxOrNull(),
            acuteDoses = acute.size,
            acuteUseDays = acute.map { localDate(it.diaryTime) }.toSet().size,
            preventiveTakenDays = preventive.filter { it.status == DoseStatus.TAKEN }.map { localDate(it.diaryTime) }.toSet().size,
            preventiveSkippedDays = preventive.filter { it.status == DoseStatus.SKIPPED }.map { localDate(it.diaryTime) }.toSet().size,
            acuteFollowUps = followUps,
            leadTimesMinutes = leadTimes,
            comparisons = comparisons.map { compare(it, data, period, reviews, conflictDates) },
            pressureChanges = pressureChanges(data.weather, period, listOf(3, 6, 12, 24)),
            includesUnsynced = includesUnsynced,
            episodes = data.episodes.filter { episodeDates(it).isNotEmpty() || it.startedAt in period }.sortedBy { it.startedAt },
            symptoms = data.symptoms.filter { it.startedAt in period }.sortedBy { it.startedAt },
            doses = data.doses.filter { it.diaryTime in period }.sortedBy { it.diaryTime },
        )
    }

    /**
     * Fixed-checkpoint comparison. A window is eligible only with an explicit yes/no answer by the
     * checkpoint, no active or uncertain attack at the checkpoint, a follow-up review covering the whole
     * horizon and no unresolved clear-day conflict. A new migraine onset in [checkpoint, checkpoint + horizon) counts once.
     */
    fun compare(
        spec: ComparisonSpec,
        data: DiaryData,
        period: ReportPeriod,
        reviews: Map<LocalDate, DayReview>,
        conflictDates: Set<LocalDate>,
    ): Comparison {
        val zone = period.zone
        var withOn = 0; var withN = 0; var withoutOn = 0; var withoutN = 0; var excluded = 0
        for (date in period.dates) {
            val review = reviews[date] ?: continue
            val checkIn = review.morningCheckIn ?: continue
            val cp = date.atTime(spec.checkpoint).toInstant(zone)
            val horizonEnd = cp + spec.horizonHours.hours
            val answer = checkIn.answers[spec.factor] ?: Truth.UNKNOWN
            val activeAtCheckpoint = data.episodes.any {
                (it.kind == EpisodeKind.MIGRAINE || it.kind == EpisodeKind.UNSURE) &&
                    (it.migraineStart ?: it.startedAt) <= cp && (it.endedAt == null || it.endedAt > cp)
            }
            val eligible = answer != Truth.UNKNOWN &&
                checkIn.asOf <= cp &&
                !activeAtCheckpoint &&
                review.completeThrough >= horizonEnd &&
                date !in conflictDates
            if (!eligible) { excluded++; continue }
            val onset = data.episodes.any { e -> e.migraineStart?.let { it >= cp && it < horizonEnd } == true }
            if (answer == Truth.YES) { withN++; if (onset) withOn++ } else { withoutN++; if (onset) withoutOn++ }
        }
        val with = Rate(withOn, withN)
        val without = Rate(withoutOn, withoutN)
        val enough = with.eligible + without.eligible >= spec.minEligible &&
            with.eligible >= spec.minPerGroup && without.eligible >= spec.minPerGroup &&
            withOn + withoutOn >= spec.minOnsets
        return Comparison(spec, with, without, excluded, if (enough) ComparisonStatus.DESCRIPTIVE_ONLY else ComparisonStatus.INSUFFICIENT_DATA)
    }

    /** P(t) - P(t-k) inside one series. A missing endpoint means no value, never an interpolation. */
    fun pressureChanges(series: List<WeatherSeries>, period: ReportPeriod, hours: List<Int>): List<PressureChange> =
        series.flatMap { s ->
            val byTime = s.samples.associateBy { it.validAt }
            s.samples.filter { it.validAt in period }.flatMap { p ->
                hours.mapNotNull { k ->
                    val earlier = byTime[p.validAt - k.hours] ?: return@mapNotNull null
                    PressureChange(s.areaToken, s.provider, p.validAt, k, round1(p.pressureMslHpa - earlier.pressureMslHpa), s.availableAt)
                }
            }
        }

    /** Whether a value existed at scoring time. Late data never enter an earlier score. */
    fun usableAt(change: PressureChange, scoringTime: Instant) = change.availableAt <= scoringTime

    private fun median(sorted: List<Long>): Double? = when {
        sorted.isEmpty() -> null
        sorted.size % 2 == 1 -> sorted[sorted.size / 2].toDouble()
        else -> (sorted[sorted.size / 2 - 1] + sorted[sorted.size / 2]) / 2.0
    }
}

internal fun round1(x: Double): Double {
    val scaled = x * 10
    val r = if (scaled >= 0) kotlin.math.floor(scaled + 0.5 + 1e-9) else -kotlin.math.floor(-scaled + 0.5 + 1e-9)
    return r / 10
}
