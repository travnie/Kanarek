package com.kanarek.ui

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kanarek.R
import com.kanarek.data.ScanPayload
import com.kanarek.files.BenchFileTarget
import com.kanarek.files.IncomingBenchFile
import com.kanarek.files.IncomingBenchFiles
import com.kanarek.files.PreparedBenchFile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Do not destroy the bundled editor for a hosted page that cannot be reached.
internal fun hostedLoadAfterImport(hosted: Boolean, sameHostedPage: Boolean, loading: Boolean): Boolean =
    hosted && (!sameHostedPage || loading)

internal fun shouldUseHostedInternet(hasInternet: Boolean, validated: Boolean): Boolean =
    hasInternet && validated

internal fun shouldSelectScanBench(isCode: Boolean, hosted: Boolean, bundled: Boolean): Boolean =
    !isCode || (hosted && bundled)

internal fun hostedFailureNotice(bundled: Boolean, hadImport: Boolean): Int? = when {
    hadImport -> null
    bundled -> R.string.tools_online_load_failed
    else -> R.string.tools_hosted_only_load_failed
}

private fun hasHostedConnection(capabilities: NetworkCapabilities?): Boolean =
    shouldUseHostedInternet(
        capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true,
        capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true,
    )

private fun hasHostedConnection(context: Context): Boolean = runCatching {
    val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE)
        as? ConnectivityManager ?: return@runCatching false
    val network = manager.activeNetwork ?: return@runCatching false
    hasHostedConnection(manager.getNetworkCapabilities(network))
}.getOrDefault(false)

internal enum class Bench(
    val label: String,
    val summaryRes: Int,
    val url: String,
    val icon: ImageVector,
    val kind: BenchKind,
) {
    CODE("Codebench", R.string.tools_codebench_description, "https://codebench.travny.workers.dev", Icons.Filled.QrCodeScanner, BenchKind.CODE),
    DOC("Docbench", R.string.tools_docbench_description, "https://docbench.travny.workers.dev", Icons.Filled.Description, BenchKind.DOC),
    STREAM("Streambench", R.string.tools_streambench_description, "https://streambench.travny.workers.dev", Icons.Filled.Tv, BenchKind.STREAM),
}

private const val NATIVE_FILES = "FILES"

private data class ModeFile(
    val source: IncomingBenchFile,
    val target: BenchFileTarget,
    val hosted: Boolean,
)

private class ToolsState(selectedState: MutableState<String?>, hostedState: MutableState<Boolean>) {
    var selectedKey by selectedState
    var useHosted by hostedState
    var openingFile by mutableStateOf(false)
    var importJob: Job? = null
    var fileError by mutableStateOf<String?>(null)
    var preparedFile by mutableStateOf<PreparedBenchFile?>(null)
    var processingFileId by mutableStateOf<Long?>(null)
    var hostedLoading by mutableStateOf(false)
    var modeNotice by mutableStateOf<Int?>(null)
    var showSwitchConfirmation by mutableStateOf(false)
    var pendingModeFile by mutableStateOf<ModeFile?>(null)
    var scanned by mutableStateOf<ScanPayload?>(null)

    val selected get() = Bench.entries.firstOrNull { it.name == selectedKey }
    val filesSelected get() = selectedKey == NATIVE_FILES
}

private class ToolsActions(
    private val state: ToolsState,
    private val context: Context,
    private val scope: CoroutineScope,
    private val importFailureMessage: String,
    private val tooLargeMessage: String,
    private val onFileHandled: (Long) -> Unit,
) {
    fun selectBench(bench: Bench) {
        state.preparedFile = null
        state.useHosted = !OfflineBenches.isBundled(context, bench.kind)
        state.hostedLoading = state.useHosted
        state.modeNotice = null
        state.selectedKey = bench.name
    }

    fun selectFiles() {
        state.selectedKey = NATIVE_FILES
        state.useHosted = false
        state.hostedLoading = false
        state.modeNotice = null
    }

    fun selectScanBench() {
        val bundled = OfflineBenches.isBundled(context, BenchKind.CODE)
        if (shouldSelectScanBench(state.selected == Bench.CODE, state.useHosted, bundled)) {
            selectBench(Bench.CODE)
        }
    }

    fun exit() {
        state.importJob?.cancel()
        state.importJob = null
        state.openingFile = false
        cancelModeSwitch()
        clearPreparedFile()
        state.selectedKey = null
        state.useHosted = false
        state.hostedLoading = false
    }

    private fun clearPreparedFile() {
        (state.preparedFile?.id ?: state.processingFileId)?.let(onFileHandled)
        state.preparedFile = null
        state.processingFileId = null
    }

    fun imported(imported: Boolean) {
        clearPreparedFile()
        if (!imported) state.fileError = importFailureMessage
    }

    fun hostedLoaded() {
        if (state.useHosted) state.hostedLoading = false
    }

    fun hostedFailed() {
        if (!state.useHosted) return
        val hadImport = state.preparedFile != null
        if (hadImport) imported(false)
        state.hostedLoading = false
        val bundled = state.selected?.let { OfflineBenches.isBundled(context, it.kind) } == true
        state.useHosted = !bundled
        state.modeNotice = hostedFailureNotice(bundled, hadImport)
    }

    fun requestModeSwitch() {
        if (!state.useHosted && !hasHostedConnection(context)) {
            state.modeNotice = R.string.tools_online_unavailable
        } else {
            state.showSwitchConfirmation = true
        }
    }

    fun selectFileTarget(source: IncomingBenchFile, target: BenchFileTarget, hosted: Boolean) {
        if (state.selectedKey == target.name && state.useHosted != hosted) {
            // Confirm before discarding the editor WebView.
            state.pendingModeFile = ModeFile(source, target, hosted)
            state.processingFileId = source.id
            state.showSwitchConfirmation = true
        } else {
            startFileImport(source, target, hosted)
        }
    }

    fun cancelModeSwitch() {
        state.showSwitchConfirmation = false
        state.pendingModeFile?.let {
            onFileHandled(it.source.id)
            state.processingFileId = null
        }
        state.pendingModeFile = null
    }

    fun confirmModeSwitch() {
        state.showSwitchConfirmation = false
        val pending = state.pendingModeFile
        state.pendingModeFile = null
        if (pending != null) {
            confirmFileMode(pending)
        } else if (!state.useHosted && !hasHostedConnection(context)) {
            state.modeNotice = R.string.tools_online_unavailable
        } else {
            state.hostedLoading = !state.useHosted
            state.useHosted = state.hostedLoading
        }
    }

    private fun confirmFileMode(pending: ModeFile) {
        if (pending.hosted && !hasHostedConnection(context)) {
            onFileHandled(pending.source.id)
            state.processingFileId = null
            state.modeNotice = R.string.tools_online_unavailable
        } else {
            startFileImport(pending.source, pending.target, pending.hosted)
        }
    }

    private fun startFileImport(source: IncomingBenchFile, target: BenchFileTarget, hosted: Boolean) {
        state.processingFileId = source.id
        state.importJob = scope.launch {
            state.openingFile = true
            try {
                val ready = runCatching { IncomingBenchFiles.prepare(context, source, target) }
                    .getOrElse { error ->
                        val message = benchImportErrorMessage(error, importFailureMessage, tooLargeMessage)
                        if (state.processingFileId == source.id) failImport(source, message)
                        return@launch
                    }
                if (state.processingFileId != source.id) return@launch
                state.hostedLoading = hostedLoadAfterImport(
                    hosted, state.selectedKey == target.name && state.useHosted, state.hostedLoading,
                )
                state.preparedFile = ready
                state.useHosted = hosted
                state.selectedKey = target.name
            } finally {
                if (state.processingFileId == source.id || state.processingFileId == null) {
                    state.openingFile = false
                }
            }
        }
    }

    private fun failImport(source: IncomingBenchFile, message: String) {
        state.fileError = message
        state.processingFileId = null
        onFileHandled(source.id)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToolsScreen(
    onMenu: () -> Unit,
    isActive: Boolean,
    pendingScanRequest: Int,
    onScanRequestConsumed: (Int) -> Unit,
    inboundFile: IncomingBenchFile?,
    onFileHandled: (Long) -> Unit,
) {
    val context = LocalContext.current
    val bundledBenches = remember(context) {
        Bench.entries.associateWith { OfflineBenches.isBundled(context, it.kind) }
    }
    val selectedState = rememberSaveable { mutableStateOf<String?>(null) }
    val hostedState = rememberSaveable { mutableStateOf(false) }
    val state = remember(selectedState, hostedState) { ToolsState(selectedState, hostedState) }
    val actions = ToolsActions(
        state, context, rememberCoroutineScope(),
        stringResource(R.string.open_with_failed),
        stringResource(R.string.open_with_too_large),
        onFileHandled,
    )
    val selected = state.selected
    val workspace = rememberFilesWorkspace()
    val limitMessage = stringResource(R.string.files_limit)

    ToolsEffects(state, actions, selected, isActive, pendingScanRequest, inboundFile)
    Scaffold(
        topBar = { BenchTopBar(state, selected, bundledBenches, onMenu, actions::exit, actions::requestModeSwitch) },
    ) { padding ->
        val modifier = Modifier.fillMaxSize().padding(padding)
        if (state.filesSelected) {
            if (isActive) NativeFilesScreen(workspace, modifier, actions::exit)
        } else if (selected == null) {
            BenchList(bundledBenches, modifier, actions::selectBench, actions::selectFiles)
        } else if (isActive) {
            BenchWebView(
                bench = selected,
                useHosted = state.useHosted,
                pendingScanRequest = pendingScanRequest,
                onScanRequestConsumed = onScanRequestConsumed,
                modifier = modifier,
                onExit = actions::exit,
                onScan = { state.scanned = it },
                onHostedLoaded = actions::hostedLoaded,
                onHostedFailed = actions::hostedFailed,
                incomingFile = state.preparedFile?.takeIf { it.target.name == selected.name },
                onFileImported = actions::imported,
            )
        }
    }
    ToolsDialogs(state, actions, selected, isActive, inboundFile, bundledBenches, onFileHandled) { source ->
        if (workspace.add(source)) {
            actions.selectFiles()
            onFileHandled(source.id)
        } else {
            state.fileError = limitMessage
            onFileHandled(source.id)
        }
    }
}

@Composable
private fun ToolsEffects(
    state: ToolsState,
    actions: ToolsActions,
    selected: Bench?,
    isActive: Boolean,
    pendingScanRequest: Int,
    inboundFile: IncomingBenchFile?,
) {
    LaunchedEffect(state.useHosted, state.hostedLoading, selected, isActive) {
        if (isActive && selected != null && state.useHosted && state.hostedLoading) {
            delay(15_000)
            if (state.useHosted && state.hostedLoading) actions.hostedFailed()
        }
    }
    LaunchedEffect(pendingScanRequest, inboundFile?.id, state.processingFileId) {
        // File import owns the page until delivery.
        if (pendingScanRequest > 0 && inboundFile == null &&
            state.processingFileId == null && state.preparedFile == null
        ) {
            actions.selectScanBench()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BenchTopBar(
    state: ToolsState,
    selected: Bench?,
    bundledBenches: Map<Bench, Boolean>,
    onMenu: () -> Unit,
    onExit: () -> Unit,
    onSwitch: () -> Unit,
) {
    TopAppBar(
        title = { Text(if (state.filesSelected) stringResource(R.string.files_title)
            else selected?.label ?: stringResource(R.string.tools_title)) },
        navigationIcon = {
            IconButton(onClick = if (selected == null && !state.filesSelected) onMenu else onExit) {
                Icon(
                    if (selected == null && !state.filesSelected) Icons.Filled.Menu else Icons.Filled.ArrowBack,
                    contentDescription = stringResource(
                        if (selected == null && !state.filesSelected) R.string.menu else R.string.tools_back,
                    ),
                )
            }
        },
        actions = {
            if (selected != null && bundledBenches[selected] == true) {
                TextButton(
                    enabled = !state.openingFile && state.preparedFile == null,
                    onClick = onSwitch,
                ) {
                    if (state.useHosted && state.hostedLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text(stringResource(
                            if (state.useHosted) R.string.tools_mode_online
                            else R.string.tools_mode_offline,
                        ))
                    }
                }
            }
        },
    )
}

@Composable
private fun BenchList(
    bundledBenches: Map<Bench, Boolean>,
    modifier: Modifier,
    onSelect: (Bench) -> Unit,
    onFiles: () -> Unit,
) {
    val allBundled = bundledBenches.values.all { it }
    LazyColumn(
        modifier = modifier.padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Text(
                stringResource(if (allBundled) R.string.tools_offline_intro else R.string.tools_intro),
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
        item {
            Text(
                stringResource(if (allBundled) R.string.tools_all_offline_hint else R.string.tools_online_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
        item {
            ElevatedCard(onClick = onFiles, modifier = Modifier.fillMaxWidth()) {
                ListItem(
                    leadingContent = { Icon(Icons.Filled.Description, contentDescription = null) },
                    headlineContent = { Text(stringResource(R.string.files_title)) },
                    supportingContent = { Text(stringResource(R.string.files_description)) },
                    trailingContent = { Text(stringResource(R.string.tools_offline_badge)) },
                )
            }
        }
        items(Bench.entries) { bench ->
            ElevatedCard(onClick = { onSelect(bench) }, modifier = Modifier.fillMaxWidth()) {
                ListItem(
                    leadingContent = { Icon(bench.icon, contentDescription = null) },
                    headlineContent = { Text(bench.label) },
                    supportingContent = { Text(stringResource(bench.summaryRes)) },
                    trailingContent = {
                        Text(stringResource(
                            if (bundledBenches[bench] == true) R.string.tools_offline_badge
                            else R.string.tools_open,
                        ))
                    },
                )
            }
        }
    }
}

@Composable
private fun ToolsDialogs(
    state: ToolsState,
    actions: ToolsActions,
    selected: Bench?,
    isActive: Boolean,
    inboundFile: IncomingBenchFile?,
    bundledBenches: Map<Bench, Boolean>,
    onFileHandled: (Long) -> Unit,
    onNativeFiles: (IncomingBenchFile) -> Unit,
) {
    if (state.showSwitchConfirmation && selected != null) {
        AlertDialog(
            onDismissRequest = actions::cancelModeSwitch,
            title = { Text(stringResource(R.string.tools_mode_confirmation_title)) },
            text = { Text(stringResource(R.string.tools_mode_confirmation_text)) },
            confirmButton = {
                TextButton(onClick = actions::confirmModeSwitch) {
                    Text(stringResource(R.string.tools_mode_confirmation_accept))
                }
            },
            dismissButton = {
                TextButton(onClick = actions::cancelModeSwitch) {
                    Text(stringResource(R.string.open_with_cancel))
                }
            },
        )
    }
    state.modeNotice?.let { message ->
        BenchMessageDialog(
            R.string.tools_online_notice_title,
            stringResource(message),
            R.string.close,
        ) { state.modeNotice = null }
    }
    if (!isActive) return
    inboundFile?.takeIf { it.id != state.processingFileId }?.let { source ->
        BenchIncomingDialog(source, bundledBenches, onFileHandled, actions::selectFileTarget, onNativeFiles)
    }
    if (state.openingFile) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text(stringResource(R.string.open_with_loading)) },
            text = { CircularProgressIndicator() },
            confirmButton = {},
        )
    }
    state.fileError?.let { message ->
        BenchMessageDialog(R.string.open_with_failed_title, message, R.string.open_with_cancel) {
            state.fileError = null
        }
    }
    state.scanned?.let { ScanResultDialog(payload = it, onDismiss = { state.scanned = null }) }
}

@Composable
private fun BenchMessageDialog(title: Int, message: String, close: Int, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(title)) },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(close)) } },
    )
}

@Composable
private fun BenchIncomingDialog(
    source: IncomingBenchFile,
    bundledBenches: Map<Bench, Boolean>,
    onFileHandled: (Long) -> Unit,
    onSelect: (IncomingBenchFile, BenchFileTarget, Boolean) -> Unit,
    onNativeFiles: (IncomingBenchFile) -> Unit,
) {
    AlertDialog(
        onDismissRequest = { onFileHandled(source.id) },
        title = { Text(stringResource(R.string.open_with_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(if (source.attachmentUris.size > 1) stringResource(R.string.files_attachment_count, source.attachmentUris.size) else source.filename)
                Text(stringResource(
                    if (bundledBenches.values.any { it }) R.string.open_with_offline_privacy
                    else R.string.open_with_privacy,
                ))
                TextButton(onClick = { onNativeFiles(source) }) {
                    Text(stringResource(R.string.files_title))
                }
                IncomingBenchFiles.destinations(source).forEach { target ->
                    BenchImportTargetButtons(source, target, bundledBenches, onSelect)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onFileHandled(source.id) }) {
                Text(stringResource(R.string.open_with_cancel))
            }
        },
    )
}

@Composable
private fun BenchImportTargetButtons(
    source: IncomingBenchFile,
    target: BenchFileTarget,
    bundledBenches: Map<Bench, Boolean>,
    onSelect: (IncomingBenchFile, BenchFileTarget, Boolean) -> Unit,
) {
    val context = LocalContext.current
    // Images are Codebench-first; legacy offline Docbench cannot preview them.
    val needsOnlineFiles = target == BenchFileTarget.DOC && source.suggested == BenchFileTarget.CODE
    if (!needsOnlineFiles) {
        TextButton(onClick = { onSelect(source, target, false) }) {
            Text(Bench.valueOf(target.name).label)
        }
    }
    if (target == BenchFileTarget.DOC && hasHostedConnection(context) &&
        (needsOnlineFiles || bundledBenches[Bench.DOC] == true)
    ) {
        TextButton(onClick = { onSelect(source, target, true) }) {
            Text(stringResource(R.string.open_with_docbench_online))
        }
    }
}
