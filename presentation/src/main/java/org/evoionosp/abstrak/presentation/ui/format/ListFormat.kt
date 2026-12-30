package org.evoionosp.abstrak.presentation.ui.format
import android.icu.text.ListFormatter
import java.util.Locale

/** [items] as [locale] lists them: "one, two, and three". */
internal fun formatList(
    items: List<String>,
    locale: Locale,
): String = ListFormatter.getInstance(locale).format(items)
