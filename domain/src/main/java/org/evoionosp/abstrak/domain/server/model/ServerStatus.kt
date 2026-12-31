package org.evoionosp.abstrak.domain.server.model

data class ServerStatus(
    val app: String,
    val serverVersion: String,
    val language: String,
    val authLoginCustomMessage: String,
)
