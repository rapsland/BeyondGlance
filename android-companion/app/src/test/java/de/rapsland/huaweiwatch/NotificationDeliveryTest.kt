package de.rapsland.huaweiwatch

import de.rapsland.huaweiwatch.service.chatTitle
import de.rapsland.huaweiwatch.ble.PacketWriter
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class NotificationDeliveryTest {
    @Test fun bidiNumberUsesMessageName() {
        assertEquals("Anna", chatTitle("\u200e+49\u00a0170\u202f1234567\u200f", "Anna", false) { error("unexpected lookup") })
    }

    @Test fun numericSenderUsesContacts() {
        assertEquals("Mia", chatTitle("\u2066+49 170 1234567\u2069", "+491701234567", false) {
            assertEquals("+49 170 1234567", it)
            "Mia"
        })
    }

    @Test fun preservesGroupAndUnknownNumber() {
        assertEquals("Familie", chatTitle("Familie", "Luis", true) { null })
        assertEquals("+49123456", chatTitle("+49123456", null, false) { null })
    }

    @Test fun packetsStayTogetherWithoutWaitingForPreviousReply() = runBlocking {
        val frames = mutableListOf<Int>()
        val writer = PacketWriter { frames.add(it.first().toInt()); yield() }
        val reply = CompletableDeferred<Unit>()
        val sync = launch {
            writer.send { listOf(byteArrayOf(1), byteArrayOf(2)) }
            reply.await()
        }
        yield()
        withTimeout(1000) { writer.send { listOf(byteArrayOf(3), byteArrayOf(4)) } }
        assertEquals(listOf(1,2,3,4), frames)
        assertTrue(sync.isActive)
        reply.complete(Unit)
        sync.join()
    }
}
