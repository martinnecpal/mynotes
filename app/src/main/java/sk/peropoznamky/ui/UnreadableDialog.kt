package sk.peropoznamky.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import sk.peropoznamky.NotesViewModel
import sk.peropoznamky.R
import sk.peropoznamky.model.NoteRepository

/** Vysvetlí, prečo sa poznámka neotvorila, a ponúkne verziu z Dropboxu. */
@Composable
fun UnreadableDialog(vm: NotesViewModel, note: NotesViewModel.Unreadable) {
    val connected = vm.sync?.connected == true
    val close = { if (!vm.restoring) vm.unreadable = null }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.unreadable_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.unreadable_reason, note.reason))
                Text(
                    if (connected) stringResource(R.string.unreadable_connected)
                    else stringResource(R.string.unreadable_disconnected),
                )
                Text(
                    stringResource(R.string.file_name, note.key + NoteRepository.EXT),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            if (connected) {
                TextButton(onClick = vm::restoreUnreadable, enabled = !vm.restoring) {
                    Text(if (vm.restoring) stringResource(R.string.restoring) else stringResource(R.string.restore_from_dropbox))
                }
            }
        },
        dismissButton = { TextButton(onClick = close, enabled = !vm.restoring) { Text(stringResource(R.string.close)) } },
    )
}
