package org.evoionosp.abstrak.domain.testing
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import org.evoionosp.abstrak.domain.audiobook.ShownNames
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.model.LastBook
import org.evoionosp.abstrak.domain.audiobook.model.PendingProgress
import org.evoionosp.abstrak.domain.audiobook.model.PlaybackProgress
import org.evoionosp.abstrak.domain.audiobook.playback.ProgressMerge
import org.evoionosp.abstrak.domain.audiobook.repository.AudiobookRepository
import org.evoionosp.abstrak.domain.audiobook.repository.LastBookStore
import org.evoionosp.abstrak.domain.audiobook.repository.PendingProgressStore
import org.evoionosp.abstrak.domain.audiobook.repository.ProgressRepository
import org.evoionosp.abstrak.domain.audiobook.sync.ProgressSyncScheduler
import org.evoionosp.abstrak.domain.catalog.model.LibraryView
import org.evoionosp.abstrak.domain.connectivity.ConnectivityObserver
import org.evoionosp.abstrak.domain.download.model.BookDownloadSummary
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.download.model.DownloadedBook
import org.evoionosp.abstrak.domain.download.model.StorageUsage
import org.evoionosp.abstrak.domain.download.model.TrackDownload
import org.evoionosp.abstrak.domain.download.repository.DownloadRepository
import org.evoionosp.abstrak.domain.library.model.AudiobookLibrary
import org.evoionosp.abstrak.domain.library.model.DomainResult
import org.evoionosp.abstrak.domain.library.model.LibraryListRefresh
import org.evoionosp.abstrak.domain.library.model.SyncStatus
import org.evoionosp.abstrak.domain.library.repository.LibraryRepository
import org.evoionosp.abstrak.domain.server.ServerReachability
import org.evoionosp.abstrak.domain.server.model.ServerCheckResult
import org.evoionosp.abstrak.domain.server.model.ServerStatus
import org.evoionosp.abstrak.domain.server.repository.ServerRepository
import org.evoionosp.abstrak.domain.session.SessionStore
import org.evoionosp.abstrak.domain.settings.AppIcon
import org.evoionosp.abstrak.domain.settings.AppSettings
import org.evoionosp.abstrak.domain.settings.AppSettingsStore

/** What stands in for names the server doesn't have, in English. */
object EnglishNames : ShownNames {
    override fun title(title: String?): String = title ?: "Untitled"

    override fun author(author: String?): String = author ?: "Unknown Author"

    override fun chapter(
        title: String?,
        index: Int,
    ): String = title ?: "Chapter ${index + 1}"

    override fun track(
        title: String?,
        index: Int,
    ): String = title ?: "Track ${index + 1}"
}

class FakeLibraryRepository(
    libraries: List<AudiobookLibrary> = emptyList(),
    selectedLibrary: AudiobookLibrary? = null,
    var refreshResult: DomainResult<LibraryListRefresh> = DomainResult.Success(LibraryListRefresh.Ready),
    var selectResultOverride: DomainResult<Unit>? = null,
) : LibraryRepository {
    val librariesFlow = MutableStateFlow(libraries)
    val selectedLibraryFlow = MutableStateFlow(selectedLibrary)
    var refreshCallCount = 0
        private set
    val selectedLibraryIds = mutableListOf<String>()

    /** Runs on each refresh, before it answers, so a test can have the server send libraries. */
    var onRefresh: (() -> Unit)? = null

    override fun observeLibraries(): Flow<List<AudiobookLibrary>> = librariesFlow

    override fun observeSelectedLibrary(): Flow<AudiobookLibrary?> = selectedLibraryFlow

    override suspend fun refreshLibraries(
        baseUrl: String,
        accessToken: String,
    ): DomainResult<LibraryListRefresh> {
        refreshCallCount++
        onRefresh?.invoke()
        return refreshResult
    }

    override suspend fun selectLibrary(libraryId: String): DomainResult<Unit> {
        selectedLibraryIds += libraryId
        selectResultOverride?.let { return it }
        val library =
            librariesFlow.value.firstOrNull { it.id == libraryId }
                ?: return DomainResult.Failure(org.evoionosp.abstrak.domain.library.model.CatalogError.NOT_FOUND)
        librariesFlow.value = librariesFlow.value.map { it.copy(isSelected = it.id == libraryId) }
        selectedLibraryFlow.value = library.copy(isSelected = true)
        return DomainResult.Success(Unit)
    }
}

class FakeAudiobookRepository(
    var refreshBooksResult: DomainResult<Unit> = DomainResult.Success(Unit),
    var refreshProgressResult: DomainResult<Unit> = DomainResult.Success(Unit),
    var refreshDetailResult: DomainResult<Unit> = DomainResult.Success(Unit),
    var fetchProgressResult: DomainResult<PlaybackProgress?> = DomainResult.Success(null),
    var saveProgressResult: DomainResult<Unit> = DomainResult.Success(Unit),
    var fetchProgressByBook: Map<String, DomainResult<PlaybackProgress?>> = emptyMap(),
    var saveProgressByBook: Map<String, DomainResult<Unit>> = emptyMap(),
    var onRefreshDetail: (suspend (libraryId: String, audiobookId: String) -> Unit)? = null,
    var onRefreshBooks: (suspend (libraryId: String) -> Unit)? = null,
) : AudiobookRepository,
    ProgressRepository {
    private val booksFlows = mutableMapOf<String, MutableStateFlow<List<Audiobook>>>()
    private val detailFlows = mutableMapOf<Pair<String, String>, MutableStateFlow<AudiobookDetail?>>()
    val allBooksFlow = MutableStateFlow<List<Audiobook>>(emptyList())
    var continueListening: List<Audiobook> = emptyList()
    var syncStatus: SyncStatus = SyncStatus.Idle
    val syncStatusByLibrary = mutableMapOf<String, SyncStatus>()
    val refreshedBookLibraries = mutableListOf<String>()
    var progressRefreshes = 0
        private set
    var onRefreshProgress: (() -> Unit)? = null
    val refreshedDetails = mutableListOf<Pair<String, String>>()
    val savedProgress = mutableListOf<PlaybackProgress>()
    val savedProgressBooks = mutableListOf<String>()
    val fetchedProgressBooks = mutableListOf<String>()
    val recordedProgress = mutableListOf<RecordedProgress>()

    /**
     * The device's record of each book, as [observeProgress] reads it: this device's saves replace it, and a fetched
     * record of the server's does when it's newer, as in the real repository. A test sets it as a refresh would.
     */
    val deviceProgress = MutableStateFlow<Map<String, PlaybackProgress>>(emptyMap())
    val droppedProgress = mutableListOf<String>()

    /** Runs before a recording lands, so a test can hold it there. */
    var beforeRecord: (suspend (RecordedProgress) -> Unit)? = null

    /** Whether Continue Listening has the book: started and not finished, as the device has it. */
    fun isOnShelf(audiobookId: String): Boolean = deviceProgress.value[audiobookId]?.resumeSeconds != null

    fun setAudiobooks(
        libraryId: String,
        books: List<Audiobook>,
    ) {
        booksFlows.getOrPut(libraryId) { MutableStateFlow(emptyList()) }.value = books
        allBooksFlow.value = booksFlows.values.flatMap { it.value }
    }

    fun setDetail(
        libraryId: String,
        audiobookId: String,
        detail: AudiobookDetail?,
    ) {
        detailFlows.getOrPut(libraryId to audiobookId) { MutableStateFlow(null) }.value = detail
    }

    override fun observeAudiobooks(libraryId: String): Flow<List<Audiobook>> =
        booksFlows.getOrPut(libraryId) { MutableStateFlow(emptyList()) }

    override fun observeAllAudiobooks(): Flow<List<Audiobook>> = allBooksFlow

    override fun observeAudiobook(
        libraryId: String,
        audiobookId: String,
    ): Flow<Audiobook?> = observeAudiobooks(libraryId).map { books -> books.firstOrNull { it.id == audiobookId } }

    override fun observeAudiobookDetail(
        libraryId: String,
        audiobookId: String,
    ): Flow<AudiobookDetail?> = detailFlows.getOrPut(libraryId to audiobookId) { MutableStateFlow(null) }

    override fun observeContinueListening(libraryId: String): Flow<List<Audiobook>> =
        MutableStateFlow(continueListening)

    override fun observeProgress(audiobookId: String): Flow<PlaybackProgress?> =
        deviceProgress.map { it[audiobookId] }.distinctUntilChanged()

    override fun observeStartedBooks(): Flow<Set<String>> =
        deviceProgress
            .map { records -> records.filterValues { it.isFinished || it.currentTimeSeconds > 0.0 }.keys }
            .distinctUntilChanged()

    override fun observeFinishedBooks(): Flow<Set<String>> =
        deviceProgress.map { records -> records.filterValues { it.isFinished }.keys }.distinctUntilChanged()

    override suspend fun refreshAudiobookDetail(
        baseUrl: String,
        accessToken: String,
        libraryId: String,
        audiobookId: String,
    ): DomainResult<Unit> {
        refreshedDetails += libraryId to audiobookId
        if (refreshDetailResult is DomainResult.Success) {
            onRefreshDetail?.invoke(libraryId, audiobookId)
        }
        return refreshDetailResult
    }

    private val syncStatusChanges = MutableStateFlow(0)

    /** Sets [libraryId]'s sync status, telling whoever observes it. */
    fun setSyncStatus(
        libraryId: String,
        status: SyncStatus,
    ) {
        syncStatusByLibrary[libraryId] = status
        syncStatusChanges.value++
    }

    override fun observeLibrarySyncStatus(libraryId: String): Flow<SyncStatus> =
        syncStatusChanges.map { syncStatusByLibrary[libraryId] ?: syncStatus }.distinctUntilChanged()

    override suspend fun refreshAudiobooks(
        baseUrl: String,
        accessToken: String,
        libraryId: String,
    ): DomainResult<Unit> {
        refreshedBookLibraries += libraryId
        onRefreshBooks?.invoke(libraryId)
        return refreshBooksResult
    }

    override suspend fun refreshProgress(
        baseUrl: String,
        accessToken: String,
    ): DomainResult<Unit> {
        progressRefreshes++
        onRefreshProgress?.invoke()
        return refreshProgressResult
    }

    override suspend fun fetchProgress(
        baseUrl: String,
        accessToken: String,
        audiobookId: String,
    ): DomainResult<PlaybackProgress?> {
        fetchedProgressBooks += audiobookId
        val result = fetchProgressByBook[audiobookId] ?: fetchProgressResult
        (result as? DomainResult.Success)?.data?.let { server ->
            deviceProgress.update { records ->
                val onDevice = records[audiobookId]
                if (onDevice != null &&
                    ProgressMerge.isDeviceNewer(onDevice, server)
                ) {
                    records
                } else {
                    records + (audiobookId to server)
                }
            }
        }
        return result
    }

    override suspend fun recordProgress(
        audiobookId: String,
        progress: PlaybackProgress,
    ) {
        val recording = RecordedProgress(audiobookId, progress.currentTimeSeconds, progress.isFinished)
        beforeRecord?.invoke(recording)
        recordedProgress += recording
        deviceProgress.update { it + (audiobookId to progress) }
    }

    override suspend fun dropProgress(audiobookId: String) {
        droppedProgress += audiobookId
        deviceProgress.update { it - audiobookId }
    }

    override suspend fun saveProgress(
        baseUrl: String,
        accessToken: String,
        audiobookId: String,
        progress: PlaybackProgress,
    ): DomainResult<Unit> {
        savedProgress += progress
        savedProgressBooks += audiobookId
        return saveProgressByBook[audiobookId] ?: saveProgressResult
    }
}

/** Keeps each progress's time, as the real store does; one without a time gets the next tick of a counter. */
class FakePendingProgressStore : PendingProgressStore {
    private val rows = LinkedHashMap<String, PendingProgress>()
    private var lastTick = 0L
    var beforeRemove: (suspend (PendingProgress) -> Unit)? = null
    val queued: List<PendingProgress> get() = rows.values.sortedBy { it.progress.lastUpdateMillis }

    override suspend fun put(
        libraryId: String,
        audiobookId: String,
        progress: PlaybackProgress,
    ) {
        val dated = if (progress.lastUpdateMillis > 0L) progress else progress.copy(lastUpdateMillis = ++lastTick)
        rows[audiobookId] = PendingProgress(libraryId, audiobookId, dated)
    }

    override suspend fun get(audiobookId: String): PendingProgress? = rows[audiobookId]

    override suspend fun getAll(): List<PendingProgress> = queued

    override suspend fun remove(pending: PendingProgress): Boolean {
        beforeRemove?.invoke(pending)
        if (rows[pending.audiobookId] != pending) return false
        rows.remove(pending.audiobookId)
        return true
    }
}

class FakeLastBookStore(
    var lastBook: LastBook? = null,
) : LastBookStore {
    var clearFailsWith: Exception? = null

    override suspend fun get(): LastBook? = lastBook

    override suspend fun put(lastBook: LastBook) {
        this.lastBook = lastBook
    }

    override suspend fun recordPlace(
        audiobookId: String,
        place: PlaybackProgress,
    ) {
        lastBook = lastBook?.let { if (it.audiobookId == audiobookId) it.copy(place = place) else it }
    }

    override suspend fun forget(audiobookId: String) {
        if (lastBook?.audiobookId == audiobookId) lastBook = null
    }

    override suspend fun clear() {
        clearFailsWith?.let { throw it }
        lastBook = null
    }
}

class FakeProgressSyncScheduler : ProgressSyncScheduler {
    var scheduleCount = 0
        private set
    var scheduleNowCount = 0
        private set

    override fun schedule() {
        scheduleCount++
    }

    override fun scheduleNow() {
        scheduleNowCount++
    }
}

data class RecordedProgress(
    val audiobookId: String,
    val positionSeconds: Double,
    val isFinished: Boolean,
)

class FakeDownloadRepository(
    /** Who is signed in, for a delete that names the sign-in it was asked under. */
    private val sessions: SessionStore? = null,
) : DownloadRepository {
    private val trackFlows = mutableMapOf<String, MutableStateFlow<List<TrackDownload>>>()
    val downloadedBooksFlow = MutableStateFlow<List<DownloadedBook>>(emptyList())
    val storageFlow = MutableStateFlow(StorageUsage(downloadsBytes = 0L, cacheBytes = 0L, deviceFreeBytes = 0L))
    val enqueued = mutableListOf<Triple<String, List<Int>, Boolean>>()
    val cancelledBooks = mutableListOf<String>()
    val cancelledTracks = mutableListOf<Pair<String, List<Int>>>()
    val deletedBooks = mutableListOf<String>()
    val deletedTracks = mutableListOf<Pair<String, Int>>()
    var deleteAllCount = 0
        private set
    val localFiles = mutableMapOf<Pair<String, Int>, String>()
    var reconcileCount = 0

    /** Finished downloads that can't play any more (their file gone, or the server's replaced): book to track. */
    val unusable = mutableSetOf<Pair<String, Int>>()

    fun setTracks(
        audiobookId: String,
        downloads: List<TrackDownload>,
    ) {
        trackFlows.getOrPut(audiobookId) { MutableStateFlow(emptyList()) }.value = downloads
    }

    override fun observeTrackDownloads(audiobookId: String): Flow<List<TrackDownload>> =
        trackFlows.getOrPut(audiobookId) { MutableStateFlow(emptyList()) }

    override suspend fun usableTrackIndexes(audiobookId: String): Set<Int> =
        observeTrackDownloads(audiobookId)
            .first()
            .filter { it.status == DownloadStatus.COMPLETED && (audiobookId to it.trackIndex) !in unusable }
            .map { it.trackIndex }
            .toSet()

    override fun observeDownloadedBooks(): Flow<List<DownloadedBook>> = downloadedBooksFlow

    override fun observeStorageUsage(): Flow<StorageUsage> = storageFlow

    override suspend fun enqueueTracks(
        audiobookId: String,
        trackIndexes: List<Int>,
        wifiOnly: Boolean,
    ) {
        enqueued += Triple(audiobookId, trackIndexes, wifiOnly)
    }

    override suspend fun cancelBook(audiobookId: String) {
        cancelledBooks += audiobookId
    }

    override suspend fun cancelTracks(
        audiobookId: String,
        trackIndexes: List<Int>,
    ) {
        cancelledTracks += audiobookId to trackIndexes
    }

    override suspend fun deleteBook(audiobookId: String) {
        deletedBooks += audiobookId
    }

    override suspend fun deleteTracks(
        audiobookId: String,
        trackIndexes: List<Int>,
        signInKey: String?,
    ) {
        if (signInKey != null && sessions?.session?.first()?.signInKey != signInKey) return
        trackIndexes.forEach { deletedTracks += audiobookId to it }
    }

    override suspend fun deleteAll() {
        deleteAllCount++
    }

    override suspend fun localFileForTrack(
        audiobookId: String,
        trackIndex: Int,
    ): String? = localFiles[audiobookId to trackIndex]

    override suspend fun reconcileStorage() {
        reconcileCount++
    }

    var pauseCount = 0
        private set
    var resumeCount = 0
        private set

    override suspend fun pauseDownloads() {
        pauseCount++
    }

    override suspend fun resumeDownloads() {
        resumeCount++
    }
}

class FakeAppSettingsStore(
    initial: AppSettings = AppSettings(),
) : AppSettingsStore {
    val state = MutableStateFlow(initial)
    override val settings: Flow<AppSettings> = state

    override suspend fun setThemePreference(themePreference: String) {
        state.value = state.value.copy(themePreference = themePreference)
    }

    override suspend fun setDynamicColor(enabled: Boolean) {
        state.value = state.value.copy(useDynamicColor = enabled)
    }

    override suspend fun setCoverTheme(enabled: Boolean) {
        state.value = state.value.copy(useCoverTheme = enabled)
    }

    override suspend fun setMoonlessNight(enabled: Boolean) {
        state.value = state.value.copy(useMoonlessNight = enabled)
    }

    override suspend fun setSleepTimerMinutes(minutes: Int) {
        state.value = state.value.copy(sleepTimerMinutes = minutes)
    }

    override suspend fun setSearchAllLibraries(enabled: Boolean) {
        state.value = state.value.copy(searchAllLibraries = enabled)
    }

    override suspend fun setDownloadWifiOnly(enabled: Boolean) {
        state.value = state.value.copy(downloadWifiOnly = enabled)
    }

    override suspend fun setAutoDeleteFinishedDownloads(enabled: Boolean) {
        state.value = state.value.copy(autoDeleteFinishedDownloads = enabled)
    }

    override suspend fun setOfflineMode(enabled: Boolean) {
        state.value = state.value.copy(useOfflineMode = enabled)
    }

    override suspend fun setAppIcon(icon: AppIcon) {
        state.value = state.value.copy(appIcon = icon)
    }

    override suspend fun setColorPalette(palette: String) {
        state.value = state.value.copy(colorPalette = palette)
    }

    override suspend fun setContrastLevel(level: String) {
        state.value = state.value.copy(contrastLevel = level)
    }

    override suspend fun setShowNowPlayingBookProgress(enabled: Boolean) {
        state.value = state.value.copy(showNowPlayingBookProgress = enabled)
    }

    override suspend fun setUseWavySeekBar(enabled: Boolean) {
        state.value = state.value.copy(useWavySeekBar = enabled)
    }

    override suspend fun setSkipBackwardSeconds(seconds: Int) {
        state.value = state.value.copy(skipBackwardSeconds = seconds)
    }

    override suspend fun setSkipForwardSeconds(seconds: Int) {
        state.value = state.value.copy(skipForwardSeconds = seconds)
    }

    override suspend fun setMediaButtonsSkipChapters(enabled: Boolean) {
        state.value = state.value.copy(mediaButtonsSkipChapters = enabled)
    }

    override suspend fun updateLibraryView(change: (LibraryView) -> LibraryView) {
        state.update { it.copy(libraryView = change(it.libraryView)) }
    }
}

class FakeServerRepository(
    var pingResult: ServerCheckResult<Boolean> = ServerCheckResult.Success(true),
    var statusResult: ServerCheckResult<ServerStatus> =
        ServerCheckResult.Success(
            ServerStatus(
                app = "audiobookshelf",
                serverVersion = "2.0.0",
                language = "en-US",
                authLoginCustomMessage = "",
            ),
        ),
    var healthResult: ServerCheckResult<Boolean> = ServerCheckResult.Success(true),
) : ServerRepository {
    var pingCallCount = 0
        private set
    var statusCallCount = 0
        private set
    var healthCallCount = 0
        private set

    override suspend fun ping(baseUrl: String): ServerCheckResult<Boolean> {
        pingCallCount++
        return pingResult
    }

    override suspend fun getStatus(baseUrl: String): ServerCheckResult<ServerStatus> {
        statusCallCount++
        return statusResult
    }

    override suspend fun healthCheck(baseUrl: String): ServerCheckResult<Boolean> {
        healthCallCount++
        return healthResult
    }
}

class FakeServerReachability(
    var unreachable: Boolean = false,
) : ServerReachability {
    override fun isUnreachable(): Boolean = unreachable
}

class FakeConnectivityObserver(
    initiallyConnected: Boolean = false,
) : ConnectivityObserver {
    private val connected = MutableStateFlow(initiallyConnected)

    override fun observe(): Flow<Boolean> = connected

    override fun isConnected(): Boolean = connected.value

    fun setConnected(value: Boolean) {
        connected.value = value
    }
}

fun testLibrary(
    id: String = "lib-1",
    name: String = "Library $id",
    isSelected: Boolean = false,
) = AudiobookLibrary(
    id = id,
    name = name,
    isSelected = isSelected,
)

fun testAudiobook(
    id: String = "book-1",
    libraryId: String = "lib-1",
) = Audiobook(
    id = id,
    libraryId = libraryId,
    title = "Title $id",
    author = "Author",
    coverUrl = "https://example.com/$id.jpg",
    series = null,
    durationInSeconds = 300,
)

fun testTrack(
    index: Int = 0,
    startOffsetInSeconds: Long = 0,
    durationInSeconds: Long = 300,
) = AudiobookTrack(
    index = index,
    startOffsetInSeconds = startOffsetInSeconds,
    durationInSeconds = durationInSeconds,
    title = "Track $index",
    remoteUrl = "https://example.com/$index.mp3",
    mimeType = "audio/mpeg",
)

fun testDetail(
    audiobook: Audiobook = testAudiobook(),
    tracks: List<AudiobookTrack> = listOf(testTrack()),
    chapters: List<AudiobookChapter> = emptyList(),
) = AudiobookDetail(
    audiobook = audiobook,
    description = null,
    chapters = chapters,
    tracks = tracks,
    refreshedAtMillis = 0L,
)

fun testChapter(
    title: String = "Chapter",
    startInSeconds: Long = 0L,
    endInSeconds: Long? = null,
) = AudiobookChapter(
    title = title,
    startInSeconds = startInSeconds,
    endInSeconds = endInSeconds,
)

fun testTrackDownload(
    audiobookId: String = "book-1",
    trackIndex: Int = 0,
    status: DownloadStatus = DownloadStatus.QUEUED,
    bytesDownloaded: Long = 0L,
    totalBytes: Long? = null,
    localPath: String? = null,
) = TrackDownload(
    audiobookId = audiobookId,
    trackIndex = trackIndex,
    status = status,
    bytesDownloaded = bytesDownloaded,
    totalBytes = totalBytes,
    localPath = localPath,
)

fun testBookDownloadSummary(
    audiobookId: String = "book-1",
    totalTracks: Int = 1,
    completedTracks: Int = 0,
    activeTracks: Int = 0,
    failedTracks: Int = 0,
    bytesDownloaded: Long = 0L,
    totalBytes: Long? = null,
    status: DownloadStatus = DownloadStatus.QUEUED,
) = BookDownloadSummary(
    audiobookId = audiobookId,
    totalTracks = totalTracks,
    completedTracks = completedTracks,
    activeTracks = activeTracks,
    failedTracks = failedTracks,
    bytesDownloaded = bytesDownloaded,
    totalBytes = totalBytes,
    status = status,
)
