package com.example.data.location

import com.example.data.local.SavedAddressEntity
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class EffectiveAddressResult(
    val resolvedAddress: ResolvedAddress?,
    val matchedSavedAddress: SavedAddressEntity? = null,
    val isManualOverride: Boolean = false,
    val distanceMeters: Double? = null
)

/**
 * Resolves the effective address shown on live stamps and saved to photos using:
 * 1. Explicit manual override (when selected by user)
 * 2. Nearest saved custom address whose geofence radius contains the live GPS fix (when auto-apply is on)
 * 3. Live reverse-geocoded street address fallback
 */
object SavedAddressResolver {

    private const val EARTH_RADIUS_METERS = 6_371_000.0

    fun haversineDistanceMeters(
        lat1: Double,
        lng1: Double,
        lat2: Double,
        lng2: Double
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val rLat1 = Math.toRadians(lat1)
        val rLat2 = Math.toRadians(lat2)

        val a = sin(dLat / 2.0) * sin(dLat / 2.0) +
            cos(rLat1) * cos(rLat2) * sin(dLng / 2.0) * sin(dLng / 2.0)
        val c = 2.0 * atan2(sqrt(a), sqrt((1.0 - a).coerceAtLeast(0.0)))
        return EARTH_RADIUS_METERS * c
    }

    fun formatFullAddress(
        streetAddress: String,
        city: String,
        state: String,
        country: String
    ): String {
        val cleanedStreet = streetAddress.trim().trim(',').trim()
        val cleanedCity = city.trim().trim(',').trim()
        val cleanedState = state.trim().trim(',').trim()
        val cleanedCountry = country.trim().trim(',').trim()

        // Avoid duplicating city/state/country if the user's Address field already includes them
        val parts = buildList {
            if (cleanedStreet.isNotEmpty()) add(cleanedStreet)
            val lowerStreet = cleanedStreet.lowercase()
            if (cleanedCity.isNotEmpty() && !lowerStreet.contains(cleanedCity.lowercase())) {
                add(cleanedCity)
            }
            if (cleanedState.isNotEmpty() && !lowerStreet.contains(cleanedState.lowercase())) {
                add(cleanedState)
            }
            if (cleanedCountry.isNotEmpty() && !lowerStreet.contains(cleanedCountry.lowercase())) {
                add(cleanedCountry)
            }
        }
        return parts.joinToString(", ")
    }

    fun toResolvedAddress(saved: SavedAddressEntity): ResolvedAddress {
        val street = saved.streetAddress.trim().takeIf { it.isNotEmpty() }
        val city = saved.city.trim().takeIf { it.isNotEmpty() }
        val state = saved.state.trim().takeIf { it.isNotEmpty() }
        val country = saved.country.trim().takeIf { it.isNotEmpty() }
        val full = saved.fullAddress.trim().ifBlank {
            formatFullAddress(saved.streetAddress, saved.city, saved.state, saved.country)
        }.ifBlank { saved.label.trim() }

        return ResolvedAddress(
            fullAddress = full,
            streetAddress = street ?: full,
            city = city,
            state = state,
            country = country,
            fromCache = false
        )
    }

    fun resolveEffectiveAddress(
        liveLat: Double?,
        liveLng: Double?,
        liveAddress: ResolvedAddress?,
        savedAddresses: List<SavedAddressEntity>,
        autoApplyWithinRadius: Boolean,
        manualOverrideId: Long?
    ): EffectiveAddressResult {
        if (manualOverrideId != null) {
            val manualMatch = savedAddresses.firstOrNull { it.id == manualOverrideId }
            if (manualMatch != null) {
                val dist = if (liveLat != null && liveLng != null) {
                    haversineDistanceMeters(liveLat, liveLng, manualMatch.latitude, manualMatch.longitude)
                } else null
                return EffectiveAddressResult(
                    resolvedAddress = toResolvedAddress(manualMatch),
                    matchedSavedAddress = manualMatch,
                    isManualOverride = true,
                    distanceMeters = dist
                )
            }
        }

        if (autoApplyWithinRadius && liveLat != null && liveLng != null && savedAddresses.isNotEmpty()) {
            val nearestMatch = savedAddresses
                .map { saved ->
                    saved to haversineDistanceMeters(liveLat, liveLng, saved.latitude, saved.longitude)
                }
                .filter { (saved, distance) -> distance <= saved.radiusMeters.coerceIn(25, 1000) }
                .minWithOrNull(
                    compareBy<Pair<SavedAddressEntity, Double>> { it.second }
                        .thenByDescending { it.first.updatedAtMillis }
                )

            if (nearestMatch != null) {
                val (matched, dist) = nearestMatch
                return EffectiveAddressResult(
                    resolvedAddress = toResolvedAddress(matched),
                    matchedSavedAddress = matched,
                    isManualOverride = false,
                    distanceMeters = dist
                )
            }
        }

        return EffectiveAddressResult(
            resolvedAddress = liveAddress,
            matchedSavedAddress = null,
            isManualOverride = false,
            distanceMeters = null
        )
    }
}
