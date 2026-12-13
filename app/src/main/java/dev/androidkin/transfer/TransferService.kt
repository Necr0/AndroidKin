package dev.androidkin.transfer

import android.app.*
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import android.webkit.CookieManager
import androidx.documentfile.provider.DocumentFile
import dev.androidkin.*
import dev.androidkin.catalog.Mirror
import dev.androidkin.catalog.Release
import dev.androidkin.queue.*
import dev.androidkin.storage.*
import java.io.File
import java.util.concurrent.Executors
import kotlin.math.min

class TransferService : Service() {
    private val worker = Executors.newSingleThreadExecutor()
    private val app
        get() = application as KinApp

    private val dao
        get() = app.jobs

    private val notices
        get() = getSystemService(NotificationManager::class.java)

    @Volatile private var stopping = false
    private var recovered = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notices.createNotificationChannel(
            NotificationChannel("transfers", "Game downloads", NotificationManager.IMPORTANCE_LOW)
        )
    }

    private fun notification(title: String, text: String): Notification {
        val open = Intent(this, MainActivity::class.java).putExtra("queue", true)
        val pending =
            PendingIntent.getActivity(
                this,
                20,
                open,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        return Notification.Builder(this, "transfers")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(pending)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(21, notification("AndroidKin", "Checking queue"))
        worker.execute {
            try {
                if (!recovered) {
                    dao.recover()
                    // A completed job can be cleared before its staged bytes are freed.
                    for (dir in File(filesDir, "staging").listFiles().orEmpty()) {
                        val id = dir.name.toLongOrNull() ?: continue
                        val stage = dao.get(id)?.stage
                        if (stage == null || Stage.isHistory(stage)) {
                            dir.deleteRecursively()
                        }
                    }
                    recovered = true
                }
                while (!stopping) {
                    dao.list().filter { it.stage == Stage.CANCEL }.forEach { cancel(it) }
                    val job = dao.claimNext() ?: break
                    process(job)
                }
            } finally {
                stopSelfResult(startId)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopping = true
        worker.shutdown()
        super.onDestroy()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopping = true
        stopSelf()
    }

    private fun work(id: Long) = File(filesDir, "staging/$id").apply { mkdirs() }

    private fun cancel(job: Job) {
        try {
            val root = work(job.id)
            Publisher(this, root).rollback()
            root.deleteRecursively()
            dao.stage(job.id, Stage.CANCELED, "")
        } catch (e: Exception) {
            dao.stage(job.id, Stage.ERROR, "Cleanup needs the destination. ${e.message.orEmpty()}")
        }
    }

    private fun change(id: Long, edit: (Job) -> Job) =
        app.db.runInTransaction {
            val row = dao.get(id) ?: error("Missing queue entry.")
            if (row.stage == Stage.CANCEL || row.stage == Stage.PAUSING || stopping) {
                throw InterruptedException()
            }
            dao.update(edit(row))
        }

    private fun process(initial: Job) {
        val id = initial.id
        val root = work(id)
        val publisher = Publisher(this, root)
        val client = TransferClient(app.http)
        val active = id to client
        app.activeTransfer.set(active)
        var publishing = false
        var checkAt = 0L
        fun checkpoint() {
            if (stopping) throw InterruptedException()
            val now = SystemClock.elapsedRealtime()
            if (now >= checkAt) {
                val stage = dao.get(id)?.stage
                if (stage == Stage.CANCEL || stage == Stage.PAUSING) throw InterruptedException()
                checkAt = now + 200
            }
        }
        try {
            val dest = DocumentFile.fromTreeUri(this, Uri.parse(initial.folder))
            if (dest?.canWrite() != true) throw FolderUnavailable()
            val release = Release.decode(initial.release, initial.parts)
            val inputs = mutableListOf<File>()
            for ((index, part) in release.parts.withIndex()) {
                checkpoint()
                val doneDir = File(root, "done-$index")
                val done = doneDir.listFiles()?.singleOrNull()
                if (done != null) {
                    inputs.add(done)
                    if (index >= (dao.get(id)?.part ?: 0)) advance(id, index)
                    continue
                }
                val job = dao.get(id)!!
                val source = release.preferredSource.ifBlank { "VikingFile" }
                val missing = org.json.JSONArray(job.missing)
                val gone = (0 until missing.length()).map { missing.getString(it) }.toSet()
                val preferred =
                    part.mirrors.firstOrNull { it.matchesSource(source) && it.url !in gone }
                val host = job.selectedHost.ifBlank { preferred?.url.orEmpty() }
                if (host.isBlank()) {
                    change(id) {
                        it.copy(
                            stage = Stage.MIRROR,
                            part = index,
                            message = "$source unavailable. Choose a host for this file.",
                        )
                    }
                    return
                }
                change(id) { it.copy(part = index, selectedHost = host, stage = Stage.ACTIVE) }
                val mirror = Mirror(host)
                val target = job.url.ifBlank { mirror.downloadUrl }
                val temp = File(root, "part-$index.partial")
                var updateAt = 0L
                val result =
                    timedPhase(id, "download part=${index + 1}") {
                        client.fetch(
                            target,
                            temp,
                            job.validator,
                            job.agent,
                            cookie = { CookieManager.getInstance().getCookie(it) },
                            referer = job.referer,
                            suggestedName = job.filename,
                            expectedTotal = job.total,
                            refreshFrom = host.takeIf { mirror.viking }.orEmpty(),
                            onHeaders = { tag, name -> dao.headers(id, tag, name) },
                        ) { bytes, total ->
                            checkpoint()
                            val now = SystemClock.elapsedRealtime()
                            if (now >= updateAt || bytes == total) {
                                dao.progress(id, bytes, total)
                                notices.notify(
                                    21,
                                    notification(
                                        job.title,
                                        "Downloading · ${android.text.format.Formatter.formatShortFileSize(this,bytes)}",
                                    ),
                                )
                                updateAt = now + 500
                            }
                        }
                    }
                when (result) {
                    is Fetch.Browser -> {
                        change(id) {
                            it.copy(
                                stage = Stage.HOST,
                                browserUrl = if (job.url.isBlank()) result.url else host,
                                message = "Continue on the host page to start the file transfer.",
                            )
                        }
                        return
                    }
                    Fetch.Gone -> {
                        change(id) {
                            if (job.url.isNotBlank())
                                it.copy(
                                    stage = Stage.HOST,
                                    browserUrl = host,
                                    url = "",
                                    message = "The file link expired. Reopen its host.",
                                )
                            else {
                                val missing = org.json.JSONArray(it.missing).put(host)
                                val gone =
                                    (0 until missing.length())
                                        .map { i -> missing.getString(i) }
                                        .toSet()
                                val others = part.mirrors.any { m -> m.url !in gone }
                                val msg = "${Mirror(host).sourceName} no longer has the file."
                                it.copy(
                                    stage = if (others) Stage.MIRROR else Stage.ERROR,
                                    missing = missing.toString(),
                                    message =
                                        msg +
                                            if (others) " Choose another host."
                                            else " No other mirror is listed.",
                                    url = "",
                                )
                            }
                        }
                        return
                    }
                    is Fetch.Saved -> {
                        doneDir.mkdirs()
                        val file = File(doneDir, result.name)
                        check(temp.renameTo(file)) { "Could not stage the completed transfer." }
                        inputs.add(file)
                        advance(id, index)
                    }
                }
            }
            check(inputs.isNotEmpty())
            var deliver = inputs.map { it to it.name }
            val names = inputs.map { it.name.lowercase() }
            val split =
                names.size > 1 &&
                    names.first().endsWith(".001") &&
                    names.withIndex().all { (i, n) ->
                        n == names.first().dropLast(3) + (i + 1).toString().padStart(3, '0')
                    }
            val first = inputs.first()
            val inspected = if (split) first.name.dropLast(4) else first.name
            val decision =
                if (
                    initial.release.contains("(incomplete set)") ||
                        (!split && Regex("""\.\d{3}$""").containsMatchIn(names.first()))
                )
                    Decision.KEEP
                else ExtractionPolicy.decide(initial.console, inspected, initial.policy)
            if (decision == Decision.ASK) {
                change(id) {
                    it.copy(
                        stage = Stage.POLICY,
                        message = "Keep this archive or extract it for this console?",
                    )
                }
                return
            }
            if (decision == Decision.UNPACK) {
                change(id) { it.copy(stage = Stage.UNPACK) }
                notices.notify(21, notification(initial.title, "Extracting"))
                val archive =
                    if (split) {
                        timedPhase(id, "join") {
                            val combined = File(File(root, "joined").apply { mkdirs() }, inspected)
                            combined.outputStream().use { out ->
                                for (f in inputs) f.inputStream().use { input ->
                                    val buf = ByteArray(131072)
                                    while (true) {
                                        checkpoint()
                                        val n = input.read(buf)
                                        if (n < 0) break
                                        out.write(buf, 0, n)
                                    }
                                }
                            }
                            combined
                        }
                    } else {
                        check(inputs.size == 1) {
                            "Keep this multipart set together using Save archive."
                        }
                        first
                    }
                val out = File(root, "extracted")
                out.deleteRecursively()
                timedPhase(id, "extract") {
                    ArchiveReader.unpack(
                        archive,
                        out,
                        min(
                            64L * 1024 * 1024 * 1024,
                            (root.usableSpace - 32L * 1024 * 1024).coerceAtLeast(0),
                        ),
                        ::checkpoint,
                    )
                }
                deliver =
                    out.walkTopDown()
                        .filter { it.isFile }
                        .map { it to it.relativeTo(out).invariantSeparatorsPath }
                        .toList()
            }
            change(id) { it.copy(stage = Stage.PUBLISH) }
            publishing = true
            notices.notify(21, notification(initial.title, "Saving to console folder"))
            timedPhase(id, "publish") {
                publisher.publish(initial.folder, deliver, initial.container, ::checkpoint)
            }
            change(id) {
                it.copy(
                    stage = Stage.READY,
                    message = deliver.joinToString(limit = 3) { f -> f.second },
                    url = "",
                    browserUrl = "",
                    agent = "",
                    referer = "",
                )
            }
            root.deleteRecursively()
        } catch (e: Exception) {
            if (publishing) runCatching { publisher.rollback() }
            val state =
                when (e) {
                    is NameConflict -> Stage.COLLISION
                    is FolderUnavailable,
                    is SecurityException -> Stage.FOLDER
                    is InterruptedException -> Stage.QUEUED
                    else -> Stage.ERROR
                }
            var canceled = false
            app.db.runInTransaction {
                val row = dao.get(id) ?: return@runInTransaction
                when (row.stage) {
                    Stage.CANCEL -> canceled = true
                    Stage.PAUSING ->
                        dao.update(
                            row.copy(
                                stage = Stage.PAUSED,
                                bytes = File(root, "part-${row.part}.partial").length(),
                                message = "",
                            )
                        )
                    else ->
                        dao.stage(
                            id,
                            state,
                            e.localizedMessage ?: "The operation could not finish.",
                        )
                }
            }
            if (canceled) cancel(initial)
        } finally {
            app.activeTransfer.compareAndSet(active, null)
        }
    }

    private inline fun <T> timedPhase(id: Long, phase: String, action: () -> T): T {
        val start = SystemClock.elapsedRealtime()
        try {
            return action()
        } finally {
            Log.i(
                "AndroidKinTransfer",
                "job=$id $phase elapsedMs=${SystemClock.elapsedRealtime() - start}",
            )
        }
    }

    private fun advance(id: Long, index: Int) {
        change(id) {
            it.copy(
                part = index + 1,
                url = "",
                missing = "[]",
                selectedHost = "",
                browserUrl = "",
                validator = "",
                filename = "",
                agent = "",
                referer = "",
                bytes = 0,
                total = -1,
            )
        }
    }
}
