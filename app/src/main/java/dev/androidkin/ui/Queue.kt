package dev.androidkin.ui

import android.net.Uri
import android.provider.DocumentsContract
import android.text.format.Formatter
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.androidkin.queue.*

fun folderName(uri: String) =
    runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(uri)) }.getOrDefault(uri)

@Composable
fun QueueScreen(rows: List<Job>, action: (Job, String) -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ScreenTitle("Download queue")
            Meta(if (rows.size == 1) "1 transfer" else "${rows.size} transfers")
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = line)
        if (rows.isEmpty()) EmptyPanel("Queue is empty", "Games you download will appear here.")
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 10.dp),
        ) {
            items(rows, key = { it.id }) { job ->
                Surface(shape = edge, color = panel) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(
                                job.title,
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            key(job.stage) {
                                Text(
                                    when (job.stage) {
                                        Stage.HOST -> "Waiting for host"
                                        Stage.MIRROR -> "Mirror required"
                                        Stage.FOLDER -> "Folder required"
                                        Stage.POLICY -> "Extraction choice required"
                                        else -> job.stage
                                    },
                                    color = mint,
                                    style = MaterialTheme.typography.labelLarge,
                                )
                            }
                        }
                        Meta(folderName(job.folder))
                        val actions = buildList {
                            when (job.stage) {
                                Stage.ACTIVE,
                                Stage.QUEUED -> add("Pause")
                                Stage.PAUSED -> add("Resume")
                                Stage.HOST -> {
                                    add("Open host")
                                    add("Other hosts")
                                }
                                Stage.MIRROR -> add("Choose host")
                                Stage.POLICY -> {
                                    add("Extract")
                                    add("Save archive")
                                }
                                Stage.FOLDER -> add("Choose folder")
                                Stage.COLLISION -> add("Save in new folder")
                                Stage.ERROR -> {
                                    add("Retry")
                                    if (job.part < org.json.JSONArray(job.parts).length())
                                        add("Other hosts")
                                    else add("Save archive")
                                }
                            }
                            if (job.stage !in setOf(Stage.CANCELED, Stage.READY, Stage.CANCEL))
                                add("Cancel")
                        }
                        if (actions.isNotEmpty())
                            Row(
                                Modifier.padding(top = 8.dp)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                actions.forEachIndexed { index, label ->
                                    key(label) {
                                        KinButton(
                                            label,
                                            { action(job, label) },
                                            primary = index == 0 && label != "Cancel",
                                        )
                                    }
                                }
                            }
                        if (
                            job.stage == Stage.ACTIVE ||
                                (job.stage in setOf(Stage.PAUSING, Stage.PAUSED) && job.bytes > 0)
                        ) {
                            if (job.total > 0)
                                LinearProgressIndicator(
                                    progress = {
                                        (job.bytes.toFloat() / job.total).coerceIn(0f, 1f)
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            else if (job.stage == Stage.ACTIVE)
                                LinearProgressIndicator(Modifier.fillMaxWidth())
                            Text(
                                Formatter.formatShortFileSize(context, job.bytes) +
                                    if (job.total > 0)
                                        " / " + Formatter.formatShortFileSize(context, job.total)
                                    else ""
                            )
                        }
                        if (job.message.isNotBlank()) Text(job.message, color = muted)
                    }
                }
            }
        }
    }
}

@Composable
fun FoldersScreen(
    rows: List<ConsoleFolder>,
    add: () -> Unit,
    pick: (ConsoleFolder) -> Unit,
    policy: (ConsoleFolder) -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ScreenTitle("Console folders")
            KinButton("Add console", add, primary = true)
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = line)
        if (rows.isEmpty())
            EmptyPanel(
                "No folders configured",
                "Choose a folder for a console here or with its first download.",
            )
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(rows, key = { it.slug }) { f ->
                Surface(color = panel, shape = edge) {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(f.name, style = MaterialTheme.typography.titleMedium)
                            Text(folderName(f.uri), color = muted)
                        }
                        KinButton(f.policy, { policy(f) })
                        KinButton("Change folder", { pick(f) })
                    }
                }
            }
        }
    }
}
