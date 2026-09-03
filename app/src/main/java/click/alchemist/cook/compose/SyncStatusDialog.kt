package click.alchemist.cook.compose

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import click.alchemist.cook.R
import click.alchemist.cook.service.store.SyncStatus

/**
 * Explains the bottom-nav sync indicator (see `MainComposeActivity`) when it's tapped: what's
 * currently happening ([SyncStatus.Syncing]) or what went wrong on the last attempt
 * ([SyncStatus.Error], showing the message [SyncEngine][click.alchemist.cook.service.store.SyncEngine]
 * surfaced for it). Renders nothing for [SyncStatus.Idle] — the indicator itself is only ever shown
 * for the other two states, so a caller has no reason to open this for an idle status, but this stays
 * defensive against a status flipping to idle (sync just finished) while the dialog is still open.
 */
@Composable
fun SyncStatusDialog(status: SyncStatus, dismiss: () -> Unit) {
	if (status is SyncStatus.Idle) return

	AlertDialog(
		onDismissRequest = dismiss,
		properties = DialogProperties(usePlatformDefaultWidth = true),
		confirmButton = {
			TextButton(onClick = dismiss) { Text(stringResource(R.string.general_ok)) }
		},
		title = {
			Text(
				stringResource(
					if (status is SyncStatus.Error) R.string.sync_status_error_title
					else R.string.sync_status_syncing_title
				)
			)
		},
		text = {
			when (status) {
				is SyncStatus.Error -> Text(status.message)
				is SyncStatus.Syncing -> Row(verticalAlignment = Alignment.CenterVertically) {
					CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
					Text(
						stringResource(R.string.sync_status_syncing_message),
						modifier = Modifier.padding(start = 16.dp)
					)
				}
				is SyncStatus.Idle -> Unit
			}
		}
	)
}


@Preview("Syncing")
@Composable
private fun PreviewSyncing() {
	AppTheme {
		SyncStatusDialog(SyncStatus.Syncing) {}
	}
}


@Preview("Error")
@Composable
private fun PreviewError() {
	AppTheme {
		SyncStatusDialog(SyncStatus.Error("PUT recipes/pasta/recipe.md failed: HTTP 507"), dismiss = {})
	}
}
