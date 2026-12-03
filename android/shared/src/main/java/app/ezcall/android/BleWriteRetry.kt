package app.ezcall.android

import android.bluetooth.BluetoothStatusCodes

internal fun bleWriteRetryDelay(status: Int, legacy: Boolean, attempts: Int): Long? {
    val rejected = status == BluetoothStatusCodes.ERROR_GATT_WRITE_REQUEST_BUSY ||
        (legacy && status == BluetoothStatusCodes.ERROR_UNKNOWN)
    if (!rejected || attempts !in 0..7) return null
    return (40L shl attempts).coerceAtMost(320L)
}
