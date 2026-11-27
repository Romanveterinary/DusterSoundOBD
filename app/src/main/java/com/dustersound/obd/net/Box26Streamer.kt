package com.dustersound.obd.net

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException

sealed class Box26State {
    data object Off : Box26State()
    data object Searching : Box26State()
    data class Connected(val ip: String) : Box26State()
}

/**
 * Lightweight Wi-Fi UDP telemetry bridge from Poco 8 Pro -> BOX26 (ESP32-S3, 240x240).
 *
 * Protocol:
 * - BOX26 broadcasts "BOX26_HELLO" on UDP port 4211 when its Speed tab is opened.
 * - Phone captures BOX26 IP automatically (zero manual IP config) and streams ~40-byte JSON
 *   packets at 10 Hz to UDP port 4210:
 *     {"spd":74,"load":48,"temp":88,"ovr":0}
 */
class Box26Streamer {
    companion object {
        const val DATA_PORT = 4210
        const val DISCOVERY_PORT = 4211
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var listenJob: Job? = null
    private var sendJob: Job? = null
    private var listenSocket: DatagramSocket? = null
    private var sendSocket: DatagramSocket? = null

    @Volatile
    private var targetAddress: InetAddress? = null

    @Volatile
    private var lastHelloMs: Long = 0L

    private val _state = MutableStateFlow<Box26State>(Box26State.Off)
    val state: StateFlow<Box26State> = _state.asStateFlow()

    val isActive: Boolean
        get() = _state.value !is Box26State.Off

    fun start(payloadProvider: () -> String) {
        if (isActive) return
        targetAddress = null
        lastHelloMs = 0L
        _state.value = Box26State.Searching

        // 1. Listen for "BOX26_HELLO" beacon on UDP 4211
        listenJob = scope.launch {
            try {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    soTimeout = 1000
                    bind(java.net.InetSocketAddress(DISCOVERY_PORT))
                }
                listenSocket = sock
                val buf = ByteArray(128)
                val packet = DatagramPacket(buf, buf.size)

                while (isActive) {
                    try {
                        sock.receive(packet)
                        val msg = String(packet.data, 0, packet.length, Charsets.UTF_8).trim()
                        if (msg.startsWith("BOX26")) {
                            targetAddress = packet.address
                            lastHelloMs = System.currentTimeMillis()
                            val ip = packet.address.hostAddress ?: "BOX26"
                            _state.value = Box26State.Connected(ip)
                        }
                    } catch (_: SocketTimeoutException) {
                        // Check if BOX26 beacon timed out (> 12 seconds without heartbeat)
                        if (targetAddress != null && System.currentTimeMillis() - lastHelloMs > 12000L) {
                            targetAddress = null
                            _state.value = Box26State.Searching
                        }
                    }
                }
            } catch (_: Exception) {
                // Socket closed on stop()
            }
        }

        // 2. Stream compact JSON at 10 Hz to UDP 4210
        sendJob = scope.launch {
            try {
                val sock = DatagramSocket().apply {
                    broadcast = true
                }
                sendSocket = sock

                while (isActive) {
                    val jsonBytes = payloadProvider().toByteArray(Charsets.UTF_8)
                    val directTarget = targetAddress
                    if (directTarget != null) {
                        try {
                            sock.send(DatagramPacket(jsonBytes, jsonBytes.size, directTarget, DATA_PORT))
                        } catch (_: Exception) {
                        }
                    } else {
                        // Also broadcast on local hotspot/LAN subnets while searching
                        for (bcast in getLocalBroadcastAddresses()) {
                            try {
                                sock.send(DatagramPacket(jsonBytes, jsonBytes.size, bcast, DATA_PORT))
                            } catch (_: Exception) {
                            }
                        }
                    }
                    delay(100L) // 10 Hz
                }
            } catch (_: Exception) {
                // Socket closed on stop()
            }
        }
    }

    fun stop() {
        listenJob?.cancel()
        sendJob?.cancel()
        listenJob = null
        sendJob = null
        try {
            listenSocket?.close()
        } catch (_: Exception) {
        }
        try {
            sendSocket?.close()
        } catch (_: Exception) {
        }
        listenSocket = null
        sendSocket = null
        targetAddress = null
        _state.value = Box26State.Off
    }

    private fun getLocalBroadcastAddresses(): List<InetAddress> {
        val list = mutableListOf<InetAddress>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return list
            while (interfaces.hasMoreElements()) {
                val nif = interfaces.nextElement()
                if (!nif.isUp || nif.isLoopback) continue
                for (addr in nif.interfaceAddresses) {
                    val b = addr.broadcast
                    if (b != null) list.add(b)
                }
            }
        } catch (_: Exception) {
        }
        return list
    }
}
