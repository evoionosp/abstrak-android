package org.evoionosp.abstrak.data.diagnostics
import java.time.ZoneId
import java.time.ZonedDateTime
import org.evoionosp.abstrak.domain.diagnostics.AppEnvironment
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DiagnosticsReportTest {
    private val environment =
        AppEnvironment(
            versionName = "0.1.1-play-release",
            versionCode = 101,
            androidRelease = "15",
            apiLevel = 35,
            manufacturer = "samsung",
            model = "SM-S918B",
            installer = "com.android.vending",
        )
    private val writtenAt = ZonedDateTime.of(2026, 11, 30, 23, 45, 1, 0, ZoneId.of("America/Los_Angeles"))

    @Test
    fun `the header gives the build, the device, the installer and the time`() {
        val lines = diagnosticsReport(environment, writtenAt, crashes = emptyList(), exits = emptyList(), log = "").lines()
        assertEquals(
            listOf(
                "Abstrak diagnostics",
                "App: 0.1.1-play-release (101)",
                "System: Android 15 (API 35)",
                "Device: samsung SM-S918B",
                "Installed by: com.android.vending",
                "Written: 2026-11-30 23:45:01.000 -08:00",
            ),
            lines.take(6),
        )
    }

    @Test
    fun `without crashes or log lines the report says so`() {
        val report =
            diagnosticsReport(environment.copy(installer = null), writtenAt, crashes = emptyList(), exits = emptyList(), log = " \n")
        assertTrue("Installed by: unknown" in report)
        assertEquals(3, Regex("None recorded\\.").findAll(report).count())
    }

    @Test
    fun `the crashes come first, newest first, then the earlier app exits, then the log lines`() {
        val report =
            diagnosticsReport(
                environment,
                writtenAt,
                crashes = listOf("Crashed: second\n", "Crashed: first\n"),
                exits = listOf("Ended: 2026-11-29 08:14:03.120 -08:00\nReason: ANR, the app stopped responding\n"),
                log =
                    "2026-11-30 23:40:12.345 -08:00 I PlaybackEventLog: Pause at track 2 at 754 s (USER_REQUEST)\n" +
                        "2026-11-30 23:40:13.000 -08:00 W PlaybackConnection: Playback of li_1 stopped\n",
            )
        val crashes = report.indexOf("Crashes, newest first")
        val second = report.indexOf("Crashed: second")
        val first = report.indexOf("Crashed: first")
        val exits = report.indexOf("Earlier app exits, newest first")
        val anr = report.indexOf("Reason: ANR, the app stopped responding")
        val log = report.indexOf("Recent app events, warnings and errors, oldest first")
        val event = report.indexOf("I PlaybackEventLog: Pause at track 2 at 754 s (USER_REQUEST)")
        val line = report.indexOf("W PlaybackConnection: Playback of li_1 stopped")
        assertTrue(
            crashes in 0 until second && second < first && first < exits && exits < anr && anr < log && log < event &&
                event < line,
        )
    }

    @Test
    fun `nothing private in the crashes or the log survives into the report`() {
        val jwt = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJ1c2VySWQiOiJ1c2VyMSIsInVzZXJuYW1lIjoicmVhZGVyIn0.c2lnbmF0dXJl"
        val log =
            """
            2026-11-30 23:40:12.345 -08:00 W AuthRepositoryImpl: GET https://abs.example.com/api/me failed
            2026-11-30 23:40:13.001 -08:00 E TokenAuthenticator: retried with $jwt
            2026-11-30 23:40:14.002 -08:00 E Interceptor: sent Authorization: Bearer $jwt
            2026-11-30 23:40:15.003 -08:00 W ProfileScreen: signed in as reader@example.org
            """.trimIndent()
        val crash = "Crashed: 2026-11-30 23:41:00.000 -08:00\njava.io.IOException: unexpected end of stream on http://192.168.1.10:13378/"
        val exit = "Ended: 2026-11-29 08:14:03.120 -08:00\nDescription: Input dispatching timed out on abs.example.com"
        val report = diagnosticsReport(environment, writtenAt, crashes = listOf(crash), exits = listOf(exit), log = log)
        listOf("abs.example.com", "https://", jwt, "eyJ", "Bearer eyJ", "reader@example.org", "192.168.1.10").forEach {
            assertFalse("\"$it\" survived", it in report)
        }
        assertTrue("W AuthRepositoryImpl: GET <server> failed" in report)
        assertTrue("E TokenAuthenticator: retried with <token>" in report)
        assertTrue("E Interceptor: sent Authorization: <secret>" in report)
        assertTrue("W ProfileScreen: signed in as <email>" in report)
        assertTrue("unexpected end of stream on <server>" in report)
        assertTrue("Input dispatching timed out on <server>" in report)
    }
}
