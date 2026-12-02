package app.ezcall.receiver

import android.content.Intent
import android.graphics.Bitmap
import androidx.appcompat.app.AppCompatDelegate
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiScrollable
import androidx.test.uiautomator.UiSelector
import androidx.test.uiautomator.Until
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PhoneToolsUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

    @Test fun connectionStateAndRadioConfirmation() {
        val state = ReceiverState
        val connected = state.connected
        val tools = state.phoneTools
        instrumentation.runOnMainSync {
            state.connected = false
            state.phoneTools = null
        }
        try {
            ActivityScenario.launch<PhoneToolsActivity>(Intent(context, PhoneToolsActivity::class.java)).use { screen ->
                screen.onActivity { it.delegate.localNightMode = AppCompatDelegate.MODE_NIGHT_NO }
                see(R.string.ez_tools_connect)
                assertFalse(device.hasObject(By.text(context.getString(R.string.ez_tools_link))))
                capture("disconnected")

                screen.onActivity {
                    state.connected = true
                    state.phoneTools = JSONObject("""{
                        "phone_allowed":true,"radio_allowed":true,"radio_ready":true,
                        "airplane":false,"bt_tether":true,"data_sim":1,"can_data_sim":true,
                        "find":true,"ringer":"normal","ringer_modes":["normal","vibrate","silent"],
                        "lines":[{"id":1,"label":"SIM 2 · Test Operator","signal":3,"network":13,"maximum":5,"choices":[4,5],"ussd":true,"menu":true}]
                    }""")
                    state.changed()
                }
                see(R.string.r_tools_sim_inactive)
                see(R.string.ez_tools_link)
                capture("light")
                val carrier = requireNotNull(device.findObject(By.text("Test Operator")))
                carrier.click()
                see(R.string.ez_tools_network_type)
                device.pressBack()

                val airplane = context.getString(R.string.ez_tools_airplane)
                if (!device.hasObject(By.desc(airplane))) {
                    UiScrollable(UiSelector().scrollable(true)).scrollIntoView(UiSelector().description(airplane))
                }
                requireNotNull(device.findObject(By.desc(airplane))).click()
                see(R.string.ez_tools_confirm_airplane)
                device.pressBack()
                assertFalse(requireNotNull(device.findObject(By.desc(airplane))).isChecked)

                screen.onActivity { it.delegate.localNightMode = AppCompatDelegate.MODE_NIGHT_YES }
                see(R.string.r_sender_connected)
                capture("dark")

                screen.onActivity {
                    state.phoneTools!!.getJSONArray("lines").put(JSONObject(
                        """{"id":2,"label":"SIM 1 · Second Network","signal":2,"network":20}"""
                    ))
                    state.changed()
                }
                assertTrue(device.wait(Until.hasObject(By.text("Second Network")), 5_000))
                assertFalse(device.hasObject(By.text(context.getString(R.string.r_tools_sim_inactive))))
                capture("dual")
            }
        } finally {
            instrumentation.runOnMainSync {
                state.connected = connected
                state.phoneTools = tools
            }
        }
    }

    private fun see(string: Int) {
        val text = context.getString(string)
        assertTrue(text, device.wait(Until.hasObject(By.text(text)), 5_000))
    }

    private fun capture(name: String) {
        if (InstrumentationRegistry.getArguments().getString("capturePhoneTools") != "true") return
        device.waitForIdle()
        val image = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        File(context.cacheDir, "phone-tools-$name.png").outputStream().use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
