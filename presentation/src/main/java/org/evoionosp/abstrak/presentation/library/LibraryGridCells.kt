package org.evoionosp.abstrak.presentation.library

import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal object LibraryGridDefaults {
    const val PHONE_COLUMNS = 3

    /** The narrowest a tile gets so that a narrow phone still shows [PHONE_COLUMNS]; a narrower window shows fewer. */
    val PhoneMinTileWidth = 80.dp

    /** Wider windows fit as many tiles this wide as they can, so books keep about their phone size. */
    val MinTileWidth = 112.dp
}

internal fun libraryTileColumns(
    availableWidth: Dp,
    spacing: Dp,
): Int {
    fun fitting(tileWidth: Dp) = ((availableWidth + spacing) / (tileWidth + spacing)).toInt()
    val phone = fitting(LibraryGridDefaults.PhoneMinTileWidth).coerceAtMost(LibraryGridDefaults.PHONE_COLUMNS)
    return maxOf(phone, fitting(LibraryGridDefaults.MinTileWidth), 1)
}

/** Columns for the width the grid has, not the window's; headers and list rows span them all. */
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
