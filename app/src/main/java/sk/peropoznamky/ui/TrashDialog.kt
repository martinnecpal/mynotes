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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sk.peropoznamky.NotesViewModel
import sk.peropoznamky.model.Project
import sk.peropoznamky.model.Trash
import sk.peropoznamky.model.TrashedNote
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Zmazané poznámky: obnoviť alebo zmazať natrvalo. */
@Composable
fun TrashDialog(vm: NotesViewModel, notes: List<TrashedNote>) {
    /** Čo sa má po potvrdení zmazať natrvalo. */
    var confirm by remember { mutableStateOf<List<TrashedNote>?>(null) }
    val fmt = remember { SimpleDateFormat("d. M. yyyy  HH:mm", Locale.forLanguageTag("sk")) }
    AlertDialog(
        onDismissRequest = vm::closeTrash,
        title = { Text("Kôš") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (notes.isEmpty()) "Kôš je prázdny."
                    else "Poznámky zmazané v tomto zariadení aj synchronizáciou. Po ${Trash.KEEP_DAYS} dňoch sa zmažú natrvalo.",
                )
                LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(notes) { n ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                                Text(n.meta.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    (if (n.meta.project == Project.NONE) "" else "${n.meta.project} · ") + "zmazané ${fmt.format(Date(n.deleted))}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = { vm.restoreFromTrash(n) }) { Text("Obnoviť") }
                            IconButton(onClick = { confirm = listOf(n) }) { Icon(Icons.Filled.DeleteForever, "Zmazať natrvalo") }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = vm::closeTrash) { Text("Zavrieť") } },
        dismissButton = { if (notes.isNotEmpty()) TextButton(onClick = { confirm = notes }) { Text("Vyprázdniť kôš") } },
    )
    confirm?.let { chosen ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Zmazať natrvalo?") },
            text = {
                val what = chosen.singleOrNull()?.let { "„${it.meta.title}“ sa zmaže" } ?: "Všetky poznámky v koši (počet: ${chosen.size}) sa zmažú"
                Text("$what natrvalo a nebude sa dať obnoviť.")
            },
            confirmButton = { TextButton(onClick = { confirm = null; vm.deleteFromTrash(chosen) }) { Text("Zmazať") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Zrušiť") } },
        )
    }
}
