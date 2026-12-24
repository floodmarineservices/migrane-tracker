package com.barryflood.migranetracker

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import com.barryflood.migrane.core.Diary
import com.barryflood.migrane.core.Episode
import com.barryflood.migrane.core.EpisodeKind
import com.barryflood.migrane.core.Narrative
import com.barryflood.migrane.core.ReportEngine
import com.barryflood.migrane.core.ReportPeriod
import com.barryflood.migrane.core.SymptomEvent
import java.util.UUID
import kotlin.time.Clock
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

/**
 * Phone-side state. Every action saves locally first and shows "Saved on this phone" at once;
 * the sync outbox (milestone 02) uploads later. Nothing waits for the network, weather or the watch.
 */
class DiaryViewModel : ViewModel() {
    private val diary = Diary { UUID.randomUUID().toString() }
    private val zone = TimeZone.currentSystemDefault()

    var openEpisode by mutableStateOf<Episode?>(null); private set
    var linkOffer by mutableStateOf<List<SymptomEvent>>(emptyList()); private set
    var lastSaved by mutableStateOf<String?>(null); private set
    var revision by mutableStateOf(0); private set

    val favourites = listOf(
        "neck_stiffness" to "Stiff neck", "fatigue" to "Fatigue", "yawning" to "Yawning",
        "light_sensitivity" to "Light sensitivity", "sound_sensitivity" to "Sound sensitivity",
        "visual_disturbance" to "Visual changes", "nausea" to "Nausea", "dizziness" to "Dizziness",
    )

    private fun saved(what: String) { lastSaved = what; revision++; openEpisode = diary.openEpisode }

    fun logSymptom(code: String, label: String) { diary.logSymptom(code, Clock.System.now()); saved("$label saved") }

    fun headache() { diary.startHeadache(Clock.System.now()); saved("Headache started") }

    fun migraineNow() {
        val open = diary.openEpisode
        if (open != null && open.kind == EpisodeKind.HEADACHE) {
            // Same episode by default: keeps its ID, original start and links.
            val now = Clock.System.now()
            diary.relabelAsMigraine(open.id, now, migraineBegan = now)
            saved("Changed to migraine"); return
        }
        if (open != null) return
        val e = diary.startMigraine(Clock.System.now())
        saved("Migraine started")
        linkOffer = diary.suggestLinks(e.id)
    }

    fun linkAll() { openEpisode?.let { diary.link(linkOffer.map { it.id }, it.id, Clock.System.now()) }; linkOffer = emptyList(); saved("Symptoms linked") }
    fun leaveSeparate() { linkOffer = emptyList() }
    fun end() { openEpisode?.let { diary.end(it.id, Clock.System.now()) }; saved("Ended") }
    fun undo() { if (diary.undo()) saved("Undone") }

    fun timeline(): List<String> {
        val items = diary.state.symptoms.map { it.startedAt to "Symptom: ${it.code.replace('_', ' ')}${if (it.episodeId != null) " (linked)" else ""}" } +
            diary.state.episodes.map { it.startedAt to "${it.kind.name.lowercase().replaceFirstChar(Char::uppercase)} ${it.status.name.lowercase()}" }
        return items.sortedByDescending { it.first }.map { (t, s) ->
            val l = t.toLocalDateTime(zone); "${l.date} ${l.time.toString().take(5)}  $s"
        }
    }

    fun monthSummary(): List<String> {
        val now = Clock.System.now()
        val d = now.toLocalDateTime(zone).date
        val r = ReportEngine.build(diary.state, ReportPeriod.month(d.year, d.month.ordinal + 1, zone), now)
        return Narrative.attacks(r, "this month") + Narrative.medicines(r) + r.comparisons.flatMap { Narrative.comparison(it) }
    }
}
