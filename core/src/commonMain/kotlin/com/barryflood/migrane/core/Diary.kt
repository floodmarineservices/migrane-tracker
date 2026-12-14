package com.barryflood.migrane.core

import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/**
 * In-memory diary state machine used by both phone apps' view models. Persistence and the sync outbox
 * wrap these operations: each call returns the new state and never edits a timestamp it was not asked to.
 *
 * Rules (brief section 04):
 *  - A symptom stands alone until the person links it. Linking never moves either clock.
 *  - Headache never upgrades itself. Relabelling to migraine keeps the episode ID, the original start
 *    and the links, so it is never counted twice.
 *  - Nothing ends at midnight on its own and nothing assumes elapsed pain from a running timer.
 *  - Deleting an episode keeps its linked symptoms and doses as standalone entries by default.
 */
class Diary(state: DiaryData = DiaryData(), private val newId: () -> String) {

    var state: DiaryData = state
        private set

    private val history = ArrayDeque<DiaryData>()

    /** Undo the last change. Sync turns this into a compensating mutation, so it works after upload too. */
    fun undo(): Boolean {
        val prev = history.removeLastOrNull() ?: return false
        state = prev; return true
    }

    private inline fun change(block: (DiaryData) -> DiaryData) {
        history.addLast(state); if (history.size > 50) history.removeFirst()
        state = block(state)
    }

    fun episode(id: String) = state.episodes.single { it.id == id }
    val openEpisode: Episode? get() = state.episodes.lastOrNull { it.status == EpisodeStatus.ACTIVE }

    fun logSymptom(code: String, at: Instant, recordedAt: Instant = at, customLabel: String? = null): SymptomEvent {
        val s = SymptomEvent(newId(), code, startedAt = at, recordedAt = recordedAt, customLabel = customLabel)
        change { it.copy(symptoms = it.symptoms + s) }
        return s
    }

    fun resolveSymptom(id: String, at: Instant) = change { d ->
        d.copy(symptoms = d.symptoms.map { if (it.id == id) { require(at >= it.startedAt); it.copy(endedAt = at) } else it })
    }

    /** "I have a headache": saves immediately. Never upgraded automatically. */
    fun startHeadache(at: Instant) = start(EpisodeKind.HEADACHE, at)

    /** "Migraine now" with no open episode. */
    fun startMigraine(at: Instant): Episode {
        check(openEpisode == null) { "An episode is open: offer Same episode or New episode" }
        return start(EpisodeKind.MIGRAINE, at)
    }

    fun start(kind: EpisodeKind, at: Instant, painStatus: PainStatus = PainStatus.UNKNOWN): Episode {
        val e = Episode(
            id = newId(), kind = kind, startedAt = at, endedAt = null, status = EpisodeStatus.ACTIVE,
            painIntervals = emptyList(), painStatus = painStatus,
            classificationHistory = listOf(ClassificationChange(at, kind)),
        )
        change { it.copy(episodes = it.episodes + e) }
        return e
    }

    /** "Same episode": relabel an open headache as migraine, asking when the migraine began. */
    fun relabelAsMigraine(episodeId: String, decidedAt: Instant, migraineBegan: Instant) = change { d ->
        d.copy(episodes = d.episodes.map { e ->
            if (e.id != episodeId) e else {
                require(migraineBegan >= e.startedAt) { "Migraine start cannot precede the episode start" }
                e.copy(kind = EpisodeKind.MIGRAINE, classificationHistory = e.classificationHistory +
                    ClassificationChange(decidedAt, EpisodeKind.MIGRAINE, confirmedStart = migraineBegan))
            }
        })
    }

    /** Unlinked symptoms from the 48 hours before an onset: a convenience, not a rule. */
    fun suggestLinks(episodeId: String): List<SymptomEvent> {
        val onset = episode(episodeId).startedAt
        return state.symptoms.filter { it.episodeId == null && it.startedAt <= onset && it.startedAt >= onset - 48.hours }
    }

    fun link(symptomIds: Collection<String>, episodeId: String, at: Instant) = change { d ->
        d.copy(symptoms = d.symptoms.map { if (it.id in symptomIds) it.copy(episodeId = episodeId, linkConfirmedAt = at) else it })
    }

    fun unlink(symptomId: String) = change { d ->
        d.copy(symptoms = d.symptoms.map { if (it.id == symptomId) it.copy(episodeId = null, linkConfirmedAt = null) else it })
    }

    fun recordPain(episodeId: String, interval: Interval) = change { d ->
        d.copy(episodes = d.episodes.map {
            if (it.id == episodeId) it.copy(painIntervals = it.painIntervals + interval, painStatus = PainStatus.PRESENT) else it
        })
    }

    fun recordNoPain(episodeId: String) = change { d ->
        d.copy(episodes = d.episodes.map { if (it.id == episodeId) it.copy(painStatus = PainStatus.EXPLICITLY_ABSENT, painIntervals = emptyList()) else it })
    }

    fun end(episodeId: String, at: Instant) = change { d ->
        d.copy(episodes = d.episodes.map {
            if (it.id == episodeId) { require(at >= it.startedAt) { "End must follow start" }; it.copy(endedAt = at, status = EpisodeStatus.ENDED) } else it
        })
    }

    fun endUnknown(episodeId: String) = change { d ->
        d.copy(episodes = d.episodes.map { if (it.id == episodeId) it.copy(endedAt = null, status = EpisodeStatus.END_UNKNOWN) else it })
    }

    fun reopen(episodeId: String) = change { d ->
        d.copy(episodes = d.episodes.map { if (it.id == episodeId) it.copy(endedAt = null, status = EpisodeStatus.ACTIVE) else it })
    }

    fun logDose(dose: DoseEvent) = change { it.copy(doses = it.doses + dose) }

    fun deleteEpisode(episodeId: String, keepLinkedEntries: Boolean = true) = change { d ->
        d.copy(
            episodes = d.episodes.filter { it.id != episodeId },
            symptoms = if (keepLinkedEntries) d.symptoms.map { if (it.episodeId == episodeId) it.copy(episodeId = null, linkConfirmedAt = null) else it }
            else d.symptoms.filter { it.episodeId != episodeId },
            doses = if (keepLinkedEntries) d.doses.map { if (it.episodeId == episodeId) it.copy(episodeId = null) else it }
            else d.doses.filter { it.episodeId != episodeId },
        )
    }

    /** Possible duplicates for the person to review. Never merged silently. */
    fun possibleDuplicates(): List<Pair<Episode, Episode>> {
        val eps = state.episodes.sortedBy { it.startedAt }
        return eps.flatMapIndexed { i, a ->
            eps.drop(i + 1).filter { b -> b.startedAt < (a.endedAt ?: Instant.DISTANT_FUTURE) }.map { a to it }
        }
    }
}
