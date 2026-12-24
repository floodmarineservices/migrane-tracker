package com.barryflood.migrane.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Instant

class PhoneFacadeTest {
    private fun ms(s: String) = Instant.parse(s).toEpochMilliseconds()

    @Test fun firstAcceptanceTestThroughFacade() {
        var n = 0
        val f = PhoneFacade("Europe/London") { "id${++n}" }
        val s = f.logSymptom("neck_stiffness", ms("2026-11-03T07:10:00Z"))
        val offer = f.migraineNow(ms("2026-11-03T09:45:00Z"))
        assertEquals(listOf(s), offer)
        f.link(offer, ms("2026-11-03T09:46:00Z"))
        f.endOpen(ms("2026-11-03T14:15:00Z"))
        val summary = f.monthSummary(2026, 11, ms("2026-11-30T12:00:00Z"))
        assertEquals("One migraine started this month.", summary.first())
        assertTrue(f.timeline().any { it.linked && it.localText == "2026-11-03 07:10" })
        assertTrue(f.monthCsv(2026, 11, ms("2026-11-30T12:00:00Z")).contains(",migraine,270,min,ended,"))
    }
}
