package app.ezcall.android

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.EOFException

class BluetoothMediaWireTest {
    @Test fun activeCallAllowsOnlyItsAudioReceiverToRecoverCoC() {
        assertTrue(canOfferBluetoothMedia(callBusy = true, audioActive = true, ownsAudio = true))
        assertFalse(canOfferBluetoothMedia(callBusy = true, audioActive = true, ownsAudio = false))
        assertFalse(canOfferBluetoothMedia(callBusy = true, audioActive = false, ownsAudio = true))
        assertTrue(canOfferBluetoothMedia(callBusy = false, audioActive = false, ownsAudio = false))
    }

    @Test fun offerTokenHasDistinctInteroperableProofs() {
        val token = ByteArray(32) { it.toByte() }
        assertEquals("4d2ba612bc8996937e7fbe1b3f3b75e42d17b655e51a789d895a335f27825d00", BluetoothMediaWire.proof(token, sender = true).hex())
        assertEquals("2e1245ae8fa94518d262cca9712eab6a814eda57a66d8e7d809818a3a7b5e915", BluetoothMediaWire.proof(token, sender = false).hex())
    }

    @Test fun framesSurviveSplitAndCoalescedReadsAtSocketChunkLimit() {
        val packet = ByteArray(512) { it.toByte() }
        val tail = byteArrayOf(5, 6, 7)
        val output = object : ByteArrayOutputStream() {
            override fun write(bytes: ByteArray, offset: Int, length: Int) {
                check(length <= 23)
                super.write(bytes, offset, length)
            }
        }
        BluetoothMediaWire.write(output, BluetoothMediaWire.frame(packet), 23)
        BluetoothMediaWire.write(output, BluetoothMediaWire.frame(tail), 23)
        assertEquals(519, output.size())
        DataInputStream(output.toByteArray().inputStream()).use {
            assertArrayEquals(packet, BluetoothMediaWire.read(it))
            assertArrayEquals(tail, BluetoothMediaWire.read(it))
            assertThrows(EOFException::class.java) { BluetoothMediaWire.read(it) }
        }
        val split = object : java.io.ByteArrayInputStream(output.toByteArray()) {
            override fun read(bytes: ByteArray, offset: Int, length: Int) =
                super.read(bytes, offset, minOf(length, 1))
        }
        assertArrayEquals(packet, BluetoothMediaWire.read(DataInputStream(split)))
    }

    @Test fun invalidLengthIsRejectedAndGattPayloadFollowsApiCap() {
        assertThrows(IllegalArgumentException::class.java) {
            BluetoothMediaWire.read(DataInputStream(byteArrayOf(2, 1).inputStream()))
        }
        assertThrows(IllegalArgumentException::class.java) { BluetoothMediaWire.frame(ByteArray(0)) }
        assertEquals(20, BluetoothMediaWire.gattPayload(23))
        assertEquals(182, BluetoothMediaWire.gattPayload(185))
        assertEquals(512, BluetoothMediaWire.gattPayload(517))
    }

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
}
