package org.evoionosp.abstrak.presentation.ui.catalog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import org.evoionosp.abstrak.presentation.R
import org.evoionosp.abstrak.presentation.designsystem.component.button.TonalCircleIconButtonDefaults
import org.evoionosp.abstrak.presentation.ui.sync.LibrarySyncStatusModel
import org.evoionosp.abstrak.presentation.ui.sync.LibrarySyncTone
import org.evoionosp.abstrak.presentation.ui.sync.containerColors
import org.evoionosp.abstrak.presentation.ui.sync.icon
import org.evoionosp.abstrak.presentation.ui.sync.text

/** The way to the account's sheet, with how the library's sync stands on its corner, once that's known. */
@Composable
internal fun ProfileButton(
    sync: LibrarySyncStatusModel?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val label = stringResource(R.string.profile_icon_desc)
    val status = sync?.let { stringResource(R.string.library_sync_status_desc, it.text()) }
    val colors = TonalCircleIconButtonDefaults.colors()
    val interactionSource = remember { MutableInteractionSource() }
    Box(
        // one button, its badge included, which the circle alone wouldn't reach
        modifier =
            modifier
                .size(TonalCircleIconButtonDefaults.Size)
                .clickable(
                    interactionSource = interactionSource,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick,
                ).semantics {
                    contentDescription = label
                    if (status != null) stateDescription = status
                },
    ) {
        Box(
            modifier =
                Modifier
                    .fillMaxSize()
                    .then(if (sync != null) Modifier.clearAroundBadge() else Modifier)
                    .clip(CircleShape)
                    .background(colors.containerColor)
                    .indication(interactionSource, ripple()),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Rounded.Person,
                contentDescription = null,
                tint = colors.contentColor,
                modifier = Modifier.size(TonalCircleIconButtonDefaults.IconSize),
            )
        }
        if (sync != null) {
            SyncBadge(
                tone = sync.tone,
                modifier =
                    Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = ProfileButtonDefaults.BadgeOverhang, y = ProfileButtonDefaults.BadgeOverhang),
            )
        }
    }
}

@Composable
private fun SyncBadge(
    tone: LibrarySyncTone,
    modifier: Modifier = Modifier,
) {
    val (containerColor, contentColor) = tone.containerColors()
    Box(
        modifier = modifier.size(ProfileButtonDefaults.BadgeSize).background(containerColor, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = tone.icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(ProfileButtonDefaults.BadgeIconSize),
        )
    }
}

/** Cuts a ring out around the badge, where the page shows through, whatever its color. */
private fun Modifier.clearAroundBadge(): Modifier =
    graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
        .drawWithContent {
            drawContent()
            val fromEdge = (ProfileButtonDefaults.BadgeSize / 2 - ProfileButtonDefaults.BadgeOverhang).toPx()
            drawCircle(
                color = Color.Black,
                radius = (ProfileButtonDefaults.BadgeSize / 2 + ProfileButtonDefaults.BadgeRing).toPx(),
                center =
                    Offset(
                        x = if (layoutDirection == LayoutDirection.Rtl) fromEdge else size.width - fromEdge,
                        y = size.height - fromEdge,
                    ),
                blendMode = BlendMode.Clear,
            )
        }

private object ProfileButtonDefaults {
    val BadgeSize = 24.dp
    val BadgeIconSize = 16.dp
    val BadgeRing = 2.dp

    /** How far the badge runs past the button's corner, so it covers little of the button. */
    val BadgeOverhang = 3.dp
}
