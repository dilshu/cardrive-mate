package org.mdchub.cardrivemate.core.transport

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException

object WifiTcpTransport {

    fun startServer(
        scope: CoroutineScope,
        onClientConnected: suspend (StreamTransportSession) -> Unit,
        onPacket: suspend (BridgePacket) -> Unit,
        onDisconnected: suspend (StreamTransportSession, Throwable?) -> Unit
    ): Job = scope.launch(Dispatchers.IO) {
        var serverSocket: ServerSocket? = null
        try {
            serverSocket = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(BridgeConstants.TCP_PORT))
                soTimeout = 1500
            }
            while (isActive) {
                try {
                    val client = serverSocket.accept()
                    client.tcpNoDelay = true
                    client.keepAlive = true
                    val remoteHost = client.inetAddress?.hostAddress ?: "wifi-peer"
                    val session = StreamTransportSession(
                        transportType = TransportType.WIFI_HOTSPOT,
                        peerEndpoint = remoteHost,
                        inputStream = client.getInputStream(),
                        outputStream = client.getOutputStream(),
                        closeable = client,
                        scope = scope,
                        onPacket = onPacket,
                        onDisconnected = onDisconnected
                    )
                    onClientConnected(session)
                } catch (_: SocketTimeoutException) {
                    // Check isActive periodically
                }
            }
        } catch (_: Throwable) {
            // Server stopped
        } finally {
            runCatching { serverSocket?.close() }
        }
    }

    suspend fun connectClient(
        hostIp: String,
        scope: CoroutineScope,
        onPacket: suspend (BridgePacket) -> Unit,
        onDisconnected: suspend (StreamTransportSession, Throwable?) -> Unit,
        connectTimeoutMs: Int = 2500
    ): StreamTransportSession? = withContext(Dispatchers.IO) {
        var socket: Socket? = null
        try {
            socket = Socket().apply {
                tcpNoDelay = true
                keepAlive = true
                connect(InetSocketAddress(hostIp, BridgeConstants.TCP_PORT), connectTimeoutMs)
            }
            StreamTransportSession(
                transportType = TransportType.WIFI_HOTSPOT,
                peerEndpoint = hostIp,
                inputStream = socket.getInputStream(),
                outputStream = socket.getOutputStream(),
                closeable = socket,
                scope = scope,
                onPacket = onPacket,
                onDisconnected = onDisconnected
            )
        } catch (_: Throwable) {
            runCatching { socket?.close() }
            null
        }
    }
}
