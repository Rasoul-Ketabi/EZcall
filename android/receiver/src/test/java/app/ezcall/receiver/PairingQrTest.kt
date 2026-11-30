package app.ezcall.receiver

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.ByteBuffer
import java.util.Base64

class PairingQrTest {
    @Test fun readsPairingCodeFromRotatedFrameWithPaddedRows() {
        val key = ByteArray(32) { it.toByte() }
        val code = "xcall:v1:" + Base64.getUrlEncoder().withoutPadding().encodeToString(key)
        assertArrayEquals(key, scanFrame(code))
    }

    @Test fun ignoresOtherQrCodesAndTruncatedFrames() {
        assertNull(scanFrame("https://example.com/"))
        assertNull(decodeCameraQr(ByteBuffer.allocate(3), 2, 2, 4))
    }

    private fun scanFrame(text: String): ByteArray? {
        val side = 240
        val stride = 256
        val qr = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, side, side)
        val frame = ByteBuffer.allocate((side - 1) * stride + side)
        for (y in 0 until side) {
            for (x in 0 until side) {
                frame.put(y * stride + x, if (qr[y, side - 1 - x]) 0 else 255.toByte())
            }
        }
        return decodeCameraQr(frame, side, side, stride)
    }
}
