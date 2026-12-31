package org.evoionosp.abstrak.playback

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import org.evoionosp.abstrak.domain.audiobook.ShownNames

/** [ShownNames] in the words of [context]'s language, for the notification, the bookmarks and the screens alike. */
class LocalizedNames
    @Inject
    constructor(
        @param:ApplicationContext private val context: Context,
    ) : ShownNames {
        override fun title(title: String?): String = title ?: context.getString(R.string.untitled_book)

        override fun author(author: String?): String = author ?: context.getString(R.string.unknown_author)

        override fun chapter(
            title: String?,
            index: Int,
        ): String = title ?: context.getString(R.string.numbered_chapter, index + 1)

        override fun track(
            title: String?,
            index: Int,
        ): String = title ?: context.getString(R.string.numbered_track, index + 1)
    }
