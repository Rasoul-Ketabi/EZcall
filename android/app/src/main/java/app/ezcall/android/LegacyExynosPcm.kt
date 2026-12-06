package app.ezcall.android

import android.os.Process
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.read
import kotlin.concurrent.write

/**
 * Root-only j7velte AP PCM backend, adapted from the MIT Tether/GSM Gateway implementation.
 * No modem PCM takeover. No persistent system modifications. Native mixer changes are conditional and reversible.
 * Loading the library is not proof that the phone's in-call mixer topology is compatible.
 */
internal object LegacyExynosPcm {
    private external fun nativeStart(rate: Int): String?
    private external fun nativeRead(out: ShortArray): Int
    private external fun nativeWrite(input: ShortArray, count: Int): Int
    private external fun nativeRouteIntact(): Boolean
    private external fun nativeClose()

    private val lock = ReentrantReadWriteLock(true)
    private const val NATIVE_FRAME_SAMPLES = 480 // Preserve the previously tested 10 ms native cadence.
    private var generation = 0
    private var nextRxRouteCheck = 0L
    private var active = 0

    private val loaded: Boolean by lazy {
        if (!supportsLegacyExynosAudio() || Process.myUid() != 0) false
        else runCatching {
            val apk = File(System.getProperty("java.class.path", "")).canonicalFile
            require(apk.path.startsWith("/data/app/") && apk.name == "base.apk")
            val arch = if (Process.is64Bit()) "arm64" else "arm"
            val abi = if (Process.is64Bit()) "arm64-v8a" else "armeabi-v7a"
            val lib = File(apk.parentFile, "lib/$arch/libezcall_exynos.so").canonicalFile
            if (lib.isFile && lib.path.startsWith(apk.parent + "/lib/$arch/")) System.load(lib.path)
            else System.load(apk.path + "!/lib/$abi/libezcall_exynos.so")
            Runtime.getRuntime().addShutdownHook(Thread {
                lock.write {
                    if (active != 0) {
                        active = 0
                        nativeClose()
                    }
                }
            })
            true
        }.getOrDefault(false)
    }

    fun available() = loaded

    fun start(): Int = lock.write {
        check(available()) { "Requires j7velte Android 11/12, native library, UID 0" }
        check(active == 0) { "Legacy route already open" }
        nativeStart(AudioBridge.SAMPLE_RATE)?.let { throw IOException(it) }
        generation = if (generation == Int.MAX_VALUE) 1 else generation + 1
        active = generation
        nextRxRouteCheck = 0L
        active
    }

    fun read(epoch: Int): ByteArray? = lock.read readFrame@ {
        if (epoch == 0 || active != epoch) return@readFrame null
        // Match the known-good worker's 250 ms downlink verification cadence.
        val now = android.os.SystemClock.elapsedRealtime()
        if (now >= nextRxRouteCheck) {
            check(nativeRouteIntact()) { "Native mixer changed" }
            nextRxRouteCheck = now + 250
        }
        val frame = ShortArray(AudioBridge.FRAME_SAMPLES)
        val chunk = ShortArray(NATIVE_FRAME_SAMPLES)
        for (offset in frame.indices step NATIVE_FRAME_SAMPLES) {
            val count = nativeRead(chunk)
            if (count != chunk.size) throw IOException("Native capture failed: $count")
            chunk.copyInto(frame, offset)
        }
        encode(frame)
    }

    fun write(epoch: Int, frame: ByteArray): Boolean = lock.read {
        if (epoch == 0 || active != epoch) return@read false
        require(frame.size == AudioBridge.FRAME_BYTES)
        val samples = decode(frame)
        for (offset in samples.indices step NATIVE_FRAME_SAMPLES) {
            check(nativeRouteIntact()) { "Native mixer changed" }
            val chunk = samples.copyOfRange(offset, offset + NATIVE_FRAME_SAMPLES)
            val count = nativeWrite(chunk, chunk.size)
            if (count != chunk.size) throw IOException("Native injection failed: $count")
        }
        true
    }

    fun close(epoch: Int) = lock.write {
        if (epoch != 0 && active == epoch) {
            active = 0
            nativeClose()
        }
    }

    internal fun encode(samples: ShortArray): ByteArray =
        ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
            asShortBuffer().put(samples)
        }.array()

    internal fun decode(bytes: ByteArray): ShortArray {
        require(bytes.size % 2 == 0)
        return ShortArray(bytes.size / 2).also {
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it)
        }
    }
}
