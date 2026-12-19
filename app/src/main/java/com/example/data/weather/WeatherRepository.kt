package com.example.data.weather

import android.util.Log
import com.example.util.TelemetryFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit
import kotlin.math.abs

private const val TAG = "WeatherRepository"
private const val CACHE_TTL_MS = 15 * 60 * 1000L // 15 minutes
private const val OPEN_METEO_FORECAST_URL = "https://api.open-meteo.com/v1/forecast"
private const val CURRENT_FIELDS = "temperature_2m,relative_humidity_2m,weather_code,wind_speed_10m"

@Serializable
data class OpenMeteoResponse(
    @SerialName("current") val current: CurrentWeatherDto? = null
)

@Serializable
data class CurrentWeatherDto(
    @SerialName("temperature_2m") val temperatureCelsius: Double? = null,
    @SerialName("relative_humidity_2m") val relativeHumidityPercent: Int? = null,
    @SerialName("weather_code") val weatherCode: Int? = null,
    @SerialName("wind_speed_10m") val windSpeedKmh: Double? = null
)

data class WeatherSnapshot(
    val temperatureCelsius: Double,
    val weatherCode: Int,
    val condition: String,
    val windSpeedKmh: Double? = null,
    val humidityPercent: Int? = null,
    val fetchedAtMillis: Long = System.currentTimeMillis()
)

class WeatherRepository {

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .build()
    }

    private val json: Json by lazy {
        Json {
            ignoreUnknownKeys = true
            isLenient = true
        }
    }

    private var cachedLat: Double? = null
    private var cachedLng: Double? = null
    private var cachedWeather: WeatherSnapshot? = null

    suspend fun getWeather(
        latitude: Double,
        longitude: Double,
        isOnline: Boolean
    ): WeatherSnapshot? = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val existing = cachedWeather
        if (existing != null &&
            cachedLat != null &&
            cachedLng != null &&
            abs(cachedLat!! - latitude) < 0.02 &&
            abs(cachedLng!! - longitude) < 0.02 &&
            (now - existing.fetchedAtMillis) < CACHE_TTL_MS
        ) {
            return@withContext existing
        }

        if (!isOnline) {
            return@withContext null
        }

        try {
            val url = OPEN_METEO_FORECAST_URL.toHttpUrl().newBuilder()
                .addQueryParameter("latitude", latitude.toString())
                .addQueryParameter("longitude", longitude.toString())
                .addQueryParameter("current", CURRENT_FIELDS)
                .build()
            val request = Request.Builder()
                .url(url)
                .get()
                .build()

            val bodyString = httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.w(TAG, "Open-Meteo HTTP ${response.code}")
                    return@withContext null
                }
                response.body?.string() ?: return@withContext null
            }

            val parsed = json.decodeFromString<OpenMeteoResponse>(bodyString)
            val current = parsed.current ?: return@withContext null
            val temp = current.temperatureCelsius ?: return@withContext null
            val code = current.weatherCode ?: 0
            val snapshot = WeatherSnapshot(
                temperatureCelsius = temp,
                weatherCode = code,
                condition = TelemetryFormatter.describeWmoWeatherCode(code),
                windSpeedKmh = current.windSpeedKmh,
                humidityPercent = current.relativeHumidityPercent,
                fetchedAtMillis = now
            )
            cachedLat = latitude
            cachedLng = longitude
            cachedWeather = snapshot
            snapshot
        } catch (e: Exception) {
            Log.w(TAG, "Failed to fetch Open-Meteo weather", e)
            null
        }
    }
}
