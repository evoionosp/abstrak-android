package org.evoionosp.abstrak.e2e.server

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

/** A book as the scenarios need it: its tracks place a phone's track position in the whole book. */
data class Book(
    val id: String,
    val libraryId: String,
    val title: String,
    val durationSeconds: Double,
    val tracks: List<Track>,
    val chapters: List<Chapter>,
) {
    data class Track(
        val startOffset: Double,
        val duration: Double,
    )

    data class Chapter(
        val start: Double,
        val end: Double,
        val title: String,
    )

    fun bookSeconds(
        trackIndex: Int,
        trackPositionMs: Long,
    ): Double = (tracks.getOrNull(trackIndex)?.startOffset ?: 0.0) + trackPositionMs / 1000.0

    fun chapterAt(seconds: Double): Chapter? = chapters.lastOrNull { it.start <= seconds } ?: chapters.firstOrNull()
}

/** The server's progress record of a book for the listener. [lastUpdate] is what clients compare (epoch ms). */
data class ServerProgress(
    val id: String,
    val currentTime: Double,
    val duration: Double,
    val progress: Double,
    val isFinished: Boolean,
    val lastUpdate: Long,
    val finishedAt: Long?,
    val hideFromContinueListening: Boolean,
)

data class ServerBookmark(
    val time: Double,
    val title: String,
    val createdAt: Long,
)

class HttpError(
    val status: Int,
    message: String,
) : RuntimeException(message)

/**
 * The Audiobookshelf REST API, as a listener (progress, bookmarks, listening sessions) and as an admin (users).
 * It logs in on first use and again when the server turns its token down.
 */
class AbsServer(
    private val baseUrl: String,
    private val username: String,
    private val password: String,
) {
    // HTTP/1.1: the server's Socket.IO takes any Upgrade request, HTTP/2's h2c included, and drops it
    private val http =
        HttpClient
            .newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(10))
            .build()
    private val gson = Gson()

    @Volatile private var token: String? = null

    val userId: String by lazy { me().get("id").asString }

    fun login(): String {
        val body = gson.toJson(mapOf("username" to username, "password" to password))
        val response = send("POST", "/login", body, authorized = false)
        val user = JsonParser.parseString(response).asJsonObject.getAsJsonObject("user")
        val newToken = (user.get("accessToken") ?: user.get("token")).asString
        token = newToken
        return newToken
    }

    fun me(): JsonObject = JsonParser.parseString(get("/api/me")).asJsonObject

    fun progress(bookId: String): ServerProgress? =
        try {
            parseProgress(JsonParser.parseString(get("/api/me/progress/$bookId")).asJsonObject)
        } catch (e: HttpError) {
            if (e.status == 404) null else throw e
        }

    fun allProgress(): List<ServerProgress> =
        me().getAsJsonArray("mediaProgress").map { parseProgress(it.asJsonObject) }

    /** Writes a book's progress the way another client would (a PATCH, stamped by the server unless [lastUpdate]). */
    fun setProgress(
        bookId: String,
        currentTime: Double,
        duration: Double? = null,
        isFinished: Boolean = false,
        lastUpdate: Long? = null,
    ) {
        val payload =
            buildMap<String, Any> {
                put("currentTime", currentTime)
                duration?.let { put("duration", it) }
                if (duration != null && duration > 0) put("progress", currentTime / duration)
                put("isFinished", isFinished)
                lastUpdate?.let { put("lastUpdate", it) }
            }
        send("PATCH", "/api/me/progress/$bookId", gson.toJson(payload))
    }

    /** Removes the listener's record of a book, as the web client's "Discard progress" does. */
    fun deleteProgress(bookId: String) {
        val record = progress(bookId) ?: return
        send("DELETE", "/api/me/progress/${record.id}", null)
    }

    fun book(bookId: String): Book {
        val item = JsonParser.parseString(get("/api/items/$bookId?expanded=1")).asJsonObject
        val media = item.getAsJsonObject("media")
        val tracks =
            media.getAsJsonArray("tracks").map {
                val track = it.asJsonObject
                Book.Track(track.get("startOffset").asDouble, track.get("duration").asDouble)
            }
        val chapters =
            media.getAsJsonArray("chapters").map {
                val chapter = it.asJsonObject
                Book.Chapter(chapter.get("start").asDouble, chapter.get("end").asDouble, chapter.get("title").asString)
            }
        return Book(
            id = item.get("id").asString,
            libraryId = item.get("libraryId").asString,
            title = media.getAsJsonObject("metadata").get("title").asString,
            durationSeconds = media.get("duration").asDouble,
            tracks = tracks,
            chapters = chapters,
        )
    }

    /** The books whose title is [title] exactly, across the libraries the listener sees. */
    fun findBooks(title: String): List<Book> {
        val libraries = JsonParser.parseString(get("/api/libraries")).asJsonObject.getAsJsonArray("libraries")
        return libraries
            .map { it.asJsonObject }
            .filter { it.get("mediaType").asString == "book" }
            .flatMap { library ->
                val items = get("/api/libraries/${library.get("id").asString}/items?limit=0&minified=1")
                JsonParser
                    .parseString(items)
                    .asJsonObject
                    .getAsJsonArray("results")
                    .map { it.asJsonObject }
                    .filter {
                        it
                            .getAsJsonObject("media")
                            .getAsJsonObject("metadata")
                            .get("title")
                            .asString == title
                    }.map { it.get("id").asString }
            }.distinct()
            .map(::book)
    }

    fun bookmarks(bookId: String): List<ServerBookmark> =
        me()
            .getAsJsonArray("bookmarks")
            .map { it.asJsonObject }
            .filter { it.get("libraryItemId").asString == bookId }
            .map {
                ServerBookmark(
                    it.get("time").asDouble,
                    it.get("title").asString,
                    it.get("createdAt")?.asLong ?: 0L,
                )
            }

    fun addBookmark(
        bookId: String,
        time: Double,
        title: String,
    ) {
        send("POST", "/api/me/item/$bookId/bookmark", gson.toJson(mapOf("time" to time, "title" to title)))
    }

    fun deleteBookmarks(bookId: String) {
        bookmarks(bookId).forEach { bookmark ->
            val time = if (bookmark.time % 1.0 == 0.0) bookmark.time.toLong().toString() else bookmark.time.toString()
            send("DELETE", "/api/me/item/$bookId/bookmark/$time", null)
        }
    }

    /** The listener's listening sessions on the server, newest first: the web client's, and any app that opens one. */
    fun listeningSessions(): List<JsonObject> =
        JsonParser
            .parseString(get("/api/me/listening-sessions?itemsPerPage=50"))
            .asJsonObject
            .getAsJsonArray("sessions")
            .map { it.asJsonObject }

    /** Creates [user] with [userPassword] when missing; this server's account must be an admin. */
    fun ensureUser(
        user: String,
        userPassword: String,
    ) {
        val users = JsonParser.parseString(get("/api/users")).asJsonObject.getAsJsonArray("users")
        if (users.any { it.asJsonObject.get("username").asString == user }) return
        send(
            "POST",
            "/api/users",
            gson.toJson(mapOf("username" to user, "password" to userPassword, "type" to "user", "isActive" to true)),
        )
    }

    fun get(path: String): String = send("GET", path, null)

    private fun send(
        method: String,
        path: String,
        body: String?,
        authorized: Boolean = true,
        retried: Boolean = false,
    ): String {
        if (authorized && token == null) login()
        val request =
            HttpRequest
                .newBuilder(URI.create(baseUrl + path))
                .timeout(Duration.ofSeconds(30))
                .header("Content-Type", "application/json")
                .apply { if (authorized) header("Authorization", "Bearer $token") }
                .method(
                    method,
                    body?.let { HttpRequest.BodyPublishers.ofString(it) } ?: HttpRequest.BodyPublishers.noBody(),
                ).build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofString())
        if (response.statusCode() == 401 && authorized && !retried) {
            login()
            return send(method, path, body, authorized, retried = true)
        }
        if (response.statusCode() !in 200..299) {
            throw HttpError(
                response.statusCode(),
                "$method $path: HTTP ${response.statusCode()} ${response.body().take(200)}",
            )
        }
        return response.body()
    }

    private fun parseProgress(json: JsonObject): ServerProgress =
        ServerProgress(
            id = json.get("id").asString,
            currentTime = json.get("currentTime")?.takeUnless { it.isJsonNull }?.asDouble ?: 0.0,
            duration = json.get("duration")?.takeUnless { it.isJsonNull }?.asDouble ?: 0.0,
            progress = json.get("progress")?.takeUnless { it.isJsonNull }?.asDouble ?: 0.0,
            isFinished = json.get("isFinished")?.asBoolean ?: false,
            lastUpdate = json.get("lastUpdate")?.asLong ?: 0L,
            finishedAt = json.get("finishedAt")?.takeUnless { it.isJsonNull }?.asLong,
            hideFromContinueListening = json.get("hideFromContinueListening")?.asBoolean ?: false,
        )
}
