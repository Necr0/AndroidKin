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
        Text("Download queue", style = MaterialTheme.typography.headlineSmall)
        if (rows.isEmpty())
            Text(
                "Games you download will appear here.",
                Modifier.padding(top = 16.dp),
                color = muted,
            )
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            contentPadding = PaddingValues(vertical = 10.dp),
        ) {
            items(rows, key = { it.id }) { job ->
                Surface(shape = MaterialTheme.shapes.medium, color = panel) {
                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(job.title, style = MaterialTheme.typography.titleMedium)
                        Text(
                            job.stage + "   ·   " + folderName(job.folder),
                            color = mint,
                            style = MaterialTheme.typography.labelLarge,
                        )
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
                        Row(Modifier.horizontalScroll(rememberScrollState())) {
                            actions.forEach { label ->
                                TextButton(onClick = { action(job, label) }) { Text(label) }
                            }
                        }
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
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Console folders", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = add) { Text("Add console") }
        }
        if (rows.isEmpty())
            Text("Choose a folder for a console here or with its first download.", color = muted)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(rows, key = { it.slug }) { f ->
                Surface(color = panel, shape = MaterialTheme.shapes.medium) {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(f.name, style = MaterialTheme.typography.titleMedium)
                            Text(folderName(f.uri), color = muted)
                        }
                        TextButton(onClick = { policy(f) }) { Text(f.policy) }
                        TextButton(onClick = { pick(f) }) { Text("Change folder") }
                    }
                }
            }
        }
    }
}
