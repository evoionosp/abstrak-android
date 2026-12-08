package org.evoionosp.abstrak.domain.session

fun interface CoverArtCache {
    suspend fun clear()

    /** The cover at [coverUrl] as the device keeps it, never fetched; null when it has no copy. */
    suspend fun cachedCover(coverUrl: String): ByteArray? = null
}
