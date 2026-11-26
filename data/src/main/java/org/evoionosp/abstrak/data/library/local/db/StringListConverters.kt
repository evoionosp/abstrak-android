package org.evoionosp.abstrak.data.library.local.db

import androidx.room.TypeConverter

/** Short lists of names (narrators, genres) kept in one column, one per line. */
class StringListConverters {
    @TypeConverter
    fun fromList(values: List<String>): String = values.joinToString(SEPARATOR)

    @TypeConverter
    fun toList(value: String): List<String> = if (value.isEmpty()) emptyList() else value.split(SEPARATOR)

    private companion object {
        const val SEPARATOR = "\n"
    }
}
