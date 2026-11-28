package org.evoionosp.abstrak.data.session

import androidx.room.withTransaction
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.domain.session.SessionOwnership

/**
 * Runs [block] in a transaction if a request made with [accessToken] still speaks for the
 * signed-in account; otherwise writes nothing and returns null. It checks inside the
 * transaction: signing out clears the session before it empties the database, so a write that
 * starts after the wipe finds the session gone, and the wipe waits for one already writing.
 */
internal suspend fun <R> AbstrakDatabase.withTransactionIfOwned(
    ownership: SessionOwnership,
    accessToken: String,
    block: suspend () -> R,
): R? = withTransaction { if (ownership.isCurrent(accessToken)) block() else null }
