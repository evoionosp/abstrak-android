package org.evoionosp.abstrak.data.download.work

interface DownloadWorkScheduler {
    suspend fun scheduleBook(
        audiobookId: String,
        trackIndexes: List<Int>,
        wifiOnly: Boolean,
        accountKey: String,
    )

    suspend fun resumeBook(
        audiobookId: String,
        trackIndexes: List<Int>,
        wifiOnly: Boolean,
        accountKey: String,
    )

    fun cancelBook(audiobookId: String)

    fun cancelAll()
}
