package sk.peropoznamky.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import sk.peropoznamky.NotesViewModel
import sk.peropoznamky.R
import sk.peropoznamky.model.Project
import sk.peropoznamky.model.Trash

@Composable
private fun label(project: String) = if (project == Project.NONE) stringResource(R.string.no_project) else project

/** Názov otvoreného projektu; ťuknutie ponúkne ostatné projekty, nový projekt a zmazanie. */
@Composable
fun ProjectMenu(vm: NotesViewModel, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    var newOpen by rememberSaveable { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    Box(modifier) {
        Row(Modifier.clickable { open = true }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                label(vm.project),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(Icons.Filled.ArrowDropDown, stringResource(R.string.choose_project))
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            for (p in listOf(Project.NONE) + vm.projects) {
                DropdownMenuItem(
                    text = {
                        Text(
                            "${label(p)} (${vm.allNotes.count { it.project == p }})",
                            fontWeight = if (p == vm.project) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    },
                    leadingIcon = { Icon(if (p == Project.NONE) Icons.Outlined.Description else Icons.Filled.Folder, null) },
                    onClick = { open = false; vm.openProject(p) },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.new_project)) },
                leadingIcon = { Icon(Icons.Filled.CreateNewFolder, null) },
                onClick = { open = false; newOpen = true },
            )
            if (vm.project != Project.NONE) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.delete_project, vm.project)) },
                    leadingIcon = { Icon(Icons.Filled.Delete, null) },
                    onClick = { open = false; deleteOpen = true },
                )
            }
        }
    }
    if (newOpen) NewProjectDialog(vm.projects, onDismiss = { newOpen = false }, onConfirm = { newOpen = false; vm.createProject(it) })
    if (deleteOpen) {
        AlertDialog(
            onDismissRequest = { deleteOpen = false },
            title = { Text(stringResource(R.string.delete_project_question, vm.project)) },
            text = {
                Text(
                    stringResource(R.string.delete_project_text, vm.notes.size, Trash.KEEP_DAYS) +
                        if (vm.sync?.connected == true) " " + stringResource(R.string.delete_project_dropbox) else "",
                )
            },
            confirmButton = { TextButton(onClick = { deleteOpen = false; vm.deleteProject() }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { deleteOpen = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun NewProjectDialog(existing: List<String>, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val name = Project.cleanName(text)
    val problem = when {
        text.isBlank() -> null
        name == null -> stringResource(R.string.project_name_invalid, Project.MAX_LENGTH)
        existing.any { it.equals(name, ignoreCase = true) } -> stringResource(R.string.project_exists)
        else -> null
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.new_project)) },
        text = {
            OutlinedTextField(
                text, { text = it },
                label = { Text(stringResource(R.string.project_name)) },
                singleLine = true,
                isError = problem != null,
                supportingText = problem?.let { { Text(it) } },
            )
        },
        confirmButton = {
            TextButton(onClick = { name?.let(onConfirm) }, enabled = name != null && problem == null) { Text(stringResource(R.string.create)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** Výber projektu, do ktorého sa presunie otvorená poznámka. */
@Composable
fun MoveDialog(projects: List<String>, current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var choice by remember { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.move_to_project)) },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                for (p in listOf(Project.NONE) + projects) {
                    Row(Modifier.fillMaxWidth().clickable { choice = p }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(choice == p, { choice = p })
                        Text(label(p))
                    }
                }
                if (projects.isEmpty()) Text(stringResource(R.string.no_projects))
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(choice) }, enabled = choice != current) { Text(stringResource(R.string.move)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
