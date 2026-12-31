package org.evoionosp.abstrak.data.download.remote
import android.util.Log
import java.io.File
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.SocketPolicy
import org.evoionosp.abstrak.data.network.LocalNetworkAccessException
import org.evoionosp.abstrak.data.test.CapturingTree
import org.evoionosp.abstrak.data.test.MockWebServerRule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import timber.log.Timber

class RemoteFileDownloaderTest {
    @get:Rule
    val server = MockWebServerRule()

    @get:Rule
    val tempDir = TemporaryFolder()
    private lateinit var downloader: RemoteFileDownloader
    private lateinit var destFile: File

    @Before
    fun setUp() {
        downloader = RemoteFileDownloader(OkHttpClient(), Dispatchers.IO)
        destFile = File(tempDir.root, "track_0.part")
    }

    @Test
    fun `writes the body and reports completion with total`() =
        runBlocking {
            val body = "audio-bytes-".repeat(200)
            server.enqueuePlainText(200, body)
            val progress = mutableListOf<Pair<Long, Long?>>()
            val outcome =
                downloader.download(
                    url = server.baseUrl() + "file",
                    destFile = destFile,
                    accessToken = "tok-123",
                    onProgress = { bytes, total -> progress += bytes to total },
                )
            assertEquals(
                DownloadOutcome.Success(body.length.toLong(), body.length.toLong(), resumed = false),
                outcome,
            )
            assertEquals(body, destFile.readText())
            assertEquals(body.length.toLong() to body.length.toLong(), progress.last())
        }

    @Test
    fun `a file that can't be written is a storage failure, logged as a warning, not the network`() =
        runBlocking {
            server.enqueuePlainText(200, "audio-bytes")
            val logged = CapturingTree().also(Timber::plant)
            try {
                val notAFolder = tempDir.newFile("downloads")
                val outcome =
                    downloader.download(
                        url = server.baseUrl() + "file",
                        destFile = File(notAFolder, "track_0.part"),
                        accessToken = "tok",
                        onProgress = { _, _ -> },
                    )
                assertEquals(DownloadOutcome.Failed(DownloadError.Storage), outcome)
                val warning = logged.entries.single()
                assertEquals(Log.WARN, warning.priority)
                assertTrue(warning.message.startsWith("A download couldn't be written to storage (StorageWriteException caused by "))
                assertNull(warning.throwable)
            } finally {
                Timber.uproot(logged)
            }
        }

    @Test
    fun `drops the part when another writer touched it`() =
        runBlocking {
            server.enqueuePlainText(200, "audio-bytes-".repeat(200))
            val outcome =
                downloader.download(
                    url = server.baseUrl() + "file",
                    destFile = destFile,
                    accessToken = "tok",
                    onProgress = { _, _ -> destFile.appendText("x") },
                )
            assertEquals(DownloadOutcome.Failed(DownloadError.Network), outcome)
            assertFalse(destFile.exists())
        }

    @Test
    fun `sends the bearer token and identity encoding`() =
        runBlocking {
            server.enqueuePlainText(200, "data")
            downloader.download(
                url = server.baseUrl() + "file",
                destFile = destFile,
                accessToken = "tok-123",
                onProgress = { _, _ -> },
            )
            val request = server.takeRequest()
            assertEquals("Bearer tok-123", request.getHeader("Authorization"))
            assertEquals("identity", request.getHeader("Accept-Encoding"))
        }

    @Test
    fun `reports response validators`() =
        runBlocking {
            server.server.enqueue(
                MockResponse()
                    .setResponseCode(200)
                    .setBody("data")
                    .addHeader("ETag", "\"v1\"")
                    .addHeader("Last-Modified", "Tue, 01 Jan 2030 00:00:00 GMT"),
            )
            val seen = mutableListOf<Pair<String?, String?>>()
            downloader.download(
                url = server.baseUrl() + "file",
                destFile = destFile,
                accessToken = "tok",
                onProgress = { _, _ -> },
                onHeaders = { etag, lastModified -> seen += etag to lastModified },
            )
            assertEquals(listOf("\"v1\"" to "Tue, 01 Jan 2030 00:00:00 GMT"), seen)
        }

    @Test
    fun `resumes from existing bytes on 206`() =
        runBlocking {
            destFile.writeText("HEAD-")
            server.server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setBody("ABCDE")
                    .addHeader("Content-Range", "bytes 5-9/10"),
            )
            val progress = mutableListOf<Pair<Long, Long?>>()
            val outcome =
                downloader.download(
                    url = server.baseUrl() + "file",
                    destFile = destFile,
                    accessToken = "tok",
                    onProgress = { bytes, total -> progress += bytes to total },
                )
            assertEquals(DownloadOutcome.Success(10L, 10L, resumed = true), outcome)
            assertEquals("HEAD-ABCDE", destFile.readText())
            assertEquals("bytes=5-", server.takeRequest().getHeader("Range"))
        }

    @Test
    fun `resume sends If-Range from stored validators`() =
        runBlocking {
            destFile.writeText("HEAD-")
            server.server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setBody("ABCDE")
                    .addHeader("Content-Range", "bytes 5-9/10"),
            )
            downloader.download(
                url = server.baseUrl() + "file",
                destFile = destFile,
                accessToken = "tok",
                resumeValidators = ResumeValidators("\"v1\"", "Tue, 01 Jan 2030 00:00:00 GMT"),
                onProgress = { _, _ -> },
            )
            assertEquals("\"v1\"", server.takeRequest().getHeader("If-Range"))
        }

    @Test
    fun `resume falls back to Last-Modified for If-Range`() =
        runBlocking {
            destFile.writeText("HEAD-")
            server.server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setBody("ABCDE")
                    .addHeader("Content-Range", "bytes 5-9/10"),
            )
            downloader.download(
                url = server.baseUrl() + "file",
                destFile = destFile,
                accessToken = "tok",
                resumeValidators = ResumeValidators(null, "Tue, 01 Jan 2030 00:00:00 GMT"),
                onProgress = { _, _ -> },
            )
            assertEquals("Tue, 01 Jan 2030 00:00:00 GMT", server.takeRequest().getHeader("If-Range"))
        }

    @Test
    fun `resume uses Last-Modified when the ETag is weak`() =
        runBlocking {
            destFile.writeText("HEAD-")
            server.server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setBody("ABCDE")
                    .addHeader("Content-Range", "bytes 5-9/10"),
            )
            downloader.download(
                url = server.baseUrl() + "file",
                destFile = destFile,
                accessToken = "tok",
                resumeValidators = ResumeValidators("W/\"v1\"", "Tue, 01 Jan 2030 00:00:00 GMT"),
                onProgress = { _, _ -> },
            )
            assertEquals("Tue, 01 Jan 2030 00:00:00 GMT", server.takeRequest().getHeader("If-Range"))
        }

    @Test
    fun `resume omits If-Range for a lone weak ETag`() =
        runBlocking {
            destFile.writeText("HEAD-")
            server.server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setBody("ABCDE")
                    .addHeader("Content-Range", "bytes 5-9/10"),
            )
            downloader.download(
                url = server.baseUrl() + "file",
                destFile = destFile,
                accessToken = "tok",
                resumeValidators = ResumeValidators("W/\"v1\"", null),
                onProgress = { _, _ -> },
            )
            val request = server.takeRequest()
            assertEquals("bytes=5-", request.getHeader("Range"))
            assertNull(request.getHeader("If-Range"))
        }

    @Test
    fun `discards the old part before reporting validators from a full response`() =
        runBlocking {
            destFile.writeText("OLD!!")
            server.server.enqueue(MockResponse().setBody("NEW").addHeader("ETag", "\"v2\""))
            val outcome =
                downloader.download(
                    url = server.baseUrl() + "file",
                    destFile = destFile,
                    accessToken = "tok",
                    resumeValidators = ResumeValidators("\"v1\"", null),
                    onProgress = { _, _ -> },
                    onHeaders = { tag, _ ->
                        assertEquals("\"v2\"", tag)
                        assertEquals(0L, destFile.length())
                    },
                )
            assertEquals(DownloadOutcome.Success(3, 3, resumed = false), outcome)
            assertEquals("NEW", destFile.readText())
        }

    @Test
    fun `does not report validators from a rejected range`() =
        runBlocking {
            destFile.writeText("HEAD-")
            server.server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setBody("ABCDE")
                    .addHeader("Content-Range", "bytes 5-9/10")
                    .addHeader("ETag", "\"rejected\""),
            )
            server.server.enqueue(MockResponse().setBody("FRESH").addHeader("ETag", "\"fresh\""))
            val seen = mutableListOf<String?>()
            downloader.download(
                url = server.baseUrl() + "file",
                destFile = destFile,
                accessToken = "tok",
                resumeValidators = ResumeValidators("\"v1\"", null),
                onProgress = { _, _ -> },
                onHeaders = { tag, _ -> seen += tag },
            )
            assertEquals(listOf("\"fresh\""), seen)
            assertEquals("FRESH", destFile.readText())
        }

    @Test
    fun `restarts when the server ignores range`() =
        runBlocking {
            destFile.writeText("STALE")
            val body = "FRESH-FULL"
            server.enqueuePlainText(200, body)
            val outcome =
                downloader.download(
                    url = server.baseUrl() + "file",
                    destFile = destFile,
                    accessToken = "tok",
                    onProgress = { _, _ -> },
                )
            assertEquals(
                DownloadOutcome.Success(body.length.toLong(), body.length.toLong(), resumed = false),
                outcome,
            )
            assertEquals(body, destFile.readText())
        }

    @Test
    fun `restarts once when the 206 starts at the wrong offset`() =
        runBlocking {
            destFile.writeText("HEAD-")
            server.server.enqueue(
                MockResponse()
                    .setResponseCode(206)
                    .setBody("WRONG")
                    .addHeader("Content-Range", "bytes 0-4/10"),
            )
            server.enqueuePlainText(200, "FRESH-FULL")
            val outcome =
                downloader.download(
                    url = server.baseUrl() + "file",
                    destFile = destFile,
                    accessToken = "tok",
                    onProgress = { _, _ -> },
                )
            assertEquals(
                DownloadOutcome.Success(10L, 10L, resumed = false),
                outcome,
            )
            assertEquals("FRESH-FULL", destFile.readText())
            assertEquals(2, server.server.requestCount)
            assertEquals("bytes=5-", server.takeRequest().getHeader("Range"))
            assertNull(server.takeRequest().getHeader("Range"))
        }

    @Test
    fun `maps status errors`() =
        runBlocking {
            server.enqueuePlainText(404, "gone")
            assertEquals(
                DownloadOutcome.Failed(DownloadError.Http(404)),
                downloader.download(
                    url = server.baseUrl() + "a",
                    destFile = destFile,
                    accessToken = "tok",
                    onProgress = { _, _ -> },
                ),
            )
            server.enqueuePlainText(401, "nope")
            assertEquals(
                DownloadOutcome.Failed(DownloadError.Auth),
                downloader.download(
                    url = server.baseUrl() + "b",
                    destFile = destFile,
                    accessToken = "tok",
                    onProgress = { _, _ -> },
                ),
            )
            server.enqueuePlainText(403, "nope")
            assertEquals(
                DownloadOutcome.Failed(DownloadError.Forbidden),
                downloader.download(
                    url = server.baseUrl() + "c",
                    destFile = destFile,
                    accessToken = "tok",
                    onProgress = { _, _ -> },
                ),
            )
            server.enqueuePlainText(500, "boom")
            assertEquals(
                DownloadOutcome.Failed(DownloadError.Http(500)),
                downloader.download(
                    url = server.baseUrl() + "d",
                    destFile = destFile,
                    accessToken = "tok",
                    onProgress = { _, _ -> },
                ),
            )
        }

    @Test
    fun `losing permission before the full request leaves the partial intact`() =
        runBlocking {
            destFile.writeText("HEAD-")
            server.server.enqueue(MockResponse().setResponseCode(416).addHeader("Content-Range", "bytes */5"))
            val client =
                OkHttpClient
                    .Builder()
                    .addInterceptor { chain ->
                        if (chain.request().header("Range") == null) throw LocalNetworkAccessException()
                        chain.proceed(chain.request())
                    }.build()
            val outcome =
                RemoteFileDownloader(client, Dispatchers.IO).download(
                    url = server.baseUrl() + "file",
                    destFile = destFile,
                    accessToken = "tok",
                    onProgress = { _, _ -> },
                )
            assertEquals(DownloadOutcome.Failed(DownloadError.LocalNetworkBlocked), outcome)
            assertEquals("HEAD-", destFile.readText())
        }

    @Test
    fun `a same-length 416 without identity evidence downloads the whole file`() =
        runBlocking {
            destFile.writeText("STALE")
            server.server.enqueue(MockResponse().setResponseCode(416).addHeader("Content-Range", "bytes */5"))
            server.enqueuePlainText(200, "FRESH")
            val outcome =
                downloader.download(
                    url = server.baseUrl() + "file",
                    destFile = destFile,
                    accessToken = "tok",
                    resumeValidators = ResumeValidators("\"v1\"", null),
                    onProgress = { _, _ -> },
                )
            assertEquals(DownloadOutcome.Success(5L, 5L, resumed = false), outcome)
            assertEquals("FRESH", destFile.readText())
            assertEquals("bytes=5-", server.takeRequest().getHeader("Range"))
            assertNull(server.takeRequest().getHeader("Range"))
        }

    @Test
    fun `treats matching 416 as already complete`() =
        runBlocking {
            destFile.writeText("DONE!")
            server.server.enqueue(
                MockResponse()
                    .setResponseCode(416)
                    .addHeader("Content-Range", "bytes */5")
                    .addHeader("ETag", "\"same\""),
            )
            val outcome =
                downloader.download(
                    url = server.baseUrl() + "file",
                    destFile = destFile,
                    accessToken = "tok",
                    resumeValidators = ResumeValidators("\"same\"", null),
                    onProgress = { _, _ -> },
                )
            assertEquals(DownloadOutcome.Success(5L, 5L, resumed = true), outcome)
            assertEquals("DONE!", destFile.readText())
        }

    @Test
    fun `a file dated but without a tag is complete when a 416 confirms its date`() =
        runBlocking {
            destFile.writeText("DONE!")
            val date = "Tue, 01 Dec 2026 10:00:00 GMT"
            server.server.enqueue(
                MockResponse()
                    .setResponseCode(416)
                    .addHeader("Content-Range", "bytes */5")
                    .addHeader("Last-Modified", date),
            )
            val outcome =
                downloader.download(
                    url = server.baseUrl() + "file",
                    destFile = destFile,
                    accessToken = "tok",
                    resumeValidators = ResumeValidators(null, date),
                    onProgress = { _, _ -> },
                )
            assertEquals(DownloadOutcome.Success(5L, 5L, resumed = true), outcome)
            assertEquals(date, server.takeRequest().getHeader("If-Range"))
        }

    @Test
    fun `an address that can't be asked for fails the download`() =
        runBlocking {
            val outcome = downloader.download(url = "no address", destFile = destFile, accessToken = "tok", onProgress = { _, _ -> })
            assertEquals(DownloadOutcome.Failed(DownloadError.Network), outcome)
        }

    @Test
    fun `restarts once on 416 size mismatch`() =
        runBlocking {
            destFile.writeText("TOOLONGDATA")
            server.server.enqueue(
                MockResponse()
                    .setResponseCode(416)
                    .addHeader("Content-Range", "bytes */5"),
            )
            server.enqueuePlainText(200, "FRESH")
            val outcome =
                downloader.download(
                    url = server.baseUrl() + "file",
                    destFile = destFile,
                    accessToken = "tok",
                    onProgress = { _, _ -> },
                )
            assertEquals(DownloadOutcome.Success(5L, 5L, resumed = false), outcome)
            assertEquals("FRESH", destFile.readText())
            assertEquals(2, server.server.requestCount)
        }

    @Test
    fun `maps connection failure to Network`() =
        runBlocking {
            val outcome =
                downloader.download(
                    url = "http://127.0.0.1:9/file",
                    destFile = destFile,
                    accessToken = "tok",
                    onProgress = { _, _ -> },
                )
            assertEquals(DownloadOutcome.Failed(DownloadError.Network), outcome)
        }

    @Test
    fun `maps mid-stream disconnect to Network and keeps the part`() =
        runBlocking {
            server.server.enqueue(
                MockResponse()
                    .setBody("audio-bytes-".repeat(20_000))
                    .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY),
            )
            val outcome =
                downloader.download(
                    url = server.baseUrl() + "file",
                    destFile = destFile,
                    accessToken = "tok",
                    onProgress = { _, _ -> },
                )
            assertEquals(DownloadOutcome.Failed(DownloadError.Network), outcome)
            assertTrue(destFile.exists())
        }

    @Test
    fun `stalled read aborts promptly on cancellation`() =
        runBlocking {
            val serverSocket = ServerSocket(0)
            serverSocket.soTimeout = 15_000
            val gate = CountDownLatch(1)
            val serverJob =
                async(Dispatchers.IO) {
                    runCatching {
                        serverSocket.accept().use { socket ->
                            val reader = socket.getInputStream().bufferedReader()
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                            }
                            val head = "B".repeat(16_384)
                            val header =
                                "HTTP/1.1 200 OK\r\n" +
                                    "Content-Type: application/octet-stream\r\n" +
                                    "Content-Length: 32768\r\n" +
                                    "Connection: close\r\n\r\n"
                            val out = socket.getOutputStream()
                            out.write(header.toByteArray())
                            out.write(head.toByteArray())
                            out.flush()
                            gate.await(30, TimeUnit.SECONDS)
                        }
                    }
                }
            try {
                val stalledDownloader =
                    RemoteFileDownloader(
                        OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build(),
                        Dispatchers.IO,
                    )
                val run =
                    async(Dispatchers.IO) {
                        stalledDownloader.download(
                            url = "http://127.0.0.1:${serverSocket.localPort}/file",
                            destFile = destFile,
                            accessToken = "tok",
                            onProgress = { _, _ -> },
                        )
                    }
                withTimeout(15_000) {
                    while (destFile.length() < 100) delay(25)
                }
                run.cancel()
                try {
                    withTimeout(15_000) { run.await() }
                    fail("expected the stalled download to throw CancellationException")
                } catch (timeout: TimeoutCancellationException) {
                    throw timeout
                } catch (cancelled: CancellationException) {
                }
                assertTrue(destFile.exists())
            } finally {
                gate.countDown()
                runCatching { serverSocket.close() }
                withTimeout(15_000) { serverJob.join() }
            }
        }
}
