package sk.peropoznamky.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import sk.peropoznamky.model.PageFormat
import java.util.Locale

private const val INFINITE = "∞"
private const val CUSTOM = "vlastná"

/** Krátky popis veľkosti strany pre tlačidlo. */
fun PageFormat.label(): String = when {
    isInfinite -> "Bez strán"
    presetName != null -> presetName + if (landscape) " na šírku" else ""
    else -> "${mm(widthMm)} × ${mm(heightMm)} mm"
}

private fun mm(v: Float) = if (v % 1f == 0f) v.toInt().toString() else String.format(Locale("sk"), "%.1f", v)

private fun parseMm(t: String): Float? = t.trim().replace(',', '.').toFloatOrNull()
    ?.takeIf { it in PageFormat.MIN_MM..PageFormat.MAX_MM }

/** Výber veľkosti strany: predvoľby, vlastná veľkosť, otočenie, alebo nekonečné plátno. */
@Composable
fun PageFormatDialog(current: PageFormat, onDismiss: () -> Unit, onConfirm: (PageFormat) -> Unit) {
    var choice by remember { mutableStateOf(if (current.isInfinite) INFINITE else current.presetName ?: CUSTOM) }
    var landscape by remember { mutableStateOf(!current.isInfinite && current.landscape) }
    val base = if (current.isInfinite) PageFormat.A4 else current.portrait()
    var wText by remember { mutableStateOf(mm(base.widthMm)) }
    var hText by remember { mutableStateOf(mm(base.heightMm)) }

    val result: PageFormat? = when (choice) {
        INFINITE -> PageFormat.INFINITE
        CUSTOM -> {
            val w = parseMm(wText); val h = parseMm(hText)
            if (w == null || h == null) null else PageFormat(w, h).portrait().withLandscape(landscape)
        }
        else -> PageFormat.PRESETS.first { it.first == choice }.second.withLandscape(landscape)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Veľkosť strany") },
        text = {
            Column {
                for ((name, f) in PageFormat.PRESETS) {
                    ChoiceRow(choice == name, "$name  (${mm(f.widthMm)} × ${mm(f.heightMm)} mm)") { choice = name }
                }
                ChoiceRow(choice == CUSTOM, "Vlastná veľkosť") { choice = CUSTOM }
                if (choice == CUSTOM) {
                    Row(Modifier.padding(start = 48.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        MmField(wText, { wText = it }, "Šírka (mm)")
                        Text(" × ", Modifier.padding(horizontal = 4.dp))
                        MmField(hText, { hText = it }, "Výška (mm)")
                    }
                    if (result == null) {
                        Text(
                            "Zadaj rozmery od ${PageFormat.MIN_MM.toInt()} do ${PageFormat.MAX_MM.toInt()} mm.",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(start = 48.dp),
                        )
                    }
                }
                ChoiceRow(choice == INFINITE, "Bez strán (nekonečné plátno)") { choice = INFINITE }
                if (choice != INFINITE) {
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!landscape, { landscape = false }, label = { Text("Na výšku") })
                        FilterChip(landscape, { landscape = true }, label = { Text("Na šírku") })
                    }
                }
                Spacer(Modifier.padding(top = 8.dp))
                Text(
                    "Napísaný obsah ostane na mieste; ak sa nezmestí, pridajú sa strany. " +
                        "Nové poznámky dostanú túto veľkosť.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { result?.let(onConfirm) }, enabled = result != null) { Text("Použiť") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Zrušiť") } },
    )
}

@Composable
private fun ChoiceRow(selected: Boolean, text: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onClick)
        Text(text)
    }
}

@Composable
private fun MmField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value, onChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.width(130.dp),
    )
}
