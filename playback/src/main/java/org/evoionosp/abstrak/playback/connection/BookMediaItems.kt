package org.evoionosp.abstrak.playback.connection

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import java.io.File
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator

/** A book's tracks as the player takes them, and as the system shows them. */
internal class BookMediaItems(
    private val calculator: PlaybackPositionCalculator,
) {
    fun of(book: LoadedBook): List<MediaItem> = book.tracks.map { of(book, it) }

    /** [track], from the device where [book] has its file, else from the server. */
    fun of(
        book: LoadedBook,
        track: AudiobookTrack,
    ): MediaItem =
        MediaItem
            .Builder()
            .setMediaId(track.index.toString())
            .setUri(book.localTracks[track.index]?.let { File(it).toURI().toString() } ?: track.remoteUrl)
            .setMediaMetadata(
                metadata(book.audiobook, calculator.chapterTitleForTrack(track, book.chapters))
                    .apply {
                        val coverUrl = book.audiobook.coverUrl
                        if (coverUrl.isNotBlank()) setArtworkUri(Uri.parse(coverUrl))
                    }.build(),
            ).build()

    /**
     * What the system's resumption controls show of [audiobook], at [positionSeconds], the cover only from the device's
     * own copy, [cover]: those controls ask before the network may be there, and the server's address would be no use
     * to them.
     */
    fun forResumptionControls(
        audiobook: Audiobook,
        detail: AudiobookDetail,
        track: AudiobookTrack,
        positionSeconds: Double,
        cover: ByteArray?,
    ): MediaItem {
        val chapter = detail.chapters.getOrNull(calculator.chapterIndexAt(positionSeconds, detail.chapters))
        val metadata = metadata(audiobook, chapter?.title ?: track.title)
        cover?.let { metadata.setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
        return MediaItem
            .Builder()
            .setMediaId(track.index.toString())
            .setMediaMetadata(metadata.build())
            .build()
    }

    private fun metadata(
        audiobook: Audiobook,
        chapterTitle: String,
    ): MediaMetadata.Builder =
        MediaMetadata
            .Builder()
            .setTitle(audiobook.title)
            .setArtist(chapterTitle)
            .setAlbumTitle(audiobook.title)
            .setAlbumArtist(audiobook.author)
            .setDisplayTitle(audiobook.title)
            .setSubtitle(chapterTitle)
}
