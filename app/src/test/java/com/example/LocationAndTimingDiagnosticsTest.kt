package com.example

import com.example.data.location.LocationStatus
import com.example.data.preferences.CoordinateFormat
import com.example.data.preferences.DateFormatPref
import com.example.data.preferences.UnitSystem
import com.example.util.TelemetryFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

/**
 * Comprehensive internal verification suite covering GPS fix quality, monotonic staleness,
 * multi-timezone & 12h/24h clock formatting, EXIF 2.31 timestamps, Plus Codes across all
 * four hemispheres, and reverse-geocode cache radius math.
 */
class LocationAndTimingDiagnosticsTest {

    // Fixed reference instant: 2026-01-15T23:45:05Z (winter: PST is UTC-8, IST is UTC+5:30, NZDT is UTC+13)
    private val sampleEpochMillis = 1_768_520_705_000L

    @Test
    fun gpsFixQuality_handlesFreshExactBoundaryAndStaleThresholds() {
        val nowMs = 1_768_520_705_000L
        val nowNanos = 500_000_000_000L

        // Fresh 12s old fix with fine permission & 8m accuracy -> ACCURATE
        assertEquals(
            LocationStatus.ACCURATE,
            TelemetryFormatter.evaluateLocationQuality(
                accuracyMeters = 8f,
                hasFinePermission = true,
                fixTimestampMillis = nowMs - 12_000L,
                nowMillis = nowMs,
                fixElapsedRealtimeNanos = nowNanos - 12_000_000_000L,
                nowElapsedRealtimeNanos = nowNanos
            )
        )

        // Exact 60s boundary is still fresh (not stale)
        assertEquals(
            LocationStatus.ACCURATE,
            TelemetryFormatter.evaluateLocationQuality(
                accuracyMeters = 25f,
                hasFinePermission = true,
                fixTimestampMillis = nowMs - 60_000L,
                nowMillis = nowMs,
                fixElapsedRealtimeNanos = nowNanos - 60_000_000_000L,
                nowElapsedRealtimeNanos = nowNanos
            )
        )

        // 61s old fix crosses threshold -> STALE
        assertEquals(
            LocationStatus.STALE,
            TelemetryFormatter.evaluateLocationQuality(
                accuracyMeters = 5f,
                hasFinePermission = true,
                fixTimestampMillis = nowMs - 61_000L,
                nowMillis = nowMs,
                fixElapsedRealtimeNanos = nowNanos - 61_000_000_000L,
                nowElapsedRealtimeNanos = nowNanos
            )
        )
    }

    @Test
    fun monotonicElapsedRealtimeNanos_overridesSkewedWallClock() {
        val nowMs = 1_768_520_705_000L
        val nowNanos = 800_000_000_000L

        // Suppose user manually set wall clock 2 hours ahead (so wall-clock diff looks like 7200s),
        // but monotonic elapsedRealtimeNanos proves the GPS fix arrived only 10 seconds ago.
        val ageSec = TelemetryFormatter.computeFixAgeSeconds(
            fixTimestampMillis = nowMs - 7_200_000L,
            nowMillis = nowMs,
            fixElapsedRealtimeNanos = nowNanos - 10_000_000_000L,
            nowElapsedRealtimeNanos = nowNanos
        )
        assertEquals(10L, ageSec)
        assertFalse(
            TelemetryFormatter.isStaleFix(
                fixTimestampMillis = nowMs - 7_200_000L,
                nowMillis = nowMs,
                fixElapsedRealtimeNanos = nowNanos - 10_000_000_000L,
                nowElapsedRealtimeNanos = nowNanos
            )
        )

        // Conversely, wall-clock looks fresh (2s), but monotonic clock shows 95s old -> STALE
        assertEquals(
            LocationStatus.STALE,
            TelemetryFormatter.evaluateLocationQuality(
                accuracyMeters = 6f,
                hasFinePermission = true,
                fixTimestampMillis = nowMs - 2_000L,
                nowMillis = nowMs,
                fixElapsedRealtimeNanos = nowNanos - 95_000_000_000L,
                nowElapsedRealtimeNanos = nowNanos
            )
        )
    }

    @Test
    fun gpsFixQuality_enforcesFinePermissionAndAccuracyRadius() {
        val nowMs = 1_768_520_705_000L

        // Coarse-only permission must always report APPROXIMATE even if accuracy claims 5m
        assertEquals(
            LocationStatus.APPROXIMATE,
            TelemetryFormatter.evaluateLocationQuality(
                accuracyMeters = 5f,
                hasFinePermission = false,
                fixTimestampMillis = nowMs - 3_000L,
                nowMillis = nowMs
            )
        )

        // Accuracy > 25m -> APPROXIMATE
        assertEquals(
            LocationStatus.APPROXIMATE,
            TelemetryFormatter.evaluateLocationQuality(
                accuracyMeters = 25.5f,
                hasFinePermission = true,
                fixTimestampMillis = nowMs - 3_000L,
                nowMillis = nowMs
            )
        )

        // Missing or zero accuracy -> APPROXIMATE
        assertEquals(
            LocationStatus.APPROXIMATE,
            TelemetryFormatter.evaluateLocationQuality(
                accuracyMeters = null,
                hasFinePermission = true,
                fixTimestampMillis = nowMs - 3_000L,
                nowMillis = nowMs
            )
        )
        assertEquals(
            LocationStatus.APPROXIMATE,
            TelemetryFormatter.evaluateLocationQuality(
                accuracyMeters = 0f,
                hasFinePermission = true,
                fixTimestampMillis = nowMs - 3_000L,
                nowMillis = nowMs
            )
        )
    }

    @Test
    fun multiTimezoneDateTimeAndOffset_handleNegativeHalfHourAndUtcRollover() {
        val prevLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)

            val utc = TimeZone.getTimeZone("UTC")
            val pst = TimeZone.getTimeZone("America/Los_Angeles")
            val ist = TimeZone.getTimeZone("Asia/Kolkata")

            // UTC: 2026-01-15 23:45:05
            assertEquals("2026-01-15", TelemetryFormatter.formatDate(sampleEpochMillis, DateFormatPref.ISO_DATE, timeZoneOverride = utc))
            assertEquals("23:45:05", TelemetryFormatter.formatTime(sampleEpochMillis, use24Hour = true, includeTimezoneAbbrev = false, timeZoneOverride = utc))
            assertEquals("11:45:05 PM", TelemetryFormatter.formatTime(sampleEpochMillis, use24Hour = false, includeTimezoneAbbrev = false, timeZoneOverride = utc))
            assertEquals("GMT +00:00", TelemetryFormatter.formatTimezoneOffset(sampleEpochMillis, timeZoneOverride = utc))

            // America/Los_Angeles (UTC-8 in January): 2026-01-15 15:45:05 (03:45:05 PM)
            assertEquals("2026-01-15", TelemetryFormatter.formatDate(sampleEpochMillis, DateFormatPref.ISO_DATE, timeZoneOverride = pst))
            assertEquals("15:45:05", TelemetryFormatter.formatTime(sampleEpochMillis, use24Hour = true, includeTimezoneAbbrev = false, timeZoneOverride = pst))
            assertEquals("03:45:05 PM", TelemetryFormatter.formatTime(sampleEpochMillis, use24Hour = false, includeTimezoneAbbrev = false, timeZoneOverride = pst))
            assertEquals("GMT -08:00", TelemetryFormatter.formatTimezoneOffset(sampleEpochMillis, timeZoneOverride = pst))

            // Asia/Kolkata (UTC+5:30): crosses midnight to 2026-01-16 05:15:05 AM!
            assertEquals("2026-01-16", TelemetryFormatter.formatDate(sampleEpochMillis, DateFormatPref.ISO_DATE, timeZoneOverride = ist))
            assertEquals("05:15:05", TelemetryFormatter.formatTime(sampleEpochMillis, use24Hour = true, includeTimezoneAbbrev = false, timeZoneOverride = ist))
            assertEquals("05:15:05 AM", TelemetryFormatter.formatTime(sampleEpochMillis, use24Hour = false, includeTimezoneAbbrev = false, timeZoneOverride = ist))
            assertEquals("GMT +05:30", TelemetryFormatter.formatTimezoneOffset(sampleEpochMillis, timeZoneOverride = ist))
        } finally {
            Locale.setDefault(prevLocale)
        }
    }

    @Test
    fun stampTimeWithoutAbbrev_preventsDuplicateTimezoneText() {
        val prevLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            val ist = TimeZone.getTimeZone("Asia/Kolkata")
            val timeWithoutAbbrev = TelemetryFormatter.formatTime(
                epochMillis = sampleEpochMillis,
                use24Hour = true,
                useAutoTimezone = true,
                includeTimezoneAbbrev = false,
                timeZoneOverride = ist
            )
            val offset = TelemetryFormatter.formatTimezoneOffset(sampleEpochMillis, timeZoneOverride = ist)
            val combined = "$timeWithoutAbbrev  •  $offset"
            assertEquals("05:15:05  •  GMT +05:30", combined)
            assertFalse(timeWithoutAbbrev.contains("GMT"))
            assertFalse(timeWithoutAbbrev.contains("IST"))
            assertFalse(timeWithoutAbbrev.contains("UTC"))
        } finally {
            Locale.setDefault(prevLocale)
        }
    }

    @Test
    fun exif231Formatters_preserveLocalOffsetAndUtcGpsTagsAcrossMidnight() {
        val ist = TimeZone.getTimeZone("Asia/Kolkata")
        val pst = TimeZone.getTimeZone("America/Los_Angeles")

        // IST local EXIF is already Jan 16 05:15:05 with +05:30 offset
        assertEquals("2026:01:16 05:15:05", TelemetryFormatter.formatExifDateTime(sampleEpochMillis, timeZoneOverride = ist))
        assertEquals("+05:30", TelemetryFormatter.formatExifOffsetTime(sampleEpochMillis, timeZoneOverride = ist))

        // PST local EXIF is Jan 15 15:45:05 with -08:00 offset
        assertEquals("2026:01:15 15:45:05", TelemetryFormatter.formatExifDateTime(sampleEpochMillis, timeZoneOverride = pst))
        assertEquals("-08:00", TelemetryFormatter.formatExifOffsetTime(sampleEpochMillis, timeZoneOverride = pst))

        // EXIF GPSDateStamp & GPSTimeStamp must ALWAYS be strictly UTC regardless of local zone
        assertEquals("2026:01:15", TelemetryFormatter.formatExifGpsDateStampUtc(sampleEpochMillis))
        assertEquals("23/1,45/1,05/1", TelemetryFormatter.formatExifGpsTimeStampUtc(sampleEpochMillis))
    }

    @Test
    fun plusCodesAndCoordinates_verifiedAcrossAllFourHemispheres() {
        // NW: Mountain View, USA
        assertEquals("849VCWC8+QC", TelemetryFormatter.formatPlusCode(37.421998, -122.084000, shortCode = false))
        assertEquals("CWC8+QC", TelemetryFormatter.formatPlusCode(37.421998, -122.084000, shortCode = true))

        // NE: Tokyo Station, Japan (35.681236, 139.767125)
        val tokyoCode = TelemetryFormatter.formatPlusCode(35.681236, 139.767125, shortCode = false)
        assertTrue(tokyoCode != null && tokyoCode.length == 11 && tokyoCode[8] == '+')
        assertTrue(TelemetryFormatter.formatCoordinates(35.681236, 139.767125, CoordinateFormat.DECIMAL).contains("N"))
        assertTrue(TelemetryFormatter.formatCoordinates(35.681236, 139.767125, CoordinateFormat.DECIMAL).contains("E"))

        // SW: São Paulo, Brazil (-23.550520, -46.633308)
        val spCode = TelemetryFormatter.formatPlusCode(-23.550520, -46.633308, shortCode = false)
        assertTrue(spCode != null && spCode.length == 11 && spCode[8] == '+')
        val spDecimal = TelemetryFormatter.formatCoordinates(-23.550520, -46.633308, CoordinateFormat.DECIMAL)
        assertTrue(spDecimal.contains("S") && spDecimal.contains("W"))

        // SE: Sydney Opera House, Australia (-33.856784, 151.215297)
        val sydneyCode = TelemetryFormatter.formatPlusCode(-33.856784, 151.215297, shortCode = false)
        assertTrue(sydneyCode != null && sydneyCode.length == 11 && sydneyCode[8] == '+')
        val sydneyDecimal = TelemetryFormatter.formatCoordinates(-33.856784, 151.215297, CoordinateFormat.DECIMAL)
        assertTrue(sydneyDecimal.contains("S") && sydneyDecimal.contains("E"))

        // Null / NaN safety
        assertNull(TelemetryFormatter.formatPlusCode(null, 10.0))
        assertNull(TelemetryFormatter.formatPlusCode(Double.NaN, 10.0))
    }

    @Test
    fun haversineDistance_validatesReverseGeocode120mCacheRadius() {
        // Same point -> 0m
        assertEquals(0.0, TelemetryFormatter.haversineDistanceMeters(37.4220, -122.0840, 37.4220, -122.0840), 0.01)

        // ~55m north (0.0005 deg latitude) -> inside 120m cache radius
        val nearMeters = TelemetryFormatter.haversineDistanceMeters(37.4220, -122.0840, 37.4225, -122.0840)
        assertTrue("Expected ~55m but got $nearMeters", nearMeters in 50.0..60.0)
        assertTrue(nearMeters <= 120.0)

        // ~222m north (0.0020 deg latitude) -> outside 120m cache radius (triggers fresh reverse geocode)
        val farMeters = TelemetryFormatter.haversineDistanceMeters(37.4220, -122.0840, 37.4240, -122.0840)
        assertTrue("Expected ~222m but got $farMeters", farMeters in 215.0..230.0)
        assertTrue(farMeters > 120.0)
    }

    @Test
    fun shortDateTimeWithSeconds_respects12hAnd24h() {
        val prevLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            val utc = TimeZone.getTimeZone("UTC")
            val withSec24 = TelemetryFormatter.formatShortDateTime(
                epochMillis = sampleEpochMillis,
                dateFormat = DateFormatPref.ISO_DATE,
                use24Hour = true,
                useAutoTimezone = false,
                includeSeconds = true,
                timeZoneOverride = utc
            )
            assertEquals("2026-01-15 • 23:45:05", withSec24)

            val withSec12 = TelemetryFormatter.formatShortDateTime(
                epochMillis = sampleEpochMillis,
                dateFormat = DateFormatPref.ISO_DATE,
                use24Hour = false,
                useAutoTimezone = false,
                includeSeconds = true,
                timeZoneOverride = utc
            )
            assertEquals("2026-01-15 • 11:45:05 PM", withSec12)
        } finally {
            Locale.setDefault(prevLocale)
        }
    }

    @Test
    fun unitFormatting_handlesMetricAndImperialCleanly() {
        assertEquals("±12 m", TelemetryFormatter.formatAccuracy(12.2f, UnitSystem.METRIC))
        assertEquals("±40 ft", TelemetryFormatter.formatAccuracy(12.2f, UnitSystem.IMPERIAL))
        assertEquals("14.8 km/h", TelemetryFormatter.formatWindSpeed(14.83, UnitSystem.METRIC))
        assertEquals("9.2 mph", TelemetryFormatter.formatWindSpeed(14.83, UnitSystem.IMPERIAL))
        assertEquals("53%", TelemetryFormatter.formatHumidity(53))
        assertEquals("48 μT", TelemetryFormatter.formatMagneticField(48.2f))
    }
}
