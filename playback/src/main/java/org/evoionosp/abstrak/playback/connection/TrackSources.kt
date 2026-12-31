package org.evoionosp.abstrak.playback.connection

import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.evoionosp.abstrak.domain.download.model.DownloadStatus
import org.evoionosp.abstrak.domain.download.usecase.ObserveBookDownloadsUseCase
import org.evoionosp.abstrak.domain.download.usecase.ResolveLocalTracksUseCase

/**
 * Where the loaded book's tracks play from, as its downloads come and go: deleted ones stream instead, and downloaded
 * ones play from the device, except the one playing now, which keeps streaming so playback doesn't skip.
 */
internal class TrackSources(
    private val player: BookPlayer,
    private val items: BookMediaItems,
    private val observeBookDownloads: ObserveBookDownloadsUseCase,
    private val resolveLocalTracks: ResolveLocalTracksUseCase,
) {
    fun follow(book: LoadedBook) {
        book.scope.launch {
            observeBookDownloads(book.id)
                .map { rows -> rows.filter { it.status == DownloadStatus.COMPLETED }.map { it.trackIndex }.toSet() }
                .distinctUntilChanged()
                .collect { onDevice ->
                    val deleted = book.localTracks.keys - onDevice
                    if (deleted.isNotEmpty()) streamInstead(book, deleted)
                    val added = onDevice - book.localTracks.keys
                    if (added.isNotEmpty()) playFromDevice(book, added)
                }
        }
    }

    /** Has the current track play from the device, if it has downloaded since it was loaded. */
    suspend fun playCurrentFromDevice(book: LoadedBook) {
        val controller = player.controller ?: return
        val position = controller.currentMediaItemIndex
        val track = book.tracks.getOrNull(position)?.takeIf { it.index !in book.localTracks } ?: return
        val path = resolveLocalTracks(book.id, listOf(track))[track.index] ?: return
        if (controller.currentMediaItemIndex != position) return
        book.localTracks += track.index to path
        controller.setMediaItems(items.of(book), position, controller.currentPosition)
    }

    private suspend fun playFromDevice(
        book: LoadedBook,
        added: Set<Int>,
    ) {
        val resolved = resolveLocalTracks(book.id, book.tracks.filter { it.index in added })
        val controller = player.controller ?: return
        resolved.forEach { (trackIndex, path) ->
            val position = book.tracks.indexOfFirst { it.index == trackIndex }
            if (position < 0 || position == controller.currentMediaItemIndex) return@forEach
            book.localTracks += trackIndex to path
            controller.replaceMediaItem(position, items.of(book, book.tracks[position]))
        }
    }

    private fun streamInstead(
        book: LoadedBook,
        deleted: Set<Int>,
    ) {
        val controller = player.controller ?: return
        book.localTracks -= deleted
        val positions = book.tracks.indices.filter { book.tracks[it].index in deleted }
        val current = controller.currentMediaItemIndex
        if (current in positions) {
            controller.setMediaItems(items.of(book), current, controller.currentPosition)
            controller.prepare()
        } else {
            positions.forEach { controller.replaceMediaItem(it, items.of(book, book.tracks[it])) }
        }
    }
}
