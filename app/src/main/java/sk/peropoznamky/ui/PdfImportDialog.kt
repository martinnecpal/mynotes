package sk.peropoznamky.ui

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import sk.peropoznamky.PdfDoc
import sk.peropoznamky.PdfImport
import sk.peropoznamky.R
import sk.peropoznamky.model.PageRanges

private const val THUMB_SIDE = 360

/** Výber strán PDF: ťukaním na miniatúry alebo zápisom „1-3, 5“. */
@Composable
fun PdfImportDialog(import: PdfImport, onDismiss: () -> Unit, onConfirm: (Set<Int>) -> Unit) {
    val count = import.doc.pageCount
    val all = (0 until count).toSet()
    // Text je jediný stav; výber sa z neho počíta.
    var text by rememberSaveable { mutableStateOf(PageRanges.format(all)) }
    val parsed = PageRanges.parse(text, count)
    val selected = parsed.orEmpty()

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)) {
        Surface(
            Modifier.widthIn(max = 900.dp).fillMaxWidth(0.94f).fillMaxHeight(0.9f),
            shape = RoundedCornerShape(24.dp),
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.import_pdf), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.pdf_title, import.title, count), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        text, { text = it },
                        label = { Text(stringResource(R.string.pdf_pages)) },
                        isError = parsed == null,
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { text = PageRanges.format(all) }) { Text(stringResource(R.string.pdf_all)) }
                    TextButton(onClick = { text = "" }) { Text(stringResource(R.string.pdf_none)) }
                }
                LazyVerticalGrid(
                    GridCells.Adaptive(130.dp),
                    Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(count) { page ->
                        PageThumb(import.doc, page, page in selected) { on ->
                            text = PageRanges.format(if (on) selected + page else selected - page)
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
                    Button(onClick = { onConfirm(selected) }, enabled = selected.isNotEmpty(), modifier = Modifier.padding(start = 8.dp)) {
                        Text(stringResource(R.string.pdf_import_count, selected.size))
                    }
                }
            }
        }
    }
}

@Composable
private fun PageThumb(doc: PdfDoc, page: Int, selected: Boolean, onChange: (Boolean) -> Unit) {
    val bitmap by produceState<Bitmap?>(null, doc, page) {
        value = withContext(Dispatchers.IO) {
            try {
                doc.render(page, THUMB_SIDE)
            } catch (e: Exception) {
                Log.w("PdfImportDialog", "Miniatúra strany ${page + 1} sa nedá nakresliť", e)
                null
            }
        }
    }
    val shape = RoundedCornerShape(8.dp)
    Column(
        Modifier
            .clip(shape)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .border(if (selected) 2.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, shape)
            .toggleable(selected, role = Role.Checkbox, onValueChange = onChange)
            .padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.fillMaxWidth().height(160.dp), contentAlignment = Alignment.Center) {
            bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize()) }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(selected, onCheckedChange = null)
            Text("${page + 1}", Modifier.padding(start = 6.dp))
        }
    }
}
