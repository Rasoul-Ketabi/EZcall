package app.ezcall.receiver

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.UUID

class ReceiverVaultTest {
    @Test fun pendingStatusAndLiveCallsSurviveReopeningAndAreClearedOnUnpair() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val suffix = UUID.randomUUID().toString()
        val directory = target.noBackupFilesDir.resolve(suffix).apply { mkdir() }
        val context = object : ContextWrapper(target) {
            override fun getNoBackupFilesDir(): File = directory
            override fun getSharedPreferences(name: String, mode: Int) = super.getSharedPreferences("$name-$suffix", mode)
        }
        val vault = ReceiverVault(context)
        try {
            val request = UUID.randomUUID().toString()
            val data = ReceiverData(messages = listOf(ReceivedSms("sms", "123", "fixture", 42, "in")))
            vault.save(data)
            vault.savePendingSms(request)
            val reopened = ReceiverVault(context)
            assertEquals(request, reopened.pendingSms())
            assertEquals(data, reopened.load())
            val base = directory.resolve("relay.json")
            val before = base.readText()
            val live = data.copy(calls = listOf(ReceivedCall("live", "123", 44, "ended", false)))
            reopened.saveLiveCalls(live)
            assertEquals(before, base.readText())
            assertEquals(live, ReceiverVault(context).load())
            val journal = directory.resolve("relay-live-calls.json")
            val stale = journal.readBytes()
            reopened.save(data)
            journal.writeBytes(stale)
            assertEquals(data, ReceiverVault(context).load())
            val page = data.copy(messages = data.messages + ReceivedSms("new", "123", "next", 46, "in"))
            val prepared = reopened.beginSyncSave()
            val previous = base.readText()
            reopened.prepareSyncSave(page, prepared)
            assertEquals(previous, base.readText())
            reopened.commitSyncSave(prepared)
            assertEquals(page, ReceiverVault(context).load())
            val cancelled = reopened.beginSyncSave()
            reopened.prepareSyncSave(data, cancelled)
            reopened.clear()
            assertTrue(runCatching { reopened.commitSyncSave(cancelled) }.isFailure)
            assertNull(ReceiverVault(context).pendingSms())
            assertEquals(ReceiverData(), ReceiverVault(context).load())
        } finally {
            vault.clear()
            directory.delete()
            target.deleteSharedPreferences("receiver-requests-$suffix")
        }
    }
}
