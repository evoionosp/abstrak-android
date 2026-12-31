package org.evoionosp.abstrak.presentation.navigation

import org.evoionosp.abstrak.presentation.bookdetails.BOOK_DETAILS_ARG_AUDIOBOOK_ID
import org.evoionosp.abstrak.presentation.bookdetails.BOOK_DETAILS_ARG_LIBRARY_ID

internal enum class AppRoute(
    val route: String,
) {
    Auth("auth"),
    Home("home"),
    Library("library"),
    Search("search"),
    Downloads("downloads"),
    Stats("stats"),
    CatalogError("catalog_error"),
    Preferences("preferences"),
    Profile("profile"),
    Appearance("appearance"),
    NowPlayingSettings("now_playing_settings"),
    ServerConnection("server_connection"),
    StorageDownloads("storage_downloads"),
    ReportBug("report_bug"),
    BookDetails("book_details/{$BOOK_DETAILS_ARG_LIBRARY_ID}/{$BOOK_DETAILS_ARG_AUDIOBOOK_ID}"),
}

internal fun bookDetailsRoute(
    libraryId: String,
    audiobookId: String,
): String = "book_details/$libraryId/$audiobookId"
