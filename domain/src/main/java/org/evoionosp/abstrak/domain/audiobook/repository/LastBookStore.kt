package org.evoionosp.abstrak.domain.audiobook.repository
import org.evoionosp.abstrak.domain.audiobook.model.LastBook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress

/** The last book, kept between runs of the app with the account's other data, out of backups. */
interface LastBookStore {
    suspend fun get(): LastBook?

    suspend fun put(lastBook: LastBook)

    /** Records where [audiobookId] is now, only while it's the last book. */
    suspend fun recordPlace(
        audiobookId: String,
        place: PlaybackProgress,
    )

    /** Forgets the last book only while it's still [audiobookId]. */
    suspend fun forget(audiobookId: String)

    /** Forgets it whatever it is; throws when that fails, so an account cleanup can say so. */
    suspend fun clear()
}
