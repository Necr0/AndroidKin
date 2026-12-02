package dev.androidkin

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.androidkin.catalog.*
import dev.androidkin.queue.*
import dev.androidkin.queue.Job
import dev.androidkin.storage.ExtractionPolicy
import dev.androidkin.transfer.TransferClient
import dev.androidkin.ui.*
import dev.androidkin.update.ReleaseCatalog
import dev.androidkin.update.UpdateViewModel
import kotlinx.coroutines.*

private data class Menu(val title: String, val choices: List<String>, val pick: (Int) -> Unit)

private data class Browser(val url: String, val job: Job? = null)

class MainActivity : ComponentActivity() {
    private val app
        get() = application as KinApp

    private val updates by
        viewModels<UpdateViewModel> {
            viewModelFactory {
                initializer { UpdateViewModel(ReleaseCatalog(app.http), BuildConfig.VERSION_NAME) }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme =
                    darkColorScheme(
                        primary = mint,
                        onPrimary = ink,
                        surface = ink,
                        background = ink,
                        surfaceVariant = panel,
                        onSurface = Color(0xffeff5f5),
                        secondary = mint,
                    )
            ) {
                Surface(Modifier.fillMaxSize()) { AndroidKin() }
            }
        }
    }

    @Composable
    private fun AndroidKin() {
        var tab by rememberSaveable {
            mutableStateOf(if (intent.getBooleanExtra("queue", false)) "Queue" else "Browse")
        }
        var query by rememberSaveable { mutableStateOf("") }
        var filter by rememberSaveable { mutableStateOf<String?>(null) }
        var pageNumber by rememberSaveable { mutableIntStateOf(1) }
        var selected by rememberSaveable { mutableStateOf<String?>(null) }
        var page by remember { mutableStateOf<CatalogPage?>(null) }
        var consoles by remember { mutableStateOf(emptyList<Console>()) }
        var info by remember { mutableStateOf<GameDetails?>(null) }
        var listingError by remember { mutableStateOf<String?>(null) }
        var detailError by remember { mutableStateOf<String?>(null) }
        var loading by remember { mutableStateOf(false) }
        var retryList by remember { mutableIntStateOf(0) }
        var retryDetail by remember { mutableIntStateOf(0) }
        var menu by remember { mutableStateOf<Menu?>(null) }
        var browser by remember { mutableStateOf<Browser?>(null) }
        val jobs by app.jobs.observe().collectAsState(initial = emptyList())
        val folders by app.jobs.folders().collectAsState(initial = emptyList())
        val releaseState by updates.state.collectAsState()
        val scope = rememberCoroutineScope()
        val grid = rememberLazyGridState()
        val listingUrl = app.catalog.listingUrl(query, filter, pageNumber)
        fun toast(text: String) {
            Toast.makeText(this, text, Toast.LENGTH_LONG).show()
        }
        fun openGitHub(url: String) {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            } catch (_: ActivityNotFoundException) {
                toast("No browser is available to open GitHub.")
            }
        }
        fun write(kick: Boolean = false, block: () -> Unit) {
            scope.launch {
                try {
                    withContext(Dispatchers.IO) { block() }
                    if (kick) app.kick()
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    toast(e.message ?: "Could not save this change.")
                }
            }
        }
        fun edit(job: Job, kick: Boolean = true, op: (Job) -> Job) =
            write(kick) {
                app.db.runInTransaction {
                    val current = app.jobs.get(job.id)
                    if (current != null && current.stage == job.stage) app.jobs.update(op(current))
                }
            }
        LaunchedEffect(Unit) {
            if (
                withContext(Dispatchers.IO) {
                    app.jobs.list().any {
                        it.stage in
                            setOf(
                                Stage.QUEUED,
                                Stage.ACTIVE,
                                Stage.PAUSING,
                                Stage.UNPACK,
                                Stage.PUBLISH,
                                Stage.CANCEL,
                            )
                    }
                }
            )
                app.kick()
        }
        LaunchedEffect(listingUrl, retryList) {
            loading = true
            listingError = null
            page = null
            try {
                delay(240)
                val html = app.catalog.load(listingUrl)
                val data =
                    withContext(Dispatchers.Default) { AxeKinCatalog.parsePage(html, listingUrl) }
                page = data
                consoles = data.consoles
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                listingError = e.message ?: "Could not load catalog."
            } finally {
                loading = false
            }
        }
        LaunchedEffect(selected, retryDetail) {
            val url = selected
            info = null
            detailError = null
            if (url != null)
                try {
                    val html = app.catalog.load(url)
                    info = withContext(Dispatchers.Default) { AxeKinCatalog.parseDetail(html, url) }
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    detailError = e.message ?: "Could not load game."
                }
        }
        val notify =
            rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
        var folderSlug by rememberSaveable { mutableStateOf("") }
        var folderTitle by rememberSaveable { mutableStateOf("") }
        var pendingGame by rememberSaveable { mutableStateOf("") }
        var pendingSource by rememberSaveable { mutableStateOf("") }
        var pendingLabel by rememberSaveable { mutableStateOf("") }
        var pendingParts by rememberSaveable { mutableStateOf("") }
        var repair by rememberSaveable { mutableLongStateOf(0L) }
        fun enqueue(title: String, source: String, label: String, parts: String, f: ConsoleFolder) {
            write(true) {
                app.jobs.enqueue(
                    Job(
                        key = listOf(source, f.slug, label).joinToString("|"),
                        title = title,
                        source = source,
                        release = label,
                        parts = parts,
                        folder = f.uri,
                        policy = f.policy,
                        console = f.slug,
                    )
                )
            }
            tab = "Queue"
            if (
                Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                        android.content.pm.PackageManager.PERMISSION_GRANTED
            )
                notify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        val picker =
            rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
                if (uri != null)
                    try {
                        contentResolver.takePersistableUriPermission(
                            uri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                        )
                        val f =
                            ConsoleFolder(
                                folderSlug,
                                folderTitle,
                                uri.toString(),
                                folders.find { it.slug == folderSlug }?.policy ?: "Automatic",
                            )
                        val repairId = repair
                        write(repairId != 0L) {
                            app.jobs.save(f)
                            if (repairId != 0L)
                                app.jobs.get(repairId)?.let {
                                    if (it.stage == Stage.FOLDER)
                                        app.jobs.update(
                                            it.copy(
                                                folder = f.uri,
                                                stage = Stage.QUEUED,
                                                message = "",
                                            )
                                        )
                                }
                        }
                        if (pendingGame.isNotEmpty())
                            enqueue(pendingGame, pendingSource, pendingLabel, pendingParts, f)
                    } catch (e: Exception) {
                        toast("Folder access failed. Choose a writable directory.")
                    }
                pendingGame = ""
                repair = 0L
            }
        fun pick(c: Console, game: Game? = null, r: Release? = null, job: Job? = null) {
            folderSlug = c.slug
            folderTitle = c.name
            pendingGame = game?.title.orEmpty()
            pendingSource = game?.url.orEmpty()
            pendingLabel = r?.label.orEmpty()
            pendingParts = r?.encode().orEmpty()
            repair = job?.id ?: 0L
            picker.launch(null)
        }
        fun queueRelease(game: Game, r: Release, c: Console) {
            val f = folders.find { it.slug == c.slug }
            if (f == null) pick(c, game, r)
            else enqueue(game.title, game.url, r.label, r.encode(), f)
        }
        fun consoleRelease(game: Game, r: Release) {
            val cs = game.consoles
            when (cs.size) {
                0 -> toast("AxeKin did not identify this game’s console.")
                1 -> queueRelease(game, r, cs.first())
                else ->
                    menu =
                        Menu("Choose console", cs.map { it.name }) { queueRelease(game, r, cs[it]) }
            }
        }
        fun mirrors(job: Job) {
            val part = Release.decode(job.release, job.parts).parts.getOrNull(job.part) ?: return
            val gone =
                org.json.JSONArray(job.missing).let { a ->
                    (0 until a.length()).map { a.getString(it) }
                }
            val available = part.mirrors.filter { it.url !in gone }
            val options = available.filter { it.url != job.selectedHost }.ifEmpty { available }
            if (options.isEmpty()) {
                toast("No other mirror is listed for this file.")
                return
            }
            menu =
                Menu("Choose a host", options.map { it.host }) { i ->
                    val host = options[i].url
                    val next =
                        job.copy(
                            selectedHost = host,
                            browserUrl = host,
                            url = "",
                            validator = "",
                            filename = "",
                            stage = Stage.HOST,
                        )
                    scope.launch {
                        val saved =
                            withContext(Dispatchers.IO) {
                                app.db.runInTransaction<Boolean> {
                                    if (app.jobs.get(job.id)?.stage != job.stage) false
                                    else {
                                        app.jobs.update(next)
                                        true
                                    }
                                }
                            }
                        if (saved) browser = Browser(host, next)
                    }
                }
        }
        var rename by remember { mutableStateOf<Job?>(null) }
        fun action(job: Job, label: String) {
            when (label) {
                "Pause",
                "Cancel" ->
                    write(kick = label == "Cancel") {
                        var transfer: TransferClient? = null
                        app.db.runInTransaction {
                            val current = app.jobs.get(job.id) ?: return@runInTransaction
                            val next =
                                when {
                                    label == "Cancel" &&
                                        current.stage !in setOf(Stage.READY, Stage.CANCELED) ->
                                        Stage.CANCEL
                                    label == "Pause" && current.stage == Stage.ACTIVE ->
                                        Stage.PAUSING
                                    label == "Pause" && current.stage == Stage.QUEUED ->
                                        Stage.PAUSED
                                    else -> return@runInTransaction
                                }
                            transfer =
                                app.activeTransfer.get()?.takeIf { it.first == job.id }?.second
                            app.jobs.stage(job.id, next, "")
                        }
                        transfer?.cancel()
                    }
                "Resume" -> edit(job) { it.copy(stage = Stage.QUEUED, message = "") }
                "Retry" -> edit(job) { it.copy(stage = Stage.QUEUED, missing = "[]", message = "") }
                "Save archive",
                "Extract" ->
                    edit(job) {
                        it.copy(
                            policy =
                                if (label == "Extract") "Extract supported archives"
                                else "Keep archive",
                            stage = Stage.QUEUED,
                            message = "",
                        )
                    }
                "Save in new folder" -> rename = job
                "Choose folder" ->
                    pick(
                        Console(
                            job.console,
                            folders.find { it.slug == job.console }?.name ?: job.console,
                        ),
                        job = job,
                    )
                "Open host" -> browser = Browser(job.browserUrl.ifBlank { job.selectedHost }, job)
                "Choose host",
                "Other hosts" -> mirrors(job)
            }
        }
        BackHandler(enabled = browser == null && (tab != "Browse" || selected != null)) {
            if (tab != "Browse") tab = "Browse" else selected = null
        }
        Box(Modifier.fillMaxSize().background(ink).safeDrawingPadding()) {
            val b = browser
            if (b != null)
                key(b) {
                    HostBrowser(
                        b.url,
                        { browser = null },
                        onFile =
                            b.job?.let { job ->
                                { h ->
                                    edit(job) {
                                        it.copy(
                                            stage = Stage.QUEUED,
                                            url = h.url,
                                            agent = h.agent,
                                            referer = h.ref,
                                            filename = h.name,
                                            message = "",
                                        )
                                    }
                                    browser = null
                                    tab = "Queue"
                                }
                            },
                        catalogHtml =
                            if (b.job != null) null
                            else
                                { url, html ->
                                    try {
                                        if (selected == url) {
                                            info = AxeKinCatalog.parseDetail(html, url)
                                            detailError = null
                                        } else {
                                            page = AxeKinCatalog.parsePage(html, url)
                                            consoles = page!!.consoles
                                            listingError = null
                                        }
                                        browser = null
                                    } catch (e: Exception) {
                                        toast("Could not read the catalog page.")
                                    }
                                },
                        onGone =
                            b.job?.let { job ->
                                {
                                    edit(job, false) { row ->
                                        val missing =
                                            org.json.JSONArray(row.missing).put(row.selectedHost)
                                        val gone =
                                            (0 until missing.length()).map { missing.getString(it) }
                                        val choices =
                                            Release.decode(row.release, row.parts)
                                                .parts[row.part]
                                                .mirrors
                                        val remaining = choices.any { it.url !in gone }
                                        row.copy(
                                            stage = if (remaining) Stage.MIRROR else Stage.ERROR,
                                            missing = missing.toString(),
                                            message =
                                                if (remaining)
                                                    "This host is unavailable. Choose another host."
                                                else "No working mirror remains for this file.",
                                        )
                                    }
                                    browser = null
                                    tab = "Queue"
                                }
                            },
                    )
                }
            else
                Row(Modifier.fillMaxSize()) {
                    Column(
                        Modifier.fillMaxHeight()
                            .width(94.dp)
                            .background(Color(0xff151e27))
                            .verticalScroll(rememberScrollState())
                            .padding(6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            "AndroidKin",
                            style = MaterialTheme.typography.labelLarge,
                            color = mint,
                            modifier = Modifier.padding(vertical = 4.dp),
                        )
                        for (t in listOf("Browse", "Queue", "Folders", "About")) {
                            Surface(
                                onClick = { tab = t },
                                shape = MaterialTheme.shapes.medium,
                                color = if (tab == t) mint else panel,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Box(Modifier.height(48.dp), contentAlignment = Alignment.Center) {
                                    Text(t, color = if (tab == t) ink else Color.White)
                                }
                            }
                        }
                    }
                    when (tab) {
                        "Browse" ->
                            if (selected == null)
                                Browse(
                                    query,
                                    {
                                        query = it
                                        pageNumber = 1
                                        scope.launch { grid.scrollToItem(0) }
                                    },
                                    consoles.find { it.slug == filter }?.name ?: "All consoles",
                                    {
                                        menu =
                                            Menu(
                                                "Browse by console",
                                                listOf("All consoles") + consoles.map { it.name },
                                            ) {
                                                filter = consoles.getOrNull(it - 1)?.slug
                                                pageNumber = 1
                                                scope.launch { grid.scrollToItem(0) }
                                            }
                                    },
                                    page,
                                    pageNumber,
                                    {
                                        pageNumber = it
                                        scope.launch { grid.scrollToItem(0) }
                                    },
                                    loading,
                                    listingError,
                                    { retryList++ },
                                    { browser = Browser(listingUrl) },
                                    grid,
                                    { selected = it.url },
                                )
                            else if (info != null)
                                Detail(info!!, { selected = null }) {
                                    val d = info!!
                                    if (d.releases.size == 1)
                                        consoleRelease(d.game, d.releases.first())
                                    else
                                        menu =
                                            Menu("Choose base game", d.releases.map { it.label }) {
                                                consoleRelease(d.game, d.releases[it])
                                            }
                                }
                            else if (detailError != null)
                                Message(
                                    detailError!!,
                                    { retryDetail++ },
                                    { browser = Browser(selected!!) },
                                )
                            else CircularProgressIndicator(Modifier.padding(20.dp))
                        "Queue" -> QueueScreen(jobs, ::action)
                        "About" ->
                            AboutScreen(
                                BuildConfig.VERSION_NAME,
                                releaseState,
                                updates::check,
                                ::openGitHub,
                            )
                        else ->
                            FoldersScreen(
                                folders,
                                {
                                    if (consoles.isEmpty())
                                        toast("Load the catalog to see available consoles.")
                                    else
                                        menu =
                                            Menu("Choose console", consoles.map { it.name }) {
                                                pick(consoles[it])
                                            }
                                },
                                { pick(Console(it.slug, it.name)) },
                                { f ->
                                    menu =
                                        Menu(
                                            "Extraction for " + f.name,
                                            ExtractionPolicy.choices,
                                        ) { i ->
                                            write {
                                                app.jobs.save(
                                                    f.copy(policy = ExtractionPolicy.choices[i])
                                                )
                                            }
                                        }
                                },
                            )
                    }
                }
            menu?.let { m ->
                Choices(m.title, m.choices, { menu = null }) { i ->
                    menu = null
                    m.pick(i)
                }
            }
            rename?.let { job ->
                var name by
                    remember(job.id) {
                        mutableStateOf(
                            TransferClient.filename(null, job.title, "Game") + " (" + job.id + ")"
                        )
                    }
                AlertDialog(
                    onDismissRequest = { rename = null },
                    title = { Text("Save in new folder") },
                    text = {
                        OutlinedTextField(
                            name,
                            { name = it },
                            singleLine = true,
                            label = { Text("Folder name") },
                        )
                    },
                    confirmButton = {
                        TextButton(
                            enabled =
                                name.isNotBlank() &&
                                    name == TransferClient.filename(null, name, ""),
                            onClick = {
                                edit(job) {
                                    it.copy(container = name, stage = Stage.QUEUED, message = "")
                                }
                                rename = null
                            },
                        ) {
                            Text("Save")
                        }
                    },
                    dismissButton = { TextButton(onClick = { rename = null }) { Text("Back") } },
                )
            }
            if (browser == null && menu == null && rename == null) {
                releaseState.prompt?.let { release ->
                    UpdatePrompt(release, updates::dismissPrompt) { link ->
                        updates.dismissPrompt()
                        openGitHub(link)
                    }
                }
            }
        }
    }
}
