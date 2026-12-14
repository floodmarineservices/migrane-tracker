package com.barryflood.migrane.core

import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/**
 * Access rules, mirrored by the API (services/api/app/Domain/AccessPolicy.php).
 * The server is authoritative; the phone and watch apply the same rules to a signed offline snapshot.
 */
object AccessPolicy {

    /** 60 consecutive periods of 24 hours from the first successful save. Not active days. */
    val FREE_WINDOW = (60 * 24).hours

    enum class StoreState {
        NONE, PENDING, ACTIVE, CANCELLED_PAID_THROUGH, GRACE, HOLD, PAUSED, EXPIRED, REFUNDED, REVOKED;

        /** States that a verified store record says are paid for right now. A pending payment unlocks nothing. */
        val paid get() = this == ACTIVE || this == CANCELLED_PAID_THROUGH || this == GRACE
    }

    enum class GrantScope { LOG, DOWNLOAD }

    data class Inputs(
        val now: Instant,
        /** Earliest valid save of a diary entry. Null if the account has never saved one. */
        val firstSaveAt: Instant?,
        val storeState: StoreState,
        /** Scopes of complimentary grants valid at [now]. */
        val grantScopes: Set<GrantScope>,
        val isAdmin: Boolean = false,
    )

    data class Decision(
        val newLog: Boolean,
        val downloadPdf: Boolean,
        val downloadCsv: Boolean,
        val readExisting: Boolean = true,
        val closeActive: Boolean = true,
        val personalDataRequest: Boolean = true,
        val admin: Boolean,
        val freeUntilExclusive: Instant?,
        val source: String,
    )

    fun freeUntil(firstSaveAt: Instant?): Instant? = firstSaveAt?.plus(FREE_WINDOW)

    fun decide(i: Inputs): Decision {
        val freeUntil = freeUntil(i.firstSaveAt)
        // Registration alone does not start the clock, so an account without a save is still inside its window.
        val inFreeWindow = freeUntil == null || i.now < freeUntil
        val paid = i.storeState.paid
        val logGrant = GrantScope.LOG in i.grantScopes
        val downloadGrant = GrantScope.DOWNLOAD in i.grantScopes
        val newLog = inFreeWindow || paid || logGrant
        val download = paid || downloadGrant
        val source = when {
            paid -> "subscription"
            logGrant || downloadGrant -> "complimentary"
            inFreeWindow -> "free_window"
            else -> "none"
        }
        return Decision(
            newLog = newLog,
            downloadPdf = download,
            downloadCsv = download,
            admin = i.isAdmin,
            freeUntilExclusive = freeUntil,
            source = source,
        )
    }
}
