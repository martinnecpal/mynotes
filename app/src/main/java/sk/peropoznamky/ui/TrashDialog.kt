package sk.peropoznamky.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sk.peropoznamky.NotesViewModel
import sk.peropoznamky.R
import sk.peropoznamky.displayTitle
import sk.peropoznamky.formatDateTime
import sk.peropoznamky.model.Project
import sk.peropoznamky.model.Trash
import sk.peropoznamky.model.TrashedNote

/** Zmazané poznámky: obnoviť alebo zmazať natrvalo. */
@Composable
fun TrashDialog(vm: NotesViewModel, notes: List<TrashedNote>) {
    /** Čo sa má po potvrdení zmazať natrvalo. */
    var confirm by remember { mutableStateOf<List<TrashedNote>?>(null) }
    AlertDialog(
        onDismissRequest = vm::closeTrash,
        title = { Text(stringResource(R.string.trash)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (notes.isEmpty()) stringResource(R.string.trash_empty)
                    else stringResource(R.string.trash_info, Trash.KEEP_DAYS),
                )
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(notes) { n ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                                Text(n.meta.displayTitle(), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    (if (n.meta.project == Project.NONE) "" else "${n.meta.project} · ") + stringResource(R.string.deleted_at, formatDateTime(n.deleted)),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { vm.restoreFromTrash(n) }) { Text(stringResource(R.string.restore)) }
                            IconButton(onClick = { confirm = listOf(n) }) { Icon(Icons.Filled.DeleteForever, stringResource(R.string.delete_forever)) }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = vm::closeTrash) { Text(stringResource(R.string.close)) } },
        dismissButton = { if (notes.isNotEmpty()) TextButton(onClick = { confirm = notes }) { Text(stringResource(R.string.empty_trash)) } },
    )
    confirm?.let { chosen ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(R.string.delete_forever_question)) },
            text = {
                val one = chosen.singleOrNull()
                Text(
                    if (one != null) stringResource(R.string.delete_forever_one, one.meta.displayTitle())
                    else stringResource(R.string.delete_forever_all, chosen.size),
                )
            },
            confirmButton = { TextButton(onClick = { confirm = null; vm.deleteFromTrash(chosen) }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}
