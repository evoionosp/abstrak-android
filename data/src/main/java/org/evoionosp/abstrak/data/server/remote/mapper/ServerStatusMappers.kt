package org.evoionosp.abstrak.data.server.remote.mapper
import org.evoionosp.abstrak.data.server.remote.dto.ServerStatusResponseDto
import org.evoionosp.abstrak.domain.server.model.ServerStatus

internal fun ServerStatusResponseDto.toDomain(): ServerStatus =
    ServerStatus(
        app = app.orEmpty(),
        serverVersion = serverVersion.orEmpty(),
        language = language.orEmpty(),
        authLoginCustomMessage = authFormData?.authLoginCustomMessage.orEmpty(),
    )
