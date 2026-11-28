package org.evoionosp.abstrak.domain.session

data class LoginSession(
    val accessToken: String,
    val refreshToken: String?,
    val userId: String?,
    val username: String,
    val baseUrl: String,
    val accessTokenExpiresAtEpochSeconds: Long? = null,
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
