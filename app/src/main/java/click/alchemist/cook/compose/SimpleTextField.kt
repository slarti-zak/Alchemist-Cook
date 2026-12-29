package click.alchemist.cook.compose

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// From TextField.kt
internal fun Modifier.drawIndicatorLine(lineWidth: Dp, color: Color): Modifier {
	return drawBehind {
		val strokeWidth = lineWidth.value * density
		val y = size.height - strokeWidth / 2
		drawLine(
			color,
			Offset(0f, y),
			Offset(size.width, y),
			strokeWidth
		)
	}
}

@Composable
fun SimpleTextField(
	value: String,
	onValueChange: (String) -> Unit,
	modifier: Modifier = Modifier,
	enabled: Boolean = true,
	singleLine: Boolean = false,
	textStyle: TextStyle = TextStyle.Default,
	focusedColor: Color = MaterialTheme.colorScheme.primary,
	unfocusedColor: Color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
	placeholder: String = "",
	keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
	/** When true, gaining focus selects all current text so typing replaces it. */
	selectAllOnFocus: Boolean = false,
) {
	var focused by remember { mutableStateOf(false) }
	val color by animateColorAsState(targetValue = if (focused) focusedColor else unfocusedColor)

	if (selectAllOnFocus) {
		// Selection can only be driven through a TextFieldValue. This mirrors the String
		// overload's state handling - the external text always wins (so rejected edits
		// revert), selection lives in our state - with one addition: the select-all has to
		// be applied from a LaunchedEffect keyed on focus, because the field's own press
		// handling places the cursor in the same pointer event, synchronously after the
		// focus change; writing the selection directly from onFocusChanged would be
		// overwritten by that cursor placement before it ever reached the screen.
		var textFieldValueState by remember { mutableStateOf(TextFieldValue(text = value)) }
		var lastNotifiedText by remember { mutableStateOf(value) }
		val textFieldValue = textFieldValueState.copy(text = value)
		SideEffect {
			if (textFieldValue.selection != textFieldValueState.selection ||
				textFieldValue.composition != textFieldValueState.composition
			) {
				textFieldValueState = textFieldValue
			}
		}
		LaunchedEffect(focused) {
			if (focused) {
				textFieldValueState = textFieldValueState.copy(selection = TextRange(0, value.length))
			}
		}
		BasicTextField(
			textFieldValue,
			onValueChange = { newTextFieldValueState ->
				textFieldValueState = newTextFieldValueState
				val stringChangedSinceLastInvocation = lastNotifiedText != newTextFieldValueState.text
				lastNotifiedText = newTextFieldValueState.text
				if (stringChangedSinceLastInvocation) {
					onValueChange(newTextFieldValueState.text)
				}
			},
			modifier
				.onFocusChanged { focused = it.isFocused }
				.drawIndicatorLine(1.dp, color),
			enabled = enabled,
			singleLine = singleLine,
			keyboardOptions = keyboardOptions,
			textStyle = textStyle,
			cursorBrush = SolidColor(focusedColor),
			decorationBox = { innerTextField ->
				Box {
					if (placeholder.isNotBlank() && value.isEmpty()) {
						Text(text = placeholder)
					}
					innerTextField()
				}
			}
		)
	} else {
		BasicTextField(
			value,
			onValueChange = onValueChange,
			modifier
				.onFocusChanged { focused = it.isFocused }
				.drawIndicatorLine(1.dp, color),
			enabled = enabled,
			singleLine = singleLine,
			keyboardOptions = keyboardOptions,
			textStyle = textStyle,
			cursorBrush = SolidColor(focusedColor),
			decorationBox = { innerTextField ->
				Box {
					if (placeholder.isNotBlank() && value.isEmpty()) {
						Text(text = placeholder)
					}
					innerTextField()
				}
			}
		)
	}
}