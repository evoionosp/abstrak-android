package org.evoionosp.abstrak.presentation.navigation
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoStories
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarDefaults
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.text.rememberSharedLabelSize
import org.evoionosp.abstrak.presentation.designsystem.component.text.sizeAtDefaultScale
import org.evoionosp.abstrak.presentation.player.gesture.SheetDragState

internal data class RootNavItem(
    val route: AppRoute,
    val icon: ImageVector,
    val labelResId: Int,
)

internal val rootNavItems =
    listOf(
        RootNavItem(AppRoute.Home, Icons.Rounded.Home, R.string.root_home),
        RootNavItem(AppRoute.Library, Icons.Rounded.AutoStories, R.string.root_library),
        RootNavItem(AppRoute.Search, Icons.Rounded.Search, R.string.root_search),
        RootNavItem(AppRoute.Downloads, Icons.Rounded.Download, R.string.root_downloads),
    )

/**
 * The bar of the root tabs. Its labels stay on one line at one size: at large text they shrink together to fit their
 * items, never below their size at 100 %, and end in an ellipsis where even that doesn't fit.
 */
@Composable
internal fun RootNavigationBottomBar(
    navController: NavHostController,
    currentRoute: String?,
    sheetDrag: SheetDragState,
) {
    if (rootNavItems.none { it.route.route == currentRoute }) return
    val labels = rootNavItems.map { stringResource(it.labelResId) }
    val insets = NavigationBarDefaults.windowInsets
    BoxWithConstraints {
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val itemWidthPx =
            with(density) {
                val spacing = RootNavigationBarDefaults.ItemSpacing.toPx() * (rootNavItems.size - 1)
                val bar =
                    constraints.maxWidth - insets.getLeft(density, layoutDirection) -
                        insets.getRight(density, layoutDirection)
                (bar - spacing) / rootNavItems.size
            }
        val style = MaterialTheme.typography.labelMedium
        val labelStyle =
            style.copy(
                fontSize = rememberSharedLabelSize(labels, itemWidthPx, style, style.sizeAtDefaultScale()),
            )
        NavigationBar(
            modifier =
                Modifier.graphicsLayer {
                    val fraction = sheetDrag.expansionFraction
                    translationY = fraction * size.height
                    alpha = (1f - fraction * 2f).coerceIn(0f, 1f)
                },
            windowInsets = insets,
        ) {
            rootNavItems.forEachIndexed { index, item ->
                NavigationBarItem(
                    selected = currentRoute == item.route.route,
                    onClick = {
                        navController.navigateIfResumed(item.route.route) {
                            popUpTo(AppRoute.Home.route) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                    icon = { Icon(imageVector = item.icon, contentDescription = null) },
                    label = {
                        Text(
                            text = labels[index],
                            style = labelStyle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
    }
}

internal object RootNavigationBarDefaults {
    /** Between the items, as Material's navigation bar spaces them. */
    val ItemSpacing = 8.dp
}
