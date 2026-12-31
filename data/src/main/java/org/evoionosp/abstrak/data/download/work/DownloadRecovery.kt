package org.evoionosp.abstrak.data.download.work

import javax.inject.Inject
import javax.inject.Named
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.data.download.local.dao.TrackDownloadDao
import org.evoionosp.abstrak.data.download.local.entity.TrackDownloadEntity
import org.evoionosp.abstrak.data.download.local.entity.isActive
import org.evoionosp.abstrak.domain.server.localnetwork.LocalNetworkAccess
import org.evoionosp.abstrak.domain.session.AccountDataLock
import org.evoionosp.abstrak.domain.session.SessionStore

/**
 * Puts queued downloads back to work, each on its own network setting, while the account they were queued for owns
 * the data on the device. Tracks that unfinished work covers already aren't scheduled again.
 */
@Singleton
class DownloadRecovery
    @Inject
    constructor(
        private val trackDownloadDao: TrackDownloadDao,
        private val scheduler: DownloadWorkScheduler,
        private val sessionStore: SessionStore,
        private val accountDataLock: AccountDataLock,
        @Named("io") private val ioDispatcher: CoroutineDispatcher,
    ) {
        suspend fun resumeAll() {
            withContext(ioDispatcher) {
                val owner = sessionStore.dataOwner() ?: return@withContext
                trackDownloadDao.getAll().filter { it.isActive }.groupBy { it.audiobookId }.forEach { (book, tracks) ->
                    schedule(owner, book, tracks)
                }
            }
        }

        /** The queued downloads of [audiobookId], or only those of [trackIndexes]. */
        suspend fun resumeBook(
            audiobookId: String,
            accountKey: String,
            trackIndexes: List<Int>? = null,
        ) {
            withContext(ioDispatcher) {
                if (sessionStore.dataOwner() != accountKey) return@withContext
                val tracks =
                    trackDownloadDao
                        .getForBook(audiobookId)
                        .filter { it.isActive && (trackIndexes == null || it.trackIndex in trackIndexes) }
                schedule(accountKey, audiobookId, tracks)
            }
        }

        /** Resumes them at each sign-in, as [offline] mode turns off, and as local network [access] is granted. */
        suspend fun follow(
            access: LocalNetworkAccess,
            offline: Flow<Boolean>,
        ) {
            val signIn = sessionStore.session.map { it?.signInKey }.distinctUntilChanged()
            var before = Signals(signInKey = null, isGranted = false, isOffline = true)
            combine(signIn, access.granted, offline, ::Signals).collect { now ->
                val shouldResume = now.shouldResumeAfter(before)
                before = now
                if (shouldResume) resumeAll()
            }
        }

        private suspend fun schedule(
            accountKey: String,
            audiobookId: String,
            tracks: List<TrackDownloadEntity>,
        ) {
            tracks.groupBy { it.wifiOnly }.forEach { (wifiOnly, batch) ->
                accountDataLock.withLock {
                    if (sessionStore.dataOwner() == accountKey) {
                        scheduler.resumeBook(audiobookId, batch.map { it.trackIndex }, wifiOnly, accountKey)
                    }
                }
            }
        }

        private data class Signals(
            val signInKey: String?,
            val isGranted: Boolean,
            val isOffline: Boolean,
        ) {
            fun shouldResumeAfter(before: Signals): Boolean =
                signInKey != null && !isOffline &&
                    (signInKey != before.signInKey || before.isOffline || (isGranted && !before.isGranted))
        }
    }
