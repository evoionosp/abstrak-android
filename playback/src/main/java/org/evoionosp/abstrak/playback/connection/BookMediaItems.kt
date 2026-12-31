package org.evoionosp.abstrak.playback.connection

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import java.io.File
import org.evoionosp.abstrak.domain.audiobook.ShownNames
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookChapter
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookDetail
import org.evoionosp.abstrak.domain.audiobook.model.AudiobookTrack
import org.evoionosp.abstrak.domain.audiobook.playback.PlaybackPositionCalculator

/** A book's tracks as the player takes them, and as the system shows them. */
internal class BookMediaItems(
    private val calculator: PlaybackPositionCalculator,
    private val names: ShownNames,
) {
    fun of(book: LoadedBook): List<MediaItem> = book.tracks.map { of(book, it) }

    /** [track], from the device where [book] has its file, else from the server. */
    fun of(
        book: LoadedBook,
        track: AudiobookTrack,
    ): MediaItem {
        val chapterIndex = calculator.chapterIndexAtStartOf(track, book.chapters)
        val metadata = metadata(book.audiobook, nameOf(track, book.tracks, book.chapters, chapterIndex))
        val coverUrl = book.audiobook.coverUrl
        if (coverUrl.isNotBlank()) metadata.setArtworkUri(Uri.parse(coverUrl))
        return MediaItem
            .Builder()
            .setMediaId(track.index.toString())
            .setUri(book.localTracks[track.index]?.let { File(it).toURI().toString() } ?: track.remoteUrl)
            .setMediaMetadata(metadata.build())
            .build()
    }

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
        val chapterIndex = calculator.chapterIndexAt(positionSeconds, detail.chapters)
        val metadata = metadata(audiobook, nameOf(track, detail.tracks, detail.chapters, chapterIndex))
        cover?.let { metadata.setArtworkData(it, MediaMetadata.PICTURE_TYPE_FRONT_COVER) }
        return MediaItem
            .Builder()
            .setMediaId(track.index.toString())
            .setMediaMetadata(metadata.build())
            .build()
    }

    /** The chapter's name, or the audio file's where there's no chapter. */
    private fun nameOf(
        track: AudiobookTrack,
        tracks: List<AudiobookTrack>,
        chapters: List<AudiobookChapter>,
        chapterIndex: Int,
    ): String {
        val chapter = chapters.getOrNull(chapterIndex) ?: return names.track(track.title, tracks.indexOf(track))
        return names.chapter(chapter.title, chapterIndex)
    }

    private fun metadata(
        audiobook: Audiobook,
        chapterTitle: String,
    ): MediaMetadata.Builder {
        val title = names.title(audiobook.title)
        return MediaMetadata
            .Builder()
            .setTitle(title)
            .setArtist(chapterTitle)
            .setAlbumTitle(title)
            .setAlbumArtist(names.author(audiobook.author))
            .setDisplayTitle(title)
            .setSubtitle(chapterTitle)
    }
}
