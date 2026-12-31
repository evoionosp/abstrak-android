package org.evoionosp.abstrak.data.stats.remote.mapper
import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToLong
import org.evoionosp.abstrak.data.diagnostics.readAppEnvironment
import org.evoionosp.abstrak.data.stats.remote.dto.DeviceInfoDto
import org.evoionosp.abstrak.data.stats.remote.dto.ListeningSessionDto
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.domain.stats.model.ListeningSession

/** This device as the server lists it beside its listening. */
class ListeningDevice
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private val environment by lazy { context.readAppEnvironment() }

        fun info(deviceId: String) =
            DeviceInfoDto(
                deviceId = deviceId,
                clientName = "Abstrak",
                clientVersion = environment.versionName,
                manufacturer = environment.manufacturer,
                model = environment.model,
                sdkVersion = environment.apiLevel.toString(),
            )
    }

/** The server counts whole seconds. */
internal val ListeningSession.listenedSeconds: Long get() = (listenedMillis / 1_000.0).roundToLong()

internal fun List<ListeningSession>.secondsByDay(): Map<LocalDate, Long> =
    groupBy { it.date }.mapValues { (_, sessions) -> sessions.sumOf { it.listenedSeconds } }

/** With its book's title and author as the server has them, which older servers don't look up themselves. */
internal fun ListeningSession.toDto(book: Audiobook?) =
    ListeningSessionDto(
        id = id,
        libraryId = libraryId,
        libraryItemId = audiobookId,
        mediaType = "book",
        displayTitle = book?.title.orEmpty(),
        displayAuthor = book?.author.orEmpty(),
        mediaMetadata = book?.let { ListeningSessionDto.MediaMetadataDto(it.title.orEmpty(), it.author.orEmpty()) },
        playMethod = PLAY_METHOD_LOCAL,
        mediaPlayer = "ExoPlayer",
        date = date.toString(),
        dayOfWeek = date.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.ENGLISH),
        timeListening = listenedSeconds,
        startTime = startSeconds,
        currentTime = currentSeconds,
        startedAt = startedAtMillis,
        updatedAt = updatedAtMillis,
    )

private const val PLAY_METHOD_LOCAL = 3
