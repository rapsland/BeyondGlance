package de.rapsland.huaweiwatch.ble

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class PacketWriter(private val write: suspend (ByteArray) -> Unit) {
    private val mutex = Mutex()

    suspend fun send(encode: () -> List<ByteArray>) = mutex.withLock {
        for (frame in encode()) write(frame)
    }
}
