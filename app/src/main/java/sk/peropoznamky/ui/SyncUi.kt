package sk.peropoznamky.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import kotlinx.coroutines.launch
import sk.peropoznamky.R
import sk.peropoznamky.sync.SpaceUsage
import sk.peropoznamky.sync.SyncManager
import sk.peropoznamky.sync.SyncStatus
import java.text.DateFormat
import java.util.Date

/** Riadok so stavom synchronizácie v zozname poznámok; ťuknutie otvorí nastavenie. */
@Composable
fun SyncRow(sync: SyncManager) {
    var open by rememberSaveable { mutableStateOf(false) }
    val status = sync.status
    val icon = when (status) {
        SyncStatus.Disconnected, is SyncStatus.Failed -> Icons.Filled.CloudOff
        SyncStatus.Waiting, SyncStatus.Running -> Icons.Filled.CloudSync
        is SyncStatus.Done -> Icons.Filled.CloudDone
    }
    Column(
        Modifier.fillMaxWidth().clickable { open = true }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val color = if (status is SyncStatus.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            Icon(icon, null, Modifier.size(18.dp), tint = color)
            Spacer(Modifier.width(8.dp))
            Text(statusText(status), style = MaterialTheme.typography.bodySmall, color = color)
        }
        sync.space?.let { SpaceBar(it) }
    }
    if (!open) return
    // Po zrušení prístupu je stav Failed, ale účet už pripojený nie je.
    if (sync.connected) ConnectedDialog(sync) { open = false } else ConnectDialog(sync) { open = false }
}

/** Miesto v Dropboxe: zelená = obsadené, modrá = voľné, pod tým čísla. */
@Composable
private fun SpaceBar(space: SpaceUsage) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(SPACE_FREE)) {
            // Aj malé obsadenie má byť vidieť.
            val used = if (space.used > 0) space.usedFraction.coerceAtLeast(0.01f) else 0f
            Box(Modifier.fillMaxWidth(used).fillMaxHeight().background(SPACE_USED))
        }
        val style = MaterialTheme.typography.bodySmall
        val color = MaterialTheme.colorScheme.onSurfaceVariant
        Text(stringResource(R.string.space_used, SpaceUsage.format(space.used), SpaceUsage.format(space.total)), style = style, color = color)
        Text(stringResource(R.string.space_free, SpaceUsage.format(space.free)), style = style, color = color)
    }
}

private val SPACE_USED = Color(0xFF2E9E4F)
private val SPACE_FREE = Color(0xFF2F7DE1)

@Composable
private fun statusText(s: SyncStatus): String = when (s) {
    SyncStatus.Disconnected -> stringResource(R.string.connect_dropbox)
    SyncStatus.Waiting -> stringResource(R.string.sync_waiting)
    SyncStatus.Running -> stringResource(R.string.sync_running)
    is SyncStatus.Failed -> s.message
    is SyncStatus.Done -> {
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(s.time))
        if (s.problems == 0) stringResource(R.string.sync_done, time) else stringResource(R.string.sync_problems, s.problems)
    }
}

@Composable
private fun ConnectedDialog(sync: SyncManager, onClose: () -> Unit) {
    LaunchedEffect(sync) { sync.refreshSpace() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Dropbox") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sync.email.isNotEmpty()) Text(stringResource(R.string.account, sync.email))
                Text(statusText(sync.status))
                sync.space?.let { SpaceBar(it) }
                Text(stringResource(R.string.connected_info))
            }
        },
        confirmButton = { TextButton(onClick = { sync.syncNow(); onClose() }) { Text(stringResource(R.string.sync_now)) } },
        dismissButton = { TextButton(onClick = { sync.disconnect(); onClose() }) { Text(stringResource(R.string.disconnect)) } },
    )
}

@Composable
private fun ConnectDialog(sync: SyncManager, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var code by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val noBrowser = stringResource(R.string.no_browser)
    AlertDialog(
        onDismissRequest = { if (!busy) onClose() },
        title = { Text(stringResource(R.string.connect_dropbox)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.connect_step_1))
                FilledTonalButton(onClick = {
                    error = try {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW, sync.beginConnect().toUri()))
                        null
                    } catch (e: ActivityNotFoundException) {
                        noBrowser
                    }
                }) { Text(stringResource(R.string.open_dropbox)) }
                Text(stringResource(R.string.connect_step_2))
                OutlinedTextField(code, { code = it }, singleLine = true, label = { Text(stringResource(R.string.code)) }, modifier = Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(enabled = code.isNotBlank() && !busy, onClick = {
                busy = true
                scope.launch {
                    error = sync.finishConnect(code)
                    busy = false
                    if (error == null) onClose()
                }
            }) { Text(if (busy) stringResource(R.string.connecting) else stringResource(R.string.connect)) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}
