package com.kanarek.ui

import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kanarek.R
import com.kanarek.files.FileEntry
import com.kanarek.files.FileFilter
import com.kanarek.files.FileGroups
import com.kanarek.files.FileType
import com.kanarek.files.NativeFiles

/** The name a row and the file screen show, down to the last resort. */
@Composable
internal fun fileTitle(entry: FileEntry): String =
    entry.name
        ?: entry.source.uri?.lastPathSegment?.substringAfterLast('/')?.let(NativeFiles::printable)
            ?.take(100)?.ifBlank { null }
        ?: entry.source.uri?.authority
        ?: stringResource(R.string.files_shared_text)

/** A short tag for the type: the extension when the name has one. */
internal fun fileTag(name: String?, type: FileType): String =
    name?.substringAfterLast('.', "")?.takeIf { it.length in 1..4 && it.all(Char::isLetterOrDigit) }?.uppercase()
        ?: when (type) {
            FileType.PDF -> "PDF"
            FileType.TEXT -> "TXT"
            FileType.PLAYLIST -> "M3U"
            FileType.OPML -> "OPML"
            FileType.IMAGE -> "IMG"
            FileType.AUDIO -> "AUD"
            FileType.VIDEO -> "VID"
            FileType.ARCHIVE -> "ZIP"
            FileType.OTHER -> "?"
        }

@Composable
internal fun FilesList(
    groups: FileGroups<FileEntry>,
    filter: FileFilter,
    onFilter: (FileFilter) -> Unit,
    busy: Boolean,
    onOpen: (FileEntry) -> Unit,
    onRemove: (FileEntry) -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    status: @Composable () -> Unit = {},
) {
    LazyColumn(
        modifier = modifier,
        state = listState,
        // Room under the last row for the floating button.
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 88.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FileFilter.entries.forEach {
                    FilterChip(selected = it == filter, onClick = { onFilter(it) }, label = { Text(filterName(it)) })
                }
            }
        }
        item { status() }
        group(R.string.files_today, groups.today, today = true, busy, onOpen, onRemove)
        group(R.string.files_earlier, groups.earlier, today = false, busy, onOpen, onRemove)
        item {
            if (groups.isEmpty) {
                Text(
                    stringResource(R.string.files_filter_empty),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else if (filter == FileFilter.ALL) {
                TextButton(enabled = !busy, onClick = onClear) { Text(stringResource(R.string.files_clear)) }
            }
        }
    }
}

@Composable
private fun filterName(filter: FileFilter): String = stringResource(
    when (filter) {
        FileFilter.ALL -> R.string.files_filter_all
        FileFilter.DOCUMENTS -> R.string.files_filter_documents
        FileFilter.MEDIA -> R.string.files_filter_media
        FileFilter.ARCHIVES -> R.string.files_filter_archives
    },
)

private fun LazyListScope.group(
    title: Int,
    entries: List<FileEntry>,
    today: Boolean,
    busy: Boolean,
    onOpen: (FileEntry) -> Unit,
    onRemove: (FileEntry) -> Unit,
) {
    if (entries.isEmpty()) return
    item(key = "title:$title") {
        Text(
            stringResource(title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp, top = 8.dp),
        )
    }
    // The history holds at most 64 files, so a group can be one card.
    item(key = "group:$title") {
        Card(
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        ) {
            // Keyed, so an open menu stays with its file when rows are added or reordered.
            entries.forEach { key(it.key) { FileRow(it, today, busy, { onOpen(it) }, { onRemove(it) }) } }
        }
    }
}

@Composable
private fun FileRow(
    entry: FileEntry,
    today: Boolean,
    busy: Boolean,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    val context = LocalContext.current
    val title = fileTitle(entry)
    val details = listOfNotNull(
        entry.size?.let { Formatter.formatShortFileSize(context, it) },
        if (entry.openedAt == null) {
            stringResource(R.string.files_session_only)
        } else {
            val flags = if (today) DateUtils.FORMAT_SHOW_TIME else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
            DateUtils.formatDateTime(context, entry.openedAt, flags)
        },
    ).joinToString(" · ")
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable(enabled = !busy, onClick = onOpen).padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        FileBadge(entry)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(details, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box {
            IconButton(enabled = !busy, onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.files_more, title))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.files_remove)) },
                    onClick = {
                        menu = false
                        onRemove()
                    },
                )
            }
        }
    }
}

@Composable
private fun FileBadge(entry: FileEntry) {
    val colors = MaterialTheme.colorScheme
    val (background, content) = when (entry.type) {
        FileType.PDF -> colors.errorContainer to colors.onErrorContainer
        FileType.TEXT, FileType.OPML -> colors.primaryContainer to colors.onPrimaryContainer
        FileType.PLAYLIST, FileType.IMAGE, FileType.AUDIO, FileType.VIDEO ->
            colors.tertiaryContainer to colors.onTertiaryContainer
        FileType.ARCHIVE -> colors.secondaryContainer to colors.onSecondaryContainer
        FileType.OTHER -> colors.surfaceContainerHighest to colors.onSurfaceVariant
    }
    // Decoration: the name already says what the file is.
    Surface(
        color = background,
        contentColor = content,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.size(44.dp).clearAndSetSemantics {},
    ) {
        Box(contentAlignment = Alignment.Center) {
            // Sized in dp: the tag lives in a fixed box, and the name beside it scales.
            val size = with(LocalDensity.current) { 11.dp.toSp() }
            val style = MaterialTheme.typography.labelSmall.copy(fontSize = size)
            Text(fileTag(entry.name, entry.type), style = style, maxLines = 1)
        }
    }
}
