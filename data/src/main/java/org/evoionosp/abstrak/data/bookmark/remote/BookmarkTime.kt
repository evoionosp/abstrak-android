package org.evoionosp.abstrak.data.bookmark.remote

import java.math.BigDecimal

/** The server compares this with the stored time exactly, so it has no trailing ".0" or exponent. */
internal fun bookmarkTimePathValue(timeSeconds: Double): String =
    BigDecimal.valueOf(timeSeconds).stripTrailingZeros().toPlainString()
