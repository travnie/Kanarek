package com.kanarek.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.kanarek.R
import com.kanarek.files.FileEntry
import com.kanarek.files.FileHandoff
import com.kanarek.files.NativeInspection

internal data class FileScreenState(
    val entry: FileEntry,
    /** Null while the file is being read, or when reading failed. */
    val info: NativeInspection?,
    val failed: Boolean = false,
    val hash: String? = null,
    val busy: Boolean = false,
    val message: Int? = null,
    val canShare: Boolean = true,
    val offer: FileOffer? = null,
)

/** The import button: [handoff] is null while the file is still being read. */
internal class FileOffer(val feeds: Boolean, val handoff: FileHandoff?)

internal class FileScreenActions(
    val back: () -> Unit = {},
    val remove: () -> Unit = {},
    val share: () -> Unit = {},
    val save: () -> Unit = {},
    val hash: () -> Unit = {},
    val retry: () -> Unit = {},
    val pickAgain: () -> Unit = {},
    val import: () -> Unit = {},
)

/** One file: its name, what can be done with it and, folded away, what it is made of. */
@Composable
internal fun FileScreen(
    state: FileScreenState,
    actions: FileScreenActions,
    modifier: Modifier = Modifier,
    detailsInitiallyOpen: Boolean = false,
    snackbar: SnackbarHostState? = null,
    status: @Composable () -> Unit = {},
) {
    var menu by remember { mutableStateOf(false) }
    Scaffold(
        modifier = modifier,
        snackbarHost = { snackbar?.let { SnackbarHost(it) } },
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(onClick = actions.back) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.files_back))
                    }
                },
                actions = {
                    Box {
                        val more = stringResource(R.string.files_more, fileTitle(state.entry))
                        IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = more) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.files_remove)) },
                                enabled = !state.busy,
                                onClick = {
                                    menu = false
                                    actions.remove()
                                },
                            )
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(top = 12.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Header(state)
            status()
            state.message?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.onSurfaceVariant) }
            when {
                state.failed -> Failure(state, actions)
                state.info == null -> CircularProgressIndicator()
                else -> Content(state, state.info, actions, detailsInitiallyOpen)
            }
        }
    }
}

@Composable
private fun Header(state: FileScreenState) {
    val context = LocalContext.current
    val size = state.info?.metadata?.size ?: state.entry.size
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(fileTitle(state.entry), style = MaterialTheme.typography.headlineSmall)
        Text(
            listOfNotNull(
                fileTag(state.entry.name, state.entry.type),
                size?.let { Formatter.formatShortFileSize(context, it) } ?: stringResource(R.string.files_unknown_size),
            ).joinToString(" · "),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun Failure(state: FileScreenState, actions: FileScreenActions) {
    if (state.message == null) Text(stringResource(R.string.files_unreadable))
    Button(onClick = actions.retry, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.files_retry))
    }
    // Shared text has no provider to go back to.
    if (state.entry.source.uri != null) {
        FilledTonalButton(onClick = actions.pickAgain, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.files_pick_again))
        }
    }
    TextButton(onClick = actions.remove, modifier = Modifier.fillMaxWidth()) {
        Text(stringResource(R.string.files_remove))
    }
}

@Composable
private fun Content(
    state: FileScreenState,
    info: NativeInspection,
    actions: FileScreenActions,
    detailsInitiallyOpen: Boolean,
) {
    state.offer?.let { offer ->
        Button(
            onClick = actions.import,
            enabled = !state.busy && offer.handoff != null,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
        ) { Text(offerLabel(offer)) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(
            onClick = actions.share,
            enabled = !state.busy && state.canShare,
            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
        ) { Text(stringResource(R.string.files_share)) }
        FilledTonalButton(
            onClick = actions.save,
            enabled = !state.busy,
            modifier = Modifier.weight(1f).heightIn(min = 52.dp),
        ) { Text(stringResource(R.string.files_save_copy)) }
    }
    info.preview.text?.let { preview ->
        Text(stringResource(R.string.files_text_preview), style = MaterialTheme.typography.titleMedium)
        SelectionContainer { Text(preview, fontFamily = FontFamily.Monospace) }
    }
    var open by rememberSaveable { mutableStateOf(detailsInitiallyOpen) }
    Card(
        shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
            TextButton(onClick = { open = !open }, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.files_details), Modifier.weight(1f))
                Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
            }
            if (open) Details(state, info, actions)
        }
    }
}

@Composable
private fun offerLabel(offer: FileOffer): String =
    when (val handoff = offer.handoff) {
        is FileHandoff.Stations -> pluralStringResource(
            R.plurals.files_import_stations, handoff.stations.size, handoff.stations.size,
        )
        is FileHandoff.Feeds ->
            pluralStringResource(R.plurals.files_import_feeds, handoff.urls.size, handoff.urls.size)
        null -> stringResource(
            if (offer.feeds) R.string.files_import_feeds_pending else R.string.files_import_stations_pending,
        )
    }

@Composable
private fun Details(state: FileScreenState, info: NativeInspection, actions: FileScreenActions) {
    Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("SHA-256", Modifier.weight(1f))
            if (state.hash == null) {
                TextButton(enabled = !state.busy, onClick = actions.hash) {
                    Text(stringResource(R.string.files_compute))
                }
            }
        }
        state.hash?.let { SelectionContainer { Text(it, fontFamily = FontFamily.Monospace) } }
        info.metadata.size?.let { Text(stringResource(R.string.files_size, it)) }
        Text(stringResource(R.string.files_reported_type, info.metadata.mime ?: "—"))
        Text(stringResource(R.string.files_detected_type, info.preview.detectedMime ?: "—"))
        Text(stringResource(R.string.files_hex_preview), style = MaterialTheme.typography.titleSmall)
        SelectionContainer { Text(info.preview.hex, fontFamily = FontFamily.Monospace) }
        if (info.preview.truncated) Text(stringResource(R.string.files_truncated))
    }
}
