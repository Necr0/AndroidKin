package dev.androidkin

import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AboutTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)

    @Test
    fun downloadStaysInAboutAndRejectsAnInvalidApk() {
        val app = instrumentation.targetContext.applicationContext as JourneyApp
        app.latestReleaseVersion = "9.0.0"
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                val download = device.wait(Until.findObject(By.text("Download update")), 10_000)
                assertNotNull("The startup prompt offers the update", download)
                download.click()
                val retry = device.wait(Until.findObject(By.text("Retry download")), 10_000)
                assertNotNull("Invalid APK returns to an in-app retry", retry)
                assertTrue(device.hasObject(By.text("Latest release v9.0.0")))
                assertTrue(device.hasObject(By.text("The downloaded file isn’t a readable APK.")))
                assertFalse(device.hasObject(By.text("Install update")))
            }
        } finally {
            app.latestReleaseVersion = BuildConfig.VERSION_NAME
        }
    }

    @Test
    fun showsAboutDetailsAndPromptsForANewerGitHubRelease() {
        val app = instrumentation.targetContext.applicationContext as JourneyApp
        app.latestReleaseVersion = "9.0.0"
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                assertTrue(device.wait(Until.hasObject(By.text("Update available")), 10_000))
                assertTrue(device.hasObject(By.text("Download update")))
                device.findObject(By.text("Later")).click()

                val about = device.wait(Until.findObject(By.text("About")), 5_000)
                assertNotNull("About tab is visible", about)
                about.click()
                assertTrue(
                    device.wait(
                        Until.hasObject(By.text("Installed v${BuildConfig.VERSION_NAME}")),
                        5_000,
                    )
                )
                assertTrue(device.hasObject(By.text("Necr0 on GitHub")))
                val check = device.wait(Until.findObject(By.text("Check for updates")), 5_000)
                assertNotNull("About offers an update check", check)
                check.click()
                assertTrue(device.wait(Until.hasObject(By.text("Update available")), 5_000))
                device.findObject(By.text("Later")).click()

                val x = device.displayWidth * 4 / 5
                val y = device.displayHeight
                repeat(3) {
                    if (!device.hasObject(By.text("Updater test notes"))) {
                        device.swipe(x, y * 4 / 5, x, y / 4, 18)
                        device.waitForIdle()
                    }
                }
                assertTrue(
                    "About shows the GitHub release notes",
                    device.hasObject(By.text("Updater test notes")),
                )
            }
        } finally {
            app.latestReleaseVersion = BuildConfig.VERSION_NAME
        }
    }
}
