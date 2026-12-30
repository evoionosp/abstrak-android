package org.evoionosp.abstrak.presentation.ui.form
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.LayoutAwareModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.TraversableNode.Companion.TraverseDescendantsAction
import androidx.compose.ui.node.findNearestAncestor
import androidx.compose.ui.node.requireLayoutCoordinates
import androidx.compose.ui.node.traverseDescendants
import androidx.compose.ui.relocation.bringIntoView
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * Keeps the form's focused field in view together with the form's buttons ([formButtons]) below it, above the
 * [keyboard] (the insets the screen pads its scroll container by): Compose brings only the focused field into view,
 * which leaves the buttons under the keyboard. Where both fit, both show whole, whatever the form holds around them;
 * where they don't, the field shows whole at the top and the buttons as much as fits. Without [formButtons], the rest of
 * the form below the field counts as its buttons. The form's text fields take [formField]; [state] tells a layout
 * around the form how tall its fields are.
 */
internal fun Modifier.formInView(
    keyboard: WindowInsets,
    state: FormState? = null,
): Modifier = this then FormInViewElement(keyboard, state)

/** A text field of the form around it that [formInView] keeps in view. */
internal fun Modifier.formField(): Modifier = this then FormFieldElement

/** The buttons of the form around it, which [formInView] keeps in view under the focused field. */
internal fun Modifier.formButtons(): Modifier = this then FormButtonsElement

/** What [formInView] knows of its form that a layout around it needs. */
@Stable
internal class FormState {
    /** The tallest of the form's fields, in pixels: the room a field needs to show whole. */
    var fieldHeight by mutableIntStateOf(0)
        internal set
}

private data class FormInViewElement(
    val keyboard: WindowInsets,
    val state: FormState?,
) : ModifierNodeElement<FormInViewNode>() {
    override fun create() = FormInViewNode(keyboard, state)

    override fun update(node: FormInViewNode) {
        node.keyboard = keyboard
        node.state = state
    }
}

private class FormInViewNode(
    var keyboard: WindowInsets,
    var state: FormState?,
) : Modifier.Node(),
    LayoutModifierNode,
    TraversableNode {
    override val traverseKey: Any get() = TraverseKey

    var focusedField: DelegatableNode? = null
    private val fieldHeights = mutableMapOf<FormFieldNode, Int>()
    private var placedKeyboard = 0
    private var placedHeight = 0
    private var bringing: Job? = null

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints,
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            // read while placing, so the keyboard moving places the form again once the screen has made room for it
            val keyboardHeight = keyboard.getBottom(this@measure)
            if (keyboardHeight != placedKeyboard || placeable.height != placedHeight) {
                placedKeyboard = keyboardHeight
                placedHeight = placeable.height
                bringFocusedFieldIntoView()
            }
            placeable.place(0, 0)
        }
    }

    fun onFieldMeasured(
        field: FormFieldNode,
        height: Int?,
    ) {
        if (height == null) fieldHeights.remove(field) else fieldHeights[field] = height
        state?.fieldHeight = fieldHeights.values.maxOrNull() ?: 0
    }

    fun bringFocusedFieldIntoView() {
        val field = focusedField ?: return
        bringing?.cancel()
        bringing =
            coroutineScope.launch {
                // from the field itself, so a container that scrolls between it and the form (a dialog's fields) shows it
                field.bringIntoView()
                // the field is in view, so a request taller than the space comes in from its top: the field shows
                // whole at the top, and the buttons as much as fits
                bringIntoView { fieldAndButtons() }
            }
    }

    /** From the focused field's top to the bottom of the form's buttons, across the form's width. */
    private fun fieldAndButtons(): Rect? {
        val field = focusedField?.takeIf { it.node.isAttached } ?: return null
        val form = requireLayoutCoordinates()
        val fieldBounds = form.localBoundingBoxOf(field.requireLayoutCoordinates(), clipBounds = false)
        var buttonsBottom: Float? = null
        traverseDescendants(FormButtonsNode.TraverseKey) { buttons ->
            val bottom = form.localBoundingBoxOf(buttons.requireLayoutCoordinates(), clipBounds = false).bottom
            buttonsBottom = maxOf(buttonsBottom ?: bottom, bottom)
            TraverseDescendantsAction.ContinueTraversal
        }
        val bottom = maxOf(buttonsBottom ?: form.size.height.toFloat(), fieldBounds.bottom)
        return Rect(0f, fieldBounds.top, form.size.width.toFloat(), bottom)
    }

    companion object TraverseKey
}

private data object FormFieldElement : ModifierNodeElement<FormFieldNode>() {
    override fun create() = FormFieldNode()

    override fun update(node: FormFieldNode) = Unit
}

private class FormFieldNode :
    Modifier.Node(),
    FocusEventModifierNode,
    LayoutAwareModifierNode {
    private var measuredFor: FormInViewNode? = null
    private val form get() = findNearestAncestor(FormInViewNode.TraverseKey) as? FormInViewNode

    override fun onFocusEvent(focusState: FocusState) {
        val form = form ?: return
        if (focusState.isFocused) {
            form.focusedField = this
            form.bringFocusedFieldIntoView()
        } else if (form.focusedField === this) {
            form.focusedField = null
        }
    }

    override fun onRemeasured(size: IntSize) {
        measuredFor = form?.also { it.onFieldMeasured(this, size.height) }
    }

    override fun onDetach() {
        measuredFor?.onFieldMeasured(this, null)
        measuredFor = null
    }
}

private data object FormButtonsElement : ModifierNodeElement<FormButtonsNode>() {
    override fun create() = FormButtonsNode()

    override fun update(node: FormButtonsNode) = Unit
}

private class FormButtonsNode :
    Modifier.Node(),
    TraversableNode {
    override val traverseKey: Any get() = TraverseKey

    companion object TraverseKey
}
