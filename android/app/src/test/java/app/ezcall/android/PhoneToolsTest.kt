package app.ezcall.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneToolsTest {
    @Test
    fun carrierCodesAndRepliesRejectDialStringsAndControlCharacters() {
        assertTrue(UssdMenu.validCode("*123#"))
        assertTrue(UssdMenu.resemblesCode("*#06#"))
        assertTrue(UssdMenu.resemblesCode("*123#"))
        assertFalse(UssdMenu.resemblesCode("#31#5551234"))
        assertTrue(UssdMenu.validReply("1#"))
        for (invalid in listOf("112", "*#06#", "**04*1234*0000*0000#", "*#*#1234#*#*", "*123#\n", "*123#;id")) {
            assertFalse(invalid, UssdMenu.validCode(invalid))
        }
        assertFalse(UssdMenu.validReply("1\n2"))
        assertFalse(UssdMenu.validReply("1;id"))
    }

    @Test
    fun menuRequiresTrustedControlsInTheSameDialog() {
        val xml = """
            <hierarchy>
              <node package="com.android.phone">
                <node package="com.android.phone" resource-id="android:id/message" text="Balance &amp; plans"/>
                <node package="com.android.phone" resource-id="com.android.phone:id/input_field" class="android.widget.EditText"
                    text="" enabled="true" bounds="[10,30][110,70]"/>
                <node package="com.android.phone" resource-id="android:id/button1" enabled="true" clickable="true" bounds="[80,75][120,120]"/>
                <node package="com.android.phone" resource-id="android:id/button2" enabled="true" clickable="true" bounds="[10,75][76,120]"/>
              </node>
            </hierarchy>
        """.trimIndent()
        val trusted = setOf("com.android.phone")
        val result = checkNotNull(UssdMenu.read(xml, trusted))
        assertEquals("Balance & plans", result.message)
        assertEquals(UssdMenu.Point(60, 50), result.field)
        assertEquals(UssdMenu.Point(100, 97), result.send)
        assertEquals(UssdMenu.Point(43, 97), result.cancel)
        assertNull(UssdMenu.read(xml.replace("android:id/button2", "android:id/button3"), trusted))
        assertNull(UssdMenu.read(xml.replace("com.android.phone:id/input_field", "com.android.phone:id/pin"), trusted))
        assertNull(UssdMenu.read(xml.replace("com.android.phone", "other.package"), trusted))
        assertThrows(IllegalArgumentException::class.java) {
            UssdMenu.read("<!DOCTYPE hierarchy [<!ENTITY file SYSTEM 'file:///local'>]><hierarchy/>", trusted)
        }
    }

    @Test
    fun preferredNetworkUsesOnlySupportedGenerationsAndPreservesFallbacks() {
        val gsm = 1L shl 15
        val lte = 1L shl 12
        val nr = 1L shl 19
        val modem = gsm or lte or nr
        assertEquals(listOf(2, 4, 5), SenderRadioTools.choices(modem))
        assertNull(SenderRadioTools.maskThrough(3, modem))
        assertEquals(gsm or lte, SenderRadioTools.maskThrough(4, modem))
        assertEquals(5, SenderRadioTools.generation(modem))
        assertNull(SenderRadioTools.generation(0))
    }

    @Test
    fun bluetoothStateRequiresAnExplicitUnambiguousReport() {
        assertEquals(true, SenderRadioTools.bluetoothTethering("  mTetherOn: true\n"))
        assertEquals(false, SenderRadioTools.bluetoothTethering("  isTetheringOn=false\n"))
        assertNull(SenderRadioTools.bluetoothTethering("Adapter is ON; no PAN status"))
        assertNull(SenderRadioTools.bluetoothTethering("mTetherOn: true\nisTetheringOn: false"))
    }
}
