package org.evoionosp.abstrak.data.test
import kotlinx.coroutines.flow.MutableStateFlow
import org.evoionosp.abstrak.data.download.local.entity.TrackDownloadEntity
import org.evoionosp.abstrak.data.download.work.DownloadWorkScheduler
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.session.LoginSession
import org.evoionosp.abstrak.domain.session.SessionStore

class FakeDownloadWorkScheduler : DownloadWorkScheduler {
    data class Scheduled(
        val audiobookId: String,
        val trackIndexes: List<Int>,
        val wifiOnly: Boolean,
    )

    val scheduled = mutableListOf<Scheduled>()
    val cancelledBooks = mutableListOf<String>()
    var cancelAllCount = 0
    val resumed = mutableListOf<Scheduled>()
    val pending = mutableSetOf<Scheduled>()

    override suspend fun scheduleBook(
        audiobookId: String,
        trackIndexes: List<Int>,
        wifiOnly: Boolean,
        accountKey: String,
    ) {
        scheduled += Scheduled(audiobookId, trackIndexes, wifiOnly)
    }

    override suspend fun resumeBook(
        audiobookId: String,
        trackIndexes: List<Int>,
        wifiOnly: Boolean,
        accountKey: String,
    ) {
        val covered = pending.filter { it.audiobookId == audiobookId && it.wifiOnly == wifiOnly }.flatMap { it.trackIndexes }.toSet()
        val missing = trackIndexes.filterNot { it in covered }
        if (missing.isNotEmpty()) {
            val work = Scheduled(audiobookId, missing, wifiOnly)
            resumed += work
            pending += work
            scheduleBook(audiobookId, missing, wifiOnly, accountKey)
        }
    }

    override fun cancelBook(audiobookId: String) {
        cancelledBooks += audiobookId
    }

    override fun cancelAll() {
        cancelAllCount++
    }
}

val downloadTestSession = LoginSession("tok", null, "user", "demo", "https://example.com", signInId = "test-sign-in")

class DownloadTestSessions(
    initial: LoginSession = downloadTestSession,
) : SessionStore {
    private var owner = initial.accountKey
    override val session = MutableStateFlow<LoginSession?>(initial)
    override val lastServerUrl = MutableStateFlow<String?>(null)

    override suspend fun dataOwner(): String = owner

    override suspend fun saveSession(session: LoginSession): LoginSession =
        session.also {
            owner = it.accountKey
            this.session.value = it
        }

    override suspend fun clearSession() {
        session.value = null
    }

    override suspend fun replaceSessionIfCurrent(
        expected: LoginSession,
        session: LoginSession,
    ): Boolean = this.session.compareAndSet(expected, session)

    override suspend fun clearSessionIfCurrent(expected: LoginSession): Boolean = session.compareAndSet(expected, null)

    override suspend fun clearDataOwner() = Unit
}

fun testTrackDownloadEntity(
    audiobookId: String = "book-1",
    trackIndex: Int = 0,
    status: DownloadStatus = DownloadStatus.QUEUED,
    bytesDownloaded: Long = 0L,
    totalBytes: Long? = null,
    localPath: String? = null,
    wifiOnly: Boolean = false,
    etag: String? = null,
    lastModified: String? = null,
    trackIno: String? = null,
    updatedAtMillis: Long = 0L,
) = TrackDownloadEntity(
    audiobookId = audiobookId,
    trackIndex = trackIndex,
    status = status.name,
    bytesDownloaded = bytesDownloaded,
    totalBytes = totalBytes,
    localPath = localPath,
    wifiOnly = wifiOnly,
    etag = etag,
    lastModified = lastModified,
    trackIno = trackIno,
    updatedAtMillis = updatedAtMillis,
)
