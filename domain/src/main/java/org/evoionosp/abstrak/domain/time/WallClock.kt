package org.evoionosp.abstrak.domain.time

fun interface WallClock {
    fun nowMillis(): Long

    companion object {
        val System: WallClock = WallClock { java.lang.System.currentTimeMillis() }
    }
}
