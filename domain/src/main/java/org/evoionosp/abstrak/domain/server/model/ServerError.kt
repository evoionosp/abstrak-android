package org.evoionosp.abstrak.domain.server.model

enum class ServerError {
    INVALID_BASE_URL,

    /** No connection: the device is offline, or offline mode is on. */
    NETWORK,

    /** The device is online, but the server refused the connection or didn't answer in time. */
    SERVER_UNREACHABLE,

    /** Android 17 holds the request back: the server is on the local network, and the app may not reach it. */
    LOCAL_NETWORK_ACCESS,
    SERVER_NOT_FOUND,
    HTTP,
    PING_FAILED,
    HEALTHCHECK_FAILED,
    HEALTHCHECK_UNEXPECTED,
    UNKNOWN,
}
