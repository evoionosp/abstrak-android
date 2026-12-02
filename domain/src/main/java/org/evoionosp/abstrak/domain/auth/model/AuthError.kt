package org.evoionosp.abstrak.domain.auth.model

enum class AuthError {
    INVALID_BASE_URL,

    /** No connection: the device is offline, or offline mode is on. */
    NETWORK,

    /** The device is online, but the server refused the connection or didn't answer in time. */
    SERVER_UNREACHABLE,
    HTTP,
    UNEXPECTED,
}
