package sk.peropoznamky.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import sk.peropoznamky.BackupState
import sk.peropoznamky.R

/** Priebeh a výsledok exportu alebo importu všetkých poznámok. */
@Composable
fun BackupDialog(state: BackupState, onClose: () -> Unit) {
    when (state) {
        is BackupState.Running -> AlertDialog(
            onDismissRequest = {}, // počas zálohy sa poznámky nesmú meniť
            title = { Text(state.title) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(state.progress)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            },
            confirmButton = {},
        )
        is BackupState.Finished -> AlertDialog(
            onDismissRequest = onClose,
            title = { Text(state.title) },
            text = { Text(state.message) },
            confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.close)) } },
        )
    }
}
