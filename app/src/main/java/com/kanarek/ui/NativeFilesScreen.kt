package com.kanarek.ui

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.result.ActivityResult
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.kanarek.R
import com.kanarek.files.FileListing
import com.kanarek.files.FileListings
import com.kanarek.files.IncomingBenchFile
import com.kanarek.files.IncomingBenchFiles
import com.kanarek.files.MAX_WORKSPACE_FILES
import com.kanarek.files.NativeFile
import com.kanarek.files.NativeFiles
import com.kanarek.files.NativeInspection
import com.kanarek.files.RecentFile
import com.kanarek.files.RecentFiles
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch

internal class FilesWorkspace(
    private val savedUris: MutableState<ArrayList<String>>,
    private val selectedKey: MutableState<String?>,
    private val exportPending: MutableState<Boolean>,
    private val pendingSourceKey: MutableState<String?> = mutableStateOf(null),
    private val onOpened: (List<Uri>) -> Unit = {},
) {
    // Shared text stays in memory; no document content in saved-instance bundles.
    private var inlineFiles by mutableStateOf<List<NativeFile>>(emptyList())
    // Provider names are session-only too.
    val listings = mutableStateMapOf<NativeFile, FileListing>()
    // Bumped when files are opened again, so their rows are asked again.
    var reopened by mutableStateOf(0)
        private set
    var unfinishedExport by exportPending
    val hasPendingExport get() = pendingSourceKey.value != null
    var revision by mutableStateOf(0)
        private set
    val sources: List<NativeFile>
        get() = savedUris.value.map { NativeFile(Uri.parse(it)) } +
            inlineFiles
    val selected: NativeFile?
        get() = sources.firstOrNull { key(it) == selectedKey.value }

    fun add(uris: List<Uri>): Boolean {
        if (uris.isEmpty() || uris.any { !NativeFiles.allowed(it) }) return false
        val merged = (savedUris.value + uris.map(Uri::toString)).distinct()
        if (merged.size + inlineFiles.size > MAX_WORKSPACE_FILES) return false
        savedUris.value = ArrayList(merged)
        uris.forEach { listings.remove(NativeFile(it)) }
        reopened++
        // Reopening an existing URI can renew a temporary permission; select and
        // reinspect it instead of treating a valid duplicate as a limit error.
        uris.firstOrNull()?.let { selectedKey.value = it.toString() }
        revision++
        onOpened(uris)
        return true
    }

    fun add(source: IncomingBenchFile): Boolean {
        source.inlineText?.let {
            // One row per delivery: list keys must stay unique.
            if (inlineFiles.any { file -> file.inlineId == source.id }) return true
            if (savedUris.value.size + inlineFiles.size >= MAX_WORKSPACE_FILES) return false
            if (inlineFiles.sumOf { file -> file.inlineText?.encodeToByteArray()?.size ?: 0 } +
                it.encodeToByteArray().size > IncomingBenchFiles.MAX_PREVIEW_BYTES) return false
            val file = NativeFile(null, it, source.id)
            inlineFiles = inlineFiles + file
            selectedKey.value = key(file)
            revision++
            return true
        }
        return add(source.attachmentUris)
    }

    fun select(source: NativeFile) {
        selectedKey.value = key(source)
        revision++
    }

    fun remove(source: NativeFile) {
        if (source.uri == null) inlineFiles = inlineFiles.filterNot { it == source }
        else savedUris.value = ArrayList(savedUris.value.filterNot { it == source.uri.toString() })
        if (selectedKey.value == key(source)) selectedKey.value = null
        listings.remove(source)
    }

    fun beginExport(source: NativeFile) {
        pendingSourceKey.value = key(source)
        unfinishedExport = true
    }

    fun takeExportSource(): NativeFile? {
        val pending = pendingSourceKey.value
        pendingSourceKey.value = null
        return sources.firstOrNull { key(it) == pending }
    }

    fun clear() {
        savedUris.value = arrayListOf()
        selectedKey.value = null
        inlineFiles = emptyList()
        listings.clear()
    }

    fun key(source: NativeFile): String = source.uri?.toString() ?: "shared-text:${source.inlineId}"
}

@Composable
internal fun rememberFilesWorkspace(): FilesWorkspace {
    val uris = rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val selection = rememberSaveable { mutableStateOf<String?>(null) }
    val exportPending = rememberSaveable { mutableStateOf(false) }
    val pendingSourceKey = rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current.applicationContext
    return remember(uris, selection, exportPending, pendingSourceKey) {
        FilesWorkspace(uris, selection, exportPending, pendingSourceKey) { opened ->
            val open = uris.value.map(Uri::parse).toSet()
            RecentFiles.post(context) { add(opened, open) }
        }
    }
}

internal class FileOperations(
    private val context: Context,
    private val workspace: FilesWorkspace,
    private val scope: CoroutineScope,
) {
    var inspection by mutableStateOf<NativeInspection?>(null)
        private set
    var failure by mutableStateOf(false)
        private set
    var message by mutableStateOf<Int?>(if (workspace.unfinishedExport && !workspace.hasPendingExport) R.string.files_export_failed else null)
        private set
    var hash by mutableStateOf<String?>(null)
        private set
    private var hashJob by mutableStateOf<Job?>(null)
    private var copyJob by mutableStateOf<Job?>(null)
    private var inspectedSource by mutableStateOf<NativeFile?>(null)
    private var inspectedRevision by mutableStateOf(-1)
    val running get() = hashJob != null || copyJob != null
    val busy get() = running || workspace.hasPendingExport

    fun matches(source: NativeFile?, revision: Int) = inspectedSource == source && inspectedRevision == revision

    private fun clearTransientMessage() {
        message = if (workspace.unfinishedExport && !workspace.hasPendingExport && copyJob == null) {
            R.string.files_export_failed
        } else null
    }

    suspend fun inspect(source: NativeFile?, revision: Int) {
        // Coming back to the page must not redo the work, or drop a hash still being computed.
        if (matches(source, revision) && (inspection != null || failure)) return
        hashJob?.cancel()
        inspectedSource = source
        inspectedRevision = revision
        inspection = null
        hash = null
        failure = false
        clearTransientMessage()
        if (source == null) return
        try {
            inspection = NativeFiles.inspect(context.contentResolver, source)
        } catch (_: TimeoutCancellationException) {
            failure = true
            message = R.string.files_io_timeout
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failure = true
        }
    }

    fun openPicker(launch: () -> Unit) {
        try {
            launch()
        } catch (_: Exception) {
            message = R.string.files_unreadable
        }
    }

    fun receiveFiles(uris: List<Uri>) {
        if (uris.isEmpty()) return
        if (workspace.add(uris)) clearTransientMessage() else message = R.string.files_limit
    }

    fun cancel() {
        hashJob?.cancel()
        copyJob?.cancel()
    }

    fun computeHash(source: NativeFile) {
        clearTransientMessage()
        hash = null
        hashJob = scope.launch {
            try {
                hash = NativeFiles.sha256(context.contentResolver, source)
                clearTransientMessage()
            } catch (_: TimeoutCancellationException) {
                message = R.string.files_io_timeout
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                message = R.string.files_unreadable
            } finally { hashJob = null }
        }
    }

    fun requestSave(source: NativeFile, info: NativeInspection, launch: (Intent) -> Unit) {
        clearTransientMessage()
        workspace.beginExport(source)
        try {
            launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = safeMime(info)
                putExtra(Intent.EXTRA_TITLE, info.metadata.name)
            })
        } catch (_: Exception) {
            workspace.takeExportSource()
            workspace.unfinishedExport = false
            message = R.string.files_export_failed
        }
    }

    fun abandonPicker() {
        workspace.takeExportSource()
        workspace.unfinishedExport = false
        message = R.string.files_export_failed
    }

    fun receiveSave(result: ActivityResult) {
        val input = workspace.takeExportSource()
        if (result.resultCode == Activity.RESULT_CANCELED) {
            workspace.unfinishedExport = false
            return
        }
        val destination = result.data?.data
        if (result.resultCode != Activity.RESULT_OK || destination == null || input == null ||
            !NativeFiles.allowed(destination) || NativeFiles.sameDocument(input.uri, destination)
        ) {
            message = R.string.files_export_failed
            return
        }
        copyJob = scope.launch {
            try {
                NativeFiles.copy(context.contentResolver, input, destination)
                workspace.unfinishedExport = false
                message = R.string.files_saved
            } catch (_: TimeoutCancellationException) {
                message = R.string.files_export_failed
            } catch (cancelled: CancellationException) {
                message = R.string.files_export_failed
                throw cancelled
            } catch (_: Exception) {
                message = R.string.files_export_failed
            } finally { copyJob = null }
        }
    }

    fun share(source: NativeFile, info: NativeInspection) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = safeMime(info)
                source.uri?.let {
                    putExtra(Intent.EXTRA_STREAM, it)
                    clipData = ClipData.newRawUri("file", it)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                } ?: putExtra(Intent.EXTRA_TEXT, source.inlineText)
            }
            context.startActivity(Intent.createChooser(intent, null))
        } catch (_: Exception) {
            message = R.string.files_unreadable
        }
    }

    private fun safeMime(info: NativeInspection): String =
        info.metadata.mime?.takeIf { it.matches(Regex("[A-Za-z0-9.+_-]+/[A-Za-z0-9.+_-]+")) }
            ?: "application/octet-stream"
}

/** Held by the home shell, so a copy or a hash keeps running while another page is open. */
@Composable
internal fun rememberFileOperations(workspace: FilesWorkspace): FileOperations {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember(context, scope, workspace) { FileOperations(context, workspace, scope) }
}

@Composable
internal fun NativeFilesScreen(
    workspace: FilesWorkspace,
    operations: FileOperations,
    isActive: Boolean,
    modifier: Modifier,
    onScan: () -> Unit,
) {
    val context = LocalContext.current
    val source = workspace.selected
    val loaded = operations.matches(source, workspace.revision)
    val inspection = operations.inspection.takeIf { loaded }
    // Only while there is something to cancel: as a neighbour page this must not swallow Back.
    BackHandler(enabled = isActive && operations.running) { operations.cancel() }

    LaunchedEffect(source, workspace.revision) { operations.inspect(source, workspace.revision) }
    val sources = workspace.sources
    // Not keyed on revision: selecting a row must not restart the list queries.
    LaunchedEffect(sources, workspace.reopened) {
        // A stuck query can outlive the screen; keep the Activity out of it.
        val resolver = context.applicationContext.contentResolver
        FileListings.load(
            sources.filterNot { it in workspace.listings },
            { uri, signal -> NativeFiles.openable(resolver, uri, signal) },
        ) { file, listing ->
            // The row may have been removed while the query was running.
            if (file in workspace.sources) workspace.listings[file] = listing
            val uri = file.uri
            val name = listing.name
            if (uri != null && name != null) RecentFiles.post(context) { describe(uri, name) }
        }
    }
    val recents = remember(context) { RecentFiles.of(context) }
    val history by recents.files.collectAsStateWithLifecycle()
    val historyLoaded by recents.loaded.collectAsStateWithLifecycle()
    // Also on every return to the page, so a grant revoked meanwhile leaves the list.
    LaunchedEffect(isActive) { RecentFiles.post(context) { reconcile() } }
    // Files already in the working list are not repeated; with nothing else, no section.
    val older = history.filterNot { recent -> sources.any { it.uri == recent.uri } }
    var recentChoice by rememberSaveable { mutableStateOf<Boolean?>(null) }
    val recentExpanded = recentChoice ?: sources.isEmpty()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments(), operations::receiveFiles)
    val save = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult(), operations::receiveSave)
    LazyColumn(
        modifier = modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val openPicker = { operations.openPicker { picker.launch(arrayOf("*/*")) } }
        item {
            if (sources.isEmpty() && older.isEmpty()) {
                if (historyLoaded) {
                    FilesEmptyState(!operations.busy, openPicker, onScan, Modifier.fillParentMaxHeight(0.8f))
                }
            } else {
                Text(stringResource(R.string.files_session), style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(enabled = !operations.busy, onClick = openPicker) {
                        Text(stringResource(R.string.files_open))
                    }
                    if (sources.isNotEmpty()) {
                        TextButton(enabled = !operations.busy, onClick = workspace::clear) {
                            Text(stringResource(R.string.files_clear))
                        }
                    }
                }
            }
        }
        items(sources, key = { "work:" + workspace.key(it) }) { file ->
            val listing = workspace.listings[file]
            // A silent provider leaves a placeholder; the saved name is better than that.
            val saved = history.firstOrNull { it.uri == file.uri }?.name
            val inspected = inspection?.metadata?.name?.takeIf { file == source }
            FileRow(
                file, file == source,
                listing?.name ?: inspected?.takeIf { it != NativeFiles.UNNAMED } ?: saved ?: inspected,
                listing?.size, operations.busy, { workspace.select(file) }, { workspace.remove(file) },
            )
        }
        if (older.isNotEmpty()) {
            recentItems(
                older, recentExpanded, operations.busy,
                onToggle = { recentChoice = !recentExpanded },
                onOpen = { operations.receiveFiles(listOf(it)) },
                onRemove = { uri -> RecentFiles.post(context) { remove(uri) } },
                onClear = {
                    val open = sources.mapNotNull { it.uri }.toSet()
                    RecentFiles.post(context) { clear(open) }
                },
            )
        }
        operations.message?.let { item { Text(stringResource(it), color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        if (workspace.hasPendingExport && !operations.running) {
            item {
                TextButton(onClick = operations::abandonPicker) { Text(stringResource(R.string.open_with_cancel)) }
            }
        }
        if (operations.running) {
            item {
                CircularProgressIndicator()
                TextButton(onClick = operations::cancel) { Text(stringResource(R.string.open_with_cancel)) }
            }
        }
        if (source != null) {
            item { HorizontalDivider() }
            when {
                loaded && operations.failure -> item { Text(stringResource(R.string.files_unreadable)) }
                inspection == null -> item { CircularProgressIndicator() }
                else -> {
                    val name = workspace.listings[source]?.name
                        ?: inspection.metadata.name.takeIf { it != NativeFiles.UNNAMED }
                        ?: history.firstOrNull { it.uri == source.uri }?.name
                    val info = name?.let { inspection.copy(metadata = inspection.metadata.copy(name = it)) }
                    inspectionItems(source, info ?: inspection, operations) { save.launch(it) }
                }
            }
        }
    }
}

@Composable
private fun FileRow(
    file: NativeFile,
    selected: Boolean,
    name: String?,
    size: Long?,
    busy: Boolean,
    onSelect: () -> Unit,
    onRemove: () -> Unit,
) {
    val bytes = size ?: remember(file) { file.inlineText?.encodeToByteArray()?.size?.toLong() }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(modifier = Modifier.weight(1f), enabled = !busy, onClick = onSelect) {
            val label = name ?: file.uri?.lastPathSegment?.substringAfterLast('/')?.filterNot { it.isISOControl() }?.take(100)
                ?: stringResource(R.string.files_shared_text) + " · " + (file.inlineId ?: "")
            Column(Modifier.fillMaxWidth()) {
                Text(label, color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                bytes?.let {
                    Text(
                        Formatter.formatShortFileSize(LocalContext.current, it),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        TextButton(enabled = !busy, onClick = onRemove) { Text(stringResource(R.string.files_remove)) }
    }
}

private fun LazyListScope.recentItems(
    files: List<RecentFile>,
    expanded: Boolean,
    busy: Boolean,
    onToggle: () -> Unit,
    onOpen: (Uri) -> Unit,
    onRemove: (Uri) -> Unit,
    onClear: () -> Unit,
) {
    item(key = "recent-header") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = onToggle) { Text(stringResource(R.string.files_recent, files.size)) }
            if (expanded) {
                TextButton(enabled = !busy, onClick = onClear) { Text(stringResource(R.string.files_recent_clear)) }
            }
        }
    }
    if (!expanded) return
    items(files, key = { "recent:" + it.uri }) { file ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(modifier = Modifier.weight(1f), enabled = !busy, onClick = { onOpen(file.uri) }) {
                Text(
                    file.name ?: file.uri.lastPathSegment?.substringAfterLast('/')
                        ?.filterNot { it.isISOControl() }?.take(100)?.ifBlank { null }
                        ?: file.uri.authority.orEmpty(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            TextButton(enabled = !busy, onClick = { onRemove(file.uri) }) {
                Text(stringResource(R.string.files_remove))
            }
        }
    }
}

private fun LazyListScope.inspectionItems(
    source: NativeFile,
    info: NativeInspection,
    operations: FileOperations,
    launchSave: (Intent) -> Unit,
) {
    item {
        Text(info.metadata.name, style = MaterialTheme.typography.titleLarge)
        info.metadata.size?.let { Text(stringResource(R.string.files_size, it)) }
            ?: Text(stringResource(R.string.files_unknown_size))
        Text(stringResource(R.string.files_reported_type, info.metadata.mime ?: "—"))
        Text(stringResource(R.string.files_detected_type, info.preview.detectedMime ?: "—"))
    }
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(enabled = !operations.busy, onClick = { operations.computeHash(source) }) { Text("SHA-256") }
            TextButton(enabled = !operations.busy, onClick = { operations.requestSave(source, info, launchSave) }) {
                Text(stringResource(R.string.files_save_copy))
            }
            TextButton(enabled = !operations.busy && (source.uri != null ||
                (source.inlineText?.length ?: 0) <= 64 * 1024), onClick = { operations.share(source, info) }) {
                Text(stringResource(R.string.files_share))
            }
        }
        operations.hash?.let { SelectionContainer { Text(it, fontFamily = FontFamily.Monospace) } }
    }
    info.preview.text?.let { preview ->
        item {
            Text(stringResource(R.string.files_text_preview), style = MaterialTheme.typography.titleMedium)
            SelectionContainer { Text(preview, fontFamily = FontFamily.Monospace) }
        }
    }
    item {
        Text(stringResource(R.string.files_hex_preview), style = MaterialTheme.typography.titleMedium)
        SelectionContainer { Text(info.preview.hex, fontFamily = FontFamily.Monospace) }
        if (info.preview.truncated) Text(stringResource(R.string.files_truncated))
    }
}
