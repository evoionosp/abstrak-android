package org.evoionosp.abstrak.domain.stats.model

import java.time.LocalDate

/** How much the account has listened, as its server counts it, and the books it finished. */
data class ListeningHistory(
    val itemsFinished: Int,
    val daysListened: Int,
    val totalSeconds: Long,
    /** The days listened to, those the stats show and no older ones. */
    val secondsByDay: Map<LocalDate, Long>,
    /** When the server said so, on the device's clock. */
    val readAtMillis: Long,
)
