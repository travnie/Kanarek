package com.kanarek.ui

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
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
import com.kanarek.R
import com.kanarek.files.IncomingBenchFile
import com.kanarek.files.MAX_WORKSPACE_FILES
import com.kanarek.files.NativeFile
import com.kanarek.files.NativeFiles
import com.kanarek.files.NativeInspection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal class FilesWorkspace(
    private val savedUris: MutableState<ArrayList<String>>,
    private val selectedKey: MutableState<String?>,
    private val exportPending: MutableState<Boolean>,
) {
    // Shared text stays in memory; no document content in saved-instance bundles.
    private var inlineText by mutableStateOf<String?>(null)
    var unfinishedExport by exportPending
    val sources: List<NativeFile>
        get() = savedUris.value.map { NativeFile(Uri.parse(it)) } +
            listOfNotNull(inlineText?.let { NativeFile(null, it) })
    val selected: NativeFile?
        get() = sources.firstOrNull { key(it) == selectedKey.value }

    fun add(uris: List<Uri>): Boolean {
        if (uris.any { !NativeFiles.allowed(it) }) return false
        val merged = (savedUris.value + uris.map(Uri::toString)).distinct()
        if (merged.size + (if (inlineText == null) 0 else 1) > MAX_WORKSPACE_FILES) return false
        savedUris.value = ArrayList(merged)
        uris.firstOrNull()?.let { selectedKey.value = it.toString() }
        return true
    }

    fun add(source: IncomingBenchFile): Boolean {
        source.inlineText?.let {
            if (savedUris.value.size >= MAX_WORKSPACE_FILES) return false
            inlineText = it
            selectedKey.value = TEXT_KEY
            return true
        }
        return add(source.attachmentUris)
    }

    fun select(source: NativeFile) { selectedKey.value = key(source) }

    fun remove(source: NativeFile) {
        if (source.uri == null) inlineText = null
        else savedUris.value = ArrayList(savedUris.value.filterNot { it == source.uri.toString() })
        if (selectedKey.value == key(source)) selectedKey.value = null
    }

    fun clear() {
        savedUris.value = arrayListOf()
        selectedKey.value = null
        inlineText = null
    }

    private fun key(source: NativeFile): String = source.uri?.toString() ?: TEXT_KEY

    companion object { private const val TEXT_KEY = "shared-text" }
}

@Composable
internal fun rememberFilesWorkspace(): FilesWorkspace {
    val uris = rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val selection = rememberSaveable { mutableStateOf<String?>(null) }
    val exportPending = rememberSaveable { mutableStateOf(false) }
    return remember(uris, selection, exportPending) { FilesWorkspace(uris, selection, exportPending) }
}

@Composable
internal fun NativeFilesScreen(workspace: FilesWorkspace, modifier: Modifier, onExit: () -> Unit) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val scope = rememberCoroutineScope()
    val source = workspace.selected
    var inspection by remember(source) { mutableStateOf<NativeInspection?>(null) }
    var failure by remember(source) { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(if (workspace.unfinishedExport) R.string.files_export_failed else null) }
    var hash by remember(source) { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    var exportSource by remember { mutableStateOf<NativeFile?>(null) }
    val busy = job != null || exportSource != null
    BackHandler { if (job != null) job?.cancel() else onExit() }

    LaunchedEffect(source) {
        job?.cancel()
        if (source != null) {
            try {
                inspection = NativeFiles.inspect(resolver, source)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                failure = true
            }
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty() && !workspace.add(uris)) message = R.string.files_limit
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val input = exportSource
        exportSource = null
        val destination = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && destination != null) {
            if (input == null || !NativeFiles.allowed(destination) || NativeFiles.sameDocument(input.uri, destination)) {
                message = R.string.files_export_failed
            } else {
                job = scope.launch {
                    try {
                        NativeFiles.copy(resolver, input, destination)
                        workspace.unfinishedExport = false
                        message = R.string.files_saved
                    } catch (cancelled: CancellationException) {
                        message = R.string.files_export_failed
                        throw cancelled
                    } catch (_: Exception) {
                        message = R.string.files_export_failed
                    } finally {
                        job = null
                    }
                }
            }
        } else if (result.resultCode == Activity.RESULT_CANCELED) {
            workspace.unfinishedExport = false
        } else {
            message = R.string.files_export_failed
        }
    }

    LazyColumn(
        modifier = modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(stringResource(R.string.files_session), style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !busy, onClick = {
                    try { picker.launch(arrayOf("*/*")) }
                    catch (_: Exception) { message = R.string.files_unreadable }
                }) { Text(stringResource(R.string.files_open)) }
                TextButton(enabled = !busy && workspace.sources.isNotEmpty(), onClick = workspace::clear) {
                    Text(stringResource(R.string.files_clear))
                }
            }
        }
        items(workspace.sources) { file ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(modifier = Modifier.weight(1f), enabled = !busy, onClick = { workspace.select(file) }) {
                    val label = if (file == source && inspection != null) inspection?.metadata?.name.orEmpty()
                    else file.uri?.lastPathSegment?.substringAfterLast('/')?.filterNot { it.isISOControl() }?.take(100)
                        ?: stringResource(R.string.files_shared_text)
                    Text(label, color = if (file == source) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface)
                }
                TextButton(enabled = !busy, onClick = { workspace.remove(file) }) {
                    Text(stringResource(R.string.files_remove))
                }
            }
        }
        message?.let { item { Text(stringResource(it), color = MaterialTheme.colorScheme.onSurfaceVariant) } }
        if (source != null) {
            item { HorizontalDivider() }
            if (failure) {
                item { Text(stringResource(R.string.files_unreadable)) }
            } else if (inspection == null) {
                item { CircularProgressIndicator() }
            }
            inspection?.let { info ->
                item {
                    Text(info.metadata.name, style = MaterialTheme.typography.titleLarge)
                    info.metadata.size?.let { Text(stringResource(R.string.files_size, it)) }
                        ?: Text(stringResource(R.string.files_unknown_size))
                    Text(stringResource(R.string.files_reported_type, info.metadata.mime ?: "—"))
                    Text(stringResource(R.string.files_detected_type, info.preview.detectedMime ?: "—"))
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(enabled = !busy, onClick = {
                            job = scope.launch {
                                try {
                                    hash = NativeFiles.sha256(resolver, source)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    message = R.string.files_unreadable
                                } finally { job = null }
                            }
                        }) { Text("SHA-256") }
                        TextButton(enabled = !busy, onClick = {
                            exportSource = source
                            workspace.unfinishedExport = true
                            try {
                                save.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                                    addCategory(Intent.CATEGORY_OPENABLE)
                                    type = info.metadata.mime?.takeIf { it.matches(Regex("[A-Za-z0-9.+_-]+/[A-Za-z0-9.+_-]+")) }
                                        ?: "application/octet-stream"
                                    putExtra(Intent.EXTRA_TITLE, info.metadata.name)
                                })
                            } catch (_: Exception) {
                                exportSource = null
                                workspace.unfinishedExport = false
                                message = R.string.files_export_failed
                            }
                        }) { Text(stringResource(R.string.files_save_copy)) }
                        TextButton(enabled = !busy && (source.uri != null ||
                            (source.inlineText?.length ?: 0) <= 64 * 1024), onClick = {
                            try {
                                val share = Intent(Intent.ACTION_SEND).apply {
                                    type = info.metadata.mime?.takeIf { it.matches(Regex("[A-Za-z0-9.+_-]+/[A-Za-z0-9.+_-]+")) }
                                        ?: "application/octet-stream"
                                    source.uri?.let {
                                        putExtra(Intent.EXTRA_STREAM, it)
                                        clipData = ClipData.newRawUri("file", it)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    } ?: putExtra(Intent.EXTRA_TEXT, source.inlineText)
                                }
                                context.startActivity(Intent.createChooser(share, null))
                            } catch (_: Exception) { message = R.string.files_unreadable }
                        }) { Text(stringResource(R.string.files_share)) }
                    }
                    if (job != null) {
                        CircularProgressIndicator()
                        TextButton(onClick = { job?.cancel() }) { Text(stringResource(R.string.open_with_cancel)) }
                    }
                    hash?.let { SelectionContainer { Text(it, fontFamily = FontFamily.Monospace) } }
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
        }
    }
}
