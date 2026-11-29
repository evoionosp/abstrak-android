package org.evoionosp.abstrak.data.bookmark.remote

import java.math.BigDecimal

/**
 * A bookmark's second as the server wants it in a URL path: the server compares it with the stored
 * number exactly, so it is written in full, without a trailing ".0" or an exponent.
 */
internal fun bookmarkTimePathValue(timeSeconds: Double): String =
    BigDecimal.valueOf(timeSeconds).stripTrailingZeros().toPlainString()
