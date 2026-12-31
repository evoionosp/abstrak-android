package org.evoionosp.abstrak.presentation.ui.stats

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.ui.format.formatCount
import org.evoionosp.abstrak.presentation.ui.format.formatTenths

/** [amount], such as "560 min", with its [number] large and its unit small beside it. */
@Composable
internal fun StatAmount(
    amount: String,
    number: String,
    color: Color,
    modifier: Modifier = Modifier,
    numberStyle: TextStyle = MaterialTheme.typography.displaySmall,
) {
    val unitStyle = MaterialTheme.typography.titleMedium
    val start = amount.indexOf(number)
    Text(
        text =
            buildAnnotatedString {
                append(amount)
                addStyle(SpanStyle(fontSize = unitStyle.fontSize, fontWeight = unitStyle.fontWeight), 0, amount.length)
                val large = SpanStyle(fontSize = numberStyle.fontSize, fontWeight = FontWeight.Bold)
                if (start >= 0) addStyle(large, start, start + number.length)
            },
        style = numberStyle,
        color = color,
        modifier = modifier,
    )
}

/** [minutes] as a [StatAmount], which TalkBack reads with the unit in full. */
@Composable
internal fun StatMinutes(
    minutes: Int,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val spoken = minutesDescription(minutes)
    val number = statCount(minutes.toLong())
    StatAmount(
        amount = stringResource(R.string.stats_minutes, number),
        number = number,
        color = color,
        modifier = modifier.semantics { contentDescription = spoken },
    )
}

@Composable
@ReadOnlyComposable
internal fun minutesDescription(minutes: Int): String =
    pluralStringResource(R.plurals.stats_minutes_desc, minutes, statCount(minutes.toLong()))

@Composable
@ReadOnlyComposable
internal fun statCount(count: Long): String = formatCount(count, LocalConfiguration.current.locales[0])

@Composable
@ReadOnlyComposable
internal fun statTenths(amount: Double): String = formatTenths(amount, LocalConfiguration.current.locales[0])
