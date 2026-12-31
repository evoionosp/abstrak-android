package org.evoionosp.abstrak.data.server.remote.mapper
import org.evoionosp.abstrak.data.server.remote.dto.AuthFormDataDto
import org.evoionosp.abstrak.data.server.remote.dto.ServerStatusResponseDto
import org.junit.Assert.assertEquals
import org.junit.Test

class ServerStatusMappersTest {
    @Test
    fun `toDomain maps all status fields`() {
        val status =
            ServerStatusResponseDto(
                app = "audiobookshelf",
                serverVersion = "2.0.0",
                language = "en",
                authFormData = AuthFormDataDto(authLoginCustomMessage = "Welcome"),
            ).toDomain()
        assertEquals("audiobookshelf", status.app)
        assertEquals("2.0.0", status.serverVersion)
        assertEquals("en", status.language)
        assertEquals("Welcome", status.authLoginCustomMessage)
    }

    @Test
    fun `toDomain defaults absent fields`() {
        val status = ServerStatusResponseDto().toDomain()
        assertEquals("", status.app)
        assertEquals("", status.serverVersion)
        assertEquals("", status.language)
        assertEquals("", status.authLoginCustomMessage)
    }
}
