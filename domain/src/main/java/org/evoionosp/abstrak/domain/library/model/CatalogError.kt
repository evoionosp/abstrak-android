package org.evoionosp.abstrak.domain.library.model

enum class CatalogError {
    AUTH,
    NETWORK,

    /** Android 17 holds the request back: the server is on the local network, and the app may not reach it. */
    LOCAL_NETWORK_ACCESS,
    CONNECTIVITY_UNAVAILABLE,
    NO_AUDIOBOOK_LIBRARIES,
    NOT_FOUND,

    /** A progress answer predates a removal or belongs to a sign-in that has been replaced. */
    SUPERSEDED,
    UNKNOWN,
}
