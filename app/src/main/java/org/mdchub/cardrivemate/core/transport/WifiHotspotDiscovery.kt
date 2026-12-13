package org.mdchub.cardrivemate.core.transport

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.util.Collections

object WifiHotspotDiscovery {

    fun isWifiConnected(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
    }

    /**
     * When ZmBIZI Z2 joins Honor X7's Wi-Fi Hotspot, Honor X7 is the default route gateway.
     */
    fun findWifiGatewayIp(context: Context): String? {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return null
        val network = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(network) ?: return null
        if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return null

        val linkProps = cm.getLinkProperties(network) ?: return null
        for (route in linkProps.routes) {
            if (route.isDefaultRoute) {
                val gateway = route.gateway as? Inet4Address
                val addr = gateway?.hostAddress
                if (!addr.isNullOrBlank() && addr != "0.0.0.0") {
                    return addr
                }
            }
        }
        return null
    }

    fun getLocalIpv4Addresses(): List<String> = runCatching {
        val result = mutableListOf<String>()
        for (iface in Collections.list(NetworkInterface.getNetworkInterfaces())) {
            if (!iface.isUp || iface.isLoopback) continue
            for (addr in Collections.list(iface.inetAddresses)) {
                if (addr is Inet4Address && !addr.isLoopbackAddress) {
                    addr.hostAddress?.let { result.add(it) }
                }
            }
        }
        result
    }.getOrDefault(emptyList())

    suspend fun discoverHostViaUdp(
        context: Context,
        timeoutMs: Int = 1500
    ): String? = withContext(Dispatchers.IO) {
        val wifiManager = context.applicationContext.getSystemService(WifiManager::class.java)
        val multicastLock = wifiManager?.createMulticastLock("cardrive_udp_disc")?.apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = timeoutMs
            }
            val payload = BridgeConstants.DISCOVERY_REQUEST.toByteArray(Charsets.UTF_8)
            val targets = collectBroadcastAddresses()
            for (target in targets) {
                runCatching {
                    socket.send(
                        DatagramPacket(
                            payload,
                            payload.size,
                            target,
                            BridgeConstants.UDP_DISCOVERY_PORT
                        )
                    )
                }
            }

            val buffer = ByteArray(256)
            val reply = DatagramPacket(buffer, buffer.size)
            socket.receive(reply)
            val text = String(reply.data, 0, reply.length, Charsets.UTF_8)
            if (text.startsWith(BridgeConstants.DISCOVERY_REPLY_PREFIX)) {
                reply.address?.hostAddress
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { socket?.close() }
            runCatching {
                if (multicastLock?.isHeld == true) multicastLock.release()
            }
        }
    }

    fun startDiscoveryResponder(
        scope: CoroutineScope,
        deviceNameProvider: () -> String
    ): Job = scope.launch(Dispatchers.IO) {
        var socket: DatagramSocket? = null
        try {
            socket = DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(BridgeConstants.UDP_DISCOVERY_PORT))
                soTimeout = 1500
            }
            val buffer = ByteArray(256)
            while (isActive) {
                try {
                    val packet = DatagramPacket(buffer, buffer.size)
                    socket.receive(packet)
                    val msg = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
                    if (msg == BridgeConstants.DISCOVERY_REQUEST) {
                        val replyBytes = (
                            BridgeConstants.DISCOVERY_REPLY_PREFIX +
                                "${BridgeConstants.TCP_PORT}|${deviceNameProvider()}"
                            ).toByteArray(Charsets.UTF_8)
                        socket.send(
                            DatagramPacket(
                                replyBytes,
                                replyBytes.size,
                                packet.address,
                                packet.port
                            )
                        )
                    }
                } catch (_: java.net.SocketTimeoutException) {
                    // Continue polling while scope is active
                }
            }
        } catch (_: Throwable) {
            // Responder stopped
        } finally {
            runCatching { socket?.close() }
        }
    }

    private fun collectBroadcastAddresses(): List<InetAddress> {
        val addresses = linkedSetOf<InetAddress>()
        runCatching {
            for (iface in Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!iface.isUp || iface.isLoopback) continue
                for (ifAddr in iface.interfaceAddresses) {
                    val broadcast = ifAddr.broadcast
                    if (broadcast is Inet4Address) {
                        addresses.add(broadcast)
                    }
                }
            }
        }
        runCatching { addresses.add(InetAddress.getByName("255.255.255.255")) }
        return addresses.toList()
    }
}
