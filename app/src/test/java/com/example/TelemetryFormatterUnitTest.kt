package com.example

import com.example.data.local.PhotoEntity
import com.example.data.preferences.CoordinateFormat
import com.example.data.preferences.DateFormatPref
import com.example.data.preferences.UnitSystem
import com.example.data.preferences.UserPreferences
import com.example.util.TelemetryFormatter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelemetryFormatterUnitTest {

    @Test
    fun `default preferences use metric units and decimal degrees`() {
        val prefs = UserPreferences()
        assertEquals(UnitSystem.METRIC, prefs.unitSystem)
        assertEquals(CoordinateFormat.DECIMAL, prefs.coordinateFormat)
        assertTrue(prefs.stampShowMap)
        assertTrue(prefs.stampShowAddress)
        assertTrue(prefs.stampShowCoordinates)
        assertTrue(prefs.stampShowWeather)
        assertTrue(prefs.stampShowCompass)
        assertTrue(prefs.stampShowAltitude)
        assertTrue(prefs.stampShowAccuracy)
    }

    @Test
    fun `formats decimal and DMS coordinates accurately without fabricating missing data`() {
        assertEquals(
            "37.421998° N, 122.084000° W",
            TelemetryFormatter.formatCoordinates(37.421998, -122.084000, CoordinateFormat.DECIMAL)
        )
        assertEquals(
            "33.868820° S, 151.209290° E",
            TelemetryFormatter.formatCoordinates(-33.868820, 151.209290, CoordinateFormat.DECIMAL)
        )
        val dms = TelemetryFormatter.formatCoordinates(37.421998, -122.084000, CoordinateFormat.DMS)
        assertTrue(dms.contains("37°25'"))
        assertTrue(dms.contains("122°05'"))
        assertEquals(
            "Coordinates unavailable",
            TelemetryFormatter.formatCoordinates(null, null, CoordinateFormat.DECIMAL)
        )
    }

    @Test
    fun `formats metric and imperial units, compass bearings, weather codes, and fix freshness`() {
        assertEquals("±8 m", TelemetryFormatter.formatAccuracy(8.2f, UnitSystem.METRIC))
        assertEquals("±27 ft", TelemetryFormatter.formatAccuracy(8.2f, UnitSystem.IMPERIAL))
        assertEquals("100 m", TelemetryFormatter.formatAltitude(100.0, UnitSystem.METRIC))
        assertEquals("328 ft", TelemetryFormatter.formatAltitude(100.0, UnitSystem.IMPERIAL))
        assertEquals("20°C", TelemetryFormatter.formatTemperature(20.0, UnitSystem.METRIC))
        assertEquals("68°F", TelemetryFormatter.formatTemperature(20.0, UnitSystem.IMPERIAL))

        assertEquals("0° N", TelemetryFormatter.formatCompass(359.8f))
        assertEquals("90° E", TelemetryFormatter.formatCompass(90f))
        assertEquals("225° SW", TelemetryFormatter.formatCompass(225f))
        assertEquals("Clear Sky", TelemetryFormatter.describeWmoWeatherCode(0))
        assertEquals("Weather unavailable", TelemetryFormatter.describeWmoWeatherCode(null))

        val now = 1_700_000_120_000L
        assertFalse(TelemetryFormatter.isStaleFix(now - 30_000L, now))
        assertTrue(TelemetryFormatter.isStaleFix(now - 90_000L, now))
    }

    @Test
    fun `photo entity exposes coordinates and city state country composition`() {
        val photo = PhotoEntity(
            mediaStoreUri = "content://media/external/images/media/1",
            fileName = "GPSCAM_1.jpg",
            capturedAtMillis = 1_700_000_000_000L,
            latitude = 37.4220,
            longitude = -122.0841,
            city = "Mountain View",
            state = "California",
            country = "United States"
        )
        assertTrue(photo.hasCoordinates)
        assertEquals("Mountain View, California, United States", photo.cityStateCountry)

        val dateStr = TelemetryFormatter.formatDate(
            epochMillis = 1_700_000_000_000L,
            dateFormat = DateFormatPref.ISO_DATE,
            useAutoTimezone = false
        )
        assertEquals("2023-11-14", dateStr)
    }

    @Test
    fun `computes genuine Plus Codes and formats advance template sensors`() {
        val prefs = UserPreferences()
        assertEquals(com.example.data.preferences.StampStyle.DARK_TRANSLUCENT, prefs.stampStyle)
        assertTrue(prefs.stampShowPlusCode)
        assertTrue(prefs.stampShowLogo)

        // Googleplex WGS-84 coordinates (37.421998, -122.084000) -> 849VCWC8+QC / short CWC8+QC
        val fullCode = TelemetryFormatter.formatPlusCode(37.421998, -122.084000, shortCode = false)
        val shortCode = TelemetryFormatter.formatPlusCode(37.421998, -122.084000, shortCode = true)
        assertEquals("849VCWC8+QC", fullCode)
        assertEquals("CWC8+QC", shortCode)
        assertEquals(null, TelemetryFormatter.formatPlusCode(null, null))

        assertEquals("14.8 km/h", TelemetryFormatter.formatWindSpeed(14.83, UnitSystem.METRIC))
        assertEquals("9.2 mph", TelemetryFormatter.formatWindSpeed(14.83, UnitSystem.IMPERIAL))
        assertEquals("53%", TelemetryFormatter.formatHumidity(53))
        assertEquals("418 μT", TelemetryFormatter.formatMagneticField(417.6f))
        assertEquals("GMT +00:00", TelemetryFormatter.formatTimezoneOffset(1_700_000_000_000L, useAutoTimezone = false))
    }
}
