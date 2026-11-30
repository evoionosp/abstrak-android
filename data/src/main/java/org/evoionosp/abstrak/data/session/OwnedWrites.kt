package org.evoionosp.abstrak.data.session

import androidx.room.withTransaction
import org.evoionosp.abstrak.data.library.local.db.AbstrakDatabase
import org.evoionosp.abstrak.domain.session.SessionOwnership

/**
 * Runs [block] in a transaction if a request made with [accessToken] still speaks for the signed-in account;
 * otherwise returns null. It checks inside the transaction, so no write lands after a sign-out's wipe.
 */
internal suspend fun <R> AbstrakDatabase.withTransactionIfOwned(
    ownership: SessionOwnership,
    accessToken: String,
    block: suspend () -> R,
): R? = withTransaction { if (ownership.isCurrent(accessToken)) block() else null }
