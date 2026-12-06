package dev.androidkin

import android.view.KeyEvent
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ControllerTest {
    @Test
    fun openGameReturnToTileAndSwitchTabs() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val title = "AndroidKin transfer sample"
        val focusedGame = By.focused(true).hasDescendant(By.text(title))
        ActivityScenario.launch(MainActivity::class.java).use {
            assertTrue(device.wait(Until.hasObject(By.text(title)), 10_000))
            // Start in touch mode at a known card, then use the controller throughout.
            device.findObject(By.text(title)).click()
            assertTrue(device.wait(Until.hasObject(By.text("Download")), 5_000))
            device.pressKeyCode(KeyEvent.KEYCODE_DPAD_RIGHT)
            device.pressKeyCode(KeyEvent.KEYCODE_BUTTON_B)
            assertTrue(device.wait(Until.hasObject(focusedGame), 5_000))
            device.pressKeyCode(KeyEvent.KEYCODE_BUTTON_A)
            assertTrue(device.wait(Until.hasObject(By.focused(true).text("Download")), 5_000))
            assertTrue(device.wait(Until.hasObject(By.desc("Open screenshot 1")), 5_000))
            device.pressKeyCode(KeyEvent.KEYCODE_BUTTON_A)
            assertTrue(
                device.wait(Until.hasObject(By.focused(true).text("VikingFile · Default")), 5_000)
            )
            device.pressKeyCode(KeyEvent.KEYCODE_DPAD_DOWN)
            assertTrue(
                device.wait(Until.hasObject(By.focused(true).text("codeload.github.com")), 5_000)
            )
            device.pressKeyCode(KeyEvent.KEYCODE_BUTTON_B)
            device.pressKeyCode(KeyEvent.KEYCODE_DPAD_DOWN)
            assertTrue(
                "The first thumbnail is reachable from Download",
                device.wait(Until.hasObject(By.focused(true).desc("Open screenshot 1")), 5_000),
            )
            device.pressKeyCode(KeyEvent.KEYCODE_BUTTON_A)
            assertTrue(device.wait(Until.hasObject(By.text("1 / 2")), 5_000))
            assertTrue(device.wait(Until.hasObject(By.focused(true).text("Next")), 5_000))
            device.pressKeyCode(KeyEvent.KEYCODE_BUTTON_A)
            assertTrue(device.wait(Until.hasObject(By.text("2 / 2")), 5_000))
            device.pressKeyCode(KeyEvent.KEYCODE_BUTTON_B)
            device.pressKeyCode(KeyEvent.KEYCODE_BUTTON_B)
            assertTrue(device.wait(Until.hasObject(focusedGame), 5_000))
            device.pressKeyCode(KeyEvent.KEYCODE_BUTTON_R1)
            assertTrue(device.wait(Until.hasObject(By.text("Download queue")), 5_000))
            device.pressKeyCode(KeyEvent.KEYCODE_BUTTON_L1)
            assertTrue(
                "L1 returns to the catalog",
                device.wait(Until.hasObject(By.text(title)), 5_000),
            )
        }
    }
}
