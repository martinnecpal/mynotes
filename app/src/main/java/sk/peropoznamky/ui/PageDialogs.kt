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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import sk.peropoznamky.R
import sk.peropoznamky.model.PageFormat
import java.util.Locale

private const val INFINITE = "∞"
private const val CUSTOM = "custom"

/** Krátky popis veľkosti strany pre tlačidlo. */
@Composable
fun PageFormat.label(): String = when {
    isInfinite -> stringResource(R.string.no_pages)
    presetName != null -> presetName?.let { if (landscape) stringResource(R.string.size_landscape, it) else it }.orEmpty()
    else -> stringResource(R.string.size_mm, mm(widthMm), mm(heightMm))
}

private fun mm(v: Float) = if (v % 1f == 0f) v.toInt().toString() else String.format(Locale.getDefault(), "%.1f", v)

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
        title = { Text(stringResource(R.string.page_size)) },
        text = {
            Column {
                for ((name, f) in PageFormat.PRESETS) {
                    ChoiceRow(choice == name, stringResource(R.string.size_preset, name, mm(f.widthMm), mm(f.heightMm))) { choice = name }
                }
                ChoiceRow(choice == CUSTOM, stringResource(R.string.custom_size)) { choice = CUSTOM }
                if (choice == CUSTOM) {
                    Row(Modifier.padding(start = 48.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        MmField(wText, { wText = it }, stringResource(R.string.width_mm))
                        Text(" × ", Modifier.padding(horizontal = 4.dp))
                        MmField(hText, { hText = it }, stringResource(R.string.height_mm))
                    }
                    if (result == null) {
                        Text(
                            stringResource(R.string.size_range, PageFormat.MIN_MM.toInt(), PageFormat.MAX_MM.toInt()),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(start = 48.dp),
                        )
                    }
                }
                ChoiceRow(choice == INFINITE, stringResource(R.string.no_pages_infinite)) { choice = INFINITE }
                if (choice != INFINITE) {
                    Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(!landscape, { landscape = false }, label = { Text(stringResource(R.string.portrait)) })
                        FilterChip(landscape, { landscape = true }, label = { Text(stringResource(R.string.landscape)) })
                    }
                }
                Spacer(Modifier.padding(top = 8.dp))
                Text(
                    stringResource(R.string.page_size_info),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = { TextButton(onClick = { result?.let(onConfirm) }, enabled = result != null) { Text(stringResource(R.string.apply)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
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
