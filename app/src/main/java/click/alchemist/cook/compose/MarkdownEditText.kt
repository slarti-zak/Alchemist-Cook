package click.alchemist.cook.compose

import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.TextFieldValue

/**
 * A plain multi-line text field for editing markdown source text.
 *
 * This used to also live-highlight markdown syntax (bold/italic/code) while typing, via a Markwon
 * editor. That highlighting was dropped when rendering moved to
 * https://github.com/mikepenz/multiplatform-markdown-renderer, which - being a display-only,
 * Compose-native renderer - has no editor/live-highlighting equivalent. It was also, until now,
 * a platform `EditText` wrapped via `AndroidView` for lack of a reason to keep it off Compose's
 * own text field; it's a native [TextField] now, so there's no View interop left here either.
 */
@Composable
fun MarkdownEditText(
	text: String,
	onTextChanged: (String) -> Unit,
	modifier: Modifier = Modifier,
) {
	// A plain String in, String out API (matching every other call site in the app) needs a
	// TextFieldValue internally purely to drive the text field - one is synthesized here and
	// re-synced only when `text` changes for reasons other than our own onValueChange below (i.e.
	// an actual external change, such as loading a different recipe's instructions), so typing
	// doesn't reset the cursor to the end of the field on every keystroke.
	var value by remember { mutableStateOf(TextFieldValue(text)) }
	if (value.text != text) {
		value = TextFieldValue(text)
	}

	MarkdownEditText(
		value,
		onValueChange = {
			value = it
			onTextChanged(it.text)
		},
		modifier
	)
}

/**
 * Same as the plain-`String` [MarkdownEditText], but takes a [TextFieldValue] directly - use this
 * overload when the caller also needs the current selection (e.g. [RecipeEditInstructions]' "add
 * timer" action, which wraps the selected text).
 */
@Composable
fun MarkdownEditText(
	value: TextFieldValue,
	onValueChange: (TextFieldValue) -> Unit,
	modifier: Modifier = Modifier,
	trailingIcon: (@Composable () -> Unit)? = null,
) {
	TextField(
		value = value,
		onValueChange = onValueChange,
		modifier = modifier,
		minLines = 2,
		trailingIcon = trailingIcon,
	)
}
