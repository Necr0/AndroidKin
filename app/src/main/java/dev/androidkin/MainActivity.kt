package dev.androidkin

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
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
import dev.androidkin.update.UpdateDownload
import dev.androidkin.update.UpdateInstaller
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
                initializer {
                    UpdateViewModel(
                        ReleaseCatalog(app.http),
                        UpdateInstaller(app, app.http),
                        BuildConfig.VERSION_NAME,
                    )
                }
            }
        }

    private var stepDestination: ((Int) -> Unit)? = null

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val step = stepDestination ?: return super.onKeyDown(keyCode, event)
        val direction =
            when (keyCode) {
                KeyEvent.KEYCODE_BUTTON_L1 -> -1
                KeyEvent.KEYCODE_BUTTON_R1 -> 1
                else -> return super.onKeyDown(keyCode, event)
            }
        if (event.repeatCount == 0) step(direction)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (
            stepDestination != null &&
                (keyCode == KeyEvent.KEYCODE_BUTTON_L1 || keyCode == KeyEvent.KEYCODE_BUTTON_R1)
        )
            return true
        return super.onKeyUp(keyCode, event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        androidx.core.view.WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat
                    .BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
        }
        setContent {
            MaterialTheme(
                typography = catalogType,
                colorScheme =
                    darkColorScheme(
                        primary = mint,
                        onPrimary = ink,
                        surface = ink,
                        background = ink,
                        surfaceVariant = panel,
                        onSurfaceVariant = paper,
                        outlineVariant = line,
                        secondaryContainer = panel,
                        onSurface = paper,
                        onBackground = paper,
                        outline = line,
                        secondary = mint,
                    ),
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
        val browsing = tab == "Browse" && selected == null
        var searchOpen by remember(browsing) { mutableStateOf(false) }
        var navigationFocused by remember { mutableStateOf(false) }
        var returnToGame by rememberSaveable { mutableStateOf<String?>(null) }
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
        var catalogBrowserOffered by rememberSaveable { mutableStateOf(false) }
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
        fun openUpdateInstaller() {
            val ready = updates.state.value.download as? UpdateDownload.Ready ?: return
            if (!ready.apk.isFile) {
                updates.downloadedFileMissing()
                return
            }
            try {
                startActivity(UpdateInstaller.installIntent(this, ready.apk))
            } catch (_: ActivityNotFoundException) {
                toast("Android’s package installer is unavailable.")
            } catch (_: SecurityException) {
                toast("Android blocked this installation.")
            }
        }
        val allowUpdates =
            rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
                if (packageManager.canRequestPackageInstalls()) openUpdateInstaller()
            }
        fun installUpdate() {
            if (packageManager.canRequestPackageInstalls()) {
                openUpdateInstaller()
            } else {
                try {
                    allowUpdates.launch(
                        Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.fromParts("package", packageName, null),
                        )
                    )
                } catch (_: ActivityNotFoundException) {
                    toast("Android’s installation settings are unavailable.")
                }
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
        fun offerCatalogBrowser(url: String, e: Exception) {
            if (
                e is CatalogVerificationRequired &&
                    tab == "Browse" &&
                    browser == null &&
                    menu == null &&
                    !catalogBrowserOffered
            ) {
                catalogBrowserOffered = true
                browser = Browser(url)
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
                if (selected == null) offerCatalogBrowser(listingUrl, e)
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
                    offerCatalogBrowser(url, e)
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
        fun enqueue(title: String, source: String, release: Release, f: ConsoleFolder) {
            write(true) {
                app.jobs.enqueue(
                    Job(
                        key = release.queueKey(source, f.slug),
                        title = title,
                        source = source,
                        release = release.queueLabel,
                        parts = release.encode(),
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
                            enqueue(
                                pendingGame,
                                pendingSource,
                                Release.decode(pendingLabel, pendingParts),
                                f,
                            )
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
            else enqueue(game.title, game.url, r, f)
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
        fun chooseDownload(details: GameDetails, release: Release) {
            val sources = release.sources
            menu =
                Menu(
                    "Download sources",
                    sources.map { source ->
                        val parts =
                            release.parts.count { part ->
                                part.mirrors.any { it.sourceName == source }
                            }
                        buildString {
                            append(source)
                            if (source == "VikingFile") append(" · Default")
                            if (parts < release.parts.size)
                                append(" · $parts of ${release.parts.size} parts")
                        }
                    },
                ) { index ->
                    consoleRelease(details.game, release.copy(preferredSource = sources[index]))
                }
        }
        fun chooseRelease(details: GameDetails, kind: DownloadKind) {
            val releases = details.releases.filter { it.kind == kind }
            if (releases.size == 1) chooseDownload(details, releases.single())
            else menu = Menu("Choose ${kind.label}", releases.map { it.label }) {
                chooseDownload(details, releases[it])
            }
        }
        fun mirrors(job: Job) {
            val part = Release.decode(job.release, job.parts).parts.getOrNull(job.part) ?: return
            val gone =
                org.json.JSONArray(job.missing).let { a ->
                    (0 until a.length()).map { a.getString(it) }
                }
            val available = part.mirrors.filter { it.url !in gone }
            val options =
                available
                    .filter { it.url != job.selectedHost }
                    .ifEmpty { available }
                    .sortedByDescending { it.viking }
            if (options.isEmpty()) {
                toast("No other mirror is listed for this file.")
                return
            }
            menu =
                Menu(
                    "Choose a host",
                    options.map { if (it.viking) "${it.host} · VikingFile" else it.sourceName },
                ) { i ->
                    val mirror = options[i]
                    val host = mirror.url
                    val next =
                        job.copy(
                            selectedHost = host,
                            browserUrl = host,
                            url = "",
                            agent = "",
                            referer = "",
                            validator = "",
                            filename = "",
                            stage = if (mirror.hostB) Stage.QUEUED else Stage.HOST,
                            message = "",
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
                        if (saved) {
                            if (mirror.hostB) app.kick() else browser = Browser(host, next)
                        }
                    }
                }
        }
        var rename by remember { mutableStateOf<Job?>(null) }
        var confirmClearHistory by rememberSaveable { mutableStateOf(false) }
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
        val shellActive =
            browser == null &&
                menu == null &&
                rename == null &&
                !confirmClearHistory &&
                releaseState.prompt == null
        DisposableEffect(shellActive) {
            if (shellActive)
                stepDestination = { delta ->
                    tab =
                        destinations[
                            Math.floorMod(destinations.indexOf(tab) + delta, destinations.size)]
                }
            onDispose { stepDestination = null }
        }
        BackHandler(enabled = browser == null && (tab != "Browse" || selected != null)) {
            if (tab != "Browse") tab = "Browse" else selected = null
        }
        BackHandler(enabled = shellActive && searchOpen) { searchOpen = false }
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
                Column(Modifier.fillMaxSize()) {
                    ConsoleNavigation(
                        active = tab,
                        onSearch = if (browsing) ({ searchOpen = true }) else null,
                        onFocusChange = { navigationFocused = it },
                    ) { tab = it }
                    val arrival = remember(tab) { Animatable(.80f) }
                    LaunchedEffect(arrival) { arrival.animateTo(1f, tween(110)) }
                    Box(Modifier.fillMaxSize().graphicsLayer { alpha = arrival.value }) {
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
                                                    listOf("All consoles") +
                                                        consoles.map { it.name },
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
                                        returnToGame,
                                        { returnToGame = null },
                                        {
                                            returnToGame = it.url
                                            selected = it.url
                                        },
                                        searchOpen = searchOpen,
                                        dismissSearch = { searchOpen = false },
                                        navigationFocused = navigationFocused,
                                    )
                                else if (info != null)
                                    info!!.let { details ->
                                        Detail(details, { selected = null }) {
                                            chooseRelease(details, it)
                                        }
                                    }
                                else if (detailError != null)
                                    Message(
                                        detailError!!,
                                        { retryDetail++ },
                                        { browser = Browser(selected!!) },
                                    )
                                else CircularProgressIndicator(Modifier.padding(20.dp))
                            "Queue" -> QueueScreen(jobs, ::action) { confirmClearHistory = true }
                            "About" ->
                                AboutScreen(
                                    BuildConfig.VERSION_NAME,
                                    releaseState,
                                    updates::check,
                                    updates::download,
                                    ::installUpdate,
                                    ::openGitHub,
                                )
                            else ->
                                FoldersScreen(
                                    folders,
                                    jobs.filter { it.stage == Stage.READY }.map { it.id },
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
                ConsoleDialog("Save in new folder", { rename = null }) {
                    FolderNameField(name) { name = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KinButton(
                            "Save",
                            {
                                edit(job) {
                                    it.copy(container = name, stage = Stage.QUEUED, message = "")
                                }
                                rename = null
                            },
                            primary = true,
                            enabled =
                                name.isNotBlank() && name == TransferClient.filename(null, name, ""),
                        )
                        KinButton("Back", { rename = null })
                    }
                }
            }
            if (confirmClearHistory) {
                ClearHistoryDialog({ confirmClearHistory = false }) {
                    confirmClearHistory = false
                    write { app.jobs.clearHistory() }
                }
            }
            if (browser == null && menu == null && rename == null && !confirmClearHistory) {
                releaseState.prompt?.let { release ->
                    UpdatePrompt(release, updates::dismissPrompt) {
                        if (release.apkUrl == null) {
                            updates.dismissPrompt()
                            openGitHub(release.pageUrl)
                        } else {
                            updates.download()
                            tab = "About"
                        }
                    }
                }
            }
        }
    }
}
