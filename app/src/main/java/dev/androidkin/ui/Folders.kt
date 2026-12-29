package dev.androidkin.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import dev.androidkin.queue.ConsoleFolder
import dev.androidkin.storage.FolderUsage
import dev.androidkin.storage.RomDeletion
import dev.androidkin.storage.StorageUsage
import dev.androidkin.storage.StorageUsageReader
import kotlinx.coroutines.launch

@Composable
internal fun FoldersScreen(
    rows: List<ConsoleFolder>,
    completedTransfers: List<Long>,
    add: () -> Unit,
    pick: (ConsoleFolder) -> Unit,
    policy: (ConsoleFolder) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val reader = remember(context) { StorageUsageReader(context) }
    val scope = rememberCoroutineScope()
    val uris = rows.map { it.uri }.distinct()
    var selectedSlug by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedFolder = rows.firstOrNull { it.slug == selectedSlug }
    var refresh by remember { mutableIntStateOf(0) }
    var volumes by remember { mutableStateOf<List<StorageUsage>?>(null) }
    var folders by remember { mutableStateOf<Map<String, FolderUsage?>>(emptyMap()) }
    var deleting by remember { mutableStateOf(false) }
    var deletionMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                refresh++
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_MEDIA_MOUNTED)
            addAction(Intent.ACTION_MEDIA_UNMOUNTED)
            addAction(Intent.ACTION_MEDIA_REMOVED)
            addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
            addDataScheme("file")
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_EXPORTED)
        onDispose { context.unregisterReceiver(receiver) }
    }

    LaunchedEffect(reader, refresh, completedTransfers) {
        volumes = reader.volumes()
    }
    LaunchedEffect(reader, uris, refresh, completedTransfers) {
        folders = emptyMap()
        val selectedUri = selectedFolder?.uri
        val scanOrder = if (selectedUri == null) uris else listOf(selectedUri) + (uris - selectedUri)
        for (uri in scanOrder) {
            folders = folders + (uri to reader.folder(Uri.parse(uri)))
        }
    }

    if (selectedFolder == null) {
        FoldersContent(rows, volumes, folders, { refresh++ }, add, pick, policy) {
            deletionMessage = null
            selectedSlug = it.slug
        }
        return
    }

    val back: () -> Unit = { if (!deleting) selectedSlug = null }
    BackHandler(onBack = back)
    RomList(
        folder = selectedFolder,
        usage = folders[selectedFolder.uri],
        loading = selectedFolder.uri !in folders,
        deleting = deleting,
        message = deletionMessage,
        back = back,
        refresh = { refresh++ },
        delete = { entry ->
            if (!deleting) {
                deleting = true
                deletionMessage = null
                scope.launch {
                    try {
                        deletionMessage = when (reader.deleteRom(Uri.parse(selectedFolder.uri), entry)) {
                            RomDeletion.DELETED -> "ROM deleted."
                            RomDeletion.CHANGED -> "The ROM files changed. Check the refreshed list before deleting."
                            RomDeletion.FAILED -> "Couldn’t delete this ROM. Check that the folder is writable."
                            RomDeletion.PARTIAL -> "Only some files were deleted. Check the folder for remaining files."
                        }
                    } finally {
                        folders = folders - selectedFolder.uri
                        refresh++
                        deleting = false
                    }
                }
            }
        },
    )
}

@Composable
private fun FoldersContent(
    rows: List<ConsoleFolder>,
    volumes: List<StorageUsage>?,
    folders: Map<String, FolderUsage?>,
    refresh: () -> Unit,
    add: () -> Unit,
    pick: (ConsoleFolder) -> Unit,
    policy: (ConsoleFolder) -> Unit,
    viewRoms: (ConsoleFolder) -> Unit,
) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ScreenTitle("Console folders", Modifier.weight(1f))
            KinButton("Refresh", refresh)
            KinButton("Add console", add, primary = true)
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = line)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("Device storage", style = MaterialTheme.typography.titleMedium) }
            if (volumes == null) {
                item { Meta("Checking storage…") }
            } else {
                items(volumes) { StorageRow(it) }
            }
            if (rows.isEmpty()) {
                item {
                    EmptyPanel(
                        "No folders configured",
                        "Choose a folder for a console here or with its first download.",
                    )
                }
            }
            items(rows, key = { it.slug }) { folder ->
                Surface(color = panel, shape = edge) {
                    Column(
                        Modifier.fillMaxWidth().padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(folder.name, style = MaterialTheme.typography.titleMedium)
                        Text(folderName(folder.uri), color = muted, style = MaterialTheme.typography.bodyMedium)
                        val usage = folders[folder.uri]
                        val label = when {
                            folder.uri !in folders -> "Counting ROMs…"
                            usage == null -> "Folder unavailable"
                            else -> {
                                val count = when (usage.romCount) {
                                    null -> "ROM count unavailable"
                                    1 -> "1 ROM"
                                    else -> "${usage.romCount} ROMs"
                                }
                                val size = usage.bytes?.let { Formatter.formatShortFileSize(context, it) }
                                    ?: "Size unavailable"
                                "$count  ·  $size"
                            }
                        }
                        Text(label, color = muted, style = MaterialTheme.typography.labelMedium)
                        Row(
                            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            KinButton("View ROMs", { viewRoms(folder) }, primary = true)
                            KinButton(folder.policy, { policy(folder) })
                            KinButton("Change folder", { pick(folder) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StorageRow(volume: StorageUsage) {
    val context = LocalContext.current
    Surface(color = panel, shape = edge) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(volume.name, style = MaterialTheme.typography.titleSmall)
            val capacity = volume.capacity
            if (capacity == null) {
                Meta("Capacity unavailable")
            } else {
                val free = Formatter.formatShortFileSize(context, capacity.available)
                val used = Formatter.formatShortFileSize(context, capacity.used)
                val total = Formatter.formatShortFileSize(context, capacity.total)
                Text("$free free  ·  $used used  ·  $total total", color = muted, style = MaterialTheme.typography.labelMedium)
                LinearProgressIndicator(
                    progress = { capacity.used.toDouble().div(capacity.total).toFloat() },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                    color = mint,
                    trackColor = line,
                )
            }
        }
    }
}
