package dev.androidkin.ui

import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.androidkin.queue.ConsoleFolder
import dev.androidkin.storage.FolderUsage
import dev.androidkin.storage.RomEntry

@Composable
internal fun RomList(
    folder: ConsoleFolder,
    usage: FolderUsage?,
    loading: Boolean,
    deleting: Boolean,
    message: String?,
    back: () -> Unit,
    refresh: () -> Unit,
    delete: (RomEntry) -> Unit,
) {
    val context = LocalContext.current
    val input = LocalInputModeManager.current
    val backFocus = remember { FocusRequester() }
    var pending by remember(folder.uri) { mutableStateOf<RomEntry?>(null) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            KinButton("Back", back, Modifier.focusRequester(backFocus), enabled = !deleting)
            Column(Modifier.weight(1f)) {
                ScreenTitle("${folder.name} ROMs")
                Meta(folderName(folder.uri))
            }
            KinButton("Refresh", refresh, enabled = !deleting)
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = line)
        val status = if (deleting) "Deleting ROM…" else message
        if (status != null) {
            Text(
                status,
                Modifier.padding(bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
                color = muted,
            )
        }
        when {
            loading -> Meta("Loading ROMs…")
            usage == null -> EmptyPanel("Folder unavailable", "Check the folder or reconnect its storage, then refresh.")
            usage.roms.isEmpty() -> EmptyPanel("No ROMs found", "ROMs in this folder will appear here.")
            else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(usage.roms, key = { it.file.id }) { rom ->
                    val path = rom.file.path.orEmpty()
                    val name = path.substringAfterLast('/')
                    val size = rom.bytes?.let { Formatter.formatShortFileSize(context, it) } ?: "Size unavailable"
                    Surface(color = panel, shape = edge) {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    name,
                                    style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if ('/' in path) Meta(path.substringBeforeLast('/'))
                            }
                            Text(size, style = MaterialTheme.typography.labelLarge)
                            KinButton(
                                "Delete",
                                { pending = rom },
                                Modifier.semantics { contentDescription = "Delete $name" },
                                enabled = !deleting && rom.deleteFiles.isNotEmpty(),
                            )
                        }
                    }
                }
            }
        }
    }
    LaunchedEffect(folder.uri, deleting) {
        if (!deleting && input.inputMode == InputMode.Keyboard) backFocus.requestFocus()
    }
    pending?.let { rom ->
        DeleteRomDialog(rom, { pending = null }) {
            pending = null
            delete(rom)
        }
    }
}

@Composable
private fun DeleteRomDialog(rom: RomEntry, dismiss: () -> Unit, confirm: () -> Unit) {
    ConsoleDialog("Delete ROM?", dismiss) {
        val cancel = remember { FocusRequester() }
        val input = LocalInputModeManager.current
        Text("These files will be permanently deleted.")
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = 112.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(rom.deleteFiles, key = { it.id }) { file ->
                Text(file.path.orEmpty(), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KinButton("Cancel", dismiss, Modifier.focusRequester(cancel))
            KinButton("Delete permanently", confirm)
        }
        LaunchedEffect(Unit) { if (input.inputMode == InputMode.Keyboard) cancel.requestFocus() }
    }
}
