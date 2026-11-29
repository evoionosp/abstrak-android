package org.evoionosp.abstrak.presentation.library

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal object LibraryGridDefaults {
    /** A phone in portrait shows this many tiles a row, as it always has. */
    const val PHONE_COLUMNS = 3

    /** The narrowest a tile gets so that a narrow phone still shows [PHONE_COLUMNS]; a narrower window shows fewer. */
    val PhoneMinTileWidth = 80.dp

    /**
     * A wider window (landscape, a tablet, an unfolded phone) shows as many tiles a row as fit at
     * least this wide, so a book keeps about the size it has on a phone instead of growing with the
     * window.
     */
    val MinTileWidth = 112.dp
}

/**
 * How many tiles a row [availableWidth] wide holds, [spacing] apart: [LibraryGridDefaults.PHONE_COLUMNS]
 * on a phone, more as the width allows tiles of [LibraryGridDefaults.MinTileWidth], and fewer only in
 * a window too narrow for three readable tiles.
 */
internal fun libraryTileColumns(
    availableWidth: Dp,
    spacing: Dp,
): Int {
    fun fitting(tileWidth: Dp) = ((availableWidth + spacing) / (tileWidth + spacing)).toInt()
    val phone = fitting(LibraryGridDefaults.PhoneMinTileWidth).coerceAtMost(LibraryGridDefaults.PHONE_COLUMNS)
    return maxOf(phone, fitting(LibraryGridDefaults.MinTileWidth), 1)
}

/**
 * The Library's columns, [libraryTileColumns] of them for the width the grid has (not the
 * window's), sharing it equally; the first get the odd pixels. Headers and list rows span them all.
 */
internal object LibraryGridCells : GridCells {
    override fun Density.calculateCrossAxisCellSizes(
        availableSize: Int,
        spacing: Int,
    ): List<Int> {
        val count = libraryTileColumns(availableSize.toDp(), spacing.toDp())
        val cellsWidth = (availableSize - spacing * (count - 1)).coerceAtLeast(0)
        val cellWidth = cellsWidth / count
        val oddPixels = cellsWidth % count
        return List(count) { cellWidth + if (it < oddPixels) 1 else 0 }
    }
}
