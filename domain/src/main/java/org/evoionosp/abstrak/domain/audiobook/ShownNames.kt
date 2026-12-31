package org.evoionosp.abstrak.domain.audiobook

/** Names as the app shows them: the server's, or what stands in for one it doesn't have, in the phone's language. */
interface ShownNames {
    fun title(title: String?): String

    fun author(author: String?): String

    /** [index] is the chapter's place in the book, from 0. */
    fun chapter(
        title: String?,
        index: Int,
    ): String

    /** [index] is the audio file's place in the book, from 0. */
    fun track(
        title: String?,
        index: Int,
    ): String
}
