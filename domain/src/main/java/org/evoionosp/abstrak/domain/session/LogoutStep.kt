package org.evoionosp.abstrak.domain.session

enum class LogoutStep {
    STOP_PLAYBACK,
    SEND_BOOKMARKS,
    CLEAR_SESSION,
    DELETE_DOWNLOADS,
    CLEAR_COVER_ART_CACHE,
    CLEAR_CATALOG_CACHE,
}
