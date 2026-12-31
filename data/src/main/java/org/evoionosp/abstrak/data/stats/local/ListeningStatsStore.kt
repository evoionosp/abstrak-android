package org.evoionosp.abstrak.data.stats.local
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.time.LocalDate
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.evoionosp.abstrak.data.diagnostics.causeClasses
import timber.log.Timber

/** The account's listening, so out of backups, as its session isn't restored. */
private val Context.listeningStatsDataStore by preferencesDataStore(
    name = "listening_stats",
    corruptionHandler =
        ReplaceFileCorruptionHandler { corruption ->
            Timber.w("The listening stats file can't be read (%s): it starts over", corruption.causeClasses())
            emptyPreferences()
        },
)

/** The server's answer about the account's listening, as the device keeps it. */
data class StoredListening(
    val daysListened: Int,
    val totalSeconds: Long,
    val secondsByDay: Map<LocalDate, Long>,
    val readAtMillis: Long,
) {
    /** With [more] listening, by day. */
    fun plus(more: Map<LocalDate, Long>): StoredListening =
        copy(
            daysListened = daysListened + more.count { (day, seconds) -> seconds > 0 && day !in secondsByDay },
            totalSeconds = totalSeconds + more.values.sum(),
            secondsByDay = secondsByDay + more.mapValues { (day, seconds) -> (secondsByDay[day] ?: 0L) + seconds },
        )
}

@Singleton
class ListeningStatsStore internal constructor(
    private val dataStore: DataStore<Preferences>,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(context.listeningStatsDataStore)

    private object Keys {
        val daysListened = intPreferencesKey("days_listened")
        val totalSeconds = longPreferencesKey("total_seconds")

        /** One entry a day, its epoch day and its seconds: `20816:5040,20817:2100`. */
        val secondsByDay = stringPreferencesKey("seconds_by_day")
        val readAtMillis = longPreferencesKey("read_at_millis")
        val deviceId = stringPreferencesKey("device_id")
    }

    /** Null until the server has answered once. */
    val listening: Flow<StoredListening?> =
        dataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    Timber.w(exception, "Reading the listening stats on the device failed")
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }.map(::toStoredListening)

    suspend fun put(listening: StoredListening) {
        dataStore.edit { preferences ->
            preferences[Keys.daysListened] = listening.daysListened
            preferences[Keys.totalSeconds] = listening.totalSeconds
            preferences[Keys.secondsByDay] =
                listening.secondsByDay.entries.joinToString(",") { (date, seconds) -> "${date.toEpochDay()}:$seconds" }
            preferences[Keys.readAtMillis] = listening.readAtMillis
        }
    }

    /** Counts [secondsByDay], which the server has now, in its last answer, if there is one. */
    suspend fun add(secondsByDay: Map<LocalDate, Long>) {
        listening.first()?.let { put(it.plus(secondsByDay)) }
    }

    /** What the server knows this device by; a new one after a sign-out. */
    suspend fun deviceId(): String =
        dataStore
            .edit { preferences ->
                if (preferences[Keys.deviceId] == null) preferences[Keys.deviceId] = UUID.randomUUID().toString()
            }[Keys.deviceId]
            .orEmpty()

    /** Forgets it; throws when that fails, so an account cleanup can say so. */
    suspend fun clear() {
        dataStore.edit { it.clear() }
    }

    private fun toStoredListening(preferences: Preferences): StoredListening? =
        preferences[Keys.readAtMillis]?.let { readAtMillis ->
            StoredListening(
                daysListened = preferences[Keys.daysListened] ?: 0,
                totalSeconds = preferences[Keys.totalSeconds] ?: 0L,
                secondsByDay =
                    preferences[Keys.secondsByDay]
                        .orEmpty()
                        .split(',')
                        .filter { it.isNotEmpty() }
                        .associate {
                            LocalDate.ofEpochDay(it.substringBefore(':').toLong()) to
                                it.substringAfter(':').toLong()
                        },
                readAtMillis = readAtMillis,
            )
        }
}
