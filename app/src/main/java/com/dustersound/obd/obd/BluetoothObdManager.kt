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
import kotlin.math.abs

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

    @Volatile
    private var manualDisconnect = false

    private val _connectionState = MutableStateFlow<ObdConnectionState>(ObdConnectionState.Disconnected)
    val connectionState: StateFlow<ObdConnectionState> = _connectionState.asStateFlow()

    private val _telemetry = MutableStateFlow(ObdTelemetry())
    val telemetry: StateFlow<ObdTelemetry> = _telemetry.asStateFlow()

    @Volatile
    var readEngineLoad: Boolean = true

    @Volatile
    var turboRpmOnly: Boolean = false

    @Volatile
    var speedPriorityMode: Boolean = false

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
        manualDisconnect = false

        val adapter = bluetoothAdapter
        if (adapter == null || !adapter.isEnabled) {
            _connectionState.value = ObdConnectionState.Error("Увімкніть Bluetooth")
            return
        }

        pollingJob = scope.launch {
            while (isActive && !manualDisconnect) {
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
                    closeSocketQuietly()
                    if (!isActive || manualDisconnect) break
                    _connectionState.value = ObdConnectionState.Error("Перепідключення OBD...")
                    delay(3000)
                }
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
        sendCommand("ATZ", timeoutMs = 2200)
        delay(200)
        sendCommand("ATE0")   // Echo off
        sendCommand("ATL0")   // Linefeeds off
        sendCommand("ATS0")   // Spaces off
        sendCommand("ATH0")   // Headers off
        sendCommand("ATAT2")  // Aggressive adaptive timing
        sendCommand("ATST10") // Short 64ms timeout instead of 200ms
        sendCommand("ATSP0")  // Auto protocol
        sendCommand("010C", timeoutMs = 2500)
    }

    private suspend fun runFastPollingLoop() {
        var useSingleFrameHint = true
        var singleFrameFailures = 0
        var cycleCount = 0
        var lastVoltageTimeMs = 0L
        var lastCoolantTimeMs = 0L
        var lastHzWindowStart = System.currentTimeMillis()
        var samplesInWindow = 0
        var currentHz = 0f

        var lastRpm = 0
        var pendingSpikeRpm = -1
        var lastSpeed = 0
        var lastLoad = 20
        var lastCoolant: Int? = null
        var lastVoltage: Float? = null

        while (pollingJob?.isActive == true && socket?.isConnected == true && !manualDisconnect) {
            val suffix = if (useSingleFrameHint) "1" else ""

            // Primary: RPM (010C)
            val rpmResp = sendCommand("010C$suffix", timeoutMs = 800)
            val parsedRpm = parseRpm(rpmResp)

            if (parsedRpm in 0..8500) {
                // Glitch/spike filter: ignore single-frame impossible jumps (>2800 RPM) unless confirmed twice
                if (lastRpm > 300 && abs(parsedRpm - lastRpm) > 2800) {
                    if (pendingSpikeRpm >= 0 && abs(parsedRpm - pendingSpikeRpm) < 1200) {
                        lastRpm = parsedRpm
                        pendingSpikeRpm = -1
                    } else {
                        pendingSpikeRpm = parsedRpm
                    }
                } else {
                    lastRpm = parsedRpm
                    pendingSpikeRpm = -1
                }
                singleFrameFailures = 0
                samplesInWindow++
            } else if (useSingleFrameHint) {
                singleFrameFailures++
                if (singleFrameFailures >= 4) {
                    useSingleFrameHint = false
                }
            }

            cycleCount++

            val skipExtrasForTurbo = turboRpmOnly && !speedPriorityMode

            if (!skipExtrasForTurbo) {
                // Stagger Speed and Load on DIFFERENT cycles so there is never a double-query pause!
                val shouldPollSpeed = speedPriorityMode || (cycleCount % 4 == 1)
                if (shouldPollSpeed) {
                    val spdResp = sendCommand("010D$suffix", timeoutMs = 700)
                    val parsedSpd = parseSpeed(spdResp)
                    if (parsedSpd in 0..240) {
                        lastSpeed = parsedSpd
                    }
                }

                val shouldPollLoad = readEngineLoad && (if (speedPriorityMode) cycleCount % 3 == 0 else cycleCount % 4 == 3)
                if (shouldPollLoad) {
                    val loadResp = sendCommand("0104$suffix", timeoutMs = 700)
                    val parsedLoad = parseEngineLoad(loadResp)
                    if (parsedLoad in 0..100) {
                        lastLoad = parsedLoad
                    }
                }
            }

            val now = System.currentTimeMillis()

            // Coolant temp (0105) every 10s
            if (now - lastCoolantTimeMs >= 10000L && !skipExtrasForTurbo) {
                lastCoolantTimeMs = now
                val tempResp = sendCommand("0105$suffix", timeoutMs = 700)
                parseCoolantTemp(tempResp)?.let { lastCoolant = it }
            }

            // Battery voltage (ATRV) every 10s
            if (now - lastVoltageTimeMs >= 10000L && !skipExtrasForTurbo) {
                lastVoltageTimeMs = now
                val voltResp = sendCommand("ATRV", timeoutMs = 700)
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
                speedKmh = lastSpeed,
                engineLoadPct = lastLoad,
                coolantTempC = lastCoolant,
                voltage = lastVoltage,
                pollingHz = currentHz,
                isSimulated = false
            )
        }
    }

    @Throws(IOException::class)
    private fun sendCommand(command: String, timeoutMs: Long = 1000): String {
        val out = outputStream ?: throw IOException("OBD вихідний потік закритий")
        val input = inputStream ?: throw IOException("OBD вхідний потік закритий")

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
                    Thread.sleep(1)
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
                clean.substring(idx + 4, idx + 8).toInt(16) / 4
            } catch (_: Exception) {
                -1
            }
        }
        return -1
    }

    private fun parseSpeed(response: String): Int {
        val clean = response.uppercase().replace(Regex("[^0-9A-F]"), "")
        val idx = clean.indexOf("410D")
        if (idx != -1 && clean.length >= idx + 6) {
            return try {
                clean.substring(idx + 4, idx + 6).toInt(16)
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
                (clean.substring(idx + 4, idx + 6).toInt(16) * 100) / 255
            } catch (_: Exception) {
                -1
            }
        }
        return -1
    }

    private fun parseCoolantTemp(response: String): Int? {
        val clean = response.uppercase().replace(Regex("[^0-9A-F]"), "")
        val idx = clean.indexOf("4105")
        if (idx != -1 && clean.length >= idx + 6) {
            return try {
                val t = clean.substring(idx + 4, idx + 6).toInt(16) - 40
                if (t in -30..140) t else null
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    private fun parseVoltage(response: String): Float? {
        val match = Regex("(\\d+\\.\\d+)").find(response) ?: return null
        return match.groupValues[1].toFloatOrNull()
    }

    fun disconnect() {
        manualDisconnect = true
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
