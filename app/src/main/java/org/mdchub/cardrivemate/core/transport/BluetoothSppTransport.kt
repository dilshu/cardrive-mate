package org.mdchub.cardrivemate.core.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothServerSocket
import android.bluetooth.BluetoothSocket
import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.mdchub.cardrivemate.feature.onboarding.PermissionChecker

data class PairedBluetoothDevice(
    val name: String,
    val address: String
)

object BluetoothSppTransport {

    fun isBluetoothReady(context: Context): Boolean {
        val adapter = getAdapter(context) ?: return false
        return adapter.isEnabled && PermissionChecker.hasBluetoothConnect(context)
    }

    @SuppressLint("MissingPermission")
    fun listBondedDevices(context: Context): List<PairedBluetoothDevice> {
        if (!PermissionChecker.hasBluetoothConnect(context)) return emptyList()
        val adapter = getAdapter(context) ?: return emptyList()
        return runCatching {
            adapter.bondedDevices.orEmpty()
                .map { device ->
                    PairedBluetoothDevice(
                        name = device.name?.takeIf { it.isNotBlank() } ?: device.address,
                        address = device.address
                    )
                }
                .sortedBy { it.name.lowercase() }
        }.getOrDefault(emptyList())
    }

    @SuppressLint("MissingPermission")
    fun startServer(
        context: Context,
        scope: CoroutineScope,
        onClientConnected: suspend (StreamTransportSession) -> Unit,
        onPacket: suspend (BridgePacket) -> Unit,
        onDisconnected: suspend (StreamTransportSession, Throwable?) -> Unit
    ): Job = scope.launch(Dispatchers.IO) {
        if (!PermissionChecker.hasBluetoothConnect(context)) return@launch
        val adapter = getAdapter(context) ?: return@launch
        if (!adapter.isEnabled) return@launch

        var serverSocket: BluetoothServerSocket? = null
        val job = coroutineContext[Job]
        val completionHandle = job?.invokeOnCompletion {
            runCatching { serverSocket?.close() }
        }
        try {
            serverSocket = adapter.listenUsingRfcommWithServiceRecord(
                BridgeConstants.BT_SERVICE_NAME,
                BridgeConstants.BT_SERVICE_UUID
            )
            while (isActive) {
                val clientSocket = serverSocket.accept() ?: break
                val endpoint = clientSocket.remoteDevice?.address ?: "bt-peer"
                val session = StreamTransportSession(
                    transportType = TransportType.BLUETOOTH_SPP,
                    peerEndpoint = endpoint,
                    inputStream = clientSocket.inputStream,
                    outputStream = clientSocket.outputStream,
                    closeable = clientSocket,
                    scope = scope,
                    onPacket = onPacket,
                    onDisconnected = onDisconnected
                )
                onClientConnected(session)
            }
        } catch (_: Throwable) {
            // Socket closed or adapter turned off
        } finally {
            completionHandle?.dispose()
            runCatching { serverSocket?.close() }
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun connectClient(
        context: Context,
        deviceAddress: String,
        scope: CoroutineScope,
        onPacket: suspend (BridgePacket) -> Unit,
        onDisconnected: suspend (StreamTransportSession, Throwable?) -> Unit
    ): StreamTransportSession? = withContext(Dispatchers.IO) {
        if (deviceAddress.isBlank()) return@withContext null
        if (!PermissionChecker.hasBluetoothConnect(context)) return@withContext null
        val adapter = getAdapter(context) ?: return@withContext null
        if (!adapter.isEnabled) return@withContext null

        var socket: BluetoothSocket? = null
        try {
            if (PermissionChecker.hasBluetoothScan(context)) {
                runCatching { adapter.cancelDiscovery() }
            }
            val device = adapter.getRemoteDevice(deviceAddress)
            socket = device.createRfcommSocketToServiceRecord(BridgeConstants.BT_SERVICE_UUID)
            socket.connect()
            StreamTransportSession(
                transportType = TransportType.BLUETOOTH_SPP,
                peerEndpoint = deviceAddress,
                inputStream = socket.inputStream,
                outputStream = socket.outputStream,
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

    private fun getAdapter(context: Context): BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter
}
