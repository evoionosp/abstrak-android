package org.evoionosp.abstrak.domain.session

enum class LogoutStep {
    STOP_PLAYBACK,
    SEND_BOOKMARKS,
    SEND_LISTENING,
    CLEAR_SESSION,
    DELETE_DOWNLOADS,
    CLEAR_COVER_ART_CACHE,
    CLEAR_CATALOG_CACHE,

    /** Forgetting the last book, which the app would bring back after it restarts. */
    FORGET_LAST_BOOK,

    /** Forgetting whose the local data was ([SessionStore.dataOwner]), once it's all gone. */
    FORGET_DATA_OWNER,
}
