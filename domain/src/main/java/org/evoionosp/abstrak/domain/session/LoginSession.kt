package org.evoionosp.abstrak.domain.session

data class LoginSession(
    val accessToken: String,
    val refreshToken: String?,
    val userId: String?,
    val username: String,
    val baseUrl: String,
    val accessTokenExpiresAtEpochSeconds: Long? = null,
    /** A new id for every sign-in, kept through token refreshes; empty for an older session. */
    val signInId: String = "",
) {
    fun isValid(): Boolean = accessToken.isNotBlank() && username.isNotBlank() && baseUrl.isNotBlank()

    /** The account, apart from its tokens: the server and the user. */
    val accountKey: String
        get() = "${baseUrl.trim().trimEnd(
            '/',
        ).lowercase()}|${userId?.trim()?.takeIf { it.isNotEmpty() } ?: username.trim().lowercase()}"

    /**
     * This sign-in, apart from its tokens: work checks it before it acts, so it never acts for a later sign-in.
     * A session without a [signInId] counts as its account.
     */
    val signInKey: String
        get() = signInId.ifEmpty { accountKey }

    fun isAccessTokenExpired(
        nowEpochSeconds: Long,
        skewSeconds: Long = DEFAULT_EXPIRY_SKEW_SECONDS,
    ): Boolean {
        val expiresAt = accessTokenExpiresAtEpochSeconds ?: return false
        return nowEpochSeconds >= expiresAt - skewSeconds
    }

    companion object {
        const val DEFAULT_EXPIRY_SKEW_SECONDS = 60L
    }
}
