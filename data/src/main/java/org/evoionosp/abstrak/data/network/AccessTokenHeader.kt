package org.evoionosp.abstrak.data.network

import okhttp3.Request

internal const val AUTHORIZATION_HEADER = "Authorization"

private const val BEARER_PREFIX = "Bearer "

/** What the [AUTHORIZATION_HEADER] says to send [accessToken]; nothing else writes it. */
internal fun bearer(accessToken: String): String = BEARER_PREFIX + accessToken

/** The access token this request was sent with, if any. */
internal val Request.accessToken: String?
    get() =
        header(AUTHORIZATION_HEADER)
            ?.removePrefix(BEARER_PREFIX)
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
