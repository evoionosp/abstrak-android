package org.evoionosp.abstrak.domain.session

data class LoginSession(
    val accessToken: String,
    val refreshToken: String?,
    val userId: String?,
    val username: String,
    val baseUrl: String,
    val accessTokenExpiresAtEpochSeconds: Long? = null,
    /**
     * Which sign-in this is: a new id every time someone signs in, kept through token refreshes
     * (a refresh copies the session). Empty for a session saved before sign-ins had one.
     */
    val signInId: String = "",
) {
    fun isValid(): Boolean = accessToken.isNotBlank() && username.isNotBlank() && baseUrl.isNotBlank()

    /**
     * Which account this is, apart from its tokens: the server and the user. It stays the same
     * across token refreshes and changes with a sign-in to another account or server.
     */
    val accountKey: String
        get() = "${baseUrl.trim().trimEnd(
            '/',
        ).lowercase()}|${userId?.trim()?.takeIf { it.isNotEmpty() } ?: username.trim().lowercase()}"

    /**
     * This sign-in, apart from its tokens: what a request, a worker or a delayed action is checked
     * against before it acts, so work begun before a logout or another sign-in, even to the same
     * account, doesn't act for the one after it. A session without a [signInId] counts as its account.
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
