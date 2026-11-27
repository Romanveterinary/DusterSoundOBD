package com.dustersound.obd.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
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
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.math.roundToInt

data class WeatherInfo(
    val tempC: Int,
    val description: String,
    val isIceRisk: Boolean
)

/**
 * Free, zero-API-key outdoor weather fetcher using Open-Meteo + Android coarse location.
 * Refreshes every 15 minutes; silently returns null if offline or location permission denied.
 */
class WeatherManager(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    private val _weather = MutableStateFlow<WeatherInfo?>(null)
    val weather: StateFlow<WeatherInfo?> = _weather.asStateFlow()

    fun startPeriodicUpdates() {
        if (job?.isActive == true) return
        job = scope.launch {
            while (isActive) {
                fetchOnce()
                delay(15 * 60 * 1000L) // 15 minutes
            }
        }
    }

    fun refreshNow() {
        scope.launch {
            fetchOnce()
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchOnce() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return

        val loc = getBestLastKnownLocation() ?: return
        try {
            val urlStr = "https://api.open-meteo.com/v1/forecast" +
                "?latitude=${loc.latitude}&longitude=${loc.longitude}" +
                "&current=temperature_2m,weather_code"
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = 5000
                readTimeout = 5000
                requestMethod = "GET"
            }
            if (conn.responseCode == 200) {
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val current = JSONObject(body).optJSONObject("current")
                if (current != null && current.has("temperature_2m")) {
                    val temp = current.getDouble("temperature_2m").roundToInt()
                    val code = current.optInt("weather_code", 0)
                    _weather.value = WeatherInfo(
                        tempC = temp,
                        description = mapWeatherCodeUa(code),
                        isIceRisk = temp in -3..3
                    )
                }
            }
            conn.disconnect()
        } catch (_: Exception) {
            // Offline or timeout — ignore silently
        }
    }

    @SuppressLint("MissingPermission")
    private fun getBestLastKnownLocation(): Location? {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val providers = listOf(
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER,
            LocationManager.GPS_PROVIDER
        )
        var best: Location? = null
        for (p in providers) {
            val loc = try {
                lm.getLastKnownLocation(p)
            } catch (_: Exception) {
                null
            }
            if (loc != null && (best == null || loc.time > best.time)) {
                best = loc
            }
        }
        return best
    }

    private fun mapWeatherCodeUa(code: Int): String = when (code) {
        0 -> "Ясно"
        1, 2 -> "Мінливо"
        3 -> "Хмарно"
        45, 48 -> "Туман"
        51, 53, 55, 56, 57 -> "Мряка"
        61, 63, 65, 66, 67, 80, 81, 82 -> "Дощ"
        71, 73, 75, 77, 85, 86 -> "Сніг"
        95, 96, 99 -> "Гроза"
        else -> ""
    }
}
