package com.kanarek.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kanarek.HomeActivity
import com.kanarek.R
import com.kanarek.data.Station
import com.kanarek.files.FileEntries
import com.kanarek.files.FileFilter
import com.kanarek.files.FileHandoff
import com.kanarek.files.FileHandoffs
import com.kanarek.files.FileImports
import com.kanarek.files.FileListing
import com.kanarek.files.FileListings
import com.kanarek.files.FileType
import com.kanarek.files.Imported
import com.kanarek.files.NativeFile
import com.kanarek.files.NativeFiles
import com.kanarek.files.RecentFile
import com.kanarek.files.RecentFiles
import java.time.ZoneId

/** The Files destination: the list of what was opened, and one file at a time on top of it. */
/** Where Files reaches into the rest of the app. */
internal class FilesLinks(
    val stationsChanged: (List<Station>) -> Unit,
    val feedsAdded: (List<String>) -> Unit,
    val show: (page: Int) -> Unit,
)

@Composable
internal fun FilesPage(
    workspace: FilesWorkspace,
    operations: FileOperations,
    isActive: Boolean,
    onMenu: () -> Unit,
    onCodebench: () -> Unit,
    onScan: () -> Unit,
    links: FilesLinks,
) {
    val context = LocalContext.current
    val recents = remember(context) { RecentFiles.of(context) }
    val history by recents.files.collectAsStateWithLifecycle()
    val historyLoaded by recents.loaded.collectAsStateWithLifecycle()
    // Also on every return to the page, so a grant revoked meanwhile leaves the list.
    LaunchedEffect(isActive) { RecentFiles.post(context) { reconcile() } }
    LaunchedEffect(history) { workspace.settle(history) }

    val entries = FileEntries.merge(workspace.sources, history, workspace.listings)
        .filterNot { it.key in workspace.hidden || it.key in workspace.forgotten }
    val sources = entries.map { it.source }
    // Not keyed on the answers: one arriving must not restart the other queries. Coming back to
    // the page asks again about whatever a row is still missing.
    LaunchedEffect(sources, workspace.reopened, isActive) {
        // A stuck query can outlive the screen; keep the Activity out of it.
        val resolver = context.applicationContext.contentResolver
        val unknown = entries
            .filter { it.name == null || it.size == null || (it.mime == null && it.type == FileType.OTHER) }
            .map { it.source }
        FileListings.load(
            unknown,
            { uri, signal ->
                NativeFiles.openable(resolver, uri, signal)
                    .copy(mime = runCatching { resolver.getType(uri) }.getOrNull()?.take(100))
            },
        ) { file, listing ->
            // A later answer that tells less must not erase what an earlier one told.
            val known = workspace.listings[file]
            workspace.listings[file] = FileListing(
                listing.name ?: known?.name,
                listing.size ?: known?.size,
                listing.mime ?: known?.mime,
            )
            val uri = file.uri
            if (uri != null) RecentFiles.post(context) { describe(uri, listing.name, listing.size, listing.mime) }
        }
    }

    val source = workspace.selected
    LaunchedEffect(source, workspace.revision) { operations.inspect(source, workspace.revision) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), operations::receiveFiles)
    val save = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult(), operations::receiveSave)
    val openPicker = { operations.openPicker { picker.launch(arrayOf("*/*")) } }

    // Only while there is something to close: as a neighbour page this must not swallow Back.
    BackHandler(enabled = isActive && source != null) { workspace.close() }
    // On the list Back stops a copy rather than leaving the app under it.
    BackHandler(enabled = isActive && source == null && operations.running) { operations.cancel() }

    val snackbar = remember { SnackbarHostState() }
    val removed = stringResource(R.string.files_removed)
    val undo = stringResource(R.string.files_undo)
    // A removal becomes final when its Undo goes away, or on leaving the page.
    LaunchedEffect(workspace.hidden, isActive) {
        if (workspace.hidden.isEmpty()) return@LaunchedEffect
        val undone = isActive &&
            snackbar.showSnackbar(removed, undo, duration = SnackbarDuration.Long) == SnackbarResult.ActionPerformed
        if (undone) {
            workspace.restore()
        } else {
            val gone = workspace.commitRemovals()
            RecentFiles.post(context) { gone.forEach(::remove) }
        }
    }

    val done = operations.imported
    val report = done?.let { importReport(it) }.orEmpty()
    val show = stringResource(R.string.files_import_show)
    LaunchedEffect(done) {
        if (done == null) return@LaunchedEffect
        val result = snackbar.showSnackbar(report, show, duration = SnackbarDuration.Long)
        operations.importShown()
        if (result == SnackbarResult.ActionPerformed) {
            links.show(if (done.feeds) HomeActivity.PAGE_READER else HomeActivity.PAGE_PLAYER)
        }
    }

    val status: @Composable () -> Unit = {
        Column {
            if (operations.running) {
                CircularProgressIndicator()
                TextButton(onClick = operations::cancel) { Text(stringResource(R.string.open_with_cancel)) }
            } else if (workspace.hasPendingExport) {
                TextButton(onClick = operations::abandonPicker) { Text(stringResource(R.string.open_with_cancel)) }
            }
        }
    }

    // Held here, above the file screen, so the filter and the place in the list survive a visit.
    var filter by rememberSaveable { mutableStateOf(FileFilter.ALL) }
    val listState = rememberLazyListState()

    if (source != null) {
        OpenFile(workspace, operations, source, history, links, snackbar, { save.launch(it) }, status)
        return
    }

    FilesListScaffold(
        canOpen = entries.isNotEmpty() && !operations.busy,
        snackbar = snackbar,
        onMenu = onMenu,
        onCodebench = onCodebench,
        onOpen = openPicker,
    ) { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding)
        if (entries.isNotEmpty()) {
            FilesList(
                groups = FileEntries.group(entries, filter, System.currentTimeMillis(), ZoneId.systemDefault()),
                filter = filter,
                onFilter = { filter = it },
                busy = operations.busy,
                onOpen = workspace::openRow,
                onRemove = { workspace.hide(listOf(it.key)) },
                onClear = { workspace.hide(entries.map { it.key }) },
                modifier = modifier,
                listState = listState,
                status = {
                    Column {
                        operations.message?.let {
                            Text(stringResource(it), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        status()
                    }
                },
            )
        } else if (historyLoaded) {
            Column(modifier) {
                // A refused pick has nowhere else to say why.
                operations.message?.let {
                    Text(stringResource(it), Modifier.padding(horizontal = 16.dp))
                }
                status()
                FilesEmptyState(!operations.busy, openPicker, onScan, Modifier.weight(1f))
            }
        }
    }
}

/** The file screen for [source], including pointing a file that no longer opens at its new place. */
@Composable
private fun OpenFile(
    workspace: FilesWorkspace,
    operations: FileOperations,
    source: NativeFile,
    history: List<RecentFile>,
    links: FilesLinks,
    snackbar: SnackbarHostState,
    launchSave: (Intent) -> Unit,
    status: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val loaded = operations.matches(source, workspace.revision)
    // The old entry and the one picked instead of it, until the new one has actually opened.
    var replaced by rememberSaveable { mutableStateOf<String?>(null) }
    var replacedBy by rememberSaveable { mutableStateOf<String?>(null) }
    val replacement = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val old = workspace.selected?.uri
        if (uri != null) {
            operations.receiveFiles(listOf(uri))
            if (old != null && old != uri && workspace.selected?.uri == uri) {
                // Picking again after a candidate that failed still replaces the original entry.
                if (old.toString() != replacedBy) replaced = old.toString()
                replacedBy = uri.toString()
            }
        }
    }
    val read = loaded && operations.inspection != null
    LaunchedEffect(source, read) {
        val old = replaced
        if (old != null && old != replacedBy && read && source.uri?.toString() == replacedBy) {
            val gone = Uri.parse(old)
            workspace.drop(gone)
            RecentFiles.post(context) { remove(gone) }
            replaced = null
            replacedBy = null
        }
    }

    val entry = FileEntries.entry(source, history.firstOrNull { it.uri == source.uri }, workspace.listings[source])
    val info = operations.inspection.takeIf { loaded }
    // The same name on the screen, in the share sheet and on a saved copy.
    val named = info?.let { found ->
        entry.name?.let { found.copy(metadata = found.metadata.copy(name = it)) } ?: found
    }
    val kind = info?.let { FileHandoffs.kindOf(entry.type, it.preview.text) }
    var handoff by remember(source, workspace.revision) { mutableStateOf<FileHandoff?>(null) }
    var offered by remember(source, workspace.revision) { mutableStateOf(true) }
    LaunchedEffect(source, workspace.revision, kind) {
        if (kind == null) return@LaunchedEffect
        handoff = FileImports.read(context.applicationContext.contentResolver, source, kind)
        offered = handoff != null
    }
    FileScreen(
        FileScreenState(
            entry = entry,
            info = named,
            failed = loaded && operations.failure,
            hash = operations.hash.takeIf { loaded },
            busy = operations.busy,
            message = operations.message,
            canShare = source.uri != null || (source.inlineText?.length ?: 0) <= 64 * 1024,
            offer = kind?.takeIf { offered }?.let { FileOffer(it == FileType.OPML, handoff) },
        ),
        FileScreenActions(
            back = workspace::close,
            remove = { workspace.hide(listOf(entry.key)) },
            share = { named?.let { operations.share(source, it) } },
            save = { named?.let { found -> operations.requestSave(source, found, launchSave) } },
            hash = { operations.computeHash(source) },
            retry = { workspace.select(source) },
            pickAgain = { operations.openPicker { replacement.launch(arrayOf("*/*")) } },
            import = { handoff?.let { operations.import(it, links.stationsChanged, links.feedsAdded) } },
        ),
        snackbar = snackbar,
        status = status,
    )
}

@Composable
private fun importReport(done: Imported): String {
    if (done.added == 0) return stringResource(R.string.files_added_nothing)
    val added = if (done.feeds) R.plurals.files_added_feeds else R.plurals.files_added_stations
    val report = pluralStringResource(added, done.added, done.added)
    if (done.present == 0) return report
    return report + " · " + pluralStringResource(R.plurals.files_already_there, done.present, done.present)
}

/** The list page around its content: title, scanner, Undo and the button that opens more. */
@Composable
internal fun FilesListScaffold(
    canOpen: Boolean,
    snackbar: SnackbarHostState,
    onMenu: () -> Unit,
    onCodebench: () -> Unit,
    onOpen: () -> Unit,
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.files_title)) },
                navigationIcon = {
                    IconButton(onClick = onMenu) {
                        Icon(Icons.Filled.Menu, contentDescription = stringResource(R.string.menu))
                    }
                },
                actions = {
                    IconButton(onClick = onCodebench) {
                        Icon(Icons.Filled.QrCodeScanner, contentDescription = Bench.CODE.label)
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        floatingActionButton = {
            if (canOpen) {
                ExtendedFloatingActionButton(
                    onClick = onOpen,
                    // The extended FAB drops the text's semantics, so the icon carries the name.
                    icon = { Icon(Icons.Filled.FolderOpen, contentDescription = stringResource(R.string.files_open)) },
                    text = { Text(stringResource(R.string.files_open)) },
                )
            }
        },
        content = content,
    )
}

/** What an empty workspace offers: the two ways in, and what opening a file does and does not do. */
@Composable
internal fun FilesEmptyState(
    enabled: Boolean,
    onOpen: () -> Unit,
    onScan: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
    ) {
        Text(
            stringResource(R.string.files_empty_title),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Text(
            stringResource(R.string.files_empty_privacy),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onOpen, enabled = enabled) { Text(stringResource(R.string.files_open)) }
        TextButton(onClick = onScan) { Text(stringResource(R.string.files_scan)) }
        Text(
            stringResource(R.string.files_empty_share),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
