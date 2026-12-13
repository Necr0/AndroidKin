package dev.androidkin

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.documentfile.provider.DocumentFile
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import dev.androidkin.queue.Stage
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class JourneyTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)

    private fun waitForNode(selector: BySelector, timeout: Long): UiObject2? =
        device.wait(
            Condition<UiDevice, UiObject2?> { ui ->
                // Queue updates can replace a Compose virtual node while UiAutomation caches its
                // old ID.
                if (Build.VERSION.SDK_INT >= 34) instrumentation.uiAutomation.clearCache()
                ui.findObject(selector)
            },
            timeout,
        )

    private fun tap(text: String) {
        val node =
            waitForNode(By.text(text), 15000) ?: throw AssertionError("Missing control: $text")
        node.click()
    }

    @Test
    fun browseChooseFolderAndDownloadAlternateHost() {
        val app = instrumentation.targetContext.applicationContext as JourneyApp
        device.executeShellCommand("pm grant dev.androidkin android.permission.POST_NOTIFICATIONS")
        app.startActivity(
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        assertNotNull("Game card shows its size", waitForNode(By.text("1 KB"), 15000))
        tap("AndroidKin transfer sample")
        tap("Download")
        tap("VikingFile · Default")
        chooseNewFolder()
        tap("Choose host")
        tap("codeload.github.com")
        assertTrue(
            "Native downloader received the WebView handoff",
            app.transferStarted.await(25, java.util.concurrent.TimeUnit.SECONDS),
        )
        try {
            assertNotNull(
                "The active download is featured",
                waitForNode(By.text("In progress"), 5000),
            )
            tap("Pause")
            assertNotNull(
                "Pause request is visible",
                waitForNode(By.textStartsWith("Pausing"), 5000),
            )
        } finally {
            app.allowTransfer.countDown()
        }
        try {
            tap("Resume")
            assertTrue(
                "The resumed download started",
                app.resumedTransferStarted.await(15, java.util.concurrent.TimeUnit.SECONDS),
            )
            device.pressHome()
            device.sleep()
        } finally {
            app.allowResumedTransfer.countDown()
        }
        val deadline = SystemClock.elapsedRealtime() + 60000
        var stage = ""
        var message = ""
        while (SystemClock.elapsedRealtime() < deadline) {
            val row = app.jobs.list().firstOrNull { it.console == "psp" }
            stage = row?.stage.orEmpty()
            message = row?.message.orEmpty()
            if (stage == Stage.READY || stage == Stage.ERROR || stage == Stage.COLLISION) break
            SystemClock.sleep(300)
        }
        device.wakeUp()
        device.executeShellCommand("wm dismiss-keyguard")
        assertEquals("Queue: $message", Stage.READY, stage)
        val f = app.jobs.folder("psp")!!
        val root =
            androidx.documentfile.provider.DocumentFile.fromTreeUri(
                app,
                android.net.Uri.parse(f.uri),
            )!!
        val readme = root.findFile("Hello-World-master")?.findFile("README")
        assertNotNull("Extracted README", readme)
        assertEquals(
            "Hello World!",
            app.contentResolver.openInputStream(readme!!.uri)!!.bufferedReader().use {
                it.readText().trim()
            },
        )
        verifyInterruptedPublish(app, root, f.uri)

        val finished = app.jobs.list().single { it.console == "psp" }
        val paused =
            app.jobs.enqueue(
                finished.copy(
                    id = 0,
                    key = "paused-fixture",
                    title = "Paused sample",
                    stage = Stage.PAUSED,
                )
            )
        val canceled =
            app.jobs.enqueue(
                finished.copy(
                    id = 0,
                    key = "canceled-fixture",
                    title = "Canceled sample",
                    stage = Stage.CANCELED,
                )
            )
        app.startActivity(
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        tap("Queue")
        tap("Clear history")
        tap("Keep history")
        assertNotNull("Dismissal keeps downloaded history", app.jobs.get(finished.id))
        tap("Clear history")
        tap("Clear")
        assertTrue(
            "Completed and canceled records are removed",
            device.wait(
                Condition<UiDevice, Boolean> {
                    app.jobs.get(finished.id) == null && app.jobs.get(canceled) == null
                },
                5000,
            ),
        )
        assertTrue(device.wait(Until.gone(By.text("Clear history")), 5000))
        assertEquals(Stage.PAUSED, app.jobs.get(paused)?.stage)
        assertEquals(
            "Hello World!",
            app.contentResolver.openInputStream(readme.uri)!!.bufferedReader().use {
                it.readText().trim()
            },
        )
    }

    @Test
    fun savesAnUpdateAndDlcWithTheSameReleaseNameFromHostB() {
        val app = instrumentation.targetContext.applicationContext as JourneyApp
        device.executeShellCommand("pm grant dev.androidkin android.permission.POST_NOTIFICATIONS")
        app.startActivity(
            Intent(app, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        tap("AndroidKin add-on sample")
        tap("Updates")
        tap("VikingFile · Default")
        chooseNewFolder()
        tap("Choose host")
        tap("HostB")
        assertTrue(waitForAddOn(app, "Update · Sample"))
        tap("Browse")
        tap("DLC")
        tap("HostB")
        assertTrue(waitForAddOn(app, "DLC · Sample"))

        val folder = app.jobs.folder("switch")!!
        val root = DocumentFile.fromTreeUri(app, Uri.parse(folder.uri))!!
        for (name in listOf("update", "dlc")) {
            val file = root.findFile("$name.nsp") ?: throw AssertionError("Missing $name.nsp")
            val saved =
                app.contentResolver.openInputStream(file.uri)!!.bufferedReader().use { it.readText() }
            assertEquals(name, saved)
        }
    }

    private fun waitForAddOn(app: JourneyApp, release: String): Boolean =
        device.wait(
            Condition<UiDevice, Boolean> {
                app.jobs.list().any {
                    it.console == "switch" && it.release == release && it.stage == Stage.READY
                }
            },
            15000,
        )

    private fun chooseNewFolder() {
        val name = "KinTest" + System.currentTimeMillis()
        val create =
            device.wait(Until.findObject(By.descContains("New folder")), 5000)
                ?: device.findObject(
                    By.res("com.google.android.documentsui", "option_menu_create_dir")
                )
        assertNotNull("System folder picker must offer New folder", create)
        create.click()
        val field = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 5000)
        field.text = name
        device.findObject(By.res("android", "button1")).click()
        assertTrue(device.wait(Until.gone(By.clazz("android.widget.EditText")), 5000))
        assertTrue(device.wait(Until.hasObject(By.text(name)), 5000))
        device.waitForIdle()
        val use =
            device.wait(
                Until.findObject(By.text(java.util.regex.Pattern.compile("use this folder", 2))),
                10000,
            )
        assertNotNull("Folder selection", use)
        use.click()
        val allow = device.findObject(UiSelector().textMatches("(?i)allow"))
        if (allow.waitForExists(4000)) allow.click()
    }

    private fun verifyInterruptedPublish(
        app: KinApp,
        root: androidx.documentfile.provider.DocumentFile,
        tree: String,
    ) {
        val work = java.io.File(app.cacheDir, "publish-check").apply { mkdirs() }
        val source = java.io.File(work, "track").apply { writeText("track") }
        val publisher = dev.androidkin.storage.Publisher(app, work)
        val entries = listOf(source to "disc/a.bin", source to "disc/b.bin")
        val error =
            runCatching {
                    publisher.publish(tree, entries, "") {
                        if (root.findFile("disc")?.findFile("a.bin")?.length() == 5L)
                            throw java.io.IOException("Simulated interrupted write")
                    }
                }
                .exceptionOrNull()
        assertTrue(error is java.io.IOException)
        val folder = root.findFile("disc")!!
        val userFile = folder.createFile("text/plain", "notes.txt")!!
        app.contentResolver.openOutputStream(userFile.uri)!!.use { it.write("keep".toByteArray()) }
        publisher.rollback()
        assertNull(folder.findFile("a.bin"))
        assertTrue(userFile.exists())
        assertThrows(dev.androidkin.storage.NameConflict::class.java) {
            publisher.publish(tree, listOf(source to "disc/notes.txt"), "") {}
        }
        assertEquals(
            "keep",
            app.contentResolver.openInputStream(userFile.uri)!!.bufferedReader().use {
                it.readText()
            },
        )
    }
}
