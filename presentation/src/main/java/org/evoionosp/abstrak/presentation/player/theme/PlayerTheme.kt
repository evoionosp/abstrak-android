package org.evoionosp.abstrak.presentation.player.theme
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import com.materialkolor.material3.ktx.animateColorScheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.evoionosp.abstrak.domain.audiobook.model.Audiobook
import org.evoionosp.abstrak.presentation.designsystem.theme.COLOR_SCHEME_ANIMATION_MILLIS
import org.evoionosp.abstrak.presentation.designsystem.theme.colorMode
import org.evoionosp.abstrak.presentation.ui.cover.coverColorScheme
import org.evoionosp.abstrak.presentation.ui.cover.rememberArtColors
import org.evoionosp.abstrak.presentation.ui.image.CoverArt
import org.evoionosp.abstrak.presentation.ui.image.rememberAuthorizedImageRequest

private const val PLAYER_TINT_BLEND = 0.38f

/**
 * The player's color scheme. With [themeFromCover] on it comes from the cover: MaterialKolor pulls
 * the cover's colors and generates a scheme from them at the app's contrast, on a card tinted
 * toward the cover. Otherwise it is the app's own scheme. Changes animate as the app's colors do.
 */
@Composable
internal fun rememberPlayerColorScheme(
    audiobook: Audiobook,
    themeFromCover: Boolean,
): ColorScheme {
    val colorMode = MaterialTheme.colorMode
    val appScheme = colorMode.settledScheme
    val art =
        rememberArtColors(
            rememberAuthorizedImageRequest(
                CoverArt(url = audiobook.coverUrl, title = audiobook.title, author = audiobook.author),
            ),
        )
    val coverScheme by produceState<ColorScheme?>(
        initialValue = null,
        art,
        themeFromCover,
        colorMode.isDark,
        colorMode.contrastLevel,
        colorMode.moonlessNight,
    ) {
        value =
            if (themeFromCover && art != null) {
                withContext(Dispatchers.Default) {
                    coverColorScheme(art, colorMode.isDark, colorMode.contrastLevel, isAmoled = colorMode.moonlessNight)
                }
            } else {
                null
            }
    }
    val target =
        remember(coverScheme, appScheme, art) {
            val scheme = coverScheme
            if (scheme == null || art == null) {
                appScheme
            } else {
                scheme.onPlayerCard(playerCardColor(appScheme.surface, art.dominant, PLAYER_TINT_BLEND))
            }
        }
    return animateColorScheme(target, animationSpec = { tween(COLOR_SCHEME_ANIMATION_MILLIS) }, label = "PlayerColors")
}

@Composable
internal fun PlayerTheme(
    colorScheme: ColorScheme,
    content: @Composable () -> Unit,
) {
    MaterialTheme(colorScheme = colorScheme, content = content)
}
