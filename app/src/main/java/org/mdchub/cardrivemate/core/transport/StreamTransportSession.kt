package org.mdchub.cardrivemate.core.transport

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.Closeable
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.OutputStreamWriter
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Unified newline-delimited JSON transport session used identically by both Wi-Fi TCP
 * and Bluetooth RFCOMM SPP sockets.
 */
class StreamTransportSession(
    val transportType: TransportType,
    val peerEndpoint: String,
    private val inputStream: InputStream,
    private val outputStream: OutputStream,
    private val closeable: Closeable,
    private val scope: CoroutineScope,
    private val onPacket: suspend (BridgePacket) -> Unit,
    private val onDisconnected: suspend (StreamTransportSession, Throwable?) -> Unit
) {
    private val closed = AtomicBoolean(false)
    private val outboundQueue = Channel<String>(
        capacity = 128,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    private var readerJob: Job? = null
    private var writerJob: Job? = null

    fun start() {
        writerJob = scope.launch(Dispatchers.IO) {
            val writer = BufferedWriter(OutputStreamWriter(outputStream, Charsets.UTF_8))
            try {
                for (line in outboundQueue) {
                    if (!isActive || closed.get()) break
                    writer.write(line)
                    writer.write('\n'.code)
                    writer.flush()
                }
            } catch (t: Throwable) {
                closeInternal(t)
            }
        }

        readerJob = scope.launch(Dispatchers.IO) {
            val reader = BufferedReader(InputStreamReader(inputStream, Charsets.UTF_8))
            try {
                while (isActive && !closed.get()) {
                    val line = reader.readLine() ?: break
                    val packet = PacketCodec.decodeLine(line)
                    if (packet != null) {
                        onPacket(packet)
                    }
                }
                closeInternal(null)
            } catch (t: Throwable) {
                closeInternal(t)
            }
        }
    }

    fun send(packet: BridgePacket): Boolean {
        if (closed.get()) return false
        val line = PacketCodec.encodeLine(packet)
        return outboundQueue.trySend(line).isSuccess
    }

    suspend fun close() {
        withContext(Dispatchers.IO) {
            closeInternal(null)
        }
    }

    private suspend fun closeInternal(cause: Throwable?) {
        if (!closed.compareAndSet(false, true)) return
        outboundQueue.close()
        runCatching { closeable.close() }
        readerJob?.cancel()
        writerJob?.cancel()
        onDisconnected(this, cause)
    }
}
