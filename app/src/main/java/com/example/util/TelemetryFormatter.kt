package com.example.util

import com.example.data.location.LocationStatus
import com.example.data.preferences.CoordinateFormat
import com.example.data.preferences.DateFormatPref
import com.example.data.preferences.UnitSystem
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

object TelemetryFormatter {

    const val STALE_FIX_THRESHOLD_SECONDS = 60L
    const val ACCURATE_FIX_MAX_METERS = 25f

    fun formatCoordinates(
        latitude: Double?,
        longitude: Double?,
        format: CoordinateFormat
    ): String {
        if (latitude == null || longitude == null) return "Coordinates unavailable"
        return when (format) {
            CoordinateFormat.DECIMAL -> {
                val latDir = if (latitude >= 0) "N" else "S"
                val lonDir = if (longitude >= 0) "E" else "W"
                String.format(
                    Locale.US,
                    "%.6f° %s, %.6f° %s",
                    abs(latitude),
                    latDir,
                    abs(longitude),
                    lonDir
                )
            }
            CoordinateFormat.DMS -> {
                "${toDms(latitude, true)}, ${toDms(longitude, false)}"
            }
        }
    }

    private fun toDms(value: Double, isLatitude: Boolean): String {
        val hemisphere = if (isLatitude) {
            if (value >= 0) "N" else "S"
        } else {
            if (value >= 0) "E" else "W"
        }
        val absVal = abs(value)
        val degrees = floor(absVal).toInt()
        val minutesFull = (absVal - degrees) * 60.0
        val minutes = floor(minutesFull).toInt()
        val seconds = (minutesFull - minutes) * 60.0
        return String.format(Locale.US, "%d°%02d'%04.1f\"%s", degrees, minutes, seconds, hemisphere)
    }

    fun formatAccuracy(accuracyMeters: Float?, unitSystem: UnitSystem): String {
        if (accuracyMeters == null || accuracyMeters <= 0f) return "Accuracy unavailable"
        return when (unitSystem) {
            UnitSystem.METRIC -> "±${accuracyMeters.roundToInt()} m"
            UnitSystem.IMPERIAL -> "±${(accuracyMeters * 3.28084f).roundToInt()} ft"
        }
    }

    fun formatAltitude(altitudeMeters: Double?, unitSystem: UnitSystem): String {
        if (altitudeMeters == null) return "Altitude unavailable"
        return when (unitSystem) {
            UnitSystem.METRIC -> "${altitudeMeters.roundToInt()} m"
            UnitSystem.IMPERIAL -> "${(altitudeMeters * 3.28084).roundToInt()} ft"
        }
    }

    fun formatTemperature(tempCelsius: Double?, unitSystem: UnitSystem): String {
        if (tempCelsius == null) return "—"
        return when (unitSystem) {
            UnitSystem.METRIC -> "${tempCelsius.roundToInt()}°C"
            UnitSystem.IMPERIAL -> "${((tempCelsius * 9.0 / 5.0) + 32.0).roundToInt()}°F"
        }
    }

    fun azimuthToCardinal(degrees: Float): String {
        val normalized = ((degrees % 360f) + 360f) % 360f
        val directions = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val index = ((normalized + 22.5f) / 45f).toInt() % 8
        return directions[index]
    }

    fun formatCompass(degrees: Float?): String {
        if (degrees == null) return "Compass unavailable"
        val normalized = (((degrees % 360f) + 360f) % 360f).roundToInt() % 360
        return "${normalized}° ${azimuthToCardinal(degrees)}"
    }

    private fun resolveTimeZone(useAutoTimezone: Boolean, overrideTimeZone: TimeZone?): TimeZone {
        if (overrideTimeZone != null) return overrideTimeZone
        return if (useAutoTimezone) TimeZone.getDefault() else TimeZone.getTimeZone("UTC")
    }

    fun formatDate(
        epochMillis: Long,
        dateFormat: DateFormatPref,
        useAutoTimezone: Boolean = true,
        timeZoneOverride: TimeZone? = null
    ): String {
        val formatter = SimpleDateFormat(dateFormat.pattern, Locale.getDefault())
        formatter.timeZone = resolveTimeZone(useAutoTimezone, timeZoneOverride)
        return formatter.format(Date(epochMillis))
    }

    fun formatTime(
        epochMillis: Long,
        use24Hour: Boolean,
        useAutoTimezone: Boolean = true,
        includeTimezoneAbbrev: Boolean = true,
        timeZoneOverride: TimeZone? = null
    ): String {
        val pattern = when {
            use24Hour && includeTimezoneAbbrev -> "HH:mm:ss z"
            use24Hour -> "HH:mm:ss"
            includeTimezoneAbbrev -> "hh:mm:ss a z"
            else -> "hh:mm:ss a"
        }
        val formatter = SimpleDateFormat(pattern, Locale.getDefault())
        formatter.timeZone = resolveTimeZone(useAutoTimezone, timeZoneOverride)
        return formatter.format(Date(epochMillis))
    }

    fun formatShortDateTime(
        epochMillis: Long,
        dateFormat: DateFormatPref,
        use24Hour: Boolean,
        useAutoTimezone: Boolean = true,
        includeSeconds: Boolean = false,
        timeZoneOverride: TimeZone? = null
    ): String {
        val timePattern = when {
            use24Hour && includeSeconds -> "HH:mm:ss"
            use24Hour -> "HH:mm"
            includeSeconds -> "hh:mm:ss a"
            else -> "hh:mm a"
        }
        val formatter = SimpleDateFormat("${dateFormat.pattern} • $timePattern", Locale.getDefault())
        formatter.timeZone = resolveTimeZone(useAutoTimezone, timeZoneOverride)
        return formatter.format(Date(epochMillis))
    }

    fun describeWmoWeatherCode(code: Int?): String {
        return when (code) {
            0 -> "Clear Sky"
            1 -> "Mainly Clear"
            2 -> "Partly Cloudy"
            3 -> "Overcast"
            45, 48 -> "Foggy"
            51, 53, 55 -> "Drizzle"
            56, 57 -> "Freezing Drizzle"
            61 -> "Light Rain"
            63 -> "Moderate Rain"
            65 -> "Heavy Rain"
            66, 67 -> "Freezing Rain"
            71, 73, 75 -> "Snowfall"
            77 -> "Snow Grains"
            80, 81, 82 -> "Rain Showers"
            85, 86 -> "Snow Showers"
            95 -> "Thunderstorm"
            96, 99 -> "Thunderstorm & Hail"
            null -> "Weather unavailable"
            else -> "Conditions ($code)"
        }
    }

    fun formatLatLongPlain(latitude: Double?, longitude: Double?): String {
        if (latitude == null || longitude == null) return "Coordinates unavailable"
        return String.format(Locale.US, "Lat %.6f Long %.6f", latitude, longitude)
    }

    /**
     * Computes a genuine Google Open Location Code (Plus Code) from real WGS-84 coordinates.
     * When [shortCode] is true (e.g., displayed alongside city/region), returns the 6-char local
     * form like "CWC8+QC"; otherwise returns the full global 10-char form like "849VCWC8+QC".
     */
    fun formatPlusCode(
        latitude: Double?,
        longitude: Double?,
        shortCode: Boolean = true
    ): String? {
        if (latitude == null || longitude == null) return null
        if (latitude.isNaN() || longitude.isNaN()) return null

        val alphabet = "23456789CFGHJMPQRVWX"
        val clippedLat = latitude.coerceIn(-90.0, 90.0)
        var adjLat = clippedLat + 90.0
        if (adjLat >= 180.0) {
            adjLat = 180.0 - 0.000125
        }
        val adjLng = (((longitude + 180.0) % 360.0) + 360.0) % 360.0

        var latVal = floor(adjLat * 8000.0).toLong().coerceAtLeast(0L)
        var lngVal = floor(adjLng * 8000.0).toLong().coerceAtLeast(0L)

        val chars = CharArray(11)
        chars[8] = '+'
        val positions = intArrayOf(9, 6, 4, 2, 0)
        for (pos in positions) {
            val latDigit = (latVal % 20L).toInt()
            val lngDigit = (lngVal % 20L).toInt()
            chars[pos] = alphabet[latDigit]
            chars[pos + 1] = alphabet[lngDigit]
            latVal /= 20L
            lngVal /= 20L
        }
        val full = String(chars)
        return if (shortCode) full.substring(4) else full
    }

    fun formatWindSpeed(windSpeedKmh: Double?, unitSystem: UnitSystem): String {
        if (windSpeedKmh == null || windSpeedKmh.isNaN()) return "—"
        return when (unitSystem) {
            UnitSystem.METRIC -> String.format(Locale.US, "%.1f km/h", windSpeedKmh)
            UnitSystem.IMPERIAL -> String.format(Locale.US, "%.1f mph", windSpeedKmh * 0.621371)
        }
    }

    fun formatHumidity(humidityPercent: Int?): String {
        if (humidityPercent == null) return "—"
        return "${humidityPercent.coerceIn(0, 100)}%"
    }

    fun formatMagneticField(microTesla: Float?): String {
        if (microTesla == null || microTesla.isNaN() || microTesla <= 0f) return "—"
        return "${microTesla.roundToInt()} μT"
    }

    fun formatTimezoneOffset(
        epochMillis: Long = System.currentTimeMillis(),
        useAutoTimezone: Boolean = true,
        timeZoneOverride: TimeZone? = null
    ): String {
        val tz = resolveTimeZone(useAutoTimezone, timeZoneOverride)
        val offsetMillis = tz.getOffset(epochMillis)
        val sign = if (offsetMillis >= 0) "+" else "-"
        val totalMinutes = abs(offsetMillis) / 60_000
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return String.format(Locale.US, "GMT %s%02d:%02d", sign, hours, minutes)
    }

    // EXIF 2.31 standard date/time formatters
    fun formatExifDateTime(
        epochMillis: Long,
        useAutoTimezone: Boolean = true,
        timeZoneOverride: TimeZone? = null
    ): String {
        val formatter = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US)
        formatter.timeZone = resolveTimeZone(useAutoTimezone, timeZoneOverride)
        return formatter.format(Date(epochMillis))
    }

    fun formatExifOffsetTime(
        epochMillis: Long,
        useAutoTimezone: Boolean = true,
        timeZoneOverride: TimeZone? = null
    ): String {
        val tz = resolveTimeZone(useAutoTimezone, timeZoneOverride)
        val offsetMillis = tz.getOffset(epochMillis)
        val sign = if (offsetMillis >= 0) "+" else "-"
        val totalMinutes = abs(offsetMillis) / 60_000
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return String.format(Locale.US, "%s%02d:%02d", sign, hours, minutes)
    }

    fun formatExifGpsDateStampUtc(epochMillis: Long): String {
        val formatter = SimpleDateFormat("yyyy:MM:dd", Locale.US)
        formatter.timeZone = TimeZone.getTimeZone("UTC")
        return formatter.format(Date(epochMillis))
    }

    fun formatExifGpsTimeStampUtc(epochMillis: Long): String {
        val formatter = SimpleDateFormat("HH/1,mm/1,ss/1", Locale.US)
        formatter.timeZone = TimeZone.getTimeZone("UTC")
        return formatter.format(Date(epochMillis))
    }

    /**
     * Computes fix age in seconds, preferring monotonic [fixElapsedRealtimeNanos] when available
     * so manual wall-clock changes cannot corrupt GPS staleness detection.
     */
    fun computeFixAgeSeconds(
        fixTimestampMillis: Long?,
        nowMillis: Long = System.currentTimeMillis(),
        fixElapsedRealtimeNanos: Long? = null,
        nowElapsedRealtimeNanos: Long? = null
    ): Long? {
        if (fixElapsedRealtimeNanos != null &&
            nowElapsedRealtimeNanos != null &&
            fixElapsedRealtimeNanos > 0L &&
            nowElapsedRealtimeNanos >= fixElapsedRealtimeNanos
        ) {
            return (nowElapsedRealtimeNanos - fixElapsedRealtimeNanos) / 1_000_000_000L
        }
        return formatFixAgeSeconds(fixTimestampMillis, nowMillis)
    }

    fun formatFixAgeSeconds(fixTimestampMillis: Long?, nowMillis: Long = System.currentTimeMillis()): Long? {
        if (fixTimestampMillis == null || fixTimestampMillis <= 0L) return null
        return ((nowMillis - fixTimestampMillis) / 1000L).coerceAtLeast(0L)
    }

    fun isStaleFix(
        fixTimestampMillis: Long?,
        nowMillis: Long = System.currentTimeMillis(),
        fixElapsedRealtimeNanos: Long? = null,
        nowElapsedRealtimeNanos: Long? = null
    ): Boolean {
        val age = computeFixAgeSeconds(
            fixTimestampMillis = fixTimestampMillis,
            nowMillis = nowMillis,
            fixElapsedRealtimeNanos = fixElapsedRealtimeNanos,
            nowElapsedRealtimeNanos = nowElapsedRealtimeNanos
        ) ?: return false
        return age > STALE_FIX_THRESHOLD_SECONDS
    }

    /**
     * Pure deterministic evaluator for GPS fix quality used by [LocationTelemetryManager] and tests.
     */
    fun evaluateLocationQuality(
        accuracyMeters: Float?,
        hasFinePermission: Boolean,
        fixTimestampMillis: Long?,
        nowMillis: Long = System.currentTimeMillis(),
        fixElapsedRealtimeNanos: Long? = null,
        nowElapsedRealtimeNanos: Long? = null
    ): LocationStatus {
        if (isStaleFix(fixTimestampMillis, nowMillis, fixElapsedRealtimeNanos, nowElapsedRealtimeNanos)) {
            return LocationStatus.STALE
        }
        if (!hasFinePermission) {
            return LocationStatus.APPROXIMATE
        }
        return when {
            accuracyMeters == null || accuracyMeters <= 0f -> LocationStatus.APPROXIMATE
            accuracyMeters <= ACCURATE_FIX_MAX_METERS -> LocationStatus.ACCURATE
            else -> LocationStatus.APPROXIMATE
        }
    }

    /**
     * Haversine great-circle distance in meters (pure Kotlin equivalent for JVM tests & cache validation).
     */
    fun haversineDistanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val earthRadiusMeters = 6_371_000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) *
            sin(dLng / 2) * sin(dLng / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return earthRadiusMeters * c
    }
}
