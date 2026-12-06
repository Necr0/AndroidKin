package dev.androidkin.ui

import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import android.text.format.Formatter
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.unit.dp
import dev.androidkin.queue.*
import kotlinx.coroutines.delay

fun folderName(uri: String) =
    runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(uri)) }.getOrDefault(uri)

@Composable
fun QueueScreen(rows: List<Job>, action: (Job, String) -> Unit, clearHistory: () -> Unit) {
    val activeStages = setOf(Stage.ACTIVE, Stage.PAUSING, Stage.UNPACK, Stage.PUBLISH)
    val (history, pending) = rows.partition { Stage.isHistory(it.stage) }
    val active = pending.filter { it.stage in activeStages }
    val upcoming = pending.filter { it.stage == Stage.QUEUED }
    val waiting = pending.filter { it.stage !in activeStages && it.stage != Stage.QUEUED }

    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            ScreenTitle("Download queue")
            Meta(if (rows.size == 1) "1 transfer" else "${rows.size} transfers")
        }
        HorizontalDivider(Modifier.padding(top = 8.dp), color = line)
        if (rows.isEmpty()) {
            EmptyPanel(
                "Queue is empty",
                "Games you download will appear here.",
                Modifier.padding(top = 10.dp),
            )
        } else {
            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(7.dp),
                contentPadding = PaddingValues(vertical = 10.dp),
            ) {
                transferSection("In progress", active, action, featured = true)
                transferSection("Up next", upcoming, action)
                transferSection("Waiting", waiting, action)
                transferSection("History", history.asReversed(), action) {
                    KinButton("Clear history", clearHistory)
                }
            }
        }
    }
}

private fun LazyListScope.transferSection(
    label: String,
    jobs: List<Job>,
    action: (Job, String) -> Unit,
    featured: Boolean = false,
    headerAction: (@Composable () -> Unit)? = null,
) {
    if (jobs.isEmpty()) return
    item(key = label) {
        Row(
            Modifier.fillMaxWidth().padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Meta(jobs.size.toString())
            headerAction?.invoke()
        }
    }
    items(jobs, key = { it.id }) { JobRow(it, featured, action) }
}

@Composable
internal fun ClearHistoryDialog(dismiss: () -> Unit, clear: () -> Unit) {
    ConsoleDialog("Clear download history?", dismiss) {
        val keep = remember { FocusRequester() }
        val input = LocalInputModeManager.current
        Text("Remove the queue records for completed and canceled downloads.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KinButton("Keep history", dismiss, Modifier.focusRequester(keep))
            KinButton("Clear", clear)
        }
        LaunchedEffect(Unit) { if (input.inputMode == InputMode.Keyboard) keep.requestFocus() }
    }
}

@Composable
private fun JobRow(job: Job, featured: Boolean, action: (Job, String) -> Unit) {
    val status =
        when (job.stage) {
            Stage.HOST -> "Waiting for host"
            Stage.MIRROR -> "Mirror required"
            Stage.FOLDER -> "Folder required"
            Stage.POLICY -> "Extraction choice required"
            else -> job.stage
        }
    val actions = jobActions(job)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = edge,
        color = panel,
        border = BorderStroke(1.dp, if (featured) mint.copy(alpha = .55f) else line),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        job.title,
                        style =
                            if (featured) MaterialTheme.typography.titleLarge
                            else MaterialTheme.typography.titleMedium,
                    )
                    Meta(folderName(job.folder))
                }
                key(job.stage) {
                    Text(status, color = mint, style = MaterialTheme.typography.labelLarge)
                }
            }
            if (actions.isNotEmpty()) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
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
            }
            if (
                job.stage == Stage.ACTIVE ||
                    (job.stage in setOf(Stage.PAUSING, Stage.PAUSED) && job.bytes > 0)
            ) {
                TransferProgress(job)
            }
            if (job.message.isNotBlank()) Text(job.message, color = muted)
        }
    }
}

@Composable
private fun TransferProgress(job: Job) {
    val context = LocalContext.current
    val progress = if (job.total > 0) (job.bytes.toFloat() / job.total).coerceIn(0f, 1f) else null
    if (progress != null) {
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(6.dp),
            color = if (job.stage == Stage.ACTIVE) mint else muted,
            trackColor = line,
        )
    } else if (job.stage == Stage.ACTIVE) {
        LinearProgressIndicator(
            Modifier.fillMaxWidth().height(6.dp),
            color = mint,
            trackColor = line,
        )
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        val bytes = Formatter.formatShortFileSize(context, job.bytes)
        val total =
            if (job.total > 0) " / " + Formatter.formatShortFileSize(context, job.total) else ""
        Meta(bytes + total)
        if (job.stage == Stage.ACTIVE) {
            measureTransferSpeed(job)?.let { speed ->
                Meta(Formatter.formatShortFileSize(context, speed) + "/s")
            }
        }
        if (progress != null) Meta("${(progress * 100).toInt()}%")
    }
}

private data class ProgressSample(val bytes: Long, val timeMs: Long)

@Composable
private fun measureTransferSpeed(job: Job): Long? {
    var previous by
        remember(job.id, job.part, job.selectedHost) { mutableStateOf<ProgressSample?>(null) }
    var speed by remember(job.id, job.part, job.selectedHost) { mutableStateOf<Long?>(null) }
    LaunchedEffect(job.id, job.part, job.selectedHost, job.bytes) {
        val now = ProgressSample(job.bytes, SystemClock.elapsedRealtime())
        val last = previous
        previous = now
        val elapsed = if (last == null) 0L else now.timeMs - last.timeMs
        speed =
            if (last != null && elapsed > 0 && now.bytes > last.bytes) {
                ((now.bytes - last.bytes) * 1000.0 / elapsed).toLong()
            } else null
        delay(3000)
        previous = null
        speed = null
    }
    return speed
}

private fun jobActions(job: Job): List<String> = buildList {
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
            if (job.part < org.json.JSONArray(job.parts).length()) add("Other hosts")
            else add("Save archive")
        }
    }
    if (job.stage !in setOf(Stage.CANCELED, Stage.READY, Stage.CANCEL)) add("Cancel")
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
