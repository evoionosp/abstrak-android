package org.evoionosp.abstrak.presentation.designsystem.component.list
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenuGroup
import androidx.compose.material3.DropdownMenuPopup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * A list row that picks one of a few [options] from a Material 3 Expressive dropdown menu: its
 * headline and supporting text, with the selected option at its end. Tapping anywhere on the row
 * opens the menu under that option, the selected one highlighted and checked.
 * [optionDescription], when given, is what screen readers say for an option ("15 seconds" for
 * "15s").
 */
@Composable
fun <T> DropdownListItem(
    headline: String,
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    supporting: String? = null,
    optionDescription: ((T) -> String)? = null,
    enabled: Boolean = true,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val arrowRotation by animateFloatAsState(targetValue = if (expanded) 180f else 0f, label = "dropdownArrow")
    AbstrakListItem(
        headline = headline,
        modifier = modifier.clickable(enabled = enabled, role = Role.DropdownList) { expanded = true },
        supporting = supporting,
        trailing = {
            Box {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(DropdownListItemDefaults.ValuePadding),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = label(selected),
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.describedAs(optionDescription, selected),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Rounded.ArrowDropDown,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp).rotate(arrowRotation),
                        )
                    }
                }
                DropdownMenuPopup(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DropdownMenuGroup(shapes = MenuDefaults.groupShape(index = 0, count = 1)) {
                        options.forEachIndexed { index, option ->
                            SelectableDropdownMenuItem(
                                selected = option == selected,
                                onClick = {
                                    expanded = false
                                    if (option != selected) onSelect(option)
                                },
                                text = {
                                    Text(
                                        text = label(option),
                                        modifier = Modifier.describedAs(optionDescription, option),
                                    )
                                },
                                shapes = MenuDefaults.itemShape(index = index, count = options.size),
                                selectedLeadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Check,
                                        contentDescription = null,
                                    )
                                },
                            )
                        }
                    }
                }
            }
        },
    )
}

private fun <T> Modifier.describedAs(
    optionDescription: ((T) -> String)?,
    option: T,
): Modifier = if (optionDescription == null) this else semantics { contentDescription = optionDescription(option) }

object DropdownListItemDefaults {
    val ValuePadding = PaddingValues(start = 14.dp, end = 8.dp, top = 6.dp, bottom = 6.dp)
}
