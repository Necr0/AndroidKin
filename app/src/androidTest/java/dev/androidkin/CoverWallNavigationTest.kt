package dev.androidkin

import androidx.activity.compose.setContent
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.*
import androidx.test.core.app.ActivityScenario
import dev.androidkin.catalog.CatalogPage
import dev.androidkin.catalog.Game
import dev.androidkin.ui.Browse
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CoverWallNavigationTest {
    @Test
    fun searchCanCloseAndSinglePageDisablesPaging() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        ActivityScenario.launch(MainActivity::class.java).use {
            assertTrue(device.wait(Until.hasObject(By.text("AndroidKin transfer sample")), 10_000))
            assertTrue(device.wait(Until.hasObject(By.text("Previous").enabled(false)), 5_000))
            assertTrue(device.wait(Until.hasObject(By.text("Next").enabled(false)), 5_000))
            device.findObject(By.desc("Search")).click()
            assertTrue(device.wait(Until.hasObject(By.desc("Search games")), 5_000))
            // A hardware keyboard can leave the IME hidden, so Back may close search directly.
            device.pressBack()
            device.waitForIdle()
            device.findObject(By.text("Close"))?.click()
            assertTrue(device.wait(Until.gone(By.desc("Search games")), 5_000))
            assertTrue(device.wait(Until.hasObject(By.desc("Search")), 5_000))
            assertTrue(device.wait(Until.hasObject(By.text("AndroidKin transfer sample")), 5_000))
        }
    }

    @Test
    fun controllerCanPageFromAPartialRowAndRecoverMissingSelection() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            device.pressDPadDown()
            scenario.onActivity { activity ->
                activity.setContent {
                    var number by remember { mutableIntStateOf(1) }
                    var restore by remember { mutableStateOf<String?>("removed") }
                    // A page reload disposes the old grid while the next listing loads.
                    key(number) {
                        val title = if (number == 1) "First" else "Last"
                        val game = Game(title, title, null, emptyList())
                        Browse(
                            query = "", onQuery = {}, console = "All consoles", onConsole = {},
                            page = CatalogPage(listOf(game), emptyList(), number == 1),
                            pageNumber = number, onPage = { number = it },
                            loading = false, error = null, retry = {}, browser = {},
                            grid = rememberLazyGridState(), restoreUrl = restore,
                            onRestored = { restore = null }, open = {},
                        )
                    }
                }
            }
            fun focused(title: String) =
                device.wait(Until.hasObject(By.focused(true).hasDescendant(By.text(title))), 5_000)
            assertTrue("Fallback tile", focused("First"))
            device.pressDPadDown()
            assertTrue(device.wait(Until.hasObject(By.focused(true).text("Next")), 5_000))
            device.pressDPadCenter()
            assertTrue("New page tile", focused("Last"))
            device.pressDPadDown()
            assertTrue(device.wait(Until.hasObject(By.focused(true).text("Previous")), 5_000))
        }
    }
}
