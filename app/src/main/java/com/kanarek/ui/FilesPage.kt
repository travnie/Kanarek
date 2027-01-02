package com.kanarek.ui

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kanarek.R
import com.kanarek.files.FileEntries
import com.kanarek.files.FileFilter
import com.kanarek.files.FileListings
import com.kanarek.files.NativeFiles
import com.kanarek.files.RecentFiles
import java.time.ZoneId

/** The Files destination: the list of what was opened, and one file at a time on top of it. */
@Composable
internal fun FilesPage(
    workspace: FilesWorkspace,
    operations: FileOperations,
    isActive: Boolean,
    onMenu: () -> Unit,
    onCodebench: () -> Unit,
    onScan: () -> Unit,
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
    // Keyed on the files alone: an arriving answer must not restart the other queries.
    LaunchedEffect(sources, workspace.reopened) {
        // A stuck query can outlive the screen; keep the Activity out of it.
        val resolver = context.applicationContext.contentResolver
        val unknown = entries.filter { it.name == null || it.size == null }.map { it.source }
        FileListings.load(
            unknown.filterNot { it in workspace.listings },
            { uri, signal -> NativeFiles.openable(resolver, uri, signal) },
        ) { file, listing ->
            workspace.listings[file] = listing
            val uri = file.uri
            if (uri != null) RecentFiles.post(context) { describe(uri, listing.name, listing.size) }
        }
    }

    val source = workspace.selected
    LaunchedEffect(source, workspace.revision) { operations.inspect(source, workspace.revision) }
    val loaded = operations.matches(source, workspace.revision)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), operations::receiveFiles)
    val save = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult(), operations::receiveSave)
    // Points a file that no longer opens at its new place; the old entry goes once that worked.
    val replacement = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val old = workspace.selected?.uri
        if (uri != null) {
            operations.receiveFiles(listOf(uri))
            if (old != null && old != uri && workspace.selected?.uri == uri) {
                workspace.drop(old)
                RecentFiles.post(context) { remove(old) }
            }
        }
    }
    val openPicker = { operations.openPicker { picker.launch(arrayOf("*/*")) } }

    // Only while there is something to close: as a neighbour page this must not swallow Back.
    BackHandler(enabled = isActive && source != null) { workspace.close() }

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
        val saved = history.firstOrNull { it.uri == source.uri }
        val entry = FileEntries.entry(source, saved, workspace.listings[source])
        val info = operations.inspection.takeIf { loaded }
        // The same name on the screen, in the share sheet and on a saved copy.
        val named = info?.let { found ->
            entry.name?.let { found.copy(metadata = found.metadata.copy(name = it)) } ?: found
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
            ),
            FileScreenActions(
                back = workspace::close,
                remove = { workspace.hide(listOf(entry.key)) },
                share = { named?.let { operations.share(source, it) } },
                save = { named?.let { info -> operations.requestSave(source, info) { save.launch(it) } } },
                hash = { operations.computeHash(source) },
                retry = { workspace.select(source) },
                pickAgain = { operations.openPicker { replacement.launch(arrayOf("*/*")) } },
            ),
            status = status,
        )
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
            val now = System.currentTimeMillis()
            FilesList(
                groups = FileEntries.group(entries, filter, now, ZoneId.systemDefault()),
                filter = filter,
                onFilter = { filter = it },
                now = now,
                busy = operations.busy,
                onOpen = { entry ->
                    val uri = entry.source.uri
                    if (entry.openedAt != null && uri != null) workspace.open(uri) else workspace.select(entry.source)
                },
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
            FilesEmptyState(!operations.busy, openPicker, onScan, modifier)
        }
    }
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
                    icon = { Icon(Icons.Filled.FolderOpen, contentDescription = null) },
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
