package org.evoionosp.abstrak.data.session
import android.content.SharedPreferences
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.domain.audiobook.model.LastBook
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.repository.LastBookStore
import timber.log.Timber

/**
 * The last book, kept in the session's file ([SessionPreferences]): app-private and out of backups, like the rest of
 * the account's data. Its writes are best effort, a failure leaving a warning, except [clear], which a logout reports.
 */
class LastBookDataStore(
    private val preferences: SharedPreferences,
    private val ioDispatcher: CoroutineDispatcher,
) : LastBookStore {
    private object Keys {
        const val ACCOUNT = "last_book_account"
        const val LIBRARY = "last_book_library_id"
        const val BOOK = "last_book_id"
        const val POSITION = "last_book_position"
        const val DURATION = "last_book_duration"
        const val FINISHED = "last_book_finished"
        const val UPDATED_AT = "last_book_updated_at"
    }

    private val keys =
        listOf(Keys.ACCOUNT, Keys.LIBRARY, Keys.BOOK, Keys.POSITION, Keys.DURATION, Keys.FINISHED, Keys.UPDATED_AT)

    /** Each change reads and writes as one step, so forgetting a book can't remove a newer one. */
    private val lock = Mutex()

    override suspend fun get(): LastBook? = withContext(ioDispatcher) { read() }

    override suspend fun put(lastBook: LastBook) {
        change("Saving the last book") { write(lastBook) }
    }

    override suspend fun recordPlace(
        audiobookId: String,
        place: PlaybackProgress,
    ) {
        change("Saving the last book's place") { current ->
            if (current?.audiobookId == audiobookId) write(current.copy(place = place))
        }
    }

    override suspend fun forget(audiobookId: String) {
        change("Forgetting the last book") { current -> if (current?.audiobookId == audiobookId) erase() }
    }

    override suspend fun clear() {
        lock.withLock {
            withContext(ioDispatcher) {
                val erased = preferences.edit().apply { erase() }.commit()
                if (!erased) throw IOException("The last book couldn't be forgotten")
            }
        }
    }

    private suspend fun change(
        what: String,
        edit: SharedPreferences.Editor.(LastBook?) -> Unit,
    ) {
        lock.withLock {
            withContext(ioDispatcher) {
                try {
                    val editor = preferences.edit()
                    editor.edit(read())
                    if (!editor.commit()) Timber.w("%s failed: it couldn't be written", what)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.w(e, "%s failed", what)
                }
            }
        }
    }

    private fun read(): LastBook? {
        val accountKey = preferences.getString(Keys.ACCOUNT, null) ?: return null
        val libraryId = preferences.getString(Keys.LIBRARY, null) ?: return null
        val audiobookId = preferences.getString(Keys.BOOK, null) ?: return null
        if (!preferences.contains(Keys.POSITION)) return null
        val duration = if (preferences.contains(Keys.DURATION)) preferences.getDouble(Keys.DURATION) else null
        return LastBook(
            accountKey = accountKey,
            libraryId = libraryId,
            audiobookId = audiobookId,
            place =
                PlaybackProgress(
                    currentTimeSeconds = preferences.getDouble(Keys.POSITION),
                    durationSeconds = duration,
                    isFinished = preferences.getBoolean(Keys.FINISHED, false),
                    lastUpdateMillis = preferences.getLong(Keys.UPDATED_AT, 0L),
                ),
        )
    }

    private fun SharedPreferences.Editor.write(lastBook: LastBook) {
        putString(Keys.ACCOUNT, lastBook.accountKey)
        putString(Keys.LIBRARY, lastBook.libraryId)
        putString(Keys.BOOK, lastBook.audiobookId)
        putLong(Keys.POSITION, lastBook.place.currentTimeSeconds.toRawBits())
        lastBook.place.durationSeconds?.let { putLong(Keys.DURATION, it.toRawBits()) } ?: remove(Keys.DURATION)
        putBoolean(Keys.FINISHED, lastBook.place.isFinished)
        putLong(Keys.UPDATED_AT, lastBook.place.lastUpdateMillis)
    }

    private fun SharedPreferences.Editor.erase() {
        keys.forEach(::remove)
    }

    /** Doubles are kept as their bits, as SharedPreferences has no double. */
    private fun SharedPreferences.getDouble(key: String): Double = Double.fromBits(getLong(key, 0L))
}
