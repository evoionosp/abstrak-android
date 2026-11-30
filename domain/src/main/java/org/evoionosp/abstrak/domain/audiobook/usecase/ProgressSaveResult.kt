package org.evoionosp.abstrak.domain.audiobook.usecase

enum class ProgressSaveResult {
    /** The server has it. */
    SAVED,

    /** It waits on the device until the server can be reached. */
    QUEUED,

    /** Nothing was kept: signed out, a replaced sign-in, a newer save made first, or turned down for good. */
    NOT_SAVED,
}
