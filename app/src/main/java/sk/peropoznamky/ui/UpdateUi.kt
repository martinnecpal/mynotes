package sk.peropoznamky.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import sk.peropoznamky.BuildConfig
import sk.peropoznamky.update.AppRelease
import sk.peropoznamky.update.UpdateManager
import sk.peropoznamky.update.UpdateState

/** Okná aktualizácie. [save] uloží poznámky a vráti, či sú všetky uložené. */
@Composable
fun UpdateDialogs(update: UpdateManager, save: suspend () -> Boolean) {
    when (val s = update.state) {
        UpdateState.Idle -> {}
        UpdateState.Checking -> Message("Zisťujem, či je nová verzia…", "Zrušiť", update::dismiss)
        UpdateState.UpToDate -> Message("Máš najnovšiu verziu (${versionLabel(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)}).", "Zavrieť", update::dismiss)
        is UpdateState.Failed -> Message(s.message, "Zavrieť", update::dismiss)
        is UpdateState.Available -> AvailableDialog(update, s.release, save)
        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Sťahujem aktualizáciu") },
            text = { LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = { TextButton(onClick = update::dismiss) { Text("Zrušiť") } },
        )
        is UpdateState.Confirm -> {
            val ctx = LocalContext.current
            LaunchedEffect(s) {
                ctx.startActivity(s.intent)
                update.onConfirmShown()
            }
        }
    }
}

private fun versionLabel(name: String, code: Int) = "$name, zostavenie ${code - AppRelease.BUILD_OFFSET}"

@Composable
private fun Message(text: String, button: String, onClose: () -> Unit) = AlertDialog(
    onDismissRequest = onClose,
    title = { Text("Aktualizácia") },
    text = { Text(text) },
    confirmButton = { TextButton(onClick = onClose) { Text(button) } },
)

@Composable
private fun AvailableDialog(update: UpdateManager, release: AppRelease, save: suspend () -> Boolean) {
    val ctx = LocalContext.current
    val allowed = update.canInstall()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (update.canInstall()) update.install(release, save)
    }
    AlertDialog(
        onDismissRequest = { update.later(release) },
        // Dotyk vedľa (napr. dlaňou pri písaní) nesmie ponuku odložiť.
        properties = DialogProperties(dismissOnClickOutside = false),
        title = { Text("Je dostupná nová verzia") },
        text = {
            Text(
                "Nová: ${versionLabel(release.name, release.versionCode)}\n" +
                    "Nainštalovaná: ${versionLabel(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)}\n\n" +
                    "Poznámky ostanú. Aplikácia sa pri inštalácii zavrie, potom ju znova otvor." +
                    if (allowed) "" else "\n\nNajprv treba raz povoliť inštaláciu z tejto aplikácie. Otvorí sa nastavenie; po povolení sa vráť späť.",
            )
        },
        confirmButton = {
            TextButton(onClick = {
                if (allowed) update.install(release, save) else {
                    update.onAskingPermission()
                    try {
                        permission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${ctx.packageName}".toUri()))
                    } catch (_: ActivityNotFoundException) {
                        update.install(release, save) // povolenie si vypýta systémový inštalátor
                    }
                }
            }) { Text("Aktualizovať") }
        },
        dismissButton = { TextButton(onClick = { update.later(release) }) { Text("Neskôr") } },
    )
}
