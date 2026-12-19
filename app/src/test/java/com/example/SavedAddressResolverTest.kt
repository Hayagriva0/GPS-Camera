package com.example

import com.example.data.local.SavedAddressEntity
import com.example.data.location.ResolvedAddress
import com.example.data.location.SavedAddressResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SavedAddressResolverTest {

    private fun sampleAddress(
        id: Long,
        label: String,
        street: String,
        lat: Double,
        lng: Double,
        radiusMeters: Int,
        updatedAtMillis: Long = 1_000L
    ): SavedAddressEntity {
        return SavedAddressEntity(
            id = id,
            label = label,
            streetAddress = street,
            city = "Kolkata",
            state = "West Bengal",
            country = "India",
            fullAddress = SavedAddressResolver.formatFullAddress(
                streetAddress = street,
                city = "Kolkata",
                state = "West Bengal",
                country = "India"
            ),
            latitude = lat,
            longitude = lng,
            radiusMeters = radiusMeters,
            updatedAtMillis = updatedAtMillis
        )
    }

    @Test
    fun `haversineDistanceMeters returns zero for identical coordinates and accurate degree distance`() {
        assertEquals(
            0.0,
            SavedAddressResolver.haversineDistanceMeters(22.5726, 88.3639, 22.5726, 88.3639),
            1e-6
        )

        // 1 degree of latitude is ~111.19 km on a spherical Earth (R = 6371 km)
        val oneDegreeLat = SavedAddressResolver.haversineDistanceMeters(0.0, 0.0, 1.0, 0.0)
        assertTrue("Expected ~111.19 km, got $oneDegreeLat", oneDegreeLat in 111_000.0..111_400.0)
    }

    @Test
    fun `formatFullAddress deduplicates city state country already present in street`() {
        val formatted = SavedAddressResolver.formatFullAddress(
            streetAddress = "Sector V, Salt Lake, Kolkata",
            city = "Kolkata",
            state = "West Bengal",
            country = "India"
        )
        assertEquals("Sector V, Salt Lake, Kolkata, West Bengal, India", formatted)
    }

    @Test
    fun `resolveEffectiveAddress prioritizes manual override even when far away`() {
        val nearby = sampleAddress(
            id = 1L,
            label = "Nearby Cafe",
            street = "Park Street",
            lat = 22.5530,
            lng = 88.3520,
            radiusMeters = 200
        )
        val farManual = sampleAddress(
            id = 2L,
            label = "Head Office",
            street = "Victoria Memorial",
            lat = 23.5000,
            lng = 89.5000,
            radiusMeters = 50
        )
        val liveFallback = ResolvedAddress(
            fullAddress = "Live GPS Street, Kolkata",
            streetAddress = "Live GPS Street",
            city = "Kolkata",
            state = "West Bengal",
            country = "India"
        )

        val result = SavedAddressResolver.resolveEffectiveAddress(
            liveLat = 22.5530,
            liveLng = 88.3520,
            liveAddress = liveFallback,
            savedAddresses = listOf(nearby, farManual),
            autoApplyWithinRadius = true,
            manualOverrideId = 2L
        )

        assertTrue(result.isManualOverride)
        assertEquals(2L, result.matchedSavedAddress?.id)
        assertEquals("Victoria Memorial, Kolkata, West Bengal, India", result.resolvedAddress?.fullAddress)
        assertNotNull(result.distanceMeters)
        assertTrue((result.distanceMeters ?: 0.0) > 10_000.0)
    }

    @Test
    fun `resolveEffectiveAddress auto-applies closest saved address within radius`() {
        val widerOuter = sampleAddress(
            id = 10L,
            label = "Outer Campus",
            street = "Outer Gate",
            lat = 22.5735, // ~100 m north
            lng = 88.3639,
            radiusMeters = 300
        )
        val closerInner = sampleAddress(
            id = 11L,
            label = "Main Studio",
            street = "Studio Lane",
            lat = 22.5727, // ~11 m north
            lng = 88.3639,
            radiusMeters = 50
        )

        val result = SavedAddressResolver.resolveEffectiveAddress(
            liveLat = 22.5726,
            liveLng = 88.3639,
            liveAddress = ResolvedAddress(
                fullAddress = "Live Street",
                streetAddress = "Live Street",
                city = "Kolkata",
                state = "West Bengal",
                country = "India"
            ),
            savedAddresses = listOf(widerOuter, closerInner),
            autoApplyWithinRadius = true,
            manualOverrideId = null
        )

        assertFalse(result.isManualOverride)
        assertEquals(11L, result.matchedSavedAddress?.id)
        assertEquals("Studio Lane, Kolkata, West Bengal, India", result.resolvedAddress?.fullAddress)
    }

    @Test
    fun `resolveEffectiveAddress falls back to live address when outside radius or auto-apply off`() {
        val saved = sampleAddress(
            id = 20L,
            label = "Warehouse",
            street = "Dock Road",
            lat = 22.6000, // ~3 km away
            lng = 88.3639,
            radiusMeters = 100
        )
        val liveFallback = ResolvedAddress(
            fullAddress = "Live Road, Kolkata",
            streetAddress = "Live Road",
            city = "Kolkata",
            state = "West Bengal",
            country = "India"
        )

        val outsideResult = SavedAddressResolver.resolveEffectiveAddress(
            liveLat = 22.5726,
            liveLng = 88.3639,
            liveAddress = liveFallback,
            savedAddresses = listOf(saved),
            autoApplyWithinRadius = true,
            manualOverrideId = null
        )
        assertNull(outsideResult.matchedSavedAddress)
        assertEquals("Live Road, Kolkata", outsideResult.resolvedAddress?.fullAddress)

        // Even right on top of the saved pin, auto-apply=false without manual override returns live address
        val disabledResult = SavedAddressResolver.resolveEffectiveAddress(
            liveLat = 22.6000,
            liveLng = 88.3639,
            liveAddress = liveFallback,
            savedAddresses = listOf(saved),
            autoApplyWithinRadius = false,
            manualOverrideId = null
        )
        assertNull(disabledResult.matchedSavedAddress)
        assertEquals("Live Road, Kolkata", disabledResult.resolvedAddress?.fullAddress)
    }
}
