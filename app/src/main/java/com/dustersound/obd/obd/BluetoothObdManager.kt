package com.dustersound.obd.obd

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothSocket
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
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

class BluetoothObdManager(
    private val bluetoothAdapter: BluetoothAdapter?
) {
    companion object {
        private val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null
    private var socket: BluetoothSocket? = null
    private var inputStream: InputStream? = null
    private var outputStream: OutputStream? = null

    private val _connectionState = MutableStateFlow<ObdConnectionState>(ObdConnectionState.Disconnected)
    val connectionState: StateFlow<ObdConnectionState> = _connectionState.asStateFlow()

    private val _telemetry = MutableStateFlow(ObdTelemetry())
    val telemetry: StateFlow<ObdTelemetry> = _telemetry.asStateFlow()

    @Volatile
    var readEngineLoad: Boolean = true

    @SuppressLint("MissingPermission")
    fun getPairedDevices(): List<PairedBtDevice> {
        val adapter = bluetoothAdapter ?: return emptyList()
        if (!adapter.isEnabled) return emptyList()
        return try {
            adapter.bondedDevices
                .map { PairedBtDevice(name = it.name ?: it.address, address = it.address) }
                .sortedByDescending {
                    it.name.contains("OBD", ignoreCase = true) ||
                        it.name.contains("ELM", ignoreCase = true) ||
                        it.name.contains("VLINK", ignoreCase = true) ||
                        it.name.contains("V-LINK", ignoreCase = true)
                }
        } catch (_: Exception) {
            emptyList()
        }
    }

    @SuppressLint("MissingPermission")
    fun connect(address: String, deviceName: String) {
        disconnect()
        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            _connectionState.value = ObdConnectionState.Error("Увімкніть Bluetooth")
            return
        }

        pollingJob = scope.launch {
            _connectionState.value = ObdConnectionState.Connecting(deviceName)
            try {
                val device = adapter.getRemoteDevice(address)
                try {
                    adapter.cancelDiscovery()
                } catch (_: Exception) {
                }

                val btSocket = openSocketWithFallback(device)
                socket = btSocket
                inputStream = btSocket.inputStream
                outputStream = btSocket.outputStream

                _connectionState.value = ObdConnectionState.Initializing(deviceName)
                initializeElm327()

                _connectionState.value = ObdConnectionState.Connected(deviceName)
                runFastPollingLoop()
            } catch (e: Exception) {
                if (isActive) {
                    _connectionState.value = ObdConnectionState.Error(
                        e.message ?: "Помилка з'єднання з OBD2"
                    )
                }
                closeSocketQuietly()
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun openSocketWithFallback(device: android.bluetooth.BluetoothDevice): BluetoothSocket {
        return try {
            val secure = device.createRfcommSocketToServiceRecord(SPP_UUID)
            secure.connect()
            secure
        } catch (_: IOException) {
            val insecure = device.createInsecureRfcommSocketToServiceRecord(SPP_UUID)
            insecure.connect()
            insecure
        }
    }

    private suspend fun initializeElm327() {
        // Reset ELM327 v1.5 and optimize for maximum polling rate
        sendCommand("ATZ", timeoutMs = 2500)
        delay(250)
        sendCommand("ATE0") // Echo OFF
        sendCommand("ATL0") // Linefeeds OFF
        sendCommand("ATS0") // Spaces OFF (less bytes over BT)
        sendCommand("ATH0") // Headers OFF
        sendCommand("ATAT2") // Aggressive adaptive timing
        sendCommand("ATSP0") // Auto protocol (ISO 15765-4 CAN on Duster 2017)
        // Warm up bus with one RPM query so protocol locks before loop
        sendCommand("010C", timeoutMs = 3000)
    }

    private suspend fun runFastPollingLoop() {
        var useSingleFrameHint = true
        var singleFrameFailures = 0
        var cycleCount = 0
        var lastVoltageTimeMs = 0L
        var lastHzWindowStart = System.currentTimeMillis()
        var samplesInWindow = 0
        var currentHz = 0f

        var lastRpm = 0
        var lastLoad = 20
        var lastVoltage: Float? = null

        while (pollingJob?.isActive == true && socket?.isConnected == true) {
            val rpmCmd = if (useSingleFrameHint) "010C1" else "010C"
            val rpmResp = sendCommand(rpmCmd, timeoutMs = 1000)
            val parsedRpm = parseRpm(rpmResp)

            if (parsedRpm >= 0) {
                lastRpm = parsedRpm
                singleFrameFailures = 0
                samplesInWindow++
            } else if (useSingleFrameHint) {
                singleFrameFailures++
                if (singleFrameFailures >= 4) {
                    // Fallback for ELM clones that reject trailing frame count '1'
                    useSingleFrameHint = false
                }
            }

            cycleCount++
            if (readEngineLoad && cycleCount % 4 == 0) {
                val loadCmd = if (useSingleFrameHint) "01041" else "0104"
                val loadResp = sendCommand(loadCmd, timeoutMs = 800)
                val parsedLoad = parseEngineLoad(loadResp)
                if (parsedLoad in 0..100) {
                    lastLoad = parsedLoad
                }
            }

            val now = System.currentTimeMillis()
            if (now - lastVoltageTimeMs >= 8000L) {
                lastVoltageTimeMs = now
                val voltResp = sendCommand("ATRV", timeoutMs = 800)
                parseVoltage(voltResp)?.let { lastVoltage = it }
            }

            if (now - lastHzWindowStart >= 1000L) {
                val elapsedSec = (now - lastHzWindowStart) / 1000f
                currentHz = if (elapsedSec > 0f) samplesInWindow / elapsedSec else 0f
                samplesInWindow = 0
                lastHzWindowStart = now
            }

            _telemetry.value = ObdTelemetry(
                rpm = lastRpm,
                engineLoadPct = lastLoad,
                voltage = lastVoltage,
                pollingHz = currentHz,
                isSimulated = false
            )
        }
    }

    @Throws(IOException::class)
    private fun sendCommand(command: String, timeoutMs: Long = 1200): String {
        val out = outputStream ?: throw IOException("OBD вихідний потік закритий")
        val input = inputStream ?: throw IOException("OBD вхідний потік закритий")

        // Drain any stale bytes before sending
        while (input.available() > 0) {
            input.read()
        }

        out.write((command + "\r").toByteArray(Charsets.US_ASCII))
        out.flush()

        val sb = StringBuilder(64)
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val available = input.available()
            if (available > 0) {
                val byteRead = input.read()
                if (byteRead == -1) throw IOException("З'єднання з OBD розірвано")
                val ch = byteRead.toChar()
                if (ch == '>') {
                    break
                }
                sb.append(ch)
            } else {
                try {
                    Thread.sleep(2)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }
        return sb.toString()
    }

    private fun parseRpm(response: String): Int {
        val clean = response.uppercase().replace(Regex("[^0-9A-F]"), "")
        val idx = clean.indexOf("410C")
        if (idx != -1 && clean.length >= idx + 8) {
            return try {
                val raw = clean.substring(idx + 4, idx + 8).toInt(16)
                raw / 4
            } catch (_: Exception) {
                -1
            }
        }
        return -1
    }

    private fun parseEngineLoad(response: String): Int {
        val clean = response.uppercase().replace(Regex("[^0-9A-F]"), "")
        val idx = clean.indexOf("4104")
        if (idx != -1 && clean.length >= idx + 6) {
            return try {
                val raw = clean.substring(idx + 4, idx + 6).toInt(16)
                (raw * 100) / 255
            } catch (_: Exception) {
                -1
            }
        }
        return -1
    }

    private fun parseVoltage(response: String): Float? {
        val match = Regex("(\\d+\\.\\d+)").find(response) ?: return null
        return match.groupValues[1].toFloatOrNull()
    }

    fun disconnect() {
        pollingJob?.cancel()
        pollingJob = null
        closeSocketQuietly()
        _connectionState.value = ObdConnectionState.Disconnected
        _telemetry.value = ObdTelemetry()
    }

    private fun closeSocketQuietly() {
        try {
            inputStream?.close()
        } catch (_: Exception) {
        }
        try {
            outputStream?.close()
        } catch (_: Exception) {
        }
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        inputStream = null
        outputStream = null
        socket = null
    }
}
