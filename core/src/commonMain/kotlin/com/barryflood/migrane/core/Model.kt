package com.barryflood.migrane.core

import kotlin.time.Instant
import kotlinx.datetime.LocalDate

/**
 * Domain model shared by the iPhone, Apple Watch, Android and Wear OS clients.
 *
 * Every diary record stands on its own. A symptom, exposure or dose may point at an
 * episode through a nullable [episodeId], but it never needs one.
 */

enum class EpisodeKind { HEADACHE, MIGRAINE, UNSURE }

enum class EpisodeStatus { ACTIVE, ENDED, END_UNKNOWN }

/** Unknown and a recorded "no pain" must stay different. */
enum class PainStatus { PRESENT, EXPLICITLY_ABSENT, UNKNOWN }

/** Three-valued truth for check-in answers. Silence is never "no". */
enum class Truth { YES, NO, UNKNOWN }

data class Interval(val start: Instant, val end: Instant) {
    init { require(end >= start) { "Interval end must not precede its start" } }
}

data class ClassificationChange(
    val at: Instant,
    val kind: EpisodeKind,
    /** When a headache is relabelled as migraine, the user says when the migraine began. */
    val confirmedStart: Instant? = null,
)

data class Episode(
    val id: String,
    val kind: EpisodeKind,
    /** Original start. Kept even when the episode is relabelled. */
    val startedAt: Instant,
    val endedAt: Instant?,
    val status: EpisodeStatus,
    val painIntervals: List<Interval>,
    val painStatus: PainStatus,
    val peakPain: Int? = null,
    val classificationHistory: List<ClassificationChange> = emptyList(),
) {
    /** The onset used for migraine counts: the confirmed migraine start, falling back to the original start. */
    val migraineStart: Instant?
        get() = if (kind != EpisodeKind.MIGRAINE) null
        else classificationHistory.lastOrNull { it.kind == EpisodeKind.MIGRAINE }?.confirmedStart ?: startedAt

    val durationMinutes: Long?
        get() = endedAt?.let { (it - startedAt).inWholeMinutes }
}

data class SymptomEvent(
    val id: String,
    val code: String,
    val startedAt: Instant,
    val recordedAt: Instant,
    val endedAt: Instant? = null,
    val episodeId: String? = null,
    val linkConfirmedAt: Instant? = null,
    val severity: Int? = null,
    val customLabel: String? = null,
)

enum class MedicinePurpose { ACUTE, PREVENTIVE, OTHER, UNKNOWN }
enum class DoseStatus { TAKEN, SKIPPED, UNKNOWN }
enum class FollowUpOutcome { BETTER, SAME, WORSE, UNSURE }

data class FollowUp(val at: Instant, val outcome: FollowUpOutcome, val painScore: Int? = null)

data class DoseEvent(
    val id: String,
    val medicineName: String,
    val purpose: MedicinePurpose,
    val status: DoseStatus,
    /** Actual time taken. Null for a skipped dose. */
    val takenAt: Instant?,
    val recordedAt: Instant,
    /** Decimal string. Null means "amount unknown". */
    val amount: String?,
    val unit: String?,
    val episodeId: String? = null,
    val followUp: FollowUp? = null,
) {
    /** Time that places the record on a local date. */
    val diaryTime: Instant get() = takenAt ?: recordedAt
}

data class MorningCheckIn(
    val asOf: Instant,
    /** Factor code -> explicit answer. */
    val answers: Map<String, Truth>,
)

data class DayReview(
    val date: LocalDate,
    /** The review covers the whole local day up to this instant. */
    val completeThrough: Instant,
    val reviewedAt: Instant,
    val morningCheckIn: MorningCheckIn?,
    val confirmedNoHeadacheOrMigraine: Boolean,
)

data class PressureSample(
    val validAt: Instant,
    val pressureMslHpa: Double,
)

data class WeatherSeries(
    val provider: String,
    val areaToken: String,
    val samples: List<PressureSample>,
    /** When the values first reached the device or service. Later data never enters an earlier score. */
    val availableAt: Instant,
)

/** Everything a report is computed from. Built once, rendered to screen, PDF and CSV. */
data class DiaryData(
    val episodes: List<Episode> = emptyList(),
    val symptoms: List<SymptomEvent> = emptyList(),
    val doses: List<DoseEvent> = emptyList(),
    val dayReviews: List<DayReview> = emptyList(),
    val weather: List<WeatherSeries> = emptyList(),
)
