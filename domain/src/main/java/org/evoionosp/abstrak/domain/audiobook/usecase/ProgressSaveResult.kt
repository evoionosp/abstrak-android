package org.evoionosp.abstrak.domain.audiobook.usecase

/** What became of a save of where a book is. */
enum class ProgressSaveResult {
    /** The server has it. */
    SAVED,

    /** It waits on the device until the server can be reached. */
    QUEUED,

    /**
     * Nothing was kept: no one is signed in, the save belongs to a sign-in since replaced, a save
     * read after it was made first, or the server turned it down for good.
     */
    NOT_SAVED,
}
