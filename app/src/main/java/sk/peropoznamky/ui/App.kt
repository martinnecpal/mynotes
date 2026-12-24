package sk.peropoznamky.ui

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.DriveFileMove
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.PostAdd
import androidx.compose.material.icons.filled.Reorder
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import sk.peropoznamky.Exporter
import sk.peropoznamky.MiniMapView
import sk.peropoznamky.NoteCanvasView
import sk.peropoznamky.NotesViewModel
import sk.peropoznamky.R
import sk.peropoznamky.Tool
import sk.peropoznamky.ToolSettings
import sk.peropoznamky.displayTitle
import sk.peropoznamky.formatDateTime
import sk.peropoznamky.model.NoteEditor
import sk.peropoznamky.model.PageFormat
import sk.peropoznamky.model.Paper
import sk.peropoznamky.model.Trash
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val PEN_COLORS = listOf(0xFF1A1A1A, 0xFF1E5BD8, 0xFFD32F2F, 0xFF2E7D32, 0xFFEF6C00, 0xFF7B1FA2).map { it.toInt() }
private val HIGHLIGHTER_COLORS = listOf(0x80FFE600, 0x8076FF03, 0x80FF4081, 0x8040C4FF, 0x80FFAB40).map { it.toInt() }
private val PEN_SIZES = listOf(1.5f, 2.5f, 4.5f, 8f)
private val HIGHLIGHTER_SIZES = listOf(10f, 18f, 30f)
private val ERASER_SIZES = listOf(6f, 12f, 24f, 48f)

@Composable
fun App(vm: NotesViewModel) {
    val ctx = LocalContext.current
    val scheme = if (Build.VERSION.SDK_INT >= 31) dynamicLightColorScheme(ctx) else lightColorScheme()
    MaterialTheme(colorScheme = scheme) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            MainScreen(vm)
        }
    }
}

@Composable
private fun MainScreen(vm: NotesViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var settings by remember { mutableStateOf(ToolSettings()) }
    var showList by rememberSaveable { mutableStateOf(true) }
    var renameOpen by remember { mutableStateOf(false) }
    var moveOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    var canvasView by remember { mutableStateOf<NoteCanvasView?>(null) }
    var pageDialogOpen by remember { mutableStateOf(false) }
    var deletePage by remember { mutableStateOf<Int?>(null) }
    /** Stred viditeľnej časti (y vo svete) – z neho sa počíta aktuálna strana. */
    var viewCenterY by remember { mutableFloatStateOf(0f) }
    val editor = vm.editor
    val revision = vm.revision

    LaunchedEffect(vm.error) {
        vm.error?.let {
            Toast.makeText(ctx, it, Toast.LENGTH_LONG).show()
            vm.error = null
        }
    }

    val metrics = ctx.resources.displayMetrics
    fun export(uri: android.net.Uri?, pdf: Boolean) {
        val note = vm.editor?.note?.snapshot() ?: return
        if (uri == null) return
        scope.launch {
            val ok = try {
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(uri)?.use { out ->
                        if (pdf) Exporter.writePdf(note, out, metrics.density, metrics.densityDpi, ctx.cacheDir)
                        else Exporter.writePng(note, out, metrics.density, ctx.cacheDir)
                    } ?: false
                }
            } catch (e: Exception) {
                false
            }
            Toast.makeText(ctx, if (ok) R.string.saved else R.string.export_failed, Toast.LENGTH_SHORT).show()
        }
    }
    val pdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { export(it, true) }
    val pngLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { export(it, false) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::openPdf) }
    val backupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { it?.let(vm::exportAll) }
    val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::importAll) }
    fun fileName(ext: String) = (editor?.note?.title ?: "note").replace(Regex("[\\\\/:*?\"<>|]"), "_") + ext

    Row(Modifier.fillMaxSize().systemBarsPadding()) {
        AnimatedVisibility(showList, enter = expandHorizontally(), exit = shrinkHorizontally()) {
            Row {
                NoteList(
                    vm = vm,
                    selectedKey = editor?.note?.key,
                    editor = editor,
                    revision = revision,
                    canvasView = canvasView,
                )
                VerticalDivider()
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            // Horný riadok: menu, názov, späť/znova, ďalšie
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { showList = !showList }) { Icon(Icons.Filled.Menu, stringResource(R.string.note_list)) }
                Text(
                    editor?.note?.title ?: "",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).clickable(enabled = editor != null) { renameOpen = true }.padding(8.dp),
                )
                // revision číta stav, aby sa tlačidlá prekreslili po zmene
                val canUndo = revision >= 0 && editor?.canUndo == true
                val canRedo = revision >= 0 && editor?.canRedo == true
                if (editor != null && revision >= 0 && editor.note.paged) {
                    val note = editor.note
                    PageMenu(
                        page = note.pageAt(viewCenterY),
                        count = note.pageCount,
                        onGoTo = { canvasView?.showPage(it) },
                        onInsertAfter = { p ->
                            editor.insertPage(p + 1)
                            canvasView?.showPage(p + 1)
                        },
                        onAppend = {
                            editor.insertPage(note.pageCount)
                            canvasView?.showPage(note.pageCount - 1)
                        },
                        onDelete = { p -> if (editor.pageHasContent(p)) deletePage = p else editor.deletePage(p) },
                    )
                }
                IconButton(onClick = { editor?.undo() }, enabled = canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, stringResource(R.string.undo)) }
                IconButton(onClick = { editor?.redo() }, enabled = canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, stringResource(R.string.redo)) }
                IconButton(onClick = { canvasView?.fitToContent() }) { Icon(Icons.Filled.FitScreen, stringResource(R.string.fit_content)) }
                TextButton(onClick = { canvasView?.resetZoom() }) { Text(stringResource(R.string.zoom_100)) }
                MoreMenu(
                    onImport = { importLauncher.launch(arrayOf("application/pdf")) },
                    onPdf = { pdfLauncher.launch(fileName(".pdf")) },
                    onPng = { pngLauncher.launch(fileName(".png")) },
                    hasNote = editor != null,
                    onRename = { renameOpen = true },
                    onMove = { moveOpen = true },
                    onDelete = { deleteOpen = true },
                    onTrash = vm::openTrash,
                    onExportAll = { backupLauncher.launch("Pero Poznamky ${SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())}.zip") },
                    // Niektoré úložiská typ ZIP neurčia správne, preto aj všeobecný typ.
                    onImportAll = { restoreLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) },
                    onUpdate = vm.update?.let { it::checkNow },
                    onExit = {
                        // najprv uložiť, potom zavrieť a odstrániť z nedávnych aplikácií
                        scope.launch {
                            vm.saveNow()
                            ctx.findActivity()?.finishAndRemoveTask()
                        }
                    },
                )
            }
            HorizontalDivider()
            ToolBar(
                settings = settings,
                onChange = { settings = it },
                paper = editor?.note?.paper ?: Paper.LINES,
                onPaper = { editor?.setPaper(it) },
                pageFormat = editor?.note?.pageFormat ?: PageFormat.INFINITE,
                onPageFormat = { pageDialogOpen = true },
                pageFormatEnabled = editor != null && editor.note.pdf == null,
            )
            HorizontalDivider()
            AndroidView(
                factory = {
                    NoteCanvasView(it).also { v ->
                        canvasView = v
                        vm.isDrawing = { v.isDrawing }
                        v.viewportListeners.add { r -> viewCenterY = r.centerY() }
                    }
                },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                update = { v ->
                    v.editor = editor
                    v.settings = settings
                    if (revision >= 0) v.refresh()
                },
                onRelease = { vm.isDrawing = { false } },
            )
        }
    }

    vm.update?.let { UpdateDialogs(it, vm::saveBeforeUpdate) }
    vm.backup?.let { BackupDialog(it, vm::closeBackup) }
    vm.trash?.let { TrashDialog(vm, it) }
    vm.unreadable?.let { UnreadableDialog(vm, it) }
    vm.pdfImport?.let { PdfImportDialog(it, onDismiss = vm::cancelImport, onConfirm = vm::importPages) }
    if (renameOpen && editor != null) {
        var text by remember { mutableStateOf(editor.note.title) }
        AlertDialog(
            onDismissRequest = { renameOpen = false },
            title = { Text(stringResource(R.string.rename_note)) },
            text = { OutlinedTextField(text, { text = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { editor.rename(text); renameOpen = false }) { Text(stringResource(R.string.save)) } },
            dismissButton = { TextButton(onClick = { renameOpen = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (pageDialogOpen && editor != null) {
        PageFormatDialog(
            current = editor.note.pageFormat,
            onDismiss = { pageDialogOpen = false },
            onConfirm = { f ->
                pageDialogOpen = false
                val wasPaged = editor.note.paged
                vm.setPageFormat(f)
                if (editor.note.paged) canvasView?.fitPageWidth(if (wasPaged) canvasView?.currentPage() ?: 0 else 0)
            },
        )
    }
    deletePage?.let { p ->
        if (editor == null) return@let
        AlertDialog(
            onDismissRequest = { deletePage = null },
            title = { Text(stringResource(R.string.page_delete_question, p + 1)) },
            text = { Text(stringResource(R.string.page_delete_text)) },
            confirmButton = { TextButton(onClick = { editor.deletePage(p); deletePage = null }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { deletePage = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    if (moveOpen && editor != null) {
        MoveDialog(vm.projects, editor.note.project, onDismiss = { moveOpen = false }, onConfirm = { moveOpen = false; vm.moveCurrent(it) })
    }
    if (deleteOpen && editor != null) {
        AlertDialog(
            onDismissRequest = { deleteOpen = false },
            title = { Text(stringResource(R.string.delete_note_question)) },
            text = { Text(stringResource(R.string.delete_note_text, editor.note.title, Trash.KEEP_DAYS)) },
            confirmButton = { TextButton(onClick = { vm.deleteCurrent(); deleteOpen = false }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton(onClick = { deleteOpen = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

@Composable
private fun NoteList(
    vm: NotesViewModel,
    selectedKey: String?,
    editor: NoteEditor?,
    revision: Int,
    canvasView: NoteCanvasView?,
) {
    val notes = vm.notes
    Column(Modifier.width(280.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            ProjectMenu(vm, Modifier.weight(1f))
            FilledTonalButton(onClick = vm::newNote) {
                Icon(Icons.Filled.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.new_note))
            }
        }
        vm.sync?.let { SyncRow(it) }
        if (notes.isEmpty()) {
            Text(
                stringResource(R.string.no_notes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(16.dp),
            )
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(notes, key = { it.key }) { n ->
                val selected = n.key == selectedKey
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .clickable { vm.open(n.key) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                ) {
                    Text(
                        n.displayTitle(), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                        color = if (n.unreadable) MaterialTheme.colorScheme.error else Color.Unspecified,
                    )
                    Text(formatDateTime(n.modified), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        HorizontalDivider()
        Text(
            stringResource(R.string.preview_hint),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 4.dp),
        )
        MiniMap(editor, revision, canvasView, Modifier.fillMaxWidth().height(210.dp).padding(start = 8.dp, end = 8.dp, bottom = 8.dp))
    }
}

/** Náhľad celej poznámky prepojený s plátnom. */
@Composable
private fun MiniMap(editor: NoteEditor?, revision: Int, canvasView: NoteCanvasView?, modifier: Modifier) {
    AndroidView(
        factory = { MiniMapView(it) },
        modifier = modifier.clip(RoundedCornerShape(8.dp)),
        update = { mm ->
            mm.setNote(editor?.note, revision)
            val linked = mm.tag as? Pair<*, *>
            if (canvasView != null && linked?.first !== canvasView) {
                (linked?.first as? NoteCanvasView)?.viewportListeners?.remove(linked.second)
                val listener: (android.graphics.RectF) -> Unit = { mm.setViewport(it) }
                canvasView.viewportListeners.add(listener)
                mm.onNavigate = { x, y -> canvasView.centerOn(x, y) }
                mm.tag = canvasView to listener
                mm.setViewport(canvasView.currentViewport)
            }
        },
        onRelease = { mm ->
            val linked = mm.tag as? Pair<*, *>
            (linked?.first as? NoteCanvasView)?.viewportListeners?.remove(linked.second)
            mm.tag = null
        },
    )
}

@Composable
private fun MoreMenu(onImport: () -> Unit, onPdf: () -> Unit, onPng: () -> Unit, hasNote: Boolean, onRename: () -> Unit, onMove: () -> Unit, onDelete: () -> Unit, onTrash: () -> Unit, onExportAll: () -> Unit, onImportAll: () -> Unit, onUpdate: (() -> Unit)?, onExit: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, stringResource(R.string.more)) }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text(stringResource(R.string.import_pdf)) }, leadingIcon = { Icon(Icons.Filled.FileOpen, null) }, onClick = { open = false; onImport() })
            HorizontalDivider()
            DropdownMenuItem(text = { Text(stringResource(R.string.export_pdf)) }, leadingIcon = { Icon(Icons.Filled.PictureAsPdf, null) }, enabled = hasNote, onClick = { open = false; onPdf() })
            DropdownMenuItem(text = { Text(stringResource(R.string.export_png)) }, leadingIcon = { Icon(Icons.Filled.Image, null) }, enabled = hasNote, onClick = { open = false; onPng() })
            DropdownMenuItem(text = { Text(stringResource(R.string.rename)) }, leadingIcon = { Icon(Icons.Filled.DriveFileRenameOutline, null) }, enabled = hasNote, onClick = { open = false; onRename() })
            DropdownMenuItem(text = { Text(stringResource(R.string.move_to_project)) }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.DriveFileMove, null) }, enabled = hasNote, onClick = { open = false; onMove() })
            DropdownMenuItem(text = { Text(stringResource(R.string.delete_note)) }, leadingIcon = { Icon(Icons.Filled.Delete, null) }, enabled = hasNote, onClick = { open = false; onDelete() })
            HorizontalDivider()
            DropdownMenuItem(text = { Text(stringResource(R.string.trash)) }, leadingIcon = { Icon(Icons.Filled.RestoreFromTrash, null) }, onClick = { open = false; onTrash() })
            DropdownMenuItem(text = { Text(stringResource(R.string.export_all)) }, leadingIcon = { Icon(Icons.Filled.Archive, null) }, onClick = { open = false; onExportAll() })
            DropdownMenuItem(text = { Text(stringResource(R.string.import_backup)) }, leadingIcon = { Icon(Icons.Filled.Unarchive, null) }, onClick = { open = false; onImportAll() })
            HorizontalDivider()
            if (onUpdate != null) {
                DropdownMenuItem(text = { Text(stringResource(R.string.check_update)) }, leadingIcon = { Icon(Icons.Filled.SystemUpdate, null) }, onClick = { open = false; onUpdate() })
            }
            DropdownMenuItem(text = { Text(stringResource(R.string.exit_app)) }, leadingIcon = { Icon(Icons.AutoMirrored.Filled.ExitToApp, null) }, onClick = { open = false; onExit() })
        }
    }
}

@Composable
private fun ToolBar(
    settings: ToolSettings,
    onChange: (ToolSettings) -> Unit,
    paper: Paper,
    onPaper: (Paper) -> Unit,
    pageFormat: PageFormat,
    onPageFormat: () -> Unit,
    pageFormatEnabled: Boolean,
) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        ToolButton(Icons.Filled.Edit, stringResource(R.string.pen), settings.tool == Tool.PEN) { onChange(settings.copy(tool = Tool.PEN)) }
        ToolButton(Icons.Filled.BorderColor, stringResource(R.string.highlighter), settings.tool == Tool.HIGHLIGHTER) { onChange(settings.copy(tool = Tool.HIGHLIGHTER)) }
        ToolButton(AppIcons.Eraser, stringResource(R.string.eraser), settings.tool == Tool.ERASER) { onChange(settings.copy(tool = Tool.ERASER)) }
        Sep()

        when (settings.tool) {
            Tool.PEN -> {
                PEN_COLORS.forEach { c -> ColorDot(c, settings.penColor == c) { onChange(settings.copy(penColor = c)) } }
                Sep()
                PEN_SIZES.forEach { s -> SizeDot(s, PEN_SIZES, settings.penSizeDp == s) { onChange(settings.copy(penSizeDp = s)) } }
            }
            Tool.HIGHLIGHTER -> {
                HIGHLIGHTER_COLORS.forEach { c -> ColorDot(c, settings.highlighterColor == c) { onChange(settings.copy(highlighterColor = c)) } }
                Sep()
                HIGHLIGHTER_SIZES.forEach { s -> SizeDot(s, HIGHLIGHTER_SIZES, settings.highlighterSizeDp == s) { onChange(settings.copy(highlighterSizeDp = s)) } }
            }
            Tool.ERASER -> {
                Text(stringResource(R.string.eraser_size), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 8.dp))
                ERASER_SIZES.forEach { s -> SizeDot(s, ERASER_SIZES, settings.eraserSizeDp == s) { onChange(settings.copy(eraserSizeDp = s)) } }
            }
        }
        Sep()
        ToolButton(Icons.Filled.CropSquare, stringResource(R.string.paper_blank), paper == Paper.BLANK) { onPaper(Paper.BLANK) }
        ToolButton(Icons.Filled.Reorder, stringResource(R.string.paper_lines), paper == Paper.LINES) { onPaper(Paper.LINES) }
        ToolButton(Icons.Filled.GridOn, stringResource(R.string.paper_grid), paper == Paper.GRID) { onPaper(Paper.GRID) }
        TextButton(onClick = onPageFormat, enabled = pageFormatEnabled) {
            Icon(Icons.Filled.Description, stringResource(R.string.page_size), Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(pageFormat.label())
        }
        Sep()
        ToolButton(Icons.Filled.TouchApp, stringResource(R.string.finger_draws), settings.fingerDraws) {
            onChange(settings.copy(fingerDraws = !settings.fingerDraws))
        }
    }
}

/** Ukazovateľ „Strana x / n“ s ponukou na prechod, pridanie a zmazanie strán. */
@Composable
private fun PageMenu(
    page: Int,
    count: Int,
    onGoTo: (Int) -> Unit,
    onInsertAfter: (Int) -> Unit,
    onAppend: () -> Unit,
    onDelete: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(stringResource(R.string.page_of, page + 1, count))
            Icon(Icons.Filled.ArrowDropDown, null)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.page_append)) },
                leadingIcon = { Icon(Icons.Filled.PostAdd, null) },
                onClick = { open = false; onAppend() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.page_insert, page + 1)) },
                leadingIcon = { Icon(Icons.Filled.Add, null) },
                onClick = { open = false; onInsertAfter(page) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.page_delete, page + 1)) },
                leadingIcon = { Icon(Icons.Filled.Delete, null) },
                enabled = count > 1,
                onClick = { open = false; onDelete(page) },
            )
            HorizontalDivider()
            for (i in 0 until count) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.page_number, i + 1), fontWeight = if (i == page) FontWeight.SemiBold else FontWeight.Normal) },
                    onClick = { open = false; onGoTo(i) },
                )
            }
        }
    }
}

@Composable
private fun Sep() = VerticalDivider(Modifier.height(28.dp).padding(horizontal = 4.dp))

@Composable
private fun ToolButton(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    IconToggleButton(
        checked = selected,
        onCheckedChange = { onClick() },
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent),
    ) {
        Icon(icon, label, tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ColorDot(argb: Int, selected: Boolean, onClick: () -> Unit) {
    val c = Color(argb).copy(alpha = 1f)
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .border(if (selected) 2.dp else 0.dp, if (selected) MaterialTheme.colorScheme.primary else Color.Transparent, CircleShape)
            .padding(6.dp)
            .clip(CircleShape)
            .background(c),
    )
}

@Composable
private fun SizeDot(size: Float, all: List<Float>, selected: Boolean, onClick: () -> Unit) {
    val rank = all.indexOf(size)
    val d = (6 + rank * 6).dp
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(d).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface))
    }
}

private tailrec fun android.content.Context.findActivity(): android.app.Activity? = when (this) {
    is android.app.Activity -> this
    is android.content.ContextWrapper -> baseContext.findActivity()
    else -> null
}
