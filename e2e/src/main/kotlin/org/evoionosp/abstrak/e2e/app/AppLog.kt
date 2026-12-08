package org.evoionosp.abstrak.e2e.app

import java.io.File
import org.evoionosp.abstrak.e2e.report.EventKind
import org.evoionosp.abstrak.e2e.report.TimelineEvent

/**
 * The app's logcat (`-v threadtime -v epoch`), read for the timeline: its calls to the server (OkHttp's log in debug
 * builds) and its info lines about playback, progress and the network.
 */
object AppLog {
    data class Line(
        val atMillis: Long,
        val level: Char,
        val tag: String,
        val message: String,
    )

    private val pattern = Regex("""^\s*(\d+)\.(\d{3})\s+\d+\s+\d+\s+([VDIWEF])\s+(.+?)\s*:\s(.*)$""")
    private val httpRequest = Regex("""^--> (GET|POST|PATCH|DELETE|PUT) https?://[^/]+(/\S*)""")
    private val httpResponse = Regex("""^<-- (\d{3}|HTTP FAILED).*?https?://[^/]+(/\S*)""")
    private val httpFailed = Regex("""^<-- HTTP FAILED: (.*)""")

    /** Tags whose info lines tell what the app did with places, the server and the network. */
    private val appTags =
        listOf(
            "PlaybackConnection",
            "AudiobookRepositoryImpl",
            "AppStateLog",
            "ProgressSync",
            "SavePlayback",
            "Bookmark",
            "Catalog",
            "Download",
        )

    /** System noise logged under the app's uid that says nothing about the scenario. */
    private val noise =
        listOf(
            "WindowOnBackDispatcher",
            "OpenGLRenderer",
            "HWUI",
            "Choreographer",
            "InsetsController",
            "ProfileInstaller",
            "ImeTracker",
            "libc",
            "ActivityThread",
            "ashmem",
            "p.abstrak.debug",
            "RemoteInputConnectionImpl",
            "InteractionJankMonitor",
            "InputMethodManager",
            "TextInputService",
            "VRI[",
            "BLASTBufferQueue",
            "EGL",
            "Gralloc",
            "HidlServiceManagement",
            "AudioTrack",
            "AudioCapabilities",
            "VideoCapabilities",
            "CCodec",
            "MediaCodec",
            "Codec2",
            "cr_",
            "chromium",
            "FrameEvents",
            "nativeloader",
            "ziparchive",
        )

    /** The log's lines, their times moved onto this machine's clock by [offsetMillis]. */
    fun lines(
        file: File,
        offsetMillis: Long = 0,
    ): List<Line> =
        if (!file.isFile) {
            emptyList()
        } else {
            file.readLines().mapNotNull { raw ->
                val match = pattern.find(raw) ?: return@mapNotNull null
                val (seconds, millis, level, tag, message) = match.destructured
                Line(seconds.toLong() * 1000 + millis.toLong() + offsetMillis, level.first(), tag.trim(), message)
            }
        }

    fun parse(
        file: File,
        actor: String,
        offsetMillis: Long = 0,
    ): List<TimelineEvent> = lines(file, offsetMillis).mapNotNull { toEvent(it, actor) }

    private fun toEvent(
        line: Line,
        actor: String,
    ): TimelineEvent? {
        if (line.tag == "OkHttp") {
            httpRequest.find(line.message)?.destructured?.let { (method, path) ->
                if (!interesting(path)) return null
                return TimelineEvent(line.atMillis, actor, EventKind.HTTP, "$method ${shorten(path)}")
            }
            httpFailed.find(line.message)?.destructured?.let { (why) ->
                return TimelineEvent(line.atMillis, actor, EventKind.HTTP, "request failed: ${why.take(120)}")
            }
            httpResponse.find(line.message)?.destructured?.let { (status, path) ->
                if (!interesting(path)) return null
                return TimelineEvent(line.atMillis, actor, EventKind.HTTP, "$status ← ${shorten(path)}")
            }
            return null
        }
        if (noise.any { line.tag.contains(it) }) return null
        val isAppEvent = appTags.any { line.tag.contains(it) } && line.level in "IWE"
        val isProblem = line.level in "WE" && !line.tag.startsWith("Media3") && line.tag != "ExoPlayerImpl"
        if (!isAppEvent && !isProblem) return null
        val prefix = if (line.level in "WE") "${line.level}/${line.tag.substringBefore('$')}: " else ""
        return TimelineEvent(line.atMillis, actor, EventKind.APP, prefix + line.message.take(240))
    }

    /** Progress, details and bookmark calls; audio streaming and covers would drown them. */
    private fun interesting(path: String): Boolean =
        !path.contains("/file/") && !path.contains("/cover") && !path.startsWith("/status") && !path.startsWith("/ping")

    private fun shorten(path: String): String =
        path.replace(Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            it.value.take(8)
        }

    /** The progress saves (PATCH) the app sent in [lines] for [bookId]. */
    fun progressSaves(
        lines: List<Line>,
        bookId: String,
    ): List<Line> =
        lines.filter {
            it.tag == "OkHttp" && it.message.startsWith("--> PATCH") &&
                it.message.contains("/api/me/progress/$bookId")
        }

    /** The reads of every book's progress (GET /api/me) the app made in [lines]. */
    fun progressRefreshes(lines: List<Line>): List<Line> =
        lines.filter {
            it.tag == "OkHttp" &&
                Regex("""^--> GET https?://[^/]+/api/me(\s|$)""").containsMatchIn(it.message)
        }
}
