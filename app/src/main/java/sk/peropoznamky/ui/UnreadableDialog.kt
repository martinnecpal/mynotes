package sk.peropoznamky.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import sk.peropoznamky.NotesViewModel
import sk.peropoznamky.model.NoteRepository

/** Vysvetlí, prečo sa poznámka neotvorila, a ponúkne verziu z Dropboxu. */
@Composable
fun UnreadableDialog(vm: NotesViewModel, note: NotesViewModel.Unreadable) {
    val connected = vm.sync?.connected == true
    val close = { if (!vm.restoring) vm.unreadable = null }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Poznámka sa nedá prečítať") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Dôvod: ${note.reason}. Súbor ostal v zariadení nezmenený.")
                Text(
                    if (connected) "Môžeš ho nahradiť verziou z Dropboxu. Zmeny, ktoré sa tam nestihli odoslať, v nej nebudú."
                    else "Ak je poznámka aj v Dropboxe, pripoj ho a otvor ju znova. Potom sa dá obnoviť.",
                )
                Text(
                    "Súbor: ${note.key}${NoteRepository.EXT}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            if (connected) {
                TextButton(onClick = vm::restoreUnreadable, enabled = !vm.restoring) {
                    Text(if (vm.restoring) "Obnovuje sa…" else "Obnoviť z Dropboxu")
                }
            }
        },
        dismissButton = { TextButton(onClick = close, enabled = !vm.restoring) { Text("Zavrieť") } },
    )
}
