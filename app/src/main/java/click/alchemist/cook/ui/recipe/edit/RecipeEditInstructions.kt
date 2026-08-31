package click.alchemist.cook.ui.recipe.edit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import click.alchemist.cook.R
import click.alchemist.cook.compose.AppTheme
import click.alchemist.cook.compose.DurationPickerDialog
import click.alchemist.cook.compose.MarkdownEditText
import click.alchemist.cook.compose.SimpleTextField
import click.alchemist.cook.extension.humanReadable
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes


@Composable
fun RecipeEditInstructions(instructions: String, onTextChanged: (String) -> Unit = {}) {
    // Kept locally (rather than just forwarding `instructions` straight into the text field) so
    // the current selection is available when "add timer" is tapped - see MarkdownEditText's
    // TextFieldValue overload. Re-synced whenever `instructions` changes for reasons other than
    // our own onValueChange below (e.g. loading different instructions), same as that overload's
    // plain-String one does internally.
    var value by remember { mutableStateOf(TextFieldValue(instructions)) }
    if (value.text != instructions) {
        value = TextFieldValue(instructions)
    }

    var timerDialogOpen by remember { mutableStateOf<EditData?>(null) }

    MarkdownEditText(
        value,
        onValueChange = {
            value = it
            onTextChanged(it.text)
        },
        Modifier
            .fillMaxWidth()
            .padding(8.dp),
        trailingIcon = {
            IconButton(onClick = {
                val selection = value.selection
                val initialText = value.text.substring(selection.min, selection.max)
                timerDialogOpen = EditData(selection, initialText)
            }) {
                Icon(
                    painter = painterResource(R.drawable.ic_timer_sand_empty),
                    contentDescription = stringResource(R.string.dialog_add_timer_context_action)
                )
            }
        }
    )

    val timerDialogData = timerDialogOpen
    if (timerDialogData != null) {
        AddTimerDialog(timerDialogData.initialText,
            onAccept = { title, duration ->
                val timerText = duration.toComponents { hours, minutes, seconds, _ ->
                    "((${title.trim()}-$hours:$minutes:$seconds))"
                }

                val range = timerDialogData.selection
                val newText = value.text.replaceRange(range.min, range.max, timerText)
                value = TextFieldValue(newText, TextRange(range.min + timerText.length))
                onTextChanged(newText)

                timerDialogOpen = null
            }, onDismiss = { timerDialogOpen = null })
    }
}


@Composable
private fun AddTimerDialog(initialText: String, onAccept: (String, Duration) -> Unit, onDismiss: () -> Unit) {
    var durationDialog by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf(initialText) }
    var duration by remember { mutableStateOf(1.minutes) }

    AlertDialog(onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { onAccept(title, duration) }) { Text(stringResource(R.string.general_accept)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.general_cancel)) } },
        title = { Text(stringResource(R.string.dialog_add_timer_title)) },
        text = { AddTimerDialogContent(title, duration, onValueChange = { title = it }, onDurationClicked = { durationDialog = true }) }
    )

    if (durationDialog) {
        DurationPickerDialog(duration,
            {
                duration = it
                durationDialog = false
            }, { durationDialog = false })
    }
}

@Composable
private fun AddTimerDialogContent(title: String, duration: Duration, onValueChange: (String) -> Unit, onDurationClicked: () -> Unit) {
    Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        TextField(value = title, onValueChange = onValueChange, Modifier.fillMaxWidth())

        Row(Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.dialog_add_timer_edit_time), Modifier.alignByBaseline())
            SimpleTextField(
                value = duration.humanReadable(), onValueChange = {},
                Modifier
                    .weight(1f)
                    .alignByBaseline()
                    .clickable(onClick = onDurationClicked),
                enabled = false,
            )
        }
    }
}

private data class EditData(val selection: TextRange, val initialText: String)


@Preview
@Composable
private fun Preview() {
    AppTheme {
        RecipeEditInstructions("Instructions")
    }
}

@Preview("Timer")
@Composable
private fun PreviewTimer() {
    AppTheme {
		AddTimerDialogContent("Title", 1.minutes, onValueChange = {}, onDurationClicked = {})
    }
}
