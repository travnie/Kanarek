package com.kanarek.ui

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.ActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import com.kanarek.R
import com.kanarek.data.Station
import com.kanarek.files.FileEntries
import com.kanarek.files.FileEntry
import com.kanarek.files.FileHandoff
import com.kanarek.files.FileImports
import com.kanarek.files.FileListing
import com.kanarek.files.Imported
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
    // Removed rows wait here while Undo is offered; a killed process simply brings them back.
    var hidden by mutableStateOf<Set<String>>(emptySet())
        private set
    /** Removals already confirmed, until the history has caught up. */
    var forgotten by mutableStateOf<Set<String>>(emptySet())
        private set
    val sources: List<NativeFile>
        get() = savedUris.value.map { NativeFile(Uri.parse(it)) } +
            inlineFiles
    /** The file on the file screen. A remembered one need not be among [sources]. */
    val selected: NativeFile?
        get() = selectedKey.value?.let(::find)

    private fun find(key: String): NativeFile? = sources.firstOrNull { key(it) == key }
        ?: key.takeIf { it.startsWith("content://") }?.let { NativeFile(Uri.parse(it)) }

    /** Files that must not lose their grant: held, on screen or waiting to be copied. */
    fun openUris(): Set<Uri> = (savedUris.value + listOfNotNull(selectedKey.value, pendingSourceKey.value))
        .filter { it.startsWith("content://") }.map(Uri::parse).toSet()

    fun add(uris: List<Uri>): Boolean {
        if (uris.isEmpty() || uris.any { !NativeFiles.allowed(it) }) return false
        val merged = (savedUris.value + uris.map(Uri::toString)).distinct()
        if (merged.size + inlineFiles.size > MAX_WORKSPACE_FILES) return false
        savedUris.value = ArrayList(merged)
        uris.forEach { listings.remove(NativeFile(it)) }
        reopened++
        // One file goes straight to its screen, several stay on the list. Reopening can renew
        // a temporary permission, so a duplicate is selected and inspected again.
        selectedKey.value = uris.distinct().singleOrNull()?.toString()
        revision++
        opened(uris)
        return true
    }

    /** Opens a list row. The history drops a file whose access is gone, so what the row said stays here. */
    fun openRow(entry: FileEntry) {
        if (entry.name != null) listings.getOrPut(entry.source) { FileListing(entry.name, entry.size, entry.mime) }
        val uri = entry.source.uri
        if (entry.openedAt != null && uri != null) open(uri) else select(entry.source)
    }

    /** Shows a remembered file without holding it in the session. */
    fun open(uri: Uri) {
        selectedKey.value = uri.toString()
        revision++
        opened(listOf(uri))
    }

    private fun opened(uris: List<Uri>) {
        val keys = uris.map(Uri::toString).toSet()
        hidden = hidden - keys
        forgotten = forgotten - keys
        onOpened(uris)
    }

    fun close() {
        selectedKey.value = null
    }

    /** Drops the session copy of what the history now holds, so it does not use up the limit. */
    fun settle(history: List<RecentFile>) {
        val remembered = history.map { it.uri.toString() }.toSet()
        if (savedUris.value.any { it in remembered }) {
            savedUris.value = ArrayList(savedUris.value.filterNot { it in remembered })
        }
    }

    fun hide(keys: Collection<String>) {
        hidden = hidden + keys
        if (selectedKey.value in keys) close()
    }

    fun restore() {
        hidden = emptySet()
    }

    /** Removes one file for good, without Undo: its replacement is already open. */
    fun drop(uri: Uri) {
        remove(NativeFile(uri))
        forgotten = forgotten + uri.toString()
    }

    /** Makes the hidden removals final and returns the URIs the history must forget. */
    fun commitRemovals(): List<Uri> {
        // A copy still waiting for its destination keeps its source.
        val keys = hidden - setOfNotNull(pendingSourceKey.value)
        sources.filter { key(it) in keys }.forEach(::remove)
        forgotten = forgotten + keys
        hidden = emptySet()
        return keys.filter { it.startsWith("content://") }.map(Uri::parse)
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
        return pending?.let(::find)
    }

    fun key(source: NativeFile): String = FileEntries.key(source)
}

@Composable
internal fun rememberFilesWorkspace(): FilesWorkspace {
    val uris = rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val selection = rememberSaveable { mutableStateOf<String?>(null) }
    val exportPending = rememberSaveable { mutableStateOf(false) }
    val pendingSourceKey = rememberSaveable { mutableStateOf<String?>(null) }
    val context = LocalContext.current.applicationContext
    return remember(uris, selection, exportPending, pendingSourceKey) {
        lateinit var workspace: FilesWorkspace
        workspace = FilesWorkspace(uris, selection, exportPending, pendingSourceKey) { opened ->
            val open = workspace.openUris()
            RecentFiles.post(context) { add(opened, open) }
        }
        workspace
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
    private var importJob by mutableStateOf<Job?>(null)
    /** The outcome of an import, until it has been shown. */
    var imported by mutableStateOf<Imported?>(null)
        private set
    private var inspectedSource by mutableStateOf<NativeFile?>(null)
    private var inspectedRevision by mutableStateOf(-1)
    val running get() = hashJob != null || copyJob != null
    val busy get() = running || workspace.hasPendingExport || importJob != null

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
            val result = NativeFiles.inspect(context.contentResolver, source)
            inspection = result
            noteAnswer(source, result)
        } catch (_: TimeoutCancellationException) {
            failure = true
            message = R.string.files_io_timeout
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failure = true
        }
    }

    // A successful read also repairs a row whose own query failed earlier.
    private fun noteAnswer(source: NativeFile, result: NativeInspection) {
        val uri = source.uri ?: return
        val meta = result.metadata
        val name = meta.name.takeIf { it != NativeFiles.UNNAMED }
        // A provider that told nothing is not an answer: the list asks it again.
        if (name != null || meta.size != null || meta.mime != null) {
            val known = workspace.listings[source]
            workspace.listings[source] =
                FileListing(name ?: known?.name, meta.size ?: known?.size, meta.mime ?: known?.mime)
        }
        RecentFiles.post(context) { describe(uri, name, meta.size, meta.mime) }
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

    fun import(offer: FileHandoff, stationsChanged: (List<Station>) -> Unit, feedsAdded: (List<String>) -> Unit) {
        if (importJob != null) return
        clearTransientMessage()
        importJob = scope.launch {
            try {
                imported = FileImports.add(context, offer, stationsChanged, feedsAdded)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                message = R.string.files_import_failed
            } finally {
                importJob = null
            }
        }
    }

    fun importShown() {
        imported = null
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
            } finally {
                // A cancelled job can finish after its successor has started.
                if (hashJob === coroutineContext[Job]) hashJob = null
            }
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
