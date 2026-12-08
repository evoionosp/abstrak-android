package org.evoionosp.abstrak.presentation.ui.form
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialogDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import org.evoionosp.abstrak.presentation.designsystem.component.button.DialogButtons

/**
 * A dialog that takes text, drawn as Material's alert dialog: its [title], its fields ([content], each with
 * [formField]) and its buttons. It sits in the middle of what the keyboard and the system bars leave of the window.
 * When it doesn't fit there, its title and fields scroll and its buttons stay under them, so the focused field and the
 * buttons show together ([formInView]), with the other field scrolled away; where even they don't fit, the dialog
 * scrolls, the field whole at the top and the buttons as much as fits.
 */
@Composable
fun FormDialog(
    title: String,
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    dismissButton: @Composable () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismissRequest,
        // the whole window, so the dialog itself keeps clear of the keyboard
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        val lightSystemBars = MaterialTheme.colorScheme.onSurface.luminance() <= 0.5f
        SideEffect {
            // the dialog's window spans the system bars: their icons keep the theme's colors, dark on a light theme
            window?.let {
                WindowCompat.getInsetsController(it, it.decorView).apply {
                    isAppearanceLightStatusBars = lightSystemBars
                    isAppearanceLightNavigationBars = lightSystemBars
                }
            }
        }
        val form = remember { FormState() }
        BoxWithConstraints(
            modifier =
                Modifier
                    .fillMaxSize()
                    .pointerInput(onDismissRequest) { detectTapGestures { onDismissRequest() } }
                    .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            val space = constraints.maxHeight
            Box(
                modifier =
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(FormDialogDefaults.WindowPadding),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    modifier =
                        Modifier
                            .width(FormDialogDefaults.Width)
                            // a tap on the dialog isn't one beside it
                            .pointerInput(Unit) { detectTapGestures {} }
                            .semantics { paneTitle = title },
                    shape = AlertDialogDefaults.shape,
                    color = AlertDialogDefaults.containerColor,
                    tonalElevation = AlertDialogDefaults.TonalElevation,
                ) {
                    FormDialogLayout(
                        space = space,
                        form = form,
                        fields = {
                            Column(
                                modifier =
                                    Modifier
                                        .fillMaxWidth()
                                        .verticalScroll(rememberScrollState())
                                        .padding(FormDialogDefaults.FieldsPadding),
                            ) {
                                Text(
                                    text = title,
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = AlertDialogDefaults.titleContentColor,
                                    modifier = Modifier.padding(bottom = FormDialogDefaults.TitleSpacing),
                                )
                                CompositionLocalProvider(
                                    LocalContentColor provides AlertDialogDefaults.textContentColor,
                                    LocalTextStyle provides
                                        LocalTextStyle.current.merge(MaterialTheme.typography.bodyMedium),
                                ) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(FormDialogDefaults.FieldSpacing),
                                        content = content,
                                    )
                                }
                            }
                        },
                        buttons = {
                            DialogButtons(
                                mainButton = confirmButton,
                                secondaryButton = dismissButton,
                                modifier =
                                    Modifier
                                        .padding(
                                            horizontal = FormDialogDefaults.ButtonsSidePadding,
                                        ).formButtons(),
                            )
                        },
                        modifier = Modifier.formInView(keyboard = WindowInsets.ime, state = form),
                    )
                }
            }
        }
    }
}

/**
 * The dialog's scrolling [fields] over its [buttons], in the [space] the window leaves, less the dialog's margins. Short
 * of room, the fields keep at least the height of their tallest field, so a field can show whole, and the gap above the
 * buttons narrows, so the field and the buttons fit together; the dialog's margins and bottom padding are then what
 * the dialog scrolls out of view.
 */
@Composable
private fun FormDialogLayout(
    space: Int,
    form: FormState,
    fields: @Composable () -> Unit,
    buttons: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    Layout(
        contents = listOf(fields, buttons),
        modifier = modifier,
    ) { (fieldsMeasurables, buttonsMeasurables), constraints ->
        val width = constraints.maxWidth
        val margins =
            FormDialogDefaults.WindowPadding.calculateTopPadding() +
                FormDialogDefaults.WindowPadding.calculateBottomPadding()
        val wideGap = FormDialogDefaults.ButtonsSpacing.roundToPx()
        val narrowGap = FormDialogDefaults.TightButtonsSpacing.roundToPx()
        val bottomPadding = FormDialogDefaults.BottomPadding.roundToPx()
        val buttons = buttonsMeasurables.single().measure(Constraints(maxWidth = width))
        val roomForFields = space - margins.roundToPx() - wideGap - buttons.height - bottomPadding
        val fieldHeight = form.fieldHeight
        val fieldsMax = maxOf(roomForFields, fieldHeight, 0)
        val fields =
            fieldsMeasurables.single().measure(
                Constraints(minWidth = width, maxWidth = width, maxHeight = fieldsMax),
            )
        val gap =
            if (roomForFields >= fieldHeight || fields.height < fieldsMax) {
                wideGap
            } else {
                (space - fieldHeight - buttons.height).coerceIn(narrowGap, wideGap)
            }
        val height = fields.height + gap + buttons.height + bottomPadding
        layout(width, height) {
            fields.placeRelative(0, 0)
            buttons.placeRelative(width - buttons.width, fields.height + gap)
        }
    }
}

object FormDialogDefaults {
    /** The width Android gives a dialog that fits in it, as Material's alert dialog has. */
    val Width = 320.dp
    val WindowPadding = PaddingValues(24.dp)
    val FieldsPadding = PaddingValues(start = 24.dp, top = 24.dp, end = 24.dp)
    val TitleSpacing = 16.dp
    val FieldSpacing = 12.dp
    val ButtonsSpacing = 24.dp

    /** Above the buttons when the keyboard leaves little room, enough for a field and the buttons together. */
    val TightButtonsSpacing = 8.dp
    val ButtonsSidePadding = 24.dp
    val BottomPadding = 24.dp
}
